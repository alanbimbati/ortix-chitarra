package dev.ortix.chitarra.core

/** Nota trascritta, in secondi. vel 0..1 */
data class Note(val start: Double, val end: Double, val pitch: Int, val vel: Double)

/** Note che iniziano sulla stessa suddivisione della griglia. */
class Slice(
    val on: Int,
    val dur: Int,
    var pitches: List<Int>,
    var vels: List<Double>,
    var frets: List<Pair<Int, Int>> = emptyList(), // (corda 0 = più grave, tasto)
)

class Grid(val times: DoubleArray, val beats: DoubleArray, val sub: Int, val bpm: Double, val beatsPerBar: Int)

object Tunings {
    // dalla 6ª corda (grave) alla 1ª, in note MIDI
    val ALL = linkedMapOf(
        "Standard (E A D G B E)" to intArrayOf(40, 45, 50, 55, 59, 64),
        "Drop D (D A D G B E)" to intArrayOf(38, 45, 50, 55, 59, 64),
        "Mezzo tono sotto (Eb)" to intArrayOf(39, 44, 49, 54, 58, 63),
        "Open G (D G D G B D)" to intArrayOf(38, 43, 50, 55, 59, 62),
        "Open D (D A D F# A D)" to intArrayOf(38, 45, 50, 54, 57, 62),
        "DADGAD" to intArrayOf(38, 45, 50, 55, 57, 62),
    )
}

data class Options(
    val tuning: IntArray = Tunings.ALL.values.first(),
    val capo: Int = 0,
    val sensitivity: Double = 0.4,   // più alta = più note
    val bpm: Double? = null,
    val beatsPerBar: Int = 4,
    val pickup: Int = 0,
    val maxFret: Int = 20,
    val latin: Boolean = false,
    val barsPerLine: Int = 2,
    val removeVoice: Boolean = true,
    val part: Part = Part.ALL,
    val position: Position = Position.ALL,
)

class Transcription(
    val title: String,
    val tab: String,
    val musicXml: String,
    val midi: ByteArray,
    val bpm: Double,
    val key: String,
    val chords: List<String>,
    val noteCount: Int,
)
