---
title: Songs missing from your Navidrome, Jellyfin, Emby or Plex library, as a list for Lidarr
description: See which songs of your Spotify, Apple Music, TIDAL or YouTube Music playlists your own music server (Navidrome, Jellyfin, Emby, Plex, Lyrion, Mopidy) does not have yet, by album, and export them as CSV, M3U, text or a Lidarr custom list. Free, in the Trackhop app, Desktop and Docker.
---

# Missing on my server: what your library still lacks

You sync your Spotify, Apple Music or TIDAL playlists to your own [Navidrome, Jellyfin or
Plex](spotify-to-navidrome-jellyfin), and some songs aren't found: you simply don't have them yet.
**Missing on my server** gathers them into one list, so you know what to look for.

## Where it is

- In the app: **Tools › Missing on my server**.
- On [Desktop](desktop) and [Docker](docker): **Tools › Missing on my server** on the web page,
  the [API](docker#api) (`GET /api/v1/wanted`), the [command line](cli) (`trackhop wanted`) and the
  MCP tool `list_missing_on_server`.

It works for syncs towards Navidrome and other Subsonic servers, Jellyfin, Emby, Plex,
[Lyrion](lyrion) and [Mopidy](mopidy).

## What the list shows

First how many songs there are to get and how many you got, then the songs your syncs to your server could not
find on their last runs, grouped under the sync that misses them. **Each song is there once**, also when several
syncs want it: it says so. Nothing is looked up for the list itself: it is made from what the syncs already did.

A sync that is **turned off** asks for nothing: its songs leave the list, the saved files and Lidarr's list, and
are back, ticks included, when you turn it on again.

- **By album** groups the songs by album instead, so you can see that a whole album is missing.
- **Tick** a song once you got it, or a whole group with **Select all**: it moves from **To get** to **Got**, where a
  tap puts it back. A song your next sync finds leaves the list by itself.
- **Complete** is in the bar at the bottom once you ticked something: your server
  (Navidrome and the other Subsonic servers, Jellyfin, Emby or Plex) reads its files again, and then the syncs that
  missed those songs run. Most servers take this only from an administrator's account; Trackhop says so, and
  you start the scan there.
- The **cart** next to a song, or an album, opens a search for it on Bandcamp or Qobuz.
- **Export** saves the list as CSV, **Simple CSV** (`artist,title,album,length`, the length in seconds, one row per song), M3U, plain "Artist - Title" text or JSON.
- **List for Lidarr**: the list in the shape of Lidarr's *Custom List*. On Docker and Desktop,
  Lidarr can read it straight from the server with a key of its own that opens only this list.

Trackhop downloads and buys nothing: what you do with the list is up to you.

**Where the list goes**, the row above the songs, says whether the list is also saved or sent by itself, when that
was last done, or what is wrong. It opens a page with all of it: the folder and Lidarr below, and in the app also
the folder on the phone.

## Save the list to a folder, by itself

On [Desktop](desktop) and [Docker](docker), **Tools › Missing on my server › Where the list
goes › Also save to a folder** keeps the list up to date in a folder of the server, so Lidarr, a downloader or an importer finds it
there without you downloading it by hand. Choose the folder, the formats (CSV, Simple CSV, M3U, text, JSON, Lidarr
list) and, if you like, **one file per sync** too. The files are rewritten after every sync that
changes the list, when you tick a song, and when Trackhop starts, always whole (written beside, then
renamed), and only when their content changed.

- Fixed names: `trackhop-missing.csv`, `trackhop-missing-simple.csv`, `.m3u`, `.txt`, `.json` and `trackhop-missing-lidarr.json`; with
  one file per sync, `trackhop-missing-sync-NAME.csv` and so on.
- Trackhop **never overwrites a file it did not make**: if the folder already has one with such a name, it
  is left alone and the page says so. A file Trackhop made for a format you switch off is removed.
- On a computer (Desktop), any local folder works: it is created if missing, and must be writable.
  On a server shared by several people, it is for those allowed to use *Folders on the server* (Users page).
- With Docker, first choice: click **Use Trackhop's data folder**. The files go to `lists/` inside the data
  folder you already mount (for example `./trackhop-data/lists` on the host). Nothing to add.
- Second choice, a folder of your own: mount a volume for it under the trackhop service in
  `docker-compose.yml`, then run `docker compose up -d`:

  ```yaml
  volumes:
    - ./trackhop-data:/data
    - /srv/music-lists:/lists   # the folder Lidarr or your importer reads
  ```

  and write `/lists` in the folder field (Trackhop says so if the folder is not mounted). The same setting is `wantedFolder`, `wantedFolderFormats` and
  `wantedFolderPerSync` in the [API](docker#api) (`PATCH /api/v1/settings`), `trackhop settings set` and the
  MCP tool `change_setting`.
- In the app, **Tools › Missing on my server › Where the list goes › Also save to a folder** does the same without a Trackhop server:
  pick a folder with Android's picker (a folder on the phone, Syncthing, Nextcloud, an SMB share) and the
  files are rewritten after every sync. If the app loses access to the folder, it tells you in a
  notification; syncs are never affected.

- With **Coordinate with my server** on ([Docker](docker#api) address and API token in the app's Settings), the same
  page of the app also offers **Send after every sync**. After each sync to a personal server, the app
  sends its own missing list to the server (`POST /api/v1/wanted/import`, up to 5000 tracks and 2 MB). The
  server merges it into its list (the same song is one entry, shown with the origin `app`) and rewrites the
  folder chosen there, so one folder holds what both the server's syncs and the phone's miss. Each send
  replaces the app's previous one, so a song you got leaves the list. If the server can't be reached, the sync
  is not affected: the log has one line.

## Send the missing songs to your own Lidarr (preview)

This is new: please check the result in Lidarr and [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

On [Desktop](desktop) and [Docker](docker) (never in the app), **Tools › Missing on my server › Where the
list goes › Lidarr** can tell your own [Lidarr](https://lidarr.audio/) to look for the missing songs, without taking
whole discographies. It is **off until you connect it**: save Lidarr's address (`http://lidarr:8686`)
and API key, then press **Save and test the connection**.

- **Only what the songs need.** Each song is looked up on MusicBrainz (about one a second; the
  answers are kept) and Lidarr is told to look for the single that holds it, else its album. An artist
  Lidarr does not have is added with **none of its albums**; an artist it has is left exactly as it
  is. Only the album or single of the song is monitored and searched, once.
- **Look first.** **Show what would be sent** lists, for each song, the artist and the album or single it would send,
  and changes nothing (Lidarr is not asked). **Send** does it and says what was monitored and searched,
  what was monitored already, and what was not found or failed. A song already sent is not sent again
  (tick **Search again** to send it again).
- **Lidarr does the rest.** Trackhop only passes the request on to your own Lidarr; what it does next is set up in Lidarr.
- **Singles.** Lidarr's default *Standard* metadata profile leaves out Singles and EPs, so a song whose
  single Lidarr does not have is sent as its album. To get the single itself, choose a metadata profile
  that allows them. The quality profile, the metadata profile and the root folder are optional: left
  empty, Lidarr's first is used.
- **Automatic.** **Send automatically after each sync that adds new missing songs** sends, in the
  background, only the songs a sync has just added to the list; the ones already missing are sent with the
  button.
- **Your key stays yours.** It is kept on the server with your other sign-ins, never shown again, and only
  sent to the address it was saved with (change the address and enter the key again). A redirect is not
  followed either: if Lidarr's address redirects (say from http to https), Trackhop says where it leads and
  you save that address.

The same from the [API](docker#api) (`POST /api/v1/wanted/lidarr/send` and `/test`; the settings
`lidarrUrl`, `lidarrApiKey`, `lidarrQualityProfile`, `lidarrMetadataProfile`, `lidarrRootFolder` and
`lidarrAutoSend` in `PATCH /api/v1/settings`), the [command line](cli) (`trackhop wanted lidarr-send
--dry-run`) and the MCP tool `send_missing_to_lidarr`.

## Match more of what you have

If your files carry **MusicBrainz tags** (written by MusicBrainz Picard or beets), Trackhop matches
each streaming track to the exact recording on your server, even when its title is written
differently, so fewer songs end up on this list by mistake. **Tools › MusicBrainz tags** lists the
songs on your server without them. More in [Self-hosted playlist sync](self-hosted-playlist-sync).

[All guide pages](./)
