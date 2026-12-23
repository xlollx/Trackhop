---
title: Trasferire playlist tra Spotify, YouTube Music, Apple Music e Amazon Music
description: Trasferisci le playlist da Spotify a YouTube Music, Apple Music, Amazon Music, TIDAL o Deezer gratis, e tienile sincronizzate. App open source, senza account e senza limiti.
lang: it
i18n: transfer
faq: transfer
---

# Trasferire playlist da un servizio all'altro, gratis

Trackhop sposta le tue playlist e i brani che ti piacciono da Spotify a YouTube Music, Apple Music,
Amazon Music, TIDAL o Deezer (e al contrario) e, se vuoi, **le tiene sincronizzate**: a mano o a
intervalli regolari. È gratis e open source, senza account Trackhop e senza limiti di brani: tutto
gira sul tuo telefono o sul tuo computer.

## Cosa serve

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) su Android 8.0 o successivo (anche su
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oppure [Trackhop Desktop](desktop)
  per Windows, macOS e Linux, o il [server Docker](docker).
- Gli account dei due servizi. Per Spotify basta quello gratuito nell'app Android: da GitHub o
  F-Droid così com'è, da Google Play o AppGallery aggiungendo [Trackhop Bridge](google-play-version), gratuito.
  Altrimenti serve una tua chiave Spotify, che Spotify dà solo agli account Premium.

## Passo per passo

1. **Collega i servizi** in *Account → Aggiungi connettore*: ognuno si accede sulla pagina del servizio.
2. **Una playlist:** *Sync → Nuova sync*, sorgente (per esempio *Spotify* e la playlist, o *Brani
   preferiti*), destinazione (per esempio *YouTube Music*) e *crea una nuova playlist*.
3. **Tante playlist insieme:** *Strumenti → Trasferisci molte playlist*.
   È nell'app Android; su Desktop e Docker apri il servizio in *Playlists*, spunta le playlist, scegli dove copiarle e premi
   *Copy*.
4. **Controlla l'anteprima**, avvia, e guarda la **revisione** per i pochi brani da scegliere a mano.

## Buono a sapersi

- I brani si abbinano con il codice ISRC dove entrambi i servizi lo hanno, poi con titolo, artista e
  durata. Anche un abbinamento incerto può essere aggiunto: lo trovi poi nella revisione,
  insieme a quello che non è stato trovato, con dei suggerimenti.
- Una sync programmata tiene aggiornata la copia quando la playlist originale cambia; *Rispecchia
  le rimozioni* segue anche le cancellazioni.
- Funziona anche verso i tuoi server: [Navidrome, Jellyfin e Plex](playlist-spotify-navidrome-jellyfin-plex).
- Passo per passo: [da Spotify a TIDAL](trasferire-playlist-spotify-tidal),
  [da Spotify ad Amazon Music](trasferire-playlist-spotify-amazon-music),
  [da Spotify a YouTube Music](trasferire-playlist-spotify-youtube-music) e
  [da Spotify ad Apple Music](trasferire-playlist-spotify-apple-music).
- L'app è in inglese e in italiano (e in altre dieci lingue).

Alternativa gratuita a [Soundiiz](alternativa-soundiiz) e a [TuneMyMusic](alternativa-tunemymusic) · [Tutte le pagine della guida](./)
