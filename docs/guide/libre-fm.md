---
bridge: false
title: Libre.fm loved tracks to Spotify, YouTube Music or any service
description: Use the loved and recent tracks of a Libre.fm profile as the source of a sync, and love tracks on Libre.fm from any service, with Trackhop. No key needed. Free and open source.
---

# Libre.fm (preview)

[Libre.fm](https://libre.fm) is the free, open scrobbling service that runs GNU FM. It speaks the same
Audioscrobbler 2.0 API as Last.fm, so Trackhop reads it with the same code, at `https://libre.fm/2.0/`.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker). Only
the official API, and no key to ask for: Libre.fm takes any API key, so Trackhop sends a placeholder
that only says the client is Trackhop.

## Connect it

1. In Trackhop open **Services**, add **Libre.fm**.
2. Enter your Libre.fm user name. To **only read**, leave the password empty (the profile must be
   public).
3. To **love tracks** on Libre.fm too, enter the password. It is used once, to get a session, and is
   not kept: Trackhop sends Libre.fm the Audioscrobbler `authToken` (a hash of the user name and the
   hashed password), never the password itself, and keeps only the session key it gives back.

## What works

| | |
|---|---|
| Your **loved tracks** as a source | Yes |
| Your **recent tracks** (the latest 200 scrobbles) as a source | Yes |
| **Loved tracks** as a target (love and unlove, from any service's liked songs) | Yes, with the password |
| Playlists | No: Libre.fm has none |
| Most played tracks of a period, Wrapped | No: not served by GNU FM |

## Good to know

- Libre.fm and a GNU FM server of your own share the API; only Libre.fm itself is offered here.
- Tracks are matched by title and artists (no ISRC); a loved track with a MusicBrainz id keeps it.
- It is marked **preview**: written on the documented API and tested against sample answers, not yet
  against many real accounts. If something does not behave as written here,
  [report it](reporting-a-problem).

## When it fails

- *"Libre.fm: …"*: Libre.fm's own message, for example an unknown user name.
- *"To love tracks, connect Libre.fm again with your password too"*: the account was connected with the
  user name only; open it in Services and connect again with the password.
- *"Libre.fm ended the session"*: connect again with the password.

See also: [Last.fm and ListenBrainz in the README](https://github.com/xlollx/Trackhop#readme), [Maloja](maloja).

[Back to the guide](./)
