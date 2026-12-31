---
title: "Web plugins: ready-made playlists for any service"
description: "Add songs by year, country or genre, film music, song contests and covers to Trackhop as playlists, and sync them to Spotify, TIDAL, Apple Music, YouTube Music or your own server. Free, in the GitHub and F-Droid app, Desktop and Docker."
bridge: false
---

# Web plugins

A **web plugin** gives Trackhop playlists it does not have by itself. You add it once, then its playlists are a
source like any other: read them, or keep one in sync on the service you use.

It is an address on the web that answers with lists of songs. Trackhop reads those answers and never runs a
plugin's code. Each one asks before it does anything, and you can take it away whenever you like.

**Where:** Android, Desktop and Docker, from version 2.6.0. The versions from Google Play, AppGallery and the Microsoft
Store list the official ones; any other is added there by its address.

## The first ones

They are made by Trackhop from open data (Wikidata and MusicBrainz), new every week, with no account.

| Plugin | What is in it |
|---|---|
| Songs by year | The best known songs of every year since 1956, and of every decade |
| Songs by genre and language | 38 genres, Christmas, and 14 languages |
| Songs by country and region | 65 countries and regions |
| On this day in music | Songs first published on each day of the year, and this week's playlist |
| Song contests | Eurovision since 1956, by year and by country; Sanremo, Melodifestivalen, and the winners |
| Soundtracks | The music of films, TV series and games |
| Songs and their covers | A famous song by who made it, then by others who recorded it |

The whole list is on the [plugins page](/plugins).

## Add one

**In the app:** *Settings › Web plugins*, choose one from the list. A sheet says who made it, which address answers and
what it asks for: tick what you allow, then *Allow*.

**On Desktop and Docker:** *Settings › Plugins*, *Add* next to its name; or in a terminal
`trackhop plugins add <id>`. On a server used by several people only the admin adds plugins.

Then make a [new sync](sync-playlists): the plugin is among the sources. Choose one of its playlists, and where it goes.

## Add one that is not in the list

Paste its address under *Add by address*. Trackhop has not looked at it, and the sheet says so: add only what comes from
somebody you trust. Do you want to make one? A folder of files on a free web site is enough:
[write a plugin](https://github.com/xlollx/trackhop-plugins/blob/main/docs/write-a-plugin.md).

## What a plugin gets to know

- **Its own playlists:** only that somebody asked for them. Your internet address is seen by the site that hosts it, as with any site.
- **Links, search:** only if you allow them. It is sent the link you paste, or the title and artists of the song you look for.
- **Never:** your accounts, your sessions, your other playlists. A key you give to a plugin goes to that plugin's address alone.

The list of plugins is a file on GitHub Pages, signed: one that was changed on the way is not used. Trackhop asks for it
when you open the page, and once a day while you have a plugin. One taken out of the list stops by itself.

## If something is not right

- **"The plugin list could not be reached":** there is no connection. What you already added goes on working, as long as its address answers.
- **A sync says the plugin did not answer:** nothing is removed from your playlist. It tries again at the next run.
- **After restoring a backup** plugins come back switched off: open the page and allow each one again.
