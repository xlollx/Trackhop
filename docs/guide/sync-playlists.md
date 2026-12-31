---
title: "Keep playlists in sync on a schedule: how it works"
description: "How a scheduled playlist sync works in Trackhop: source and target, how often it runs, what is added and what is removed, and the most used pairs."
i18n: sync-playlists
---

# Keep playlists in sync, automatically

Copying a playlist once is easy; keeping two copies the same is the tedious part. A Trackhop
**sync** remembers a source playlist and a target, and brings the target up to date by hand or on a
schedule: new songs are added, and with **mirror removals** deleted ones go too.

## What a sync does

- **Source and target**: any of Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz,
  Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; liked songs and saved albums too.
- **Schedule**: every hour, every 6 hours, daily, weekly on the day you pick, or on chosen days. On the phone, on [Trackhop Desktop](desktop)
  (while the computer is on) or on a [Docker server](docker) that is always on. A sync made on the
  phone can be [handed over to your server](phone-and-server).
- **Safe by default**: the preview shows what would change before anything is written; big removals wait for
  your confirmation, unless the sync has *The source renews itself* on; a run that could not read everything
  never removes anything. And there is a way back: [how to undo a sync](undo-a-sync).
- **When the source changes**: only add new songs (the default), **copy the latest version**
  (mirror removals), or **keep every track** (an archive: nothing is ever removed, new songs are
  added at the end). The archive is made for playlists that change by themselves, such as Discover
  Weekly, Release Radar, a daylist or a chart: the editor offers the two choices right under such a
  source, and the Desktop and Docker pages have the same three choices.
- **One service is enough**: source and target can be two playlists of the same account (Discover
  Weekly into a playlist of your own on the same Spotify), and the app suggests ready-made ideas
  when you have only one service. See [With one service](getting-started#with-one-service).
- **Order**: optionally keeps the source's order on the target, on Spotify, TIDAL, YouTube Music, Deezer,
  Jellyfin and Navidrome (not for an archive).
- **Two-way**: one switch adds the reverse sync, so what you add on either side reaches the other;
  with **Removals too**, what you remove on one side goes from the other as well. See
  [two-way playlist sync](two-way-sync).
- **Organised**: star your favourite syncs, give colours a name, add tags, and search and filter by
  them ([how](organise-syncs)). [Notifications](notification-channels) on Telegram, ntfy, Discord and
  more tell you what a run changed.

## Playlists in folders

Where Trackhop can read a service's folders, they show wherever you choose playlists: open one to see only
what is in it, or tick it to tick all of its playlists, the folders inside it included
(**Tools › Transfer playlists** in the app, **Playlists** on Desktop and Docker).

- **Read**: Apple Music, Spotify when it is connected through the web sign-in, and the playlists of an
  iTunes library or a rekordbox collection brought in as files. Not read: Spotify with your own key (Spotify's
  API has no folders), YouTube Music, TIDAL, Deezer, Qobuz, Amazon Music and the others, because they have
  none or give no way to ask.
- **The copies**: on Apple Music with your own developer key, and in Trackhop's own files, they go in folders with
  the same names. Everywhere else the folder can be written before the name ("Rock / 90s / Road trip"); that is off
  until you tick it.
- **Keep the folder in sync**: tick it before you start. Once a day Trackhop reads the folder, and a playlist you
  added to it, or to a folder inside it, gets a sync too, to a new playlist of its own; you are told in
  [News about your playlists](watch-a-playlist). More than ten new ones at once wait for your answer first.
- **Nothing is ever removed**: a playlist that leaves the folder keeps its sync and its copy. A folder that reads
  empty, or with less than half of what it had, counts as not read. To stop, open **News about your
  playlists**; the syncs already made stay.

## Follow a public profile

A friend, a radio or a label whose playlists you like: paste the link of their profile, and Trackhop shows the
playlists they made and let anyone see. Tick the ones you want and where they go: each is copied to a new playlist
of yours. With **Follow this profile** the copies stay in sync, and a playlist they make later gets its copy too.

- **Where to paste it**: in the app, **Tools › News about your playlists › Keep an eye on a playlist**, or share the
  profile to Trackhop from the service's app. On Desktop and Docker, the same page; `trackhop folders add <link>
  --to <service>` does it from the command line.
- **Which services**: Deezer and SoundCloud, with no account of yours there; TIDAL, Audius and ListenBrainz when
  they are connected; YouTube channels with your own Google key.
- **Not Spotify**: its API tells an app only which playlists you have yourself. Spotify's public playlists can still
  be followed one by one, from [their own links](watch-a-playlist).
- **The same care as with folders**: more than ten new playlists at once wait for your answer, a profile that reads
  empty or much shorter than before counts as not read, and nothing is removed when a playlist leaves it. To stop,
  open **News about your playlists**; the copies stay.
- **To another service only**: copies go to a service other than the profile's. Playlists the profile only follows
  belong to somebody else and are left out.

## The whole account

Everything of one service to another, and not only what is there today: every playlist of your own, those you make
later too, and your liked songs, albums and artists (podcasts as well) where both services have them.

- **Where**: in the app, **Tools › Transfer many playlists › The whole account**; on Desktop and Docker, **Playlists**,
  open a service, **The whole account**; `trackhop folders account <service> --to <service>` from the command line.
- **Before it starts** it says how many playlists and songs there are, and about how long the first time takes: by
  your own runs to that service, or, before there are any, at about a thousand songs in an hour and a half. The liked songs are
  not in that count. Nothing is made until you say so.
- **What it makes** are ordinary syncs, one for each playlist to a new playlist, that you find in your list and can
  change or delete one by one. A playlist that has a sync there already keeps it, and one you only follow is left out.
- **Each day** the account is read once: a playlist you made since gets its sync too. More than ten at once wait for
  your answer, and an account that reads empty or with less than half of its playlists counts as not read.
- **Removals are off**. If you turn them on, a song you take out of a playlist is taken out of its copy; never out of
  the liked songs, albums and artists there, where your other likes are.
- **Stop, or take it back**: in **News about your playlists**. Stopping leaves the syncs. Taking it back deletes the
  syncs it made and, only if you tick it, the copied playlists too, each saved in Files first. Only playlists its own
  syncs made there are deleted, never one that was there before, even with the same name. A copy also stays if you
  have renamed it, if it has songs you added there by hand, or if another sync uses it: the page says how many. The songs
  added to your liked songs, albums and artists stay too.

## Popular pairs

- [Spotify and YouTube Music](spotify-to-youtube-music) · [YouTube Music and Spotify](youtube-music-to-spotify)
- [Spotify and Apple Music](spotify-to-apple-music) · [Apple Music and Spotify](apple-music-to-spotify)
- [Spotify and TIDAL](spotify-to-tidal) · [TIDAL and Spotify](tidal-to-spotify)
- [Spotify and Amazon Music](spotify-to-amazon-music) · [Spotify and Qobuz](spotify-qobuz)
- [Apple Music and YouTube Music](apple-music-to-youtube-music)
- [Spotify and your Navidrome, Jellyfin or Plex](spotify-to-navidrome-jellyfin)
- [Transfer your liked songs](transfer-liked-songs)

Changes on both sides, not only on one: [two-way sync](two-way-sync). What it costs (nothing) and what it needs:
[free playlist sync](free-playlist-sync).

[Getting started](getting-started) · [All guide pages](./)
