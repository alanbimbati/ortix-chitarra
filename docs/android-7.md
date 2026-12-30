# 1.4.1: Android 7 (minSdk 25)

## Intento
Alan vuole provare Ortix Chitarra sull'Hisense A2 Pro (Android 7.1.2, senza Google).

## Criteri di accettazione
1. minSdk 25; il lint `NewApi` non segnala chiamate senza controllo di versione.
2. Su Android 7 l'app si apre, trascrive un file finto, mostra tab e accordi, riproduce il
   MIDI e l'originale, condivide, e i due widget funzionano. Icona presente (Android 7 non ha
   le icone adattive) e tasti di navigazione leggibili.
3. Su Android recente non cambia niente e non si toglie nessuna funzione.
4. Nessun permesso o dipendenza nuovi; stessa firma; aggiorna la 1.4.0 conservando i dati.

Note: l'app non usa `java.time` (da confermare con il lint e sull'APK), quindi il desugaring
non serve. Non ha accordatore né usa il microfono: non c'è nulla da provare su questo punto.

## Prove (29-30 dicembre 2026)

**Passate**: 18 test; lint di release con 0 errori e nessun `NewApi` (le chiamate più nuove
rimaste nell'APK sono nelle librerie, dietro controllo di versione: nessun desugaring);
stessa firma, nessun permesso o dipendenza nuovi; emulatore Android 35: aggiornamento dalla
1.4.0 con preferenze e file identici, widget, tab, ascolto del MIDI, tema scuro, nessun arresto.

**Non provato: tutto ciò che riguarda Android 7.** L'Hisense mostrava il blocco schermo di Alan,
quindi niente è stato installato; sul PC non c'è un'immagine di emulatore Android 7. Restano da
provare avvio, icona, barra di navigazione, decodifica audio, velocità del modello, MIDI,
condivisione e i due widget.

### Hisense A2 Pro, Android 7.1.2 (30 dicembre 2026, 1.4.1, utente 10, dati finti)

| Cosa | Esito |
|---|---|
| Installazione, avvio | Funziona, ma si apre sul campo BPM con la tastiera |
| Icona nel launcher | Funziona |
| Barra di navigazione | Leggibile (la disegna la ROM, chiara) |
| Trascrizione con «Togli la voce» | Funziona, circa 15 s per il file di prova |
| Tab, accordi e tonalità, storico, eliminazione | Funziona |
| Ascolto del MIDI e dell'originale | Il cursore avanza; audio non ascoltato (telefono muto) |
| Scorrimento della tab durante l'ascolto | **Non funziona**: il cursore esce dallo schermo |
| Condivisione di tab, spartito, MIDI | Si apre il selettore; nulla inviato |
| Widget «Nuova tab» e «Ultime tab» | Funzionano (contenuto, tocchi, ridisegno dopo eliminazione) |
| Aggiungere i widget da Vision Launcher | Non provato: il launcher si modifica col pizzico, che da adb non è riuscito |
| Logcat dell'app | Nessun arresto |

I widget sono stati disegnati su Android 7 da un piccolo ospite di prova (`AppWidgetHost`),
installato nell'utente 10 e poi rimosso.

## Stato di Syncthing
L'app non lo mostra: le trascrizioni stanno nella memoria privata, non in una cartella che
Syncthing possa condividere. Per averlo servirebbe prima una cartella scelta dall'utente.

## 1.4.2: correzioni dalla prova sull'Hisense
Con la 1.4.1 su Android 7.1.2: (1) l'app si apriva sul campo BPM con la tastiera; (2) durante
l'ascolto la tab non scorreva in orizzontale e il cursore usciva dallo schermo. Accettazione:
all'avvio si vede l'intestazione senza tastiera; il cursore resta in vista per tutto il brano.
Sotto Android 8 il testo della tab non è più selezionabile (resta «Condividi tab»).

### Prove della 1.4.2 (30 dicembre 2026)
**Passate**: 18 test, lint di release con 0 errori e nessun `NewApi`, stessa firma, nessun
permesso nuovo. Emulatore Android 35: aggiornamento dalla 1.4.1 con la trascrizione conservata,
avvio senza tastiera, la tab segue il cursore, nessun arresto.

**Non provato: le due correzioni su Android 7.** L'Hisense è sparito dall'USB alle 01:07
(`adb` non lo trovava più) prima della riprova. La correzione della tastiera è quella
consueta; quella dello scorrimento è un'ipotesi sulla causa e va confermata sul telefono.
