---
title: "Who made this song? Its writers and producers, and your other songs with them"
description: "See who wrote, produced and mixed a song, from MusicBrainz, and which other songs in your own playlists they worked on, on every service. Free, in the Trackhop app and on Desktop and Docker."
---

# Who made this song?

The singer's name is on every song. Who wrote it, who produced it and who mixed it often is not, and
few services let you go from there to the rest of your music.

## Ask

- **Discover › Who made this song?**, and type a title or an artist. Your own playlists are looked in
  first; **Look for these words on MusicBrainz** finds any other song.
- From a song: the **⋮** menu of its row in a playlist, **Where is this song?**, or a song shared to
  Trackhop from another app.

You get the people: songwriting, music, lyrics, production, mixing. Tap a name for **your other songs
with them**.

## Where the names come from

From [MusicBrainz](https://musicbrainz.org), an open music encyclopedia written by volunteers. Trackhop
asks it only about what you open, one request a second, and keeps the answer.

The song is found by its MusicBrainz id if your file has one, else by its ISRC (the code of the
recording), else by title and artist. In that last case the page says **Not certain** and lists other
recordings it could be: **It's this one** picks yours, and Trackhop remembers it.

- **Nobody is named?** The page says so, and opens MusicBrainz where you can add the names. A free
  account is enough, and the next person will find them.
- **The song is not there?** The same: a button opens the page to add it, with the title, the artist
  and the length filled in.
- **MusicBrainz did not answer?** That is said too. It is never taken for "nobody".

## Your other songs with somebody

Trackhop compares what MusicBrainz lists for that person with the playlists it has already read, on
every service. It reads no playlist for this.

Many songs share a title, so a song is listed only when its own credits name the person. The others
wait under **Check**: twenty at a time, one a second. Songs by the artists already in the list are
looked at first.

To bring the playlists up to date, use **Read the playlists again** in
[Where is this song?](where-is-this-song).

On [Desktop and Docker](docker) it is the same page, under Discover; from a script, `trackhop credits`
([command line](cli)); your AI agent has it too ([AI agents](ai-agents)).
