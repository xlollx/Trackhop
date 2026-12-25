---
title: "Trasferire playlist da Amazon Music a Spotify, gratis"
description: "Porta le playlist di Amazon Music su Spotify, o il contrario, gratis e senza limiti, e tienile sincronizzate con un'app Android open source. Senza account Trackhop."
lang: it
i18n: amazon-music-to-spotify
faq: transfer
---

# Trasferire playlist da Amazon Music a Spotify

Amazon Music non offre alle altre app un modo pubblico per leggere le tue playlist, quindi quasi tutti i servizi di trasferimento la saltano o si fanno pagare. Trackhop accede ad Amazon Music dalla pagina di Amazon e copia le tue playlist su Spotify, o il contrario, e può **tenerle sincronizzate**. Gratis e open source, su Android.

## Che cosa serve

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) da GitHub o da [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), su Android 8.0 o successivo. Con la versione di Google Play o AppGallery serve anche l'app gratuita [Trackhop Bridge](trackhop-da-google-play).
- Il tuo account Amazon Music (Prime o Unlimited) e un account Spotify.

## Procedura passo passo

1. **Collega Amazon Music** (*Account → Aggiungi connettore → Amazon Music*) e accedi dalla pagina di Amazon.
2. **Collega Spotify**.
3. *Sync → Nuova sync*: come origine *Amazon Music* e la playlist, come destinazione *Spotify* e *Crea una nuova playlist* (o il contrario). Per molte playlist insieme: *Strumenti → Trasferisci molte playlist*.
4. Guarda l'**anteprima**, avvia, poi apri la **revisione** (tocca lo stato sulla scheda della sync, per esempio
   *Non trovati: 3*) per ciò che chiede una scelta.

## Da sapere

- Trackhop raggiunge Amazon Music con l'interfaccia del suo web player, che non è ufficiale: oggi funziona, e quando Amazon cambia il player può servire un aggiornamento.
- Funziona solo dal telefono: [Trackhop Desktop](desktop) e [Docker](docker) non accedono ad Amazon Music.
- Amazon Music non fornisce l'ISRC (il codice della registrazione), quindi contano soprattutto titolo, artista e durata. Un abbinamento incerto può essere aggiunto, e lo trovi poi nella revisione.
- Verso Amazon Music vanno anche i brani preferiti, gli album salvati e gli artisti seguiti: vedi [da Spotify a Amazon Music](trasferire-playlist-spotify-amazon-music).

[Primi passi](iniziare) · [Risolvere i problemi](risoluzione-problemi) · [Tutte le pagine della guida](./)

{% include related-transfers.html %}
