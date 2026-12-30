---
title: "Playlist time machine: see how a playlist was, and go back"
description: "Songs missing from a playlist? See how it was at earlier dates, what came and what left, and put the songs back or make a copy as it was."
---

# Playlist time machine

A song is gone from a playlist and you do not know since when, or a playlist was changed and you liked
it better before. **Trackhop** (since 2.6) notes how your playlists were, shows what came and what left
between two dates, and offers a way back.

## See how a playlist was

1. **Tools › Playlist time machine**, on the phone or on [Desktop and Docker](docker).
2. Choose the playlist, then a date.
3. **Compare with** another date, or with **Now**: *Left since* and *Came since* list the songs.

## Go back

| Choice | What it does |
|---|---|
| **Put back the songs that left** | Adds them again, at the end. Nothing is removed. |
| **Make a copy as it was** | A new private playlist. The one you have stays as it is. |
| **Put it all back as it was** | The songs that left come back and those that came since are removed. The question says how many. |

Before anything is written, Trackhop reads the playlist as it is now. It says which syncs would undo the
change at their next run, or take it to other playlists. When a service does not give the whole playlist,
nothing in it is touched: you can only make a copy.

## What it can and cannot see

- **It starts from now.** A playlist is noted when a sync, a copy or a backup reads it, from version 2.6
  on. It cannot tell how a playlist was before that, except from the copies made before big syncs and
  the dated backup files you already have.
- A change made and undone between two readings is not seen.
- A song its service no longer has cannot be put back: it is named.
- When some songs come back at the end of the playlist and not in their old place, the result says so.
- Somebody else's playlist can only be copied.

## What it keeps

Only the differences, on your phone or on your server, for **90 days**. You can choose 30 days, a year or
off, which deletes them. No request is made to a service for it. When the room for the versions is
full, the older ones go first and the page says so. The versions are not in the backups.

*Songs a service swapped* ([how it works](swapped-songs)) compares with these versions, so it needs the
time machine on. Turning it off also deletes the copies that [Where is this song?](where-is-this-song)
looks in.

From a script: `trackhop timemachine` ([command line](cli)) or `/api/v1/timemachine` ([API](docker#api)).

[How to undo a sync](undo-a-sync) · [Back up all your playlists](backup-spotify-playlists) · [Back to the guide](./)
