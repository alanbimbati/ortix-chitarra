"""Tempo, griglia ritmica e quantizzazione delle note in 'slice' (accordi/note simultanee)."""
import numpy as np

from .beat import SR, beats_from_audio
from .model import Grid, Note, Slice


def _onset_clusters(notes, win=0.035):
    """Raggruppa gli attacchi vicini: (tempo, peso). Accordi e bassi pesano di più."""
    out = []
    for n in sorted(notes, key=lambda n: n.start):
        w = 0.5 + n.vel + (0.8 if n.pitch < 52 else 0.0)
        if out and n.start - out[-1][0] < win:
            t, tw = out[-1]
            out[-1] = ((t * tw + n.start * w) / (tw + w), tw + w)
        else:
            out.append((n.start, w))
    return np.array(out) if out else np.zeros((0, 2))


def _fit_phase(on, T, t_min):
    """Fase che allinea meglio gli attacchi pesati ai battiti (cos sul periodo)."""
    t, w = on[:, 0], on[:, 1]
    best, best_s = 0.0, -1e9
    for phi in np.linspace(0, T, 64, endpoint=False):
        sc = float(np.sum(w * np.cos(2 * np.pi * (t - phi) / T)))
        if sc > best_s:
            best, best_s = phi, sc
    return best


def _track(on, T0, phi, dur, follow=True):
    """Segue il tempo battito per battito, agganciandosi agli attacchi forti vicini."""
    t, w = on[:, 0], on[:, 1]
    beats = [phi % T0]
    while beats[0] - T0 > -0.3 * T0:
        beats.insert(0, beats[0] - T0)
    beats[0] = max(0.0, beats[0])  # la griglia parte da 0: le note iniziali non vanno perse
    T = T0
    while beats[-1] < dur + T:
        pred = beats[-1] + T
        if follow:
            m = np.abs(t - pred) < 0.12 * T
            if m.any():
                c = float(np.sum(t[m] * w[m]) / np.sum(w[m]))
                pred += 0.6 * (c - pred)
            T = float(np.clip(0.85 * T + 0.15 * (pred - beats[-1]), 0.85 * T0, 1.15 * T0))
        beats.append(pred)
    return np.array(beats)


def estimate_period(on, lo_bpm=50.0, hi_bpm=200.0):
    """Periodo del battito dagli attacchi: autocorrelazione + prior log-normale centrato su 120 BPM."""
    fs = 100.0
    n = int(on[:, 0].max() * fs) + 50
    x = np.zeros(n)
    for t, w in on:
        x[int(round(t * fs))] += w
    k = np.exp(-0.5 * (np.arange(-6, 7) / 2.0) ** 2)  # sigma 20 ms
    x = np.convolve(x, k, mode="same")
    best_lag, best = None, -1.0
    for lag in range(int(fs * 60 / hi_bpm), int(fs * 60 / lo_bpm) + 1):
        ac = float(np.dot(x[:-lag], x[lag:]))
        bpm = 60.0 * fs / lag
        score = ac * np.exp(-0.5 * (np.log2(bpm / 120.0)) ** 2)
        if score > best:
            best_lag, best = lag, score
    return best_lag / fs


def _snap(beats, on, dur):
    """Accosta i battiti dell'audio agli attacchi delle note e li estende da 0 alla fine del brano."""
    T = float(np.median(np.diff(beats)))
    out = []
    for b in beats:
        m = np.abs(on[:, 0] - b) < 0.1 * T if len(on) else np.zeros(0, bool)
        if m.any():
            b = b + 0.6 * (float(np.sum(on[m, 0] * on[m, 1]) / np.sum(on[m, 1])) - b)
        out.append(float(b))
    while out[0] - T > -0.3 * T:
        out.insert(0, out[0] - T)
    out[0] = max(0.0, out[0])  # la griglia parte da 0: le note iniziali non vanno perse
    while out[-1] < dur + T:
        out.append(out[-1] + T)
    return np.array(out)


def beat_grid(wav, notes=None, bpm: float | None = None,
              sub: int = 4, beats_per_bar: int = 4, mix=None) -> Grid:
    """`mix`: il brano originale, se `wav` è la chitarra isolata. I battiti si cercano lì."""
    import soundfile as sf

    dur = sf.info(str(wav)).duration
    on = _onset_clusters(notes or [])
    heard = None
    if not bpm:
        import librosa
        heard = beats_from_audio(librosa.load(str(mix or wav), sr=SR, mono=True)[0])
    if heard is not None:
        return _grid(_snap(heard, on, dur), sub, beats_per_bar)
    if bpm:
        T = 60.0 / bpm
    elif len(on) >= 8:
        T = estimate_period(on)
    else:
        T = 0.5
    if len(on) >= 8:
        if not bpm:  # affina il periodo (±4%) sugli attacchi
            cands = T * np.linspace(0.96, 1.04, 41)
            scores = []
            for Tc in cands:
                phi = _fit_phase(on, Tc, 0)
                scores.append(float(np.sum(on[:, 1] * np.cos(2 * np.pi * (on[:, 0] - phi) / Tc))))
            T = float(cands[int(np.argmax(scores))])
        phi = _fit_phase(on, T, 0)
        beats = _track(on, T, phi, dur, follow=not bpm)
    else:
        beats = np.arange(0.0, dur + T, T)
    return _grid(beats, sub, beats_per_bar)


def _grid(beats, sub, beats_per_bar) -> Grid:
    times = []
    for a, b in zip(beats[:-1], beats[1:]):
        times.extend(a + (b - a) * k / sub for k in range(sub))
    times.append(beats[-1])
    ibi = float(np.median(np.diff(beats)))
    return Grid(times=list(times), beats=list(beats), sub=sub, bpm=round(60.0 / ibi, 1),
                beats_per_bar=beats_per_bar)


def quantize(notes: list[Note], grid: Grid, pickup_beats: int = 0) -> tuple[list[Slice], int]:
    """Porta le note sulla griglia e le raggruppa per attacco.

    Ritorna le slice (indici relativi alla prima battuta) e l'indice di griglia
    da cui parte la battuta 1.
    """
    if not notes:
        return [], 0
    g = np.asarray(grid.times)

    def idx(t):
        i = int(np.searchsorted(g, t))
        if i == 0:
            return 0
        if i >= len(g):
            return len(g) - 1
        return i if g[i] - t < t - g[i - 1] else i - 1

    q = []
    for n in notes:
        on = idx(n.start)
        off = max(on + 1, idx(n.end))
        q.append((on, off - on, n.pitch, n.vel))
    # la battuta 1 inizia sul battito che contiene la prima nota (meno l'eventuale levare)
    first_beat = min(q, key=lambda x: x[0])[0] // grid.sub
    start = max(0, (first_beat - pickup_beats)) * grid.sub
    by_on: dict[int, dict[int, tuple[int, float]]] = {}
    for on, d, p, v in q:
        slot = by_on.setdefault(on - start, {})
        if p not in slot or slot[p][1] < v:
            slot[p] = (d, v)
    slices = []
    for on in sorted(by_on):
        if on < 0:
            continue
        items = sorted(by_on[on].items())
        slices.append(Slice(on=on, dur=max(d for _, (d, _) in items),
                            pitches=[p for p, _ in items], vels=[v for _, (_, v) in items]))
    return slices, start
