---
title: Transfer TIDAL playlists to Spotify
description: Move TIDAL playlists, liked tracks, saved albums and followed artists to Spotify for free, and keep them in sync. No track limit. Open source, on Android, Windows, macOS, Linux and Docker.
faq: transfer
i18n: tidal-to-spotify
---

# Transfer TIDAL playlists to Spotify

Trackhop moves your TIDAL playlists, liked tracks, saved albums and followed artists to Spotify, and can
then **keep them in sync**. It is free and open source, with no Trackhop account and no track limit.

## What you need

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) on Android 8.0 or newer (also on
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), or [Trackhop Desktop](desktop) /
  the [Docker server](docker).
- Your TIDAL account and a Spotify account. A free one is enough in the Android app: from GitHub or
  F-Droid as it is, from Google Play or AppGallery with the free [Trackhop Bridge](google-play-version) added.
  Otherwise you need a Spotify key of your own, which Spotify gives only to Premium accounts.
- A free TIDAL developer key: the app opens the right page and shows each step.

## Step by step

1. **Connect TIDAL** (*Accounts → Add connector → TIDAL*); the app shows each step.
2. **Connect Spotify**.
3. *Syncs → New sync*: source *TIDAL* and a playlist, target *Spotify* and *Create a new playlist*. For your liked songs, choose
   *Liked songs* on both sides; saved albums and followed artists have a sync each.
4. Open the **preview** and run. For what Spotify does not carry, tap the status on the sync's card, such as
   *Not found: 3*; on Desktop and Docker the card has a *Review* link.

**Many playlists at once**: in the Android app, *Tools → Transfer many playlists*. On Desktop and Docker, open TIDAL in *Playlists*,
tick the playlists, choose Spotify in *Copy the ticked playlists to*, tick *Keep them in sync (daily)* if you want it to go on, and
press *Copy*: the copy starts at once, without a preview.

## Good to know

- With a Spotify key of your own, songs are searched by ISRC, the code of the recording, which TIDAL
  gives: the same recording is found if Spotify has it. The sign-in without a key can't search by that code,
  so title, artist and length decide.
- The other way round: [Spotify to TIDAL](spotify-to-tidal).

[Keep playlists in sync](sync-playlists) · [All guide pages](./)

{% include related-transfers.html %}
