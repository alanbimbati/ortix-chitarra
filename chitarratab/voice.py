"""Toglie la voce (Spleeter 2 stems, ONNX) e sceglie la posizione della chitarra nello stereo."""
import pathlib

import numpy as np
import soundfile as sf

# la stessa copia usata dall'app Android
MODEL = pathlib.Path(__file__).resolve().parents[1] / "android/app/src/main/assets/spleeter_vocals.onnx"
RATE, N, HOP, BINS, FRAMES = 44100, 4096, 1024, 1024, 512
POSITIONS = ("tutto", "lati", "sinistra", "destra")


def isolate(stereo: np.ndarray, remove_voice: bool = True, position: str = "tutto") -> np.ndarray:
    """(campioni, 2) a 44100 Hz -> mono senza voce, limitato a 11 kHz."""
    x = stereo.astype(np.float32)
    if position != "tutto" and np.sqrt(np.mean((x[:, 0] - x[:, 1]) ** 2)) < 0.02 * np.sqrt(np.mean(x ** 2)):
        raise ValueError("Il brano è mono: lascia la posizione su tutto")
    win = np.hanning(N + 1)[:-1].astype(np.float32)
    length = len(x)
    x = np.pad(x, ((N, N + HOP), (0, 0)))
    n = (len(x) - N) // HOP + 1
    spec = np.stack([np.fft.rfft(x[i * HOP:i * HOP + N] * win[:, None], axis=0)[:BINS].T for i in range(n)], axis=1)
    if remove_voice:
        import onnxruntime as ort
        ses = ort.InferenceSession(str(MODEL), providers=["CPUExecutionProvider"])
        for a in range(0, n, FRAMES):
            mag = np.zeros((2, 1, FRAMES, BINS), np.float32)
            part = np.abs(spec[:, a:a + FRAMES])
            mag[:, 0, :part.shape[1]] = part
            voice = ses.run(None, {"x": mag})[0][:, 0, :part.shape[1]]
            spec[:, a:a + FRAMES] *= np.clip(1 - voice / (part + 1e-6), 0, 1)
    left, right = spec
    if position == "tutto":
        mono = (left + right) / 2
    elif position == "lati":
        mono = (left - right) / 2
    else:
        a, b = (left, right) if position == "sinistra" else (right, left)
        mono = a * np.clip(1 - np.abs(b) / (np.abs(a) + 1e-6), 0, 1)
    out, norm = np.zeros(len(x)), np.zeros(len(x))
    full = np.zeros(N // 2 + 1, np.complex128)
    for i in range(n):
        full[:BINS] = mono[i]
        out[i * HOP:i * HOP + N] += np.fft.irfft(full) * win
        norm[i * HOP:i * HOP + N] += win ** 2
    return (out / np.maximum(norm, 1e-8))[N:N + length].astype(np.float32)


def isolate_file(src, dst, remove_voice=True, position="tutto"):
    y, rate = sf.read(str(src), always_2d=True)
    if rate != RATE:
        raise ValueError(f"serve un WAV a {RATE} Hz")
    sf.write(str(dst), isolate(y[:, [0, min(1, y.shape[1] - 1)]], remove_voice, position), RATE)
    return dst
