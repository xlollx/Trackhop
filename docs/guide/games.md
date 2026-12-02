---
bridge: false
title: Game songs to a playlist (osu!, Beat Saber)
description: Turn the songs of your osu! favourites and most played, or of your Beat Saber plays on ScoreSaber and BeatLeader, into a playlist on Spotify, YouTube Music, Apple Music, TIDAL, Deezer or your own server, with Trackhop. Official or public APIs, nothing downloaded.
---

# Games: osu! and Beat Saber (experimental)

The **Games** category of *Which service?* reads the songs of a game as a **source**: pick the
game, pick a list, and sync it to a playlist on any service Trackhop writes to. Games are read
only, never a destination, and **nothing from the game is downloaded**: no beatmap, no map, no audio.
Just the artist and title, matched on your service like any other song (game data has no ISRC, so
matching goes by title and artist).

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker).
Both are marked **experimental**: written on the documented APIs and tested against stand-ins, not yet on many real accounts.

## osu!

Official API v2. Each person uses their **own OAuth application**, as with Spotify's own key:

1. On osu! open *Settings → OAuth* and create a new application (any name; the callback address
   is not used). Copy its **Client ID** and **Client secret**.
2. In Trackhop add **osu!** under *Games*. Enter your osu! username (or user id), and in the
   second field the Client ID and the secret as `id:secret`.

Trackhop asks only for the `public` scope (the client credentials flow): it never signs in as you
and reads only what is public on your profile. Lists:

- **Favourite beatmaps**: the beatmapsets you favourited.
- **Most played**: your most played beatmaps, one song per beatmapset.
- **Featured Artists**: osu!'s licensed Featured Artists beatmapsets, most played first (the first
  250). This list uses the same filter the osu! website's search uses; it is not part of the
  published API reference, so if osu! changes it the list can come back empty.

Titles are cleaned at the source: **"(TV Size)", "[Cut Ver.]", "(Nightcore Mix)", "-TV Size-"** and
similar game labels are dropped, and "A feat. B" or "A vs. B" become separate artists. osu! allows
60 requests a minute; Trackhop spaces its calls a second apart.

## Beat Saber

Read from the public APIs of **ScoreSaber** and **BeatLeader**: no account, no key.

1. Add **Beat Saber** under *Games*.
2. Paste your profile link on either site, or the player id (the long number in the link).

Lists: **top plays** and **latest plays**, from each site. A map played on several difficulties is
one song. The song's author is the artist; a custom map with no author has none, and the matcher
goes by title. Only titles are read: Trackhop does not download maps and does not make `.bplist`
files, which would fetch maps with their audio.

## Not (yet) done

- **Clone Hero and YARG setlists**: a Clone Hero setlist is a binary file of hashes of the chart
  files, which needs a scan of your local charts; not part of this release.
- A link to the map on **BeatSaver**: ScoreSaber only gives the map's hash.
- Fortnite Festival, game radios and soundtracks: planned separately.

See also: [Sync playlists](sync-playlists).

[Back to the guide](./)
