package dev.ortix.chitarra.core

/** Audio (mono, qualsiasi frequenza) -> trascrizione completa. */
object Pipeline {
    fun interface Progress { fun update(stage: String, fraction: Double) }

    fun transcribe(model: BasicPitch, pcm: FloatArray, rate: Int, title: String, o: Options, progress: Progress): Transcription {
        progress.update("Preparo l'audio", 0.0)
        val audio = Resampler.resample(pcm, rate, BasicPitch.SR)
        val duration = audio.size.toDouble() / BasicPitch.SR

        val act = model.infer(audio) { progress.update("Riconosco le note", it) }
        progress.update("Ricostruisco le note", 1.0)
        val opens = IntArray(o.tuning.size) { o.tuning[it] + o.capo }
        val lowest = opens.min()
        val highest = opens.max() + o.maxFret
        val onset = 1.0 - o.sensitivity.coerceIn(0.1, 0.9)
        val raw = NoteCreation.toNotes(
            act, onsetThresh = onset, frameThresh = 0.4, minNoteMs = 60.0,
            minFreq = BasicPitch.hz(lowest - 0.5), maxFreq = BasicPitch.hz(highest + 0.5),
        )
        val notes = NoteCreation.clean(raw)
        require(notes.isNotEmpty()) { "Nessuna nota trovata: prova ad alzare la sensibilità" }

        progress.update("Tempo e diteggiatura", 1.0)
        val grid = Rhythm.beatGrid(notes, duration, o.bpm, beatsPerBar = o.beatsPerBar)
        val (q, start) = Rhythm.quantize(notes, grid, o.pickup)
        val slices = Fretboard.assign(q, o.tuning, o.capo, o.maxFret)
        val spb = grid.sub * grid.beatsPerBar
        val (tonic, minor, fifths) = Rhythm.estimateKey(slices)
        val chords = Chords.track(slices, grid.sub * 2, spb, o.latin)
        val names = if (o.latin) Chords.NAMES_IT else Chords.NAMES_EN
        val keyName = names[tonic] + if (minor) "m" else ""
        val tuningTxt = Render.stringLabels(o.tuning).joinToString(" ") { it.trim() }
        val header = "$title\nAccordatura: $tuningTxt" + (if (o.capo > 0) "  Capo: ${o.capo}" else "") +
            "\nTempo: ${Math.round(grid.bpm)} BPM  Tonalità: $keyName  (${o.beatsPerBar}/4, un trattino = 1/16)\n"
        val tab = Render.tab(slices, opens, spb, chords, o.barsPerLine, header, o.tuning)
        val xml = Render.musicXml(slices, opens, o.capo, spb, grid.beatsPerBar, grid.bpm, fifths, minor, chords, title)
        val midi = Render.midi(slices, grid, start)
        return Transcription(title, tab, xml, midi, grid.bpm, keyName, chords.values.distinct(), notes.size)
    }
}
