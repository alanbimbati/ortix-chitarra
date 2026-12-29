# 1.4.0: due widget (attività 88)

## Intento
Aprire una canzone nuova o tornare a una tab già fatta con un tocco dalla schermata iniziale.

- **«Nuova tab»** (2×1): «+» apre subito la scelta del file audio; il tocco sul titolo riapre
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
