---
title: Spotify to Amazon Music, liked songs and artists too
description: Move Spotify playlists, liked songs, saved albums and followed artists to Amazon Music for free, with no track limit, and keep them in sync. Android app, open source.
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Can liked songs from Spotify go to the liked songs of Amazon Music?"
    a: "Yes, since Trackhop 2.4.6. Choose Liked songs on Spotify as the source and, on Amazon Music, the playlist with the heart as the target. Songs are liked one at a time, so a long list takes a while."
  - q: "Do saved albums and followed artists move to Amazon Music too?"
    a: "Yes. Each has its own sync: Saved albums to Saved albums, Followed artists to Followed artists. What Amazon Music doesn't have is listed after the run."
  - q: "Does it work with Trackhop from Google Play, or on a computer?"
    a: "Trackhop from Google Play or AppGallery has no Amazon Music of its own: it needs the separate Trackhop Bridge app, 1.11.0 or newer for albums and artists, 1.15.6 or newer for the liked songs. On Desktop and Docker, Amazon Music is in preview, through a browser; on Linux and in Docker it works only after you accept a notice."
---

# Spotify to Amazon Music: playlists, liked songs, albums and artists

Trackhop copies your Spotify playlists to Amazon Music and, since version 2.4.6, puts your **liked songs**
among the liked songs of Amazon Music, not just in a playlist. **Saved albums** and **followed
artists** move too. It is free and open source, has no track limit, and can keep the two in sync.

## Before you start

Amazon has no open interface for apps like this one. Trackhop signs in on Amazon's own page and then uses the
**web player's interface**. That is not official: it works today, and it can stop when Amazon
changes its player. The app says so before the first sign-in.

| Version | Amazon Music |
|---|---|
| Android, from [GitHub](https://github.com/xlollx/Trackhop/releases/latest) or [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Built in. Liked songs from 2.4.6; F-Droid publishes new versions later, so check which one it has |
| Android, from Google Play or AppGallery | Not in the app itself: only with the separate [Trackhop Bridge](google-play-version), 1.11.0 or newer for albums and artists, 1.15.6 or newer for liked songs |
| Desktop and Docker | In preview, [through a browser](desktop#sign-in-with-the-browser); on Linux and in Docker only after you accept a notice |

You also need your Spotify account and an Amazon Music account (Prime or Unlimited). Amazon left a
few accounts, in Europe, on its older player: with those, saved albums and followed artists don't work.

## Copy your playlists

1. **Connect Spotify**, then **Amazon Music**: *Accounts → Add connector*. For Amazon, pick the store your
   account belongs to and sign in on Amazon's page.
2. *Tools → Transfer many playlists*: Spotify on one side, Amazon Music on the other. Tick the playlists,
   and *Saved albums* and *Followed artists* if you want them.
3. Start, then open the **review** (tap the status on the sync's card, such as *Not found: 3*): what Amazon
   Music doesn't have, or Trackhop wasn't sure about, is there with suggestions.

## Copy your liked songs

The liked songs have a sync of their own:

1. *Syncs → New sync*, with *Spotify* and *Liked songs* as the source.
2. As the target choose *Amazon Music* and the playlist **with the heart**, at the top of the list. Its name
   is in the language of your account.
3. Look at the **preview** and run it.

Amazon takes the likes one at a time, about half a second each: a thousand songs take roughly eight
minutes, in the background. If Amazon asks to slow down, Trackhop stops there, and the next run goes on with
the rest. If you prefer a normal playlist, choose *Create a new playlist* as the target instead.

## Keep them in sync

Give any of these syncs a schedule (every hour, every 6 hours, daily or weekly) and what you add on Spotify
reaches Amazon Music by itself.

- **Mirror removals** follows what you remove on Spotify as well. Careful with the liked songs: it takes
  the like away from **every** song on Amazon Music that you haven't liked on Spotify. Leave it off if you
  already had likes there.
- Songs are matched by title, artist and length. When Trackhop isn't sure, it asks you in the review and
  remembers the answer.

## The other way round

Everything here works from Amazon Music to Spotify too: see [Amazon Music to Spotify](amazon-music-to-spotify).

[Transfer liked songs](transfer-liked-songs) · [Keep playlists in sync](sync-playlists) · [All guide pages](./)

{% include related-transfers.html %}
