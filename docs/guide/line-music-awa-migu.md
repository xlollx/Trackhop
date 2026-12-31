---
title: LINE MUSIC, AWA and Migu Music playlists to Spotify, Apple Music or YouTube Music
description: Copy a public LINE MUSIC, AWA or Migu Music (咪咕音乐) playlist to Spotify, Apple Music, YouTube Music, TIDAL or your own server with Trackhop, from its link, with no account there. Free and open source.
---

# LINE MUSIC, AWA and Migu Music: public playlists as a source

LINE MUSIC and AWA (Japan) and Migu Music (咪咕音乐, China) have no official interface for apps like
Trackhop. The link of a **public playlist** is enough: it becomes the source of a sync towards any
other service, with no account on their side.

In the GitHub and F-Droid builds of the app, in Docker and in Trackhop Desktop downloaded from this
site. The builds in the stores do not have them.

## Use a link

1. Copy the playlist's link from the service's app or site:
   - LINE MUSIC: `https://music.line.me/webapp/playlist/…`;
   - AWA: `https://s.awa.fm/playlist/…`;
   - Migu Music: `https://music.migu.cn/v5/#/playlist?playlistId=…`, the older
     `https://music.migu.cn/v3/music/playlist/…`, or the link the app shares
     (`https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=…`).
2. In Trackhop, start a new sync and paste it as the source, or share it to Trackhop from the other
   app. On the [server](docker) and in Trackhop Desktop, pick the service as the source and paste the
   link in the next step.
3. Pick the destination and sync as usual, by hand or on a schedule.

## What to expect

- **Read-only.** Nothing is ever written there, and Trackhop never asks for an account.
- **Matching** is by title and artist, and by length on AWA and Migu Music (LINE MUSIC does not give
  it); there is no ISRC. Simplified and traditional Chinese characters are the same to Trackhop. A
  song whose title is written in another alphabet on the destination can end up in the review screen,
  where you pick the right one.
- **AWA gives the first 200 songs** of a playlist: its page lists no more. The report says how many
  are missing, and a sync that removes takes nothing off because of them.
- **Songs no longer played there** are listed anyway, and still looked for on the destination.

## When it fails

- *"This … playlist is private or doesn't exist: only public links work"*: the playlist is private,
  was deleted, or the link is mistyped.
- *"… changed its site; Trackhop needs an update"*: Trackhop reads the link the way the site's own
  pages do, not through an official interface, and the site changed something. Update Trackhop when a
  new version is out, or [report it](reporting-a-problem).

[Back to the guide](./)
