---
title: "Merge, split or shuffle playlists on your service"
description: "Make one playlist out of several, once or kept up to date by itself, split one by artist or album, sort or shuffle it, on Spotify, YouTube Music, Apple Music and more. Free, open source."
---

# Merge, split and tidy your playlists

Besides syncing, Trackhop's **Tools** tidy the playlists you already have, on the service they
live on.

## Merge, split, sort, shuffle

*Tools → New playlist from…*: pick one or more playlists and make a new one from them: **merged**
(optionally keeping one copy of each song), **sorted** (by artist, title, album, year, date added or
length, or reversed, with a second key for ties), **grouped** (each artist's or album's songs
together) or **shuffled**. **Split** asks one thing at a time: by **artist**, by **album** or by
**songs you pick**, into named parts (the rest in one more part, or left where it is), or **equal
parts** of N songs each; a line under it says what it will create. **Preview** shows the playlists
before and after without making anything. The originals are not touched.

## Merge playlists every week, by itself

Release Radar, Discover Weekly and the daily mixes are new every week or every day. If you put them
together by hand each time, let Trackhop do it: when you **merge**, tick **Keep it up to date** and
choose how often. (Since version 2.6.0; on the phone in *Tools → New playlist from…*, on
[Desktop](desktop) and [Docker](docker) on a playlist's page, *New playlist from this one*.)

- **Only the songs they have now**: the new playlist always holds what those playlists hold at that
  moment, each song once. Songs that left them leave it too, and so do songs you added to it by hand.
- **Keep every song**: new songs go at the end and nothing is ever removed.

Every day is a good choice even for weekly lists: on a day when nothing is new, nothing is written.
When one of the playlists cannot be read, or comes empty all of a sudden, nothing is removed.

What this makes are two ordinary things you can change later: a **sync**, for how often it runs, and a
**playlist by rules** in *Tools → Playlists by rules*, for which playlists go in. There you can also
leave out the songs of another playlist, or some artists.

Spotify's official connection cannot read the playlists Spotify makes for you:
[Save Discover Weekly](save-discover-weekly) says which one can.

## Remove duplicates

*Tools → Remove duplicates* finds the songs that appear twice in a playlist (the same
track, the same ISRC, or the same title and artists), while a live or remixed version stays a song of
its own, and removes the extra copies after you check the list. Step by step:
[Remove duplicate songs from a Spotify playlist](remove-duplicates-spotify).

Only have a playlist file? [Find and remove duplicates](/duplicates) does it in your browser, and
[Compare two playlists](/compare) shows what is missing where between two files.

## Manage playlists and library

*Tools → Manage playlists and library* lists your playlists on the service: rename or delete them,
make them public or private where the service allows it, remove tracks, or export them. Above the
playlists are your **saved albums**, **followed artists** and **podcasts**: tap one to search it and
remove items, or export it from its menu. On YouTube Music, following an artist means subscribing to
their channel, so removing an artist unsubscribes you from it. Removing many items carries on if you
leave the screen: a progress bar shows how far it is, and the app tells you when it is done.

## And more

- *Repeats across playlists*: the songs that sit in several playlists, and liked songs in none.
- *Unplayable tracks*: the greyed-out ones, with a [playable version to swap in](unplayable-tracks).

[Getting started](getting-started) · [All guide pages](./)
