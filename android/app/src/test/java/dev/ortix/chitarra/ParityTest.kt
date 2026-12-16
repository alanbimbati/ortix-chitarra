package dev.ortix.chitarra

import dev.ortix.chitarra.core.BasicPitch
import dev.ortix.chitarra.core.Chords
import dev.ortix.chitarra.core.Fretboard
import dev.ortix.chitarra.core.Grid
import dev.ortix.chitarra.core.Isolator
import dev.ortix.chitarra.core.MidiClock
import dev.ortix.chitarra.core.Note
import dev.ortix.chitarra.core.NoteCreation
import dev.ortix.chitarra.core.Parts
import dev.ortix.chitarra.core.Position
import dev.ortix.chitarra.core.Render
import dev.ortix.chitarra.core.Rhythm
import dev.ortix.chitarra.core.Slice
import dev.ortix.chitarra.core.TabLayout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Confronta il port Kotlin con la versione Python (dati in resources/fixture, da tests/dump_fixture.py). */
class ParityTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("fixture/$name")!!.readBytes()
    private val exp = JSONObject(String(res("expected.json")))
    private val std = intArrayOf(40, 45, 50, 55, 59, 64)

    private fun matrix(name: String, frames: Int): Array<FloatArray> {
        val fb = ByteBuffer.wrap(res(name)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return Array(frames) { FloatArray(88).also { r -> fb.get(r) } }
    }

    private fun notes(a: JSONArray) = (0 until a.length()).map {
        val r = a.getJSONArray(it); Note(r.getDouble(0), r.getDouble(1), r.getInt(2), r.getDouble(3))
    }

    private fun assertNotes(expected: List<Note>, actual: List<Note>) {
        assertEquals(expected.size, actual.size)
        for ((e, a) in expected.zip(actual)) {
            assertEquals(e.pitch, a.pitch)
            assertEquals(e.start, a.start, 1e-6)
            assertEquals(e.end, a.end, 1e-6)
            assertEquals(e.vel, a.vel, 1e-5)
        }
    }

    @Test fun noteCreationMatchesBasicPitch() {
        val n = exp.getInt("frames")
        val act = BasicPitch.Activations(matrix("note.f32", n), matrix("onset.f32", n))
        val raw = NoteCreation.toNotes(act, 0.6, 0.4, 60.0, BasicPitch.hz(39.5), BasicPitch.hz(84.5))
        assertNotes(notes(exp.getJSONArray("raw")), raw)
        assertNotes(notes(exp.getJSONArray("clean")), NoteCreation.clean(raw))
    }

    @Test fun gridChordsAndTabMatchPython() {
        val clean = notes(exp.getJSONArray("clean"))
        val grid = Rhythm.beatGrid(clean, exp.getDouble("duration"), null)
        val beats = exp.getJSONArray("beats")
        assertEquals(beats.length(), grid.beats.size)
        for (i in 0 until beats.length()) assertEquals(beats.getDouble(i), grid.beats[i], 1e-6)
        assertEquals(exp.getDouble("bpm"), grid.bpm, 1e-9)
        val (q, start) = Rhythm.quantize(clean, grid)
        assertEquals(exp.getInt("start"), start)
        val slices = Fretboard.assign(q, std)
        val ch = Chords.track(slices, 8, 16, false)
        val expCh = exp.getJSONObject("chords")
        assertEquals(expCh.keys().asSequence().associate { it.toInt() to expCh.getString(it) }, ch)
        val (tonic, minor, _) = Rhythm.estimateKey(slices)
        val header = "prova\nAccordatura: E A D G B e\nTempo: ${Math.round(grid.bpm)} BPM  Tonalità: ${Chords.NAMES_EN[tonic]}${if (minor) "m" else ""}  (4/4, un trattino = 1/16)\n"
        assertEquals(exp.getString("tab"), Render.tab(slices, std, 16, ch, 4, header, std))
    }

    @Test fun openEChordStaysInFirstPosition() {
        val s = Fretboard.assign(listOf(Slice(0, 4, listOf(40, 47, 52, 56, 59, 64), List(6) { 0.8 })), std)[0]
        assertEquals(listOf(0 to 0, 1 to 2, 2 to 2, 3 to 1, 4 to 0, 5 to 0), s.frets)
    }

    @Test fun durationsSplit() {
        assertEquals(listOf(6, 1), Render.splitDuration(7))
        assertEquals(listOf(16), Render.splitDuration(16))
    }

    @Test fun leadSplitMatchesPython() {
        val j = JSONObject(String(res("parts.json")))
        val n = notes(j.getJSONArray("notes"))
        val lead = j.getJSONArray("lead")
        val exp = (0 until lead.length()).map { lead.getBoolean(it) }
        assertTrue(exp.count { it } > 5)
        assertEquals(exp, Parts.leadFlags(n).toList())
    }

    @Test fun isolatorKeepsOrHalvesSignal() {
        val n = 60_000
        val l = ShortArray(n) { (8000 * sin(2 * PI * 440 * it / 44100)).toInt().toShort() }
        val r = ShortArray(n) { (4000 * sin(2 * PI * 1000 * it / 44100)).toInt().toShort() }
        // ai bordi il taglio a 11 kHz arrotonda l'attacco improvviso
        fun check(y: FloatArray, f: (Int) -> Double) { for (i in 100 until n - 100) assertEquals(f(i), y[i].toDouble(), 2e-3) }
        check(Isolator.isolate(l, r, Position.ALL, null)) { (l[it] + r[it]) / 65536.0 }
        check(Isolator.isolate(l, r, Position.SIDES, null)) { (l[it] - r[it]) / 65536.0 }
        // finta voce = metà dello spettro: resta l'altra metà
        val half = Isolator.isolate(l, r, Position.ALL, { m -> FloatArray(m.capacity()) { m.get(it) / 2 } })
        check(half) { (l[it] + r[it]) / 131072.0 }
        val left = Isolator.isolate(l, r, Position.LEFT, null)
        for (i in 5000 until n - 5000) assertEquals(l[i] / 32768.0, left[i].toDouble(), 5e-3)
    }

    @Test fun tabColumnsAndTimesComeBackFromText() {
        val frets = listOf(2 to listOf(0 to 3), 4 to listOf(1 to 12, 2 to 2), 5 to listOf(5 to 10), 31 to listOf(3 to 7), 32 to listOf(4 to 1))
        val slices = frets.map { (on, f) -> Slice(on, 1, f.map { std[it.first] + it.second }, f.map { 0.8 }, f) }
        val text = Render.tab(slices, std, 16, mapOf(0 to "Am"), 2, "E|-titolo\n", std)
        val t = TabLayout(text)
        assertEquals(48, t.steps.size)
        assertEquals(frets.map { it.first }, t.steps.indices.filter { t.steps[it].hasNote })
        for ((on, f) in frets) for ((string, fret) in f)
            assertTrue(text.startsWith("$fret-", t.steps[on].offsets[5 - string]))
        assertEquals(listOf(0, 0, 1), listOf(0, 31, 32).map { t.steps[it].line })

        val beats = DoubleArray(16) { 0.3 + it * 0.5 + if (it > 5) 0.1 else 0.0 }
        val times = (0 until 15).flatMap { b -> (0 until 4).map { beats[b] + (beats[b + 1] - beats[b]) * it / 4 } }.toDoubleArray()
        val ms = MidiClock(Render.midi(slices, Grid(times, beats, 4, 120.0, 4), 4)).stepTimes(t)
        for (i in 0 until 48) assertEquals(times[i + 4] * 1000, ms[i].toDouble(), 2.0)
    }
}
