package dev.ortix.chitarra

import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File

class ResultActivity : AppCompatActivity() {
    private var player: MediaPlayer? = null
    private lateinit var item: Store.Item

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_result)
        fitSystemBars()
        item = Store.get(this, intent.getStringExtra("id") ?: "") ?: run { finish(); return }

        findViewById<TextView>(R.id.back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.title).text = item.title
        findViewById<TextView>(R.id.meta).text = "${Math.round(item.bpm)} BPM · tonalità ${item.key}"
        findViewById<TextView>(R.id.chords).text =
            if (item.chords.isEmpty()) "" else "Accordi: " + item.chords.joinToString("  ")
        val tab = findViewById<TextView>(R.id.tab)
        tab.text = item.tabFile.readText()
        val prefs = getSharedPreferences("opzioni", MODE_PRIVATE)
        var size = prefs.getFloat("tabSize", 13f)
        tab.textSize = size
        fun resize(d: Float) {
            size = (size + d).coerceIn(8f, 24f); tab.textSize = size
            prefs.edit().putFloat("tabSize", size).apply()
        }
        findViewById<TextView>(R.id.smaller).setOnClickListener { resize(-1f) }
        findViewById<TextView>(R.id.bigger).setOnClickListener { resize(1f) }

        val play = findViewById<Button>(R.id.play)
        play.setOnClickListener {
            if (player != null) { stop(); return@setOnClickListener }
            try {
                player = MediaPlayer().apply {
                    setDataSource(item.midi.absolutePath)
                    setOnCompletionListener { stop() }
                    prepare(); start()
                }
                play.text = "■ Ferma"
            } catch (e: Exception) {
                Toast.makeText(this, "Impossibile riprodurre il MIDI", Toast.LENGTH_SHORT).show()
                stop()
            }
        }
        findViewById<Button>(R.id.shareTab).setOnClickListener { share(item.tabFile, "text/plain", item.tabFile.readText()) }
        findViewById<Button>(R.id.shareXml).setOnClickListener { share(item.xml, "application/vnd.recordare.musicxml+xml") }
        findViewById<Button>(R.id.shareMidi).setOnClickListener { share(item.midi, "audio/midi") }
    }

    private fun stop() {
        player?.release()
        player = null
        findViewById<Button>(R.id.play).text = "▶ Ascolta"
    }

    private fun share(f: File, mime: String, text: String? = null) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, f.name))
    }

    override fun onStop() {
        super.onStop()
        stop()
    }
}
