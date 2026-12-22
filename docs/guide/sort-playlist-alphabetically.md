---
title: Sort a playlist alphabetically, by artist or by date added
description: Put a playlist in A to Z order by song title or artist, oldest or newest first, or shuffle it. With the app on Spotify, YouTube Music, Apple Music and more, or from a playlist file in your browser. Free and open source.
i18n: sort-alpha
---

# Sort a playlist alphabetically

A playlist keeps the order its songs were added in. To have it A to Z by title, A to Z by artist,
oldest or newest first, or in a random order, Trackhop does it two ways: in the app, on the service
the playlist lives on, or from a playlist file in your browser. Either way the original playlist is
left as it is.

## How do I sort a playlist on Spotify, YouTube Music or Apple Music?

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
