"""Divide le note tra chitarra solista (una linea melodica) e ritmica (tutto il resto)."""
from .model import Note

PARTS = ("tutte", "solista", "ritmica")


def lead_flags(notes: list[Note], win: float = 0.05) -> list[bool]:
    """Catena di note, al massimo una per attacco, che sta sopra l'accompagnamento (conta soprattutto l'altezza).

    `notes` va ordinata per (inizio, altezza).
    """
    clusters: list[list[int]] = []
    for i, n in enumerate(notes):
        if clusters and n.start - notes[clusters[-1][0]].start <= win:
            clusters[-1].append(i)
        else:
            clusters.append([i])
    # accompagnamento: le note degli accordi, tolta la più acuta che può essere l'assolo
    chordal = [notes[i] for cl in clusters if len(cl) >= 3 for i in sorted(cl, key=lambda k: notes[k].pitch)[:-1]]
    best = [0.0] * len(notes)
    prev = [-1] * len(notes)
    for ci, cl in enumerate(clusters):
        for i in cl:
            n = notes[i]
            near = [m for m in chordal if abs(m.start - n.start) <= 2.0]
            if near:
                w = sum(m.vel for m in near)
                center = sum(m.pitch * m.vel for m in near) / w
                s = 0.5 * (n.vel - w / len(near)) + min(0.6, max(-0.6, 0.06 * (n.pitch - center - 7)))
            else:  # nessun accordo intorno: la linea è la nota più acuta
                s = 0.3 if notes[i].pitch == max(notes[j].pitch for j in cl) else -0.3
            below = [notes[j].pitch for j in cl if notes[j].pitch < n.pitch]
            if len(cl) >= 3 and (max(notes[j].pitch for j in cl) > n.pitch or n.pitch - max(below) <= 5):
                s -= 0.5  # è dentro un accordo
            best[i] = s
            for pc in clusters[max(0, ci - 8):ci]:
                for j in pc:
                    gap = n.start - notes[j].start
                    if gap > 2.0:
                        continue
                    v = best[j] + s - 0.04 * max(0, abs(n.pitch - notes[j].pitch) - 4)
                    if v > best[i]:
                        best[i], prev[i] = v, j
    # catene dalla migliore in giù: un assolo può fermarsi e riprendere
    flags, used = [False] * len(notes), [False] * len(notes)
    owner = {i: ci for ci, cl in enumerate(clusters) for i in cl}
    taken = set()
    for i in sorted(range(len(notes)), key=lambda k: (-best[k], k)):
        if best[i] <= 0.6 or used[i]:
            continue
        chain = []
        while i >= 0 and not used[i]:
            chain.append(i)
            used[i] = True
            i = prev[i]
        for j in chain:
            if owner[j] not in taken:
                taken.add(owner[j])
                flags[j] = True
    return flags


def select_part(notes: list[Note], part: str) -> list[Note]:
    if part == "tutte":
        return notes
    flags = lead_flags(notes)
    return [n for n, f in zip(notes, flags) if f == (part == "solista")]
