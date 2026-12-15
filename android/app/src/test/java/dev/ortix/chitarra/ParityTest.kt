package dev.ortix.chitarra

import dev.ortix.chitarra.core.BasicPitch
import dev.ortix.chitarra.core.Chords
import dev.ortix.chitarra.core.Fretboard
import dev.ortix.chitarra.core.Note
import dev.ortix.chitarra.core.NoteCreation
import dev.ortix.chitarra.core.Render
import dev.ortix.chitarra.core.Rhythm
import dev.ortix.chitarra.core.Slice
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
}
