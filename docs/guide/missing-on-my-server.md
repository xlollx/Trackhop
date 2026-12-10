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

The songs your syncs to your server could not find on their last runs, **each song once**, even
when several syncs or services want it: artist, title, album, length, and which syncs want it and
since when. Nothing is looked up for the list itself: it is made from what the syncs already did.

- **By album** groups the songs, so you can see that a whole album is missing.
- **Tick** a song once you got it: it leaves the list (**Show ticked ones too (N)** brings the ticked ones
  back into view). A song your next sync finds leaves the list by itself.
- **Export the list** as CSV, **Simple CSV** (`artist,title,album,length`, the length in seconds, one row per song), M3U, plain "Artist - Title" text or JSON.
- **List for Lidarr**: the list in the shape of Lidarr's *Custom List*. On Docker and Desktop,
  Lidarr can read it straight from the server with a key of its own that opens only this list.

Trackhop downloads and buys nothing: what you do with the list is up to you.

## Save the list to a folder, by itself

On [Desktop](desktop) and [Docker](docker), **Tools › Missing on my server › Also save to a folder**
keeps the list up to date in a folder of the server, so Lidarr, a downloader or an importer finds it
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
- In the app, **Tools › Missing on my server › Save to a folder** does the same without a Trackhop server:
  pick a folder with Android's picker (a folder on the phone, Syncthing, Nextcloud, an SMB share) and the
  files are rewritten after every sync. If the app loses access to the folder, it tells you in a
  notification; syncs are never affected.

- With **Coordinate with my server** on ([Docker](docker#api) address and API token in the app's Settings), the app's
  folder section also offers **Send to my Trackhop server**. After each sync to a personal server, the app
  sends its own missing list to the server (`POST /api/v1/wanted/import`, up to 5000 tracks and 2 MB). The
  server merges it into its list (the same song is one entry, shown with the origin `app`) and rewrites the
  folder chosen there, so one folder holds what both the server's syncs and the phone's miss. Each send
  replaces the app's previous one, so a song you got leaves the list. If the server can't be reached, the sync
  is not affected: the log has one line.

## Match more of what you have

If your files carry **MusicBrainz tags** (written by MusicBrainz Picard or beets), Trackhop matches
each streaming track to the exact recording on your server, even when its title is written
differently, so fewer songs end up on this list by mistake. **Tools › MusicBrainz tags** lists the
songs on your server without them. More in [Self-hosted playlist sync](self-hosted-playlist-sync).

[All guide pages](./)
