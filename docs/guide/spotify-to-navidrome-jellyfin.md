---
title: Spotify playlists on Navidrome, Jellyfin or Plex
description: Rebuild your Spotify playlists on Navidrome, Jellyfin or Plex from the files you already have, keep them in sync, and see which songs are missing. Free, open source.
i18n: spotify-server
faq: transfer
questions:
  - q: "Does Trackhop download the songs from Spotify?"
    a: "No. It makes the playlist on your server from the music files that are already there. The songs you don't have are listed, so you can decide what to do about them."
  - q: "Do I have to install a plugin on Navidrome, Jellyfin or Plex?"
    a: "No. Trackhop signs in to the server as any app does, with its address and your login. It can run on your phone, on a computer, or next to the server with Docker."
  - q: "What happens when I add a missing album to my library?"
    a: "Once the server has scanned it, the sync finds the songs and adds them to the playlist. A scheduled run may skip a Spotify playlist that hasn't changed, so it can take a day or so: run the sync by hand to have them at once. On Subsonic servers other than Navidrome, use the button that tries the songs not found again."
---

# Spotify playlists on Navidrome, Jellyfin or Plex

You find music on Spotify, and you listen to your own files. Trackhop reads a Spotify playlist, looks for
each song **in your library**, and makes the same playlist on your server. Songs you add to
the Spotify playlist later reach the server too; songs you remove, only if you ask for it.

It works with **Navidrome** and other Subsonic servers (Gonic, Airsonic, Ampache), **Jellyfin**, **Plex** and
Emby (preview). It is free and open source, and [Navidrome's apps page](https://www.navidrome.org/apps/)
lists it.

**It does not download music.** Songs you don't have are listed, never replaced with something else.

## What you need

- The address of your server and your login. There is nothing to install on the server.
- Trackhop, in one of these versions. All of them reach your server in the same way; what changes is
  how they read Spotify:

| Version | Good for | Spotify |
|---|---|---|
| Android, from [GitHub](https://github.com/xlollx/Trackhop/releases/latest) or [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Starting in a few minutes | Sign in on Spotify's page: no key, free accounts too |
| [Docker](docker), on the server or a NAS | Syncs that run day and night | Your own Spotify key, from a Premium account |
| [Desktop](desktop) (Windows, macOS, Linux) | A computer you use every day | Your own Spotify key, from a Premium account |
| Android, from Google Play or AppGallery | Installing from the phone's store | With the free [Trackhop Bridge](google-play-version): sign in on Spotify's page, no key. Without it: your own Spotify key, from a Premium account |

With a key of your own, Spotify shows Trackhop only the playlists you made or collaborate on. For any other one, copy its
songs into a playlist of yours first.

The sign-in without a key goes through Spotify's web player, not its official interface: it can stop
working when Spotify changes the player.

## Step by step

1. **Connect Spotify**: *Accounts → Add connector → Spotify* (*Services* on Desktop and Docker).
2. **Connect your server**:
   - *Navidrome and other Subsonic servers*: address, user and password. On Ampache, use the Subsonic
     password from your preferences, not the account's.
   - *Jellyfin*: address, user and password, or **Quick Connect**, a code you approve on a device
     that is already signed in.
   - *Plex*: **Sign in with Plex** and pick your server, or type its address and token.
3. *Syncs → New sync*: Spotify and the playlist as the source, your server as the target, and *Create a
   new playlist*. A sync only adds songs; turn on *Mirror removals* (*Copy the latest version* on Desktop
   and Docker) if songs removed on Spotify should leave the server's playlist too. When many would go at once, the sync waits
   for you to confirm it in the preview. Not with a playlist Spotify makes for you, such as Discover Weekly: there *The source
   renews itself* comes on too, and old songs leave without asking.
4. Look at the **preview**, then run it. The songs are added in the playlist's order.
5. Give the sync a schedule if you want it to follow: every hour, every 6 hours, daily or weekly.

In the Android app, *Tools → Transfer many playlists* does this for many playlists at once. On Desktop and
Docker, open Spotify in *Playlists*, tick them, choose where to copy them and press *Copy*.

## The songs you don't have

After a run, the songs that are not in your library are in the **not found** list. When you add one
and the server has scanned it, the sync puts it in the playlist by itself. A scheduled run may skip a
Spotify playlist that hasn't changed, so this can take a day or so: run the sync by hand to have it at once.
Subsonic servers other than Navidrome don't tell Trackhop about their scans: there, use the button that tries
the songs not found again.

*Tools → [Missing on my server](missing-on-my-server)* gathers them from all your syncs into one list, by
album. You can save it as a file, or as a custom list that **Lidarr** reads.

## Liked songs too

*Liked songs* can be the source of a sync, like a playlist. As the target you can choose a new
playlist or the server's own favourites: starred songs on Navidrome, favourites on Jellyfin, five stars on
Plex. On Navidrome and Jellyfin, saved albums and followed artists can be synced as well.

## How a song is found in your library

- Trackhop compares title, artists, album and length, so a remaster or a tag written another way is
  usually found. When two files are close, the review asks you to choose, once.
- **Files tagged with MusicBrainz** match by the recording itself, even when the title is written
  differently ("Oxygene, Pt. 4" and "Oxygène (Part IV)"). This works on Navidrome, Jellyfin 10.9 or later,
  Emby and Plex. Tags made with [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/) or beets
  are fine. To know which recording a Spotify song is, Trackhop asks MusicBrainz, without an account.
  It needs the song's code (ISRC) for that: your own Spotify key gives it, and with the sign-in without a key
  Trackhop looks it up in Deezer's public catalogue. A song without a code is matched by its title, as above.
  With *Settings › Exact recording via Deezer* off, a sync asks neither of them, and every song is matched by title.
- *Tools → MusicBrainz tags* lists the songs on your server that have no such tags. Trackhop never changes your
  files.

## The other way round

A playlist you made on the server can go to Spotify or YouTube Music, to share it or to have it with
you. Two servers can also follow each other, for example when you move from Plex to Jellyfin.

[Self-hosted playlist sync](self-hosted-playlist-sync) · [Docker guide](docker) · [On a NAS](playlist-sync-nas) · [All guide pages](./)

{% include related-transfers.html %}
