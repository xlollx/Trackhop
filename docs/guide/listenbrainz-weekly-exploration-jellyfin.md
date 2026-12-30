---
title: ListenBrainz Weekly Exploration on Jellyfin, Navidrome or Plex
description: Bring ListenBrainz recommendations such as Weekly Jams and Weekly Exploration to your Jellyfin, Navidrome or Plex server, and find the recommended songs missing from your library.
---

# ListenBrainz Weekly Exploration on your own server

ListenBrainz makes playlists for you, including **Weekly Jams** and **Weekly Exploration**.
Trackhop can read those recommendations and rebuild them as playlists on **Jellyfin**,
**Navidrome** (or another Subsonic server) or **Plex**, using the music already in your library.
It can also collect the recommended songs your server does not have yet.

The playlists ListenBrainz makes for you appear in Trackhop's playlist list, always the latest
one of each. A scheduled sync can therefore follow the new Weekly Jams or Weekly Exploration as
it arrives.

## What you need

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) on Android,
  [Trackhop Desktop](desktop), or the [Docker image](docker).
- Your ListenBrainz username. Reading playlists needs no user token.
- Your server's address and login. Trackhop needs nothing installed on the server.

## Connect ListenBrainz and your server

1. In Trackhop, open *Accounts → Add connector → ListenBrainz* and enter the username whose
   playlists you want to read. **User token** is optional: leave it empty for reading. A token is
   only needed if you also want Trackhop to write your ListenBrainz playlists and loved tracks,
   which this guide does not need.
2. Connect your server as **Navidrome / Subsonic**, **Jellyfin** or **Plex**, using its address
   and login. The connection steps are the same as in
   [Sync Spotify playlists to Navidrome, Jellyfin or Plex](spotify-to-navidrome-jellyfin).
3. Open *Syncs → New sync*. As the **Source**, pick ListenBrainz and Weekly Exploration, Weekly
   Jams or another playlist ListenBrainz made for you.
4. As the **Target**, pick your server and *Create a new playlist*.
5. **Save**, check the **Preview**, and choose **Run now** for the first copy. Every track found
   in your library is added in order. Matching compares title, artists, album and duration, and
   the review lets you pick by hand when two files are close.
6. Under **Automatic schedule**, choose *Weekly* and save. The sync follows the latest ListenBrainz
   playlist of that kind, so the new recommendations can reach your server each week.

## Follow changes or keep old suggestions

With **Mirror removals** off, Trackhop only adds tracks. A recommendation that disappears from a
later ListenBrainz playlist can therefore remain in your server playlist.

Turn **Mirror removals** on if you want the target to follow removals from the source as well. In
that mode, tracks that are no longer in the ListenBrainz playlist can be removed from the target.
Choose the behaviour that suits the way you listen: an archive of suggestions, or a copy that
follows the current recommendations.

## Find recommended songs you do not own

When a sync cannot find a recommended song on your server, the song is listed as **not found**.
**Missing on my server** gathers those songs into one list, with each song appearing once even
when several syncs want it. Open **Tools › Missing on my server** in the app, or on the Desktop
or Docker web page.

The list shows the artist, title, album, length, and which syncs want the song. **By album** groups
the songs so you can spot an album your library lacks. You can tick a song once you have it; a song
that the next sync finds leaves the list by itself.

You can export the list as CSV, Simple CSV, M3U, plain text or JSON. **List for Lidarr** exports
the same missing music in the shape of Lidarr's *Custom List*.

To keep the files in a folder without exporting them by hand:

- On Desktop and Docker, open **Tools › Missing on my server › Where the list goes › Also save to a folder**, then choose
  the folder and formats. You can also choose one file per sync. The files are rewritten after
  every sync that changes the list.
- In the Android app, open **Tools › Missing on my server › Where the list goes › Also save to a folder** and pick a folder
  with Android's picker. The files are rewritten after every sync.

The full options, including Docker folders and the Lidarr list, are in
[Missing on my server](missing-on-my-server). Trackhop downloads and buys nothing: what you do
with the list is up to you. When you add the music to your library and let the server scan it, the
next run can add it to the playlist.

[Download Trackhop](/) · [Getting started](getting-started) · [All guide pages](./)
