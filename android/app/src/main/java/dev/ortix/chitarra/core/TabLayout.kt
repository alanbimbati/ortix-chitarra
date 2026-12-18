package dev.ortix.chitarra.core

/** Legge la tablatura in testo e ritrova le colonne dei sedicesimi: funziona anche con le trascrizioni già salvate. */
class TabLayout(text: String, private val stepsPerBar: Int = 16) {
    /** Una colonna: `offsets` sono le posizioni nel testo, una per corda, larghe `width`. */
    class Step(val offsets: IntArray, val width: Int, val line: Int, val hasNote: Boolean)

    val steps = ArrayList<Step>()

    /** Fino alla 1.2 ogni battuta partiva con un trattino in più: si riconosce dalla legenda di allora. */
    private val skip = if (text.contains("un trattino = 1/16)")) 2 else 1

    init {
        val lines = text.split("\n")
        val starts = IntArray(lines.size)
        for (i in 1 until lines.size) starts[i] = starts[i - 1] + lines[i - 1].length + 1
        var i = 0
        var block = -1
        while (i < lines.size) {
            if (lines[i].startsWith("[battuta ")) { block++; i++; continue }
            if (block < 0 || !ROW.matches(lines[i])) { i++; continue }
            var end = i
            while (end < lines.size && ROW.matches(lines[end])) end++
            readBlock(lines.subList(i, end), starts.copyOfRange(i, end), block)
            i = end
        }
    }

    private fun readBlock(rows: List<String>, starts: IntArray, block: Int) {
        val bars = rows[0].indices.filter { rows[0][it] == '|' }
        for (b in 0 until bars.size - 1) {
            val cols = readBar(rows, bars[b] + skip, bars[b + 1]) ?: readBar(rows, bars[b] + 3 - skip, bars[b + 1]) ?: return
            for ((c, w, note) in cols) steps.add(Step(IntArray(rows.size) { starts[it] + c }, w, block, note))
        }
    }

    /** Le colonne (inizio, larghezza, c'è un tasto) della battuta, se partendo da `from` finiscono proprio sulla stanghetta. */
    private fun readBar(rows: List<String>, from: Int, bar: Int): List<Triple<Int, Int, Boolean>>? {
        val cols = ArrayList<Triple<Int, Int, Boolean>>()
        var c = from
        for (k in 0 until stepsPerBar) {
            if (c >= bar) return null
            var w = 1
            var note = false
            for (r in rows) {
                var d = 0
                while (c + d < r.length && r[c + d].isDigit()) d++
                if (d > 0) { note = true; w = maxOf(w, d) }
            }
            cols.add(Triple(c, w, note))
            c += w + 1
        }
        return if (c == bar) cols else null
    }

    private companion object { val ROW = Regex("^[A-Ga-g][#b]? *\\|[-=0-9].*\\|$") }
}

/** Istante (ms) di ogni tick del MIDI prodotto da Render.midi, per far scorrere il cursore. */
class MidiClock(private val data: ByteArray) {
    private val ppq = u(12) shl 8 or u(13)
    private val tempos = ArrayList<Pair<Long, Int>>() // (tick, microsecondi per semiminima)
    var firstNoteTick = 0L
        private set

    init {
        var p = 14
        var found = false
        while (p + 8 <= data.size) {
            val len = u(p + 4) shl 24 or (u(p + 5) shl 16) or (u(p + 6) shl 8) or u(p + 7)
            var q = p + 8
            val end = q + len
            var tick = 0L
            while (q < end) {
                var v = 0L
                while (true) { val b = u(q++); v = v shl 7 or (b and 0x7f).toLong(); if (b < 0x80) break }
                tick += v
                val st = u(q++)
                when {
                    st == 0xFF -> {
                        val type = u(q++)
                        val n = u(q++) // Render scrive solo meta-eventi più corti di 128 byte
                        if (type == 0x51) tempos.add(tick to (u(q) shl 16 or (u(q + 1) shl 8) or u(q + 2)))
                        q += n
                    }
                    st and 0xF0 == 0xC0 -> q += 1
                    else -> {
                        if (st and 0xF0 == 0x90 && !found) { firstNoteTick = tick; found = true }
                        q += 2
                    }
                }
            }
            p = end
        }
    }

    private fun u(i: Int) = data[i].toInt() and 0xff

    /** Tempo in ms dell'inizio di ogni colonna della tablatura. */
    fun stepTimes(layout: TabLayout, stepsPerBeat: Int = 4): IntArray {
        val first = layout.steps.indexOfFirst { it.hasNote }.coerceAtLeast(0)
        var seg = 0
        var us = 0.0 // microsecondi all'inizio del segmento di tempo corrente
        return IntArray(layout.steps.size) { i ->
            val tick = maxOf(0L, firstNoteTick + (i - first).toLong() * ppq / stepsPerBeat)
            while (seg + 1 < tempos.size && tempos[seg + 1].first <= tick) {
                us += (tempos[seg + 1].first - tempos[seg].first).toDouble() * tempos[seg].second / ppq
                seg++
            }
            val (t0, tempo) = tempos.getOrElse(seg) { 0L to 500_000 }
            ((us + (tick - t0).toDouble() * tempo / ppq) / 1000).toInt()
        }
    }
}
