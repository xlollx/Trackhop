---
title: Trasferire le playlist da Deezer a Spotify
description: Sposta gratuitamente playlist e brani preferiti da Deezer a Spotify e mantienili sincronizzati. Open source, su Android, Windows, macOS, Linux e Docker.
lang: it
i18n: deezer-spotify
faq: transfer
---

# Trasferire le playlist da Deezer a Spotify

Trackhop copia le playlist e i brani preferiti del tuo account Deezer su Spotify e può **mantenerli sincronizzati**.
È gratuito e open source, non richiede un account Trackhop e non ha limiti sul numero di brani.

## Cosa ti serve

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) su Android 8.0 o versioni successive (disponibile anche su
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oppure [Trackhop Desktop](desktop) /
  il [server Docker](docker).
- Il tuo account Deezer e un account Spotify. Quello gratuito basta nell'app Android: da GitHub o
  F-Droid così com'è, da Google Play o AppGallery aggiungendo [Trackhop Bridge](google-play-version), gratuito.
  Altrimenti serve una tua chiave Spotify, che Spotify dà solo agli account Premium.

## Procedura passo passo

1. **Collega Deezer** (*Account → Aggiungi connettore → Deezer*) e accedi nella pagina di Deezer. Trackhop non ha una sua app Deezer, quindi l'accesso ufficiale a Deezer non è disponibile per i nuovi utenti (nell'app, *Perché non c'è Deezer?* spiega il motivo); quello descritto qui è invece disponibile nelle versioni GitHub, F-Droid, Desktop e Docker, e in quelle degli store con [Trackhop Bridge](google-play-version).
2. **Collega Spotify**.
3. *Sync → Nuova sync*: come origine *Deezer* e una playlist, come destinazione *Spotify* e *Crea una nuova
   playlist*. Per i brani preferiti scegli *Brani preferiti* da tutte e due le parti. Album salvati e artisti
   seguiti passano solo con l'API ufficiale di Deezer (vedi sotto), non con questo accesso.
4. Apri l'**Anteprima** e avvia. Per ciò che Spotify non ha, tocca lo stato sulla scheda della sync, per esempio
   *Non trovati: 3*; su Desktop e Docker, che sono in inglese, la scheda ha il link *Review*.

**Molte playlist insieme**: nell'app Android, *Strumenti → Trasferisci molte playlist*. Su Desktop e Docker apri Deezer in *Playlists*, spunta le playlist, scegli Spotify in *Copy the ticked playlists to*, spunta *Keep them in sync (daily)* se vuoi che continui, e premi *Copy*: la copia parte subito, senza anteprima.

## Da sapere

- Con un piano Deezer Family, scegli il profilo di cui vuoi usare le playlist (l'app te lo chiede dopo
  l'accesso; in seguito puoi cambiarlo da *Account → ⋮ → Profilo Deezer*).
- Tramite l'API ufficiale di Deezer (solo per chi dispone già di un ID app: Trackhop non ne ha uno proprio e Deezer non
  ne rilascia più di nuovi), le playlist non includono i codici ISRC, quindi i brani vengono abbinati in base a titolo,
  artista, album e durata; l'accesso rapido legge anche i codici ISRC. Un abbinamento incerto può essere aggiunto: lo
  trovi poi nella revisione, da controllare.
- Per sincronizzare una playlist pubblica di Deezer basta il suo link: non devi accedere a Deezer.
- La stessa procedura funziona anche con YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin e
  Plex come destinazione.

[Per iniziare](getting-started) · [Risoluzione dei problemi](troubleshooting) · [Tutte le pagine della guida](./)

{% include related-transfers.html %}
