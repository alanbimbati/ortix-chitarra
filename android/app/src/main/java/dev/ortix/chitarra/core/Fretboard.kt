package dev.ortix.chitarra.core

import kotlin.math.abs

/** Diteggiatura: corda e tasto per ogni nota, minimizzando sforzo e spostamenti (Viterbi). */
object Fretboard {
    private const val MAX_CANDIDATES = 80

    fun foldIntoRange(p0: Int, lo: Int, hi: Int): Int {
        var p = p0
        while (p < lo) p += 12
        while (p > hi) p -= 12
        return p
    }

    private fun candidates(pitches: List<Int>, opens: IntArray, maxFret: Int, maxSpan: Int): List<List<Pair<Int, Int>>> {
        val opts = pitches.map { p -> opens.indices.map { s -> s to p - opens[s] }.filter { it.second in 0..maxFret } }
        if (opts.any { it.isEmpty() }) return emptyList()
        val order = pitches.indices.sortedBy { opts[it].size }
        val out = ArrayList<List<Pair<Int, Int>>>()
        fun rec(k: Int, used: Set<Int>, chosen: List<Pair<Int, Int>>, lo: Int, hi: Int) {
            if (out.size > 4000) return
            if (k == order.size) { out.add(chosen.sortedWith(compareBy({ it.first }, { it.second }))); return }
            for ((s, f) in opts[order[k]]) {
                if (s in used) continue
                var nlo = lo; var nhi = hi
                if (f > 0) {
                    nlo = minOf(lo, f); nhi = maxOf(hi, f)
                    if (nhi - nlo > maxSpan) continue
                }
                rec(k + 1, used + s, chosen + (s to f), nlo, nhi)
            }
        }
        rec(0, emptySet(), emptyList(), 99, -1)
        return out
    }

    /** `shapes`: forme dell'accordo in corso. Pesi scelti confrontando le corde con quelle vere di GuitarSet. */
    fun localCost(fing: List<Pair<Int, Int>>, shapes: List<List<Int>> = emptyList()): Double {
        val fretted = fing.map { it.second }.filter { it > 0 }
        var c = 0.0
        if (fretted.isNotEmpty()) {
            val span = fretted.max() - fretted.min()
            c += maxOf(0, span - 3) * 2.5
            c += 0.05 * fretted.min()
            c += maxOf(0, fretted.min() - 12) * 0.3
        }
        if (fing.size >= 3) {
            val strings = fing.map { it.first }
            c += 0.7 * ((strings.max() - strings.min() + 1) - strings.size)
        }
        val open = fing.filter { it.second == 0 }
        if (shapes.isEmpty()) return c + 0.5 * open.size
        val easiest = shapes.minOf { Shapes.difficulty(it) }
        // quanto esce dalla forma più vicina, preferendo le forme comode; la corda a vuoto va bene se è nella forma
        return c + shapes.minOf { sh ->
            2.0 * (1 - fing.count { (s, f) -> sh[s] == f } / fing.size.toDouble()) + 0.1 * (Shapes.difficulty(sh) - easiest) +
                open.sumOf { (s, _) -> if (sh[s] == 0) 0.1 else 0.5 }
        }
    }

    private fun position(f: List<Pair<Int, Int>>) = f.map { it.second }.filter { it > 0 }.minOrNull()

    private fun transition(a: List<Pair<Int, Int>>, b: List<Pair<Int, Int>>): Double {
        val pa = position(a)
        val pb = position(b)
        if (pa == null || pb == null) return 0.35 * maxOf(0, (pa ?: pb ?: 0) - 2) // corde a vuoto: mano in fondo al manico
        val d = abs(pa - pb)
        return 0.35 * d + if (d > 4) 1.5 else 0.0
    }

    fun assign(slices: List<Slice>, tuning: IntArray, capo: Int = 0, maxFret: Int = 20, maxSpan: Int = 5,
               shapesAt: (Int) -> List<List<Int>> = { emptyList() }): List<Slice> {
        val opens = IntArray(tuning.size) { tuning[it] + capo }
        val lo = opens.min()
        val hi = opens.max() + maxFret
        val playable = ArrayList<Pair<Slice, List<List<Pair<Int, Int>>>>>()
        val costs = ArrayList<List<Double>>()
        for (s in slices) {
            val best = LinkedHashMap<Int, Double>()
            for ((p, v) in s.pitches.zip(s.vels)) {
                val fp = foldIntoRange(p, lo, hi)
                best[fp] = maxOf(best[fp] ?: 0.0, v)
            }
            var items = best.entries.map { it.key to it.value }.sortedByDescending { it.second }.take(opens.size)
            var cands: List<List<Pair<Int, Int>>> = emptyList()
            while (items.isNotEmpty()) {
                cands = candidates(items.map { it.first }, opens, maxFret, maxSpan)
                if (cands.isNotEmpty()) break
                items = items.dropLast(1)
            }
            if (cands.isEmpty()) continue
            items = items.sortedBy { it.first }
            s.pitches = items.map { it.first }
            s.vels = items.map { it.second }
            val shapes = shapesAt(s.on)
            val costed = cands.map { localCost(it, shapes) to it }.sortedBy { it.first }.take(MAX_CANDIDATES)
            playable.add(s to costed.map { it.second })
            costs.add(costed.map { it.first })
        }
        if (playable.isEmpty()) return emptyList()
        var prevCost = costs[0]
        val back = ArrayList<IntArray>()
        for (i in 1 until playable.size) {
            val prevC = playable[i - 1].second
            val cur = DoubleArray(playable[i].second.size)
            val ptr = IntArray(cur.size)
            for ((ci, c) in playable[i].second.withIndex()) {
                var jb = 0; var vb = Double.MAX_VALUE
                for ((j, pc) in prevC.withIndex()) {
                    val v = prevCost[j] + transition(pc, c)
                    if (v < vb) { vb = v; jb = j }
                }
                cur[ci] = vb + costs[i][ci]; ptr[ci] = jb
            }
            prevCost = cur.toList(); back.add(ptr)
        }
        var k = prevCost.indices.minBy { prevCost[it] }
        val path = ArrayList<Int>(); path.add(k)
        for (ptr in back.asReversed()) { k = ptr[k]; path.add(k) }
        path.reverse()
        return playable.zip(path).map { (sc, k2) ->
            val (s, cands) = sc
            val vel = s.pitches.zip(s.vels).toMap()
            s.frets = cands[k2].sortedWith(compareBy({ it.first }, { it.second }))
            s.pitches = s.frets.map { opens[it.first] + it.second }
            s.vels = s.pitches.map { vel[it] ?: 0.5 }
            s
        }
    }
}
