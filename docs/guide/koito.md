---
bridge: false
title: Koito listens as a source for your playlists
description: Use the latest listens and most played songs of your own Koito server as the source of a sync with Trackhop, with a home and an away address. Free and open source.
---

# Koito (preview)

[Koito](https://github.com/gabehf/Koito) is a self-hosted scrobble server: your listening history on
your own machine. Trackhop (since 2.6) reads it as a **source**: your latest listens and your most
played songs, to turn into a playlist on Spotify, YouTube Music, Apple Music, TIDAL, Deezer or your
own server.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker).
Trackhop only talks to the server you enter, and only reads.

## Connect it

1. In Trackhop open **Services**, add **Koito**.
2. Enter the server's address with its port: for example `http://192.168.1.10:4110`.
3. The **API key** is optional: Koito answers without one unless you set it to ask for a sign-in
   (`KOITO_LOGIN_GATE`). You find the key in Koito's settings, under *API Keys*. A key you enter is
   checked at once.
4. Like the other personal servers, you can add a **second address** for when you are away from home.

## What works

| | |
|---|---|
| Your **latest 200 listens**, newest first, each song once | Yes |
| **Most played of all time** (the first 100) | Yes |
| **Most played in the last month**, counted back from today (the first 100) | Yes |
| Sending listens, playlists, loved tracks | No: a source only |

## Good to know

- For the most played songs Koito also gives the length and, where it knows it, the MusicBrainz
  recording id: on a server whose files are tagged (Navidrome, Jellyfin, Emby, Plex) that finds the
  very same recording.
- Koito 0.0.12 or later. It has no published description of this part of its API, so a new version may
  change it.
- It is marked **preview**: written from Koito's own source and tested against sample answers, not yet
  on a real server. If something does not behave as written here, [report it](reporting-a-problem).

## When it fails

- *"No Koito server answered at this address"*: check the address and the port (4110 unless you
  changed it), and that the phone is on the same network, or add the away address.
- *"This Koito asks for a sign-in"*: enter an API key.
- *"Koito does not know this API key"*: copy the key from Koito's settings again.

See also: [Maloja](maloja), [Libre.fm](libre-fm), [Self-hosted playlist sync](self-hosted-playlist-sync).

[Back to the guide](./)
