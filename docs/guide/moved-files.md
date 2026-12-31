---
title: "Playlists and favourites lost after moving music files? Put them back"
description: "Renamed, moved or converted the files of your Navidrome, Jellyfin, Emby or Plex server and its playlists lost songs? Trackhop finds them and puts them back."
---

# After tidying your files

You rename, move or convert the music files of your own server. For the server they are new songs with new ids, so
its playlists and its favourites lose the old ones. **Trackhop** finds the same songs again from what it knew before,
shows them to you, and puts them back.

It works on personal servers whose songs change with their files: Navidrome and the other Subsonic servers, Jellyfin,
Emby and Plex. Some servers recognise a moved file by themselves: then there is nothing to put back, and the tool says so.

## Before you touch the files

Open *Tools*, choose your server, then **After tidying your files** and **Copy playlists and favourites now**. It keeps a
dated copy of every playlist, the favourites and the saved albums and artists. Nothing is written on the server.

Too late for a copy? Trackhop may still know enough: it notes how playlists were as your syncs read them
([the playlist time machine](playlist-time-machine)). A playlist it never read cannot be put right.

## When the server has read the files again

1. Let the server finish its scan. While it is still reading, the tool asks you to wait.
2. Choose **Look for lost songs**. It only reads. For each playlist and for the favourites you see the songs that went
   with the files, and the same song on the server now.
3. The sure ones are ticked. One marked *Perhaps* has another length or album: tick it if it is the right one.
   *Possible files: 2* means that more than one file is that song (the same file in two folders, say): none is ticked,
   and ticking it puts back the closest, the one written there.
4. Choose **Put back** and confirm. The songs go back to their old places in the playlist; if you changed the order
   since, they go to the end. Nothing is removed.

Songs still on the server under their old id were taken out by somebody: they stay out, and the page says how many.
A playlist that is no longer on the server is made again only if you tick its songs.

**Lists as they were** goes back to one of your copies instead of the last version before the files moved: useful when
you tidied for weeks.

A playlist written by a sync repairs itself at the sync's next run; you can put it right here too. Star ratings and play
counts are not restored.

## Not what you wanted?

How each playlist was just before is in the [playlist time machine](playlist-time-machine): open it and go back.

## From the command line and the API

`trackhop moved copy <server>` before, `trackhop moved <server>` after, then `trackhop moved put <server> all --yes`
([the command](cli)). The API has the same under `/api/v1/services/{service}/moved` ([API](docker#api)).

[How to undo a sync](undo-a-sync) · [Back to the guide](./)
