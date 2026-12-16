package dev.ortix.chitarra.core

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/** Decodifica qualsiasi audio supportato da Android (mp3, m4a, ogg, flac, wav, opus, mp4…) in stereo a 16 bit. */
object AudioDecoder {
    /** Con un file mono left e right sono lo stesso array. */
    class Pcm(val left: ShortArray, val right: ShortArray, val rate: Int) {
        fun mono() = FloatArray(left.size) { (left[it] + right[it]) / 65536f }
    }

    fun decode(ctx: Context, uri: Uri, maxSeconds: Int = 15 * 60, progress: (Double) -> Unit = {}): Pcm {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
        } catch (e: Exception) {
            ex.release()
            throw IllegalArgumentException("Non riesco ad aprire questo file audio. Prova a sceglierlo dal pulsante «Scegli una canzone».", e)
        }
        var track = -1
        for (i in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) { track = i; break }
        }
        require(track >= 0) { "Il file non contiene audio" }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatOut = false

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val maxSamples = maxSeconds.toLong() * rate
        // dalla durata dichiarata, per non raddoppiare la memoria strada facendo
        val expected = if (durUs > 0) minOf(maxSamples, durUs * rate / 1_000_000 + rate) else 1L shl 20
        var left = ShortArray(expected.toInt())
        var right = if (channels > 1) ShortArray(left.size) else left
        var n = 0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            if (durUs > 0) progress(ex.sampleTime.toDouble() / durUs)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floatOut = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val buf = codec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder())
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val frames = if (floatOut) info.size / 4 / channels else info.size / 2 / channels
                    if (channels > 1 && right === left) right = left.copyOf()
                    if (n + frames > left.size) {
                        val size = maxOf(left.size * 3 / 2, n + frames)
                        val mono = right === left
                        left = left.copyOf(size)
                        right = if (mono) left else right.copyOf(size)
                    }
                    if (floatOut) {
                        val fb = buf.asFloatBuffer()
                        for (f in 0 until frames) {
                            for (c in 0 until channels) {
                                val v = (fb.get() * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
                                if (c == 0) left[n] = v else if (c == 1) right[n] = v
                            }
                            n++
                        }
                    } else {
                        val sb = buf.asShortBuffer()
                        for (f in 0 until frames) {
                            for (c in 0 until channels) {
                                val v = sb.get()
                                if (c == 0) left[n] = v else if (c == 1) right[n] = v
                            }
                            n++
                        }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    if (n >= maxSamples) outputDone = true
                }
            }
        } finally {
            codec.stop(); codec.release(); ex.release()
        }
        val l = left.copyOf(n)
        return Pcm(l, if (right === left) l else right.copyOf(n), rate)
    }
}
