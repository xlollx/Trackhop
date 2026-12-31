---
title: Trackhop guide
description: How to use Trackhop, the free playlist sync app for Android, Windows, macOS, Linux and Docker, step by step, with a search across every guide page.
---

# Trackhop guide

Practical notes for people using Trackhop and for whoever maintains it. The full technical
description (architecture, matching, services and their limits) stays in the
[README](https://github.com/xlollx/Trackhop#readme); this guide is the "how do I…" side.

{% include guide-search.html %}

**Using the app**
- [Getting started](getting-started): install, connect a service, the first sync.
- [Which Trackhop?](versions): the GitHub/F-Droid and store builds, connector plugins, the community.
- [Spotify and more on the Google Play version](google-play-version): the quick sign-ins in three steps, or the GitHub version with everything inside.
- [Shared links](shared-links): a friend's Spotify link into your YouTube Music, Navidrome or Jellyfin playlist.
- [SoundCloud](soundcloud): a public SoundCloud set or likes page as the source of a sync, no account needed, or your own account.
- [iBroadcast](ibroadcast): read and write your iBroadcast playlists through its official API, with your own free app (preview).
- [NetEase Cloud Music and QQ Music](netease-qq-music): a public 网易云音乐 or QQ音乐 playlist as the source of a sync, from its link, no Chinese account needed ([中文](netease-qq-music-zh)).
- [JioSaavn](jiosaavn): a public JioSaavn playlist, album or song as the source of a sync, from its link, no account needed.
- [Tunefind](tunefind): the songs of a TV episode, season, film or game from its Tunefind link, plus your favourites and new songs of titles you follow.
- [Gaana](gaana): your Gaana playlists and favourite songs with a quick sign-in (experimental), or a public Gaana playlist as the source of a sync, from its link.
- [KKBOX](kkbox): a public KKBOX playlist or chart as the source of a sync, from its link, with your own free Open API key (catalogue only).
- [Yandex Music](yandex-music): your playlists and liked songs as the source of a sync, read only, with a token of your own (experimental and unofficial, not yet tried by us on a real account).
- [Favourites, labels and tags](organise-syncs): star, colour, tag and arrange your syncs; card sizes, tiles, tablets.
- [Notifications on Telegram, ntfy, Discord and more](notification-channels): a message when a sync changes something or fails.
- [Music in your Telegram chat](notification-channels#music-in-your-telegram-chat): write a song in your own chat and it goes to your playlist; new songs of your playlists are written there.
- [YouTube Music on Echo devices](youtube-music-on-alexa): why Alexa can't play it, the same playlist on Spotify or Amazon Music with Trackhop, or Bluetooth ([Italiano](youtube-music-su-alexa)).
- [Troubleshooting](troubleshooting): the errors people actually meet, and what to do about each.
- [YouTube Music with your own Google key](youtube-google-key): the free key for the official YouTube route, every click, and every Google error fixed.
- [Is it safe?](security): every download checked on VirusTotal, the files' SHA-256 and how Trackhop is built.
- [Reporting a problem](reporting-a-problem): the diagnostic report, and what makes a report useful.
- [Help add a service from your country](help-add-a-service): VK Music, NetEase, Pandora and other services the developer cannot sign in to; how to record the website safely and what to send ([Русский](help-add-a-service-ru), [中文](help-add-a-service-zh)).
- [Cards](cards): "how compatible are we?" between two playlists, and the playlist poster with a QR code.
- [Where is this song?](where-is-this-song): in which of your playlists a song is, on every service, and how to add it or take it out.
- [Keep an eye on a playlist](watch-a-playlist): what came and what went in a friend's playlist, once a day.
- [Playlists that make themselves](playlists-that-make-themselves): Discover Weekly without what you already have, several playlists in one, and more.
- [Playlists by rules](playlists-by-rules): lists put together or taken away from each other, by artist, year, genre and date added.
- [Playlist time machine](playlist-time-machine): how a playlist was at earlier dates, and the way back.
- [How to undo a sync](undo-a-sync): put back the songs it removed, or the whole playlist as it was.
- [Unplayable tracks](unplayable-tracks): the greyed-out tracks in your playlists, and how Trackhop replaces them.
- [AI-made songs](ai-made-songs): how many of your songs are by artists on a public list of AI-made music, and what you can do with them.
- [How much of my music is there?](how-much-of-my-music): before you change service, how many of your songs the other one has and which are missing.
- [Add the song that is playing](add-playing-song): from a quick settings tile, the page or a script, into a playlist of any service.
- [After tidying your files](moved-files): your own server's playlists and favourites lost songs because you renamed, moved or converted the files? Put them back.
- [Songs swapped or gone](swapped-songs): Trackhop tells you when a service puts another version in the place of your song, and can put yours back.
- [Trackhop Desktop (Windows, macOS, Linux)](desktop): the engine as a program on your computer, no Docker needed.
- [Trackhop on a server (Docker)](docker). Scheduled syncs on a home server or a NAS, with a web page.
{% if site.data.iphone_alpha.show %}- [Try the Trackhop alpha on iPhone](iphone-alpha): how to install it from a computer, or with SideStore ([Italiano](alpha-su-iphone)). [Download](/ios/).
{% endif %}- [Trackhop on iPhone and iPad](iphone): no App Store app; your own Trackhop server on the home screen, like an app ([Italiano](trackhop-su-iphone)).
- [An old Android phone as your music sync server](android-phone-server): left at home on a charger, it syncs for your iPhone, with no computer or NAS ([Italiano](vecchio-telefono-android-server)).
- [The trackhop command](cli): run syncs, read their results, add and remove tracks from a terminal or a script, with Desktop or Docker.
- [Recipes: scripts for common jobs](api-recipes): ready-to-copy bash and PowerShell for the API and the command (run every sync, star ratings on many syncs, saved matches, the Wanted list for Lidarr, backups).

**Tools on this site, nothing to install**
- [Hopback, any time](../hopback): top artists, songs and hours, year by year, from the data export of Spotify, Apple Music or YouTube Music. The file is read in your browser and is not uploaded ([Italiano](../it/hopback)).
- [Convert a playlist file](../convert): CSV, M3U, PLS, XSPF, JSPF, WPL/ZPL, JSON, an Apple Music/iTunes library, a rekordbox collection or a plain list into another format, in your browser ([Italiano](../it/convert)).
- [A link for every service](../link): paste a song or album link from Apple Music, Deezer or Spotify and open the same song on the service you use. The lookup runs in your browser and nothing is stored ([Italiano](../it/link)).
- [Reorder a playlist](../reorder): a playlist file sorted A to Z by title or artist, oldest or newest first, or shuffled, and saved in the same formats. Read in your browser, not uploaded.
- [Text to playlist](../text-to-playlist): paste "Artist - Title" lines, check how each was read, and download a playlist file (CSV, M3U, XSPF and more).
- [Merge playlists](../merge): several playlist files in one, in order, without the songs that are in it twice; you see what was left out.
- [Playlist stats](../stats): the playing time, the artists in it most, the years and decades, the longest and shortest songs, and a card to share, from a playlist file.
- [A Lidarr list from a file](../lidarr-list): the artists of a playlist file, or of its albums, as the JSON list Lidarr's Custom List reads, with MusicBrainz ids looked up from your browser.

**On your computer or server**
- [Playlist sync for Windows](playlist-sync-windows), [for Mac](playlist-sync-mac), [for Linux](playlist-sync-linux): the desktop app, how to install it and what it does.
- [Self-hosted playlist sync](self-hosted-playlist-sync): your Navidrome, Jellyfin or Plex in step with your streaming service.
- [Lyrion Music Server](lyrion) (the former Logitech Media Server) and [Mopidy](mopidy): their playlists as a source and a destination (preview).
- [Kodi](kodi): its saved music playlists and rated songs as a source, liked songs and playlist files as a destination (preview).
- [Games: osu! and Beat Saber](games): the songs you play, as a playlist on any service, and any playlist as a Beat Saber .bplist or an osu! collection (preview).
- [1001 Albums Generator](albums-1001): the albums your project has given you so far, as a source (preview).
- [Maloja](maloja) and [Libre.fm](libre-fm): your scrobbles and loved tracks as a source (preview); Libre.fm can also receive loved tracks.
- [Missing on my server](missing-on-my-server): the songs your library still lacks, by album, as a list for Lidarr.
- [ListenBrainz Weekly Exploration on your server](listenbrainz-weekly-exploration-jellyfin): ListenBrainz's weekly recommendations as playlists on Jellyfin, Navidrome or Plex, and the songs you don't have yet.
- [AudioMuse-AI playlists to Spotify](audiomuse-ai-playlists-spotify): the playlists AudioMuse-AI makes on your server, copied to Spotify, YouTube Music and more.
- [Use Trackhop from AI agents](ai-agents): Muse, Grok, Claude Duet or ChatGPT Dots sign in to your Trackhop server or Desktop and run syncs or edit playlists on your word, with only what you allow ([Muse](meta-muse), [Grok](grok), [Claude Duet](claude-duet), [ChatGPT Dots](chatgpt-dots)).
- [On a NAS or home server](playlist-sync-nas): Docker on Synology, Unraid, TrueNAS or a Raspberry Pi; one click on Umbrel, Unraid, CapRover or Dokploy.

**Step by step**
- [Sync Spotify playlists to YouTube Music](spotify-to-youtube-music), and keep them in sync.
- [Transfer Apple Music playlists to Spotify](apple-music-to-spotify), no Mac or iPhone needed.
- [Transfer Spotify playlists and liked songs to TIDAL](spotify-to-tidal), saved albums and followed artists too.
- [Transfer Spotify playlists to Apple Music](spotify-to-apple-music), and keep adding new songs.
- [Transfer YouTube Music playlists to Spotify](youtube-music-to-spotify), on the phone or a computer.
- [Transfer Deezer playlists to Spotify](deezer-to-spotify), favourites included.
- [Transfer Amazon Music playlists to Spotify](amazon-music-to-spotify), or the other way round.
- [Transfer TIDAL playlists to Spotify](tidal-to-spotify), liked tracks, albums and artists too.
- [Transfer Spotify playlists to Deezer](spotify-to-deezer).
- [Spotify to Amazon Music](spotify-to-amazon-music): playlists, and liked songs, albums and artists into their own places.
- [Apple Music to YouTube Music, and back](apple-music-to-youtube-music).
- [A YouTube playlist to Spotify](youtube-to-spotify): music videos read as songs.
- [Spotify and Qobuz, both ways](spotify-qobuz).
- [Deezer to YouTube Music](deezer-to-youtube-music).
- [Amazon Music to Apple Music](amazon-music-to-apple-music).
- [SoundCloud likes and sets to Spotify](soundcloud-to-spotify).
- [TIDAL to Apple Music](tidal-to-apple-music).
- [Keep playlists in sync](sync-playlists) between any two services, on a schedule.
- [Two-way playlist sync](two-way-sync): changes on either side reach the other, removals too if you want.
- [Free playlist sync](free-playlist-sync): no paid plan, no track limit, no account.
- [Transfer liked songs](transfer-liked-songs), favourites and saved albums.
- [Merge playlists and remove duplicates](merge-playlists-remove-duplicates): once, or [again every week by itself](merge-playlists-remove-duplicates#merge-playlists-every-week-by-itself).
- [Spotify playlists on Navidrome, Jellyfin or Plex](spotify-to-navidrome-jellyfin), made from the files you already have.
- [Export a playlist to CSV or M3U](export-playlist-csv), and back up all of them.
- [Your Shazams in a playlist](shazam): every song you Shazam, on any service.
- [Web plugins](web-plugins): songs by year, country or genre, film music, song contests and covers as playlists to sync · [Italiano](plugin-web). [Write your own](write-a-plugin): three small files · [Italiano](scrivere-un-plugin).
- [Songs from a radio, in a playlist](radio): what a station plays in the hours you choose, on any service.

**Even with just one service**
- [Save Discover Weekly, Release Radar and daylist](save-discover-weekly) before Spotify replaces them, every week.
- [Back up all your playlists automatically](backup-spotify-playlists), on Spotify, Apple Music, YouTube Music and more.
- [Remove duplicate songs](remove-duplicates-spotify) from a playlist, on any service.
- [Sort a playlist alphabetically](sort-playlist-alphabetically), by artist, by date added or shuffled, in the app or from a file.
- [Turn a text list into a playlist](text-list-to-playlist): "Artist - Title" lines to a playlist file, or to a playlist on any service.
- [Turn a chat into a playlist](chat-to-playlist): the audio files, links and names of an exported Telegram or WhatsApp chat.
- In your browser, from files: [compare two playlists](/compare), [find and remove duplicates](/duplicates), [merge playlists](/merge), [reorder a playlist](/reorder), [turn a text list into a playlist](/text-to-playlist), [playlist stats](/stats), a [list for Lidarr](/lidarr-list), a ["Listen on any service" button](/button) for your site.
- [Every music service Trackhop works with](/services) · [What's new](/whats-new).
- [Greyed-out or missing songs](fix-greyed-out-songs): why it happens, what to do by hand, and how to swap in versions that play.
- [Hopback, whenever you want](hopback), from any service, with history.
- Hopback in other languages: [Deutsch](hopback-jahresrueckblick) · [Español](hopback-resumen-musical) · [Français](hopback-bilan-musical) · [Italiano](hopback-quando-vuoi) · [Polski](hopback-podsumowanie-roku) · [Português](hopback-retrospectiva-musical) · [Русский](hopback-itogi-goda) · [Türkçe](hopback-yil-ozeti) · [Українська](hopback-pidsumky-roku) · [Bahasa Indonesia](hopback-rekap-musik) · [Tiếng Việt](hopback-tong-ket-nam) · [हिन्दी](hopback-saal-ka-sangeet) · [ไทย](hopback-sarup-pi) · [日本語](hopback-ja) · [한국어](hopback-ko) · [中文](hopback-zh).
- [Without a paid service](without-a-paid-service): new music every week on free YouTube Music, Spotify, Deezer or SoundCloud accounts.

**New in 2.1**
- [Several playlists, one invite](shared-playlists#several-playlists-one-invite): a collection of shared playlists; whoever follows takes them all or picks some.
- [Big libraries and playlist files](export-playlist-csv#and-back-in): any size, read a piece at a time, then pick the playlists you want.
- [rekordbox, WPL and ZPL](../convert): a rekordbox collection read, Windows Media Player and Zune playlists read and written, in the app and in your browser.
- [Gaana](gaana): your playlists and favourite songs (experimental), and public playlists from their link.

**New in 2.0**
- [Hopback from what you really play](hopback#from-what-you-really-play): Last.fm, ListenBrainz, your own server and more.
- [Your phone and your Trackhop server](phone-and-server): take turns on each playlist, hand a sync over to the server and bring it back.
- [A playlist shared by a group](shared-playlists): one playlist for friends who each use their own service.
- [New releases from your playlist's artists](new-releases), in a playlist on any service, now or every week.
- [Concerts of the artists in your playlist](concerts): upcoming dates by country, with the ticket links.
- [Setlists of the artists in your playlist](setlists): what they played live, as a playlist on any service.
- [Records and merch of the artists in your playlist](records): CDs, vinyl and cassettes from Discogs, official shops, shop searches.
- [Alerts for the artists you follow](artist-alerts): new releases, concerts near you, new merch and records, in one notification.

**Coming from another service**
- [All of them side by side](compare): Trackhop, Soundiiz, TuneMyMusic, FreeYourMusic and SongShift.
- [A free Soundiiz alternative](soundiiz-alternative): the same moves, kept in sync, no account, no limits.
- [A free TuneMyMusic alternative](tunemymusic-alternative): transfers plus automatic sync, free and open source.
- [A free FreeYourMusic alternative](freeyourmusic-alternative): no paid plan, no track limit.
- [SongShift for Android?](songshift-android): SongShift is iPhone-only; Trackhop does it on Android.
- [Spotify's "Import your music" vs Trackhop](spotify-import-alternative): what the built-in tools do not do.

**In other languages**
- [Polski](przenoszenie-playlist) · [Русский](perenos-pleylistov) · [Türkçe](calma-listesi-aktarma) · [日本語](playlist-transfer-ja) · [한국어](playlist-transfer-ko) · [中文](playlist-transfer-zh)

**Auf Deutsch**
- [Playlists zwischen Spotify, YouTube Music, Apple Music und Deezer übertragen](playlists-uebertragen), kostenlos und synchron.
- [Spotify zu TIDAL](spotify-zu-tidal), [Spotify zu Amazon Music](spotify-zu-amazon-music) und [YouTube Music zu Spotify](youtube-music-zu-spotify), auch Lieblingssongs, Alben und Künstler.
- [Spotify-Playlists in Navidrome, Jellyfin oder Plex](spotify-playlists-navidrome-jellyfin-plex), aus deinen eigenen Dateien.
- [Spotify-Songs ausgegraut oder verschwunden](spotify-songs-ausgegraut): was hilft.

**En français**
- [Transférer des playlists entre Spotify, YouTube Music, Apple Music et Deezer](transferer-playlists), gratuitement et synchronisées.
- [Spotify vers TIDAL](transferer-spotify-tidal), [Spotify vers Amazon Music](transferer-spotify-amazon-music) et [YouTube Music vers Spotify](transferer-youtube-music-spotify), titres likés, albums et artistes compris.
- [Playlists Spotify sur Navidrome, Jellyfin ou Plex](playlists-spotify-sur-navidrome-jellyfin-plex), avec les fichiers que tu as déjà.
- [Titres grisés ou disparus sur Spotify](titres-grises-spotify) : que faire.

**En español**
- [Transferir playlists entre Spotify, YouTube Music, Apple Music y Deezer](transferir-playlists), gratis y sincronizadas.
- [De Spotify a TIDAL](pasar-spotify-a-tidal), [de Spotify a Amazon Music](pasar-spotify-a-amazon-music) y [de YouTube Music a Spotify](pasar-youtube-music-a-spotify), también las canciones que te gustan, los álbumes y los artistas.
- [Playlists de Spotify en Navidrome, Jellyfin o Plex](playlists-de-spotify-en-navidrome-jellyfin-plex), con los archivos que ya tienes.
- [Canciones en gris o desaparecidas en Spotify](canciones-en-gris-spotify): qué hacer.

**Em português**
- [Transferir playlists entre Spotify, YouTube Music, Apple Music e Deezer](transferir-playlist), grátis e sincronizadas.
- [Do Spotify para o TIDAL](transferir-spotify-tidal), [do Spotify para o Amazon Music](transferir-spotify-amazon-music) e [do YouTube Music para o Spotify](transferir-youtube-music-spotify), com músicas curtidas, álbuns e artistas.
- [Playlists do Spotify no Navidrome, Jellyfin ou Plex](playlists-do-spotify-no-navidrome-jellyfin-plex), com os arquivos que você já tem.
- [Músicas indisponíveis ou que sumiram do Spotify](musicas-indisponiveis-spotify): o que fazer.

**In italiano**
- [Trasferire playlist tra Spotify, YouTube Music, Apple Music e Amazon Music](trasferire-playlist), gratis e sincronizzate.
- Alternativa gratuita a [Soundiiz](alternativa-soundiiz) e a [TuneMyMusic](alternativa-tunemymusic): niente account, niente limiti.
- [Da Spotify ad Apple Music](trasferire-playlist-spotify-apple-music) e [da Spotify a YouTube Music](trasferire-playlist-spotify-youtube-music), gratis.
- [Da Spotify a TIDAL](trasferire-playlist-spotify-tidal) e [da Spotify ad Amazon Music](trasferire-playlist-spotify-amazon-music), anche brani preferiti, album e artisti.
- [Le playlist di Spotify su Navidrome, Jellyfin o Plex](playlist-spotify-navidrome-jellyfin-plex), con i file che hai già.
- [Salvare Discover Weekly prima che cambi](salvare-discover-weekly) · [Backup automatico delle playlist](backup-playlist-spotify) · [Rimuovere i brani doppi](rimuovere-duplicati-playlist) · [Sistemare i brani in grigio](brani-non-riproducibili) · [Hopback, quando vuoi](hopback-quando-vuoi) · [Senza abbonamento](senza-abbonamento).
- Sul sito, senza installare niente: [Hopback dai dati che il servizio ti dà](../it/hopback), [convertire un file di playlist](../it/convert) e [un link per ogni servizio](../it/link), per aprire un brano sul servizio che usi tu.

**Maintaining it**
- [Release process](release-process): version, changelogs, what CI does, F-Droid and Obtainium.
- [Amazon Music capture](amazon-music-capture): what to do when Amazon changes its web player again.

[Back to the Trackhop site](../)
