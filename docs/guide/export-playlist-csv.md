---
title: Export a Spotify or YouTube Music playlist to CSV or M3U
description: Save any playlist from Spotify, YouTube Music, Apple Music, TIDAL or Deezer as CSV, M3U, XSPF or JSON, and back up all your playlists on a schedule. Free and open source.
i18n: export-playlist-csv
---

# Export a playlist to CSV or M3U

Trackhop saves a playlist from any connected service as a file you keep: **CSV** for a spreadsheet,
**M3U** or **XSPF** for a music player, **JSON** for scripts. It also backs up **all** your
playlists at once, by hand or on a schedule, so you are never one deleted account away from losing
them.

## Export one playlist

1. Connect the service (*Accounts → Add connector*): Spotify, YouTube Music, Apple Music, TIDAL,
   Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Tools → Export a playlist*, pick the playlist and the format, and save the file wherever you
   like (phone storage, Drive, Nextcloud…).

An **OPML** file of podcasts from AntennaPod, Pocket Casts or Podcast Addict imports like a
playlist file, and a sync to *Followed podcasts* on Spotify or Deezer follows its shows there.
Your followed podcasts export as OPML too; when a service does not
give a show's feed, it is looked up in Apple's public podcast directory.

## Back up everything

*Tools → Backup & restore → Back up all playlists now* saves every playlist and your liked songs of
every connected service as dated files, keeping the last versions of each. Choose a folder and a
schedule and it happens by itself, with the files copied to a folder outside the phone.

The same page saves your whole Trackhop set-up (syncs, settings, the matches you chose) to one
`.trackhop` file, to restore on a new phone or in [Trackhop Desktop](desktop).

## And back in

A CSV, M3U, XSPF, JSPF, WPL/ZPL, iTunes XML, rekordbox XML, JSON or plain-text list can also be the **source** of a sync:
*Tools → File playlists → Import file*, then sync it to any service. That is how you move a playlist
from a service Trackhop cannot reach, or restore one from a backup.

Personal exports are recognised by their content, whatever the file is called: the **Shazam** CSV
("My Shazam tracks", with or without the "Shazam Library" line above the header), an **Exportify**
CSV (title, artists, album, length and ISRC are kept) and **JSPF** (the JSON playlists ListenBrainz
uses; length and ISRC are read too). JSPF is also an export format.

A file of any size works: a big Apple Music/iTunes library or playlist file is read a piece at a time,
with its progress, and a library (or a rekordbox collection) then lists its playlists for you to tick,
each becoming a list of its own. A file cut short is refused, never half read.

**From another Android app** (since 2.6): the backup that InnerTune, OuterTune, Metrolist, ViMusic,
RiMusic, SimpMusic, LibreTube, Grayjay or NewPipe makes of itself opens in the same place. Make it in that app (*Settings › Backup and
restore* or the like), choose the file as it is, and tick the playlists to take, the liked songs too.
Each becomes a list of its own, and a sync to YouTube Music uses the very same videos. The backup is
only read; what you listened to or searched for is not looked at. From Grayjay it is the file of
*Export Data*; the songs of LibreTube and Grayjay are videos, so their title and channel stand for the
song and the artist.

**To Grayjay** (since 2.6): *File playlists › Other apps › Playlists for Grayjay* saves the playlists
you choose, of any service, in a file Grayjay imports (*Settings › Import Data*, with its YouTube
source on; say yes when it asks about stores). It adds them to what Grayjay has. Grayjay looks up every
video while it imports, so leave it open with long playlists; the same file twice adds them twice. The
file follows the format in Grayjay's public source: we have not tried it in every version of the app.

**The playlist changed? Update it from the new file** (since 2.6): *Update from file*, in each list's ⋮
menu (on Desktop and Docker, the link next to each file), puts the songs and the order of a newer file
in the place of the old ones. It stays the same playlist, so its syncs, groups, matches and ignored
songs go on, and nothing has to be shared again. You first see what would change (added, removed, the
same) and nothing is written until you say so; *Undo the last update* takes it back. An empty file, or
one cut short, changes nothing; a file with none of the playlist's songs, or that would take many out,
is asked about. Importing a file named like a list you have asks too: update that one, or make a new
one. The songs that leave the list leave the other services only where a sync removes songs too, and
when they are many that sync waits for your OK in its preview, as ever.

### Watch a folder {#watched-folder}

If another program writes your playlist files (a player, Syncthing, a script), let Trackhop follow
them (since 2.6): *File playlists → Watched folder*. It is off until you choose a folder.

- Each playlist file right in the folder becomes a File playlist, and when the file changes its
  playlist is updated as with *Update from file*, with the same *Undo the last update*. A sync that
  starts from the playlist takes the changes at its next run.
- **Nothing is emptied by itself.** A file that is empty, cut short or unreadable changes nothing. One
  that has none of the playlist's songs, or that would take many out, waits for your answer: a notice
  opens the same page that shows what would change. So does a new file named like a playlist you
  already have, and a file whose playlist was changed here in the meantime, by you or by a sync.
- A file is read only once it has stopped changing for a few seconds. A file that is gone is told once,
  and its playlist stays. A playlist you delete does not come back when its file changes.
- The folder is only read, never written to. Folders inside it, links, hidden files,
  the `.sync-conflict-` copies of Syncthing, files over 16 MB,
  the lists Trackhop itself writes and libraries with several playlists are left out: import those by
  hand. Up to 500 files are followed.

A player that exports its playlists by itself, such as MusicBee (also in Wine), can write them straight
into the folder as `.m3u8` files: Windows paths are read too, and a file written again without a change
does nothing. Export the playlists all in one folder, not in folders inside it.

Where: on **Android** you pick the folder in the system's picker, and it is looked at before each
scheduled sync and when you open *File playlists*. On **Desktop** and **Docker** it is a folder of that
computer, looked at every minute; with Docker, mount it first, read-only is enough
(`-v /srv/playlists:/playlists:ro`), then write `/playlists` on the page. With the **Flatpak**, open the folder to
Trackhop first, only for reading, and start it again: `flatpak override --user
--filesystem=/path/of/the/folder:ro io.github.xlollx.Trackhop`. On a server shared by several
people, each may watch only a folder named like their own user name (`/playlists/anna`). The
**iPhone** app cannot: iOS lets no app look at a folder of yours by itself. Use *Update from file* there,
or a watched folder on your own server or computer.

Once imported, *Send to a service* turns a list into the source of a new sync, with the first
service that can make playlists as the target: it is offered right after an import or a pasted list,
and in each list's ⋮ menu. On Desktop and Docker it is the *Send to a service* link next to each file.

To tidy up, hold a list to select several (*Select shown* takes every list on screen), then *Export
to a folder* in the format you choose, or delete them at once. On Desktop and Docker, tick the files
and download them as one `.zip` or delete them.

M3U, PLS and text files often carry only a name per track. "Artist - Title" is read as it is
written; names in three parts, "Artist - Album - Title", are read that way when most lines of the
file have three parts, so an occasional "Song - Radio Edit" stays part of the title. To choose it
yourself: the File card's ⋮ menu › *Track names in files* in the app, or the choice under the upload
button on Desktop and Docker. It applies to the next import: import a file again to read it anew.

An M3U that lists only file paths is read from its folders: the artist is the folder below *Music*
(folders in between, such as a discography, are skipped), the album the folder of the file (a
*Disc 1* folder counts as the album above it; a year before the name, "1977 - ", is left out).

For any other layout, write your own patterns (*Your own patterns…* in the same menu, or under the
upload button): one per line, tried in order, matched against the end of the path or name (the
file's extension left out), so the folders above do not need writing. A line none of them reads is
read as usual.

- `{artist}`, `{album}`, `{title}` (needed), `{albumartist}`, `{composer}`, `{genre}` and `{year}`
  are read (composer, genre and year are kept with the song, in the File playlist's CSV); any other
  `{name}`, such as `{track}` or `{disc}`, is skipped, as is `*` (any text) and `**/` (any number
  of folders).
- `[ … ]` is an optional part (`\[` and `\]` are brackets); `/` goes between folders.
- Spaces match spaces or underscores, a dash matches -, – or — with or without spaces, capitals do
  not matter, and a placeholder written twice is read the first time.

```
{artist}/{album}/{track} {title}
Music/{artist}/**/{year} - {album}/[Disc {disc}/]{track} {title}
{artist}/{album}/{artist} - {title}
{artist} - {title}[ ({year})]
{title} ({artist})
```

With `**/` between the artist and the album, start from the folder above the artist (`Music/`),
or the first folder of the path is read as the artist. Or a regular expression after `re:` with
named groups, such as `re:^(?<artist>.+?) _ (?<title>.+)$`. To check them, paste a line from your
file under *Try a line from your file* (the app shows at once what it reads; on Desktop and Docker,
*Try the patterns*).

[Getting started](getting-started) · [All guide pages](./)
