"""Diteggiatura: assegna corda e tasto a ogni nota minimizzando sforzo e spostamenti (Viterbi)."""
from .model import Slice
from .shapes import difficulty

MAX_CANDIDATES = 80


def fold_into_range(p: int, lo: int, hi: int) -> int:
    while p < lo:
        p += 12
    while p > hi:
        p -= 12
    return p


def _candidates(pitches, opens, max_fret, max_span):
    """Tutte le assegnazioni nota->corda distinte e suonabili."""
    opts = []
    for p in pitches:
        o = [(s, p - op) for s, op in enumerate(opens) if 0 <= p - op <= max_fret]
        if not o:
            return []
        opts.append(o)
    order = sorted(range(len(pitches)), key=lambda i: len(opts[i]))
    out = []

    def rec(k, used, chosen, lo, hi):
        if len(out) > 4000:
            return
        if k == len(order):
            out.append(sorted(chosen))
            return
        for s, f in opts[order[k]]:
            if s in used:
                continue
            nlo, nhi = lo, hi
            if f > 0:
                nlo, nhi = min(lo, f), max(hi, f)
                if nhi - nlo > max_span:
                    continue
            rec(k + 1, used | {s}, chosen + [(s, f)], nlo, nhi)

    rec(0, frozenset(), [], 99, -1)
    return out


def _local_cost(fing, shapes=()):
    """`shapes`: forme dell'accordo in corso. Pesi scelti confrontando le corde con quelle vere di GuitarSet."""
    fretted = [f for _, f in fing if f > 0]
    c = 0.0
    if fretted:
        span = max(fretted) - min(fretted)
        c += max(0, span - 3) * 2.5
        c += 0.05 * min(fretted)  # a parità, posizioni basse
        c += max(0, min(fretted) - 12) * 0.3
    if len(fing) >= 3:  # corde saltate dentro un accordo: difficili da pennare
        strings = [s for s, _ in fing]
        c += 0.7 * ((max(strings) - min(strings) + 1) - len(strings))
    opens = [s for s, f in fing if f == 0]
    if not shapes:
        return c + 0.5 * len(opens)
    easiest = min(difficulty(sh) for sh in shapes)
    # quanto esce dalla forma più vicina, preferendo le forme comode; la corda a vuoto va bene se è nella forma
    return c + min(2.0 * (1 - sum(sh[s] == f for s, f in fing) / len(fing)) + 0.1 * (difficulty(sh) - easiest)
                   + sum(0.1 if sh[s] == 0 else 0.5 for s in opens) for sh in shapes)


def _position(fing):
    fretted = [f for _, f in fing if f > 0]
    return min(fretted) if fretted else None


def _transition(a, b):
    pa, pb = _position(a), _position(b)
    if pa is None and pb is None:
        return 0.0
    if pa is None or pb is None:  # sulle corde a vuoto la mano resta in fondo al manico
        return 0.35 * max(0, (pb if pa is None else pa) - 2)
    d = abs(pa - pb)
    return 0.35 * d + (1.5 if d > 4 else 0.0)


def assign_frets(slices: list[Slice], tuning: list[int], capo: int = 0,
                 max_fret: int = 20, max_span: int = 5, shapes_at=None) -> list[Slice]:
    """`shapes_at`: funzione indice di griglia -> forme dell'accordo in corso (tasti relativi al capotasto)."""
    opens = [t + capo for t in tuning]
    lo, hi = min(opens), max(opens) + max_fret
    playable = []
    for s in slices:
        # porta in estensione, togli doppioni, max 6 note (le più forti)
        best: dict[int, float] = {}
        for p, v in zip(s.pitches, s.vels):
            fp = fold_into_range(p, lo, hi)
            best[fp] = max(best.get(fp, 0.0), v)
        items = sorted(best.items(), key=lambda kv: -kv[1])[:len(opens)]
        cands = []
        while items:
            cands = _candidates([p for p, _ in items], opens, max_fret, max_span)
            if cands:
                break
            items = items[:-1]  # togli la nota più debole finché l'accordo è suonabile
        if not cands:
            continue
        items.sort()
        s.pitches = [p for p, _ in items]
        s.vels = [v for _, v in items]
        shapes = shapes_at(s.on) if shapes_at else ()
        costed = sorted(((_local_cost(c, shapes), c) for c in cands), key=lambda x: x[0])[:MAX_CANDIDATES]
        playable.append((s, [c for _, c in costed], [v for v, _ in costed]))

    if not playable:
        return []
    # Viterbi
    prev_cost = playable[0][2]
    back = []
    for i in range(1, len(playable)):
        cur, ptr = [], []
        prev_c = playable[i - 1][1]
        for c, lc in zip(playable[i][1], playable[i][2]):
            j_best, v_best = 0, float("inf")
            for j, pc in enumerate(prev_c):
                v = prev_cost[j] + _transition(pc, c)
                if v < v_best:
                    j_best, v_best = j, v
            cur.append(v_best + lc)
            ptr.append(j_best)
        prev_cost = cur
        back.append(ptr)
    k = min(range(len(prev_cost)), key=prev_cost.__getitem__)
    path = [k]
    for ptr in reversed(back):
        k = ptr[k]
        path.append(k)
    path.reverse()
    out = []
    for (s, cands, _), k in zip(playable, path):
        vel = dict(zip(s.pitches, s.vels))
        s.frets = sorted(cands[k])
        s.pitches = [opens[st] + f for st, f in s.frets]  # stesso ordine di frets
        s.vels = [vel[p] for p in s.pitches]
        out.append(s)
    return out
