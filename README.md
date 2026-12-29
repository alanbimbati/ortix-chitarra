# ChitarraTab

Da una canzone (mp3, wav, flac, m4a, ogg, mp4…) a **tablatura e spartito per chitarra**, con una sessione **SoundCraft** pronta per controllare e correggere la trascrizione.

```
./chitarratab.sh canzone.mp3                 # chitarra sola o quasi
./chitarratab.sh canzone.mp3 --separa        # band completa: isola prima la chitarra
./chitarratab.sh canzone.mp3 --togli-voce --parte solista   # senza voce, solo la linea solista
./chitarratab.sh canzone.mp3 --capo 2 --accordatura drop-d --latino
```

## Cosa produce (in `<canzone>_tab/`)

| File | Contenuto |
|---|---|
| `*.tab.txt` | tablatura ASCII con nomi degli accordi, tempo e tonalità |
| `*.accordi.txt` | posizioni degli accordi e giro battuta per battuta; `--trasponi` cambia tonalità |
| `*.musicxml` | pentagramma (chiave di violino 8vb) + TAB a 6 corde con corda/tasto: si apre in MuseScore, TuxGuitar, Guitar Pro |
| `*.mid` | trascrizione quantizzata con la mappa del tempo del brano (allineata all'audio) |
| `*.scraft` | sessione SoundCraft: audio originale, chitarra isolata (con `--separa`), traccia MIDI e accordi come marker |

Per correggere: apri la `.scraft` in SoundCraft, ascolta MIDI e audio insieme, sistema le note nel piano roll, poi *File > Export > MusicXML* oppure riesporta il MIDI.

## Come funziona

1. **Decodifica** con `soundcraft-cli convert` (legge anche m4a, mp4, opus…).
2. **Separazione** facoltativa con demucs `htdemucs_6s`, che ha una traccia chitarra.
3. **Trascrizione polifonica** con basic-pitch (Spotify), sul modello ONNX: niente tensorflow. Poi un filtro toglie le note false (armoniche, tocchi, rumori delle dita): una regressione logistica su forza, durata, armoniche e ripetizioni, tarata su chitarra vera.
4. **Ritmo**: periodo stimato con librosa, poi fase e piccole variazioni di tempo agganciate agli attacchi delle note (accordi e bassi pesano di più). Le note vanno su una griglia a sedicesimi.
5. **Diteggiatura**: per ogni attacco si generano tutte le posizioni suonabili (corde distinte, estensione massima 5 tasti); Viterbi sceglie la sequenza con meno sforzo: posizioni basse, poche corde saltate negli accordi, pochi spostamenti della mano, e tasti che stanno nella forma dell'accordo in corso, meglio se aperta (`shapes.py`).
6. **Accordi** battito per battito: peso delle 12 note e del basso, poi Viterbi (cambiare accordo costa, così un tocco fuori posto non ne inventa uno). **Tonalità** con Krumhansl–Schmuckler più il primo e l'ultimo accordo.

## Opzioni utili

- `--togli-voce`: toglie solo la voce, in pochi secondi (Spleeter, lo stesso modello dell'app). Su 4 brani con voce, le note cantate finite nella tab passano dal 39–66% all'1–4%. Basso e tastiere restano: per quelli serve `--separa`.
- `--parte solista|ritmica`: divide le note tra una linea melodica e gli accordi (`parts.py`). È una stima basata su altezza e accordi: su un mix sintetico trova il 65–96% dell'assolo, ma qualche nota passa da una parte all'altra.
- `--posizione lati|sinistra|destra`: tiene solo ciò che suona in quella zona dello stereo. È il modo migliore per isolare una chitarra quando due stanno ai lati opposti.
- `--sensibilita 0.1–0.9` (default 0.4): più alta = più note, anche false.
- `--bpm 92` se il tempo rilevato è doppio o dimezzato; `--battiti 3` per i 3/4; `--levare 1` se il brano parte in levare.
- `--accordatura` `standard`, `drop-d`, `half-down`, `open-g`, `open-d`, `dadgad`, oppure note MIDI `40,45,50,55,59,64`.
- `--trasponi 2`: foglio accordi due semitoni più su (tab, spartito e MIDI restano quelli della registrazione); con `--capo` i nomi sono quelli delle forme da suonare.
- `--max-tasto 15` per tenere la diteggiatura in basso.

## Limiti

- La qualità dipende molto dal mix: chitarra sola > chitarra isolata con demucs > band completa senza `--separa`.
- Le note che attraversano la stanghetta vengono troncate nello spartito, mentre il MIDI le tiene intere. Nello spartito c'è una sola voce.
- Non riconosce le tecniche (bending, slide, hammer-on, palm mute) né il verso della pennata.
- Il tempo si ricava dall'audio originale, batteria compresa (`chitarratab/beat.py`). Può ancora risultare doppio o dimezzato, soprattutto sotto i 65 o sopra i 135 BPM, e nei tempi ternari la griglia in sedicesimi non è adatta: in quei casi indica `--bpm`.
- Misure su chitarra vera, GuitarSet (`tests/guitarset.py`), chitarristi non usati per la taratura:

  | | bossa e funk | rock e cantautorato |
  |---|---|---|
  | note giuste tra quelle scritte (accompagnamento / assolo) | 88% / 90% | 80% / 91% |
  | note trovate (accompagnamento / assolo) | 72% / 92% | 58% / 89% |
  | fondamentale dell'accordo | 72% | 92% |
  | corda giusta (accompagnamento / assolo) | 74% / 41% | 83% / 39% |
  | tonalità | 27 su 40 | 13 su 20 |

  basic-pitch è stato addestrato anche su GuitarSet, quindi sulle note i valori reali sono un po' più bassi. La preferenza per le forme aperte è stata scelta guardando anche i brani rock e cantautorato. La tonalità sbaglia spesso con la relativa o la quinta: nell'app si cambia a mano.
- Su chitarra sintetica di prova: recall ~85% e precisione ~79% sulle note; tempo, tonalità e accordi corretti (`tests/eval.py`).

## Sviluppo

```
./install.sh
.venv/bin/python tests/test_core.py                       # test veloci
.venv/bin/python tests/synth_guitar.py prova.wav vero.json  # brano sintetico con note note
PYTHONPATH=. .venv/bin/python tests/eval.py prova.wav vero.json
```

## App Android: Ortix Chitarra

In `android/` c'è la stessa pipeline portata in Kotlin, che gira tutta sul telefono: decodifica con MediaCodec, ricampionamento a 22050 Hz, basic-pitch in ONNX con onnxruntime-android, poi pulizia delle note, griglia ritmica, diteggiatura, accordi, tab, MusicXML e MIDI. Toglie la voce con Spleeter e ha le stesse scelte di parte e posizione; non ci sono demucs né SoundCraft. Nella tab i quarti sono in rosso e «=» mostra quanto suona ogni nota (fino alla sua fine o alla nota dopo sulla stessa corda, come nel MIDI); l'ascolto, del MIDI o del brano originale (copiato accanto alla trascrizione), ha cursore, pausa, «Da capo», ripetizione della riga o di tutto. «Accordi e tonalità» mostra le posizioni, cambia tonalità e capotasto e cerca il capotasto più comodo. Nella tab, toccando la tab si parte da lì (`TabLayout.kt` ricava le colonne dal testo e i tempi dal MIDI, quindi vale anche per le trascrizioni vecchie, che avevano un trattino in più dopo ogni stanghetta). Due widget, «Nuova tab» e «Ultime tab» (`Widgets.kt`). Package `dev.ortix.chitarra`, pubblicata su Zapstore (`zapstore.yaml`).

- I test di parità (`android/app/src/test`) confrontano il Kotlin con il Python su dati di riferimento generati da `tests/dump_fixture.py`: note, battiti, accordi e tab devono essere identici. Se cambi l'algoritmo in Python, rigenera i dati (anche `tests/dump_parts.py` per solista/ritmica e `tests/dump_beat.py` per i battiti) e porta la modifica anche in Kotlin.
- Build: `cd android && JAVA_HOME=~/Android/jdk-21 ANDROID_HOME=~/Android/Sdk ./gradlew testDebugUnitTest assembleRelease`
- La firma di release legge `android/keystore.properties`, che non è nel repository.

## English

Ortix Chitarra turns a song into guitar tablature and sheet music, fully on the phone (Android app in `android/`) or on a computer (Python). Original project, not a fork. MIT licence; third-party models and libraries are listed in `NOTICE`. The app interface is in Italian.
