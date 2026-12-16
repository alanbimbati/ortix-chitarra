"""Misura e taratura su GuitarSet (chitarra vera annotata, CC-BY 4.0).

Dati: parquet di https://huggingface.co/datasets/jhartquist/guitarset (data/train/NNNN.parquet), serve pyarrow.
    python tests/guitarset.py prepara CARTELLA     trascrive e salva cache.pkl
    python tests/guitarset.py pesi CARTELLA        stima i pesi del filtro sulle note false (chitarristi di taratura)
    python tests/guitarset.py misura CARTELLA      numeri su taratura e verifica
Taratura: chitarristi 0 e 3 (parquet 0000, 0009); verifica: 2 e 5 (0006, 0015).
Nota: basic-pitch è stato addestrato anche su GuitarSet, quindi i valori assoluti delle note sono ottimisti.
"""
import io
import pathlib
import pickle
import sys
import tempfile
from collections import Counter

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from chitarratab import transcribe as T  # noqa: E402
from chitarratab.fretboard import assign_frets  # noqa: E402
from chitarratab.rhythm import beat_grid, quantize  # noqa: E402
from chitarratab.shapes import Harmony  # noqa: E402

STD = [40, 45, 50, 55, 59, 64]
TUNE = (0, 3)
PC = {n: i for i, n in enumerate(["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"])}
PC.update(Db=1, Eb=3, Gb=6, Ab=8, Bb=10, Cb=11)


def prepare(d):
    import pyarrow.parquet as pq
    import soundfile as sf
    real, rows = T.clean_notes, []
    T.clean_notes = lambda notes, *_: notes  # in cache vanno le note grezze
    for f in sorted(d.glob("*.parquet")):
        cols = ["track_id", "player", "style", "key", "mode", "duration_s", "audio_mono_mic", "notes", "chords", "beats_s"]
        for r in pq.read_table(f, columns=cols).to_pylist():
            with tempfile.NamedTemporaryFile(suffix=".wav") as w:
                y, sr = sf.read(io.BytesIO(r.pop("audio_mono_mic")["bytes"]))
                sf.write(w.name, y, sr)
                r["raw"], r["act"] = T.transcribe(w.name, 40, 84)
                r["grid"] = beat_grid(w.name, r["raw"])
            rows.append(r)
    T.clean_notes = real
    pickle.dump(rows, open(d / "cache.pkl", "wb"))


def pairs(notes, truth):
    used, out = set(), []
    for n in notes:
        c = [(abs(g["onset_s"] - n.start), i) for i, g in enumerate(truth)
             if i not in used and round(g["midi"]) == n.pitch and abs(g["onset_s"] - n.start) < 0.05]
        if c:
            used.add(min(c)[1])
            out.append((n, truth[min(c)[1]]))
    return out


def fit(rows):
    from scipy.optimize import minimize
    X, y = [], []
    for r in rows:
        if r["player"] in TUNE:
            raw = sorted(r["raw"], key=lambda n: (n.start, n.pitch))
            ok = {id(n) for n, _ in pairs(raw, r["notes"])}
            X.append(T.note_features(raw))
            y += [id(n) in ok for n in raw]
    X, y = np.vstack(X), np.array(y, float)
    mu, sd = X.mean(0), X.std(0)
    Z = np.c_[(X - mu) / sd, np.ones(len(X))]
    w = minimize(lambda w: np.mean(np.logaddexp(0, Z @ w) - y * (Z @ w)) + 1e-3 * w[:-1] @ w[:-1], np.zeros(Z.shape[1])).x
    print("GHOST_WEIGHTS =", tuple(float(round(v, 4)) for v in w[:-1] / sd), "\nGHOST_BIAS =", round(float(w[-1] - (w[:-1] / sd) @ mu), 4))


def label(s):
    if s in ("N", "X"):
        return None
    r, q = s.split(":")
    return PC[r], q.startswith(("min", "hdim", "dim"))


def measure(rows):
    for name, group in (("taratura", [r for r in rows if r["player"] in TUNE]), ("verifica", [r for r in rows if r["player"] not in TUNE])):
        c = Counter()
        for r in group:
            notes, st, g = T.clean_notes(r["raw"]), r["style"], r["grid"]
            c["tp" + st] += len(pairs(notes, r["notes"])); c["n" + st] += len(notes); c["g" + st] += len(r["notes"])
            h = Harmony(r["act"], notes, g)
            c["key"] += h.key[:2] == (PC[r["key"]], r["mode"])
            sl, start = quantize(notes, g)
            sl = assign_frets(sl, STD, shapes_at=lambda on: h.shapes((on + start) // g.sub, STD))
            for s in sl:
                t = g.times[min(s.on + start, len(g.times) - 1)]
                for (string, f) in s.frets:
                    m = [x for x in r["notes"] if round(x["midi"]) == STD[string] + f and abs(x["onset_s"] - t) < 0.09]
                    c["s" + st] += bool(m); c["sok" + st] += bool(m) and m[0]["string"] == string
            if st == "comp":
                tr = h.track(sl, start, g.sub); ks = sorted(tr)
                for x in np.arange(0.5, r["duration_s"] - 0.5, 0.1):
                    true = next((label(k["label"]) for k in r["chords"] if k["onset_s"] <= x < k["offset_s"]), None)
                    if true is None:
                        continue
                    cur = [k for k in ks if k <= np.searchsorted(g.times, x) - 1 - start]
                    c["ch"] += 1
                    if cur:
                        root, q = tr[cur[-1]]
                        c["root"] += root == true[0]; c["full"] += (root, q in ("m", "m7", "dim")) == true
        print(name, *(f"{s}: precisione {c['tp'+s]/c['n'+s]:.3f} recall {c['tp'+s]/c['g'+s]:.3f} corda {c['sok'+s]/c['s'+s]:.3f};" for s in ("comp", "solo")),
              f"accordi: fondamentale {c['root']/c['ch']:.3f} magg/min {c['full']/c['ch']:.3f}; tonalità {c['key']}/{len(group)}")


if __name__ == "__main__":
    cmd, d = sys.argv[1], pathlib.Path(sys.argv[2])
    if cmd == "prepara":
        prepare(d)
    else:
        {"pesi": fit, "misura": measure}[cmd](pickle.load(open(d / "cache.pkl", "rb")))
