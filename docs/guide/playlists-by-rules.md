---
title: "Playlists by rules: smart playlists across your music services"
description: "Make a smart playlist from lists on any service: put them together, leave others out, keep only the songs that pass your rules, and a sync keeps it up to date."
---

# Playlists by rules

A playlist by rules takes the songs of lists you already have, keeps the ones that pass your rules, and
a sync keeps the result up to date on any service. In **Tools › Playlists by rules**, on the phone and
on [Desktop and Docker](docker), since version 2.6.

In a hurry? Five come ready: [Playlists that make themselves](playlists-that-make-themselves).

## Make one

1. **New playlist by rules**, and a name.
2. **Songs of**: the lists to take from, on any service. In *any* of them, or only the songs that are in
   *all* of them. The same song on two services goes in once.
3. **Less the songs of**: lists whose songs are left out. 20 lists at most in all.
4. **Only songs that match**: the rules, below.
5. Look at what comes out, then save.
6. **Send to a service…** makes a sync that runs every day. New songs that pass the rules are added there,
   and those that no longer pass are removed. You can change how often in the sync.

## The rules

| Rule | Good to know |
|---|---|
| By these artists, not by these artists | Several, separated by commas |
| Genre | Known for Apple Music, Navidrome and other Subsonic servers, Jellyfin, Synology and files. The other services do not say it |
| Year, from and to | The year of the album, as the service gives it: a remaster has its own |
| Added in the last days | Where a service gives no date, Trackhop goes by the day it first saw the song in the list |
| Only explicit, or no explicit | As the service marks the song |
| Only Christmas songs, or none | Told by the title, the album or the genre, in many languages. A song that says it in none of them is not found |
| Order, and at most so many songs | By date added, year, artist, title or tempo, or as in the lists. Only your own files and servers say the tempo (an iTunes library, a rekordbox collection, a CSV with a *bpm* column, Navidrome and other OpenSubsonic servers, StepMania); songs without it go last |

## When a service does not say

A song without a year, a genre or a date can be neither in nor out for sure. It is **left out and
named**, or **kept and named** if you prefer: never dropped in silence. The preview and each run's report
list these songs.

## When a list is not read whole

Nothing is added and nothing is removed, and the report says which list it was. The same when a list
that had songs suddenly comes empty. The next run tries again.

The result cannot be sent into a playlist that the rules themselves read, and Trackhop says so.

## In a merge

**New playlist from… › Merge**, with **Keep it up to date** ticked, makes a playlist by rules and its sync
in one step: [Merge playlists every week, by itself](merge-playlists-remove-duplicates#merge-playlists-every-week-by-itself).

## On another phone or server, or for a friend

**Save the rules as a file**, on the page of a playlist by rules, writes the rules and the names of the lists:
never an account or a sign-in. **Open rules from a file** reads it on another phone, on Desktop or on Docker.

A list that is not there is marked **To choose**: pick one of yours in its place, or take it out. Nothing is
kept until you press **Save**, and no sync is made for you.

From a script: `trackhop rules` ([command line](cli)) or `/api/v1/rules` ([API](docker#api)).

[Back to the guide](./)
