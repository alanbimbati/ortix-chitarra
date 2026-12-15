"""Genera un brano di prova (chitarra Karplus-Strong) con note note, per misurare la precisione."""
import json
import sys

import numpy as np
import soundfile as sf

SR = 44100


def pluck(freq, dur, vel=0.8, rng=np.random.default_rng(0)):
    n = int(dur * SR)
    period = int(SR / freq)
    buf = rng.uniform(-1, 1, period) * vel
    out = np.empty(n)
    for i in range(n):
        out[i] = buf[i % period]
        buf[i % period] = 0.996 * 0.5 * (buf[i % period] + buf[(i + 1) % period])
    return out


def song(bpm=96):
    b = 60 / bpm
    notes = []  # (start, dur, midi)
    # 4 battute di arpeggio: Am C G E (pattern a crome)
    shapes = {
        "Am": [45, 52, 57, 60, 64, 60, 57, 52],
        "C": [48, 52, 55, 60, 64, 60, 55, 52],
        "G": [43, 47, 50, 55, 59, 55, 50, 47],
        "E": [40, 47, 52, 56, 59, 56, 52, 47],
    }
    t = 0.0
    for name in ["Am", "C", "G", "E"]:
        for k, p in enumerate(shapes[name]):
            notes.append((t + k * b / 2, b / 2 * 1.6, p))
        t += 4 * b
    # 2 battute di accordi pennati (semiminime)
    for chord in ([45, 52, 57, 60, 64], [41, 48, 53, 57, 60]):  # Am, F
        for k in range(4):
            for j, p in enumerate(chord):
                notes.append((t + k * b + j * 0.012, b * 0.9, p))
        t += 4 * b
    # 2 battute di melodia in sedicesimi/crome
    mel = [76, 74, 72, 71, 72, 74, 76, 79, 81, 79, 76, 74, 72, 71, 69, 69]
    for k, p in enumerate(mel):
        notes.append((t + k * b / 2, b / 2, p))
    t += 8 * b
    total = t + 1.5
    y = np.zeros(int(total * SR))
    for s, d, p in notes:
        x = pluck(440 * 2 ** ((p - 69) / 12), d + 0.3)
        env = np.ones_like(x)
        rel = int(0.05 * SR)
        cut = int(d * SR)
        env[cut:cut + rel] = np.linspace(1, 0, len(env[cut:cut + rel]))
        env[cut + rel:] = 0
        i = int(s * SR)
        y[i:i + len(x)] += (x * env)[: len(y) - i]
    y /= np.abs(y).max() * 1.1
    return y, notes


if __name__ == "__main__":
    y, notes = song()
    sf.write(sys.argv[1], y, SR)
    json.dump(notes, open(sys.argv[2], "w"))
    print(len(notes), "note,", round(len(y) / SR, 1), "s")
