---
title: "Alternativa gratis a TuneMyMusic, senza limite di brani"
description: "TuneMyMusic è gratis fino a 500 brani. Trackhop non ha limiti e tiene le playlist sincronizzate a orari fissi, gratis e open source. A confronto."
lang: it
i18n: tunemymusic
---

# Un'alternativa gratuita e open source a TuneMyMusic

[TuneMyMusic](https://www.tunemymusic.com) è un servizio web per trasferire playlist da un
servizio musicale all'altro. Trackhop fa lo stesso trasferimento, ma non si ferma lì: **mantiene le
playlist sincronizzate** secondo una pianificazione, gratuitamente, senza account e senza limiti di
brani. Funziona sul tuo telefono o computer, così i tuoi account musicali restano nelle tue mani.

## A confronto

| | Trackhop | TuneMyMusic |
|---|---|---|
| Prezzo | Gratis, tutto incluso | Gratuito per provare, con un limite di brani nella versione gratuita; trasferimenti illimitati con Premium |
| Mantenimento delle playlist sincronizzate | A ogni sync, secondo una pianificazione (da ogni ora a ogni settimana), con aggiunte e, se vuoi, rimozioni | Sincronizzazione automatica con Premium |
| Account | Nessuno | I tuoi servizi musicali, tramite il suo sito web |
| Dove funziona | Sul tuo telefono Android, sul computer ([Windows, macOS, Linux](desktop)) o sul tuo server ([Docker](docker)) | Nel browser |
| Chi custodisce le credenziali dei tuoi account musicali | Solo il tuo dispositivo, in forma cifrata | Dai al servizio l'accesso a ogni account musicale |
| Il tuo server musicale | Navidrome e altri server Subsonic, Jellyfin, Plex | Non è tra i servizi elencati |
| Codice sorgente | Aperto (AGPL-3.0) | Non ne parla nelle sue pagine |

{% include rival-facts.html of="tunemymusic" %}

## Quando TuneMyMusic è la scelta migliore

- Un **trasferimento rapido dal browser**, senza installare nulla.
- Un servizio a cui Trackhop non si collega, come KKBOX o Pandora.

## Quando Trackhop fa più al caso tuo

- Hai **cambiato servizio ma hai mantenuto quello vecchio**, oppure ne usi due contemporaneamente, e
  vuoi le stesse playlist su entrambi, aggiornate automaticamente.
- Hai **playlist molto grandi** o un'intera libreria da trasferire, senza limiti e senza abbonamento.
- Preferisci **non affidare i tuoi account musicali a un servizio online**.
- Vuoi **Navidrome, Jellyfin o Plex**: la tua musica, nelle stesse playlist del tuo servizio di
  streaming.

## Passare a Trackhop

1. Installa [Trackhop](getting-started) su Android oppure [Trackhop Desktop](desktop) su un computer.
2. Collega i due servizi in **Account**.
3. **Sync → Nuova sync**: scegli la playlist di origine e quella di destinazione, poi decidi con che frequenza eseguirla. Per
   molte playlist contemporaneamente: **Strumenti → Trasferisci molte playlist**. È nell'app Android; su Desktop e Docker apri
   il servizio in **Playlist**, spunta le playlist, scegli dove copiarle e premi **Copia**.
4. Controlla il **riesame** dei pochi brani che mancano nella destinazione: Trackhop propone
   sostituzioni. Lì trovi anche gli abbinamenti incerti che ha aggiunto, da controllare.

Guide passo passo: [da Spotify a YouTube Music](spotify-to-youtube-music) ·
[da Apple Music a Spotify](trasferire-playlist-apple-music-spotify) · [da Spotify a TIDAL](trasferire-playlist-spotify-tidal) ·
[da Spotify a Navidrome, Jellyfin o Plex](playlist-spotify-navidrome-jellyfin-plex).

## Domande

**Trackhop è davvero gratis?** Sì: è software libero distribuito con licenza AGPL-3.0, senza piani a
pagamento né limiti di brani. Nessuna versione mostra pubblicità.

**Funziona su iPhone?** {% include iphone-app.html no="Non esiste un'app per iPhone." %} Su un computer, [Trackhop Desktop](desktop) fa
le stesse cose dell'app per telefono; su un server domestico,
[Docker](docker) esegue le sync 24 ore su 24 e puoi aggiungere la sua pagina alla schermata Home di un iPhone.
Su Desktop e Docker Spotify richiede una tua chiave, che dà solo agli account Premium.
Lì Apple Music e Amazon Music sono in anteprima, [con un browser](desktop#sign-in-with-the-browser); su Linux e in Docker, Amazon Music funziona solo dopo che accetti un avviso.

{% include iphone-alpha.html %}

**Trasferisce anche i brani preferiti e gli album?** Brani preferiti, album salvati e artisti seguiti
possono essere l'origine di una sync, oltre alle playlist.

[Tutte le guide](./) · [Un'alternativa a Soundiiz](alternativa-soundiiz)
