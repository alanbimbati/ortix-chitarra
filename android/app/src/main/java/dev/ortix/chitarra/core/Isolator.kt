package dev.ortix.chitarra.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class Position(val label: String) {
    ALL("Tutto il mix"), SIDES("Ai lati, non al centro"), LEFT("A sinistra"), RIGHT("A destra")
}

/** Modello Spleeter (Deezer, MIT): dallo spettro del mix a quello della voce. */
class VoiceModel(bytes: ByteArray) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(bytes, OrtSession.SessionOptions())

    /** mag: [2 canali][1][512 frame][1024 bin], appiattito. */
    fun voice(mag: FloatBuffer): FloatArray {
        mag.rewind()
        val shape = longArrayOf(2, 1, Isolator.FRAMES.toLong(), Isolator.BINS.toLong())
        OnnxTensor.createTensor(env, mag, shape).use { t ->
            session.run(mapOf("x" to t)).use { r ->
                val fb = (r.get(0) as OnnxTensor).floatBuffer
                return FloatArray(fb.remaining()).also { fb.get(it) }
            }
        }
    }

    override fun close() { session.close() }
}

/** Toglie la voce e sceglie la posizione nello stereo (stesso algoritmo di chitarratab/voice.py). */
object Isolator {
    const val RATE = 44100
    const val N = 4096
    const val HOP = 1024
    const val BINS = 1024
    const val FRAMES = 512

    /** left e right a 44100 Hz -> mono. `voice` nullo = non toglie la voce. */
    fun isolate(left: ShortArray, right: ShortArray, position: Position, voice: ((FloatBuffer) -> FloatArray)?,
                progress: (Double) -> Unit = {}): FloatArray {
        if (position != Position.ALL) {
            var d = 0.0; var e = 0.0
            for (i in left.indices) {
                val l = left[i].toDouble(); val r = right[i].toDouble()
                d += (l - r) * (l - r); e += (l * l + r * r) / 2
            }
            require(sqrt(d) >= 0.02 * sqrt(e)) { "Questo brano è mono: scegli «${Position.ALL.label}» come posizione" }
        }
        val len = left.size
        val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
        val nFrames = (len + N + HOP) / HOP + 1
        val out = FloatArray(len)
        val acc = FloatArray(N)      // somma in corso delle finestre, parte dal frame attuale
        val norm = FloatArray(HOP)   // con Hann e salto N/4 la somma dei quadrati è costante a regime
        for (k in 0 until HOP) for (m in 0 until N / HOP) norm[k] += win[k + m * HOP] * win[k + m * HOP]
        val fft = Fft(N)
        val re = FloatArray(N); val im = FloatArray(N)
        val size = FRAMES * BINS
        val lr = FloatArray(size); val li = FloatArray(size); val rr = FloatArray(size); val ri = FloatArray(size)
        val mag = ByteBuffer.allocateDirect(2 * size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        var first = 0
        while (first < nFrames) {
            val count = minOf(FRAMES, nFrames - first)
            for (i in 0 until 2 * size) mag.put(i, 0f)
            for (f in 0 until count) {
                val pos = (first + f) * HOP - N
                // due FFT reali in una: sinistra nella parte reale, destra in quella immaginaria
                for (i in 0 until N) {
                    val p = pos + i
                    if (p in 0 until len) { re[i] = left[p] / 32768f * win[i]; im[i] = right[p] / 32768f * win[i] } else { re[i] = 0f; im[i] = 0f }
                }
                fft.forward(re, im)
                for (b in 0 until BINS) {
                    val c = (N - b) and (N - 1)
                    val o = f * BINS + b
                    lr[o] = (re[b] + re[c]) / 2; li[o] = (im[b] - im[c]) / 2
                    rr[o] = (im[b] + im[c]) / 2; ri[o] = (re[c] - re[b]) / 2
                    mag.put(o, hyp(lr[o], li[o])); mag.put(size + o, hyp(rr[o], ri[o]))
                }
            }
            val v = voice?.invoke(mag)
            for (f in 0 until count) {
                re.fill(0f); im.fill(0f)
                for (b in 0 until BINS) {
                    val o = f * BINS + b
                    val gl = if (v == null) 1f else (1 - v[o] / (mag.get(o) + 1e-6f)).coerceIn(0f, 1f)
                    val gr = if (v == null) 1f else (1 - v[size + o] / (mag.get(size + o) + 1e-6f)).coerceIn(0f, 1f)
                    val a = lr[o] * gl; val ai = li[o] * gl; val c = rr[o] * gr; val ci = ri[o] * gr
                    val x: Float; val y: Float
                    when (position) {
                        Position.ALL -> { x = (a + c) / 2; y = (ai + ci) / 2 }
                        Position.SIDES -> { x = (a - c) / 2; y = (ai - ci) / 2 }
                        Position.LEFT -> { val g = (1 - hyp(c, ci) / (hyp(a, ai) + 1e-6f)).coerceIn(0f, 1f); x = a * g; y = ai * g }
                        Position.RIGHT -> { val g = (1 - hyp(a, ai) / (hyp(c, ci) + 1e-6f)).coerceIn(0f, 1f); x = c * g; y = ci * g }
                    }
                    re[b] = x; im[b] = y
                    if (b > 0) { re[N - b] = x; im[N - b] = -y }
                }
                im[0] = 0f
                // FFT inversa = coniugata di quella diretta; il segnale è reale, basta la parte reale
                for (i in 0 until N) im[i] = -im[i]
                fft.forward(re, im)
                for (i in 0 until N) acc[i] += re[i] / N * win[i]
                val pos = (first + f) * HOP - N
                for (i in 0 until HOP) if (pos + i in 0 until len) out[pos + i] = acc[i] / norm[i]
                System.arraycopy(acc, HOP, acc, 0, N - HOP)
                acc.fill(0f, N - HOP, N)
            }
            first += count
            progress(first.toDouble() / nFrames)
        }
        return out
    }

    private fun hyp(a: Float, b: Float) = sqrt(a * a + b * b)
}

/** FFT complessa radix-2 sul posto. */
class Fft(private val n: Int) {
    private val c = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val s = FloatArray(n / 2) { -sin(2 * PI * it / n).toFloat() }
    private val rev = IntArray(n).also { r -> for (i in 1 until n) r[i] = (r[i shr 1] shr 1) or (if (i and 1 == 1) n shr 1 else 0) }

    fun forward(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var half = 1
        while (half < n) {
            val stride = n / (2 * half)
            var i = 0
            while (i < n) {
                for (k in 0 until half) {
                    val wr = c[k * stride]; val wi = s[k * stride]
                    val a = i + k; val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                }
                i += 2 * half
            }
            half *= 2
        }
    }
}
