---
title: "Esportare una playlist di Spotify o YouTube Music in CSV o M3U"
description: "Salva una playlist di Spotify, YouTube Music, Apple Music, TIDAL o Deezer in CSV, M3U, XSPF o JSON, e fai il backup di tutte a orari fissi. Gratis e open source."
lang: it
i18n: export-playlist-csv
---

# Esportare una playlist in CSV o M3U

Trackhop salva una playlist di qualsiasi servizio collegato in un file che resta tuo: **CSV** per un foglio di calcolo, **M3U** o **XSPF** per un lettore musicale, **JSON** per gli script. Può anche fare il backup di **tutte** le tue playlist insieme, a mano o a orari fissi, così un account cancellato non te le porta via.

## Esportare una playlist

1. Collega il servizio (*Account → Aggiungi connettore*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Strumenti → Esporta una playlist*: scegli la playlist e il formato, e salva il file dove vuoi (memoria del telefono, Drive, Nextcloud…).

Anche i podcast che segui si esportano, in **OPML**, il formato di AntennaPod, Pocket Casts e Podcast Addict. Un file OPML si importa come una playlist, e una sync verso i podcast seguiti di Spotify o Deezer li aggiunge lì.

## Il backup di tutto

*Strumenti → Backup e ripristino → Fai ora il backup di tutte le playlist* salva ogni playlist e i brani preferiti di ogni servizio collegato in file con la data, e di ognuna conserva le ultime versioni. Scegli una cartella e un orario e va avanti da solo, con i file copiati in una cartella fuori dall'app.

La stessa pagina salva tutta la configurazione di Trackhop (sync, impostazioni, gli abbinamenti che hai scelto) in un solo file `.trackhop`, da ripristinare su un telefono nuovo o in [Trackhop Desktop](desktop).

## E ritorno {#and-back-in}

Un file CSV, M3U, XSPF, JSPF, WPL/ZPL, XML di iTunes, XML di rekordbox, JSON o un elenco di testo può essere anche l'**origine** di una sync: *Strumenti → Playlist da file → Importa file*, poi sincronizzalo con qualsiasi servizio. È il modo per portare via una playlist da un servizio che Trackhop non raggiunge, o per ripristinarne una da un backup.

- Le esportazioni personali si riconoscono dal contenuto, qualunque nome abbia il file: il CSV di **Shazam**, un CSV di **Exportify** (restano titolo, artisti, album, durata e ISRC) e **JSPF**, il formato di ListenBrainz.
- Va bene un file di qualsiasi dimensione: una libreria grande viene letta un pezzo alla volta e poi elenca le sue playlist, da spuntare. Un file troncato viene rifiutato, mai letto a metà.
- Dopo l'importazione, *Invia a un servizio* trasforma la lista nell'origine di una nuova sync.
- **La playlist è cambiata?** (dalla 2.6) *Aggiorna da file*, nel menu ⋮ di ogni lista (su Desktop e Docker, il link accanto a ogni file), mette i brani e l'ordine di un file più recente al posto dei vecchi. Resta la stessa playlist, quindi le sue sync, i gruppi e gli abbinamenti continuano. Prima vedi cosa cambierebbe; *Annulla l'ultimo aggiornamento* torna indietro.
- Spesso M3U, PLS e testo hanno solo un nome per brano. "Artista - Titolo" si legge com'è scritto; se il tuo file è fatto in un altro modo, scegli in *Nomi dei brani nei file* (menu ⋮) o scrivi un tuo schema: la sintassi, con gli esempi, è nella [guida in inglese](export-playlist-csv#and-back-in).

### Seguire una cartella {#watched-folder}

Se è un altro programma a scrivere i tuoi file di playlist (un lettore, Syncthing, uno script), Trackhop può seguirli (dalla 2.6): *Playlist da file → Cartella seguita*. È spenta finché non scegli una cartella.

- Ogni file di playlist che sta direttamente nella cartella diventa una Playlist da file, e quando il file cambia la sua playlist si aggiorna come con *Aggiorna da file*, con lo stesso *Annulla l'ultimo aggiornamento*. Una sync che parte da quella playlist prende le modifiche alla corsa successiva.
- **Niente si svuota da solo.** Un file vuoto, troncato o illeggibile non cambia niente. Uno che non ha nessun brano della playlist, o che ne toglierebbe tanti, aspetta la tua risposta: un avviso apre la stessa pagina che mostra cosa cambierebbe. Lo stesso vale per un file nuovo che si chiama come una playlist che hai già, e per un file la cui playlist nel frattempo è cambiata qui, per mano tua o di una sync.
- **Un file che ha perso solo la fine** può essere una copia interrotta a metà, quindi i brani non vanno via subito: lasciano la playlist quando il file viene riletto uguale, almeno tre minuti dopo (su Android, allo sguardo successivo). Un brano tolto dal mezzo, spostato o aggiunto vale già alla prima lettura. Se hai fretta, usa *Aggiorna da file*.
- Un file viene letto solo quando è fermo da qualche secondo. Un file che non c'è più viene detto una volta, e la sua playlist resta. Una playlist che elimini non torna quando il suo file cambia.
- La cartella viene solo letta, mai scritta. Restano fuori le cartelle al suo interno, i collegamenti, gli zip, i file nascosti, le copie `.sync-conflict-` di Syncthing, quelli oltre 16 MB, le liste che scrive Trackhop stesso e le librerie con più playlist: quelle si importano a mano. Si seguono fino a 500 file.

Un lettore che esporta da solo le sue playlist, come MusicBee (anche in Wine), può scriverle direttamente nella cartella come file `.m3u8`: si leggono anche i percorsi di Windows, e un file riscritto senza modifiche non fa niente. Esporta le playlist tutte in una cartella, non in cartelle al suo interno.

Dove: su **Android** scegli la cartella con il selettore di sistema, e viene guardata prima di ogni sync programmata e quando apri *Playlist da file*. Su **Desktop** e **Docker** è una cartella di quel computer, guardata ogni minuto; con Docker prima va montata, basta in sola lettura (`-v /srv/playlists:/playlists:ro`), poi scrivi `/playlists` nella pagina. Con il **Flatpak** apri prima la cartella a Trackhop, in sola lettura, e riavvialo: `flatpak override --user --filesystem=/percorso/della/cartella:ro io.github.xlollx.Trackhop`. Su un server condiviso da più persone ognuno può seguire solo la cartella con il proprio nome utente nel posto scelto dall'amministratore (`TRACKHOP_FOLDERS_BASE=/playlists`: `/playlists/anna`); senza quel posto, solo l'amministratore segue cartelle. L'app per **iPhone** non può farlo: iOS non lascia che un'app guardi da sola una tua cartella. Lì usa *Aggiorna da file*, oppure una cartella seguita sul tuo server o computer.

[Primi passi](iniziare) · [Risolvere i problemi](risoluzione-problemi) · [Tutte le pagine della guida](./)
