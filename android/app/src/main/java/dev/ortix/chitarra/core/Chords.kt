package dev.ortix.chitarra.core

object Chords {
    val NAMES_EN = listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    val NAMES_IT = listOf("Do", "Do#", "Re", "Mib", "Mi", "Fa", "Fa#", "Sol", "Lab", "La", "Sib", "Si")

    private val QUALITIES = listOf(
        Triple("", listOf(0, 4, 7), 0.0),
        Triple("m", listOf(0, 3, 7), 0.0),
        Triple("5", listOf(0, 7), 0.15),
        Triple("7", listOf(0, 4, 7, 10), 0.25),
        Triple("maj7", listOf(0, 4, 7, 11), 0.3),
        Triple("m7", listOf(0, 3, 7, 10), 0.25),
        Triple("sus2", listOf(0, 2, 7), 0.3),
        Triple("sus4", listOf(0, 5, 7), 0.3),
        Triple("dim", listOf(0, 3, 6), 0.4),
        Triple("add9", listOf(0, 2, 4, 7), 0.4),
    )

    fun name(weights: DoubleArray, bassPc: Int?, latin: Boolean): String? {
        val total = weights.sum()
        if (total <= 0 || weights.count { it > 0.05 * total } < 2) return null
        var best: Pair<Int, String>? = null
        var bestScore = -1e9
        for (root in 0 until 12) for ((q, ivs, pen) in QUALITIES) {
            val pcs = ivs.map { (root + it) % 12 }.toSet()
            val inside = pcs.sumOf { weights[it] }
            val missing = pcs.count { weights[it] < 0.03 * total }
            var score = inside / total - 0.5 * (total - inside) / total - 0.25 * missing - pen * 0.3
            if (root == bassPc) score += 0.15
            if (score > bestScore) { best = root to q; bestScore = score }
        }
        if (bestScore < 0.35 || best == null) return null
        val names = if (latin) NAMES_IT else NAMES_EN
        var n = names[best.first] + best.second
        if (bassPc != null && bassPc != best.first && weights[bassPc] > 0) n += "/" + names[bassPc]
        return n
    }

    /** {indice griglia: nome} quando l'accordo cambia (finestre di 2 battiti). */
    fun track(slices: List<Slice>, stepsPerWindow: Int, stepsPerBar: Int, latin: Boolean): Map<Int, String> {
        if (slices.isEmpty()) return emptyMap()
        val end = slices.maxOf { it.on + it.dur }
        val barLow = HashMap<Int, Int>()
        for (s in slices) {
            val b = s.on / stepsPerBar
            barLow[b] = minOf(barLow[b] ?: 999, s.pitches.min())
        }
        val out = sortedMapOf<Int, String>()
        var last: String? = null
        var w0 = 0
        while (w0 < end) {
            val w1 = w0 + stepsPerWindow
            val weights = DoubleArray(12)
            var low: Int? = null
            var harmonic = false
            for (s in slices) {
                val a = maxOf(s.on, w0); val b = minOf(s.on + s.dur, w1)
                if (b <= a) continue
                harmonic = harmonic || s.pitches.size >= 3 || s.pitches.min() < 55
                for ((p, v) in s.pitches.zip(s.vels)) {
                    weights[p % 12] += (b - a) * (0.3 + v)
                    low = if (low == null) p else minOf(low, p)
                }
            }
            if (!harmonic) { last = null; w0 = w1; continue }
            val bass = if (low != null && low == barLow[w0 / stepsPerBar]) low % 12 else null
            val n = name(weights, bass, latin)
            if (n != null && n != last) { out[w0] = n; last = n }
            w0 = w1
        }
        return out
    }
}
