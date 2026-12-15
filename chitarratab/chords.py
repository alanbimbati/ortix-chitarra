"""Riconoscimento semplice degli accordi (template matching sulle classi di altezza)."""
NAMES_EN = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]
NAMES_IT = ["Do", "Do#", "Re", "Mib", "Mi", "Fa", "Fa#", "Sol", "Lab", "La", "Sib", "Si"]

QUALITIES = {  # nome: (intervalli, penalità di complessità)
    "": ([0, 4, 7], 0.0),
    "m": ([0, 3, 7], 0.0),
    "5": ([0, 7], 0.15),
    "7": ([0, 4, 7, 10], 0.25),
    "maj7": ([0, 4, 7, 11], 0.3),
    "m7": ([0, 3, 7, 10], 0.25),
    "sus2": ([0, 2, 7], 0.3),
    "sus4": ([0, 5, 7], 0.3),
    "dim": ([0, 3, 6], 0.4),
    "add9": ([0, 2, 4, 7], 0.4),
}


def name_chord(weights, bass_pc, latin=False):
    """weights: 12 pesi per classe di altezza. Ritorna il nome o None se troppo incerto."""
    total = sum(weights)
    if total <= 0 or sum(1 for w in weights if w > 0.05 * total) < 2:
        return None
    best, best_score = None, -1e9
    for root in range(12):
        for q, (ivs, pen) in QUALITIES.items():
            pcs = {(root + i) % 12 for i in ivs}
            inside = sum(weights[p] for p in pcs)
            missing = sum(1 for p in pcs if weights[p] < 0.03 * total)
            score = inside / total - 0.5 * (total - inside) / total - 0.25 * missing - pen * 0.3
            if root == bass_pc:
                score += 0.15
            if score > best_score:
                best, best_score = (root, q), score
    if best_score < 0.35:
        return None
    names = NAMES_IT if latin else NAMES_EN
    root, q = best
    name = names[root] + q
    if bass_pc is not None and bass_pc != root and weights[bass_pc] > 0:  # rivolto
        name += "/" + names[bass_pc]
    return name


def chord_track(slices, steps_per_window, steps_per_bar, latin=False):
    """Ritorna {indice_griglia: nome} per ogni finestra in cui l'accordo cambia.

    Una finestra viene nominata solo se ha un basso (nota sotto il Sol3) o un accordo
    di almeno 3 note: così le melodie sole non diventano accordi inventati.
    Il basso conta per il "/" solo se è anche la nota più grave della battuta.
    """
    if not slices:
        return {}
    end = max(s.on + s.dur for s in slices)
    bar_low = {}
    for s in slices:
        b = s.on // steps_per_bar
        bar_low[b] = min(bar_low.get(b, 999), min(s.pitches))
    out, last = {}, None
    for w0 in range(0, end, steps_per_window):
        w1 = w0 + steps_per_window
        weights = [0.0] * 12
        low, harmonic = None, False
        for s in slices:
            a, b = max(s.on, w0), min(s.on + s.dur, w1)
            if b <= a:
                continue
            harmonic |= len(s.pitches) >= 3 or min(s.pitches) < 55
            for p, v in zip(s.pitches, s.vels):
                weights[p % 12] += (b - a) * (0.3 + v)
                low = p if low is None else min(low, p)
        if not harmonic:
            last = None
            continue
        bass = low % 12 if low is not None and low == bar_low.get(w0 // steps_per_bar) else None
        name = name_chord(weights, bass, latin)
        if name and name != last:
            out[w0] = name
            last = name
    return out
