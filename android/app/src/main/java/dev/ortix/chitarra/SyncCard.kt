package dev.ortix.chitarra

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import dev.ortix.chitarra.core.SyncText
import it.ortix.centro.CentroOrtix
import java.io.File

/** Il riquadro «Sincronizzazione»: in alto finché la cartella è da proporre, poi in fondo. */
class SyncCard(
    private val activity: AppCompatActivity,
    private val changed: () -> Unit,
    private val choose: (Intent) -> Unit,
) {
    private val centro = CentroOrtix(activity)
    private var observer: Any? = null
    private var visible = false
    private var queued = false
    private var again = false
    private var path: String? = null

    private val card = activity.findViewById<LinearLayout>(R.id.syncCard)
    private val state = activity.findViewById<TextView>(R.id.syncState)
    private val text = activity.findViewById<TextView>(R.id.syncText)
    private val mainButton = activity.findViewById<Button>(R.id.syncMain)
    private val share = activity.findViewById<Button>(R.id.syncShare)
    private val revoke = activity.findViewById<Button>(R.id.syncRevoke)

    init {
        share.setOnClickListener { ask(centro.richiediCondivisione(activity)) }
        revoke.setOnClickListener { ask(centro.richiediRevoca(activity)) }
    }

    fun start() {
        visible = true
        observer = centro.osserva { reload() }
        reload()
    }

    fun stop() {
        visible = false
        centro.smetti(observer)
        observer = null
    }

    /** Una lettura alla volta; gli avvisi arrivati nel frattempo ne chiedono un'altra sola. */
    fun reload() {
        if (queued) { again = true; return }
        queued = true
        Sync.run(activity) { v ->
            queued = false
            if (v.changed) changed()
            if (visible) show(v)
            if (again) { again = false; reload() }
        }
    }

    fun picked(tree: Uri?) {
        val expected = path ?: return
        if (tree == null) return
        if (!Sync.keep(activity, expected, tree)) {
            Toast.makeText(activity, "Scegli la cartella $expected", Toast.LENGTH_LONG).show()
        }
    }

    private fun ask(opened: Boolean) {
        if (!opened) Toast.makeText(activity, "Non sono riuscito ad aprire Ortix. Aprilo e riprova.", Toast.LENGTH_LONG).show()
    }

    private fun openButton() {
        val launch = activity.packageManager.getLaunchIntentForPackage(CentroOrtix.PACCHETTO)
        main("Apri Ortix".takeIf { launch != null }) { activity.startActivity(launch) }
    }

    private fun main(label: String?, action: () -> Unit) {
        mainButton.visibility = if (label == null) View.GONE else View.VISIBLE
        mainButton.text = label
        mainButton.setOnClickListener { action() }
    }

    private fun place(top: Boolean) {
        val parent = card.parent as LinearLayout
        val index = if (top) parent.indexOfChild(activity.findViewById(R.id.pick)) + 1 else parent.childCount - 1
        if (parent.indexOfChild(card) == index) return
        parent.removeView(card)
        parent.addView(card, if (top) index else parent.childCount)
    }

    private fun show(v: Sync.View) {
        card.visibility = View.VISIBLE
        share.visibility = View.GONE
        revoke.visibility = View.GONE
        state.visibility = View.GONE
        path = v.state.percorso
        val proposal = v.installed && v.contract > 0 && !v.state.assegnata
        place(top = proposal || (path != null && !v.reachable))
        when {
            !v.installed -> {
                text.text = "Per tenere questi dati uguali sui tuoi dispositivi serve l'app Ortix."
                main(null) {}
            }
            v.contract == 0 -> {
                text.text = "Ortix non risponde. Aprilo una volta e torna qui; se non basta, aggiornalo."
                openButton()
            }
            !v.state.assegnata -> {
                text.text = "Le trascrizioni (tab, spartito e MIDI) possono stare nella cartella Ortix/Chitarra, " +
                    "da condividere con un altro dispositivo. La copia del brano resta solo qui."
                main("Usa la cartella di Ortix") {
                    val own = File(Environment.getExternalStorageDirectory(), "Ortix/Chitarra").absolutePath
                    ask(centro.richiediCartella(activity, own))
                }
            }
            else -> showAssigned(v)
        }
    }

    private fun showAssigned(v: Sync.View) {
        state.visibility = View.VISIBLE
        state.text = SyncText.title(v.state.codice)
        val lines = mutableListOf<String>()
        // Ortix 0.9.0 ripete il titolo come spiegazione
        if (v.state.spiegazione != state.text.toString()) lines += v.state.spiegazione
        lines += "Cartella: ${v.state.percorso}"
        v.devices.forEach { lines += SyncText.device(it.nome, it.collegato, it.aggiornato) }
        if (v.state.conflitti > 0) {
            lines += SyncText.conflicts(v.state.conflitti)
            v.conflicts.forEach { lines += "${it.copia} – ${it.originale}" }
        }
        lines += "Non è una copia di sicurezza: quello che elimini qui sparisce anche di là."
        text.text = lines.joinToString("\n")
        if (v.reachable) main(null) {} else {
            state.text = "Manca l'accesso alla cartella"
            main("Dai accesso alla cartella") { choose(centro.scelta(v.state)) }
        }
        share.visibility = View.VISIBLE
        if (v.state.codice != CentroOrtix.Codici.NON_COLLEGATA) revoke.visibility = View.VISIBLE
    }
}
