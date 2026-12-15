"""Tablatura ASCII."""
NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]


def string_labels(opens):
    names = [NOTE_NAMES[p % 12] for p in opens]
    names[-1] = names[-1].lower()  # convenzione: 1ª corda minuscola
    w = max(len(n) for n in names)
    return [n.ljust(w) for n in names]


def render_tab(slices, opens, steps_per_bar, chords=None, bars_per_line=4, header="", tuning=None):
    chords = chords or {}
    n_strings = len(opens)
    labels = string_labels(tuning or opens)  # col capo i tasti sono relativi al capotasto
    end = max((s.on + 1 for s in slices), default=1)
    n_bars = -(-end // steps_per_bar)
    cells = {}  # (step, corda) -> testo
    for s in slices:
        for st, f in s.frets:
            cells[(s.on, st)] = str(f)

    def bar_block(b):
        cols = []  # (testo accordo, [testo per corda dalla 1ª alla 6ª])
        for k in range(steps_per_bar):
            step = b * steps_per_bar + k
            col = [cells.get((step, st), "") for st in reversed(range(n_strings))]
            cols.append((chords.get(step, ""), col))
        chord_line, lines = "", [""] * n_strings
        for ch, col in cols:
            w = max(1, *(len(c) for c in col)) + 1
            if ch:
                chord_line = chord_line.ljust(len(lines[0])) + ch + " "
            for i, c in enumerate(col):
                lines[i] += c.ljust(w - 1, "-") + "-" if c else "-" * w
        return chord_line, lines

    out = [header] if header else []
    for first in range(0, n_bars, bars_per_line):
        chord_row = " " * (len(labels[0]) + 1)
        rows = [labels[n_strings - 1 - i] + "|" for i in range(n_strings)]
        for b in range(first, min(first + bars_per_line, n_bars)):
            ch, lines = bar_block(b)
            base = len(rows[0])
            chord_row = chord_row.ljust(base + 1) + ch
            rows = [r + "-" + l + "|" for r, l in zip(rows, lines)]
        out.append(f"[battuta {first + 1}]")
        if chord_row.strip():
            out.append(chord_row.rstrip())
        out.extend(rows)
        out.append("")
    return "\n".join(out)
