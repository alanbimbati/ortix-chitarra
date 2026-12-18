"""Tablatura ASCII e foglio accordi."""
from .shapes import shapes

NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]


def string_labels(opens):
    names = [NOTE_NAMES[p % 12] for p in opens]
    names[-1] = names[-1].lower()  # convenzione: 1ª corda minuscola
    w = max(len(n) for n in names)
    return [n.ljust(w) for n in names]


def ringing(slices):
    """Fine (in sedicesimi) di ogni nota, per corda: una corda smette di suonare quando ne parte un'altra sulla stessa corda."""
    ends, nxt = {}, {}
    for i in reversed(range(len(slices))):
        s = slices[i]
        for st, _ in s.frets:
            ends[(i, st)] = min(s.on + s.dur, nxt.get(st, s.on + s.dur))
            nxt[st] = s.on
    return ends


def render_tab(slices, opens, steps_per_bar, chords=None, bars_per_line=4, header="", tuning=None):
    chords = chords or {}
    n_strings = len(opens)
    labels = string_labels(tuning or opens)  # col capo i tasti sono relativi al capotasto
    end = max((s.on + 1 for s in slices), default=1)
    n_bars = -(-end // steps_per_bar)
    cells = {}  # (step, corda) -> (testo, la nota continua nel sedicesimo dopo)
    ends = ringing(slices)
    for i, s in enumerate(slices):
        for st, f in s.frets:
            end = ends[(i, st)]
            cells[(s.on, st)] = (str(f), end > s.on + 1)
            for k in range(s.on + 1, end):
                cells[(k, st)] = ("", k + 1 < end)

    def bar_block(b):
        cols = []  # (testo accordo, [testo per corda dalla 1ª alla 6ª])
        for k in range(steps_per_bar):
            step = b * steps_per_bar + k
            col = [cells.get((step, st)) for st in reversed(range(n_strings))]
            cols.append((chords.get(step, ""), col))
        chord_line, lines = "", [""] * n_strings
        for ch, col in cols:
            w = max([1] + [len(c[0]) for c in col if c]) + 1
            if ch:
                chord_line = chord_line.ljust(len(lines[0])) + ch + " "
            for i, c in enumerate(col):
                if c is None:
                    lines[i] += "-" * w
                elif c[0]:  # attacco: il tasto, poi "=" se la nota continua
                    lines[i] += c[0].ljust(w, "=" if c[1] else "-")
                else:  # la nota suona ancora: "=" fino all'ultimo carattere della sua durata
                    lines[i] += "=" * (w - 1) + ("=" if c[1] else "-")
        return chord_line, lines

    out = [header] if header else []
    for first in range(0, n_bars, bars_per_line):
        chord_row = " " * len(labels[0])
        rows = [labels[n_strings - 1 - i] + "|" for i in range(n_strings)]
        for b in range(first, min(first + bars_per_line, n_bars)):
            ch, lines = bar_block(b)
            base = len(rows[0])
            chord_row = chord_row.ljust(base) + ch
            rows = [r + l + "|" for r, l in zip(rows, lines)]
        out.append(f"[battuta {first + 1}]")
        if chord_row.strip():
            out.append(chord_row.rstrip())
        out.extend(rows)
        out.append("")
    return "\n".join(out)


def render_chords(title, progression, key, tuning, capo, semitones, steps_per_bar, names):
    """Foglio accordi: posizione più comoda di ognuno e giro battuta per battuta. Con il capotasto i nomi sono quelli delle forme."""
    def played(ch):
        return (ch[0] + semitones - capo) % 12, ch[1]

    def name(ch):
        return names[ch[0]] + ch[1]

    lines = [title, f"Tonalità: {name(((key[0] + semitones) % 12, key[1]))}" + (f"  Capotasto: {capo}" if capo else ""), ""]
    for ch in dict.fromkeys(played(c) for _, c in sorted(progression.items())):
        sh = shapes(*ch, tuning)
        lines.append(f"{name(ch):8}" + (" ".join("x" if f < 0 else str(f) for f in sh[0]) if sh else ""))
    bars = [[] for _ in range(max(progression, default=-1) // steps_per_bar + 1)]
    for k, ch in sorted(progression.items()):
        bars[max(0, k) // steps_per_bar].append(name(played(ch)))
    lines.append("")
    for i in range(0, len(bars), 4):
        lines.append(f"{i + 1:3} | " + " | ".join(" ".join(b) or "%" for b in bars[i:i + 4]) + " |")
    return "\n".join(lines) + "\n"
