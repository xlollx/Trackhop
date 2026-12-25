---
bridge: false
title: 1001 Albums Generator sync
description: Copy the albums 1001 Albums Generator has given you so far to your saved albums on Spotify, TIDAL, Apple Music or your own server, with Trackhop. Free and open source, no account.
---

# 1001 Albums Generator (preview)

[1001 Albums Generator](https://1001albumsgenerator.com) gives you one album a day from the book
*1001 Albums You Must Hear Before You Die*. Trackhop reads your project's history, **Albums so far**,
as a list of albums, so a sync can keep them in your saved albums on a service that has them.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker).
It reads the project's public page data, once per run; no sign-in, no key. Read only: nothing is ever
written to your project.

## Connect it

1. In Trackhop open **Services**, add **1001 Albums Generator**.
2. Enter your project name: the end of your page address (`1001albumsgenerator.com/yourname`), or
   paste the link.

## Good to know

- The source is **Albums so far**: the albums you were given, oldest first, each once. Today's
  album is not in it until the project moves on.
- As a target pick a service that has saved albums (Spotify, TIDAL, Apple Music, Navidrome, Jellyfin;
  Deezer only through its official API), choosing its **Saved albums**.
- A project is public by design: anyone who knows its name can read the same list.

[Back to the guide](./)
