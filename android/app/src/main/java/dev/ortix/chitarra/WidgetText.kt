package dev.ortix.chitarra

/** La parte dei widget che non dipende da Android. */
object WidgetText {
    fun meta(key: String, bpm: Double) = listOfNotNull(key.ifBlank { null }, "${Math.round(bpm)} BPM").joinToString(" · ")

    /** Righe che stanno in un widget alto [heightDp]: 44 dp tra margini e titolo, 48 per riga. */
    fun rows(heightDp: Int) = if (heightDp <= 0) 2 else ((heightDp - 44) / 48).coerceIn(1, 10)

    /** Gli identificativi sono l'istante di salvataggio: solo cifre, mai un percorso. */
    fun validId(id: String?) = id != null && id.length in 1..19 && id.all { it in '0'..'9' }
}
