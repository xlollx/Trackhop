---
title: Playlists for rekordbox, Serato and Traktor, from your own files
description: Turn a playlist from any music service into a rekordbox XML, a Serato crate or a Traktor .nml made of the files you already have, and bring a played set back as a playlist. Free and open source.
---

# Playlists for your DJ program

Trackhop (since 2.6) works with the files of rekordbox, Serato and Traktor in both directions: a
playlist becomes a file your DJ program opens, and a set you played becomes a playlist on any service.
**It uses only the music files you already have. Nothing is downloaded**, and no tempo or key is
written: your DJ program works those out from the files.

## A playlist for your DJ program

**1. Let Trackhop know where your files are.** One of these is enough:

- Bring your library into *Tools › File playlists*: the Apple Music/iTunes library file, a
  rekordbox collection (XML), a Traktor collection (`.nml`), or an M3U of your music folder.
- Connect your own server: Navidrome or another Subsonic server, Jellyfin, Emby, Plex or Synology.
  Navidrome says where the files are only with **Report Real Path** turned on (*Settings › Players ›
  Trackhop*, after Trackhop has connected once).

**2. Open *Tools › For your DJ program*,** choose the service and the playlist, then *Look for my files*.
Trackhop says how many songs have a file of yours and lists the others. Another version of a song (live,
a remix) does not count as its file.

**3. Choose the program and save.** You get a `.zip` with the playlist and a text list of the songs
without a file. If the DJ computer has the same music in another folder, write both folders: the one
Trackhop knows (`/music`) and the one there (`D:/Music`, `/Users/dj/Music`, `/Volumes/USB/Music`).

| Program | File | Where it goes |
|---|---|---|
| rekordbox | `.xml` | In the preferences, choose it as the imported library (*rekordbox xml*); the playlist is then in the list on the left under *rekordbox xml*. |
| Serato | `.crate` | Close Serato, then put it in `_Serato_/Subcrates` on the disk the files are on. For the computer's own disk, that folder is in *Music*. Files on several disks: one crate for each, in a folder with the disk's name. |
| Traktor | `.nml` | Right-click *Playlists* and import it. On a Mac, Traktor writes the disk's name in every path: change *Macintosh HD* on Trackhop's page if yours has another name. |

A song whose path Trackhop knows only in part is left out until you write the folder it starts from: a
path is never guessed. Files on a network share (`\\server\music`) are left out: DJ programs know only disks.

*Serato and Traktor publish no description of their files: Trackhop writes the few parts that their own
files and other open programs agree on. Try a small playlist first, and keep the backup your DJ program
makes.*

## A set you played, as a playlist

Open the file in *Tools › File playlists*, then send the playlist to a service:

- **rekordbox**: a playlist or a history exported as text (`.txt`) or as M3U8, or the collection's XML.
  In the text, the columns must be in English (*Track Title*, *Artist*…).
- **Serato**: the history exported as `.csv` or `.txt`, or a `.crate`. A crate holds only file names: the
  names are read as `Artist - Title`.
- **Traktor**: an `.nml` playlist, the collection or a history file.

The songs keep the order you played them in.

## On Desktop and Docker

The same page is in *Tools*. From the command line, `trackhop dj <service> <playlist>` counts the songs
with a file, and `--format rekordbox|serato|traktor` saves the `.zip` ([all commands](cli)). From a script,
`POST /api/v1/tools/dj` ([API](docker#api)).

Engine DJ keeps its playlists in a database rather than in a file, so Trackhop does not write it.
