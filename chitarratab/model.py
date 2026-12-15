"""Strutture dati condivise."""
from dataclasses import dataclass, field

# Accordature: corde dalla più grave (6ª) alla più acuta (1ª), in note MIDI.
TUNINGS = {
    "standard": [40, 45, 50, 55, 59, 64],   # E A D G B E
    "drop-d": [38, 45, 50, 55, 59, 64],     # D A D G B E
    "half-down": [39, 44, 49, 54, 58, 63],  # Eb Ab Db Gb Bb Eb
    "open-g": [38, 43, 50, 55, 59, 62],     # D G D G B D
    "open-d": [38, 45, 50, 54, 57, 62],     # D A D F# A D
    "dadgad": [38, 45, 50, 55, 57, 62],     # D A D G A D
}


@dataclass
class Note:
    """Nota trascritta, in secondi."""
    start: float
    end: float
    pitch: int
    vel: float  # 0..1


@dataclass
class Slice:
    """Note che iniziano sulla stessa suddivisione della griglia."""
    on: int                 # indice nella griglia (sedicesimi dall'inizio)
    dur: int                # durata in sedicesimi
    pitches: list[int]
    vels: list[float]
    frets: list[tuple[int, int]] = field(default_factory=list)  # (corda 0=grave, tasto)


@dataclass
class Grid:
    """Griglia ritmica ricavata dai battiti."""
    times: list[float]      # tempo (s) di ogni suddivisione
    beats: list[float]      # tempo (s) di ogni battito usato
    sub: int                # suddivisioni per battito
    bpm: float
    beats_per_bar: int = 4
