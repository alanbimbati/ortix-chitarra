package dev.ortix.chitarra.core

import org.json.JSONObject
import java.io.File

/** La cartella in comune, vista come sottocartelle di file piccoli. */
interface Folder {
    /** Nomi di tutto ciò che c'è in cima, anche nascosto; null se la cartella non si raggiunge. */
    fun list(): List<String>?
    fun read(dir: String, file: String): ByteArray?
    fun write(dir: String, file: String, bytes: ByteArray)
    fun delete(dir: String)
}

/**
 * Tiene uguali la copia di lavoro (`cache/<id>/`) e la cartella in comune. Le trascrizioni non
 * cambiano dopo il salvataggio: ci sono solo da copiare e da togliere. La copia del brano
 * originale resta sempre e solo nella copia di lavoro.
 */
object Mirror {
    private const val META = "meta.json"
    /** Nella copia di lavoro: in quale cartella in comune la trascrizione è già stata verificata. */
    private const val MARK = ".cartella"
    /** La cartella può essere condivisa con altri: niente file enormi in memoria. */
    const val MAX_BYTES = 5_000_000
    private val NAMED = Regex("""\((\d{1,18})\)$""")

    fun safeName(title: String) =
        title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60).ifBlank { "trascrizione" }

    private fun files(title: String) = safeName(title).let { listOf("$it.tab.txt", "$it.musicxml", "$it.mid") }

    private fun title(meta: ByteArray): String? = try {
        JSONObject(String(meta)).let { it.getLong("created"); it.getString("title") }
    } catch (e: Exception) { null }

    /** Segna una trascrizione eliminata qui, così non torna dalla cartella. */
    fun forget(removed: File, id: String) {
        removed.mkdirs()
        File(removed, "$id.tolta").createNewFile()
    }

    /** Vero se la copia di lavoro è cambiata. [key] identifica la cartella (il suo percorso). */
    fun sync(cache: File, removed: File, folder: Folder, key: String): Boolean {
        val remote = HashMap<String, String>()
        val names = folder.list() ?: return false
        for (name in names) NAMED.find(name)?.let { remote[it.groupValues[1]] = name }
        // senza niente, neppure il marcatore di Syncthing, è una cartella nuova: si ricopia, non si toglie
        val fresh = names.isEmpty()
        var changed = false

        for (id in remote.keys.toList()) if (File(removed, "$id.tolta").exists()) {
            runCatching { folder.delete(remote.getValue(id)) }
            remote.remove(id)
        }

        val local = (cache.listFiles() ?: emptyArray()).filter { File(it, META).isFile }
        for (dir in local) {
            val mark = File(dir, MARK)
            val there = remote[dir.name]
            val marked = !fresh && mark.isFile && mark.readText() == key
            if (marked) {
                if (there == null) {
                    // tolta da un altro dispositivo: si mette da parte, non si cancella
                    removed.mkdirs()
                    if (dir.renameTo(File(removed, dir.name))) changed = true
                }
            } else {
                runCatching { if (export(dir, folder, there)) mark.writeText(key) }
            }
        }

        val known = local.map { it.name }.toSet()
        for ((id, name) in remote) {
            if (id in known) continue
            // era stata messa da parte ed è tornata: la si riprende, brano compreso
            val kept = File(removed, id)
            if (File(kept, META).isFile && kept.renameTo(File(cache, id))) {
                changed = true
                continue
            }
            if (runCatching { import(cache, id, folder, name, key) }.getOrDefault(false)) changed = true
        }
        return changed
    }

    /** Copia e rilegge; `meta.json` per ultimo, così chi arriva a metà non la vede. */
    private fun export(dir: File, folder: Folder, existing: String?): Boolean {
        val meta = File(dir, META).readBytes()
        val title = title(meta) ?: return false
        val name = existing ?: "${safeName(title)} (${dir.name})"
        val names = files(title) + META
        if (names.any { !File(dir, it).isFile }) return false
        for (file in names) {
            val bytes = File(dir, file).readBytes()
            if (folder.read(name, file)?.contentEquals(bytes) != true) folder.write(name, file, bytes)
            if (folder.read(name, file)?.contentEquals(bytes) != true) return false
        }
        return true
    }

    private fun import(cache: File, id: String, folder: Folder, name: String, key: String): Boolean {
        val meta = folder.read(name, META) ?: return false
        val title = title(meta) ?: return false
        // qualcosa è ancora in arrivo: si riprova la volta dopo
        val contents = files(title).associateWith { folder.read(name, it) ?: return false }
        // fuori dalla copia di lavoro finché non è completa
        val tmp = File(cache.parentFile, "arrivo-$id").apply { deleteRecursively(); mkdirs() }
        for ((file, bytes) in contents) File(tmp, file).writeBytes(bytes)
        File(tmp, META).writeBytes(meta)
        File(tmp, MARK).writeText(key)
        val target = File(cache, id)
        target.deleteRecursively()
        return tmp.renameTo(target)
    }
}
