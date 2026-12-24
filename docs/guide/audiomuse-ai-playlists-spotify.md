---
title: Sync AudioMuse-AI playlists from Jellyfin, Navidrome or Plex to Spotify
description: Copy the playlists AudioMuse-AI makes on Jellyfin, Navidrome or Plex to Spotify, YouTube Music, TIDAL, Deezer or Apple Music, and keep them in sync on a schedule.
---

# Copy AudioMuse-AI playlists to Spotify

[AudioMuse-AI](https://github.com/NeptuneHub/AudioMuse-AI) is a separate open-source project,
not made by Trackhop. It analyses how the songs of your own library sound and makes playlists from
that (songs that sound alike, a request in your own words, and more) on your media server, for
example **Jellyfin**, **Navidrome** or **Plex**.

Trackhop can take a playlist AudioMuse-AI has made on your server and copy it to **Spotify**,
**YouTube Music**, **TIDAL**, **Deezer** or **Apple Music**. That gives you a version to listen to
on the go, and an automatic schedule can keep it in step with the playlist on your server.

Trackhop does not replace AudioMuse-AI or do its library analysis. AudioMuse-AI makes the playlist
on your server; Trackhop handles the transfer to the streaming service.

## Before you start

- Set up AudioMuse-AI separately with its own project documentation, and let it create its
  playlists on your media server.
- Install [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) on Android, or use
  [Trackhop Desktop](desktop) or the [Docker image](docker).
- Have your media server and streaming service logins ready. Trackhop itself needs nothing
  installed on the media server.

## Copy a playlist step by step

1. **Connect your media server as the source.** In *Accounts*, add **Jellyfin**,
   **Navidrome / Subsonic** or **Plex** with its address, username and password. The server connection is the
   same one described in
   [Sync Spotify playlists to Navidrome, Jellyfin or Plex](spotify-to-navidrome-jellyfin).
2. **Connect the destination service.** Add Spotify or another supported streaming service in
   *Accounts*. For Spotify, the connection entry is *Accounts → Add connector → Spotify*.
3. Open *Syncs → New sync*. As the **Source**, pick your media server and the AudioMuse-AI playlist
   you want to take with you.
4. As the **Target**, pick Spotify, YouTube Music, TIDAL, Deezer or Apple Music, then choose
   *Create a new playlist*.
5. **Save** and check the **Preview**. Review the proposed matches and anything marked as not
   found before making the copy.
6. Choose **Run now**. Tracks found on the destination are added to the new playlist in order.
7. To keep the copy in sync, open **Automatic schedule** and choose *Weekly*, or *On chosen days*
   with a day and time of your choice. Save the sync, and Trackhop can run it again as the
   AudioMuse-AI playlist changes.

With Docker, scheduled syncs run on the server with the phone on or off. On Android, scheduled
syncs run from the phone.

## Add new songs or mirror the whole playlist

The sync editor's **Mirror removals** setting controls what happens when AudioMuse-AI changes its
playlist:

- Leave it off for **Add only**. New matches are added to the streaming playlist, while songs that
  have disappeared from the source are left in your copy.
- Turn it on when the destination should follow removals too. Tracks that are no longer in the
  AudioMuse-AI playlist can then be removed from the destination as well.

Add only is useful when you want to keep earlier discoveries. Mirror removals is useful when you
want the streaming playlist to follow AudioMuse-AI's current selection more closely.

## Review the matches

Trackhop compares title, artists, album and duration, so differences in tags and remasters can
still match. Trackhop may add a match it is not sure of: it is then listed in the review, where
you can pick another song.

Songs that cannot be found on the streaming service are shown as **not found**. They stay visible
for review rather than being silently treated as matches. Check these before the first run, and
again when a later run brings in new recommendations from AudioMuse-AI.

You can make a separate sync for each AudioMuse-AI playlist you want on the go.

[Download Trackhop](/) · [Getting started](getting-started) · [All guide pages](./)
