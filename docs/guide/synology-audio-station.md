---
bridge: false
title: Synology Audio Station playlist sync (experimental)
description: Keep the playlists of Synology Audio Station on your NAS in sync with Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Navidrome or Jellyfin, with Trackhop. Experimental. Free and open source, no account.
---

# Synology Audio Station (experimental)

[Audio Station](https://www.synology.com/dsm/feature/audio_station) is the music app of a Synology NAS.
Trackhop reads and writes its **playlists**, as a source and as a destination, matched against your
own library by title, artists and duration.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker).
Trackhop only talks to the NAS address you enter. No account anywhere.

## Why "experimental"

Synology publishes the DSM sign-in API but **does not document Audio Station's own web API**. Trackhop
uses the one that Audio Station's web page itself uses (`SYNO.AudioStation.Playlist`, `Song`, `Search`),
as open-source clients describe it. Reading is well known; **writing a playlist** (creating one, adding
and removing songs) has not yet been tried on many NAS models and DSM versions. So:

- every write is **read back**, and one that did not take stops the sync with a clear message
  ("Audio Station did not take the change to the playlist"), the playlist left as it was;
- if writing does not work on your NAS, Synology still works as a **source**;
- try it on a test playlist first and [report what happens](reporting-a-problem), with your DSM version.

## Connect it

1. In Trackhop open **Services**, add **Synology Audio Station**.
2. Enter the NAS address **with the DSM port**, as you open DSM in a browser: for example
   `https://nas.example.com:5001`, or `http://192.168.1.20:5000` at home. A second address (home and
   away) can be set after connecting, as for the other servers.
3. Enter the DSM **user name and password**. The account must be allowed to use Audio Station
   (*Control Panel › Application Privileges*), and **Audio Station must be installed and running**.

On the [server](docker) page it is the same form, under **Services**.

### Two-step verification

Trackhop cannot answer a one-time code each time it syncs. If the account uses **2-step verification**
(DSM errors 403, 404 and 406), sign-in is refused and Trackhop says so. Either turn 2-step verification
off for that account, or **create a dedicated account** for Trackhop with access to Audio Station only
(and to the music folder), without 2-step verification. Do not expose that account's port to the
internet without HTTPS.

## What works

| | |
|---|---|
| Read playlists and their tracks (your own, shared and smart ones) | Yes |
| Create a playlist | Yes, experimental |
| Add and remove tracks, reorder | Yes, experimental (the playlist is written whole, then read back) |
| Rename and delete a playlist | Yes, experimental |
| Shared and smart playlists as a destination | No: they are read only |
| Favourites, albums, artists | No: only playlists |
| Lyrics | No |

## Good to know

- **Matching** uses Audio Station's search and the file's path where a source has one. The NAS lists no
  ISRC, so there is no exact match by code.
- **The session** is renewed by itself when DSM ends it; the password stays encrypted on your device
  (or in the server's data folder) and is sent only to your NAS, in the body of the request, never in
  the address.
- **A self-signed HTTPS certificate** on the NAS: from version 2.6 Trackhop shows it and asks whether to trust
  it ([how](self-hosted-playlist-sync#a-server-with-its-own-certificate)). Better still, a certificate DSM can obtain
  for your domain (*Control Panel › Security › Certificate*). Before 2.6 it is refused.

## When it fails

- *"wrong DSM username or password"* (error 400): check them; a disabled account gives its own message (401, 402).
- *"This account uses 2-step verification"* (403, 404, 406): see above.
- *"Synology blocked this sign-in"* (405, 407): check *Control Panel › Security* (auto block list, allowed IPs).
- *"Audio Station did not answer"* (404 on its address, or API errors 101 to 104): Audio Station is not
  installed or not running, or the account has no privilege for it.
- *"DSM ended the session"* (105, 106, 107, 119) after a renewal: same privilege check, then try again.

See also: [Self-hosted playlist sync](self-hosted-playlist-sync), [Docker on a NAS](playlist-sync-nas).
