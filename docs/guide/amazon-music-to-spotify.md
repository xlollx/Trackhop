---
title: Transfer Amazon Music playlists to Spotify
description: Move Amazon Music playlists to Spotify, or Spotify to Amazon Music, for free, and keep them in sync with an open-source Android app. No Trackhop account, no limits.
faq: transfer
i18n: amazon-music-to-spotify
---

# Transfer Amazon Music playlists to Spotify

Amazon Music has no public way for other apps to read your playlists, so most transfer services
either skip it or charge for it. Trackhop signs in to Amazon Music on Amazon's own page and copies
your playlists to Spotify, or the other way round, and can **keep them in sync**. Free and open
source, on Android.

## What you need

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) from GitHub or
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), on Android 8.0 or newer. With the version from
  Google Play or AppGallery you also need the free [Trackhop Bridge](google-play-version) app.
- Your Amazon Music account (Prime or Unlimited) and a Spotify account.

## Step by step

1. **Connect Amazon Music** (*Accounts → Add connector → Amazon Music*) and sign in on Amazon's page.
2. **Connect Spotify**.
3. *Syncs → New sync*: source *Amazon Music* and the playlist, target *Spotify* and *create a new
   playlist* (or the reverse). For many playlists at once: *Tools → Transfer many playlists*.
4. **Preview**, run, and open the **review** (tap the status on the sync's card, such as *Not found: 3*) for
   anything that needs a choice.

## Good to know

- Amazon Music is reached through its web player's own interface, not an official one: it works
  today, and may need an update when Amazon changes its player.
- On Desktop and Docker, Amazon Music is in preview, [through a browser](desktop#sign-in-with-the-browser); on Linux and in Docker it works only after you accept a notice.
- Amazon Music gives no ISRC (the code of the recording), so tracks are matched mostly by title, artist
  and duration. A doubtful match may be added, and is then listed in the review.
- Going to Amazon Music, liked songs, saved albums and followed artists too: see
  [Spotify to Amazon Music](spotify-to-amazon-music).

[Getting started](getting-started) · [Troubleshooting](troubleshooting) · [All guide pages](./)

{% include related-transfers.html %}
