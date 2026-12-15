"""Audio -> note: decodifica con SoundCraft, separazione (demucs), trascrizione (basic-pitch)."""
import logging
import os
import pathlib
import shutil
import subprocess
import sys
import warnings

from .model import Note

log = logging.getLogger(__name__)


def decode_with_soundcraft(src: pathlib.Path, dst: pathlib.Path, rate: int = 44100) -> pathlib.Path:
    """Converte qualsiasi formato letto da SoundCraft (mp3, m4a, mp4, ogg...) in WAV."""
    exe = shutil.which("soundcraft-cli")
    if exe is None:
        if src.suffix.lower() in (".wav", ".flac"):
            return src
        exe_ff = shutil.which("ffmpeg")
        if exe_ff is None:
            raise RuntimeError("serve soundcraft-cli o ffmpeg per leggere " + src.suffix)
        subprocess.run([exe_ff, "-y", "-loglevel", "error", "-i", str(src), "-ar", str(rate), str(dst)], check=True)
        return dst
    subprocess.run([exe, "convert", str(src), str(dst), "--rate", str(rate), "--bit-depth", "16"],
                   check=True, stdout=subprocess.DEVNULL)
    return dst


def separate_guitar(wav: pathlib.Path, workdir: pathlib.Path, model: str = "htdemucs_6s") -> pathlib.Path:
    """Isola la chitarra con demucs (htdemucs_6s ha una traccia 'guitar')."""
    try:
        import demucs  # noqa: F401
    except ImportError as e:
        raise RuntimeError("demucs non installato: pip install demucs") from e
    out = workdir / "demucs"
    cmd = [sys.executable, "-m", "demucs", "-n", model, "--two-stems", "guitar",
           "-o", str(out), "-d", "cpu", str(wav)]
    log.info("separazione chitarra con demucs (%s), può richiedere qualche minuto...", model)
    subprocess.run(cmd, check=True)
    stem = out / model / wav.stem / "guitar.wav"
    if not stem.exists():
        raise RuntimeError(f"demucs non ha prodotto {stem}")
    return stem


def transcribe(wav: pathlib.Path, lowest: int, highest: int,
               onset_threshold: float = 0.6, frame_threshold: float = 0.4,
               min_note_ms: float = 60.0) -> list[Note]:
    """Trascrizione polifonica con basic-pitch (modello ONNX, niente tensorflow)."""
    os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "3")
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        root = logging.getLogger()
        prev = root.level
        root.setLevel(logging.ERROR)  # basic-pitch avvisa per ogni backend mancante
        try:
            from basic_pitch import ICASSP_2022_MODEL_PATH
            from basic_pitch.inference import Model, predict
        finally:
            root.setLevel(prev)
        onnx = pathlib.Path(ICASSP_2022_MODEL_PATH).with_suffix(".onnx")
        model = Model(onnx)
        hz = lambda m: 440.0 * 2 ** ((m - 69) / 12)  # noqa: E731
        _, _, events = predict(
            str(wav), model,
            onset_threshold=onset_threshold,
            frame_threshold=frame_threshold,
            minimum_note_length=min_note_ms,
            minimum_frequency=hz(lowest - 0.5),
            maximum_frequency=hz(highest + 0.5),
            melodia_trick=True,
        )
    notes = [Note(float(s), float(e), int(p), float(a)) for s, e, p, a, _ in events]
    notes.sort(key=lambda n: (n.start, n.pitch))
    return clean_notes(notes)


HARMONICS = (12, 19, 24, 28)  # parziali tipiche: ottava, dodicesima, due ottave, 17ª


def clean_notes(notes: list[Note], win: float = 0.045, ratio: float = 0.6) -> list[Note]:
    """Toglie le armoniche fantasma: parziali deboli di una nota più grave attaccata insieme."""
    keep = []
    for n in notes:
        ghost = False
        together = sum(1 for m in notes if abs(m.start - n.start) <= win)
        if together >= 3:  # accordo pennato: le ottave sono note vere
            keep.append(n)
            continue
        for m in notes:
            if m is n or abs(m.start - n.start) > win:
                continue
            d = n.pitch - m.pitch
            if d in HARMONICS and n.vel < ratio * m.vel:
                ghost = True  # parziale di una nota più grave e più forte
                break
        if not ghost:
            keep.append(n)
    return keep
