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
*Remove it* and *Leave it*. One of them may already be selected: look at every song before you press *Apply to*.

## What it does

1. **Asks the service** which entries it can no longer play. Nothing is guessed from titles.
2. **Proposes a replacement** for each one, with the matching the sync uses: ISRC first, then
   title, artist and duration, with live, karaoke and sped-up versions penalised when the original
   is not one. A proposal the sync would accept on its own is pre-selected; a doubtful one waits
   for you. With a Spotify key of your own, where Spotify itself already plays another edition in the
   entry's place (its "relinking"), that edition is the proposal, and it is a sure thing.
3. **Lets you decide**, entry by entry: accept the proposal, open the entry and search another
   version (or paste its link), remove the entry only, or skip it.
4. **Applies everything in one go** (in the app after a confirmation; on Desktop and Docker one playlist at a time): each replacement is added, each dead
   entry removed, and in a Spotify, YouTube Music or Deezer playlist the replacement takes the
   dead entry's spot. With a Google key, on TIDAL and on Apple Music it goes to the end. Nothing changes before you tap Apply.
5. **Can be undone**: what was removed and what was added is kept, and **Undo last fix** puts the
   removed entries back and takes the replacements out. The entries can end up at the end of the
   playlist, not in their old place.

## Which services

| Service | Says what it cannot play | Note |
|---|---|---|
| Spotify | Yes | The reason (country, plan, explicit filter) only with a Spotify key of your own |
| Deezer | Yes | Only with a Deezer developer app you already have; the ordinary sign-in can't check |
| TIDAL | Yes | |
| Apple Music | Library playlists only | With a developer token, Apple's API cannot remove tracks: the playable version is added, the dead entry stays. The Apple ID sign-in replaces it. |
| YouTube Music with your own Google key | Private and deleted videos | Not among the liked songs. YouTube no longer gives their name, so there is usually nothing to search for |
| YouTube Music | Greyed-out entries | GitHub/F-Droid build, or the store builds with the Trackhop Bridge plugin. Not on Desktop and Docker with browser cookies |
| Amazon Music, Qobuz, Navidrome/Subsonic, Jellyfin, Plex | No | The tool says so instead of guessing |

## The weekly check

Settings → **Weekly check for unplayable tracks**. Once a week Trackhop looks through your
playlists and sends a notification when something can no longer be played. It never changes
anything by itself: the notification opens the tool, and you decide.
On Desktop and Docker the switch is on the tool's own page, and the news comes through a
[notification channel](notification-channels) that takes *Tracks to review*: add one first.

[Greyed-out or missing songs: why, and what to do by hand](fix-greyed-out-songs) · [Back to the guide](./)
