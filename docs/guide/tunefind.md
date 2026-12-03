---
title: Songs from TV shows, films and games (Tunefind) to Spotify, YouTube Music or any service
description: Make a playlist of the songs heard in a TV episode, season, film or game with Trackhop, from its Tunefind link, and send it to Spotify, YouTube Music, Apple Music or your own server. Free and open source.
---

# Tunefind: songs from shows, films and games

The page of a **show, season, episode, film or game** on Tunefind becomes the source of a sync,
from its link, with no Tunefind account. Only in the GitHub/F-Droid build, in Docker and in
Trackhop Desktop; on Google Play only through the connector plugin, like the other link sources.

## Use a link

1. On tunefind.com open the show, season, episode, film or game and copy the address
   (`https://www.tunefind.com/show/…`, `/movie/…`, `/game/…`).
2. In Trackhop start a new sync and paste it as the source. A show or season with no songs of its
   own is read episode by episode (at most 60 pages).
3. The songs come with the store links Tunefind gives (Spotify, Apple Music and the like): when the
   destination is one of those services, the song is the exact one at that link; otherwise it is
   matched by title, artists and length.

## With a Tunefind account (GitHub/F-Droid build, Desktop, Docker; never Google Play)

Sign in on Tunefind's own page inside Trackhop (on the server, paste the cookies of a browser).
Two read-only sources, updated at every scheduled run: **Songs I favourited on Tunefind** and
**New songs from titles I follow** (the latest episodes of each). Experimental.

## Good to know

- Trackhop reads only the page you paste, one page every two seconds, kept ten minutes, and says who
  it is in the User-Agent. Tunefind's robots.txt closes `/api-request/` to crawlers, so the public
  part does not use it; the account part asks it with your own session, for the titles you follow.
- Unofficial: it can stop working when Tunefind changes its site, and the site's bot check may turn a
  request away ("Tunefind turned the request away"): try again later.
- Read-only: nothing is ever written to Tunefind.
