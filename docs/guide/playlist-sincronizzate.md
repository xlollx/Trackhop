---
title: "Tenere le playlist sincronizzate da sole: come funziona"
description: "Come funziona una sync programmata in Trackhop: origine e destinazione, ogni quanto parte, che cosa aggiunge e che cosa toglie, e le coppie più usate."
lang: it
i18n: sync-playlists
---

# Tenere le playlist sincronizzate, in automatico

Copiare una playlist una volta è facile; tenere uguali due copie è la parte noiosa. Una **sync** di Trackhop ricorda una playlist di origine e una di destinazione, e aggiorna la destinazione a mano o a orari fissi: i brani nuovi vengono aggiunti e, con **Rispecchia le rimozioni**, quelli cancellati se ne vanno anche di là.

## Che cosa fa una sync

- **Origine e destinazione**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; anche i brani preferiti e gli album salvati.
- **Quando parte**: ogni ora, ogni 6 ore, ogni giorno, ogni settimana nel giorno che scegli, o in giorni precisi. Sul telefono, su [Trackhop Desktop](desktop) (mentre il computer è acceso) o su un [server Docker](docker) sempre acceso. Una sync creata sul telefono si può [affidare al tuo server](phone-and-server). (Queste tre pagine sono in inglese.)
- **Prudente di suo**: l'anteprima ti fa vedere che cosa cambierebbe prima di scrivere qualcosa; le rimozioni grandi aspettano la tua conferma, a meno che nella sync sia acceso *La sorgente si rinnova da sola*; se non è riuscita a leggere tutto, non toglie niente.
- **Quando l'origine cambia**: aggiungere solo i brani nuovi (la scelta iniziale), **copiare l'ultima versione** (rispecchiando le rimozioni) oppure **tenere ogni brano** (un archivio: non si toglie mai niente e i brani nuovi vanno in fondo). L'archivio è pensato per le playlist che cambiano da sole, come Discover Weekly, Release Radar, una daylist o una classifica: per queste origini le due scelte sono subito lì sotto, e le pagine di Desktop e Docker hanno le stesse tre.
- **Basta un servizio**: origine e destinazione possono essere due playlist dello stesso account (Discover Weekly in una playlist tua, sullo stesso Spotify), e se hai un solo servizio l'app propone idee già pronte.
- **Ordine**: se vuoi, la destinazione mantiene l'ordine dell'origine, su Spotify, TIDAL, YouTube Music, Deezer, Jellyfin e Navidrome (non per un archivio).
- **Bidirezionale**: un interruttore aggiunge la sync inversa, così ciò che aggiungi da una parte arriva anche dall'altra; con **Anche le rimozioni**, ciò che togli da una parte se ne va anche dall'altra. I dettagli: [two-way playlist sync](two-way-sync) (in inglese).
- **In ordine**: metti una stella alle sync preferite, dai un nome ai colori, aggiungi etichette e usale per cercare e filtrare ([come](organise-syncs), in inglese). Le [notifiche](notification-channels) (in inglese) su Telegram, ntfy, Discord e altri ti dicono che cosa ha cambiato una sync.

## Le coppie più usate

- [Da Spotify a YouTube Music](trasferire-playlist-spotify-youtube-music) · [Da YouTube Music a Spotify](trasferire-playlist-youtube-music-spotify)
- [Da Spotify a Apple Music](trasferire-playlist-spotify-apple-music) · [Da Apple Music a Spotify](trasferire-playlist-apple-music-spotify)
- [Da Spotify a TIDAL](trasferire-playlist-spotify-tidal) · [Da Spotify a Amazon Music](trasferire-playlist-spotify-amazon-music)
- [Da Deezer a Spotify](trasferire-playlist-deezer-spotify) · [Da TIDAL a Spotify](trasferire-playlist-tidal-spotify) · [Da Amazon Music a Spotify](trasferire-playlist-amazon-music-spotify)
- [Trasferire i tuoi brani preferiti](trasferire-brani-preferiti)
- [Da Spotify al tuo Navidrome, Jellyfin o Plex](playlist-spotify-navidrome-jellyfin-plex)
- In inglese: [Spotify e Qobuz](spotify-qobuz) · [Apple Music e YouTube Music](apple-music-to-youtube-music)

Quanto costa (niente) e che cosa serve: [trasferire playlist gratis](trasferire-playlist). Qualcosa non va? [Risolvere i problemi](risoluzione-problemi).

[Primi passi](iniziare) · [Tutte le pagine della guida](./)
