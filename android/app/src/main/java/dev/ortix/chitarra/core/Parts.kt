package dev.ortix.chitarra.core

import kotlin.math.abs

enum class Part(val label: String, val suffix: String) {
    ALL("Tutte insieme", ""),
    LEAD("Solo la solista (melodia, assolo)", " - solista"),
    RHYTHM("Solo la ritmica (accordi)", " - ritmica"),
}

/** Divide le note tra solista e ritmica (stesso algoritmo di chitarratab/parts.py). */
object Parts {
    fun select(notes: List<Note>, part: Part): List<Note> {
        if (part == Part.ALL) return notes
        val lead = leadFlags(notes)
        return notes.filterIndexed { i, _ -> lead[i] == (part == Part.LEAD) }
    }

    /** Catena di note, al massimo una per attacco, che sta sopra l'accompagnamento. Note ordinate per (inizio, altezza). */
    fun leadFlags(notes: List<Note>, win: Double = 0.05): BooleanArray {
        val clusters = ArrayList<MutableList<Int>>()
        for ((i, n) in notes.withIndex()) {
            val last = clusters.lastOrNull()
            if (last != null && n.start - notes[last[0]].start <= win) last.add(i) else clusters.add(mutableListOf(i))
        }
        // accompagnamento: le note degli accordi, tolta la più acuta che può essere l'assolo
        val chordal = clusters.filter { it.size >= 3 }.flatMap { cl -> cl.sortedBy { notes[it].pitch }.dropLast(1).map { notes[it] } }
        val best = DoubleArray(notes.size)
        val prev = IntArray(notes.size) { -1 }
        val owner = IntArray(notes.size)
        for ((ci, cl) in clusters.withIndex()) {
            val top = cl.maxOf { notes[it].pitch }
            for (i in cl) {
                owner[i] = ci
                val n = notes[i]
                val near = chordal.filter { abs(it.start - n.start) <= 2.0 }
                var s = if (near.isNotEmpty()) {
                    val w = near.sumOf { it.vel }
                    val center = near.sumOf { it.pitch * it.vel } / w
                    0.5 * (n.vel - w / near.size) + (0.06 * (n.pitch - center - 7)).coerceIn(-0.6, 0.6)
                } else if (n.pitch == top) 0.3 else -0.3 // nessun accordo intorno: la linea è la nota più acuta
                if (cl.size >= 3) {
                    val below = cl.map { notes[it].pitch }.filter { it < n.pitch }.maxOrNull()
                    if (top > n.pitch || (below != null && n.pitch - below <= 5)) s -= 0.5 // è dentro un accordo
                }
                best[i] = s
                for (pc in maxOf(0, ci - 8) until ci) for (j in clusters[pc]) {
                    if (n.start - notes[j].start > 2.0) continue
                    val v = best[j] + s - 0.04 * maxOf(0, abs(n.pitch - notes[j].pitch) - 4)
                    if (v > best[i]) { best[i] = v; prev[i] = j }
                }
            }
        }
        // catene dalla migliore in giù: un assolo può fermarsi e riprendere
        val flags = BooleanArray(notes.size)
        val used = BooleanArray(notes.size)
        val taken = HashSet<Int>()
        for (k in notes.indices.sortedWith(compareBy({ -best[it] }, { it }))) {
            if (best[k] <= 0.6 || used[k]) continue
            var i = k
            while (i >= 0 && !used[i]) {
                used[i] = true
                if (taken.add(owner[i])) flags[i] = true
                i = prev[i]
            }
        }
        return flags
    }
}
