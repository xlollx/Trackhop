---
title: Trasferire le playlist di Apple Music su Spotify
description: Sposta le playlist e la libreria di Apple Music su Spotify, oppure mantienile sincronizzate, con un'app Android gratuita e open source. Non servono Mac né iPhone.
lang: it
i18n: apple-spotify
faq: transfer
---

# Trasferire le playlist di Apple Music su Spotify

Vuoi lasciare Apple Music o usare entrambi i servizi? Trackhop sposta le tue playlist di Apple Music su Spotify e, se
vuoi, **le mantiene sincronizzate** anche in seguito. Funziona su un telefono Android: niente Mac, niente iPhone, nessun
servizio di trasferimento a pagamento. (L'accesso ad Apple Music avviene tramite una pagina web all'interno dell'app,
quindi questo trasferimento funziona solo dal telefono: Trackhop Desktop e Docker non raggiungono Apple Music.)

## Cosa ti serve

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) su Android 8.0 o versioni successive.
- Un abbonamento ad Apple Music e un account Spotify. Quello gratuito basta nell'app Android: da GitHub o
  F-Droid così com'è, da Google Play o AppGallery aggiungendo [Trackhop Bridge](google-play-version), gratuito.
  Altrimenti serve una tua chiave Spotify, che Spotify dà solo agli account Premium.

## Passo dopo passo

1. **Collega Apple Music.** *Account → Aggiungi connettore → Apple Music.* Con la strada rapida accedi
   con il tuo ID Apple sulla pagina di Apple; non c'è altro da configurare.
2. **Collega Spotify**, con la strada rapida oppure con una chiave sviluppatore gratuita creata da te.
3. **Una playlist:** *Sync → Nuova sync*, scegli *Apple Music* e la playlist come origine, poi *Spotify* e
   *Crea una nuova playlist* come destinazione. **Più playlist insieme:** *Strumenti → Trasferisci molte playlist*
   trasferisce un'intera selezione in un'unica operazione.
4. **Controlla l'anteprima**, avvia la sincronizzazione e usa **Rivedi** per i pochi brani che richiedono una scelta.

## Da sapere

- L'abbinamento usa il codice ISRC della registrazione quando è disponibile su entrambi i servizi, quindi la maggior parte
  dei brani viene abbinata esattamente; gli altri vengono abbinati in base a titolo, artisti e durata.
- Puoi usare come origine anche la **Libreria** (i brani aggiunti ad Apple Music che non fanno parte di una playlist)
  e gli album salvati.
- Lascia attiva la sincronizzazione programmata: i nuovi brani che aggiungi su Apple Music arriveranno da soli anche su Spotify.

## Altri trasferimenti

Da Spotify ad Apple Music il funzionamento è identico, e lo stesso vale per YouTube Music, TIDAL, Deezer, Amazon Music e
il tuo server Navidrome, Jellyfin o Plex: puoi trasferire da qualsiasi origine a qualsiasi destinazione.

[Primi passi](getting-started) · [Risoluzione dei problemi](troubleshooting) · [Tutte le pagine della guida](./)

{% include related-transfers.html %}
