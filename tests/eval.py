"""Confronta note trascritte con la verità: precisione/recall su attacco (±50ms) e altezza."""
import json
import sys
import warnings

warnings.simplefilter("ignore")
from chitarratab.rhythm import beat_grid  # noqa: E402
from chitarratab.transcribe import transcribe  # noqa: E402

wav, truth = sys.argv[1], json.load(open(sys.argv[2]))
kw = dict(arg.split("=") for arg in sys.argv[3:])
notes, _ = transcribe(wav, 40, 88, onset_threshold=float(kw.get("onset", 0.5)),
                   frame_threshold=float(kw.get("frame", 0.3)), min_note_ms=float(kw.get("minms", 60)))
used = set()
tp = 0
for s, d, p in truth:
    for i, n in enumerate(notes):
        if i not in used and n.pitch == p and abs(n.start - s) < 0.05:
            used.add(i); tp += 1; break
fp = [n for i, n in enumerate(notes) if i not in used]
print(f"note vere {len(truth)}  trascritte {len(notes)}  recall {tp/len(truth):.2f}  precision {tp/len(notes):.2f}")
from collections import Counter
tp_p = Counter()
for n in fp:
    near = [p for s, d, p in truth if abs(s - n.start) < 0.06]
    rel = sorted({n.pitch - p for p in near}) if near else ["nessun attacco"]
    tp_p[str(rel[:3])] += 1
print("falsi positivi, intervallo rispetto alle note vere vicine:", tp_p.most_common(6))
g = beat_grid(wav, notes)
print("bpm", g.bpm, "primi battiti", [round(x, 3) for x in g.beats[:6]], "atteso passo", round(60/96, 3))
