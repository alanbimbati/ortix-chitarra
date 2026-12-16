"""Audio -> note: decodifica con SoundCraft, separazione (demucs), trascrizione (basic-pitch)."""
import logging
import os
import pathlib
import shutil
import subprocess
import sys
import warnings

import numpy as np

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
               min_note_ms: float = 60.0) -> tuple[list[Note], np.ndarray]:
    """Trascrizione polifonica con basic-pitch (modello ONNX, niente tensorflow).

    Ritorna le note e l'attivazione grezza [frame][88 tasti], che serve a riconoscere gli accordi.
    """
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
        activation, _, events = predict(
            str(wav), model,
            onset_threshold=onset_threshold,
            frame_threshold=frame_threshold,
            minimum_note_length=min_note_ms,
            minimum_frequency=hz(lowest - 0.5),
            maximum_frequency=hz(highest + 0.5),
            melodia_trick=True,
        )
    notes = [Note(float(s), float(e), int(p), float(a)) for s, e, p, a, _ in events]
    return clean_notes(notes, strictness_for(onset_threshold)), activation["note"]


def strictness_for(onset_threshold: float) -> float:
    """Con la sensibilità normale (soglia 0,6) vale 0,45; chi alza la sensibilità vuole più note."""
    return 0.45 * min(1.5, onset_threshold / 0.6)


HARMONICS = (12, 19, 24, 28)  # parziali tipiche: ottava, dodicesima, due ottave, 17ª

# Regressione logistica "nota vera / nota falsa", stimata su GuitarSet (tests/guitarset.py fit).
GHOST_WEIGHTS = (4.0917, 8.2955, 0.4352, -17.0989, -4.4719, -10.7828, 0.4065, -0.4014, 1.1089, -4.5519, 1.3161, 0.469, 12.827)
GHOST_BIAS = -5.2061


def note_features(notes: list[Note]) -> np.ndarray:
    """Indizi per capire se una nota è vera: forza rispetto alle vicine, durata, armoniche, ripetizioni."""
    S, E, P, V = (np.array([getattr(n, k) for n in notes], float) for k in ("start", "end", "pitch", "vel"))
    out = []
    for i, n in enumerate(notes):
        around = np.median(V[np.abs(S - n.start) < 1.5])
        together = np.abs(S - n.start) <= 0.045
        together[i] = False
        ringing = (S < n.start - 0.045) & (E > n.start + 0.02)
        partial = np.isin(n.pitch - P, HARMONICS)
        before = np.flatnonzero((P == n.pitch) & (S < n.start))
        repeated = 0.0  # stessa nota riattaccata senza pausa, più piano: di solito è ancora quella di prima
        if len(before) and n.start - E[before[-1]] < 0.06:
            repeated = max(0.0, V[before[-1]] - n.vel)
        above = (V[together & partial] - n.vel).max(initial=0.0)
        strum = float(together.sum() >= 2)  # in una pennata le note interne sono piano ma vere
        out.append([n.vel, n.vel - around, np.log(n.end - n.start),
                    above, (V[ringing & partial] - n.vel).max(initial=0.0),
                    repeated, float(together.any()), float(ringing.any()),
                    n.pitch / 12, max(0, n.pitch - 72) / 12, max(0, 48 - n.pitch) / 12, strum, above * strum])
    return np.array(out).reshape(len(notes), 13)


def clean_notes(notes: list[Note], strictness: float = 0.45) -> list[Note]:
    """Toglie le note false: armoniche, tocchi, rumori delle dita. `strictness`: probabilità minima per tenerla."""
    if len(notes) < 2:
        return list(notes)
    notes = sorted(notes, key=lambda n: (n.start, n.pitch))
    p = 1 / (1 + np.exp(-(note_features(notes) @ np.array(GHOST_WEIGHTS) + GHOST_BIAS)))
    return [n for n, q in zip(notes, p) if q >= strictness]
