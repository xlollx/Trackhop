---
title: Le playlist di Spotify su Navidrome, Jellyfin o Plex
description: Ricrea le playlist di Spotify su Navidrome, Jellyfin o Plex con i file che hai già, tienile sincronizzate e vedi quali brani ti mancano. Gratis e open source.
lang: it
i18n: spotify-server
faq: transfer
questions:
  - q: "Trackhop scarica i brani da Spotify?"
    a: "No. Crea la playlist sul tuo server con i file musicali che ci sono già. I brani che non hai vengono elencati, così decidi tu che cosa farne."
  - q: "Devo installare un plugin su Navidrome, Jellyfin o Plex?"
    a: "No. Trackhop entra nel server come qualsiasi app, con l'indirizzo e il tuo accesso. Può girare sul telefono, su un computer o accanto al server con Docker."
  - q: "Che cosa succede quando aggiungo alla libreria un album che mancava?"
    a: "Dopo la scansione del server, la sync trova i brani e li aggiunge alla playlist. Una sync programmata può saltare una playlist di Spotify che non è cambiata, quindi può volerci circa un giorno: avviala a mano per averli subito. Sui server Subsonic diversi da Navidrome usa il pulsante che riprova i brani non trovati."
---

# Le playlist di Spotify su Navidrome, Jellyfin o Plex

Scopri la musica su Spotify e ascolti i tuoi file. Trackhop legge una playlist di Spotify, cerca ogni brano
**nella tua libreria** e crea la stessa playlist sul tuo server. I brani che aggiungi dopo
alla playlist di Spotify arrivano anche sul server; quelli che togli, solo se lo chiedi.

Funziona con **Navidrome** e gli altri server Subsonic (Gonic, Airsonic, Ampache), con **Jellyfin**, con
**Plex** e con Emby (anteprima). È gratuito e open source, ed è nella
[pagina delle app di Navidrome](https://www.navidrome.org/apps/).

**Non scarica musica.** I brani che non hai vengono elencati, mai sostituiti con qualcos'altro.

## Cosa serve

- L'indirizzo del server e il tuo accesso. Sul server non c'è niente da installare.
- Trackhop, in una di queste versioni. Tutte raggiungono il tuo server allo stesso modo; cambia come
  leggono Spotify:

| Versione | Quando conviene | Spotify |
|---|---|---|
| Android, da [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Per cominciare in pochi minuti | Accedi sulla pagina di Spotify: niente chiave, va bene anche l'account gratuito |
| [Docker](docker), sul server o su un NAS | Per le sync che girano giorno e notte | Una tua chiave Spotify, da un account Premium |
| [Desktop](desktop) (Windows, macOS, Linux) | Su un computer che usi ogni giorno | Una tua chiave Spotify, da un account Premium |
| Android, da Google Play o AppGallery | Per installare dallo store del telefono | Con [Trackhop Bridge](google-play-version), gratuito: accedi sulla pagina di Spotify, niente chiave. Senza: una tua chiave Spotify, da un account Premium |

Con una tua chiave, Spotify mostra a Trackhop solo le playlist che hai creato o a cui collabori. Per le altre, copia prima
i brani in una tua playlist.

L'accesso senza chiave passa dal player web di Spotify, non dalla sua interfaccia ufficiale: può smettere di
funzionare quando Spotify cambia il player.

## Passo per passo

1. **Collega Spotify**: *Account → Aggiungi connettore → Spotify* (*Services* su Desktop e Docker, che sono in
   inglese).
2. **Collega il server**:
   - *Navidrome e altri server Subsonic*: indirizzo, utente e password. Su Ampache usa la password
     Subsonic delle tue preferenze, non quella dell'account.
   - *Jellyfin*: indirizzo, utente e password, oppure **Quick Connect**, un codice che approvi da un
     dispositivo dove hai già fatto l'accesso.
   - *Plex*: **Accedi con Plex** e scegli il server, oppure scrivi indirizzo e token.
3. *Sync → Nuova sync*: Spotify e la playlist come origine, il tuo server come destinazione e *Crea una nuova
   playlist*. Una sync aggiunge soltanto; accendi *Rispecchia le rimozioni* (*Copy the latest version* su
   Desktop e Docker) se i brani tolti su Spotify devono sparire anche dalla playlist del server. Se sono molti in una volta, la sync aspetta la tua
   conferma nell'anteprima. Non così con le playlist che Spotify fa per te, come Discover Weekly: lì si accende anche *La
   sorgente si rinnova da sola*, e i brani vecchi se ne vanno senza chiedere.
4. Guarda l'**anteprima** e avvia. I brani vengono aggiunti nell'ordine della playlist.
5. Se vuoi che la segua, dai alla sync una frequenza: ogni ora, ogni 6 ore, ogni giorno o ogni settimana.

Nell'app Android, *Strumenti → Trasferisci molte playlist* fa lo stesso con tante playlist insieme. Su Desktop e
Docker apri Spotify in *Playlists*, spuntale, scegli dove copiarle e premi *Copy*.

## I brani che non hai

Dopo una sync, i brani che non sono nella tua libreria restano tra i **non trovati**. Quando ne aggiungi uno
e il server lo ha letto, la sync lo mette nella playlist da sola. Una sync programmata può saltare una playlist
di Spotify che non è cambiata, quindi può volerci circa un giorno: avviala a mano per averlo subito. I server
Subsonic diversi da Navidrome non dicono a Trackhop quando hanno letto i file: lì usa il pulsante che riprova i
brani non trovati.

*Strumenti → Mancano sul mio server* li raccoglie da tutte le sync in un solo elenco, per album
([come funziona](missing-on-my-server), in inglese). Puoi salvarlo in un file, o come elenco che **Lidarr** legge.

## Anche i brani preferiti

I *Brani preferiti* possono essere l'origine di una sync, come una playlist. Come destinazione scegli una nuova
playlist oppure i preferiti del server: i brani con la stella su Navidrome, i preferiti su Jellyfin, le cinque
stelle su Plex. Su Navidrome e Jellyfin si possono sincronizzare anche album salvati e artisti seguiti.

## Come trova un brano nella tua libreria

- Trackhop confronta titolo, artisti, album e durata: di solito trova anche una riedizione o un tag scritto in
  un altro modo. Se due file si somigliano, la revisione ti chiede di scegliere, una volta sola.
- **I file con i tag di MusicBrainz** si abbinano proprio per registrazione, anche se il titolo è scritto
  diversamente ("Oxygene, Pt. 4" e "Oxygène (Part IV)"). Vale per Navidrome, Jellyfin 10.9 o successivo, Emby e
  Plex. Vanno bene i tag fatti con [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/) o beets. Per
  sapere quale registrazione è un brano di Spotify, Trackhop lo chiede a MusicBrainz, senza account. Gli serve il
  codice del brano (ISRC): lo dà una tua chiave Spotify e, con l'accesso senza chiave, Trackhop lo cerca nel
  catalogo pubblico di Deezer. Un brano senza codice si abbina dal titolo, come sopra.
- *Strumenti → Tag MusicBrainz* elenca i brani del server che non hanno questi tag. Trackhop non modifica mai i
  tuoi file.

## Al contrario

Una playlist fatta sul server può andare su Spotify o YouTube Music, per condividerla o per averla con te. E due
server possono seguirsi a vicenda, per esempio quando passi da Plex a Jellyfin.

[Trasferire playlist tra tutti i servizi](trasferire-playlist) · [Primi passi](iniziare) · [Tutte le pagine della guida](./)
