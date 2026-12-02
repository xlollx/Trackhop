---
title: Audius playlists and favourites with Trackhop, read and write
description: Read your Audius playlists and favourites and create or fill playlists on Audius with Trackhop, through Audius's official API and "Log in with Audius". Your own free API key, no secret. Free and open source.
---

# Audius: official API, your own free key

Audius has a public, official API and a standard OAuth sign-in ("Log in with Audius"), so this is an
**official** connector, in every build (Google Play included). Nothing is read from a web page and
nothing is shipped in the app: you make a free developer app of your own, so its quota is yours.

## What it does

| | |
|---|---|
| Read | Your playlists and the tracks of each, your favourites (as *Liked songs*), a search of Audius's catalogue |
| Write | Create playlists, add and remove tracks, rename, make public or private, delete; favourite and unfavourite tracks |
| Not possible | Messages and wallet: the `write` access Audius grants an app never reaches them |

Audius can be the source or the destination of a sync with Spotify, YouTube Music, Apple Music,
Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin, Plex or a playlist file.

## Connect it

1. In Trackhop open *Accounts › Add › Audius*.
2. Sign in at [audius.co](https://audius.co/settings) and open Settings, then **Developer Apps**.
3. Press **New App** (any name, for example Trackhop).
4. Under the app's **redirect URIs** add exactly the address Trackhop shows you and save.
   - On the phone it is `https://trackhop.org/audius-redirect.html`, a page that only hands the
     sign-in back to the app.
   - On Docker and Desktop it is the server's own `/callback` address, shown on the key page.
5. Copy the app's **API key** into Trackhop. Audius gives no client secret: the sign-in uses PKCE.
6. Press *Save and connect* and allow **write** on Audius's page.

## Good to know

- **Matching is by title and artist.** Audius tracks rarely carry an ISRC (a track's uploader is its
  "artist"), so songs from other services match less often than on a commercial catalogue; the review
  screen works as usual, and a search button opens Audius's own search.
- **Writing a playlist rewrites its list.** Audius has no "add one track" call: Trackhop reads the
  playlist, adds or removes the tracks and sends the whole list back. A change made on audius.co in
  the same second can be overwritten; changes show on Audius after the network confirms them, a few
  seconds later.
- **No removal of a single duplicate.** A track is removed by its id, so every copy of it goes.
- **Albums are left out** of the playlist list: they are releases, not playlists.
- **Sign out** with *Disconnect*; to end the app's access on Audius too, remove it in Audius's settings.

Sources: docs.audius.co (*Log in with Audius*, *Playlists*, *Tracks*, *Users*, *OAuth*).
