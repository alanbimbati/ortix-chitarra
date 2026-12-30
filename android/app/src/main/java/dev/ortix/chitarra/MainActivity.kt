package dev.ortix.chitarra

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import dev.ortix.chitarra.core.Options
import dev.ortix.chitarra.core.Part
import dev.ortix.chitarra.core.Position
import dev.ortix.chitarra.core.Tunings
import java.text.DateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("opzioni", MODE_PRIVATE) }
    private lateinit var tuning: Spinner
    private lateinit var capo: Spinner
    private lateinit var bpm: EditText
    private lateinit var sens: SeekBar
    private lateinit var latin: SwitchCompat
    private lateinit var removeVoice: SwitchCompat
    private lateinit var part: Spinner
    private lateinit var position: Spinner

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) begin(uri) }

    private lateinit var syncCard: SyncCard
    private val folderPick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        syncCard.picked(it.data?.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        fitSystemBars()
        tuning = findViewById(R.id.tuning)
        capo = findViewById(R.id.capo)
        bpm = findViewById(R.id.bpm)
        sens = findViewById(R.id.sensitivity)
        latin = findViewById(R.id.latin)
        removeVoice = findViewById(R.id.removeVoice)
        part = findViewById(R.id.part)
        position = findViewById(R.id.position)
        part.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Part.entries.map { it.label })
        position.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Position.entries.map { it.label })
        part.setSelection(prefs.getInt("part", 0).coerceIn(0, Part.entries.size - 1))
        position.setSelection(prefs.getInt("position", 0).coerceIn(0, Position.entries.size - 1))
        removeVoice.isChecked = prefs.getBoolean("removeVoice", true)

        tuning.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Tunings.ALL.keys.toList())
        capo.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            listOf("Nessuno") + (1..9).map { "Tasto $it" })
        tuning.setSelection(prefs.getInt("tuning", 0).coerceIn(0, Tunings.ALL.size - 1))
        capo.setSelection(prefs.getInt("capo", 0))
        sens.progress = prefs.getInt("sens", 3)
        latin.isChecked = prefs.getBoolean("latin", false)
        val sensValue = findViewById<TextView>(R.id.sensValue)
        fun showSens() { sensValue.text = String.format("%.1f", 0.1 + sens.progress * 0.1) }
        showSens()
        sens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = showSens()
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        findViewById<Button>(R.id.pick).setOnClickListener { pickSong() }
        syncCard = SyncCard(this, ::refreshHistory) { folderPick.launch(it) }
        if (savedInstanceState == null) handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(i: Intent?) {
        // riaperta dalle app recenti: il tocco sul widget non va ripetuto
        if (i != null && i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (i?.action) {
            Widgets.ACTION_PICK -> return pickSong()
            Widgets.ACTION_OPEN -> return openTab(i.data?.schemeSpecificPart)
        }
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        if (uri != null) begin(uri)
    }

    private fun pickSong() {
        if (Job.state is Job.State.Running) return busy()
        pick.launch(arrayOf("audio/*", "video/mp4", "application/ogg"))
    }

    private fun openTab(id: String?) {
        if (WidgetText.validId(id) && Store.get(this, id!!) != null) {
            startActivity(Intent(this, ResultActivity::class.java).putExtra("id", id))
        } else {
            Toast.makeText(this, "Questa trascrizione non c'è più", Toast.LENGTH_SHORT).show()
            Widgets.refresh(this)
        }
    }

    private fun busy() = Toast.makeText(this, "Aspetta che finisca la trascrizione in corso", Toast.LENGTH_SHORT).show()

    private fun options(): Options {
        prefs.edit().putInt("tuning", tuning.selectedItemPosition).putInt("capo", capo.selectedItemPosition)
            .putInt("sens", sens.progress).putBoolean("latin", latin.isChecked)
            .putBoolean("removeVoice", removeVoice.isChecked).putInt("part", part.selectedItemPosition)
            .putInt("position", position.selectedItemPosition).apply()
        val b = bpm.text.toString().toDoubleOrNull()?.takeIf { it in 30.0..300.0 }
        return Options(
            tuning = Tunings.ALL.values.elementAt(tuning.selectedItemPosition),
            capo = capo.selectedItemPosition,
            sensitivity = 0.1 + sens.progress * 0.1,
            bpm = b,
            latin = latin.isChecked,
            removeVoice = removeVoice.isChecked,
            part = Part.entries[part.selectedItemPosition],
            position = Position.entries[position.selectedItemPosition],
        )
    }

    private fun begin(uri: Uri) {
        if (!Job.start(this, uri, options())) busy()
    }

    override fun onResume() {
        super.onResume()
        Job.listener = ::render
        render(Job.state)
        refreshHistory()
        syncCard.start()
    }

    override fun onPause() {
        super.onPause()
        syncCard.stop()
        Job.listener = null
    }

    private fun render(s: Job.State) {
        val card = findViewById<LinearLayout>(R.id.progressCard)
        val pickBtn = findViewById<Button>(R.id.pick)
        when (s) {
            is Job.State.Running -> {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                card.visibility = android.view.View.VISIBLE
                pickBtn.isEnabled = false
                pickBtn.alpha = 0.5f
                findViewById<TextView>(R.id.progressTitle).text = s.title
                findViewById<TextView>(R.id.progressStage).text = "${s.stage}…"
                findViewById<ProgressBar>(R.id.progressBar).progress = (s.fraction * 1000).toInt()
            }
            else -> {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                card.visibility = android.view.View.GONE
                pickBtn.isEnabled = true
                pickBtn.alpha = 1f
                if (s is Job.State.Done) {
                    Job.consume()
                    refreshHistory()
                    syncCard.reload()
                    startActivity(Intent(this, ResultActivity::class.java).putExtra("id", s.itemId))
                } else if (s is Job.State.Failed) {
                    Job.consume()
                    AlertDialog.Builder(this).setTitle("Trascrizione non riuscita").setMessage(s.message)
                        .setPositiveButton("OK", null).show()
                }
            }
        }
    }

    private fun refreshHistory() {
        val box = findViewById<LinearLayout>(R.id.history)
        box.removeAllViews()
        val items = Store.all(this)
        findViewById<TextView>(R.id.empty).visibility = if (items.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        val inf = LayoutInflater.from(this)
        val df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        for (it in items) {
            val v = inf.inflate(R.layout.item_history, box, false)
            v.findViewById<TextView>(R.id.itemTitle).text = it.title
            val chords = it.chords.take(6).joinToString(" ")
            v.findViewById<TextView>(R.id.itemMeta).text =
                "${df.format(Date(it.created))} · ${Math.round(it.bpm)} BPM · ${it.key}" + if (chords.isNotEmpty()) " · $chords" else ""
            v.setOnClickListener { _ -> startActivity(Intent(this, ResultActivity::class.java).putExtra("id", it.id)) }
            v.setOnLongClickListener { _ ->
                AlertDialog.Builder(this).setTitle("Eliminare «${it.title}»?")
                    .setPositiveButton("Elimina") { _, _ -> Store.delete(this, it); refreshHistory(); syncCard.reload() }
                    .setNegativeButton("Annulla", null).show()
                true
            }
            box.addView(v)
        }
    }
}
