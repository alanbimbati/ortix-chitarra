"""Esporta dati di riferimento per i test di parità della versione Android (Kotlin)."""
import json
import pathlib
import sys
import warnings

import numpy as np

warnings.simplefilter("ignore")
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import chitarratab.transcribe as T  # noqa: E402
from basic_pitch import ICASSP_2022_MODEL_PATH  # noqa: E402
from basic_pitch.inference import Model, run_inference  # noqa: E402
from basic_pitch.note_creation import model_output_to_notes  # noqa: E402
from chitarratab import chords as C  # noqa: E402
from chitarratab.fretboard import assign_frets  # noqa: E402
from chitarratab.model import TUNINGS  # noqa: E402
from chitarratab.shapes import Harmony, shapes  # noqa: E402
from chitarratab.render_text import render_tab, string_labels  # noqa: E402
from chitarratab.rhythm import beat_grid, quantize  # noqa: E402

wav, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
model = Model(pathlib.Path(ICASSP_2022_MODEL_PATH).with_suffix(".onnx"))
act = run_inference(str(wav), model)
for k in ("note", "onset"):
    act[k].astype("<f4").tofile(out / f"{k}.f32")
hz = lambda m: 440.0 * 2 ** ((m - 69) / 12)  # noqa: E731
_, ev = model_output_to_notes(act, onset_thresh=0.6, frame_thresh=0.4, min_note_len=int(np.round(60 / 1000 * 22050 / 256)),
                              min_freq=hz(40 - 0.5), max_freq=hz(84 + 0.5), melodia_trick=True)
raw = sorted([T.Note(float(s), float(e), int(p), float(a)) for s, e, p, a, _ in ev], key=lambda n: (n.start, n.pitch))
notes = T.clean_notes(raw)
import soundfile as sf  # noqa: E402
dur = sf.info(str(wav)).duration
import chitarratab.rhythm as R  # noqa: E402
R.beats_from_audio = lambda x: None  # qui il tempo dalle sole note; quello dall'audio e' in dump_beat.py
grid = beat_grid(wav, notes)
slices, start = quantize(notes, grid)
STD = [40, 45, 50, 55, 59, 64]
h = Harmony(act["note"], notes, grid)
slices = assign_frets(slices, STD, shapes_at=lambda on: h.shapes((on + start) // 4, STD))
ch = {k: C.chord_name(v) for k, v in h.track(slices, start, 4).items()}
tonic, mode, fifths = h.key
json.dump([[[t + capo for t in tun], r, q, shapes(r, q, [t + capo for t in tun])] for tun in TUNINGS.values() for capo in (0, 2)
           for r in range(12) for q in C.QUALITIES], open(out / "shapes.json", "w"))
header = f"prova\nAccordatura: {' '.join(n.strip() for n in string_labels([40,45,50,55,59,64]))}\nTempo: {grid.bpm:.0f} BPM  Tonalità: {C.NAMES_EN[tonic] + ('m' if mode == 'minor' else '')}  (4/4, un trattino = 1/16, = la nota continua)\n"
tab = render_tab(slices, [40, 45, 50, 55, 59, 64], 16, ch, 4, header, [40, 45, 50, 55, 59, 64])
json.dump({"frames": int(act["note"].shape[0]), "duration": dur,
           "raw": [[n.start, n.end, n.pitch, n.vel] for n in raw],
           "clean": [[n.start, n.end, n.pitch, n.vel] for n in notes],
           "bpm": grid.bpm, "beats": list(map(float, grid.beats)), "start": start,
           "chords": {str(k): v for k, v in ch.items()}, "tab": tab}, open(out / "expected.json", "w"))
print("frames", act["note"].shape, "raw", len(raw), "clean", len(notes), "bpm", grid.bpm)
