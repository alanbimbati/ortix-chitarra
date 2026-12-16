"""Battiti dall'audio: flusso spettrale, autocorrelazione e programmazione dinamica (Ellis 2007).

Si usa il mix originale, non la chitarra isolata: la batteria è il riferimento più sicuro per il tempo.
"""
import numpy as np

SR, N, HOP, BANDS = 22050, 1024, 256, 40
FPS = SR / HOP


def envelope(x):
    """Forza degli attacchi per frame, da un segnale mono a 22050 Hz."""
    def mel(f):
        return 2595 * np.log10(1 + f / 700)

    win = 0.5 - 0.5 * np.cos(2 * np.pi * np.arange(N) / N)
    x = np.pad(np.asarray(x, float), (N // 2, N))
    n = (len(x) - N) // HOP + 1
    e = 700 * (10 ** (np.linspace(mel(30), mel(10000), BANDS + 2) / 2595) - 1)
    f = np.arange(N // 2 + 1) * SR / N
    fb = np.maximum(0, np.minimum((f - e[:-2, None]) / (e[1:-1] - e[:-2])[:, None],
                                  (e[2:, None] - f) / (e[2:] - e[1:-1])[:, None]))
    p = np.stack([fb @ np.abs(np.fft.rfft(x[i * HOP:i * HOP + N] * win)) ** 2 for i in range(n)])
    p = 10 * np.log10(np.maximum(p, 1e-10))
    p = np.maximum(p, p.max() - 80)
    d = np.r_[0.0, np.maximum(0, p[1:] - p[:-1]).mean(1)]
    w = int(FPS / 2)  # toglie la media locale (±0,5 s)
    c = np.r_[0.0, np.cumsum(d)]
    i = np.arange(n)
    a, b = np.maximum(0, i - w), np.minimum(n, i + w + 1)
    d = np.maximum(0, d - (c[b] - c[a]) / (b - a))
    sd = d.std()
    return d / sd if sd > 1e-6 else np.zeros(n)


def period(env, lo=50.0, hi=200.0):
    """Frame per battito. Premia i periodi che si dividono in due (crome): la griglia è in sedicesimi,
    e senza questo termine i brani veloci escono a 2/3 del tempo vero."""
    n = len(env)
    max_lag = min(n - 1, int(4 * 60 * FPS / lo) + 2)
    o = env - env.mean()
    ac = np.array([np.dot(o[:n - k], o[k:]) / (n - k) for k in range(max_lag + 1)])
    bpm = np.exp(np.linspace(np.log(lo), np.log(hi), 600))
    lag = 60 * FPS / bpm

    def at(v):
        return np.interp(v, np.arange(max_lag + 1), ac, right=0.0)

    s = at(lag) + at(lag / 2) + 0.25 * at(4 * lag)
    s = np.maximum(s, 0) * np.exp(-0.5 * np.log2(bpm / 120) ** 2)
    return float(lag[int(np.argmax(s))])


def track(env, T, tight=100.0):
    """Sequenza di battiti (s) che cade sugli attacchi forti restando vicina al periodo T (frame)."""
    n, r = len(env), int(T)
    k = np.exp(-0.5 * (np.arange(-r, r + 1) * 32 / T) ** 2)
    ls = np.convolve(env, k)[r:r + n]
    ls = ls / (ls.std() + 1e-9)
    gap = np.arange(int(round(2 * T)), int(round(T / 2)) - 1, -1)
    pen = tight * np.log(gap / T) ** 2
    score, prev = np.zeros(n), np.full(n, -1)
    for i in range(n):
        m = gap <= i
        if m.any():
            s = score[i - gap[m]] - pen[m]
            q = int(np.argmax(s))
            if s[q] > 0:
                score[i], prev[i] = s[q], i - gap[m][q]
        score[i] += ls[i]
    i = n - 1 - int(np.argmax(score[::-1][:r + 1]))
    out = []
    while i >= 0:
        out.append(i)
        i = prev[i]
    return np.array(out[::-1]) / FPS


def beats_from_audio(x):
    """Tempi (s) dei battiti, o None se l'audio è troppo corto o senza attacchi."""
    env = envelope(x)
    if len(env) < 6 * FPS or not env.any():
        return None
    b = track(env, period(env))
    return b if len(b) >= 4 else None
