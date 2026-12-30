package dev.ortix.chitarra

import dev.ortix.chitarra.core.Folder
import dev.ortix.chitarra.core.Mirror
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MirrorTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Shared : Folder {
        val dirs = LinkedHashMap<String, LinkedHashMap<String, ByteArray>>()
        var reachable = true
        var corrupt = false
        /** Cartella condivisa: c'è il marcatore di Syncthing. */
        var marker = true
        override fun list() = if (reachable) dirs.keys.toList() + listOfNotNull(".stfolder".takeIf { marker }) else null
        override fun read(dir: String, file: String) = dirs[dir]?.get(file)
        override fun write(dir: String, file: String, bytes: ByteArray) {
            dirs.getOrPut(dir) { LinkedHashMap() }[file] = if (corrupt) bytes.copyOf(bytes.size - 1) else bytes
        }
        override fun delete(dir: String) { dirs.remove(dir) }
    }

    private class Phone(root: File) {
        val cache = File(root, "trascrizioni").apply { mkdirs() }
        val removed = File(root, "rimosse")
        fun add(id: String, title: String) = File(cache, id).apply {
            mkdirs()
            File(this, "meta.json").writeText("""{"title":"$title","created":$id}""")
            for (ext in listOf("tab.txt", "musicxml", "mid")) File(this, "$title.$ext").writeText("$title $ext")
            File(this, "originale.wav").writeText("audio")
        }
        fun ids() = cache.list()!!.sorted()
        fun sync(s: Shared, key: String = "/a") = Mirror.sync(cache, removed, s, key)
        fun delete(id: String) { File(cache, id).deleteRecursively(); Mirror.forget(removed, id) }
    }

    private lateinit var a: Phone
    private lateinit var b: Phone
    private val shared = Shared()

    @Before fun setUp() {
        a = Phone(tmp.newFolder("a"))
        b = Phone(tmp.newFolder("b"))
    }

    @Test fun `i dati di prima vanno nella cartella senza il brano e restano qui`() {
        a.add("1", "uno"); a.add("2", "due")
        a.sync(shared); a.sync(shared)
        assertEquals(setOf("uno (1)", "due (2)"), shared.dirs.keys)
        assertEquals(setOf("meta.json", "uno.tab.txt", "uno.musicxml", "uno.mid"), shared.dirs["uno (1)"]!!.keys)
        assertEquals(listOf("1", "2"), a.ids())
        assertTrue(File(a.cache, "1/originale.wav").exists())
    }

    @Test fun `l altro telefono le trova e le mostra`() {
        a.add("1", "uno"); a.sync(shared)
        assertTrue(b.sync(shared))
        assertEquals(listOf("1"), b.ids())
        assertEquals("uno mid", File(b.cache, "1/uno.mid").readText())
        assertFalse(b.sync(shared))
    }

    @Test fun `eliminata qui sparisce dalla cartella e di la finisce da parte`() {
        a.add("1", "uno"); a.sync(shared); b.sync(shared)
        a.delete("1"); a.sync(shared)
        assertTrue(shared.dirs.isEmpty())
        assertTrue(b.sync(shared))
        assertEquals(emptyList<String>(), b.ids())
        assertTrue(File(b.removed, "1/uno.tab.txt").exists())
        assertTrue(shared.dirs.isEmpty())
    }

    @Test fun `messa da parte e poi ritornata riprende anche il brano`() {
        a.add("1", "uno"); a.sync(shared)
        val kept = shared.dirs.remove("uno (1)")!!
        a.sync(shared)
        assertEquals(emptyList<String>(), a.ids())
        shared.dirs["uno (1)"] = kept
        assertTrue(a.sync(shared))
        assertTrue(File(a.cache, "1/originale.wav").exists())
    }

    @Test fun `eliminata con la cartella irraggiungibile non ritorna`() {
        a.add("1", "uno"); a.sync(shared)
        shared.reachable = false; a.delete("1"); a.sync(shared)
        shared.reachable = true; a.sync(shared)
        assertEquals(emptyList<String>(), a.ids())
        assertTrue(shared.dirs.isEmpty())
    }

    @Test fun `una cartella ricreata vuota si riempie di nuovo`() {
        shared.marker = false
        a.add("1", "uno"); a.sync(shared)
        shared.dirs.clear(); a.sync(shared)
        assertEquals(listOf("1"), a.ids())
        assertEquals(setOf("uno (1)"), shared.dirs.keys)
    }

    @Test fun `cartella irraggiungibile o cambiata non toglie niente`() {
        a.add("1", "uno"); a.sync(shared)
        shared.reachable = false; a.sync(shared)
        assertEquals(listOf("1"), a.ids())
        val other = Shared()
        a.sync(other, "/b")
        assertEquals(listOf("1"), a.ids())
        assertEquals(setOf("uno (1)"), other.dirs.keys)
    }

    @Test fun `una copia rovinata non vale e si ripete`() {
        a.add("1", "uno")
        shared.corrupt = true; a.sync(shared)
        assertEquals(listOf("1"), a.ids())
        shared.corrupt = false; a.sync(shared)
        b.sync(shared)
        assertEquals("uno mid", File(b.cache, "1/uno.mid").readText())
    }

    @Test fun `file ancora in arrivo, estranei o enormi non compaiono`() {
        shared.write("uno (1)", "meta.json", """{"title":"uno","created":1}""".toByteArray())
        shared.write("appunti", "a.txt", ByteArray(1))
        shared.write("rotta (2)", "meta.json", "{".toByteArray())
        assertFalse(b.sync(shared))
        assertEquals(emptyList<String>(), b.ids())
    }

    @Test fun `un titolo ostile non esce dalla cartella di lavoro`() {
        shared.write("x (3)", "meta.json", """{"title":"../../x","created":3}""".toByteArray())
        for (ext in listOf("tab.txt", "musicxml", "mid")) shared.write("x (3)", ".._.._x.$ext", ByteArray(1))
        assertTrue(b.sync(shared))
        assertEquals(listOf("3"), b.ids())
    }
}
