package dev.ortix.chitarra.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Battiti dall'audio originale (stesso algoritmo di chitarratab/beat.py). */
object Beat {
    private const val SR = 22050
    private const val N = 1024
    private const val HOP = 256
    private const val BANDS = 40
    private const val FPS = SR.toDouble() / HOP

    /** Forza degli attacchi per frame, da un segnale mono a 22050 Hz. */
    fun envelope(x: FloatArray): DoubleArray {
        fun mel(f: Double) = 2595 * log10(1 + f / 700)
        val half = N / 2
        val n = (x.size + half + N - N) / HOP + 1
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
        val lo = mel(30.0); val hi = mel(10000.0)
        val e = DoubleArray(BANDS + 2) { 700 * (10.0.pow((lo + (hi - lo) * it / (BANDS + 1)) / 2595) - 1) }
        val fb = Array(BANDS) { b ->
            DoubleArray(half + 1) { k ->
                val f = k.toDouble() * SR / N
                max(0.0, min((f - e[b]) / (e[b + 1] - e[b]), (e[b + 2] - f) / (e[b + 2] - e[b + 1])))
            }
        }
        val from = IntArray(BANDS) { b -> fb[b].indexOfFirst { it > 0 }.coerceAtLeast(0) }
        val to = IntArray(BANDS) { b -> fb[b].indexOfLast { it > 0 } }
        val fft = Fft(N)
        val re = FloatArray(N); val im = FloatArray(N)
        val p = FloatArray(n * BANDS)
        var top = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            for (j in 0 until N) {
                val q = i * HOP + j - half
                re[j] = if (q in x.indices) (x[q] * win[j]).toFloat() else 0f
                im[j] = 0f
            }
            fft.forward(re, im)
            for (b in 0 until BANDS) {
                var s = 0.0
                for (k in from[b]..to[b]) s += fb[b][k] * (re[k].toDouble() * re[k] + im[k].toDouble() * im[k])
                val v = (10 * log10(max(s, 1e-10))).toFloat()
                p[i * BANDS + b] = v
                if (v > top) top = v
            }
        }
        val floor = top - 80
        val d = DoubleArray(n)
        for (i in 1 until n) {
            var s = 0.0
            for (b in 0 until BANDS) s += max(0f, max(p[i * BANDS + b], floor) - max(p[(i - 1) * BANDS + b], floor))
            d[i] = s / BANDS
        }
        // toglie la media locale (±0,5 s)
        val w = (FPS / 2).toInt()
        val c = DoubleArray(n + 1)
        for (i in 0 until n) c[i + 1] = c[i] + d[i]
        val out = DoubleArray(n) {
            val a = max(0, it - w); val b = min(n, it + w + 1)
            max(0.0, d[it] - (c[b] - c[a]) / (b - a))
        }
        val sd = std(out)
        return if (sd > 1e-6) DoubleArray(n) { out[it] / sd } else DoubleArray(n)
    }

    private fun std(x: DoubleArray): Double { val m = x.average(); return sqrt(x.sumOf { (it - m) * (it - m) } / x.size) }

    /** Frame per battito. Premia i periodi che si dividono in due: la griglia è in sedicesimi. */
    fun period(env: DoubleArray, lo: Double = 50.0, hi: Double = 200.0): Double {
        val n = env.size
        val maxLag = min(n - 1, (4 * 60 * FPS / lo).toInt() + 2)
        val m = env.average()
        val ac = DoubleArray(maxLag + 1) { k ->
            var s = 0.0
            for (i in 0 until n - k) s += (env[i] - m) * (env[i + k] - m)
            s / (n - k)
        }
        fun at(v: Double): Double {
            if (v > maxLag) return 0.0
            val i = v.toInt()
            return if (i == maxLag) ac[i] else ac[i] + (ac[i + 1] - ac[i]) * (v - i)
        }
        var bestLag = 0.0
        var best = -1.0
        for (i in 0 until 600) {
            val bpm = exp(ln(lo) + (ln(hi) - ln(lo)) * i / 599)
            val lag = 60 * FPS / bpm
            val oct = ln(bpm / 120) / ln(2.0)
            val s = max(0.0, at(lag) + at(lag / 2) + 0.25 * at(4 * lag)) * exp(-0.5 * oct * oct)
            if (s > best) { best = s; bestLag = lag }
        }
        return bestLag
    }

    /** Sequenza di battiti (s) che cade sugli attacchi forti restando vicina al periodo T (frame). */
    fun track(env: DoubleArray, T: Double, tight: Double = 100.0): DoubleArray {
        val n = env.size
        val r = T.toInt()
        val k = DoubleArray(2 * r + 1) { val v = (it - r) * 32 / T; exp(-0.5 * v * v) }
        val ls = DoubleArray(n) { i ->
            var s = 0.0
            for (j in max(0, i - r)..min(n - 1, i + r)) s += env[j] * k[i - j + r]
            s
        }
        val sd = std(ls) + 1e-9
        val far = Math.rint(2 * T).toInt()
        val near = Math.rint(T / 2).toInt()
        val pen = DoubleArray(far + 1) { if (it < near) 0.0 else tight * ln(it / T).pow(2) }
        val score = DoubleArray(n)
        val prev = IntArray(n) { -1 }
        for (i in 0 until n) {
            var best = 0.0
            for (g in min(far, i) downTo near) {
                val s = score[i - g] - pen[g]
                if (s > best) { best = s; prev[i] = i - g }
            }
            score[i] = best + ls[i] / sd
        }
        var i = n - 1
        for (j in n - 1 downTo max(0, n - 1 - r)) if (score[j] > score[i]) i = j
        val out = ArrayList<Double>()
        while (i >= 0) { out.add(i / FPS); i = prev[i] }
        return out.reversed().toDoubleArray()
    }

    /** Tempi (s) dei battiti, o null se l'audio è troppo corto o senza attacchi. */
    fun fromAudio(x: FloatArray): DoubleArray? {
        val env = envelope(x)
        if (env.size < 6 * FPS || env.all { it == 0.0 }) return null
        return track(env, period(env)).takeIf { it.size >= 4 }
    }

    /** Accosta i battiti agli attacchi delle note e li estende da 0 alla fine del brano. */
    fun snap(beats: DoubleArray, on: List<DoubleArray>, dur: Double): DoubleArray {
        val T = Rhythm.median(beats)
        val out = ArrayList<Double>()
        for (b in beats) {
            var sw = 0.0
            var st = 0.0
            for (o in on) if (abs(o[0] - b) < 0.1 * T) { sw += o[1]; st += o[0] * o[1] }
            out.add(if (sw > 0) b + 0.6 * (st / sw - b) else b)
        }
        while (out[0] - T > -0.3 * T) out.add(0, out[0] - T)
        out[0] = max(0.0, out[0])
        while (out.last() < dur + T) out.add(out.last() + T)
        return out.toDoubleArray()
    }
}
