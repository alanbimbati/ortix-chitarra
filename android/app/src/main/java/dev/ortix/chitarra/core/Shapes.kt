package dev.ortix.chitarra.core

/** Posizioni degli accordi (stesse forme e stesso ordine di chitarratab/shapes.py). Una forma ha un tasto per corda, -1 = muta. */
object Shapes {
    private val STANDARD = listOf(40, 45, 50, 55, 59, 64)
    private val OPEN = mapOf(
        (0 to "") to "x32010", (2 to "") to "xx0232", (4 to "") to "022100", (7 to "") to "320003", (9 to "") to "x02220",
        (2 to "m") to "xx0231", (4 to "m") to "022000", (9 to "m") to "x02210",
        (0 to "7") to "x32310", (2 to "7") to "xx0212", (4 to "7") to "020100", (7 to "7") to "320001", (9 to "7") to "x02020", (11 to "7") to "x21202",
        (0 to "maj7") to "x32000", (2 to "maj7") to "xx0222", (4 to "maj7") to "021100", (5 to "maj7") to "xx3210", (7 to "maj7") to "320002", (9 to "maj7") to "x02120",
        (2 to "m7") to "xx0211", (4 to "m7") to "020000", (9 to "m7") to "x02010",
        (2 to "sus2") to "xx0230", (9 to "sus2") to "x02200", (2 to "sus4") to "xx0233", (4 to "sus4") to "022200", (9 to "sus4") to "x02230",
        (4 to "5") to "022xxx", (9 to "5") to "x022xx", (2 to "5") to "xx023x",
    )
    private val MOVABLE = mapOf(
        "" to listOf(4 to "022100", 9 to "x02220"), "m" to listOf(4 to "022000", 9 to "x02210"), "7" to listOf(4 to "020100", 9 to "x02020"),
        "m7" to listOf(4 to "020000", 9 to "x02010"), "maj7" to listOf(4 to "0x110x", 9 to "x02120"), "sus4" to listOf(4 to "022200", 9 to "x02230"),
        "sus2" to listOf(9 to "x02200"), "5" to listOf(4 to "022xxx", 9 to "x022xx"), "dim" to listOf(9 to "x0121x"),
    )

    private fun parse(s: String, shift: Int = 0) = s.map { if (it == 'x') -1 else it - '0' + shift }

    /** 0 = comoda con corde a vuoto; cresce con barré, ampiezza e posizione alta. */
    fun difficulty(sh: List<Int>): Double {
        val fr = sh.filter { it > 0 }
        if (fr.isEmpty()) return 0.0
        val lo = fr.min()
        val barre = 0 !in sh && fr.count { it == lo } >= 2 && fr.size > 4
        return (if (barre) 2.0 else 0.0) + 0.3 * (lo - 1) + 0.5 * maxOf(0, fr.max() - lo - 2) + 0.1 * fr.size
    }

    private fun search(root: Int, quality: String, tuning: IntArray): List<List<Int>> {
        val pcs = Chords.QUALITIES.getValue(quality).map { (root + it) % 12 }.toSet()
        var best: List<Int>? = null
        var bestCost = Double.MAX_VALUE
        for (pos in 1 until 10) {
            val opts = tuning.map { o -> (listOf(0) + (pos until pos + 4)).filter { (o + it) % 12 in pcs } }
            for (skip in 0 until 3) {
                if (opts.drop(skip).any { it.isEmpty() }) continue
                val c = IntArray(tuning.size) { -1 }
                fun rec(s: Int) {
                    if (s < tuning.size) { for (f in opts[s]) { c[s] = f; rec(s + 1) }; return }
                    if ((tuning[skip] + c[skip]) % 12 != root) return
                    if ((skip until c.size).map { (tuning[it] + c[it]) % 12 }.toSet() != pcs) return
                    val fr = c.filter { it > 0 }
                    if (fr.size > 4 && !(0 !in c && fr.count { it == fr.min() } >= fr.size - 3)) return
                    val cost = difficulty(c.toList()) + 0.4 * skip
                    if (cost < bestCost - 1e-9) { bestCost = cost; best = c.toList() }
                }
                rec(skip)
            }
        }
        return listOfNotNull(best)
    }

    /** Forme per un accordo, dalla più comoda. `tuning`: corde a vuoto, capotasto compreso. */
    fun of(ch: Chord, tuning: IntArray): List<List<Int>> {
        val off = tuning[0] - STANDARD[0]
        if (tuning.map { it - off } != STANDARD) return search(ch.root, ch.quality, tuning)
        val r = Math.floorMod(ch.root - off, 12)
        val out = ArrayList<List<Int>>()
        OPEN[r to ch.quality]?.let { out.add(parse(it)) }
        for ((base, s) in MOVABLE.getValue(ch.quality)) {
            val up = Math.floorMod(r - base, 12)
            if (up != 0) parse(s, up).let { if (it !in out) out.add(it) }
        }
        return out.sortedBy { difficulty(it) }
    }

    /** Capotasto (0-7) con cui gli accordi del brano vengono più comodi. */
    fun easiestCapo(chords: List<Chord>, tuning: IntArray): Int = (0..7).minBy { capo ->
        val t = IntArray(tuning.size) { tuning[it] + capo }
        val cost = chords.groupingBy { it }.eachCount().entries.sumOf { (c, n) -> n * (of(c, t).firstOrNull()?.let(::difficulty) ?: 5.0) }
        cost / maxOf(1, chords.size) + 0.05 * capo
    }
}

/** Accordi battuta per battuta, accordatura e capotasto riletti dalla tab: vale anche per le trascrizioni già salvate. */
class ChordSheet(text: String) {
    val bars = ArrayList<List<Chord>>()
    val tuning: IntArray
    val capo = Regex("^Accordatura:.*Capo: (\\d+)", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)?.toInt() ?: 0
    val chords get() = bars.flatten()

    init {
        val lines = text.split("\n")
        val labels = Regex("^Accordatura: ([A-Ga-g#b ]+?)(?:  Capo.*)?$", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)?.trim()
        tuning = Tunings.ALL.values.firstOrNull { t -> Render.stringLabels(t).joinToString(" ") { it.trim() } == labels } ?: Tunings.ALL.values.first()
        for (i in 0 until lines.size - 2) {
            if (!lines[i].startsWith("[battuta ")) continue
            val named = !ROW.containsMatchIn(lines[i + 1])
            val row = lines[if (named) i + 2 else i + 1]
            val starts = row.indices.filter { row[it] == '|' }.dropLast(1)
            val found = List(starts.size) { ArrayList<Chord>() }
            if (named) for (m in Regex("\\S+").findAll(lines[i + 1])) {
                val bar = starts.indexOfLast { it < m.range.first }.coerceAtLeast(0)
                Chords.parse(m.value)?.let { found[bar].add(it) }
            }
            bars.addAll(found)
        }
    }

    private companion object { val ROW = Regex("^[A-Ga-g][#b]? *\\|[-=0-9]") }
}
