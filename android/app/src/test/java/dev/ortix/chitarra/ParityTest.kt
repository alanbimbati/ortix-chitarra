package dev.ortix.chitarra

import dev.ortix.chitarra.core.BasicPitch
import dev.ortix.chitarra.core.Beat
import dev.ortix.chitarra.core.Chord
import dev.ortix.chitarra.core.ChordSheet
import dev.ortix.chitarra.core.Chords
import dev.ortix.chitarra.core.Fretboard
import dev.ortix.chitarra.core.Grid
import dev.ortix.chitarra.core.Harmony
import dev.ortix.chitarra.core.Isolator
import dev.ortix.chitarra.core.MidiClock
import dev.ortix.chitarra.core.Note
import dev.ortix.chitarra.core.NoteCreation
import dev.ortix.chitarra.core.Parts
import dev.ortix.chitarra.core.Position
import dev.ortix.chitarra.core.Render
import dev.ortix.chitarra.core.Rhythm
import dev.ortix.chitarra.core.Shapes
import dev.ortix.chitarra.core.Slice
import dev.ortix.chitarra.core.TabLayout
import dev.ortix.chitarra.core.Tunings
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
        val h = Harmony(matrix("note.f32", exp.getInt("frames")), clean, grid.beats)
        val slices = Fretboard.assign(q, std, shapesAt = { on -> h.seq[(on + start) / 4].let { c -> Shapes.of(Chord(c % 12, if (c >= 12) "m" else ""), std) } })
        val ch = h.track(slices, start, 4).mapValues { it.value.name(false) }
        val expCh = exp.getJSONObject("chords")
        assertEquals(expCh.keys().asSequence().associate { it.toInt() to expCh.getString(it) }, ch)
        val (tonic, minor, _) = h.key()
        val header = "prova\nAccordatura: E A D G B e\nTempo: ${Math.round(grid.bpm)} BPM  Tonalità: ${Chords.NAMES_EN[tonic]}${if (minor) "m" else ""}  (4/4, un trattino = 1/16, = la nota continua)\n"
        assertEquals(exp.getString("tab"), Render.tab(slices, std, 16, ch, 4, header, std))
    }

    @Test fun beatsFromAudioMatchPython() {
        val j = JSONObject(String(res("beat.json")))
        val pcm = ByteBuffer.wrap(res("beat.s16")).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val x = FloatArray(pcm.remaining()) { pcm.get(it) / 32768f }
        fun list(k: String) = j.getJSONArray(k).let { a -> DoubleArray(a.length()) { a.getDouble(it) } }
        assertEquals(j.getDouble("period"), Beat.period(Beat.envelope(x)), 1e-6)
        val heard = Beat.fromAudio(x)!!
        assertEquals(list("heard").toList(), heard.toList())
        val grid = Rhythm.beatGrid(notes(j.getJSONArray("notes")), x.size / 22050.0, null, heard = heard)
        val beats = list("beats")
        assertEquals(beats.size, grid.beats.size)
        for (i in beats.indices) assertEquals(beats[i], grid.beats[i], 1e-9)
        assertEquals(96.0, grid.bpm, 1.5)
        assertEquals(null, Beat.fromAudio(FloatArray(22050 * 10)))
    }

    @Test fun shapesMatchPython() {
        val a = JSONArray(String(res("shapes.json")))
        assertTrue(a.length() > 500)
        for (i in 0 until a.length()) {
            val r = a.getJSONArray(i)
            val t = r.getJSONArray(0).let { x -> IntArray(x.length()) { x.getInt(it) } }
            val e = r.getJSONArray(3).let { x -> (0 until x.length()).map { k -> x.getJSONArray(k).let { y -> (0 until y.length()).map { y.getInt(it) } } } }
            assertEquals("$r", e, Shapes.of(Chord(r.getInt(1), r.getString(2)), t))
        }
    }

    @Test fun chordSheetComesBackFromTab() {
        val drop = Tunings.ALL.getValue("Drop D (D A D G B E)")
        val slices = (0 until 80 step 4).map { Slice(it, 4, listOf(50), listOf(0.8), listOf(2 to 0)) }
        for ((latin, sep) in listOf(false to "Am", true to "Lam")) {
            val chords = mapOf(0 to Chord(9, "m"), 8 to Chord(5, "maj7"), 32 to Chord(0, ""), 64 to Chord(7, "7")).mapValues { it.value.name(latin) }
            assertEquals(sep, chords[0])
            val s = ChordSheet(Render.tab(slices, drop, 16, chords, 2, "x\nAccordatura: D A D G B e  Capo: 3\nTempo: 90 BPM\n", drop))
            assertEquals(listOf(listOf(Chord(9, "m"), Chord(5, "maj7")), emptyList(), listOf(Chord(0, "")), emptyList(), listOf(Chord(7, "7"))), s.bars)
            assertEquals(3, s.capo)
            assertEquals(drop.toList(), s.tuning.toList())
        }
        assertEquals(Chord(0, ""), Chords.parse("C/G"))
        // Sib Mib Fa: con il capotasto al 1° si suonano come La Re Mi
        assertEquals(1, Shapes.easiestCapo(listOf(Chord(10, ""), Chord(3, ""), Chord(5, "")), std))
        assertEquals(0, Shapes.easiestCapo(listOf(Chord(7, ""), Chord(0, ""), Chord(2, "")), std))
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

    @Test fun oldTabsWithTheExtraDashStillLineUp() {
        // fino alla 1.2: un trattino dopo ogni stanghetta, e colonne tutte larghe 1 (il caso che si confonde)
        val empty = "-" + "--".repeat(16) + "|"
        val rows = listOf("e", "B", "G", "D").map { "$it|$empty" } + "A|-----3-${"--".repeat(13)}|" + "E|$empty"
        val text = "x\nTempo: 90 BPM  Tonalità: Am  (4/4, un trattino = 1/16)\n\n[battuta 1]\n" + rows.joinToString("\n") + "\n"
        val t = TabLayout(text)
        assertEquals(16, t.steps.size)
        assertEquals(listOf(2), t.steps.indices.filter { t.steps[it].hasNote })
        assertEquals('3', text[t.steps[2].offsets[4]])
    }

    @Test fun sustainedNotesShowAndStopOnTheSameString() {
        val slices = listOf(Slice(0, 4, listOf(45), listOf(0.8), listOf(1 to 0)), Slice(4, 8, listOf(57), listOf(0.8), listOf(1 to 12)),
            Slice(8, 2, listOf(47), listOf(0.8), listOf(1 to 2)))
        val text = Render.tab(slices, std, 16, emptyMap(), 1, "", std)
        assertTrue(text, text.contains("\nA|0======-12======-2==-------------|\n"))
        val t = TabLayout(text)
        assertEquals(listOf(0, 4, 8), t.steps.indices.filter { t.steps[it].hasNote })
    }
}
