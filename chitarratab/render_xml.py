"""MusicXML con due parti: pentagramma (chiave di violino 8vb) e tablatura a 6 corde.

Si apre in MuseScore, TuxGuitar, Guitar Pro e simili.
"""
from xml.sax.saxutils import escape

SHARP = [("C", 0), ("C", 1), ("D", 0), ("D", 1), ("E", 0), ("F", 0),
         ("F", 1), ("G", 0), ("G", 1), ("A", 0), ("A", 1), ("B", 0)]
FLAT = [("C", 0), ("D", -1), ("D", 0), ("E", -1), ("E", 0), ("F", 0),
        ("G", -1), ("G", 0), ("A", -1), ("A", 0), ("B", -1), ("B", 0)]
# durata in sedicesimi -> (tipo, punto)
TYPES = {16: ("whole", 0), 12: ("half", 1), 8: ("half", 0), 6: ("quarter", 1),
         4: ("quarter", 0), 3: ("eighth", 1), 2: ("eighth", 0), 1: ("16th", 0)}


def split_duration(d):
    """Scompone una durata in valori scrivibili (legati tra loro)."""
    parts = []
    for v in sorted(TYPES, reverse=True):
        while d >= v:
            parts.append(v)
            d -= v
    return parts


def pitch_xml(p, flats):
    step, alter = (FLAT if flats else SHARP)[p % 12]
    octave = p // 12 - 1
    a = f"<alter>{alter}</alter>" if alter else ""
    return f"<pitch><step>{step}</step>{a}<octave>{octave}</octave></pitch>"


def measure_events(slices, bar, steps_per_bar):
    """Sequenza (inizio, durata, slice|None) per una battuta, monofonica a livello di attacchi."""
    b0, b1 = bar * steps_per_bar, (bar + 1) * steps_per_bar
    inside = [s for s in slices if b0 <= s.on < b1]
    ev, pos = [], b0
    for i, s in enumerate(inside):
        if s.on > pos:
            ev.append((pos, s.on - pos, None))
        nxt = inside[i + 1].on if i + 1 < len(inside) else b1
        d = max(1, min(s.dur, nxt - s.on))
        ev.append((s.on, d, s))
        pos = s.on + d
    if pos < b1:
        ev.append((pos, b1 - pos, None))
    return ev


def _notes_xml(ev_slice, dur, flats, opens, capo, tab, tie_start, tie_stop, chords_here):
    out = []
    t, dot = TYPES[dur]
    dots = "<dot/>" if dot else ""
    if ev_slice is None:
        return [f"<note><rest/><duration>{dur}</duration><voice>1</voice><type>{t}</type>{dots}</note>"]
    pairs = sorted(zip(ev_slice.frets, ev_slice.pitches), key=lambda x: x[1])
    for k, ((string, fret), p) in enumerate(pairs):
        chord = "<chord/>" if k else ""
        ties = ("<tie type=\"stop\"/>" if tie_stop else "") + ("<tie type=\"start\"/>" if tie_start else "")
        tied = ("<tied type=\"stop\"/>" if tie_stop else "") + ("<tied type=\"start\"/>" if tie_start else "")
        tech = ""
        if tab:
            string_no = len(opens) - string  # 1 = corda più acuta
            tech = f"<technical><string>{string_no}</string><fret>{fret}</fret></technical>"
        notations = f"<notations>{tied}{tech}</notations>" if (tied or tech) else ""
        stem = "<stem>none</stem>" if tab else ""
        out.append(f"<note>{chord}{pitch_xml(p, flats)}<duration>{dur}</duration>{ties}"
                   f"<voice>1</voice><type>{t}</type>{dots}{stem}{notations}</note>")
    return out


def _part(slices, n_bars, steps_per_bar, beats_per_bar, flats, fifths, mode, opens, capo,
          tab, bpm, chords):
    tuning_names = [FLAT[p % 12] if flats else SHARP[p % 12] for p in [o - capo for o in opens]]
    measures = []
    for bar in range(n_bars):
        xml = [f'<measure number="{bar + 1}">']
        if bar == 0:
            xml.append(f"<attributes><divisions>4</divisions><key><fifths>{fifths}</fifths><mode>{mode}</mode></key>"
                       f"<time><beats>{beats_per_bar}</beats><beat-type>4</beat-type></time>")
            if tab:
                lines = "".join(
                    f'<staff-tuning line="{i + 1}"><tuning-step>{s}</tuning-step>'
                    + (f"<tuning-alter>{a}</tuning-alter>" if a else "")
                    + f"<tuning-octave>{(o - capo) // 12 - 1}</tuning-octave></staff-tuning>"
                    for i, ((s, a), o) in enumerate(zip(tuning_names, opens)))
                capo_xml = f"<capo>{capo}</capo>" if capo else ""
                xml.append(f"<clef><sign>TAB</sign><line>5</line></clef><staff-details>"
                           f"<staff-lines>{len(opens)}</staff-lines>{lines}{capo_xml}</staff-details>")
            else:
                xml.append("<clef><sign>G</sign><line>2</line><clef-octave-change>-1</clef-octave-change></clef>")
            xml.append("</attributes>")
            if not tab:
                xml.append(f'<direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit>'
                           f'<per-minute>{round(bpm)}</per-minute></metronome></direction-type>'
                           f'<sound tempo="{round(bpm)}"/></direction>')
                if capo:
                    xml.append(f'<direction placement="above"><direction-type><words>Capo {capo}</words>'
                               f'</direction-type></direction>')
        for start, dur, s in measure_events(slices, bar, steps_per_bar):
            if not tab and start in chords:
                xml.append(f'<direction placement="above"><direction-type><words>{escape(chords[start])}</words>'
                           f'</direction-type></direction>')
            parts = split_duration(dur)
            for i, d in enumerate(parts):
                tie_start = s is not None and i < len(parts) - 1
                tie_stop = s is not None and i > 0
                xml.extend(_notes_xml(s, d, flats, opens, capo, tab, tie_start, tie_stop, None))
        xml.append("</measure>")
        measures.append("".join(xml))
    return measures


def to_musicxml(slices, opens, capo, steps_per_bar, beats_per_bar, bpm, fifths, mode,
                chords, title="Trascrizione"):
    assert steps_per_bar == beats_per_bar * 4, "MusicXML: griglia a sedicesimi"
    flats = fifths < 0
    end = max((s.on + 1 for s in slices), default=1)
    n_bars = -(-end // steps_per_bar)
    args = (slices, n_bars, steps_per_bar, beats_per_bar, flats, fifths, mode, opens, capo)
    staff = _part(*args, tab=False, bpm=bpm, chords=chords)
    tab = _part(*args, tab=True, bpm=bpm, chords=chords)
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" '
        '"http://www.musicxml.org/dtds/partwise.dtd">\n'
        '<score-partwise version="4.0">'
        f"<work><work-title>{escape(title)}</work-title></work>"
        "<identification><encoding><software>ChitarraTab + SoundCraft</software></encoding></identification>"
        "<part-list>"
        '<score-part id="P1"><part-name>Chitarra</part-name>'
        '<midi-instrument id="P1-I1"><midi-program>26</midi-program></midi-instrument></score-part>'
        '<score-part id="P2"><part-name>TAB</part-name>'
        '<midi-instrument id="P2-I1"><midi-program>26</midi-program><volume>0</volume></midi-instrument></score-part>'
        "</part-list>"
        f'<part id="P1">{"".join(staff)}</part>'
        f'<part id="P2">{"".join(tab)}</part>'
        "</score-partwise>\n"
    )


def to_midi(slices, grid, start_index, path, program=25):
    """MIDI quantizzato con la mappa del tempo dei battiti rilevati.

    Il tick 0 coincide con l'istante 0 dell'audio (un battito di raccordo copre il tratto
    prima del primo battito), così in SoundCraft MIDI, audio e griglia restano allineati.
    """
    import mido

    ppq = 480
    step_ticks = ppq // grid.sub
    mid = mido.MidiFile(ticks_per_beat=ppq)
    meta, track = mido.MidiTrack(), mido.MidiTrack()
    mid.tracks += [meta, track]
    meta.append(mido.MetaMessage("time_signature", numerator=grid.beats_per_bar, denominator=4, time=0))
    beats = grid.beats
    lead = ppq if beats[0] > 0.01 else 0
    tempos = ([(0, beats[0])] if lead else []) + [
        (lead + i * ppq, beats[i + 1] - beats[i]) for i in range(len(beats) - 1)]
    last = 0
    for tick, sec in tempos:
        meta.append(mido.MetaMessage("set_tempo", tempo=int(max(0.01, sec) * 1e6), time=tick - last))
        last = tick
    track.append(mido.MetaMessage("track_name", name="Chitarra", time=0))
    track.append(mido.Message("program_change", program=program, time=0))
    from .render_text import ringing

    ends = ringing(slices)  # la nota dura quanto nella tab: si ferma se la sua corda suona un'altra nota
    evs = []
    for i, s in enumerate(slices):
        t0 = lead + (s.on + start_index) * step_ticks
        for (st, _), p, v in zip(s.frets, s.pitches, s.vels):
            evs.append((t0, 1, p, max(20, min(127, int(30 + 97 * v)))))
            evs.append((lead + (ends[(i, st)] + start_index) * step_ticks, 0, p, 0))
    evs.sort(key=lambda e: (e[0], e[1]))
    last = 0
    for t, kind, p, vel in evs:
        track.append(mido.Message("note_on" if kind else "note_off", note=p, velocity=vel, time=t - last))
        last = t
    mid.save(str(path))
