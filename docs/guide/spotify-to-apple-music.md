---
title: Transfer Spotify playlists to Apple Music
description: Move Spotify playlists and liked songs to Apple Music for free, and keep them in sync, with an open-source Android app. No account, no limits, no Mac needed.
i18n: spotify-apple
faq: transfer
---

# Transfer Spotify playlists to Apple Music

Moving to Apple Music, or using both? Trackhop copies your Spotify playlists and liked songs to Apple
Music and, if you like, **keeps them in sync** afterwards. It runs on an Android phone: free, open
source, no Trackhop account and no limit on the number of tracks.

## What you need

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) on Android 8.0 or newer (also on
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- An Apple Music subscription and a Spotify account. A free one is enough in the Android app: from GitHub or
  F-Droid as it is, from Google Play or AppGallery with the free [Trackhop Bridge](google-play-version) added.
  Otherwise you need a Spotify key of your own, which Spotify gives only to Premium accounts. With a key of
  your own, Trackhop can only read the playlists you made or collaborate on.

## Step by step

1. **Connect Spotify** (*Accounts → Add connector → Spotify*).
2. **Connect Apple Music**: sign in with your Apple ID on Apple's own page, inside the app.
3. **One playlist:** *Syncs → New sync*, source *Spotify* and the playlist (or *Liked songs*),
   target *Apple Music* and *create a new playlist*. **Many at once:** *Tools → Transfer many
   playlists*.
4. **Check the preview**, run it, and look at the **review** for the few tracks that need a choice.

## Good to know

- Tracks are matched by the recording's ISRC code where Apple Music has it, then by title, artist
  and duration. A doubtful match may be added too: it is then listed in the review, and so are
  the songs that were not found, with suggestions.
- With the Apple ID sign-in, a sync towards Apple Music also removes the songs that left the Spotify
  playlist. With a developer token it cannot: Apple's API lets apps add to a playlist but not remove
  from it, so the sync adds new songs and says so in its report when a song left.
- On a computer, [Trackhop Desktop](desktop) and [Docker](docker) sign in to Apple Music [through a browser](desktop#sign-in-with-the-browser), in preview.

[Getting started](getting-started) · [Apple Music to Spotify](apple-music-to-spotify) · [All guide pages](./)

{% include related-transfers.html %}
