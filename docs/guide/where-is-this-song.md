---
title: "Where is this song? Find it in all your playlists, on every service"
description: "Type a title and see which of your playlists have the song, on Spotify, YouTube Music, Apple Music, Deezer, TIDAL and your own server, then add it where it is missing or take it out."
---

# Where is this song?

"I know I have it somewhere." Each service searches only its own playlists, and some not even those.
**Trackhop** looks in all your playlists at once, on every service you have connected.

## Ask

- **Tools › Where is this song?**, and type a title, an artist, or some of their words.
- Or share a song to Trackhop from any music app: the sheet says at once in how many of your
  playlists it is, and **Is it in my playlists?** opens the answer.

The answer lists each playlist that has the song, with its place in it. A live version, a remix or
another take is marked **Another version**. Below, **Where it's missing** lists the playlists that go
with those, such as the copy of the same playlist on another service, and lack the song.

## Add it, or take it out

Both start with a question, and before asking Trackhop reads that playlist as it is now:

- **Remove** takes out that one song. If a sync writes into that playlist, the question says that it
  may put the song back; if a sync carries removals to other playlists, it says which one.
  Some services can only take out every copy of a song at once: then that is said too.
- **Add** looks for the same song on that playlist's service, and adds it only if it is surely the
  same. **In another playlist…** lets you choose the song and the playlist yourself.

## Why it answers at once

The search asks nothing of your services. It looks in what Trackhop has already read, while syncing
or backing up, and says how fresh that is: *read today*, *read 5 days ago*. **Read the playlists
again** brings all of them up to date. On YouTube this takes a part of the day's quota, which is
said first and never goes past a fifth of it: what is left waits for the next time.

These copies stay on your phone or on your server. They are not in the backups, and turning off the
[time machine](playlist-time-machine) deletes them.

On [Desktop and Docker](docker) it is the same page, under Tools; from a script, `trackhop where`
([command line](cli)).
