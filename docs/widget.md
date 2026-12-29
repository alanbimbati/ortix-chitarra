# Proposta di widget (non sviluppato)

**«Nuova tab»**, un widget 2×1:

- tocco sul pulsante: apre subito la scelta del file audio;
- tocco sul titolo: riapre l'ultima tablatura (titolo, tonalità, BPM).

Serve a chi studia un brano a più riprese: con un tocco torna alla tab che sta imparando.
È semplice: `AppWidgetProvider` + `RemoteViews`, nessun permesso, nessun servizio né
aggiornamento periodico (si ridisegna quando si salva o si elimina una trascrizione).
Da non fare: ascolto o avanzamento della trascrizione dentro il widget.

Se non si sente il bisogno di riaprire l'ultimo brano, meglio nessun widget: per
scegliere un file basta già l'icona.
