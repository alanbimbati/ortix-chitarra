package dev.ortix.chitarra.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** Tempo, griglia ritmica e quantizzazione (stesso algoritmo di chitarratab/rhythm.py). */
object Rhythm {
    /** Raggruppa gli attacchi vicini: (tempo, peso). Accordi e bassi pesano di più. */
    fun onsetClusters(notes: List<Note>, win: Double = 0.035): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        for (n in notes.sortedBy { it.start }) {
            val w = 0.5 + n.vel + (if (n.pitch < 52) 0.8 else 0.0)
            val last = out.lastOrNull()
            if (last != null && n.start - last[0] < win) {
                val tw = last[1]
                last[0] = (last[0] * tw + n.start * w) / (tw + w)
                last[1] = tw + w
            } else out.add(doubleArrayOf(n.start, w))
        }
        return out
    }

    fun estimatePeriod(on: List<DoubleArray>, loBpm: Double = 50.0, hiBpm: Double = 200.0): Double {
        val fs = 100.0
        val n = (on.maxOf { it[0] } * fs).toInt() + 50
        val x = DoubleArray(n)
        for (o in on) {
            val i = Math.rint(o[0] * fs).toInt()
            if (i in 0 until n) x[i] += o[1]
        }
        val k = DoubleArray(13) { exp(-0.5 * ((it - 6) / 2.0).let { v -> v * v }) }
        val y = DoubleArray(n)
        for (i in 0 until n) {
            var s = 0.0
            for (j in 0 until 13) {
                val idx = i + 6 - j
                if (idx in 0 until n) s += x[idx] * k[j]
            }
            y[i] = s
        }
        var bestLag = 50
        var best = -1.0
        for (lag in (fs * 60 / hiBpm).toInt()..(fs * 60 / loBpm).toInt()) {
            if (lag >= n) break
            var ac = 0.0
            for (i in 0 until n - lag) ac += y[i] * y[i + lag]
            val bpm = 60.0 * fs / lag
            val l2 = ln(bpm / 120.0) / ln(2.0)
            val score = ac * exp(-0.5 * l2 * l2)
            if (score > best) { best = score; bestLag = lag }
        }
        return bestLag / fs
    }

    private fun phaseScore(on: List<DoubleArray>, phi: Double, T: Double) =
        on.sumOf { it[1] * cos(2 * PI * (it[0] - phi) / T) }

    fun fitPhase(on: List<DoubleArray>, T: Double): Double {
        var best = 0.0
        var bestS = -1e18
        for (i in 0 until 64) {
            val phi = T * i / 64
            val s = phaseScore(on, phi, T)
            if (s > bestS) { bestS = s; best = phi }
        }
        return best
    }

    fun track(on: List<DoubleArray>, T0: Double, phi: Double, dur: Double, follow: Boolean): DoubleArray {
        val beats = ArrayList<Double>()
        beats.add(phi % T0)
        while (beats[0] - T0 > -0.3 * T0) beats.add(0, beats[0] - T0)
        beats[0] = maxOf(0.0, beats[0])
        var T = T0
        while (beats.last() < dur + T) {
            var pred = beats.last() + T
            if (follow) {
                var sw = 0.0
                var st = 0.0
                for (o in on) if (abs(o[0] - pred) < 0.12 * T) { sw += o[1]; st += o[0] * o[1] }
                if (sw > 0) pred += 0.6 * (st / sw - pred)
                T = (0.85 * T + 0.15 * (pred - beats.last())).coerceIn(0.85 * T0, 1.15 * T0)
            }
            beats.add(pred)
        }
        return beats.toDoubleArray()
    }

    fun beatGrid(notes: List<Note>, duration: Double, bpm: Double?, sub: Int = 4, beatsPerBar: Int = 4): Grid {
        val on = onsetClusters(notes)
        var T = when {
            bpm != null -> 60.0 / bpm
            on.size >= 8 -> estimatePeriod(on)
            else -> 0.5
        }
        val beats: DoubleArray
        if (on.size >= 8) {
            if (bpm == null) {
                var bestT = T
                var bestS = -1e18
                for (i in 0..40) {
                    val Tc = T * (0.96 + 0.08 * i / 40)
                    val s = phaseScore(on, fitPhase(on, Tc), Tc)
                    if (s > bestS) { bestS = s; bestT = Tc }
                }
                T = bestT
            }
            beats = track(on, T, fitPhase(on, T), duration, follow = bpm == null)
        } else {
            beats = generateSequence(0.0) { it + T }.takeWhile { it < duration + T }.toList().toDoubleArray()
        }
        val times = ArrayList<Double>()
        for (i in 0 until beats.size - 1) for (k in 0 until sub) times.add(beats[i] + (beats[i + 1] - beats[i]) * k / sub)
        times.add(beats.last())
        val ibis = (0 until beats.size - 1).map { beats[it + 1] - beats[it] }.sorted()
        val ibi = if (ibis.size % 2 == 1) ibis[ibis.size / 2] else (ibis[ibis.size / 2 - 1] + ibis[ibis.size / 2]) / 2
        return Grid(times.toDoubleArray(), beats, sub, (600.0 / ibi).roundToInt() / 10.0, beatsPerBar)
    }

    /** Porta le note sulla griglia e le raggruppa per attacco. Ritorna (slice, indice d'inizio della battuta 1). */
    fun quantize(notes: List<Note>, grid: Grid, pickupBeats: Int = 0): Pair<List<Slice>, Int> {
        if (notes.isEmpty()) return emptyList<Slice>() to 0
        val g = grid.times
        fun idx(t: Double): Int {
            var lo = 0
            var hi = g.size // searchsorted left
            while (lo < hi) { val m = (lo + hi) / 2; if (g[m] < t) lo = m + 1 else hi = m }
            val i = lo
            if (i == 0) return 0
            if (i >= g.size) return g.size - 1
            return if (g[i] - t < t - g[i - 1]) i else i - 1
        }
        val q = notes.map { n ->
            val on = idx(n.start)
            val off = maxOf(on + 1, idx(n.end))
            Triple(on, off - on, n)
        }
        val firstBeat = q.minOf { it.first } / grid.sub
        val start = maxOf(0, firstBeat - pickupBeats) * grid.sub
        val byOn = sortedMapOf<Int, MutableMap<Int, Pair<Int, Double>>>()
        for ((on, d, n) in q) {
            val slot = byOn.getOrPut(on - start) { mutableMapOf() }
            val prev = slot[n.pitch]
            if (prev == null || prev.second < n.vel) slot[n.pitch] = d to n.vel
        }
        val slices = byOn.filterKeys { it >= 0 }.map { (on, slot) ->
            val items = slot.entries.sortedBy { it.key }
            Slice(on, items.maxOf { it.value.first }, items.map { it.key }, items.map { it.value.second })
        }
        return slices to start
    }

    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    private fun corr(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average()
        var num = 0.0; var da = 0.0; var db = 0.0
        for (i in a.indices) { num += (a[i] - ma) * (b[i] - mb); da += (a[i] - ma) * (a[i] - ma); db += (b[i] - mb) * (b[i] - mb) }
        return if (da == 0.0 || db == 0.0) 0.0 else num / Math.sqrt(da * db)
    }

    /** Krumhansl-Schmuckler: (tonica, minore?, alterazioni in chiave) */
    fun estimateKey(slices: List<Slice>): Triple<Int, Boolean, Int> {
        val h = DoubleArray(12)
        for (s in slices) for ((p, v) in s.pitches.zip(s.vels)) h[p % 12] += s.dur * (0.5 + v)
        if (h.all { it == 0.0 }) return Triple(0, false, 0)
        var best = Triple(-2.0, 0, false)
        for (tonic in 0 until 12) for (minor in listOf(false, true)) {
            val prof = if (minor) MINOR else MAJOR
            val rolled = DoubleArray(12) { prof[((it - tonic) % 12 + 12) % 12] }
            val r = corr(h, rolled)
            if (r > best.first) best = Triple(r, tonic, minor)
        }
        val tonic = best.second
        val minor = best.third
        val relMajor = if (minor) (tonic + 3) % 12 else tonic
        val fifths = mapOf(0 to 0, 7 to 1, 2 to 2, 9 to 3, 4 to 4, 11 to 5, 6 to 6, 5 to -1, 10 to -2, 3 to -3, 8 to -4, 1 to -5)[relMajor]!!
        return Triple(tonic, minor, fifths)
    }
}
