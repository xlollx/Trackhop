---
title: "Errori di Spotify, Apple Music e sync: come risolverli"
description: "Come risolvere gli errori che Trackhop mostra nel suo log, servizio per servizio: Spotify, Apple Music, Amazon Music, YouTube Music e i server personali."
lang: it
i18n: troubleshooting
---

# Risolvere i problemi

Ogni errore che vedi nell'app è anche in *Opzioni → Avanzate → Log*. Se quello che vedi non è qui, guarda [Segnalare un problema](segnalare-un-problema).

## Spotify

**"Spotify ha rifiutato la richiesta (Forbidden)" con la tua chiave.** Da febbraio 2026 le app nel *Development Mode* di Spotify leggono solo le playlist che l'account collegato ha creato o a cui collabora: non quelle di altre persone, né quelle fatte da Spotify (Discover Weekly, Release Radar, le raccolte della redazione). Le tue playlist e i brani preferiti funzionano. Inoltre servono solo gli account elencati nello *User Management* dell'app, su developer.spotify.com. Per la playlist di qualcun altro, copia i suoi brani in una playlist tua su Spotify e sincronizza quella, oppure usa la strada rapida (*Spotify (web)*), che legge ogni playlist che il tuo account può aprire.

**"Spotify did not hand out a token".** La sessione web ha bisogno di un nuovo accesso: *Account → Spotify (web) → Scollega*, poi collega di nuovo.

## Apple Music

**"La libreria richiede un abbonamento Apple Music attivo".** Apple fa leggere e modificare una libreria solo a chi è abbonato. Senza abbonamento Apple Music non può essere né origine né destinazione.

**I brani non vengono tolti da Apple Music.** Con un token sviluppatore Trackhop usa l'API di Apple, che non sa togliere brani da una playlist: le sync che rispecchiano le rimozioni verso Apple Music aggiungono soltanto, e il resoconto lo dice. Collega invece Apple Music con l'accesso tramite ID Apple e le rimozioni funzionano.

## Amazon Music

**"The Amazon session has expired" o "served the player to a signed-out visitor".** La sessione di Amazon è finita: *Account → Amazon Music → Scollega*, poi collega di nuovo. Se la pagina di accesso non si chiude da sola, tocca *Fatto*.

**"Amazon Music updated its web player (… is no longer known)".** Amazon ha cambiato il suo player e il connettore va aggiornato. Guarda [Amazon Music capture](amazon-music-capture) (in inglese) e apri una segnalazione.

**Una playlist di Amazon non si può rendere pubblica o privata da Trackhop.** Cambialo in Amazon Music. Rinominarla invece si può: con l'app di GitHub o F-Droid, oppure con Trackhop Bridge 1.11.0 o successivo.

## YouTube Music

**Pause lunghe durante una prima sync grande.** Dopo molte ricerche Google rallenta l'indirizzo da cui arrivano; l'app aspetta il tempo che le viene detto e riprende. Una prima sync di mille brani può durare un'ora o due; le successive cercano solo ciò che è nuovo.

**Strada ufficiale: "Access blocked: Trackhop has not completed the Google verification process".** Con la tua chiave Google, il tuo indirizzo Gmail deve essere fra gli **utenti di test** della chiave (Google Auth Platform › Audience › Test users) e devi accedere proprio con quell'account. Questo e gli altri errori di Google (redirect_uri_mismatch, invalid_client, accesso perso ogni settimana…), con la soluzione: [YouTube Music con la tua chiave Google](youtube-google-key) (in inglese).

**Strada ufficiale: "quota exceeded".** La YouTube Data API permette circa 100 ricerche al giorno per chiave. Per le playlist grandi usa la strada rapida.

## Server personali {#personal-servers}

**Ampache: "Ampache ha rifiutato la password".** Trackhop si collega ad Ampache con la sua API Subsonic, tramite *Subsonic / Navidrome*. Ampache controlla questi accessi con una **password Subsonic** a parte, mai con la password che usi sulla sua pagina web. In Ampache apri *Preferenze → Account*, imposta una *password Subsonic* (o copia la tua *chiave API*), salva, e inserisci quella in Trackhop come password. Il nome utente resta lo stesso.

**Plex: dove finisce una playlist nuova?** Una sync che "crea una nuova playlist" fa una playlist musicale sul server, come le app di Plex: la trovi in Plex sotto *Playlist*.

## Un accesso web non si collega

Le strade rapide fanno l'accesso sulla pagina del servizio. Se la pagina ricorda un vecchio account (spesso uno collegato con Google) e il connettore resta scollegato, usa *⋮ → Pulisci e ricomincia* sul connettore: esce dall'account e dimentica ciò che Trackhop aveva conservato di quel sito. Poi collega di nuovo. Il tuo account sul servizio non viene toccato. Se ancora non si collega, [segnalalo](segnalare-un-problema) da *Opzioni → Avanzate → Log*: il resoconto dice fin dove è arrivato l'accesso.

## Le sync programmate non partono

Alcuni telefoni (Samsung, Xiaomi, Huawei, Oppo) fermano le app in background. Apri *Opzioni → Sincronizzazione → Le sync programmate non partono? → Apri le impostazioni batteria* ed escludi Trackhop dall'ottimizzazione della batteria. Una sync programmata che il sistema interrompe riprende da sola ("paused by the system … will resume" nel log è normale).

**La sincronizzazione in background è affidabile?** Una sync programmata parte anche con l'app chiusa, e riprende dopo il riavvio del telefono. Il momento esatto lo decide Android: può partire con qualche minuto di ritardo, e anche più tardi con il risparmio energetico. La pagina *Sync* mostra quando ogni sync è partita l'ultima volta e quando sarà la prossima. Se vuoi orari fissi, giorno e notte, falle partire da un computer che resta acceso, con [Docker](docker) o [Trackhop Desktop](desktop).

## Una sync vuole togliere molti brani

Con *Rispecchia le rimozioni* acceso, se una sync toglierebbe più di 10 brani e più di un quarto della destinazione, le rimozioni vengono trattenute, mentre i brani nuovi si aggiungono lo stesso: il suo stato dice *Rimozioni in attesa*. In una sync *Bidirezionale* ne bastano due, se sono un quarto dei brani in comune. Tocca lo stato per aprire l'**anteprima**: se l'origine ha perso davvero quei brani, spunta *Rimuovi questi … brani dalla destinazione* (per i brani preferiti *Togli questi … brani dai preferiti*) e avviala da lì; se no, il servizio ha dato un elenco incompleto e non va tolto niente. Solo una sync in un verso con *La sorgente si rinnova da sola* acceso ne toglie così tanti senza chiedere. Qui compaiono anche i doppioni nella destinazione (lo stesso brano due volte, in due versioni). Se invece è il servizio stesso a contare più brani di quanti ne ha dati, la sync può fermarsi senza cambiare niente, e lo dice.

Una sync impostata su **Tieni ogni brano (archivio)** non toglie mai niente, quindi non ha mai rimozioni in attesa: la sua destinazione cresce soltanto.

## Un link incollato non viene riconosciuto

Usa il link di condivisione della playlist (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, anche i link brevi di Spotify). I link di album e artisti non sono playlist.

## Pausa e stop non hanno effetto subito

Agiscono fra un passo e l'altro. Mentre ne è in corso uno lungo (leggere una playlist grande, avviare un player web) la scheda dice che si ferma al termine del passo in corso.

[Primi passi](iniziare) · [Tenere le playlist sincronizzate](playlist-sincronizzate) · [Tutte le pagine della guida](./)
