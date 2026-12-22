---
title: Turn a text list of songs into a playlist
description: Paste lines such as Artist - Title from a note, a chat or a web page and get a playlist file (CSV, M3U or XSPF), or a playlist on Spotify, YouTube Music, Apple Music and more with the app. Free and open source.
i18n: text-list
---

# Turn a text list into a playlist

A list of songs in a note, a chat, an email, a forum post or a web page is only text. Paste it into
Trackhop's page and it becomes a playlist file you can keep or import; the app turns the same list
into a playlist on the service you use.

## How do I make a playlist from a list of songs?

1. Open [Text to playlist](/text-to-playlist) and **paste your list**, one song to a line.
2. Look at **how each line was read**: the artist and the title of every row, ready to edit.
3. Fix what needs it (below), give the playlist a name and **download** it as CSV, M3U or XSPF
   (JSPF, WPL, ZPL and a plain list too).

The text is read on the page and is not uploaded.

## Which lines does it understand?

- **Artist - Title**, with a hyphen, an en dash or an em dash. If your list is "Title - Artist",
  choose *The title comes first* under the box and the same text is read the other way.
- **Title by Artist**, also when the title has a "by" in it: "Stand by Me by Ben E. King" is read as
  that song.
- **Two columns** pasted from a spreadsheet: artist, title and, if you have it, the album.
- **Numbered and bulleted lists**: the numbers (1. 2) #3), the bullets, the quotes and the bold marks
  around a line are left out. Headings such as "# Road trip" and lines made of dashes are skipped.
- **Several artists**: write *feat.* or put a semicolon between them. A name that has an "&", a comma
  or a slash in it, such as Simon & Garfunkel, AC/DC or Earth, Wind & Fire, stays as you typed it.

## What the marks on a row mean

- **Looks right**: an artist and a title were found.
- **Check**: the line was read as "Title by Artist", which can be wrong when the title has a "by" in
  it. Look at it once; editing the row clears the mark.
- **Add an artist**: the line had a title and nothing else. Type the artist in the row, or remove
  the row with the cross.

*Show only the rows to check* hides the rest, so a long list is quick to go through.

## In the app, on a service

The app does the last step for you. Share the text to Trackhop, or open *Accounts › File › Paste a
list* (on Desktop and Docker, *Services › File*): the "Artist - Title" lines become a **File playlist**, and *Send to a service* makes a
playlist of it on a service you have connected (Spotify, YouTube Music, Apple Music, TIDAL, Deezer
and the others), each song found the way a sync finds songs. More about files and lists in
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in).

## Already have a file?

A CSV, M3U or playlist exported from somewhere else does not need retyping:
[Convert a playlist file](/convert) turns it into another format, and
[Reorder a playlist](/reorder) puts it in another order ([how](sort-playlist-alphabetically)).
