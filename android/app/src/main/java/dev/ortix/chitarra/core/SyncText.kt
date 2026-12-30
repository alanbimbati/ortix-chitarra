package dev.ortix.chitarra.core

/** I testi del contratto 2 di Ortix, uguali in tutte le app. */
object SyncText {
    fun title(code: String) = when (code) {
        "non_assegnata" -> "Nessuna cartella"
        "non_collegata" -> "Non collegata"
        "collegata" -> "Condivisa · in attesa"
        "in_corso" -> "Sincronizzazione in corso"
        "aggiornata" -> "✓ Sincronizzata"
        "spento" -> "Sincronizzazione spenta"
        "attesa" -> "Sincronizzazione in attesa"
        "errore" -> "Problema con la sincronizzazione"
        "ignorata" -> "Esclusa dalla sincronizzazione"
        else -> "Stato non disponibile"
    }

    fun device(name: String, connected: Boolean, updated: Boolean) = "$name: " + when {
        updated -> "allineato adesso"
        connected -> "collegato, non ancora allineato"
        else -> "non collegato"
    }

    fun conflicts(n: Int) = if (n == 1) "1 conflitto" else "$n conflitti"
}
