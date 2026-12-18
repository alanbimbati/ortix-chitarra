"""chitarratab: da una canzone a tablatura e spartito per chitarra."""
import argparse
import logging
import pathlib
import sys
import tempfile

from . import chords as chordmod
from .fretboard import assign_frets
from .model import TUNINGS
from .parts import PARTS, select_part
from .render_text import render_chords, render_tab, string_labels
from .render_xml import to_midi, to_musicxml
from .rhythm import beat_grid, quantize
from .shapes import Harmony
from .soundcraft import build_session
from .transcribe import decode_with_soundcraft, separate_guitar, transcribe
from .voice import POSITIONS, isolate_file

log = logging.getLogger("chitarratab")


def parse_tuning(s):
    if s in TUNINGS:
        return TUNINGS[s]
    vals = [int(x) for x in s.split(",")]
    if len(vals) not in (6, 7):
        raise argparse.ArgumentTypeError("accordatura: nome noto o 6/7 note MIDI separate da virgole")
    return vals


def main(argv=None):
    ap = argparse.ArgumentParser(prog="chitarratab", description=__doc__)
    ap.add_argument("audio", type=pathlib.Path, help="mp3, wav, flac, m4a, ogg, mp4...")
    ap.add_argument("-o", "--out", type=pathlib.Path, help="cartella di uscita (default: <nome>_tab)")
    ap.add_argument("--separa", action="store_true",
                    help="isola la chitarra con demucs prima di trascrivere (brani con band completa)")
    ap.add_argument("--togli-voce", action="store_true",
                    help="toglie solo la voce (veloce, stesso modello dell'app Android); --separa la esclude già")
    ap.add_argument("--posizione", choices=POSITIONS, default="tutto",
                    help="dove suona la chitarra nello stereo: utile se due chitarre sono ai lati opposti")
    ap.add_argument("--parte", choices=PARTS, default="tutte",
                    help="solista = una linea melodica, ritmica = accordi e accompagnamento")
    ap.add_argument("--accordatura", type=parse_tuning, default="standard",
                    help="standard, drop-d, half-down, open-g, open-d, dadgad o note MIDI (40,45,50,55,59,64)")
    ap.add_argument("--capo", type=int, default=0)
    ap.add_argument("--bpm", type=float, help="tempo fisso invece di quello rilevato")
    ap.add_argument("--battiti", type=int, default=4, help="battiti per battuta (default 4)")
    ap.add_argument("--levare", type=int, default=0, help="battiti in levare prima della battuta 1")
    ap.add_argument("--max-tasto", type=int, default=20)
    ap.add_argument("--sensibilita", type=float, default=0.4,
                    help="0.1-0.9: più alta = più note rilevate (ma anche più note false)")
    ap.add_argument("--latino", action="store_true", help="accordi in Do Re Mi")
    ap.add_argument("--trasponi", type=int, default=0,
                    help="semitoni di cui spostare il foglio accordi (tab, spartito e MIDI non cambiano)")
    ap.add_argument("--battute-per-riga", type=int, default=4)
    ap.add_argument("--no-soundcraft", action="store_true", help="non creare la sessione SoundCraft")
    ap.add_argument("-v", "--verbose", action="store_true")
    a = ap.parse_args(argv)
    logging.basicConfig(level=logging.DEBUG if a.verbose else logging.INFO, format="%(message)s")

    if not a.audio.exists():
        ap.error(f"file non trovato: {a.audio}")
    tuning = a.accordatura if isinstance(a.accordatura, list) else parse_tuning(a.accordatura)
    opens = [t + a.capo for t in tuning]
    out = a.out or a.audio.with_name(a.audio.stem + "_tab")
    out.mkdir(parents=True, exist_ok=True)
    name = a.audio.stem + (f" - {a.parte}" if a.parte != "tutte" else "")

    with tempfile.TemporaryDirectory(prefix="chitarratab_") as tmp:
        tmp = pathlib.Path(tmp)
        log.info("1/5 decodifica audio (SoundCraft)")
        wav = decode_with_soundcraft(a.audio, tmp / f"{name}.wav")
        source = wav
        if a.separa:
            log.info("2/5 separazione della chitarra (demucs)")
            stem = separate_guitar(wav, tmp)
            source = tmp / f"{name} chitarra.wav"
            source.write_bytes(stem.read_bytes())
        else:
            log.info("2/5 separazione saltata (usa --separa per brani con band completa)")

        if (a.togli_voce and not a.separa) or a.posizione != "tutto":
            log.info("    tolgo la voce" if a.togli_voce and not a.separa else "    scelgo la posizione nello stereo")
            try:
                source = isolate_file(source, tmp / f"{name} senza voce.wav",
                                      a.togli_voce and not a.separa, a.posizione)
            except ValueError as e:
                log.error("%s", e)
                return 1

        log.info("3/5 trascrizione polifonica (basic-pitch)")
        onset = 1.0 - min(0.9, max(0.1, a.sensibilita))
        notes, activation = transcribe(source, min(opens), max(opens) + a.max_tasto, onset_threshold=onset)
        log.info("    %d note rilevate", len(notes))
        if not notes:
            log.error("nessuna nota trovata: prova --sensibilita 0.6 o --separa")
            return 1

        log.info("4/5 tempo, quantizzazione e diteggiatura")
        grid = beat_grid(source, notes, bpm=a.bpm, beats_per_bar=a.battiti, mix=wav)
        all_notes, notes = notes, select_part(notes, a.parte)
        if not notes:
            log.error("nessuna nota per la parte %s: prova --parte tutte", a.parte)
            return 1
        h = Harmony(activation, all_notes, grid)
        slices, start = quantize(notes, grid, pickup_beats=a.levare)
        slices = assign_frets(slices, tuning, capo=a.capo, max_fret=a.max_tasto,
                              shapes_at=lambda on: h.shapes((on + start) // grid.sub, opens))
        steps_per_bar = grid.sub * grid.beats_per_bar
        tonic, mode, fifths = h.key
        progression = h.track(slices, start, grid.sub)
        chords = {k: chordmod.chord_name(c, a.latino) for k, c in progression.items()}
        names = chordmod.NAMES_IT if a.latino else chordmod.NAMES_EN
        key_name = names[tonic] + ("m" if mode == "minor" else "")
        log.info("    %.0f BPM, tonalità %s, %d attacchi", grid.bpm, key_name, len(slices))

        log.info("5/5 scrittura file")
        tuning_txt = " ".join(n.strip() for n in string_labels(tuning))
        header = (f"{name}\nAccordatura: {tuning_txt}" + (f"  Capo: {a.capo}" if a.capo else "")
                  + f"\nTempo: {grid.bpm:.0f} BPM  Tonalità: {key_name}  ({a.battiti}/4, un trattino = 1/16, = la nota continua)\n")
        tab = render_tab(slices, opens, steps_per_bar, chords, a.battute_per_riga, header, tuning)
        (out / f"{name}.tab.txt").write_text(tab)
        (out / f"{name}.accordi.txt").write_text(
            render_chords(name, progression, (tonic, "m" if mode == "minor" else ""), tuning, a.capo, a.trasponi, steps_per_bar, names))
        (out / f"{name}.musicxml").write_text(
            to_musicxml(slices, opens, a.capo, steps_per_bar, grid.beats_per_bar, grid.bpm,
                        fifths, mode, chords, title=name))
        midi_path = out / f"{name}.mid"
        to_midi(slices, grid, start, midi_path)

        if not a.no_soundcraft:
            try:
                markers = [(grid.times[min(start + k, len(grid.times) - 1)], c) for k, c in chords.items()]
                tracks = [wav] + ([source] if source != wav else [])
                build_session(out / f"{name}.scraft", tracks, midi_path, markers)
            except Exception as e:  # la sessione è un extra: non fermare tutto
                log.warning("sessione SoundCraft non creata: %s", e)

    for f in sorted(out.iterdir()):
        if f.suffix in (".txt", ".musicxml", ".mid", ".scraft"):
            log.info("  %s", f)
    return 0


if __name__ == "__main__":
    sys.exit(main())
