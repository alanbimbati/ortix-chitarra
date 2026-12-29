# 1.4.0: due widget (attività 88)

## Intento
Aprire una canzone nuova o tornare a una tab già fatta con un tocco dalla schermata iniziale.

- **«Nuova tab»** (2×1, allargabile): «+» apre subito la scelta del file audio; il tocco sul titolo riapre
  l'ultima tablatura salvata (titolo, tonalità, BPM).
- **«Ultime tab»** (4×2, ridimensionabile): le ultime trascrizioni, tocco per aprirle. Quante
  righe mostra dipende dall'altezza; non scorre, per non avere un servizio.

## Criteri di accettazione
1. Colori comuni Ortix in chiaro e scuro; anteprima nel selettore dei widget.
2. Nessun permesso, servizio o aggiornamento periodico (`updatePeriodMillis="0"`), ricevitori
   non esportati.
3. I widget si ridisegnano quando una trascrizione si salva o si elimina (oggi l'app non ha
   «rinomina»).
4. Senza trascrizioni lo dicono chiaramente. Un tocco su una tab eliminata avvisa e non chiude
   l'app; un identificativo non valido ricevuto da fuori è ignorato.
5. Niente ascolto né avanzamento nel widget.
6. La 1.4.0 (versionCode 6), stessa chiave, aggiorna la 1.3.1 conservando i dati.

## Prove (29 dicembre 2026, emulatore Android 35 AOSP x86_64, launcher AOSP)

**Passate**: 18 test (12 di parità, 2 sui colori, 4 sui widget); stessa firma della 1.3.1 e
nessun permesso nuovo; aggiornamento dalla 1.3.1 firmata con preferenze e file identici
(sha256); installazione pulita; anteprime nel selettore; i due widget sulla schermata iniziale
in chiaro e in scuro; tocco su riga, titolo, intestazione, «+» e stato vuoto; ridisegno dopo
un salvataggio e dopo un'eliminazione; tocco su una tab eliminata e identificativo falso
ricevuto da fuori: avviso, app aperta, nessun arresto nel registro.

**Non provate**: telefono vero e arm; Android 8–14 (sotto il 12 l'anteprima è il disegno
`widget_*_image`, mai visto a schermo); altri launcher; ridimensionamento del widget e numero
di righe ad altre altezze (solo test sul calcolo); rotazione; riavvio del telefono; più copie
dello stesso widget; «+» durante una trascrizione in corso.

## Consegna (`~/Documenti/LeMieApp/chitarra-ortix/`, sha256)

```
fbdcb8f7e3881bb2cd23d25382f24f7b48353e0b6c90771d1cebcdb014bcfd00  OrtixChitarra-1.4.0.apk
e8464d4ecd6fd04029a0ca65ca9d2254ceea53ff0faf74f641132247264b7cb9  copertina-1.4.0.png
b577b918c616b518e7b1fb8fe71977574915f10be48803fba8d51619d40e6d5b  descrizione-1.4.0.md
8cb03cf6a7df330e7db555d9dba0080b58821d44793f2c5281878900fcbdece6  AVVISI-1.4.0.txt
```
