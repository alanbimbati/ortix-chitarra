package dev.ortix.chitarra.core

import java.io.ByteArrayOutputStream

/** Tablatura ASCII, MusicXML (pentagramma + TAB) e MIDI. */
object Render {
    private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun stringLabels(opens: IntArray): List<String> {
        val names = opens.map { NOTE_NAMES[it % 12] }.toMutableList()
        names[names.size - 1] = names.last().lowercase()
        val w = names.maxOf { it.length }
        return names.map { it.padEnd(w) }
    }

    /** Fine (in sedicesimi) di ogni nota, chiave indice*16+corda: una corda smette di suonare quando ne parte un'altra sulla stessa corda. */
    fun ringing(slices: List<Slice>): Map<Long, Int> {
        val ends = HashMap<Long, Int>()
        val next = HashMap<Int, Int>()
        for (i in slices.indices.reversed()) {
            val s = slices[i]
            for ((st, _) in s.frets) {
                ends[i.toLong() * 16 + st] = minOf(s.on + s.dur, next[st] ?: (s.on + s.dur))
                next[st] = s.on
            }
        }
        return ends
    }

    fun tab(slices: List<Slice>, opens: IntArray, stepsPerBar: Int, chords: Map<Int, String>,
            barsPerLine: Int, header: String, tuning: IntArray): String {
        val nStr = opens.size
        val labels = stringLabels(tuning)
        val end = slices.maxOfOrNull { it.on + 1 } ?: 1
        val nBars = (end + stepsPerBar - 1) / stepsPerBar
        // (testo, la nota continua nel sedicesimo dopo); testo vuoto = la nota suona ancora
        val cells = HashMap<Long, Pair<String, Boolean>>()
        val ends = ringing(slices)
        for ((i, s) in slices.withIndex()) for ((st, f) in s.frets) {
            val end = ends[i.toLong() * 16 + st]!!
            cells[s.on.toLong() * 16 + st] = f.toString() to (end > s.on + 1)
            for (k in s.on + 1 until end) cells[k.toLong() * 16 + st] = "" to (k + 1 < end)
        }

        fun barBlock(b: Int): Pair<String, List<String>> {
            var chordLine = ""
            val lines = MutableList(nStr) { "" }
            for (k in 0 until stepsPerBar) {
                val step = b * stepsPerBar + k
                val col = (nStr - 1 downTo 0).map { cells[step.toLong() * 16 + it] }
                val w = maxOf(1, col.maxOf { it?.first?.length ?: 0 }) + 1
                val ch = chords[step]
                if (ch != null) chordLine = chordLine.padEnd(lines[0].length) + ch + " "
                for (i in col.indices) {
                    val c = col[i]
                    lines[i] += when {
                        c == null -> "-".repeat(w)
                        c.first.isNotEmpty() -> c.first.padEnd(w, if (c.second) '=' else '-') // attacco
                        else -> "=".repeat(w - 1) + if (c.second) "=" else "-"                  // la nota suona ancora
                    }
                }
            }
            return chordLine to lines
        }

        val sb = StringBuilder()
        if (header.isNotEmpty()) sb.append(header).append('\n')
        var first = 0
        while (first < nBars) {
            var chordRow = " ".repeat(labels[0].length)
            var rows = (0 until nStr).map { labels[nStr - 1 - it] + "|" }
            for (b in first until minOf(first + barsPerLine, nBars)) {
                val (ch, lines) = barBlock(b)
                val base = rows[0].length
                chordRow = chordRow.padEnd(base) + ch
                rows = rows.zip(lines).map { (r, l) -> "$r$l|" }
            }
            sb.append("[battuta ${first + 1}]\n")
            if (chordRow.isNotBlank()) sb.append(chordRow.trimEnd()).append('\n')
            rows.forEach { sb.append(it).append('\n') }
            sb.append('\n')
            first += barsPerLine
        }
        return sb.toString().trimEnd('\n') + "\n"
    }

    // ---------- MusicXML ----------
    private val SHARP = listOf("C" to 0, "C" to 1, "D" to 0, "D" to 1, "E" to 0, "F" to 0, "F" to 1, "G" to 0, "G" to 1, "A" to 0, "A" to 1, "B" to 0)
    private val FLAT = listOf("C" to 0, "D" to -1, "D" to 0, "E" to -1, "E" to 0, "F" to 0, "G" to -1, "G" to 0, "A" to -1, "A" to 0, "B" to -1, "B" to 0)
    private val TYPES = linkedMapOf(16 to ("whole" to false), 12 to ("half" to true), 8 to ("half" to false), 6 to ("quarter" to true),
        4 to ("quarter" to false), 3 to ("eighth" to true), 2 to ("eighth" to false), 1 to ("16th" to false))

    fun splitDuration(d0: Int): List<Int> {
        var d = d0
        val parts = ArrayList<Int>()
        for (v in TYPES.keys) while (d >= v) { parts.add(v); d -= v }
        return parts
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun pitchXml(p: Int, flats: Boolean): String {
        val (step, alter) = (if (flats) FLAT else SHARP)[p % 12]
        val a = if (alter != 0) "<alter>$alter</alter>" else ""
        return "<pitch><step>$step</step>$a<octave>${p / 12 - 1}</octave></pitch>"
    }

    private fun measureEvents(slices: List<Slice>, bar: Int, spb: Int): List<Triple<Int, Int, Slice?>> {
        val b0 = bar * spb; val b1 = (bar + 1) * spb
        val inside = slices.filter { it.on in b0 until b1 }
        val ev = ArrayList<Triple<Int, Int, Slice?>>()
        var pos = b0
        for ((i, s) in inside.withIndex()) {
            if (s.on > pos) ev.add(Triple(pos, s.on - pos, null))
            val nxt = if (i + 1 < inside.size) inside[i + 1].on else b1
            val d = maxOf(1, minOf(s.dur, nxt - s.on))
            ev.add(Triple(s.on, d, s))
            pos = s.on + d
        }
        if (pos < b1) ev.add(Triple(pos, b1 - pos, null))
        return ev
    }

    private fun notesXml(s: Slice?, dur: Int, flats: Boolean, nStrings: Int, tab: Boolean, tieStart: Boolean, tieStop: Boolean): String {
        val (t, dot) = TYPES[dur]!!
        val dots = if (dot) "<dot/>" else ""
        if (s == null) return "<note><rest/><duration>$dur</duration><voice>1</voice><type>$t</type>$dots</note>"
        val sb = StringBuilder()
        val pairs = s.frets.zip(s.pitches).sortedBy { it.second }
        for ((k, pr) in pairs.withIndex()) {
            val (sf, p) = pr
            val chord = if (k > 0) "<chord/>" else ""
            val ties = (if (tieStop) "<tie type=\"stop\"/>" else "") + (if (tieStart) "<tie type=\"start\"/>" else "")
            val tied = (if (tieStop) "<tied type=\"stop\"/>" else "") + (if (tieStart) "<tied type=\"start\"/>" else "")
            val tech = if (tab) "<technical><string>${nStrings - sf.first}</string><fret>${sf.second}</fret></technical>" else ""
            val notations = if (tied.isNotEmpty() || tech.isNotEmpty()) "<notations>$tied$tech</notations>" else ""
            val stem = if (tab) "<stem>none</stem>" else ""
            sb.append("<note>$chord${pitchXml(p, flats)}<duration>$dur</duration>$ties<voice>1</voice><type>$t</type>$dots$stem$notations</note>")
        }
        return sb.toString()
    }

    private fun part(slices: List<Slice>, nBars: Int, spb: Int, bpb: Int, flats: Boolean, fifths: Int, minor: Boolean,
                     opens: IntArray, capo: Int, tab: Boolean, bpm: Double, chords: Map<Int, String>): String {
        val sb = StringBuilder()
        val mode = if (minor) "minor" else "major"
        for (bar in 0 until nBars) {
            sb.append("<measure number=\"${bar + 1}\">")
            if (bar == 0) {
                sb.append("<attributes><divisions>4</divisions><key><fifths>$fifths</fifths><mode>$mode</mode></key>")
                sb.append("<time><beats>$bpb</beats><beat-type>4</beat-type></time>")
                if (tab) {
                    sb.append("<clef><sign>TAB</sign><line>5</line></clef><staff-details><staff-lines>${opens.size}</staff-lines>")
                    for ((i, o) in opens.withIndex()) {
                        val p = o - capo
                        val (st, a) = (if (flats) FLAT else SHARP)[p % 12]
                        sb.append("<staff-tuning line=\"${i + 1}\"><tuning-step>$st</tuning-step>")
                        if (a != 0) sb.append("<tuning-alter>$a</tuning-alter>")
                        sb.append("<tuning-octave>${p / 12 - 1}</tuning-octave></staff-tuning>")
                    }
                    if (capo > 0) sb.append("<capo>$capo</capo>")
                    sb.append("</staff-details>")
                } else {
                    sb.append("<clef><sign>G</sign><line>2</line><clef-octave-change>-1</clef-octave-change></clef>")
                }
                sb.append("</attributes>")
                if (!tab) {
                    val b = Math.round(bpm)
                    sb.append("<direction placement=\"above\"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>$b</per-minute></metronome></direction-type><sound tempo=\"$b\"/></direction>")
                    if (capo > 0) sb.append("<direction placement=\"above\"><direction-type><words>Capo $capo</words></direction-type></direction>")
                }
            }
            for ((start, dur, s) in measureEvents(slices, bar, spb)) {
                if (!tab && chords.containsKey(start))
                    sb.append("<direction placement=\"above\"><direction-type><words>${esc(chords[start]!!)}</words></direction-type></direction>")
                val parts = splitDuration(dur)
                for ((i, d) in parts.withIndex())
                    sb.append(notesXml(s, d, flats, opens.size, tab, s != null && i < parts.size - 1, s != null && i > 0))
            }
            sb.append("</measure>")
        }
        return sb.toString()
    }

    fun musicXml(slices: List<Slice>, opens: IntArray, capo: Int, spb: Int, bpb: Int, bpm: Double,
                 fifths: Int, minor: Boolean, chords: Map<Int, String>, title: String): String {
        val flats = fifths < 0
        val end = slices.maxOfOrNull { it.on + 1 } ?: 1
        val nBars = (end + spb - 1) / spb
        val staff = part(slices, nBars, spb, bpb, flats, fifths, minor, opens, capo, false, bpm, chords)
        val tabPart = part(slices, nBars, spb, bpb, flats, fifths, minor, opens, capo, true, bpm, chords)
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<!DOCTYPE score-partwise PUBLIC \"-//Recordare//DTD MusicXML 4.0 Partwise//EN\" \"http://www.musicxml.org/dtds/partwise.dtd\">\n" +
            "<score-partwise version=\"4.0\"><work><work-title>${esc(title)}</work-title></work>" +
            "<identification><encoding><software>Ortix Chitarra</software></encoding></identification>" +
            "<part-list><score-part id=\"P1\"><part-name>Chitarra</part-name><midi-instrument id=\"P1-I1\"><midi-program>26</midi-program></midi-instrument></score-part>" +
            "<score-part id=\"P2\"><part-name>TAB</part-name><midi-instrument id=\"P2-I1\"><midi-program>26</midi-program><volume>0</volume></midi-instrument></score-part></part-list>" +
            "<part id=\"P1\">$staff</part><part id=\"P2\">$tabPart</part></score-partwise>\n"
    }

    // ---------- MIDI ----------
    private fun vlq(out: ByteArrayOutputStream, v0: Long) {
        var v = v0
        val bytes = ArrayList<Int>()
        bytes.add((v and 0x7f).toInt()); v = v shr 7
        while (v > 0) { bytes.add(((v and 0x7f) or 0x80).toInt()); v = v shr 7 }
        for (b in bytes.asReversed()) out.write(b)
    }

    private fun chunk(out: ByteArrayOutputStream, id: String, data: ByteArray) {
        out.write(id.toByteArray())
        val n = data.size
        out.write(n ushr 24); out.write(n ushr 16 and 0xff); out.write(n ushr 8 and 0xff); out.write(n and 0xff)
        out.write(data)
    }

    /** MIDI con la mappa del tempo dei battiti rilevati: tick 0 = istante 0 dell'audio. */
    fun midi(slices: List<Slice>, grid: Grid, startIndex: Int, program: Int = 25): ByteArray {
        val ppq = 480
        val stepTicks = ppq / grid.sub
        val beats = grid.beats
        val lead = if (beats[0] > 0.01) ppq else 0

        val meta = ByteArrayOutputStream()
        vlq(meta, 0); meta.write(byteArrayOf(0xFF.toByte(), 0x58, 4, grid.beatsPerBar.toByte(), 2, 24, 8))
        val tempos = ArrayList<Pair<Int, Double>>()
        if (lead > 0) tempos.add(0 to beats[0])
        for (i in 0 until beats.size - 1) tempos.add(lead + i * ppq to beats[i + 1] - beats[i])
        var last = 0
        for ((tick, sec) in tempos) {
            val us = (maxOf(0.01, sec) * 1e6).toInt().coerceAtMost(0xFFFFFF)
            vlq(meta, (tick - last).toLong()); last = tick
            meta.write(byteArrayOf(0xFF.toByte(), 0x51, 3, (us shr 16).toByte(), (us shr 8 and 0xff).toByte(), (us and 0xff).toByte()))
        }
        vlq(meta, 0); meta.write(byteArrayOf(0xFF.toByte(), 0x2F, 0))

        val trk = ByteArrayOutputStream()
        val name = "Chitarra".toByteArray()
        vlq(trk, 0); trk.write(0xFF); trk.write(0x03); vlq(trk, name.size.toLong()); trk.write(name)
        vlq(trk, 0); trk.write(0xC0); trk.write(program)
        data class Ev(val t: Int, val kind: Int, val p: Int, val v: Int)
        val evs = ArrayList<Ev>()
        val ends = ringing(slices) // la nota dura quanto nella tab: si ferma se la sua corda suona un'altra nota
        for ((i, s) in slices.withIndex()) {
            val t0 = lead + (s.on + startIndex) * stepTicks
            for (k in s.pitches.indices) {
                val end = s.frets.getOrNull(k)?.let { ends[i.toLong() * 16 + it.first] } ?: (s.on + s.dur)
                evs.add(Ev(t0, 1, s.pitches[k], (30 + 97 * s.vels[k]).toInt().coerceIn(20, 127)))
                evs.add(Ev(lead + (end + startIndex) * stepTicks, 0, s.pitches[k], 0))
            }
        }
        evs.sortWith(compareBy({ it.t }, { it.kind }))
        last = 0
        for (e in evs) {
            vlq(trk, (e.t - last).toLong()); last = e.t
            trk.write(if (e.kind == 1) 0x90 else 0x80); trk.write(e.p); trk.write(e.v)
        }
        vlq(trk, 0); trk.write(byteArrayOf(0xFF.toByte(), 0x2F, 0))

        val out = ByteArrayOutputStream()
        chunk(out, "MThd", byteArrayOf(0, 1, 0, 2, (ppq shr 8).toByte(), (ppq and 0xff).toByte()))
        chunk(out, "MTrk", meta.toByteArray())
        chunk(out, "MTrk", trk.toByteArray())
        return out.toByteArray()
    }
}
