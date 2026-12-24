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
- Spesso M3U, PLS e testo hanno solo un nome per brano. "Artista - Titolo" si legge com'è scritto; se il tuo file è fatto in un altro modo, scegli in *Nomi dei brani nei file* (menu ⋮) o scrivi un tuo schema: la sintassi, con gli esempi, è nella [guida in inglese](export-playlist-csv#and-back-in).

[Primi passi](iniziare) · [Risolvere i problemi](risoluzione-problemi) · [Tutte le pagine della guida](./)
