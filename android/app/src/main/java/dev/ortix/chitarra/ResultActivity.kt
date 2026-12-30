package dev.ortix.chitarra

import android.annotation.SuppressLint
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.ortix.chitarra.core.MidiClock
import dev.ortix.chitarra.core.TabLayout
import java.io.File

class ResultActivity : AppCompatActivity() {
    private enum class Loop(val label: String) { OFF("Ripeti: no"), LINE("Ripeti: riga"), ALL("Ripeti: tutto") }

    private var player: MediaPlayer? = null
    private lateinit var item: Store.Item
    private lateinit var tab: TextView
    private lateinit var layout: TabLayout
    private var times = IntArray(0)
    private var current = -1          // colonna sotto il cursore
    private var loop = Loop.OFF
    private var loopLine = 0
    private var seeking = false
    private var useOriginal = false   // ascolta il brano invece del MIDI
    private val cursor = ArrayList<BackgroundColorSpan>()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            follow()
            if (player?.isPlaying == true) handler.postDelayed(this, 30)
        }
    }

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
        val openChords = { _: android.view.View -> startActivity(Intent(this, ChordsActivity::class.java).putExtra("id", item.id)) }
        findViewById<TextView>(R.id.chords).setOnClickListener(openChords)
        findViewById<Button>(R.id.openChords).setOnClickListener(openChords)
        findViewById<Button>(R.id.openChords).isEnabled = item.chords.isNotEmpty()
        showTab()
        val prefs = getSharedPreferences("opzioni", MODE_PRIVATE)
        var size = prefs.getFloat("tabSize", 13f)
        tab.textSize = size
        fun resize(d: Float) {
            size = (size + d).coerceIn(8f, 24f); tab.textSize = size
            prefs.edit().putFloat("tabSize", size).apply()
        }
        findViewById<TextView>(R.id.smaller).setOnClickListener { resize(-1f) }
        findViewById<TextView>(R.id.bigger).setOnClickListener { resize(1f) }

        findViewById<Button>(R.id.play).setOnClickListener { if (player?.isPlaying == true) pause() else play() }
        findViewById<Button>(R.id.replay).setOnClickListener { playFrom(0) }
        val loopBtn = findViewById<Button>(R.id.loop)
        loopBtn.setOnClickListener {
            loop = Loop.entries[(loop.ordinal + 1) % Loop.entries.size]
            loopLine = layout.steps.getOrNull(current)?.line ?: 0
            loopBtn.text = loop.label
        }
        val sourceBtn = findViewById<Button>(R.id.source)
        val original = item.original
        useOriginal = original != null && prefs.getBoolean("original", false)
        fun showSource() { sourceBtn.text = if (useOriginal) "Suono: originale" else "Suono: MIDI" }
        showSource()
        sourceBtn.visibility = if (original != null) android.view.View.VISIBLE else android.view.View.GONE
        sourceBtn.setOnClickListener {
            useOriginal = !useOriginal
            prefs.edit().putBoolean("original", useOriginal).apply()
            showSource()
            val playing = player?.isPlaying == true
            pause()
            player?.release(); player = null; seeking = false
            if (playing) playFrom(maxOf(0, current))
        }
        findViewById<Button>(R.id.shareTab).setOnClickListener { share(item.tabFile, "text/plain", item.tabFile.readText()) }
        findViewById<Button>(R.id.shareXml).setOnClickListener { share(item.xml, "application/vnd.recordare.musicxml+xml") }
        findViewById<Button>(R.id.shareMidi).setOnClickListener { share(item.midi, "audio/midi") }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showTab() {
        val text = item.tabFile.readText()
        layout = TabLayout(text)
        times = try { MidiClock(item.midi.readBytes()).stepTimes(layout) } catch (e: Exception) { IntArray(0) }
        val s = SpannableString(text)
        val red = ContextCompat.getColor(this, R.color.color_quarter)
        for ((i, step) in layout.steps.withIndex()) if (i % 4 == 0)
            for (o in step.offsets) s.setSpan(ForegroundColorSpan(red), o, o + step.width, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        tab = findViewById(R.id.tab)
        // Android 7: il testo selezionabile riporta lo scorrimento sulla selezione e il cursore di ascolto esce dallo schermo
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) tab.setTextIsSelectable(false)
        tab.setText(s, TextView.BufferType.SPANNABLE)
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val step = stepAt(tab.getOffsetForPosition(e.x, e.y))
                if (step >= 0) playFrom(step)
                return false
            }
        })
        tab.setOnTouchListener { _, e -> taps.onTouchEvent(e); false }
    }

    /** Colonna più vicina al punto toccato, solo se il tocco è su una corda. */
    private fun stepAt(offset: Int): Int {
        var best = -1
        var dist = 4
        for ((i, st) in layout.steps.withIndex()) for (o in st.offsets) {
            val d = if (offset < o) o - offset else maxOf(0, offset - o - st.width)
            if (d < dist) { dist = d; best = i }
        }
        return best
    }

    private fun prepared(): MediaPlayer? = player ?: try {
        val p = MediaPlayer()
        player = p
        // il MIDI parte dall'istante 0 del brano: cursore e tocchi valgono per tutti e due
        val src = (if (useOriginal) item.original else null) ?: item.midi
        p.setDataSource(src.absolutePath)
        p.setOnSeekCompleteListener { seeking = false }
        p.setOnCompletionListener { finished() }
        p.prepare()
        p
    } catch (e: Exception) {
        Toast.makeText(this, if (useOriginal) "Impossibile riprodurre il brano" else "Impossibile riprodurre il MIDI", Toast.LENGTH_SHORT).show()
        player?.release(); player = null
        null
    }

    private fun finished() {
        when (loop) {
            Loop.OFF -> { pause(); mark(-1) }
            Loop.LINE -> playFrom(lineStart(loopLine))
            Loop.ALL -> playFrom(0)
        }
    }

    private fun lineStart(line: Int) = layout.steps.indexOfFirst { it.line == line }.coerceAtLeast(0)

    private fun play() {
        if (current < 0) playFrom(0) else resume()
    }

    private fun playFrom(step: Int) {
        val p = prepared() ?: return
        loopLine = layout.steps.getOrNull(step)?.line ?: 0
        seeking = true
        p.seekTo(times.getOrElse(step) { 0 })
        mark(step)
        resume()
    }

    private fun resume() {
        val p = prepared() ?: return
        p.start()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        findViewById<Button>(R.id.play).text = "❚❚ Pausa"
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun pause() {
        handler.removeCallbacks(tick)
        player?.let { if (it.isPlaying) it.pause() }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        findViewById<Button>(R.id.play).text = "▶ Ascolta"
    }

    private fun follow() {
        val p = player ?: return
        if (seeking || times.isEmpty()) return
        val pos = p.currentPosition
        val found = times.binarySearch(pos)
        val step = (if (found >= 0) found else -found - 2).coerceIn(0, times.size - 1)
        if (loop == Loop.LINE && layout.steps[step].line > loopLine) { playFrom(lineStart(loopLine)); return }
        if (step != current) mark(step)
    }

    /** Sposta il cursore sulla colonna e la porta in vista. */
    private fun mark(step: Int) {
        val s = tab.text as? Spannable ?: return
        cursor.forEach { s.removeSpan(it) }
        cursor.clear()
        val before = layout.steps.getOrNull(current)
        current = step
        val st = layout.steps.getOrNull(step) ?: return
        val color = ContextCompat.getColor(this, R.color.color_cursor)
        for (o in st.offsets) BackgroundColorSpan(color).let {
            cursor.add(it)
            s.setSpan(it, o, o + st.width, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val l = tab.layout ?: return
        if (before?.line != st.line) {
            val y = l.getLineTop(maxOf(0, l.getLineForOffset(st.offsets[0]) - 2))
            findViewById<ScrollView>(R.id.tabScroll).smoothScrollTo(0, y)
        }
        val sx = findViewById<HorizontalScrollView>(R.id.tabScrollX)
        val x = l.getPrimaryHorizontal(st.offsets[0]).toInt() + tab.paddingLeft
        if (x < sx.scrollX + tab.paddingLeft || x > sx.scrollX + sx.width * 4 / 5) sx.smoothScrollTo(maxOf(0, x - sx.width / 4), 0)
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
        pause()
        player?.release()
        player = null
        seeking = false
        mark(-1)
    }
}
