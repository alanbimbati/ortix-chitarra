"""Test veloci (senza audio): python -m pytest tests  oppure  python tests/test_core.py"""
import pathlib
import sys
import xml.etree.ElementTree as ET

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import numpy as np

from chitarratab.chords import chord_name, chord_track, decode, estimate_key, quality  # noqa: E402
from chitarratab.fretboard import assign_frets  # noqa: E402
from chitarratab.parts import select_part  # noqa: E402
from chitarratab.model import TUNINGS, Grid, Note, Slice  # noqa: E402
from chitarratab.render_xml import split_duration, to_musicxml  # noqa: E402
from chitarratab.rhythm import quantize  # noqa: E402
from chitarratab.shapes import shapes  # noqa: E402
from chitarratab.transcribe import clean_notes  # noqa: E402

STD = TUNINGS["standard"]


def test_open_chord_low_position():
    s = assign_frets([Slice(0, 4, [40, 47, 52, 56, 59, 64], [0.8] * 6)], STD)[0]  # Mi maggiore
    assert s.frets == [(0, 0), (1, 2), (2, 2), (3, 1), (4, 0), (5, 0)]


def test_every_note_keeps_its_pitch():
    sl = [Slice(i * 2, 2, [p], [0.7]) for i, p in enumerate([64, 67, 69, 71, 72, 74, 76, 79])]
    for s in assign_frets(sl, STD):
        (st, f), = s.frets
        assert STD[st] + f == s.pitches[0]


def test_capo_frets_are_relative():
    s = assign_frets([Slice(0, 4, [42], [0.8])], STD, capo=2)[0]  # Fa# grave
    assert s.frets == [(0, 0)]


def test_out_of_range_folds_by_octave():
    s = assign_frets([Slice(0, 4, [28], [0.8])], STD)[0]
    assert s.pitches == [40]


def test_beats_follow_audio():
    import numpy as np
    from chitarratab.beat import SR, beats_from_audio
    rng = np.random.default_rng(0)
    for bpm in (80, 92, 120, 160):  # crome, più forti sul battito
        x = np.zeros(SR * 20)
        for k in range(int(19 * bpm / 30)):
            i = int((0.4 + k * 30 / bpm) * SR)
            x[i:i + 2000] += rng.normal(0, 0.3 if k % 2 else 0.8, 2000) * np.exp(-np.arange(2000) / 300)
        b = beats_from_audio(x)
        assert abs(60 / np.median(np.diff(b)) / bpm - 1) < 0.02, (bpm, b[:5])
        off = ((b - 0.4) * bpm / 60 + 0.5) % 1 - 0.5
        assert np.abs(off[2:-2]).max() < 0.08
    assert beats_from_audio(np.zeros(SR * 10)) is None


def test_quantize_groups_strum():
    grid = Grid(times=[i * 0.125 for i in range(64)], beats=[i * 0.5 for i in range(17)], sub=4, bpm=120)
    notes = [Note(0.51 + k * 0.01, 0.9, p, 0.8) for k, p in enumerate([40, 47, 52])]
    slices, start = quantize(notes, grid)
    assert start == 4 and len(slices) == 1 and slices[0].pitches == [40, 47, 52]


def test_harmonic_ghost_removed_but_chord_octaves_kept():
    single = [Note(0, 1, 45, 0.9), Note(0.01, 1, 57, 0.3)]
    assert [n.pitch for n in clean_notes(single)] == [45]
    strum = [Note(0, 1, 45, 0.9), Note(0.01, 1, 52, 0.8), Note(0.02, 1, 57, 0.7)]
    assert len(clean_notes(strum)) == 3


def test_chords_and_key():
    import numpy as np
    def beat(*pcs):
        return np.array([float(p in pcs) for p in range(12)])
    am, f, c, g = beat(9, 0, 4), beat(5, 9, 0), beat(0, 4, 7), beat(7, 11, 2)
    C = np.array([am] * 4 + [f] * 4 + [c] * 4 + [g] * 4 + [am] * 4)
    C[2, 1] += 0.6  # tocco fuori posto: non deve inventare un accordo
    seq = decode(C, C)
    assert seq == [21] * 4 + [5] * 4 + [0] * 4 + [7] * 4 + [21] * 4
    sl = [Slice(i * 4, 4, [45, 60, 64], [0.8] * 3) for i in range(20)]
    tr = chord_track(seq, C, sl, 0, 4)
    assert [(k, chord_name(v)) for k, v in tr.items()] == [(0, "Am"), (16, "F"), (32, "C"), (48, "G"), (64, "Am")]
    assert chord_name((9, "m"), latin=True) == "Lam"
    assert estimate_key(C, seq) == (9, "minor", 0)
    assert chord_track(seq, C, [Slice(i * 4, 4, [72], [0.8]) for i in range(20)], 0, 4) == {}  # melodia sola
    assert quality(beat(0, 4, 7, 10), False) == "7" and quality(beat(0, 5, 7), False) == "sus4"


def test_single_note_is_its_own_chord():
    from chitarratab.chords import decode
    C = np.zeros((4, 12))
    C[:, 9] = 1
    assert all(c % 12 == 9 for c in decode(C, np.zeros((4, 12))))


def test_shapes_have_the_right_notes():
    from chitarratab.chords import QUALITIES
    for name, tun in TUNINGS.items():
        for capo in (0, 2):
            opens = [t + capo for t in tun]
            for root in range(12):
                for q, iv in QUALITIES.items():
                    for sh in shapes(root, q, opens):
                        pcs = {(o + f) % 12 for o, f in zip(opens, sh) if f >= 0}
                        full = {(root + i) % 12 for i in iv}  # la quinta si può omettere (Do7 = x32310)
                        assert pcs in (full, full - {(root + 7) % 12}), (name, capo, root, q, sh)
                        bass = next(o + f for o, f in zip(opens, sh) if f >= 0)
                        assert bass % 12 == root and max(f for f in sh) - min([f for f in sh if f > 0] or [0]) <= 3
            if name != "dadgad":
                assert all(shapes(r, q, opens) for r in range(12) for q in ("", "m")), name
    assert shapes(0, "")[0] == (-1, 3, 2, 0, 1, 0) and shapes(5, "")[0] == (1, 3, 3, 2, 1, 1)
    assert shapes(9, "", [t + 2 for t in STD])[0] == shapes(7, "")[0]  # La col capotasto al 2° = forma di Sol


def test_chord_sheet_transposes_and_uses_capo():
    from chitarratab.chords import NAMES_EN
    from chitarratab.render_text import render_chords
    prog = {0: (9, "m"), 16: (5, ""), 48: (0, "")}
    out = render_chords("x", prog, (9, "m"), STD, 0, 0, 16, NAMES_EN)
    assert "Am      x 0 2 2 1 0" in out and "  1 | Am | F | % | C |" in out
    up = render_chords("x", prog, (9, "m"), STD, 2, 2, 16, NAMES_EN)  # su di un tono col capotasto al 2°: stesse forme
    assert "Tonalità: Bm  Capotasto: 2" in up and "Am      x 0 2 2 1 0" in up


def test_durations_and_measures_add_up():
    assert split_duration(7) == [6, 1] and split_duration(16) == [16]
    sl = assign_frets([Slice(0, 7, [45], [0.8]), Slice(7, 30, [52, 57], [0.8, 0.8])], STD)
    xml = to_musicxml(sl, STD, 0, 16, 4, 100, 0, "minor", {0: "Am"})
    root = ET.fromstring(xml.split("\n", 2)[2])
    for part in root.findall("part"):
        for m in part.findall("measure"):
            assert sum(int(n.find("duration").text) for n in m.findall("note") if n.find("chord") is None) == 16


def test_lead_split():
    chord = [45, 52, 57, 60]
    notes = []
    for k in range(8):
        notes += [Note(k * 0.5, k * 0.5 + 0.4, p, 0.6) for p in chord] + [Note(k * 0.5, k * 0.5 + 0.4, 74 + k % 3, 0.6)]
    assert {n.pitch for n in select_part(notes, "solista")} == {74, 75, 76}
    assert {n.pitch for n in select_part(notes, "ritmica")} == set(chord)
    only_chords = [n for n in notes if n.pitch < 70]
    assert select_part(only_chords, "solista") == []


def test_tab_starts_on_the_beat_and_shows_how_long_notes_ring():
    from chitarratab.render_text import render_tab
    sl = [Slice(0, 4, [45], [0.8], [(1, 0)]), Slice(4, 8, [57], [0.8], [(1, 12)]), Slice(8, 2, [47], [0.8], [(1, 2)])]
    rows = render_tab(sl, STD, 16, bars_per_line=1).splitlines()
    a = next(r for r in rows if r.startswith("A|"))
    # niente trattino prima del primo sedicesimo; il 12 si ferma quando la stessa corda suona il 2
    assert a == "A|0======-12======-2==-------------|"
    assert rows[1] == "e|" + "-" * 33 + "|"  # la colonna del 12 è larga 3 su tutte le corde


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_"):
            fn()
            print("ok", name)
