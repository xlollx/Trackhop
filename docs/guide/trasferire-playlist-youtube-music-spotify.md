---
title: Trasferire le playlist di YouTube Music su Spotify
description: Copia gratuitamente le playlist e i brani preferiti di YouTube Music su Spotify e mantienili sincronizzati. Open source, su Android, Windows, macOS, Linux e Docker, senza account.
lang: it
i18n: ytm-spotify
faq: transfer
---

# Trasferire le playlist di YouTube Music su Spotify

Trackhop sposta le playlist e i brani preferiti di YouTube Music su Spotify e può **mantenerli sincronizzati**
anche in seguito, manualmente o secondo una pianificazione. Gratuito e open source, senza un account Trackhop: tutto
viene eseguito sul tuo telefono o sul tuo computer.

## Cosa ti serve

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) su Android 8.0 o versioni successive (disponibile anche su
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oppure [Trackhop Desktop](desktop) per
  Windows, macOS e Linux, oppure il [server Docker](docker).
- Un account Google per YouTube Music e un account Spotify. Quello gratuito basta nell'app Android: da GitHub o
  F-Droid così com'è, da Google Play o AppGallery aggiungendo [Trackhop Bridge](google-play-version), gratuito.
  Altrimenti serve una tua chiave Spotify, che Spotify dà solo agli account Premium.

## Procedura passo passo

1. **Collega YouTube Music** (*Account → Aggiungi connettore → YouTube Music*): accedi nella pagina di Google.
2. **Collega Spotify**.
3. **Una playlist:** *Sync → Nuova sync*, come origine *YouTube Music* e la playlist (o *Brani preferiti*),
   come destinazione *Spotify* e *Crea una nuova playlist*. **Più playlist insieme:** *Strumenti → Trasferisci molte
   playlist*.
4. Controlla l’**Anteprima**, esegui la sincronizzazione, poi apri **Rivedi** per verificare tutto ciò che non è disponibile su Spotify.

## Da sapere

- YouTube Music mescola brani e video: il titolo di un video viene letto come "artist - title" per trovare il
  brano su Spotify, mentre gli abbinamenti dubbi finiscono tra i brani da rivedere invece di essere aggiunti.
- Una sincronizzazione programmata mantiene Spotify aggiornato quando aggiungi nuovi brani alla playlist di YouTube Music; **Rispecchia le rimozioni**
  replica anche le eliminazioni.
- Viceversa: [da Spotify a YouTube Music](spotify-to-youtube-music).

[Per iniziare](getting-started) · [Risoluzione dei problemi](troubleshooting) · [Tutte le guide](./)

{% include related-transfers.html %}
