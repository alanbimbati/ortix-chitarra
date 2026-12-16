"""Accordi e tonalità dalla sequenza dei battiti.

Ogni battito ha un peso per classe di altezza, preso dall'attivazione del modello (più completa delle sole note).
Un Viterbi sceglie la sequenza di fondamentali maggiori/minori: cambiare accordo costa, così un tocco fuori posto
non inventa un accordo nuovo.
"""
import numpy as np

NAMES_EN = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]
NAMES_IT = ["Do", "Do#", "Re", "Mib", "Mi", "Fa", "Fa#", "Sol", "Lab", "La", "Sib", "Si"]
QUALITIES = {"": (0, 4, 7), "m": (0, 3, 7), "5": (0, 7), "7": (0, 4, 7, 10), "maj7": (0, 4, 7, 11),
             "m7": (0, 3, 7, 10), "sus2": (0, 2, 7), "sus4": (0, 5, 7), "dim": (0, 3, 6)}
FRAME = 256 / 22050
SWITCH, BASS = 0.6, 0.45  # costo di un cambio d'accordo e peso del basso, scelti su GuitarSet

MAJOR = np.array([6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88])  # Krumhansl
MINOR = np.array([6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17])


def beat_chroma(activation, notes, beats):
    """(peso per classe di altezza, peso del solo basso) di ogni battito: due matrici [battito][12]."""
    n = len(beats) - 1
    C, B = np.zeros((n, 12)), np.zeros((n, 12))
    for i in range(n):
        a = int(np.ceil(beats[i] / FRAME))
        b = min(len(activation), int(np.ceil(beats[i + 1] / FRAME)))
        for p in range(88):
            if b > a:
                col = activation[a:b, p].astype(float)
                C[i, (p + 21) % 12] += col[col > 0.25].sum() * FRAME
    for x in notes:
        if x.pitch >= 52:  # dal Mi3 in su è quasi sempre una nota interna dell'accordo
            continue
        for i in range(n):
            d = min(x.end, beats[i + 1]) - max(x.start, beats[i])
            if d > 0:
                B[i, x.pitch % 12] += min(d, 0.6) * (0.3 + x.vel)
    return C, B


def decode(C, B):
    """Un accordo per battito: 0-11 maggiori, 12-23 minori (fondamentale = resto della divisione per 12)."""
    T = len(C)  # la fondamentale pesa un filo più della terza: una nota sola dà il suo accordo
    E = np.zeros((T, 24))
    for i in range(T):
        tot = C[i].sum()
        if tot <= 0:
            continue
        c, b = C[i] / tot, B[i] / (B[i].sum() + 1e-9)
        for r in range(12):
            for q in (0, 1):
                E[i, r + 12 * q] = (1.05 * c[r] + c[(r + 4 - q) % 12] + 0.8 * c[(r + 7) % 12] + 0.3 * c[(r + 10) % 12]
                                    - 0.5 * c[(r + 3 + q) % 12] + BASS * b[r])
    if not T:
        return []
    D, back = E[0].copy(), []
    for i in range(1, T):
        j = int(D.argmax())
        stay = D >= D[j] - SWITCH
        back.append(np.where(stay, np.arange(24), j))
        D = np.where(stay, D, D[j] - SWITCH) + E[i]
    seq = [int(D.argmax())]
    for p in reversed(back):
        seq.append(int(p[seq[-1]]))
    return seq[::-1]


def quality(c, minor):
    """Colore dell'accordo da 12 pesi ruotati sulla fondamentale. Nel dubbio resta il più semplice da suonare."""
    c = c / max(c.sum(), 1e-9)
    if minor:
        if c[6] > 0.12 and c[7] < 0.04:
            return "dim"
        return "m7" if c[10] > 0.12 else "m"
    if c[4] < 0.04 and max(c[2], c[5]) > 0.15:
        return "sus2" if c[2] > c[5] else "sus4"
    if c[4] < 0.02 and c[3] < 0.02:
        return "5"
    if c[10] > 0.12 and c[10] > c[11]:
        return "7"
    return "maj7" if c[11] > 0.12 else ""


def chord_track(seq, C, slices, start, sub):
    """{indice di griglia: (fondamentale, qualità)} a ogni cambio.

    Un tratto ha un nome solo se contiene un basso (sotto il Sol3) o almeno 3 note insieme: una melodia da sola
    non diventa una fila di accordi inventati.
    """
    harmonic = {(s.on + start) // sub for s in slices if len(s.pitches) >= 3 or min(s.pitches) < 55}
    if not slices:
        return {}
    first, end = start // sub, min(len(seq), max(s.on + start for s in slices) // sub + 1)
    out, last, i = {}, None, first
    while i < end:
        j = i
        while j < end and seq[j] == seq[i]:
            j += 1
        if any(k in harmonic for k in range(i, j)):
            root, minor = seq[i] % 12, seq[i] >= 12
            ch = (root, quality(np.roll(C[i:j].sum(0), -root), minor))
            if ch != last:
                out[i * sub - start] = ch
            last = ch
        else:
            last = None
        i = j
    return out


def chord_name(ch, latin=False):
    return (NAMES_IT if latin else NAMES_EN)[ch[0]] + ch[1]


def estimate_key(C, seq):
    """Krumhansl-Schmuckler più un piccolo premio al primo e all'ultimo accordo.

    Ritorna (tonica, 'major'|'minor', alterazioni in chiave)."""
    h = C.sum(0)
    sounding = [s for s, c in zip(seq, C) if c.sum() > 0]
    if not sounding:
        return 0, "major", 0
    best = (-9.0, 0, 0)
    for tonic in range(12):
        for m, prof in enumerate((MAJOR, MINOR)):
            r = float(np.corrcoef(h, np.roll(prof, tonic))[0, 1])
            r += 0.1 * (sounding[0] == tonic + 12 * m) + 0.1 * (sounding[-1] == tonic + 12 * m)
            if r > best[0]:
                best = (r, tonic, m)
    _, tonic, m = best
    fifths = {0: 0, 7: 1, 2: 2, 9: 3, 4: 4, 11: 5, 6: 6, 5: -1, 10: -2, 3: -3, 8: -4, 1: -5}[(tonic + 3 * m) % 12]
    return tonic, ("major", "minor")[m], fifths
