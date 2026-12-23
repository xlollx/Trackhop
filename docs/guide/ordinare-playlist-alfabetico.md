---
title: "Ordinare una playlist in ordine alfabetico, per artista o per data di aggiunta"
description: "Metti una playlist in ordine da A a Z per titolo o artista, dal più vecchio al più recente o al contrario, oppure mescolala. Con l'app su Spotify, YouTube Music, Apple Music e altri, o da un file di playlist nel browser. Gratis e open source."
lang: it
i18n: sort-alpha
---

# Ordinare una playlist in ordine alfabetico

Una playlist conserva l'ordine in cui sono stati aggiunti i suoi brani. Per averla da A a Z per titolo,
da A a Z per artista, dal più vecchio al più recente o al contrario, o in ordine casuale, Trackhop ha
due strade: nell'app, sul servizio dove si trova la playlist, oppure da un file di playlist nel
browser. In entrambi i casi la playlist originale resta com'è.

## Come ordino una playlist su Spotify, YouTube Music o Apple Music?

1. **Collega il servizio** in Trackhop (*Account → Aggiungi connettore*): Spotify, YouTube Music,
   Apple Music, TIDAL, Deezer e gli altri.
2. Apri *Strumenti → Nuova playlist da…* e scegli la playlist.
3. Scegli come farla: **ordinata** (per artista, titolo, album, anno, data di aggiunta o durata,
   oppure al contrario) o **mescolata**.
4. Trackhop crea una **nuova playlist** in quell'ordine. La vecchia non viene toccata: eliminala
   dopo, se ti serve solo quella ordinata.

La stessa schermata permette anche di
[unire, dividere e togliere i doppioni](merge-playlists-remove-duplicates) (in inglese).

## Niente account? Ordina un file di playlist nel browser

[Riordina una playlist](/it/reorder) lavora su un file, senza servizio e senza accedere:

1. **Procurati la playlist come file.** Trackhop esporta qualsiasi playlist dal servizio
   ([Export a playlist to CSV or M3U](export-playlist-csv), in inglese); si aprono anche un CSV di
   Exportify, un file M3U o XSPF, una libreria di iTunes o di Apple Music e un export di rekordbox.
2. **Trascina il file** sulla pagina.
3. **Scegli un ordine**: per titolo o per artista, da A a Z o da Z a A, dal più vecchio al più
   recente o al contrario, oppure mescolato. La pagina elenca i brani nel nuovo ordine, così vedi il
   risultato prima di salvare qualsiasi cosa.
4. **Scarica** la playlist nel formato che vuoi: CSV, M3U, XSPF, JSPF, WPL, ZPL o un elenco semplice.

Il file viene letto nella pagina. Non viene caricato niente.

## Cosa vuol dire "da A a Z" qui

- Maiuscole e accenti non contano: "Émilie" sta con le E.
- I numeri si ordinano come numeri: "Track 2" viene prima di "Track 10".
- I nomi si ordinano come sono scritti, quindi "The Beatles" sta sotto la T.
- Due brani alla pari si ordinano in base all'altro campo: stesso artista, per titolo; stesso titolo,
  per artista. I brani alla pari su entrambi restano nell'ordine che avevano.
- Un brano senza niente su cui ordinarlo, per esempio senza artista, va in fondo, sia da A a Z sia
  da Z a A.

## Ordinare per data di aggiunta

Dal più vecchio al più recente (o al contrario) funziona quando il file dice quando è stato aggiunto
ogni brano: un CSV di Exportify lo dice, come una libreria di iTunes o di Apple Music, un export di
rekordbox e alcuni file JSON. Un M3U semplice o un CSV di un altro strumento di solito no: la pagina
lo segnala e disattiva quei due ordini. I brani senza data vanno in fondo.

## Mescolare

**Mescola** dà un ordine casuale, e **Mescola di nuovo** un altro. Ogni ordine possibile è probabile
quanto qualsiasi altro, e il nuovo file è la playlist in quell'ordine, da tenere.

## Rimettere il file ordinato su un servizio

Un file di playlist può essere la **sorgente** di una sync: *Strumenti → Playlist da file → Importa
file*, poi *Invia a un servizio* ne fa una playlist su qualsiasi servizio su cui Trackhop può
scrivere. Passo per passo in [Export a playlist to CSV or M3U](export-playlist-csv#and-back-in)
(in inglese).
