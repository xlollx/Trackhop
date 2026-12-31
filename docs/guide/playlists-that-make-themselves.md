---
title: "Playlists that make themselves: Discover Weekly without songs you already have, and more"
description: "Ready-made smart playlists: Discover Weekly with only new songs, several playlists in one that stays up to date, your likes of the last 90 days or all of them by date, a playlist without explicit songs."
---

# Playlists that make themselves

A [playlist by rules](playlists-by-rules) takes the songs of the lists you choose, keeps the ones that pass the rules, and a
sync keeps the result up to date. Six of them come ready: **Tools › Playlists by rules › Playlists
that make themselves**.

| Ready-made | What you choose |
|---|---|
| **Discover Weekly, only the songs you don't have** | What you already have: your liked songs, and any playlist. Those songs are left out. |
| **Several playlists in one, always up to date** | Two playlists or more, on any service. Each song goes in once. |
| **Liked songs of the last 90 days** | Nothing. The latest on top; the old ones leave by themselves. |
| **All my likes in a playlist, by date** | Nothing. The Liked songs of every service you have connected, each song once, the latest on top. |
| **A playlist without some artists** | The playlist. It starts from the artists you blocked; add others. |
| **A playlist without explicit songs** | The playlist. A song whose service does not say is left out, and named. |

Choose the playlists, look at what comes out, change any rule you like, and **Save**. Then **Send to
a service…** makes the sync that fills a real playlist, on any service.

## All your likes, by date

A sync between the Liked songs of two services writes the new likes from the oldest to the newest, by
the day you liked them, so a first copy into an empty list is in order everywhere. Into a list that
already has songs it depends on the service:

- **TIDAL** takes the day of a like: each song goes in where it belongs, among those already there.
- **Spotify** gives that call only to its Business apps. Trackhop tries it once with your key; when it
  is refused, new likes go on top, in the order you liked them.
- The **other services** do not let apps say when a song was liked: new likes go on top too.

Trackhop never takes a like off to put it back in another place: its date, and what the service
learnt from it, would be lost.

What works everywhere is a playlist: under the options of a sync from Liked songs to Liked songs,
press **All my likes in a playlist, by date**. Trackhop makes the playlist on that service, with the
likes of all your services, and keeps it up to date every day. The latest is on top where the service
lets songs be moved, up to 1,500 songs; elsewhere the latest is at the end. A song liked on two
services has the first of its two days. Some services do not say when a song was liked (a media
server such as Jellyfin gives the day of the file): their older likes go together at the far end, and the new ones have the day
Trackhop first saw them.

## Discover Weekly

Spotify does not let its official connection read the playlists it makes itself. Where your connection
cannot read Discover Weekly, the card is at the end of the list and says so, before you choose anything.
YouTube Music has *Discover Mix* and Apple Music *New Music Mix*: the card shows up there too, when
Trackhop can read them.

If Discover Weekly is not found, open it in the service's app and add it to your library first.

On [Desktop and Docker](docker) it is the same page, under Tools; from a script, `trackhop rules recipes`
and `trackhop rules make`, or `trackhop rules likes <service>` for all your likes by date ([command line](cli)).
