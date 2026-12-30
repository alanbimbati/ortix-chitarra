package dev.ortix.chitarra

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dev.ortix.chitarra.core.Folder
import dev.ortix.chitarra.core.Mirror
import it.ortix.centro.CentroOrtix
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** La cartella assegnata da Ortix, letta e scritta tramite documenti (nessun permesso). */
private class SafFolder(private val ctx: Context, private val tree: Uri) : Folder {
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    private val dirs = HashMap<String, String>()

    private class Child(val id: String, val dir: Boolean)

    private fun children(id: String): Map<String, Child>? = try {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        ctx.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            val out = LinkedHashMap<String, Child>()
            while (c.moveToNext()) out[c.getString(1)] = Child(c.getString(0), c.getString(2) == Document.MIME_TYPE_DIR)
            out
        }
    } catch (e: Exception) { null }

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    override fun list(): List<String>? {
        val all = children(rootId) ?: return null
        dirs.clear()
        for ((name, child) in all) if (child.dir) dirs[name] = child.id
        return all.keys.toList()
    }

    private fun find(dir: String, file: String) = dirs[dir]?.let { children(it) }?.get(file)

    override fun read(dir: String, file: String): ByteArray? = try {
        find(dir, file)?.let { child ->
            ctx.contentResolver.openInputStream(uri(child.id))?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                var n = input.read(buffer)
                while (n >= 0 && out.size() <= Mirror.MAX_BYTES) {
                    out.write(buffer, 0, n)
                    n = input.read(buffer)
                }
                out.toByteArray().takeIf { it.size <= Mirror.MAX_BYTES }
            }
        }
    } catch (e: Exception) { null }

    private fun create(parent: String, mime: String, name: String): String =
        DocumentsContract.getDocumentId(
            DocumentsContract.createDocument(ctx.contentResolver, uri(parent), mime, name)!!)

    override fun write(dir: String, file: String, bytes: ByteArray) {
        val folder = dirs[dir] ?: create(rootId, Document.MIME_TYPE_DIR, dir).also { dirs[dir] = it }
        val id = find(dir, file)?.id ?: create(folder, "application/octet-stream", file)
        ctx.contentResolver.openOutputStream(uri(id), "wt")!!.use { it.write(bytes) }
    }

    override fun delete(dir: String) {
        dirs[dir]?.let { DocumentsContract.deleteDocument(ctx.contentResolver, uri(it)) }
        dirs.remove(dir)
    }
}

/** Parla con Ortix e allinea la cartella, sempre fuori dal thread principale. */
object Sync {
    class View(
        val installed: Boolean, val contract: Int, val state: CentroOrtix.Stato, val reachable: Boolean,
        val devices: List<CentroOrtix.Dispositivo>, val conflicts: List<CentroOrtix.Conflitto>,
        val changed: Boolean
    )

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cartella", Context.MODE_PRIVATE)

    fun run(context: Context, done: (View) -> Unit) {
        val ctx = context.applicationContext
        io.execute {
            val centro = CentroOrtix(ctx)
            val installed = CentroOrtix.impronta(ctx, CentroOrtix.PACCHETTO) != null
            val contract = centro.contratto()
            val state = centro.stato()
            var reachable = false
            var changed = false
            val path = state.percorso
            if (path != null) runCatching {
                val tree = centro.accesso(state)?.uri ?: saved(ctx, path)
                if (tree != null) {
                    val folder = SafFolder(ctx, tree)
                    reachable = folder.list() != null
                    changed = Mirror.sync(Store.root(ctx), Store.removed(ctx), folder, path)
                    if (changed) Widgets.refresh(ctx)
                }
            }
            val view = View(installed, contract, state, reachable,
                if (state.assegnata) centro.dispositivi() else emptyList(),
                if (state.assegnata) centro.conflitti() else emptyList(), changed)
            main.post { done(view) }
        }
    }

    /** La cartella scelta a mano nel selettore, se è ancora quella assegnata e concessa. */
    private fun saved(ctx: Context, path: String): Uri? {
        val p = prefs(ctx)
        if (p.getString("percorso", null) != path) return null
        val uri = Uri.parse(p.getString("uri", null) ?: return null)
        return uri.takeIf { u -> ctx.contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } }
    }

    /** Falso se la cartella scelta non è [path]. */
    fun keep(ctx: Context, path: String, tree: Uri): Boolean {
        if (DocumentsContract.getTreeDocumentId(tree) != CentroOrtix.Percorsi.documento(path)) return false
        ctx.contentResolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        prefs(ctx).edit().putString("percorso", path).putString("uri", tree.toString()).apply()
        return true
    }
}
