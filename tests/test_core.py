"""Test veloci (senza audio): python -m pytest tests  oppure  python tests/test_core.py"""
import pathlib
import sys
import xml.etree.ElementTree as ET

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from chitarratab.chords import name_chord  # noqa: E402
from chitarratab.fretboard import assign_frets  # noqa: E402
from chitarratab.parts import select_part  # noqa: E402
from chitarratab.model import TUNINGS, Grid, Note, Slice  # noqa: E402
from chitarratab.render_xml import split_duration, to_musicxml  # noqa: E402
from chitarratab.rhythm import quantize  # noqa: E402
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


def test_quantize_groups_strum():
    grid = Grid(times=[i * 0.125 for i in range(64)], beats=[i * 0.5 for i in range(17)], sub=4, bpm=120)
    notes = [Note(0.51 + k * 0.01, 0.9, p, 0.8) for k, p in enumerate([40, 47, 52])]
    slices, start = quantize(notes, grid)
    assert start == 4 and len(slices) == 1 and slices[0].pitches == [40, 47, 52]


def test_harmonic_ghost_removed_but_chord_octaves_kept():
    single = [Note(0, 1, 45, 0.9), Note(0.01, 1, 57, 0.3)]
    assert [n.pitch for n in clean_notes(single)] == [45]
    strum = [Note(0, 1, 45, 0.9), Note(0.01, 1, 52, 0.8), Note(0.02, 1, 57, 0.3)]
    assert len(clean_notes(strum)) == 3


def test_chord_names():
    w = [0.0] * 12
    for pc in (9, 0, 4):
        w[pc] = 1.0
    assert name_chord(w, 9) == "Am"
    assert name_chord(w, 9, latin=True) == "Lam"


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


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_"):
            fn()
            print("ok", name)
