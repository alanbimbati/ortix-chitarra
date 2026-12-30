package dev.ortix.chitarra

import dev.ortix.chitarra.core.SyncText
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncTextTest {
    @Test fun `sincronizzata solo quando lo e`() {
        assertEquals("✓ Sincronizzata", SyncText.title("aggiornata"))
        assertEquals("Condivisa · in attesa", SyncText.title("collegata"))
        assertEquals("Stato non disponibile", SyncText.title("nuovo_codice"))
    }

    @Test fun `dispositivi e conflitti`() {
        assertEquals("x: collegato, non ancora allineato", SyncText.device("x", true, false))
        assertEquals("1 conflitto", SyncText.conflicts(1))
        assertEquals("2 conflitti", SyncText.conflicts(2))
    }
}
