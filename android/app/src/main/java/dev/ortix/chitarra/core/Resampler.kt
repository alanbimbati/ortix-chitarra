package dev.ortix.chitarra.core

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Ricampionamento con sinc finestrata (Kaiser), qualità vicina a quella di librosa. */
object Resampler {
    private const val ZEROS = 16
    private const val BETA = 8.6

    private fun bessel0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val q = x * x / 4
        for (k in 1..40) {
            term *= q / (k * k)
            sum += term
            if (term < 1e-12 * sum) break
        }
        return sum
    }

    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to) return x
        val ratio = to.toDouble() / from
        val cutoff = min(1.0, ratio) * 0.97 // passa-basso sotto la nuova Nyquist
        val outLen = floor(x.size * ratio).toInt()
        val out = FloatArray(outLen)
        val halfWidth = ZEROS / cutoff // in campioni d'ingresso
        val i0b = bessel0(BETA)
        // tabella della finestra per velocità
        val tableRes = 512
        val tableSize = (ZEROS * tableRes) + 2
        val kernel = DoubleArray(tableSize) { j ->
            val t = j.toDouble() / tableRes // in "zeri" (unità di cutoff)
            if (t > ZEROS) 0.0 else {
                val sinc = if (t == 0.0) 1.0 else sin(PI * t) / (PI * t)
                val r = t / ZEROS
                sinc * bessel0(BETA * sqrt(1 - r * r)) / i0b
            }
        }
        for (n in 0 until outLen) {
            val center = n / ratio
            val lo = kotlin.math.ceil(center - halfWidth).toInt().coerceAtLeast(0)
            val hi = floor(center + halfWidth).toInt().coerceAtMost(x.size - 1)
            var acc = 0.0
            for (i in lo..hi) {
                val t = kotlin.math.abs(i - center) * cutoff * tableRes
                val ti = t.toInt()
                if (ti >= tableSize - 1) continue
                val frac = t - ti
                val k = kernel[ti] * (1 - frac) + kernel[ti + 1] * frac
                acc += x[i] * k
            }
            out[n] = (acc * cutoff).toFloat()
        }
        return out
    }
}
