# 1.3.1: «Ortix Chitarra» e colori comuni (attività 88)

## Intento
L'app si chiama «Ortix Chitarra» e usa per intero i colori comuni Ortix, in chiaro e
in scuro. Nient'altro cambia: pacchetto `dev.ortix.chitarra`, firma, cartelle, dati,
preferenze, impostazioni, icona.

## Criteri di accettazione
1. Il nome visibile è «Ortix Chitarra» in launcher, impostazioni di sistema, schermata
   principale, MusicXML esportato e testi di pubblicazione. «Chitarra Ortix» resta solo
   nelle voci passate (CHANGELOG, APK già consegnati).
2. `values/` e `values-night/` usano i valori di `stile-ortix/colori.json`, anche nelle
   finestre di dialogo e nei menu. Il rosso dei quarti resta. Testi ≥ 4,5:1, icone e
   bordi utili ≥ 3:1 (controllato da `ColorsTest`).
3. L'icona è identica a quella della 1.3.0.
4. L'APK 1.3.1 (versionCode 5), con la stessa chiave, si installa sopra la 1.3.0
   conservando preferenze e trascrizioni; si installa anche da pulito.
5. I test esistenti passano. Nessun permesso o dipendenza nuovi.
