# 1.5.0: le trascrizioni in Ortix/Chitarra

## Intento
Le trascrizioni stanno di default in `Ortix/Chitarra`, così da Ortix si possono condividere con un
altro dispositivo o persona; sull'altro telefono l'app le trova e le mostra.

## Come
- Contratto 2 di Ortix (`CentroOrtix.kt` copiato identico). Ortix assegna la cartella dopo la
  conferma della persona: l'app la propone con un riquadro in alto, senza finestre all'avvio.
- La memoria privata resta la copia di lavoro. Nella cartella va, per ogni trascrizione, una
  sottocartella `<titolo> (<numero>)` con `meta.json`, tab in testo, MusicXML e MIDI.
- La copia del brano originale **non** va nella cartella (pesa ed è musica di altri): sull'altro
  telefono si ascolta il MIDI.
- Nessun permesso nuovo: l'accesso alla cartella è quello a documenti dato da Ortix o dal
  selettore di Android.

## Criteri di accettazione
1. Aggiornando sopra la 1.4.x le trascrizioni ci sono tutte; dopo la conferma sono copiate in
   `Ortix/Chitarra`, ricontrollate rileggendole; gli originali privati restano.
2. Senza Ortix, o se si rifiuta, l'app va come prima.
3. Una cartella arrivata da un altro dispositivo compare nello storico e nei widget all'apertura.
4. Eliminando una tab sparisce anche dalla cartella; eliminata altrove, sparisce dallo storico e
   finisce in `files/rimosse/`, non viene cancellata.
5. Cartella irraggiungibile, cambiata, ricreata vuota o con file in arrivo: non si perde niente.
6. Riquadro «Sincronizzazione» con i testi del contratto, «Condividi», «Smetti di condividere».

## Prove (30 dicembre 2026, dati finti)

30 test (12 nuovi sulla copia fra telefono e cartella), lint di release con 0 errori, stessa
firma, nessun permesso nuovo (solo `<queries>` per Ortix). `CentroOrtix.kt` ha la somma della guida.

| Prova | Emulatore Android 15, Ortix 0.9.1 | Telefono di prova Android 7.1, Ortix 0.9.0, utente secondario |
|---|---|---|
| Aggiornamento dalla 1.4.2 con una trascrizione in memoria privata | resta, senza Ortix testo «serve l'app Ortix» | resta |
| Ortix installato e non aperto | risponde subito | «Ortix non risponde…», «Apri Ortix», poi lo stato compare |
| «Usa la cartella di Ortix», annullando | non cambia niente | non provato |
| «Usa la cartella di Ortix» → «Conferma» | la tab è in `Ortix/Chitarra` senza riavviare, senza il brano | uguale |
| Tab nuova dopo la conferma | finisce nella cartella | non provato |
| Cartella arrivata da fuori (copiata a mano) | compare nello storico e si apre | uguale |
| Cartella incompleta (solo `meta.json`) | non compare | non provato |
| Eliminazione dall'app | sparisce dalla cartella | uguale |
| Cartella tolta da fuori | sparisce dallo storico | con la cartella rimasta vuota viene ricopiata (protezione) |
| «Condividi» | apre Ortix su `Ortix/Chitarra` | uguale |
| Rotazione, secondo piano e ritorno | nessun arresto | — |

Sul telefono di prova, con la 1.4.2: avvio senza tastiera e tab che segue il cursore, confermati.

**Non provato:** la sincronizzazione vera fra due dispositivi (stati «in attesa», «in corso»,
«✓ Sincronizzata», conflitti, elenco dispositivi): l'arrivo è stato simulato copiando i file nella
cartella. Non provati il ripiego con il selettore di Android e il telefono principale.

## Limiti noti
- La protezione «cartella vuota = cartella nuova» vale anche se sull'altro dispositivo si
  eliminano tutte le tab mentre la cartella non è ancora condivisa.
- Le tab tolte da un altro dispositivo restano in `files/rimosse/` senza un modo per riaverle dall'app.
