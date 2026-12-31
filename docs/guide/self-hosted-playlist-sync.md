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

## A server with its own certificate

*From version 2.6.* Many servers at home answer on `https` with a certificate they made themselves. No
known authority vouches for it, so Trackhop stops before it sends your password, and asks: **Trust this
server's certificate?** You see its fingerprint (SHA-256), its name, who issued it and its dates.

1. Look the fingerprint up on the server itself: on its certificate page, or with
   `openssl x509 -in cert.pem -noout -fingerprint -sha256` where the file is.
2. If the two are the same, **Trust it**. In the app the sign-in goes on by itself; on Desktop and Docker
   type the password again.

What a yes means:

- It holds for **that address, that port and that certificate** only. When the certificate changes,
  Trackhop stops and asks again, with a warning: if you did not renew it, somebody else may be answering.
- It is never offered for a streaming service, nor for the web sign-ins.
- You find it in the account's details, with **Stop trusting it** and **Look at the certificate**. Signing
  out takes it away too.
- **A backup does not carry it**: on another device, or after a restore, Trackhop asks again.

A home and an away address are asked about each on its own. The same question comes in *Settings ›
Advanced › Coordinate with my server*. On Desktop and Docker there are also
`trackhop certificate <service>` and the API (`/services/{service}/certificate`).

Not covered: Lidarr, notification channels, radio streams, shared folders and an AI on your network still
need a certificate that is recognised, or `http` at home. *Sign in with Plex* does not ask either: if
your Plex server has a certificate of its own, sign in with its address and a token.

**The better way, if you can**, is a certificate every device recognises: there is nothing to compare, and
nothing to trust again when it is renewed.

- **Let's Encrypt** gives them free, for a domain name of yours: a reverse proxy such as Caddy or Traefik
  gets and renews them by itself, and so does a Synology NAS. With the *DNS challenge* the server does not
  even have to be reachable from the internet.
- **An authority of your own** (`mkcert`, `step-ca`) is recognised only by the devices you add it to, and
  Trackhop does not read the ones you add to the phone or to the computer: trust the server's certificate
  in Trackhop, and give it a long life, since each renewal is asked about.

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
