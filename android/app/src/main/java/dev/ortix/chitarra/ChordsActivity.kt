package dev.ortix.chitarra

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.GridLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import dev.ortix.chitarra.core.Chord
import dev.ortix.chitarra.core.ChordSheet
import dev.ortix.chitarra.core.Chords
import dev.ortix.chitarra.core.Shapes

/** Accordi del brano: posizioni, cambio di tonalità e capotasto. Non tocca la tab né l'audio. */
class ChordsActivity : AppCompatActivity() {
    private lateinit var item: Store.Item
    private lateinit var sheet: ChordSheet
    private var key: Chord? = null
    private var latin = false
    private var shift = 0
    private var capo = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chords)
        fitSystemBars()
        item = Store.get(this, intent.getStringExtra("id") ?: "") ?: run { finish(); return }
        sheet = ChordSheet(item.tabFile.readText())
        key = Chords.parse(item.key)
        latin = Chords.NAMES_IT.any { item.key.startsWith(it) }
        shift = savedInstanceState?.getInt("shift") ?: 0
        capo = savedInstanceState?.getInt("capo") ?: sheet.capo

        findViewById<TextView>(R.id.back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.title).text = item.title
        fun on(id: Int, act: () -> Unit) = findViewById<Button>(id).setOnClickListener { act(); show() }
        on(R.id.keyDown) { shift = if (shift == -6) 5 else shift - 1 }
        on(R.id.keyUp) { shift = if (shift == 6) -5 else shift + 1 }
        on(R.id.capoDown) { capo = maxOf(0, capo - 1) }
        on(R.id.capoUp) { capo = minOf(11, capo + 1) }
        on(R.id.easiest) { capo = Shapes.easiestCapo(sheet.chords.map { it.transposed(shift) }, sheet.tuning) }
        on(R.id.original) { shift = 0; capo = sheet.capo }
        findViewById<Button>(R.id.shareChords).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, item.title).putExtra(Intent.EXTRA_TEXT, asText())
            startActivity(Intent.createChooser(send, "Condividi accordi"))
        }
        show()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("shift", shift); out.putInt("capo", capo)
    }

    private fun keyName() = key?.transposed(shift)?.name(latin) ?: "?"

    /** Come si suona l'accordo: con il capotasto la forma ha un nome più basso del suono. */
    private fun played(c: Chord) = c.transposed(shift - capo)

    private fun show() {
        findViewById<TextView>(R.id.key).text = keyName() + if (shift == 0) "" else " (%+d)".format(shift)
        findViewById<TextView>(R.id.capo).text = if (capo == 0) "nessuno" else "$capo° tasto"
        findViewById<TextView>(R.id.note).text = listOfNotNull(
            if (capo > 0) "Con il capotasto al $capo° suoni queste forme e il brano è in ${keyName()}." else null,
            if (shift != 0) "Tonalità diversa dalla registrazione: per suonarci sopra torna all'originale." else null,
            if (sheet.chords.isEmpty()) "In questa trascrizione non ci sono accordi." else "Tocca un accordo per vedere un'altra posizione.",
        ).joinToString("\n")
        val grid = findViewById<GridLayout>(R.id.diagrams)
        grid.removeAllViews()
        grid.columnCount = maxOf(3, resources.configuration.screenWidthDp / 130)
        val gap = (4 * resources.displayMetrics.density).toInt()
        for (c in sheet.chords.map { played(it) }.distinct()) grid.addView(ChordView(this, c, sheet.tuning, latin), GridLayout.LayoutParams().apply {
            width = 0
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(gap, gap, gap, gap)
        })
        // caselle vuote: così anche poche voci restano larghe come una colonna
        repeat((grid.columnCount - grid.childCount % grid.columnCount) % grid.columnCount) {
            grid.addView(android.widget.Space(this), GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(gap, 0, gap, 0) })
        }
        findViewById<TextView>(R.id.progression).text = progression()
    }

    private fun progression() = sheet.bars.map { bar -> if (bar.isEmpty()) "%" else bar.joinToString(" ") { played(it).name(latin) } }
        .chunked(4).withIndex().joinToString("\n") { (i, row) -> "${i * 4 + 1}".padStart(3) + " | " + row.joinToString(" | ") + " |" }

    private fun asText(): String {
        val shapes = sheet.chords.map { played(it) }.distinct().joinToString("\n") { c ->
            c.name(latin).padEnd(8) + (Shapes.of(c, sheet.tuning).firstOrNull()?.joinToString(" ") { if (it < 0) "x" else "$it" } ?: "")
        }
        return "${item.title}\nTonalità: ${keyName()}" + (if (capo > 0) "  Capotasto: $capo" else "") + "\n\n$shapes\n\n${progression()}\n"
    }
}
