---
title: "How to undo a playlist sync: get your songs back"
description: "A sync removed songs, or added ones you did not want? Stop it, put the removed songs back, or bring the whole playlist back to an earlier date."
---

# How to undo a sync

A sync removed songs you wanted, or filled a playlist with songs you did not. In **Trackhop** you can go
back. Start with the first step, then choose the case that looks like yours.

## First: stop the sync

If the sync runs again, it may repeat what you are about to undo. The first way below can pause it for you.
For the others, open the sync, turn off **Enabled** and save. It stays in the list, and you can turn it on again when it is set the way you want.

## Put the playlist back as it was before that sync

Since 2.6, before every sync that changes a playlist, Trackhop keeps a copy of it. This is the shortest way back,
whether the sync added songs, removed them or both.

1. On the phone, open *Settings › Advanced › Log* and find the run. On [Desktop and Docker](docker), open the
   sync's page. For a multi sync, open *What the last sync did here* on the playlist.
2. Choose **Before this sync…**. The page lists the songs **to put back** and those **to take out**. Nothing is
   written yet.
3. Choose **Put it back as it was before this sync** and confirm. **Pause these syncs first** is on, so that the
   sync does not make the same changes again: turn it on again when it is set the way you want.

If those syncs are still off later, the *Syncs* page says so, with a button to turn them on and one to leave them off.
When Trackhop on another device syncs the same playlist, pause it there too: it may make the same changes again.

Sometimes nothing can be taken out: when the sync could not read every song of the playlist, or the service does not
say how many there are and the last ones may be missing from the copy. Trackhop then says so, and offers only to put
back what is missing or to make a copy.

Everything that changed in the playlist after that moment is undone, also what you changed yourself. The last 5
copies of each playlist are kept. When the copy is gone, the page offers the nearest older version and says from
when it is. For runs made before 2.6 there is no copy: use the [time machine](playlist-time-machine), if it has a
version from then.

## The sync removed songs

This happens with [mirror removals](sync-playlists#what-a-sync-does) on. To bring back only those songs, and
keep the ones the sync added:

1. On the phone, open *Settings › Advanced › Log*. It keeps the last 200 runs.
2. Find the run and tap **Restore … removed**.

On [Desktop and Docker](docker), open the run's review and press **Put them back**.

The songs go back at the end of the playlist, and nothing else is touched.

## Go back to an earlier date

Use the [Playlist time machine](playlist-time-machine), which notes how a playlist was each time a sync or a
backup reads it.

1. Open *Tools › Playlist time machine* and choose the playlist the sync wrote to.
2. Choose the date before the sync, and compare it with **Now**: you see what left and what came.
3. Choose a way back:
   - **Put back the songs that left**: adds only. The songs the sync added stay.
   - **Make a copy as it was**: a new private playlist. The one you have stays as it is.
   - **Put it all back as it was**: the songs that left come back, and those that came since are removed.
     Trackhop says how many before it does it.

The versions are kept for 90 days, unless you chose another time.

## It was a big sync

Before a sync that adds or removes 100 songs or more, a new multi sync or a transfer of many playlists,
Trackhop saves the playlists and library of the destination as they were. You find these copies in
*Tools › Backup & restore*, under **Copies before big syncs**.

Restoring one only adds: missing liked songs, albums and artists go back, and a playlist that is gone or
has changed is made again as a private copy. Nothing is deleted.

## A playlist you put in order

*Put in order* keeps the order of before: open it again on that playlist, and *Go back to the order of…* is at the top
([how it works](sort-playlist-alphabetically#put-the-playlist-itself-in-order)).

## Only one song is wrong

Open the sync's review. **Change** puts another song in its place, and Trackhop remembers your choice for the
next runs.

## What cannot be undone

- A playlist you deleted on the service, if Trackhop never read it. If it did, the time machine can make it
  again as a copy.
- A song the service no longer has. Trackhop names it.
- The exact place of every song: on some services the songs that come back go to the end.
- Changes older than the versions kept, or made while the time machine and the copies were off.

## To be safer next time

- Look at the **preview** before the first run: it shows what will be added and removed, and changes nothing.
- Leave mirror removals off if the target has songs of its own.
- Turn on [automatic backups](backup-spotify-playlists): dated files of every playlist, in a folder you choose.

A run that would remove a large part of a playlist stops by itself and
[asks you first](troubleshooting#a-sync-wants-to-remove-many-tracks).

[Playlist time machine](playlist-time-machine) · [Keep playlists in sync](sync-playlists) · [Back to the guide](./)
