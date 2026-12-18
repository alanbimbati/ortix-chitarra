package dev.ortix.chitarra

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import dev.ortix.chitarra.core.AudioDecoder
import dev.ortix.chitarra.core.BasicPitch
import dev.ortix.chitarra.core.Options
import dev.ortix.chitarra.core.Pipeline
import dev.ortix.chitarra.core.VoiceModel

/** Una trascrizione alla volta, in un thread che sopravvive alla rotazione dello schermo. */
object Job {
    sealed class State {
        object Idle : State()
        class Running(val title: String, val stage: String, val fraction: Double) : State()
        class Done(val itemId: String) : State()
        class Failed(val message: String) : State()
    }

    @Volatile var state: State = State.Idle
        private set
    var listener: ((State) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private var model: BasicPitch? = null

    private fun post(s: State) {
        state = s
        main.post { listener?.invoke(s) }
    }

    fun consume() { if (state is State.Done || state is State.Failed) state = State.Idle }

    fun displayName(ctx: Context, uri: Uri): String {
        var name: String? = null
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        } catch (_: Exception) {}
        return (name ?: uri.lastPathSegment ?: "Canzone").substringBeforeLast('.')
    }

    /** Copia il brano accanto alla trascrizione; se non si può, si ascolta solo il MIDI. */
    private fun keepOriginal(ctx: Context, uri: Uri, item: Store.Item) {
        var name: String? = null
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        } catch (_: Exception) {}
        val ext = name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "audio"
        val f = java.io.File(item.dir, "originale.$ext")
        try {
            ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
        } catch (_: Exception) { f.delete() }
    }

    fun start(ctx: Context, uri: Uri, options: Options): Boolean {
        if (state is State.Running) return false
        val app = ctx.applicationContext
        val title = displayName(app, uri)
        post(State.Running(title, "Leggo il file", 0.0))
        Thread {
            try {
                val m = model ?: BasicPitch(app.assets.open("basic_pitch.onnx").readBytes()).also { model = it }
                val pcm = AudioDecoder.decode(app, uri) { post(State.Running(title, "Leggo il file", it)) }
                require(pcm.left.size > pcm.rate) { "Il file è troppo corto" }
                val t = Pipeline.transcribe(m, { VoiceModel(app.assets.open("spleeter_vocals.onnx").readBytes()) }, pcm, title, options) { stage, f ->
                    post(State.Running(title, stage, f))
                }
                val item = Store.save(app, t)
                keepOriginal(app, uri, item)
                post(State.Done(item.id))
            } catch (e: OutOfMemoryError) {
                post(State.Failed("Il brano è troppo lungo per la memoria del telefono: prova con un file più corto"))
            } catch (e: Throwable) {
                post(State.Failed(e.message ?: e.javaClass.simpleName))
            }
        }.apply { name = "trascrizione"; priority = Thread.NORM_PRIORITY }.start()
        return true
    }
}
