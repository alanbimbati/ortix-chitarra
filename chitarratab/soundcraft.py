"""Crea una sessione SoundCraft con audio originale, chitarra isolata, trascrizione MIDI e accordi."""
import json
import shutil
import subprocess


def build_session(out_scraft, audio_tracks, midi_path, chord_markers=()):
    """chord_markers: [(secondi, nome)] diventano marker sul righello 2."""
    exe = shutil.which("soundcraft-cli")
    if exe is None:
        raise RuntimeError("soundcraft-cli non trovato")
    cmds = []
    for path in audio_tracks:
        cmds += ["--cmd", "file.import_audio=" + json.dumps({"path": str(path)})]
    cmds += ["--cmd", "file.import_midi=" + json.dumps({"path": str(midi_path)})]
    for sec, name in chord_markers:
        cmds += ["--cmd", "markers.add=" + json.dumps({"name": name, "at": {"seconds": round(sec, 4)},
                                                         "ruler": 2})]
    res = subprocess.run([exe, "run", *cmds, "--save", str(out_scraft)],
                         capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError("soundcraft-cli: " + (res.stderr or res.stdout).strip())
    return out_scraft
