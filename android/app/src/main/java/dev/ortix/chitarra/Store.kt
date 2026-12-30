package dev.ortix.chitarra

import android.content.Context
import dev.ortix.chitarra.core.Mirror
import dev.ortix.chitarra.core.Transcription
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Trascrizioni salvate in files/trascrizioni/<id>/ */
object Store {
    class Item(val id: String, val dir: File, val title: String, val created: Long, val bpm: Double, val key: String, val chords: List<String>) {
        val xml get() = File(dir, "$safeName.musicxml")
        val midi get() = File(dir, "$safeName.mid")
        val tabFile get() = File(dir, "$safeName.tab.txt")
        /** Copia del brano, per ascoltarlo al posto del MIDI (solo nelle trascrizioni dalla 1.3). */
        val original get() = dir.listFiles()?.firstOrNull { it.name.startsWith("originale.") }
        private val safeName get() = Mirror.safeName(title)
    }

    /** Trascrizioni tolte altrove, e i segni di quelle tolte qui. */
    fun removed(ctx: Context) = File(ctx.filesDir, "rimosse")

    fun root(ctx: Context) = File(ctx.filesDir, "trascrizioni").apply { mkdirs() }

    fun save(ctx: Context, t: Transcription): Item {
        val id = System.currentTimeMillis().toString()
        val dir = File(root(ctx), id).apply { mkdirs() }
        val meta = JSONObject()
            .put("title", t.title).put("created", id.toLong()).put("bpm", t.bpm).put("key", t.key)
            .put("chords", JSONArray(t.chords)).put("notes", t.noteCount)
        val item = Item(id, dir, t.title, id.toLong(), t.bpm, t.key, t.chords)
        item.tabFile.writeText(t.tab)
        item.xml.writeText(t.musicXml)
        item.midi.writeBytes(t.midi)
        // per ultimo: finché manca, la trascrizione non esiste per nessuno
        File(dir, "meta.json").writeText(meta.toString())
        Widgets.refresh(ctx)
        return item
    }

    fun load(dir: File): Item? = try {
        val m = JSONObject(File(dir, "meta.json").readText())
        val ch = m.optJSONArray("chords") ?: JSONArray()
        Item(dir.name, dir, m.getString("title"), m.getLong("created"), m.optDouble("bpm", 0.0), m.optString("key"),
            (0 until ch.length()).map { ch.getString(it) })
    } catch (e: Exception) { null }

    fun get(ctx: Context, id: String) = load(File(root(ctx), id))

    fun all(ctx: Context): List<Item> =
        (root(ctx).listFiles() ?: emptyArray()).mapNotNull { load(it) }.sortedByDescending { it.created }

    fun delete(ctx: Context, item: Item) {
        // il segno prima, così la cartella in comune non la rimette mentre si cancella
        Mirror.forget(removed(ctx), item.id)
        item.dir.deleteRecursively()
        Widgets.refresh(ctx)
    }
}
