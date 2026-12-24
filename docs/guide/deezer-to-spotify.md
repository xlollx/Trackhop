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
3. *Syncs → New sync*: source *Deezer* and a playlist (or *Liked songs*, your favourite tracks), target *Spotify* and
   *create a new playlist*. For many playlists at once: *Tools → Transfer many playlists*.
   That is in the Android app; on Desktop and Docker, open the service in *Playlists*, tick the playlists, choose where to copy them
   and press *Copy*.
4. **Preview**, run, and check the **review** for the tracks that need a choice.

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
