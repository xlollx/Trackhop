---
bridge: false
title: Maloja scrobbles as a source for your playlists
description: Use the scrobbles and most played tracks of your own Maloja server as the source of a sync with Trackhop, with a home and an away address. Free and open source.
---

# Maloja (preview)

[Maloja](https://github.com/krateng/maloja) is a self-hosted scrobble server: your listening history
on your own machine. Trackhop reads it as a **source**: your latest scrobbles and your most played
tracks, to turn into a playlist on Spotify, YouTube Music, Apple Music, TIDAL, Deezer or your own
server.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker).
Trackhop only talks to the server you enter, through Maloja's documented native API (`/apis/mlj_1`).

## Connect it

1. In Trackhop open **Services**, add **Maloja**.
2. Enter the server's address with its port: for example `http://192.168.1.10:42010`.
3. The **API key** is optional. Maloja can be read without one, and a key you enter is checked at
   once, so a mistyped one says so. (Maloja's *Settings → API keys* page lists them.)
4. Like the other personal servers, you can add a **second address** for when you are away from home
   (a name behind a reverse proxy, a VPN address): Trackhop uses whichever answers.

## What works

| | |
|---|---|
| Your **latest 200 scrobbles**, newest first, each song once | Yes |
| **Most played of all time** (the first 100 of Maloja's track charts) | Yes |
| **Most played this month** | Yes |
| Sending scrobbles, playlists, loved tracks | No: a source only |

## Good to know

- Maloja takes scrobbles over the ListenBrainz and Audioscrobbler APIs too (your address followed by
  `/apis/listenbrainz` or `/apis/audioscrobbler`, any API key as the token or password): useful for
  your players, not something Trackhop does for you yet.
- Maloja has no track ids: songs are matched by title and artists, plus the album and length when it
  has them.
- It is marked **preview**: written on the documented API and tested against sample answers. If
  something does not behave as written here, [report it](reporting-a-problem).

## When it fails

- *"No Maloja server answered at this address"*: check the address and the port (42010 unless you
  changed it), and that the phone is on the same network, or add the away address.
- *"Maloja does not know this API key"*: copy a key from Maloja's settings again, or leave it empty.

See also: [Koito](koito), [Libre.fm](libre-fm), [Self-hosted playlist sync](self-hosted-playlist-sync).

[Back to the guide](./)
