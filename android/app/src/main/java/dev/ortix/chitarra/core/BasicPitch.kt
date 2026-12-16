package dev.ortix.chitarra.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

/**
 * Port fedele di basic-pitch (Spotify, Apache-2.0): inferenza a finestre sul modello ONNX
 * e conversione delle attivazioni in note (output_to_notes_polyphonic + melodia trick).
 */
class BasicPitch(modelBytes: ByteArray) : AutoCloseable {
    companion object {
        const val SR = 22050
        const val FFT_HOP = 256
        const val AUDIO_N_SAMPLES = SR * 2 - FFT_HOP          // 43844
        const val FPS = SR / FFT_HOP                          // 86
        const val ANNOT_N_FRAMES = FPS * 2                    // 172
        const val N_OVERLAP_FRAMES = 30
        const val OVERLAP_LEN = N_OVERLAP_FRAMES * FFT_HOP    // 7680
        const val HOP = AUDIO_N_SAMPLES - OVERLAP_LEN
        const val N_BINS = 88
        const val MIDI_OFFSET = 21
        const val MAX_FREQ_IDX = 87
        const val ENERGY_TOL = 11

        fun hz(midi: Double) = 440.0 * 2.0.pow((midi - 69) / 12)
        fun hzToMidi(f: Double) = 12 * log2(f / 440.0) + 69

        fun frameToTime(frame: Int): Double {
            val windowOffset = (FFT_HOP.toDouble() / SR) * (ANNOT_N_FRAMES - AUDIO_N_SAMPLES.toDouble() / FFT_HOP) + 0.0018
            return frame.toDouble() * FFT_HOP / SR - windowOffset * floor(frame.toDouble() / ANNOT_N_FRAMES)
        }
    }

    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(modelBytes, OrtSession.SessionOptions())

    class Activations(val note: Array<FloatArray>, val onset: Array<FloatArray>)

    /** audio mono a 22050 Hz -> matrici (frame x 88) di note e attacchi. */
    fun infer(audio: FloatArray, progress: (Double) -> Unit = {}): Activations {
        val padded = FloatArray(OVERLAP_LEN / 2 + audio.size)
        System.arraycopy(audio, 0, padded, OVERLAP_LEN / 2, audio.size)
        val nOrig = floor(audio.size * (FPS.toDouble() / SR)).toInt()
        val notes = ArrayList<FloatArray>(nOrig + ANNOT_N_FRAMES)
        val onsets = ArrayList<FloatArray>(nOrig + ANNOT_N_FRAMES)
        val nOlap = N_OVERLAP_FRAMES / 2
        val starts = (0 until padded.size step HOP).toList()
        val window = FloatArray(AUDIO_N_SAMPLES)
        val inputName = session.inputNames.first()
        for ((w, i) in starts.withIndex()) {
            window.fill(0f)
            System.arraycopy(padded, i, window, 0, minOf(AUDIO_N_SAMPLES, padded.size - i))
            OnnxTensor.createTensor(env, FloatBuffer.wrap(window), longArrayOf(1, AUDIO_N_SAMPLES.toLong(), 1)).use { t ->
                session.run(mapOf(inputName to t), setOf("StatefulPartitionedCall:1", "StatefulPartitionedCall:2")).use { r ->
                    @Suppress("UNCHECKED_CAST")
                    val note = (r.get("StatefulPartitionedCall:1").get().value as Array<Array<FloatArray>>)[0]
                    @Suppress("UNCHECKED_CAST")
                    val onset = (r.get("StatefulPartitionedCall:2").get().value as Array<Array<FloatArray>>)[0]
                    for (f in nOlap until note.size - nOlap) {
                        notes.add(note[f]); onsets.add(onset[f])
                    }
                }
            }
            progress((w + 1).toDouble() / starts.size)
        }
        val n = minOf(nOrig, notes.size)
        return Activations(Array(n) { notes[it] }, Array(n) { onsets[it] })
    }

    override fun close() { session.close() }
}

object NoteCreation {
    private fun pyRound(x: Double) = Math.rint(x).toInt()

    /** Equivalente di model_output_to_notes (senza pitch bend). */
    fun toNotes(
        act: BasicPitch.Activations,
        onsetThresh: Double,
        frameThresh: Double,
        minNoteMs: Double,
        minFreq: Double?,
        maxFreq: Double?,
        melodiaTrick: Boolean = true,
    ): List<Note> {
        val nFrames = act.note.size
        if (nFrames < 3) return emptyList()
        val nb = BasicPitch.N_BINS
        val frames = Array(nFrames) { act.note[it].copyOf() }
        val onsets = Array(nFrames) { act.onset[it].copyOf() }
        val minLen = pyRound(minNoteMs / 1000 * (BasicPitch.SR.toDouble() / BasicPitch.FFT_HOP))

        // constrain_frequency
        if (maxFreq != null) {
            val hi = pyRound(BasicPitch.hzToMidi(maxFreq) - BasicPitch.MIDI_OFFSET)
            for (t in 0 until nFrames) for (f in hi.coerceAtLeast(0) until nb) { onsets[t][f] = 0f; frames[t][f] = 0f }
        }
        if (minFreq != null) {
            val lo = pyRound(BasicPitch.hzToMidi(minFreq) - BasicPitch.MIDI_OFFSET)
            for (t in 0 until nFrames) for (f in 0 until lo.coerceAtMost(nb)) { onsets[t][f] = 0f; frames[t][f] = 0f }
        }

        // get_infered_onsets (n_diff = 2)
        val diff = Array(nFrames) { FloatArray(nb) }
        var maxDiff = 0f
        var maxOn = 0f
        for (t in 0 until nFrames) for (f in 0 until nb) {
            maxOn = maxOf(maxOn, onsets[t][f])
            if (t < 2) continue
            val d1 = frames[t][f] - frames[t - 1][f]
            val d2 = frames[t][f] - frames[t - 2][f]
            val d = maxOf(0f, minOf(d1, d2))
            diff[t][f] = d
            maxDiff = maxOf(maxDiff, d)
        }
        if (maxDiff > 0f) {
            val scale = maxOn / maxDiff
            for (t in 0 until nFrames) for (f in 0 until nb) onsets[t][f] = maxOf(onsets[t][f], diff[t][f] * scale)
        }

        // picchi locali lungo il tempo (argrelmax) sopra soglia, dal più tardo
        val starts = ArrayList<IntArray>()
        for (t in 1 until nFrames - 1) for (f in 0 until nb) {
            val v = onsets[t][f]
            if (v > onsets[t - 1][f] && v > onsets[t + 1][f] && v >= onsetThresh) starts.add(intArrayOf(t, f))
        }
        starts.reverse()

        val remaining = Array(nFrames) { frames[it].copyOf() }
        val events = ArrayList<Note>()
        fun mean(f: Int, a: Int, b: Int): Double {
            var s = 0.0
            for (t in a until b) s += frames[t][f]
            return if (b > a) s / (b - a) else 0.0
        }
        fun add(a: Int, b: Int, f: Int) {
            events.add(Note(BasicPitch.frameToTime(a), BasicPitch.frameToTime(b), f + BasicPitch.MIDI_OFFSET, mean(f, a, b)))
        }

        for ((start, f) in starts.map { it[0] to it[1] }) {
            if (start >= nFrames - 1) continue
            var i = start + 1
            var k = 0
            while (i < nFrames - 1 && k < BasicPitch.ENERGY_TOL) {
                if (remaining[i][f] < frameThresh) k++ else k = 0
                i++
            }
            i -= k
            if (i - start <= minLen) continue
            for (t in start until i) {
                remaining[t][f] = 0f
                if (f < BasicPitch.MAX_FREQ_IDX) remaining[t][f + 1] = 0f
                if (f > 0) remaining[t][f - 1] = 0f
            }
            add(start, i, f)
        }

        if (melodiaTrick) {
            // argmax ripetuto = scorrere le celle in ordine di valore decrescente (a parità, ordine riga per riga)
            val cells = ArrayList<Long>()
            for (t in 0 until nFrames) for (f in 0 until nb) if (remaining[t][f] > frameThresh) cells.add(t.toLong() * nb + f)
            val sorted = cells.sortedWith(compareBy({ -remaining[(it / nb).toInt()][(it % nb).toInt()] }, { it }))
            val origVal = HashMap<Long, Float>(sorted.size * 2)
            for (c in sorted) origVal[c] = remaining[(c / nb).toInt()][(c % nb).toInt()]
            for (c in sorted) {
                val iMid = (c / nb).toInt()
                val f = (c % nb).toInt()
                val v = remaining[iMid][f]
                if (v <= frameThresh || v != origVal[c]) continue
                remaining[iMid][f] = 0f
                var i = iMid + 1
                var k = 0
                while (i < nFrames - 1 && k < BasicPitch.ENERGY_TOL) {
                    if (remaining[i][f] < frameThresh) k++ else k = 0
                    remaining[i][f] = 0f
                    if (f < BasicPitch.MAX_FREQ_IDX) remaining[i][f + 1] = 0f
                    if (f > 0) remaining[i][f - 1] = 0f
                    i++
                }
                val iEnd = i - 1 - k
                i = iMid - 1
                k = 0
                while (i > 0 && k < BasicPitch.ENERGY_TOL) {
                    if (remaining[i][f] < frameThresh) k++ else k = 0
                    remaining[i][f] = 0f
                    if (f < BasicPitch.MAX_FREQ_IDX) remaining[i][f + 1] = 0f
                    if (f > 0) remaining[i][f - 1] = 0f
                    i--
                }
                val iStart = i + 1 + k
                if (iEnd - iStart <= minLen) continue
                add(iStart, iEnd, f)
            }
        }
        return events.sortedWith(compareBy({ it.start }, { it.pitch }))
    }

    private val HARMONICS = setOf(12, 19, 24, 28)

    // regressione logistica "nota vera / nota falsa", stimata su GuitarSet: stessi pesi di chitarratab/transcribe.py
    private val GHOST_WEIGHTS = doubleArrayOf(4.0917, 8.2955, 0.4352, -17.0989, -4.4719, -10.7828, 0.4065, -0.4014, 1.1089, -4.5519, 1.3161, 0.469, 12.827)
    private const val GHOST_BIAS = -5.2061

    /** Con la sensibilità normale (soglia 0,6) vale 0,45; chi alza la sensibilità vuole più note. */
    fun strictness(onsetThresh: Double) = 0.45 * minOf(1.5, onsetThresh / 0.6)

    /** Toglie le note false: armoniche, tocchi, rumori delle dita. `strictness`: probabilità minima per tenerla. */
    fun clean(raw: List<Note>, strictness: Double = 0.45): List<Note> {
        if (raw.size < 2) return raw
        val notes = raw.sortedWith(compareBy({ it.start }, { it.pitch }))
        return notes.filterIndexed { i, n ->
            val around = notes.filter { kotlin.math.abs(it.start - n.start) < 1.5 }.map { it.vel }.sorted()
            val median = (around[(around.size - 1) / 2] + around[around.size / 2]) / 2
            var together = 0; var ringing = 0.0; var partial = 0.0; var ringingPartial = 0.0
            var before: Note? = null
            for ((j, m) in notes.withIndex()) {
                val harmonic = n.pitch - m.pitch in HARMONICS
                if (j != i && kotlin.math.abs(m.start - n.start) <= 0.045) {
                    together++
                    if (harmonic) partial = maxOf(partial, m.vel - n.vel)
                }
                if (m.start < n.start - 0.045 && m.end > n.start + 0.02) {
                    ringing = 1.0
                    if (harmonic) ringingPartial = maxOf(ringingPartial, m.vel - n.vel)
                }
                if (m.pitch == n.pitch && m.start < n.start) before = m
            }
            val b = before
            val repeated = if (b != null && n.start - b.end < 0.06) maxOf(0.0, b.vel - n.vel) else 0.0
            val strum = if (together >= 2) 1.0 else 0.0 // in una pennata le note interne sono piano ma vere
            val x = doubleArrayOf(n.vel, n.vel - median, kotlin.math.ln(n.end - n.start), partial, ringingPartial, repeated, if (together > 0) 1.0 else 0.0, ringing,
                n.pitch / 12.0, maxOf(0, n.pitch - 72) / 12.0, maxOf(0, 48 - n.pitch) / 12.0, strum, partial * strum)
            1 / (1 + kotlin.math.exp(-(x.indices.sumOf { x[it] * GHOST_WEIGHTS[it] } + GHOST_BIAS))) >= strictness
        }
    }
}
