package dev.ortix.chitarra.core

/** Audio (stereo, qualsiasi frequenza) -> trascrizione completa. */
object Pipeline {
    fun interface Progress { fun update(stage: String, fraction: Double) }

    fun transcribe(model: BasicPitch, voice: () -> VoiceModel, pcm: AudioDecoder.Pcm, song: String, o: Options, progress: Progress): Transcription {
        val title = song + o.part.suffix
        progress.update("Preparo l'audio", 0.0)
        // i battiti si cercano nel brano intero, prima di isolare la chitarra: la batteria aiuta
        val isolate = o.removeVoice || o.position != Position.ALL
        fun whole() = Resampler.resample(pcm.mono(), pcm.rate, BasicPitch.SR)
        val plain = if (isolate) null else whole()
        val heard = if (o.bpm == null) Beat.fromAudio(plain ?: whole()) else null
        val audio = if (isolate) {
            val l = to44k(pcm.left, pcm.rate)
            val r = if (pcm.right === pcm.left) l else to44k(pcm.right, pcm.rate)
            val stage = if (o.removeVoice) "Tolgo la voce" else "Isolo la chitarra"
            val mono = if (o.removeVoice) voice().use { m -> Isolator.isolate(l, r, o.position, m::voice) { progress.update(stage, it) } }
                else Isolator.isolate(l, r, o.position, null) { progress.update(stage, it) }
            Resampler.resample(mono, Isolator.RATE, BasicPitch.SR)
        } else plain!!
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
        val notes = NoteCreation.clean(raw, NoteCreation.strictness(onset))
        require(notes.isNotEmpty()) { "Nessuna nota trovata: prova ad alzare la sensibilità" }

        progress.update("Tempo e diteggiatura", 1.0)
        val grid = Rhythm.beatGrid(notes, duration, o.bpm, beatsPerBar = o.beatsPerBar, heard = heard)
        // il tempo si stima su tutte le note, poi resta solo la chitarra scelta
        val mine = Parts.select(notes, o.part)
        require(mine.isNotEmpty()) { "Non trovo una chitarra ${if (o.part == Part.LEAD) "solista" else "ritmica"}: prova con «${Part.ALL.label}»" }
        val (q, start) = Rhythm.quantize(mine, grid, o.pickup)
        val harmony = Harmony(act.note, notes, grid.beats)
        val shapes = HashMap<Int, List<List<Int>>>()
        val slices = Fretboard.assign(q, o.tuning, o.capo, o.maxFret, shapesAt = { on ->
            if (harmony.seq.isEmpty()) emptyList() else harmony.seq[minOf((on + start) / grid.sub, harmony.seq.size - 1)].let { c ->
                shapes.getOrPut(c) { Shapes.of(Chord(c % 12, if (c >= 12) "m" else ""), opens) }
            }
        })
        val spb = grid.sub * grid.beatsPerBar
        val (tonic, minor, fifths) = harmony.key()
        val chords = harmony.track(slices, start, grid.sub).mapValues { it.value.name(o.latin) }
        val names = if (o.latin) Chords.NAMES_IT else Chords.NAMES_EN
        val keyName = names[tonic] + if (minor) "m" else ""
        val tuningTxt = Render.stringLabels(o.tuning).joinToString(" ") { it.trim() }
        val header = "$title\nAccordatura: $tuningTxt" + (if (o.capo > 0) "  Capo: ${o.capo}" else "") +
            "\nTempo: ${Math.round(grid.bpm)} BPM  Tonalità: $keyName  (${o.beatsPerBar}/4, un trattino = 1/16, = la nota continua)\n"
        val tab = Render.tab(slices, opens, spb, chords, o.barsPerLine, header, o.tuning)
        val xml = Render.musicXml(slices, opens, o.capo, spb, grid.beatsPerBar, grid.bpm, fifths, minor, chords, title)
        val midi = Render.midi(slices, grid, start)
        return Transcription(title, tab, xml, midi, grid.bpm, keyName, chords.values.distinct(), mine.size)
    }

    private fun to44k(x: ShortArray, rate: Int): ShortArray {
        if (rate == Isolator.RATE) return x
        val y = Resampler.resample(FloatArray(x.size) { x[it].toFloat() }, rate, Isolator.RATE)
        return ShortArray(y.size) { y[it].coerceIn(-32768f, 32767f).toInt().toShort() }
    }
}
