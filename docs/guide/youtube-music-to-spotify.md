---
title: Transfer YouTube Music playlists to Spotify, free
description: "Move YouTube Music playlists and liked songs to Spotify, free and with no song limit. What you need, step by step, and what doesn't come across."
i18n: ytm-spotify
faq: transfer
questions:
  - q: "Can I transfer a YouTube Music playlist to Spotify for free?"
    a: "With Trackhop, yes: there is no paid plan and no limit on the number of songs or playlists. You need your Google account and a Spotify account."
  - q: "Do I need Spotify Premium?"
    a: "Not in the Android app: from GitHub or F-Droid it works with a free account as it is, from Google Play or AppGallery with the free Trackhop Bridge app added. Desktop and Docker need a Spotify developer key of your own, which Spotify gives only to Premium accounts."
  - q: "Do my YouTube Music likes become Spotify liked songs?"
    a: "Yes, when Liked songs is both the source and the target: the songs in your Liked music go to Liked Songs on Spotify. In the Android app, Transfer many playlists picks that target by itself, unless you already have a sync for them to Spotify: that one keeps its own target. Videos you liked on YouTube that are not in that list are not copied."
  - q: "Why did some songs not arrive on Spotify?"
    a: "Usually because Spotify doesn't have them: a live clip, a cover, a remix or a fan upload often exists only on YouTube. Trackhop lists them after the run, with suggestions where it has any. When Spotify has only another version of a song, Trackhop may add that one. The matches it isn't sure of are listed in the review for you to check."
---

# Transfer YouTube Music playlists to Spotify

Trackhop copies your YouTube Music **playlists and liked songs** to Spotify, with no limit on songs. You can
stop there, or let it run on a schedule: while you use both services, the songs you add on YouTube Music
keep arriving on Spotify. It is free and open source, and there is no Trackhop account to make.

## What you need

- Trackhop, in the version that suits you (see the table).
- The Google account you use for YouTube Music.
- A Spotify account.

| Version | YouTube Music | Spotify |
|---|---|---|
| Android, from [GitHub](https://github.com/xlollx/Trackhop/releases/latest) or [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Sign in with Google: no key | Sign in on Spotify's page: no key, free accounts too |
| Android, from Google Play or AppGallery | With the free [Trackhop Bridge](google-play-version): sign in with Google, no key. Without it: your own free [Google key](youtube-google-key) | With the free [Trackhop Bridge](google-play-version): sign in on Spotify's page, no key. Without it: your own Spotify key, from a Premium account |
| [Desktop](desktop) (Windows, macOS, Linux) and [Docker](docker) | Your own free [Google key](youtube-google-key), or the [cookies of your browser](docker#youtube-music-unofficial) (experimental) | Your own Spotify key, from a Premium account |

The sign-ins without a key, and the cookies, go through the services' web players, not their official
interfaces: they can stop working when Google or Spotify changes something. The two keys use the official ones.

With a Google key Trackhop reads your **playlists and liked songs**. The other ways also read your **saved
albums and the artists you follow**.

## Move everything once

1. **Connect YouTube Music**: *Accounts → Add connector → YouTube Music*. If your playlists belong to a
   channel or a brand account, choose that one.
2. **Connect Spotify** the same way.
3. Open *Tools → Transfer many playlists*, with YouTube Music on one side and Spotify on the other. Tick the
   playlists you want and, at the top of the list, *Liked songs*, *Saved albums* and *Followed artists*.
4. Start. The playlists are copied one after the other, each to a new Spotify playlist of the same name. Likes,
   albums and artists go to the same places in your Spotify library. Anything you already sync to Spotify uses
   that sync again, with its own settings and target: if your likes already go to an ordinary playlist there,
   they keep going to it.
5. Open the **review** (tap the status on the sync's card, such as *Not found: 3*, or the *Review* link on
   Desktop and Docker). The songs Spotify doesn't have, or that Trackhop wasn't sure about, are there with
   suggestions. Your choice is remembered.

*Transfer many playlists* is in the Android app. On Desktop and Docker, open YouTube Music in *Playlists*, tick
the playlists, choose Spotify in *Copy the ticked playlists to*, tick *Keep them in sync (daily)* if you want it
to go on, and press *Copy*: the copy starts at once, without a preview. Liked songs, albums and artists need a
sync each there: in *New sync* choose the same entry on both sides (*Liked songs*, *Saved albums* or *Followed
artists*), because the form proposes a new playlist. For a single playlist, too, make a sync: *New sync*,
YouTube Music as the source, Spotify as the target, and a new playlist. The **preview** shows what will be added
before anything is written.

If somebody sent you a link to a YouTube playlist, you don't need to save it first: see
[YouTube to Spotify](youtube-to-spotify).

## What doesn't carry over

- **Videos with no song behind them.** YouTube Music plays live clips, covers, remixes and fan uploads that
  were never on Spotify. They end up in the review or in the list of songs not found.
- **Liked videos.** Trackhop reads the songs you liked. A liked video that isn't a song, or that YouTube Music
  doesn't show among your likes, stays on YouTube.
- **The songs you uploaded yourself.** Trackhop doesn't read the *Uploads* part of your library. Spotify
  has its own way to play files from a computer or a phone, Local Files.
- **Podcasts.** Unless you use a Spotify key of your own, the shows you follow stay behind.
- **Dates and play counts.** On Spotify the songs carry the date of the copy, and what you listened to on
  YouTube Music doesn't count for Spotify's suggestions.
- **Private or deleted videos.** With a Google key they are skipped: YouTube no longer gives their name.

Nothing is deleted on YouTube Music: a transfer only reads it.

## How songs are matched

YouTube Music gives no recording code (ISRC), so title, artist and length do most of the work. When the entry
is a video, its title is read the way people write it: `Daft Punk - Get Lucky (Official Video)` becomes *Get
Lucky* by *Daft Punk*. With a Spotify key of your own, Trackhop also looks for the code in Deezer's public
catalogue and searches Spotify by it: no account, and you can turn it off in Settings.

When Spotify has only another version of a song, such as the studio one in place of a live, Trackhop may add it. The
matches it wasn't sure of are listed in the review: look there after the run, and change what is wrong. Not every other
version is listed there, a remaster for example: if the version matters to you, look at the playlist too.

## Keep YouTube Music and Spotify in step

Each transfer stays in your list of syncs, so you can run it again or give it a schedule: every hour, every
6 hours, daily or weekly.

- **New songs only** is the default: what you add on YouTube Music is added on Spotify.
- **Mirror removals** also takes away from Spotify what is no longer in the YouTube Music playlist, songs you
  added on Spotify by hand included. A run that would remove a lot at once waits for you to confirm it, unless
  *The source renews itself* is on, the option for playlists that change on their own.
- **Two-way** keeps two playlists the same whichever side you change ([how it works](two-way-sync)).

When you have settled on one service, delete the sync. The playlists stay as they are on both sides.

[Spotify to YouTube Music](spotify-to-youtube-music) · [Transfer liked songs](transfer-liked-songs) · [Fix greyed-out songs](fix-greyed-out-songs) · [Troubleshooting](troubleshooting) · [All guide pages](./)

{% include related-transfers.html %}
