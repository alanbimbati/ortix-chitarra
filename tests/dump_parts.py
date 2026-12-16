"""Dati di parità per la divisione solista/ritmica: wav -> parts.json."""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from chitarratab.parts import lead_flags  # noqa: E402
from chitarratab.transcribe import transcribe  # noqa: E402

notes, _ = transcribe(sys.argv[1], 40, 84)
json.dump({"notes": [[n.start, n.end, n.pitch, n.vel] for n in notes], "lead": lead_flags(notes)}, open(sys.argv[2], "w"))
