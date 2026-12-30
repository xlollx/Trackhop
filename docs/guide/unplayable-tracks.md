---
title: "The Unplayable tracks tool, service by service"
description: "What Trackhop's Unplayable tracks tool can check on Spotify, Apple Music, TIDAL, Deezer and YouTube Music, how it picks a replacement, and how to undo it."
---

# The Unplayable tracks tool

Every long-lived playlist collects a few greyed-out entries: a track pulled from the catalogue, one
the label stopped licensing in your country, one outside your plan, a YouTube video gone private.
The services show them and leave them there. Trackhop finds them and offers the same recording
under an id that plays.

## Where

Tools → pick the service → **Unplayable tracks**. Choose one playlist or all of yours (liked songs
included where the service has them) and tap **Check**. On Desktop and Docker the button is **Scan**, and the choices are *Replace with*,
*Remove it*, *Not now* and *Keep it, don't ask again*. A sure replacement is already selected; without one, *Not now* is.

## What it does

1. **Asks the service** which entries it can no longer play. Nothing is guessed from titles.
2. **Proposes a replacement** for each one, with the matching the sync uses: ISRC first, then
   title, artist and duration, with live, karaoke and sped-up versions penalised when the original
   is not one. A proposal the sync would accept on its own is pre-selected; a doubtful one waits
   for you. With a Spotify key of your own, where Spotify itself already plays another edition in the
   entry's place (its "relinking"), that edition is the proposal, pre-selected only when it is the
   same recording: a live version or a remix waits for you.
3. **Lets you decide**, entry by entry: accept the proposal, open the entry and search another
   version (or paste its link), or choose **Not now** (it stays, and the next check asks again), **Keep it,
   don't ask again** (it stays, out of the next checks; the list says how many there are, with **Ask me
   again**) or **Remove it** (it leaves the playlist).
4. **Applies everything in one go**, after a confirmation that says how many are replaced and how
   many removed (on Desktop and Docker one playlist at a time): each replacement is added, each dead
   entry removed, and in a Spotify, YouTube Music, TIDAL or Deezer playlist the replacement takes the
   dead entry's spot. With a Google key and on Apple Music it goes to the end.
5. **Can be undone**: what was removed and what was added is kept, and **Undo last fix** puts the
   removed entries back and takes the replacements out. In a Spotify, YouTube Music, TIDAL or Deezer
   playlist they go back to their old place; with a Google key and on Apple Music, to the end.
   When the service asks for a pause half way, what went in is finished and can be undone too; the
   rest stays on the page, to apply again later. While a fix or an undo runs, the page says what it
   is doing and the other buttons wait; you can leave the page, it goes on.
6. **Does not go round in circles**: after a fix in one of those playlists it reads the playlist again.
   If a version it put in does not play either, it says so on the entry and never proposes that one
   again for that song. A version you took out with an undo is offered, no longer chosen for you.

## Which services

| Service | Says what it cannot play | Note |
|---|---|---|
| Spotify | Yes | The reason (country, plan, explicit filter) only with a Spotify key of your own |
| Deezer | Yes | Only with a Deezer developer app you already have; the ordinary sign-in can't check |
| TIDAL | Yes | |
| Apple Music | Library playlists only | With a developer token, Apple's API cannot remove tracks: the playable version is added, the dead entry stays. The Apple ID sign-in replaces it. |
| YouTube Music with your own Google key | Private and deleted videos | Not among the liked songs. YouTube no longer gives their name, so Trackhop doesn't search for them: search the song yourself, or remove the entry |
| YouTube Music | Greyed-out entries | GitHub/F-Droid build, or the store builds with the Trackhop Bridge plugin. Not on Desktop and Docker with browser cookies |
| Amazon Music, Qobuz, Navidrome/Subsonic, Jellyfin, Plex | No | The tool says so instead of guessing |

## The weekly check

Settings → **Tell me when a song disappears or is swapped**. Once a week Trackhop looks through your
playlists and tells you when a song can no longer be played, or when the service put
[another version in its place](swapped-songs). It never changes anything by itself: the notice opens
**Tools › News about your playlists**, and you decide.
On Desktop and Docker the switch is on that same page, and the news comes through a
[notification channel](notification-channels) that takes *News about your playlists*.

[Greyed-out or missing songs: why, and what to do by hand](fix-greyed-out-songs) · [Back to the guide](./)
