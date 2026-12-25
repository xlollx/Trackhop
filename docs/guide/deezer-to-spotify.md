---
title: Transfer Deezer playlists to Spotify
description: Move Deezer playlists and favourite tracks to Spotify for free, and keep them in sync. Open source, on Android, Windows, macOS, Linux and Docker.
i18n: deezer-spotify
faq: transfer
---

# Transfer Deezer playlists to Spotify

Trackhop copies your Deezer playlists and favourite tracks to Spotify and can **keep them in sync**.
Free and open source, no Trackhop account, no limit on the number of tracks.

## What you need

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) on Android 8.0 or newer (also on
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), or [Trackhop Desktop](desktop) /
  the [Docker server](docker).
- Your Deezer account and a Spotify account. A free one is enough in the Android app: from GitHub or
  F-Droid as it is, from Google Play or AppGallery with the free [Trackhop Bridge](google-play-version) added.
  Otherwise you need a Spotify key of your own, which Spotify gives only to Premium accounts.

## Step by step

1. **Connect Deezer** (*Accounts → Add connector → Deezer*) and sign in on Deezer's page. Trackhop has no Deezer app of its own, so the official Deezer sign-in is not offered to new users (*Why is there no Deezer?* in the app explains); this one is in the GitHub, F-Droid, Desktop and Docker versions, and in the store versions with the [Trackhop Bridge](google-play-version).
2. **Connect Spotify**.
3. *Syncs → New sync*: source *Deezer* and a playlist, target *Spotify* and *Create a new playlist*. For your
   liked songs, choose *Liked songs* on both sides. Saved albums and followed artists come only through Deezer's
   official API (see below), not with this sign-in.
4. Open the **preview** and run. For what Spotify does not carry, tap the status on the sync's card, such as
   *Not found: 3*; on Desktop and Docker the card has a *Review* link.

**Many playlists at once**: in the Android app, *Tools → Transfer many playlists*. On Desktop and Docker, open Deezer in *Playlists*,
tick the playlists, choose Spotify in *Copy the ticked playlists to*, tick *Keep them in sync (daily)* if you want it to go on, and
press *Copy*: the copy starts at once, without a preview.

## Good to know

- On a Deezer Family plan, pick the profile whose playlists you want (the app asks after the
  sign-in; *Accounts → ⋮ → Deezer profile* later).
- Through Deezer's official API (only for those who already have an app id: Trackhop has none of its own and Deezer no longer
  creates new ones), playlists carry no ISRC code, so tracks are matched by title,
  artist, album and duration; the quick sign-in reads the ISRC too. A doubtful match may be
  added, and is then listed in the review for you to check.
- A public Deezer playlist can be synced from its link alone, without signing in to Deezer.
- The same works towards YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin and
  Plex.

[Getting started](getting-started) · [Troubleshooting](troubleshooting) · [All guide pages](./)

{% include related-transfers.html %}
