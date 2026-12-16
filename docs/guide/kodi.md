---
bridge: false
title: Kodi playlist sync
description: Read the saved music playlists of your Kodi and keep its liked songs in sync with Spotify, YouTube Music, Apple Music, TIDAL or Deezer, with Trackhop. Free and open source, no account.
---

# Kodi (preview)

[Kodi](https://kodi.tv) is the media centre behind many home theatres and Raspberry Pi boxes.
Trackhop reads its **saved music playlists** and its **liked songs**, and writes liked songs and
new playlists back, matched against what your Kodi library has by title, artists and duration.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker).
Trackhop only talks to the Kodi you enter, through Kodi's own documented JSON-RPC API over HTTP.
Nothing unofficial, no account anywhere.

## Before you connect

In Kodi open **Settings › Services › Control** and turn on **Allow remote control via HTTP**. The
port is 8080 unless you change it. Set a username and password there if the network is not only
yours.

## Connect it

1. In Trackhop open **Services**, add **Kodi**.
2. Enter the address with its port: for example `http://192.168.1.10:8080`. User and password only
   if you set them in Kodi.

On the [server](docker) page it is the same form, under **Services**.

## What works

| | |
|---|---|
| Read saved playlists (.m3u, .pls, smart .xsp) and their songs | Yes |
| Liked songs | Yes: the songs you rated 8 or more out of 10. Liking a song sets its rating to 10, taking the like back sets 0 |
| Create a playlist, add and remove songs | Yes, as an .m3u file in a folder you share (below) |
| Change a playlist Kodi already had | No: it is read, never rewritten |
| Rename or delete a playlist | No |
| Albums, artists | No |

## Playlists you make: the folder

Kodi's remote API cannot write a playlist file (its playlist calls act on what is playing now). So a
playlist Trackhop makes for Kodi is an `.m3u` file with the paths of the matched songs, written to
Kodi's own playlists folder, `userdata/playlists/music`. Share that folder with the device that runs
Trackhop (an SMB share, Syncthing, or a mounted volume with Docker) and pick it on the Kodi account
page. Kodi lists new files at once. A file Trackhop did not make is never overwritten. Without the
folder, reading and liked songs work; making a playlist says the folder is missing.

## Good to know

- **Matching** searches the Kodi music library. Scan your files first (Kodi › Music › Update library).
  Songs are matched by title, artist and length; no ISRC is listed.
- It is marked **preview**: written on the documented API and tested against a stand-in server. If
  something does not behave as written here, [report it](reporting-a-problem).

## When it fails

- *"No Kodi answered at this address"*: check the address and the port, that remote control via HTTP
  is on, and that the phone is on the same network.
- *"Kodi asks for a username and password"*: enter the ones set in Kodi under Services › Control.

See also: [Self-hosted playlist sync](self-hosted-playlist-sync).

[Back to the guide](./)
