"""Posizioni degli accordi sulla chitarra: forme aperte note, barré, e ricerca per le altre accordature."""
import itertools

from .chords import QUALITIES, beat_chroma, chord_track, decode, estimate_key

STANDARD = [40, 45, 50, 55, 59, 64]
X = -1  # corda muta
# forme aperte, dalla 6ª corda (grave) alla 1ª; chiave = (fondamentale, qualità)
OPEN = {
    (0, ""): "x32010", (2, ""): "xx0232", (4, ""): "022100", (7, ""): "320003", (9, ""): "x02220",
    (2, "m"): "xx0231", (4, "m"): "022000", (9, "m"): "x02210",
    (0, "7"): "x32310", (2, "7"): "xx0212", (4, "7"): "020100", (7, "7"): "320001", (9, "7"): "x02020", (11, "7"): "x21202",
    (0, "maj7"): "x32000", (2, "maj7"): "xx0222", (4, "maj7"): "021100", (5, "maj7"): "xx3210", (7, "maj7"): "320002", (9, "maj7"): "x02120",
    (2, "m7"): "xx0211", (4, "m7"): "020000", (9, "m7"): "x02010",
    (2, "sus2"): "xx0230", (9, "sus2"): "x02200", (2, "sus4"): "xx0233", (4, "sus4"): "022200", (9, "sus4"): "x02230",
    (4, "5"): "022xxx", (9, "5"): "x022xx", (2, "5"): "xx023x",
}
# forme mobili: (semitoni della fondamentale sopra la corda a vuoto 6ª o 5ª) -> tasti relativi al barré
MOVABLE = {
    "": ((4, "022100"), (9, "x02220")), "m": ((4, "022000"), (9, "x02210")), "7": ((4, "020100"), (9, "x02020")),
    "m7": ((4, "020000"), (9, "x02010")), "maj7": ((4, "0x110x"), (9, "x02120")), "sus4": ((4, "022200"), (9, "x02230")),
    "sus2": ((9, "x02200"),), "5": ((4, "022xxx"), (9, "x022xx")), "dim": ((9, "x0121x"),),
}


def _parse(s, shift=0):
    return tuple(X if c == "x" else int(c) + shift for c in s)


def difficulty(sh):
    """0 = comoda con corde a vuoto; cresce con barré, ampiezza e posizione alta."""
    fr = [f for f in sh if f > 0]
    if not fr:
        return 0.0
    barre = 0 not in sh and sh.count(min(fr)) >= 2 and len(fr) > 4
    return (2.0 if barre else 0.0) + 0.3 * (min(fr) - 1) + 0.5 * max(0, max(fr) - min(fr) - 2) + 0.1 * len(fr)


def _search(root, quality, tuning):
    """Per accordature diverse dalla standard: la forma più comoda che contiene tutte le note."""
    pcs = {(root + i) % 12 for i in QUALITIES[quality]}
    best = None
    for pos in range(1, 10):
        opts = [[f for f in [0, *range(pos, pos + 4)] if (o + f) % 12 in pcs] for o in tuning]
        for skip in range(0, 3):  # corde gravi mute
            if any(not o for o in opts[skip:]):
                continue
            for c in itertools.product(*opts[skip:]):
                if (tuning[skip] + c[0]) % 12 != root or {(o + f) % 12 for o, f in zip(tuning[skip:], c)} != pcs:
                    continue
                sh = (X,) * skip + c
                fr = [f for f in sh if f > 0]
                if len(fr) > 4 and not (0 not in sh and fr.count(min(fr)) >= len(fr) - 3):
                    continue
                cost = difficulty(sh) + 0.4 * skip
                if best is None or cost < best[0] - 1e-9:
                    best = (cost, sh)
    return [best[1]] if best else []


def shapes(root, quality, tuning=None):
    """Forme per un accordo, dalla più comoda. `tuning`: corde a vuoto, capotasto compreso."""
    tuning = list(tuning or STANDARD)
    off = tuning[0] - STANDARD[0]
    if [t - off for t in tuning] != STANDARD:
        return _search(root, quality, tuning)
    r = (root - off) % 12
    out = [_parse(OPEN[r, quality])] if (r, quality) in OPEN else []
    for base, s in MOVABLE[quality]:
        sh = _parse(s, (r - base) % 12)
        if (r - base) % 12 and sh not in out:
            out.append(sh)
    return sorted(out, key=difficulty)


class Harmony:
    """Accordi, tonalità e forme di un brano."""

    def __init__(self, activation, notes, grid):
        self.C, B = beat_chroma(activation, notes, grid.beats)
        self.seq = decode(self.C, B)
        self.key = estimate_key(self.C, self.seq)
        self._cache = {}

    def track(self, slices, start, sub):
        return chord_track(self.seq, self.C, slices, start, sub)

    def shapes(self, beat, tuning):
        if not self.seq:
            return ()
        c = self.seq[min(beat, len(self.seq) - 1)]
        if c not in self._cache:
            self._cache[c] = shapes(c % 12, "m" if c >= 12 else "", tuning)
        return self._cache[c]
