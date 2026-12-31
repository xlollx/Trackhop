---
title: "Sort a Spotify playlist alphabetically, or by date"
description: "Put a playlist in A to Z order by title or artist, oldest or newest first, on Spotify, YouTube Music, Apple Music and more. The original stays as it is."
i18n: sort-alpha
---

# Sort a Spotify playlist alphabetically, or by date

A playlist keeps the order its songs were added in. To have it A to Z by title, A to Z by artist,
oldest or newest first, or in a random order, Trackhop does it three ways: the playlist itself, on the
service it lives on; a new sorted playlist, with the old one left as it is; or a playlist file, in your browser.

## Put the playlist itself in order

From 2.6, in the app and in Desktop and Docker:

1. Open *Playlists* and the playlist, then the **Put in order** button (on Desktop and Docker: *Put in order…* on
   the playlist's page).
2. Choose by title, artist, album, date added, year or tempo, or shuffled. **The other way round** puts Z,
   or the newest, first. You see the first songs of the new order and how many songs have to move.
3. Tap **Put in order**. The page says how it went. Open it again to undo: **Go back to the order of…**
   is at the top.

- **Songs are only moved.** None is taken out and put back, so a run that stops half way leaves every song in
  the playlist. You can start it again, or go back.
- Before the first move Trackhop reads the playlist again and keeps a copy of its order. If the playlist changed
  since the preview, it moves nothing and shows it to you again. At the end it reads it once more and compares.
- **A sync that writes to this playlist** is named first. One that keeps its source's order would put that order back
  at its next run: the page can pause it for you.

| Where | |
|---|---|
| Spotify, TIDAL, YouTube Music, Jellyfin and Emby | Yes. On Jellyfin and Emby not when the playlist holds a song twice. |
| Deezer, iBroadcast | Yes: the new order is sent in one go. |
| YouTube through its official connection | Yes, but each move takes a part of the day's quota. Trackhop says how many are left today, and does not start what would not fit. |
| Subsonic and Navidrome, Synology, SoundCloud | No: there an order can only be changed by writing the playlist again. Make a new sorted playlist instead. |
| Your likes, other people's playlists, playlists over 1,500 songs | No. |

**By tempo** works only where the service gives the tempo with the songs of a playlist: today TIDAL, for the songs that have
it. An order nothing is known for is switched off, and the page says why. Songs without that detail go last.

From a script: `trackhop order` ([command line](cli)) or `/api/v1/services/{service}/playlists/{playlist}/order`
([API](docker#api)).

## Make a new sorted playlist on Spotify, YouTube Music or Apple Music

1. **Connect the service** in Trackhop (*Accounts → Add connector*): Spotify, YouTube Music, Apple
   Music, TIDAL, Deezer and the others.
2. Open *Tools → New playlist from…* and pick the playlist.
3. Choose how to make it: **sorted** (by artist, title, album, year, date added or length, or
   reversed) or **shuffled**.
4. Trackhop makes a **new playlist** in that order. The old one is not touched; delete it afterwards
   if you only want the sorted one.

The same page covers [merging, splitting and removing duplicates](merge-playlists-remove-duplicates).

## No account? Sort a playlist file in your browser

[Reorder a playlist](/reorder) works on a file, with no service and no sign-in:

1. **Get the playlist as a file.** Trackhop exports any playlist from the service
   ([Export a playlist to CSV or M3U](export-playlist-csv)); an Exportify CSV, an M3U or XSPF
   file, an iTunes or Apple Music library and a rekordbox export open too.
2. **Drop the file** on the page.
3. **Pick an order**: title or artist, A to Z or Z to A, oldest or newest first, or shuffled. The
   page lists the songs in the new order, so you see the result before you save anything.
4. **Download** the playlist in the format you want: CSV, M3U, XSPF, JSPF, WPL, ZPL or a plain list.

The file is read on the page. Nothing is uploaded.

## What "A to Z" means here

- Capitals and accents do not count: "Émilie" sits with the E's.
- Numbers sort as numbers: "Track 2" comes before "Track 10".
- Names are sorted as they are written, so "The Beatles" is under T.
- Two songs that tie are put in order by the other field: the same artist, by title; the same title,
  by artist. Songs that tie on both keep the order they had.
- A song with nothing to sort by, no artist for example, goes last, in A to Z and in Z to A.

## Sort by the date songs were added

Oldest or newest first works when the file says when each song was added: an Exportify CSV does, so
do an iTunes or Apple Music library, a rekordbox export and some JSON files. A plain M3U or a CSV from
another tool usually does not: the page then says so and switches those two orders off. Songs with
no date go last.

## Shuffle

**Shuffle** gives a random order, and **Shuffle again** another one. Every possible order is as
likely as any other, and the new file is the playlist in that order, to keep.

## Put the sorted file back on a service

A playlist file can be the **source** of a sync: *Tools → File playlists → Import*, then *Send to a
service* makes it a playlist on any service Trackhop can write to. Step by step in
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in).
