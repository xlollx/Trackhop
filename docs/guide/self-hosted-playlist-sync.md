---
bridge: false
title: Self-hosted playlist sync for Navidrome, Jellyfin and Plex
description: "Keep Navidrome, Jellyfin or Plex playlists in step with Spotify, YouTube Music, TIDAL or Deezer, on hardware you own. What it does and how songs match."
---

# Self-hosted playlist sync

You run your own music server, **Navidrome** (or another Subsonic server), **Koel** (preview), **Funkwhale** (preview), [**Synology Audio Station**](synology-audio-station) (experimental), **Jellyfin**, **Emby** (preview), **Plex**,
[**Lyrion Music Server**](lyrion) (preview) or [**Mopidy**](mopidy) (preview),
and you still have playlists on a streaming service. Trackhop keeps the two in step: the same
playlists on both sides, updated on a schedule, on hardware you own. No account, no cloud service
in the middle, free and open source.

![Trackhop's page on a home server: syncs between Spotify, Navidrome, Jellyfin and Plex](../store/server/server-syncs.jpg)

## What it does

- **Streaming → your server**: a Spotify, YouTube Music, TIDAL, Deezer or Qobuz playlist (or your liked
  songs; Apple Music and Amazon Music too, from the Android app) becomes a playlist on Navidrome, Jellyfin or Plex,
  matched against **your own library** by title, artists and duration, and by ISRC (the
  recording's code) where your server gives it. Songs you do not
  own are listed, not faked.
- **Your server → streaming**: the playlists you build at home, on the go too.
- **Server ↔ server**: moving from Plex to Jellyfin, or keeping both; also two servers of the same kind
  (your Jellyfin and a friend's), each added as its own account.
- **On a schedule**: hourly, every 6 hours, daily or weekly; additions only, or removals mirrored as
  well, with a safety check before a large deletion.
- **Backups**: every playlist as dated files (CSV, M3U and more), on a schedule.

## Where it runs

| Where | What you get |
|---|---|
| **[Docker](docker)** on a home server, a NAS or a Raspberry Pi | The syncs run around the clock; a web page to set them up, also as an app on your phone. [On a NAS](playlist-sync-nas); [one click](docker#one-click-installs) on Umbrel, Unraid, CapRover or Dokploy. |
| **In the cloud** ([Azure](docker#on-azure), [Render or Railway](docker#on-render-or-railway)) | No server at home: the same, in your own account, billed by the provider. |
| **[Trackhop Desktop](desktop)** on [Windows](playlist-sync-windows), [macOS](playlist-sync-mac) or [Linux](playlist-sync-linux) | The same engine as a program, while the computer is on. |
| **The Android app** | On your phone, talking to your server directly. |

Start it with Docker in one command:

```sh
docker run -d --name trackhop -p 8080:8080 -v trackhop-data:/data \
  -e SONGPORT_PASSWORD=choose-one ghcr.io/xlollx/trackhop:latest
```

Then open `http://<server>:8080` (any user name, the password you chose), add your music server under **Services** (its address and your
login; on Plex, **Sign in with Plex**) and a streaming service, and create a sync. The [Docker guide](docker) has Compose, the
settings and the details for each service.

![Services: Spotify, TIDAL, Navidrome, Jellyfin and Plex connected](../store/desktop/5-services.jpg)

## Koel

[Koel](https://koel.dev) speaks the Subsonic API, so Trackhop reads and writes its playlists like
Navidrome's (preview: built from Koel's documentation, not yet tried on many servers). In **Services**
choose **Koel** and enter:

- the **address** of your Koel server, the one you open in the browser;
- your **Koel email** as the username;
- the **Subsonic API key** from your Koel profile (*Profile › Subsonic*, as
  [Koel's guide](https://docs.koel.dev/usage/subsonic) shows), **not** your Koel password. The key
  itself is never sent: each request carries a salted hash of it.

Playlists can be created, filled, emptied, renamed and deleted; favourites count as liked songs.
Koel has no public/private switch for playlists on this API, and it reports no play counts.

## Funkwhale

[Funkwhale](https://funkwhale.audio) pods speak a part of the Subsonic API under `/rest`, so Trackhop
reads and writes their playlists on the Subsonic connector (preview: built from Funkwhale's documentation
and source, not yet tried on a live pod). In **Services** choose **Funkwhale** and enter:

- the **address** of your pod, the one you open in the browser;
- your Funkwhale **username**;
- your **Subsonic password**, which you request in Funkwhale under *Settings › Subsonic*
  ([Funkwhale's guide](https://docs.funkwhale.audio/user/subsonic/index.html)), **not** your account
  password. If the option is missing, the pod's admin has turned the Subsonic API off. The password
  itself is never sent: each request carries a salted hash of it.

Playlists can be created, filled, trimmed, renamed and deleted; favourite tracks count as liked songs.
What the pod's API does not offer is not offered here: no albums or artists to save, no star ratings, no
play counts, no public/private switch, no reordering of a playlist, and no matching by file path or
MusicBrainz id. Two quirks are handled for you: the pod reads one song per `star` and per removal, so
those are sent one by one, and it lists only the songs that have a file, so a removal by position is
refused (nothing is touched) if a playlist has songs it does not list.

**Trying it yourself.** Funkwhale needs PostgreSQL, Redis, Celery and an imported library, so it is not part
of the `scripts/live_servers.sh` set. To check a pod by hand: request the Subsonic password, then
`curl "https://POD/rest/ping?u=USER&t=$(printf %s"PASSWORDSALT" | md5sum | cut -d' ' -f1)&s=SALT&v=1.16.1&c=test&f=json"`
must answer `"status":"ok"` with `"type":"funkwhale"`; then add the pod in Trackhop and run a sync to a new playlist.

## The stars of your iTunes library

A playlist file exported from iTunes or Music keeps your star ratings, and a sync from it can set them
on your server: Navidrome and the other Subsonic servers, Koel, and Plex. Turn on **Copy star
ratings** in the sync's options, or use **Copy stars for the whole library** on the **File playlists**
page, which makes no playlist. Songs and albums you never rated are left as they are.

On Plex two things are different, because you may rate songs there too:

- **Five stars also mean "loved".** A song that gets five stars is among your liked songs on Plex, for
  Trackhop too.
- **The stars you gave on Plex stay.** Only songs and albums without a rating get the stars of the file,
  and those Trackhop set follow the file later. To let a sync change yours as well, turn on **Replace the
  stars I gave on Plex**: it counts for every sync to that Plex account.

## Stars and plays from one server to another

Moving from one home server to another, or keeping two? **Tools › Stars and plays between servers** (there once two
of them are connected) copies the stars of your songs and albums, and the play counts where they can go. The same is
`trackhop marks <from> <to>` in the command line and `POST /tools/marks` in the API.

1. Choose the two servers, what to copy, and what happens to a song that has its own there already: it stays as it
   is (the usual choice), takes the higher of the two, or is replaced.
2. **See what would change** reads both libraries and lists every change, the songs the other server does not have
   and those that are only maybe the same. Nothing is written yet, and the maybe ones never are.
3. **Write** does what the list says. A song whose stars or plays changed there in the meantime is left as it is.

A song without stars, or never played, changes nothing on the other server: nothing is ever cleared.

| Server | Read | Stars written | Play counts written |
|---|---|---|---|
| Navidrome and other Subsonic servers | yes | yes | no |
| Koel | stars | yes | no |
| Plex | yes | yes | no |
| Jellyfin 10.9 or newer | yes | yes, not shown by its own apps | yes |
| Emby | yes | no | no |

Play counts go only to Jellyfin because it is the only one whose API lets an app set them. On the others an app can
only say "this song was played now": Trackhop does not make up plays. Jellyfin keeps the stars it is given, but
its own apps do not show them: only other apps that read ratings from it do. The page says so before you write.

## A server behind an authenticating proxy

If your Navidrome (or another Subsonic server), Jellyfin, Emby or Plex sits behind a proxy that
asks for its own sign-in (Pangolin, Cloudflare Access, Authelia, Authentik, a basic-auth proxy),
fill in **Extra HTTP headers** on its sign-in form, in the app or on the Desktop / Docker page:
one header per line, as `Name: value`, for example a Cloudflare Access service token:

```
CF-Access-Client-Id: 1234abcd.access
CF-Access-Client-Secret: 0123456789abcdef
```

They go with every request Trackhop makes to that server (its API, covers, the connection test),
never to another host, and are kept, encrypted, with the server's password or token. Reports and
logs never show them. The headers the connector signs in with cannot be replaced (`Authorization`
on Jellyfin, `X-Emby-Token` on Emby, `X-Plex-Token` on Plex), nor `Host` or `Content-Length`;
on Subsonic servers `Authorization` is free for a basic-auth proxy. Left empty, nothing changes.
When the proxy refuses a request with its own page, the error says so: check the headers. On a
connected server the Desktop / Docker page, `PUT /api/v1/services/{service}/headers` and
`trackhop headers` replace them.

## Why self-host it

- **Your logins stay with you**: nothing goes through a third-party service.
- **No limits and no subscription**: as many playlists and tracks as you like.
- **It talks to your server on your network**: no need to open it to the internet.
- **For the whole household**: with `SONGPORT_MULTIUSER`, each person signs in and has their own
  services and syncs on the same server ([how](docker#several-people-on-one-server)).
- **Scriptable**: a [REST API, a webhook](docker#api) and a [command line](cli), for Home Assistant,
  n8n or cron.

## Tagged libraries match exactly

If your files carry MusicBrainz tags (written by [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/)
or beets), Trackhop looks up the MusicBrainz recording of each streaming track by its ISRC and takes
the file tagged with that recording, whatever its title is written like. The lookup is anonymous
(the ISRC only, at most one request a second) and remembered; when MusicBrainz does not answer, or a
file has no tags, the sync matches by title, artists and duration as before. With **Settings › Exact
recording via Deezer** off, syncs ask MusicBrainz nothing and use only what they already know. **Tools → MusicBrainz
tags** counts and lists the songs on your server without tags. Trackhop only reads: it never
rewrites a file's tags.

## Missing on my server

**Tools → Missing on my server** is the shopping list for your library: the tracks of your Spotify,
Apple Music, TIDAL, Deezer or YouTube Music playlists that your Navidrome (or other Subsonic server),
Jellyfin, Emby, Plex, Lyrion or Mopidy does not have. It is made from what your syncs to your server
could not find, each track once even when several syncs or services want it: artist, title, album,
length, ISRC, the MusicBrainz id when the syncs' lookups found it (this list never asks MusicBrainz
itself), which syncs want it and since when. See it by album, tick what you got (it leaves the list)
and download it as CSV, M3U, plain "Artist - Title" text or a list for Lidarr. On Docker and Desktop
the same list is in the [API](docker#api) (`GET /api/v1/wanted`, also in Lidarr's *Custom List*
shape), the [command line](cli) (`trackhop wanted`) and the AI assistant's tools, and the webhook
can tell you when new tracks go missing (`wanted.added`). Trackhop downloads and buys nothing: what
you do with the list is up to you.

The list on its own page: [Missing on my server](missing-on-my-server). Step by step: [Spotify to Navidrome, Jellyfin or Plex](spotify-to-navidrome-jellyfin).

[Trackhop with Docker](docker) · [On a NAS](playlist-sync-nas) · [All guide pages](./)
