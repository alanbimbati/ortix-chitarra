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

## Prove (29 dicembre 2026, emulatore Android 35 AOSP x86_64)

**Passate**: 12 test di parità e 2 sui colori; build di release firmata con la stessa chiave
della 1.3.0; aggiornamento 1.3.0 → 1.3.1 con preferenze e file identici (sha256); installazione
pulita con una trascrizione (voce tolta, MusicXML «Ortix Chitarra»); schermate, menu e
finestra di eliminazione in chiaro e in scuro; nessun arresto anomalo nel registro dell'installazione pulita.

**Non provate**: telefono vero e arm; Android 8–14; audio ascoltato (emulatore muto);
Material You non esiste nell'app; condivisione verso altre app; rotazione; brani lunghi.

## Consegna (`~/Documenti/LeMieApp/chitarra-ortix/`, sha256)

```
0bd810a08ab6a93387f596e0720766eeebc9d2f1472196b1b6e64f0f5d5c11ca  OrtixChitarra-1.3.1.apk
014e4298fc709ce8d28c2c568ab38dd535b9138e035744ea5f4b818e02d33057  copertina-1.3.1.png
3f5dbb873dac95c949ac4365510ce97d7c322e2440dacc9ac40dd6b8be9a4e7a  descrizione-1.3.1.md
f7de730606abdbd785f7ce80e3b6d356160da871fff0f3a6d8266adfac713058  AVVISI-1.3.1.txt
```

Sorgenti non allegati: le licenze (MIT, Apache 2.0) non lo richiedono.
