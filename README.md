# ChitarraTab

Da una canzone (mp3, wav, flac, m4a, ogg, mp4…) a **tablatura e spartito per chitarra**, con una sessione **SoundCraft** pronta per controllare e correggere la trascrizione.

```
./chitarratab.sh canzone.mp3                 # chitarra sola o quasi
./chitarratab.sh canzone.mp3 --separa        # band completa: isola prima la chitarra
./chitarratab.sh canzone.mp3 --capo 2 --accordatura drop-d --latino
```

## Cosa produce (in `<canzone>_tab/`)

| File | Contenuto |
|---|---|
| `*.tab.txt` | tablatura ASCII con nomi degli accordi, tempo e tonalità |
| `*.musicxml` | pentagramma (chiave di violino 8vb) + TAB a 6 corde con corda/tasto: si apre in MuseScore, TuxGuitar, Guitar Pro |
| `*.mid` | trascrizione quantizzata con la mappa del tempo del brano (allineata all'audio) |
| `*.scraft` | sessione SoundCraft: audio originale, chitarra isolata (con `--separa`), traccia MIDI e accordi come marker |

Per correggere: apri la `.scraft` in SoundCraft, ascolta MIDI e audio insieme, sistema le note nel piano roll, poi *File > Export > MusicXML* oppure riesporta il MIDI.

## Come funziona

1. **Decodifica** con `soundcraft-cli convert` (legge anche m4a, mp4, opus…).
2. **Separazione** facoltativa con demucs `htdemucs_6s`, che ha una traccia chitarra.
3. **Trascrizione polifonica** con basic-pitch (Spotify), sul modello ONNX: niente tensorflow. Poi si tolgono le armoniche fantasma (ottave e dodicesime deboli sopra una nota singola; negli accordi pennati le ottave restano).
4. **Ritmo**: periodo stimato con librosa, poi fase e piccole variazioni di tempo agganciate agli attacchi delle note (accordi e bassi pesano di più). Le note vanno su una griglia a sedicesimi.
5. **Diteggiatura**: per ogni attacco si generano tutte le posizioni suonabili (corde distinte, estensione massima 5 tasti); Viterbi sceglie la sequenza con meno sforzo: posizioni basse, poche corde saltate negli accordi, pochi spostamenti della mano.
6. **Accordi** ogni due battiti con template matching; **tonalità** con Krumhansl–Schmuckler.

## Opzioni utili

- `--sensibilita 0.1–0.9` (default 0.4): più alta = più note, anche false.
- `--bpm 92` se il tempo rilevato è doppio o dimezzato; `--battiti 3` per i 3/4; `--levare 1` se il brano parte in levare.
- `--accordatura` `standard`, `drop-d`, `half-down`, `open-g`, `open-d`, `dadgad`, oppure note MIDI `40,45,50,55,59,64`.
- `--max-tasto 15` per tenere la diteggiatura in basso.

## Limiti

- La qualità dipende molto dal mix: chitarra sola > chitarra isolata con demucs > band completa senza `--separa`.
- Le note che attraversano la stanghetta vengono troncate nello spartito, mentre il MIDI le tiene intere. Nello spartito c'è una sola voce.
- Non riconosce le tecniche (bending, slide, hammer-on, palm mute) né il verso della pennata.
- Su chitarra sintetica di prova: recall ~89% e precisione ~81% sulle note; tempo, tonalità e accordi corretti (`tests/eval.py`).

## Sviluppo

```
./install.sh
.venv/bin/python tests/test_core.py                       # test veloci
.venv/bin/python tests/synth_guitar.py prova.wav vero.json  # brano sintetico con note note
PYTHONPATH=. .venv/bin/python tests/eval.py prova.wav vero.json
```

## App Android: Chitarra Ortix

In `android/` c'è la stessa pipeline portata in Kotlin, che gira tutta sul telefono: decodifica con MediaCodec, ricampionamento a 22050 Hz, basic-pitch in ONNX con onnxruntime-android, poi pulizia delle note, griglia ritmica, diteggiatura, accordi, tab, MusicXML e MIDI. Non ci sono demucs né SoundCraft. Package `dev.ortix.chitarra`, pubblicata su Zapstore (`zapstore.yaml`).

- I test di parità (`android/app/src/test`) confrontano il Kotlin con il Python su dati di riferimento generati da `tests/dump_fixture.py`: note, battiti, accordi e tab devono essere identici. Se cambi l'algoritmo in Python, rigenera i dati e porta la modifica anche in Kotlin.
- Build: `cd android && JAVA_HOME=~/Android/jdk-21 ANDROID_HOME=~/Android/Sdk ./gradlew testDebugUnitTest assembleRelease`
- La firma di release legge `android/keystore.properties`, che non è nel repository.
