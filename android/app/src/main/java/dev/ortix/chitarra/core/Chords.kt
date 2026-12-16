package dev.ortix.chitarra.core

import kotlin.math.ceil
import kotlin.math.sqrt

/** Un accordo: fondamentale (0 = Do) e qualità ("", "m", "7"…). */
data class Chord(val root: Int, val quality: String) {
    fun name(latin: Boolean) = (if (latin) Chords.NAMES_IT else Chords.NAMES_EN)[root] + quality
    fun transposed(n: Int) = Chord(Math.floorMod(root + n, 12), quality)
}

/** Accordi e tonalità dalla sequenza dei battiti (stesso algoritmo di chitarratab/chords.py). */
class Harmony(activation: Array<FloatArray>, notes: List<Note>, beats: DoubleArray) {
    private val n = beats.size - 1
    private val c = Array(n) { DoubleArray(12) }
    private val b = Array(n) { DoubleArray(12) }
    /** Un accordo per battito: 0-11 maggiori, 12-23 minori. */
    val seq: IntArray

    init {
        for (i in 0 until n) {
            val from = ceil(beats[i] / FRAME).toInt()
            val to = minOf(activation.size, ceil(beats[i + 1] / FRAME).toInt())
            for (f in from until to) for (p in 0 until 88) {
                val v = activation[f][p]
                if (v > 0.25f) c[i][(p + 21) % 12] += v * FRAME
            }
        }
        for (x in notes) if (x.pitch < 52) for (i in 0 until n) {
            val d = minOf(x.end, beats[i + 1]) - maxOf(x.start, beats[i])
            if (d > 0) b[i][x.pitch % 12] += minOf(d, 0.6) * (0.3 + x.vel)
        }
        seq = decode()
    }

    private fun decode(): IntArray {
        if (n <= 0) return IntArray(0)
        val e = Array(n) { i ->
            val out = DoubleArray(24)
            val tot = c[i].sum()
            if (tot > 0) {
                val w = DoubleArray(12) { c[i][it] / tot }
                val bs = b[i].sum() + 1e-9
                for (r in 0 until 12) for (q in 0..1)
                    out[r + 12 * q] = 1.05 * w[r] + w[(r + 4 - q) % 12] + 0.8 * w[(r + 7) % 12] + 0.3 * w[(r + 10) % 12] -
                        0.5 * w[(r + 3 + q) % 12] + BASS * (b[i][r] / bs)
            }
            out
        }
        var d = e[0].copyOf()
        val back = ArrayList<IntArray>()
        for (i in 1 until n) {
            val j = d.indices.maxBy { d[it] }
            val top = d[j] - SWITCH
            back.add(IntArray(24) { if (d[it] >= top) it else j })
            d = DoubleArray(24) { maxOf(d[it], top) + e[i][it] }
        }
        val out = IntArray(n)
        out[n - 1] = d.indices.maxBy { d[it] }
        for (i in n - 2 downTo 0) out[i] = back[i][out[i + 1]]
        return out
    }

    /** {indice di griglia: accordo} a ogni cambio; le melodie da sole non ricevono accordi. */
    fun track(slices: List<Slice>, start: Int, sub: Int): Map<Int, Chord> {
        if (slices.isEmpty()) return emptyMap()
        val harmonic = slices.filter { it.pitches.size >= 3 || it.pitches.min() < 55 }.map { (it.on + start) / sub }.toSet()
        val end = minOf(n, slices.maxOf { it.on + start } / sub + 1)
        val out = sortedMapOf<Int, Chord>()
        var last: Chord? = null
        var i = start / sub
        while (i < end) {
            var j = i
            while (j < end && seq[j] == seq[i]) j++
            last = if ((i until j).any { it in harmonic }) {
                val root = seq[i] % 12
                val w = DoubleArray(12) { k -> (i until j).sumOf { c[it][(k + root) % 12] } }
                Chord(root, Chords.quality(w, seq[i] >= 12)).also { if (it != last) out[i * sub - start] = it }
            } else null
            i = j
        }
        return out
    }

    /** (tonica, minore, alterazioni in chiave) */
    fun key(): Triple<Int, Boolean, Int> {
        val sounding = (0 until n).filter { c[it].sum() > 0 }
        if (sounding.isEmpty()) return Triple(0, false, 0)
        val h = DoubleArray(12) { p -> c.sumOf { it[p] } }
        var best = -9.0
        var tonic = 0
        var minor = 0
        for (t in 0 until 12) for (m in 0..1) {
            var r = corr(h, DoubleArray(12) { PROFILES[m][Math.floorMod(it - t, 12)] })
            if (seq[sounding.first()] == t + 12 * m) r += 0.1
            if (seq[sounding.last()] == t + 12 * m) r += 0.1
            if (r > best) { best = r; tonic = t; minor = m }
        }
        val fifths = intArrayOf(0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5)[(tonic + 3 * minor) % 12]
        return Triple(tonic, minor == 1, fifths)
    }

    private fun corr(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average()
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { ab += (a[i] - ma) * (b[i] - mb); aa += (a[i] - ma) * (a[i] - ma); bb += (b[i] - mb) * (b[i] - mb) }
        return ab / sqrt(aa * bb)
    }

    private companion object {
        const val FRAME = 256.0 / 22050
        const val SWITCH = 0.6
        const val BASS = 0.45
        val PROFILES = arrayOf(
            doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88),
            doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17),
        )
    }
}

object Chords {
    val NAMES_EN = listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    val NAMES_IT = listOf("Do", "Do#", "Re", "Mib", "Mi", "Fa", "Fa#", "Sol", "Lab", "La", "Sib", "Si")
    val QUALITIES = mapOf(
        "" to listOf(0, 4, 7), "m" to listOf(0, 3, 7), "5" to listOf(0, 7), "7" to listOf(0, 4, 7, 10), "maj7" to listOf(0, 4, 7, 11),
        "m7" to listOf(0, 3, 7, 10), "sus2" to listOf(0, 2, 7), "sus4" to listOf(0, 5, 7), "dim" to listOf(0, 3, 6),
    )

    /** Colore dell'accordo da 12 pesi ruotati sulla fondamentale. Nel dubbio resta il più semplice da suonare. */
    fun quality(w: DoubleArray, minor: Boolean): String {
        val t = maxOf(w.sum(), 1e-9)
        val c = DoubleArray(12) { w[it] / t }
        if (minor) return if (c[6] > 0.12 && c[7] < 0.04) "dim" else if (c[10] > 0.12) "m7" else "m"
        if (c[4] < 0.04 && maxOf(c[2], c[5]) > 0.15) return if (c[2] > c[5]) "sus2" else "sus4"
        if (c[4] < 0.02 && c[3] < 0.02) return "5"
        if (c[10] > 0.12 && c[10] > c[11]) return "7"
        return if (c[11] > 0.12) "maj7" else ""
    }

    /** Legge un nome scritto da questa app, in inglese o in italiano; il basso dopo la barra si ignora. */
    fun parse(name: String): Chord? {
        val s = name.substringBefore('/')
        for (names in listOf(NAMES_IT, NAMES_EN)) {
            val root = names.indices.filter { s.startsWith(names[it]) }.maxByOrNull { names[it].length } ?: continue
            val q = s.removePrefix(names[root])
            if (q in QUALITIES) return Chord(root, q)
            if (q == "add9") return Chord(root, "")
        }
        return null
    }
}
