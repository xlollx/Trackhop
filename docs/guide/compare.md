---
title: "Soundiiz, TuneMyMusic, FreeYourMusic, SongShift compared"
full_title: "Soundiiz, TuneMyMusic, FreeYourMusic and SongShift compared"
description: "Playlist transfer tools side by side, Trackhop included: where they run, what is free, scheduled sync, who holds your logins, and home music servers."
---

# Trackhop, Soundiiz, TuneMyMusic, FreeYourMusic and SongShift compared

All five move playlists between music services. They differ in **where they run**, **who holds
your logins**, and **what is free**. Each has its own page with more detail; this one puts them
side by side.

| | Trackhop | Soundiiz | TuneMyMusic | FreeYourMusic | SongShift |
|---|---|---|---|---|---|
| Where it runs | Your Android phone, your computer or your own server | In the browser, or its iPhone and Android apps | In the browser | In the browser, or its iPhone and Android apps | An iPhone and iPad app |
| Account | None | A Soundiiz account | Your music services, through its website | A FreeYourMusic account | Not said on the pages we read |
| Moving playlists for free | All of them, no track limit | One at a time, with a cap on tracks | A limit on free tracks | Yes, no card needed | Yes, up to 200 songs at a time |
| Keeping playlists in sync | Free, on a schedule, removals too if you want | One sync on the free plan, more when paid | In Premium | On paid plans, once a day or every hour | In Pro: it looks for new songs while the app is open, and you review them |
| Who holds your music logins | Only your device, encrypted | You give the service access | You give the service access | Its servers, encrypted | The app, with access tokens; its privacy policy says some data may be kept on cloud servers |
| Your own music server (Navidrome, Jellyfin, Plex) | Yes | Yes, on its list | Not among its services | Plex and Jellyfin; Navidrome is not on its list | Not among its 13 services |
| Source code | Open (AGPL-3.0) | Not mentioned on its pages | Not mentioned on its pages | Command-line tool and AI connector under MIT; not mentioned for the app | Not mentioned on its pages |

The Soundiiz and TuneMyMusic columns were checked on their own pages on 23 December 2026 (the figures are in
[Soundiiz](soundiiz-alternative#soundiiz-facts) and [TuneMyMusic](tunemymusic-alternative#tunemymusic-facts)), and the
FreeYourMusic and SongShift columns on 30 December 2026 (the figures are in [FreeYourMusic](freeyourmusic-alternative)
and [SongShift](songshift-android#songshift-facts)). Check there for the current plans.

## Which one when

- **A one-off move from a browser, nothing to install**: Soundiiz or TuneMyMusic.
- **On an iPhone only**: SongShift is made for it; {% if site.data.iphone_alpha.show %}Trackhop has an [alpha to try](iphone-alpha), not in the App
  Store, and its [server page works on iPhone](iphone).{% else %}Trackhop has no App Store app (its
  [server page works on iPhone](iphone)).{% endif %}
- **Two services for good, kept identical by themselves**: Trackhop, with scheduled syncs at no
  cost, on your phone, computer or home server.
- **Your own music server** next to a streaming service: Trackhop connects Navidrome and other
  Subsonic servers, Jellyfin, Emby, Plex, Lyrion and Mopidy.
- **A free one-off move with an app**, on iPhone too: FreeYourMusic asks for no card to transfer.
- **Not handing your music accounts to anyone**: Trackhop keeps the logins on your own device.

{% include iphone-alpha.html %}

## What you can count on with Trackhop {#promises}

- **Free, in full**: no trial, no card, no limit on songs.
- **Songs that were not found are listed**, and a doubtful match is marked *To review*. Trackhop never puts a
  live take or a remix in place of your song in silence. One limit: when a service does not say that a track is
  another version, Trackhop cannot know.
- **A sync that stops half way goes on**, by itself or at its next run, and adds only what is missing.
- **Large removals wait for your yes**, unless you told Trackhop that the source renews itself, as a Discover
  Weekly does. [How it works](troubleshooting#a-sync-wants-to-remove-many-tracks).
- **You can go back**: put back the songs a sync removed, or bring a playlist back to how it was.
  [How to undo a sync](undo-a-sync).

## One by one

- [A free, open-source Soundiiz alternative](soundiiz-alternative)
- [A TuneMyMusic alternative](tunemymusic-alternative)
- [A FreeYourMusic alternative](freeyourmusic-alternative)
- [SongShift on Android?](songshift-android)
- [Spotify's built-in import](spotify-import-alternative)

## Two more: MusConv and Playlisty {#musconv-playlisty}

What each says about itself, on its own pages, on 30 December 2026:

- **MusConv** runs on Android, iPhone, Windows, macOS, Linux and the web, and names more than 125 services,
  Plex, Emby and Jellyfin among them. Free for up to 200 tracks. Paid plans start at $4.99 a month billed
  once a year ($9.99 by the month). Automatic sync is in the Premium plan: $10.99 a month billed once a
  year ($21.99 by the month), or $147 once for life.
- **Playlisty for Apple Music** runs on iPhone, iPad and Mac. It brings playlists *into* Apple Music, not
  out, and shows you the matches first. Free, with a cap of 20 tracks a playlist from sources such as Spotify and
  YouTube; the Pro unlock is paid once ($3.99 in the US App Store). Playlists can be kept in sync with Siri
  Shortcuts. You need an Apple Music subscription.

Sources: [musconv.com](https://musconv.com/), [its services](https://musconv.com/full-services/),
[obdura.com](https://obdura.com/playlisty), [Playlisty on the App Store](https://apps.apple.com/us/app/id1459275972).

Every service Trackhop works with, and how: [trackhop.org/services](/services).

[Getting started](getting-started) · [All guide pages](./)

See also: [free playlist sync](free-playlist-sync), [keep playlists in sync](sync-playlists) and [Spotify's import vs Trackhop](spotify-import-alternative).
