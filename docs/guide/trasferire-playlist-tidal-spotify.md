---
title: "Trasferire playlist da TIDAL a Spotify, gratis"
description: "Porta playlist, brani preferiti, album salvati e artisti seguiti da TIDAL a Spotify, gratis e senza limite di brani, e tienili sincronizzati. Open source."
lang: it
i18n: tidal-to-spotify
faq: transfer
---

# Trasferire playlist da TIDAL a Spotify

Trackhop porta le tue playlist di TIDAL, i brani preferiti, gli album salvati e gli artisti seguiti su Spotify, e poi può **tenerli sincronizzati**. È gratuito e open source, senza account Trackhop e senza limite di brani.

## Cosa ti serve

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) su Android 8.0 o versioni successive (disponibile anche su
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oppure [Trackhop Desktop](desktop) /
  il [server Docker](docker).
- Il tuo account TIDAL e un account Spotify. Quello gratuito basta nell'app Android: da GitHub o
  F-Droid così com'è, da Google Play o AppGallery aggiungendo [Trackhop Bridge](trackhop-da-google-play), gratuito.
  Altrimenti serve una tua chiave Spotify, che Spotify dà solo agli account Premium.
- Una chiave sviluppatore TIDAL gratuita: l'app apre la pagina giusta e mostra ogni passo.

## Procedura passo passo

1. **Collega TIDAL** (*Account → Aggiungi connettore → TIDAL*): l'app mostra ogni passo.
2. **Collega Spotify**.
3. *Sync → Nuova sync*: come origine *TIDAL* e una playlist, come destinazione *Spotify* e *Crea una nuova playlist*. Per i brani preferiti scegli *Brani preferiti* da tutte e due le parti; album salvati e artisti seguiti hanno una sync ciascuno.
4. Apri l'**Anteprima** e avvia. Per ciò che Spotify non ha, tocca lo stato sulla scheda della sync, per esempio
   *Non trovati: 3*; su Desktop e Docker, che sono in inglese, la scheda ha il link *Review*.

**Molte playlist insieme**: nell'app Android, *Strumenti → Trasferisci molte playlist*. Su Desktop e Docker apri TIDAL in *Playlists*, spunta le playlist, scegli Spotify in *Copy the ticked playlists to*, spunta *Keep them in sync (daily)* se vuoi che continui, e premi *Copy*: la copia parte subito, senza anteprima.

## Da sapere

- Con una tua chiave Spotify i brani si cercano con l'ISRC, il codice della registrazione, che TIDAL fornisce: se Spotify ha quella registrazione, si trova proprio quella. L'accesso senza chiave non può cercare con quel codice, quindi contano titolo, artista e durata.
- Nel verso opposto: [da Spotify a TIDAL](trasferire-playlist-spotify-tidal).

[Primi passi](iniziare) · [Risolvere i problemi](risoluzione-problemi) · [Tutte le pagine della guida](./)

{% include related-transfers.html %}
