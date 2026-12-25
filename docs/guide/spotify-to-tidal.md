---
title: "Transfer Spotify playlists and likes to TIDAL"
description: "Move Spotify playlists, liked songs, albums and artists to TIDAL, free and with no track limit, and keep them in sync. Android, desktop or Docker."
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Can I move my Spotify library to TIDAL without a paid plan?"
    a: "With Trackhop, yes: there is no paid plan and no limit on the number of songs. What you need is an account on both services and a free TIDAL developer key, which the app helps you make."
  - q: "Do my Spotify liked songs become liked songs on TIDAL?"
    a: "Yes, when Liked songs is both the source and the target: they go to My Collection › Tracks, not into an ordinary playlist. Saved albums and followed artists have their own places in the collection too. In the Android app, Transfer many playlists picks these targets by itself, unless you already have a sync for them to TIDAL: that one keeps its own target."
  - q: "Does it work with a free Spotify account?"
    a: "In the Android app, yes: from GitHub or F-Droid as it is, from Google Play or AppGallery with the free Trackhop Bridge app added. Desktop and Docker need a Spotify developer key of your own, which Spotify gives only to Premium accounts."
---

# Transfer Spotify playlists and liked songs to TIDAL

Trackhop copies your Spotify **playlists, liked songs, saved albums and followed artists** to TIDAL,
with no track limit. You can stop there, or let it run on a schedule: while you use both services,
the songs you add on Spotify keep arriving on TIDAL. It is free and open source, and there is no
Trackhop account to make.

## What you need

- Trackhop, in the version that suits you (see the table).
- A TIDAL account and a **free TIDAL developer key**. The app opens the right page and shows each step;
  you copy one code back.
- A Spotify account.

| Version | Spotify | TIDAL |
|---|---|---|
| Android, from [GitHub](https://github.com/xlollx/Trackhop/releases/latest) or [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Sign in on Spotify's page: no key, free accounts too | Your own free key |
| Android, from Google Play or AppGallery | With the free [Trackhop Bridge](google-play-version): sign in on Spotify's page, no key. Without it: your own Spotify key, from a Premium account | Your own free key |
| [Desktop](desktop) (Windows, macOS, Linux) and [Docker](docker) | Your own Spotify key, from a Premium account | Your own free key |

With a key of your own, Spotify shows Trackhop only the playlists you made or collaborate on. For any other one, copy its
songs into a playlist of yours first.

The sign-in without a key goes through Spotify's web player, not its official interface: it can stop
working when Spotify changes the player. TIDAL is reached through its official interface in every version.

## Move everything once

1. **Connect Spotify**: *Accounts → Add connector → Spotify*.
2. **Connect TIDAL** and follow the steps for the key. Tick all the scopes the app lists: TIDAL leaves
   them off on a new key, and without them it refuses the playlists or the collection.
3. Open *Tools → Transfer many playlists*, with Spotify on one side and TIDAL on the other. Tick the
   playlists you want, and *Liked songs*, *Saved albums* and *Followed artists* at the top of the list.
4. Start. The playlists are copied one after the other, each to a new TIDAL playlist of the same name. Liked
   songs, albums and artists go to the same places in your TIDAL collection. Anything you already sync to TIDAL
   uses that sync again, with its own settings and target: if your liked songs already go to an ordinary
   playlist there, they keep going to it.
5. Open the **review** (tap the status on the sync's card, such as *Not found: 3*, or the *Review* link on
   Desktop and Docker). The songs TIDAL doesn't have, or that Trackhop wasn't sure about, are there with
   suggestions. Your choice is remembered.

*Transfer many playlists* is in the Android app. On Desktop and Docker, open Spotify in *Playlists*, tick the
playlists, choose TIDAL in *Copy the ticked playlists to*, tick *Keep them in sync (daily)* if you want it to go
on, and press *Copy*: the copy starts at once, without a preview. Liked songs, albums and artists need a sync
each there: in *New sync* choose the same entry on both sides (*Liked songs*, *Saved albums* or *Followed
artists*), because the form proposes a new playlist. For a single playlist, too, make a sync: *New sync*,
Spotify as the source, TIDAL as the target, and a new playlist. The **preview** shows what will be added before
anything is written.

## Keep Spotify and TIDAL in step

Each transfer stays in your list of syncs, so you can run it again or give it a schedule: every hour,
every 6 hours, daily or weekly.

- **New songs only** is the default: what you add on Spotify is added on TIDAL.
- **Mirror removals** also takes away from TIDAL what you remove on Spotify. A run that would remove a
  lot at once waits for you to confirm it, unless *The source renews itself* is on, the option for a
  daylist or a Blend.
- **Two-way** keeps two playlists the same whichever side you change
  ([how it works](two-way-sync)).

When you have settled on one service, delete the sync. The playlists stay as they are on both sides.

## How songs are matched

Every recording has a code, the **ISRC**, and TIDAL can be searched by it. With a Spotify key of your own,
Spotify gives the code and the same recording is found, if TIDAL has it. The sign-in without a key gives no
code, so Trackhop looks it up in Deezer's public catalogue: no account, and you can turn it off in Settings.
Where there is no code, title, artist and length decide, and doubtful songs go to the review.

## If you only need a small, one-off copy

TIDAL has a page of its own for this, `tidal.com/transfer-music`, run with TuneMyMusic. When we looked, in
December 2026, it was free up to 500 songs. For a few short playlists that is less work than making
a key. Trackhop makes sense for a larger library, or when the two services have to stay in step.

[TIDAL to Spotify](tidal-to-spotify) · [Transfer liked songs](transfer-liked-songs) · [Troubleshooting](troubleshooting) · [All guide pages](./)

{% include related-transfers.html %}
