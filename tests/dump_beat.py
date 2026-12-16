"""Dati di parità per i battiti dall'audio: scrive beat.s16 (brano sintetico, mono 22050) e beat.json nella cartella data."""
import json
import pathlib
import sys

import librosa
import numpy as np
import soundfile as sf

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from synth_guitar import song  # noqa: E402
from chitarratab.beat import SR, beats_from_audio, envelope, period  # noqa: E402
from chitarratab.model import Note  # noqa: E402
from chitarratab.rhythm import beat_grid  # noqa: E402

out = pathlib.Path(sys.argv[1])
y, truth = song(96)
pcm = (librosa.resample(y, orig_sr=44100, target_sr=SR)[:SR * 14] * 32000).astype("<i2")
pcm.tofile(out / "beat.s16")
wav = pathlib.Path(sys.argv[2])
sf.write(wav, pcm, SR, subtype="PCM_16")
x = pcm / 32768
notes = [Note(s, s + d, p, 0.6) for s, d, p in truth if s < 14]
json.dump({"period": period(envelope(x)), "heard": list(beats_from_audio(x)), "beats": beat_grid(wav, notes).beats,
           "notes": [[n.start, n.end, n.pitch, n.vel] for n in notes]}, open(out / "beat.json", "w"))
