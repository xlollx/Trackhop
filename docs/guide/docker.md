---
title: "Trackhop with Docker: install, settings and API"
description: "Run Trackhop on a home server or VPS: the docker command, settings, services, updates, notifications and the API. Syncs run with your phone off."
bridge: false
---
# Trackhop on a server (Docker)

> Keep a copy of the data volume (or save the set-up from *Tools › Backup & restore*) and
> [report](reporting-a-problem) what goes wrong. The unofficial connectors below stay experimental.

The same sync engine as the Android app, running on a home server, a NAS or a small VPS, with a
web page to connect services, create syncs and see how they went. Scheduled syncs run there,
whether or not your phone is on.

On a Synology, Unraid, TrueNAS or UGREEN box, the steps are in [Trackhop on a NAS](playlist-sync-nas). For a Navidrome,
Jellyfin or Plex library, see [self-hosted playlist sync](self-hosted-playlist-sync).

## Start it

```sh
docker run -d --name trackhop \
  -p 8080:8080 \
  -v trackhop-data:/data \
  -e SONGPORT_URL=http://127.0.0.1:8080 \
  -e SONGPORT_PASSWORD=choose-one \
  -e TZ=Europe/Rome \
  ghcr.io/xlollx/trackhop:latest
```

Then open `http://127.0.0.1:8080` (any user name, the password you chose).

With Docker Compose:

```yaml
services:
  trackhop:
    image: ghcr.io/xlollx/trackhop:latest
    container_name: trackhop
    restart: unless-stopped
    ports:
      - "8080:8080"
    volumes:
      - ./trackhop-data:/data
    environment:
      SONGPORT_URL: http://127.0.0.1:8080
      SONGPORT_PASSWORD: choose-one
      TZ: Europe/Rome
      # SONGPORT_LOCALE: it        # since 2.6 not needed: pages follow the browser
    # Docker keeps what Trackhop writes to its output too: without a limit that file grows for months.
    logging:
      options:
        max-size: "10m"
        max-file: "3"
```

`TZ` is your time zone (its [tz name](https://en.wikipedia.org/wiki/List_of_tz_database_time_zones),
such as `Europe/Rome` or `America/New_York`): a sync set for 07:30 runs at 07:30 there, and the log
shows your time. Without it the container runs on UTC.

The same image is also on [Docker Hub](https://hub.docker.com/r/xlollx/trackhop) as `xlollx/trackhop`
(`docker pull xlollx/trackhop`, the same `latest` and version tags), for tools and NAS app stores that
only search there. Either name works; the commands in this guide use `ghcr.io/xlollx/trackhop`.

The image runs on `amd64` and `arm64` (Raspberry Pi 4/5, most NAS). To build it yourself, from the
repository root: `docker build -f server/Dockerfile -t trackhop .`

**Coming from Songport?** Trackhop was called Songport up to version 1.1. The old image name,
`ghcr.io/xlollx/songport`, still works and gets every release with the same tags as
`ghcr.io/xlollx/trackhop`, so an existing setup keeps updating as it is. To switch, change only the
image name: keep your volume (or folder) and your settings. The variables keep their `SONGPORT_`
prefix and the log file its name `songport.log`, so nothing else needs to change.

## Update

The page says when a new version is out (**Settings › Updates**): twice a day at most it asks
GitHub's public API which version is the latest, nothing else. Turn it off there, or for everyone with
`SONGPORT_UPDATE_CHECK=false`, which also turns off *Notices from Trackhop* (one small file read on GitHub
once a day: is there a service with a known problem?).

The image is `ghcr.io/xlollx/trackhop:latest`, or a version (`:1.3.0`): Docker and Trackhop Desktop
have their own version, separate from the app's, listed in the
[Desktop & Server releases](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true).
`latest` moves with every release; a version tag never changes. Everything is in the volume, so no way
of updating loses anything. There are three:

| | You do | It needs |
|---|---|---|
| [By hand](#update-by-hand) | Two commands, when the page says a new version is out. | Nothing more. |
| [Automatically](#update-automatically) | Nothing: an updater beside Trackhop installs it at night. | The updater, which gets the Docker socket. |
| [With one click](#update-with-one-click) | Press **Update now** in Settings › Updates. | The same updater, and its address and token in Trackhop. |

Trackhop never updates itself, and it never gets the Docker socket (that is root on your machine):
the last two use an updater that you run beside it, off until you start it. If your NAS or home-server
system has its own way to update apps, [use that](#if-your-system-updates-apps-itself). If you do not
want a new version to arrive until you say so, [stay on a version](#stay-on-a-version).

### Update by hand

Pull the image and start the container again:

```sh
docker pull ghcr.io/xlollx/trackhop:latest
docker rm -f trackhop
docker run -d --name trackhop … ghcr.io/xlollx/trackhop:latest   # the same command as the first time
```

With Docker Compose, in the folder of your compose file: `docker compose pull && docker compose up -d`.
The page's footer shows the version running, and the app version whose engine it uses.

### Update automatically

An **updater** is a second container, beside Trackhop. Every night it looks for a new Trackhop image:
if there is one, it pulls it, starts Trackhop again with the same settings and the same data volume, and
deletes the old image. It is off until you start it, and it looks at Trackhop only: the other
containers on your machine are not touched.

**Why a second container.** Replacing a container needs the Docker socket (`/var/run/docker.sock`),
and whatever holds the socket is root on your machine, in effect: it can start any container with
access to everything. So Trackhop does not get it, and nothing in Trackhop can use it. The updater
does: a small public program, pinned to a version, that publishes no port and answers only to its
token. If that is not a risk you want, skip this section: update by hand, or stay on a version.

**Which updater.** [Watchtower](https://github.com/containrrr/watchtower) was the usual one. Its owner
archived it in December 2025, and its last release (1.7.1, from 2023) fails with Docker Engine 29
(*client version 1.25 is too old*). Several forks carry it on, none of them endorsed by the original
authors; this guide uses [nicholas-fedor/watchtower](https://watchtower.nickfedor.com/), pinned to a
version and its digest, so that it changes only when you change it. If you would rather only be told,
[Diun](https://crazymax.dev/diun/) sends a notice and updates nothing: Trackhop's own notice in
Settings › Updates does the same, with no second container.

With Docker Compose, in the folder of your compose file:

1. Make the token, a long random text that only Trackhop and the updater will know, and keep the file
   out of git:

   ```sh
   mkdir -p secrets && openssl rand -hex 32 > secrets/updater-token && chmod 600 secrets/updater-token
   ```

   (Without `openssl`: `tr -dc A-Za-z0-9 </dev/urandom | head -c 48 > secrets/updater-token`.)

2. Add the two labels to your Trackhop service, and the updater service and the secret. Only a
   container that has both labels is ever updated. This is the file of [Start it](#start-it) with
   those additions:

   ```yaml
   services:
     trackhop:
       image: ghcr.io/xlollx/trackhop:latest
       container_name: trackhop
       restart: unless-stopped
       ports:
         - "8080:8080"
       volumes:
         - ./trackhop-data:/data
       environment:
         SONGPORT_URL: http://127.0.0.1:8080
         SONGPORT_PASSWORD: choose-one
         TZ: Europe/Rome
       labels:
         # The updater touches a container only if it has both of these labels.
         com.centurylinklabs.watchtower.enable: "true"
         com.centurylinklabs.watchtower.scope: trackhop
       logging:
         options:
           max-size: "10m"
           max-file: "3"

     trackhop-updater:
       image: ghcr.io/nicholas-fedor/watchtower:1.25.0@sha256:319ead263bd498962c50c15fa7ba829cbbda002ca59a059847e72b3668c7f907
       container_name: trackhop-updater
       profiles: ["autoupdate"]
       restart: unless-stopped
       volumes:
         # The Docker socket: how it replaces a container. Given to this container only, never to Trackhop's.
         # The long form, so that a missing socket is an error and not an empty folder made in its place.
         - type: bind
           source: /var/run/docker.sock
           target: /var/run/docker.sock
           bind:
             create_host_path: false
       environment:
         TZ: Europe/Rome                               # the time zone of the schedule below
         WATCHTOWER_LABEL_ENABLE: "true"               # only the containers with the labels above
         WATCHTOWER_SCOPE: trackhop
         WATCHTOWER_CLEANUP: "true"                    # delete the old image
         WATCHTOWER_SCHEDULE: "0 30 4 * * *"           # second minute hour day month weekday: every night at 04:30
         WATCHTOWER_HTTP_API_ENDPOINTS: update         # lets Trackhop ask for an update (Update with one click)
         WATCHTOWER_HTTP_API_PERIODIC_POLLS: "true"    # keep the schedule too; "false": only when asked
         WATCHTOWER_HTTP_API_TOKEN: /run/secrets/updater-token
       secrets:
         - updater-token
       logging:
         options:
           max-size: "10m"
           max-file: "3"

   secrets:
     updater-token:
       file: ./secrets/updater-token
   ```

3. Start both:

   ```sh
   docker compose --profile autoupdate up -d
   ```

   Without `--profile autoupdate` the updater does not start: that is the switch. (`COMPOSE_PROFILES=autoupdate`
   in the `.env` file next to the compose file does the same for every `docker compose` command.)

4. Look at what the updater says: `docker logs trackhop-updater`. It tells that it looks at the scope
   `trackhop`, when it runs next, and that its HTTP API is enabled. After each run it says how many
   containers it looked at and how many it updated.

All of this as a folder that is ready to start, with a `.env` file for the password, the time zone and
the schedule, and a `secrets/` folder for the token:
[packaging/autoupdate](https://github.com/xlollx/Trackhop/tree/main/packaging/autoupdate).

**Started with `docker run`?** The updater and Trackhop find each other by name, which the default network
does not do, so both go in a network of their own, and Trackhop gets the two labels. Replace your Trackhop
container with the one below (keep your own `-v` and `-e` lines): its data stays in the volume.

```sh
openssl rand -hex 32 > updater-token && chmod 600 updater-token
docker network create trackhop-net

docker rm -f trackhop
docker run -d --name trackhop --restart unless-stopped \
  --network trackhop-net \
  --label com.centurylinklabs.watchtower.enable=true \
  --label com.centurylinklabs.watchtower.scope=trackhop \
  -p 8080:8080 \
  -v trackhop-data:/data \
  -e SONGPORT_URL=http://127.0.0.1:8080 \
  -e SONGPORT_PASSWORD=choose-one \
  -e TZ=Europe/Rome \
  ghcr.io/xlollx/trackhop:latest

docker run -d --name trackhop-updater --restart unless-stopped \
  --network trackhop-net \
  --mount type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock \
  -v "$PWD/updater-token:/run/secrets/updater-token:ro" \
  -e TZ=Europe/Rome \
  -e WATCHTOWER_LABEL_ENABLE=true \
  -e WATCHTOWER_SCOPE=trackhop \
  -e WATCHTOWER_CLEANUP=true \
  -e "WATCHTOWER_SCHEDULE=0 30 4 * * *" \
  -e WATCHTOWER_HTTP_API_ENDPOINTS=update \
  -e WATCHTOWER_HTTP_API_PERIODIC_POLLS=true \
  -e WATCHTOWER_HTTP_API_TOKEN=/run/secrets/updater-token \
  ghcr.io/nicholas-fedor/watchtower:1.25.0@sha256:319ead263bd498962c50c15fa7ba829cbbda002ca59a059847e72b3668c7f907
```

From then on:

- **At night**: every day at 04:30 (in the time zone `TZ`) the updater compares Trackhop's image with the
  registry's. If there is a new one, Trackhop is stopped (it has up to 30 seconds), and started again
  from the new image: it is away for a short while, the download comes first. A sync that is running
  then stops with it: one you started by hand is marked as interrupted when Trackhop is back, a
  scheduled one runs again at its next time. Nothing already added is removed.
- **Another time**: change `WATCHTOWER_SCHEDULE`: six fields, the second first (`0 30 4 * * 0` is
  Sundays at 04:30). A minute other than 0 is kinder to the registry. The ready-made folder has it in its
  `.env` file.
- **Only when you ask**: `WATCHTOWER_HTTP_API_PERIODIC_POLLS: "false"` turns the night schedule off; the
  updater then installs a new version only when asked (below).
- **Which version**: the updater follows the tag you wrote in the image. With `:latest` it installs
  each release; with a version tag (`:2.4.5`) it finds nothing new, ever.
- **Turn it off**: `docker compose rm -sf trackhop-updater`, and delete its block. Trackhop and its data are
  not touched.
- **The updater itself** stays on the version you pinned. To take a newer one, read its
  [releases](https://github.com/nicholas-fedor/watchtower/releases), get the digest of the version
  (`docker buildx imagetools inspect ghcr.io/nicholas-fedor/watchtower:<version>`, the `Digest:` line), put
  `<version>@sha256:<digest>` in its `image:` line and run `docker compose --profile autoupdate up -d`.

A new release reaches Trackhop without you looking at it: keep a recent copy (**Tools › Full backup**, daily
if you like, optionally copied to a folder of the server), and read *What's new* in Settings › Updates when it
matters to you.

### Update with one click

With the updater running, Trackhop can ask it to update right now, from **Settings › Updates**. Trackhop
only sends the request: it still never touches Docker.

1. Open **Settings › Updates › Set up one-click update**. Write the updater's address,
   `http://trackhop-updater:8080` (its name and its port inside Docker's network: the updater publishes
   nothing on your machine), and its token (the text of `secrets/updater-token`), and **Save**. The token
   is kept in the data volume, in a file only Trackhop can read: it is never shown again, and it is not in
   the API, a backup, the log or the diagnostics.
2. When a new version is out, the card says that the updater can install it, with **Update now**. Press
   it and confirm: Trackhop asks the updater, which pulls the new image and starts Trackhop again.
   The card says *Update asked at …*, and the page comes back by itself when Trackhop does. A sync that
   is running stops, as above.
3. Without a new version known, or without the updater set up, the card shows the commands for updating
   by hand instead.

This is the admin's (on a server for [several people](#several-people-on-one-server), the admin only), and only on
Trackhop in Docker; the button also needs *Tell me when a new version is out* to be on.
The same without the page: `docker exec trackhop trackhop update --now` (and `trackhop update` says what is
out and whether one click can install it), or `POST /api/v1/updates/now` for a script ([API](#api)). The
updater itself decides what is new: pressing the button when nothing is new changes nothing.

If it does not work, Trackhop says why:

| Trackhop says | It means |
|---|---|
| *cannot reach the updater at …* | The updater is not running (`docker ps`), or it is in another Docker network than Trackhop (the same Compose project, or the same `--network`), or the address is not its name and port. |
| *The updater refused the token (HTTP 401)* | The token in Settings is not the one the updater was started with. It reads its token file when it starts: after changing the file, `docker compose --profile autoupdate up -d --force-recreate trackhop-updater`. |
| *has no update call at this address (HTTP 404)* | The updater runs without `WATCHTOWER_HTTP_API_ENDPOINTS: update`, or the address is another program's. |
| *did not answer in time* | The update may still have started: look at `docker logs trackhop-updater`, and at this page once Trackhop is back. |
| *is busy with another update* | It is pulling or restarting already (or the button was pressed twice): try again in about 30 seconds. |
| *Update asked at …*, then *Trackhop has not restarted* | The updater took the request but found no new image, or could not pull it: `docker logs trackhop-updater` says which. |

### If your system updates apps itself

Use its own update, and do not add the updater beside it: two programs that replace the same container
get in each other's way. The notice in Settings › Updates still says when to do it, and the commands
of [Update by hand](#update-by-hand) work everywhere. Names of menus change between versions.

- **Unraid**: the *Docker* tab shows *apply update* on a container whose image has a newer version. The
  *Auto Update Applications* plugin of Community Applications can do it on a schedule.
- **TrueNAS**: *Apps › Installed*, the *Update* button of the app. A Custom App on `latest` may not show
  one: set its tag to the new version and save, or update it by hand.
- **Umbrel**: *App Store › Updates*. Umbrel never updates apps by itself, and its store pins a version of
  Trackhop, so the notice here can come a little before the store has the new one.
- **CasaOS**: the app's *Update* follows its app store entry, which may not notice a new `latest`: a
  terminal, in the app's folder, does it ([the CasaOS wiki](https://wiki.casaos.io/en/guides/manually-update-compose-app-with-latest-tag)).
- **Synology** (Container Manager): the *Image* list marks a `latest` image that has a newer one, which
  can take some hours to notice; for a Project, stop it and *Build* it again.
- **Portainer**, **Dockge**: the stack's *Update* (pull and redeploy), or Portainer's *Recreate* with
  *Re-pull image* on the container.

### Stay on a version

`latest` moves with every release. To choose when, pin the version you run (it is in Settings › Updates
and in the page's footer): `image: ghcr.io/xlollx/trackhop:X.Y.Z` in the Compose file, with your version in place of X.Y.Z, or the
same tag in `docker run`. A version tag never changes, so nothing, an updater included, replaces it: the notice in
Settings › Updates still says when a newer one is out, and you change the number when you choose, then
`docker compose pull && docker compose up -d`.

## Remove it

`docker rm -f trackhop` removes the container, not your data: it is in the volume. To delete
everything, remove the volume too (`docker volume rm trackhop-data`, the name from your `-v` or
compose file; or the folder you mounted): syncs, sign-ins and files are gone for good, so download a
backup first (Tools › Backup & restore). To empty it but keep running:
`docker exec trackhop trackhop reset --yes` deletes the data and stops the container; start it again
for an empty one.

## Settings

| Variable | Default | What it does |
|---|---|---|
| `SONGPORT_URL` | `http://127.0.0.1:8080` | The address your browser uses to reach Trackhop. Sign-ins come back to `<SONGPORT_URL>/callback`. |
| `SONGPORT_PASSWORD` | none | Asks for this password on every page. The browser also asks for a user name: any will do, unless `SONGPORT_USER` sets one. **Set it** whenever anyone else can reach the port. With `SONGPORT_MULTIUSER`, the admin's password. |
| `SONGPORT_HOSTS` | none | Without `SONGPORT_PASSWORD`, the pages answer only to an IP address, `localhost`, a name without dots (`nas`) or a local one (`.local`, `.lan`, `.home.arpa`, `.internal`), and to the host of `SONGPORT_URL`: so a web page cannot reach them by pointing its own domain at your server. Other names you open Trackhop by, separated by commas (`music.example.org`). With a password every name works. |
| `SONGPORT_USER` | none | The user name that goes with `SONGPORT_PASSWORD`: set, only this name signs in (otherwise any will do). With `SONGPORT_MULTIUSER`, the admin's name instead of `admin`. |
| `SONGPORT_MULTIUSER` | off | `true`: [several people](#several-people-on-one-server), each with their own services and syncs, signing in with a user name and a password. Needs `SONGPORT_PASSWORD`. |
| `SONGPORT_OAUTH` | on | `false`: AI assistants in the cloud cannot [sign in with OAuth](#api) here, whatever each person's own switch on **Tools › API** says. The API token keeps working. |
| `SONGPORT_LOCALE` | the browser's language | Language of the pages and of the notifications: `en`, `it`, `de`, `fr`, `es`, `pt-BR`, `pl`, `ru`, `tr`, `zh`, `ja`, `ko`. Without it each browser sees the pages in its own language, or in English when Trackhop does not have it, and notifications are in English. The choice in *Settings › Language* comes first. Up to 2.5 the pages were in English and this was only for the texts of the engine. The API, the command line and the log stay in English. |
| `TZ` | `UTC` | Your time zone, such as `Europe/Rome`: the times of the scheduled syncs and of the log are in it. The schedules page shows the server's time. |
| `SONGPORT_PORT` | `8080` | Port inside the container. |
| `SONGPORT_DATA` | `/data` | Where everything is kept (the volume). |
| `TRACKHOP_BROWSER_HOST` | none | The name of the browser's container, to [sign in with the browser](#sign-in-with-the-browser). The `browser` image has one inside and sets it by itself. |
| `TRACKHOP_BROWSER_KEY` | made by itself | What the two containers know each other by; the same on both. Needed only when several Trackhops share a Docker network. |
| `TRACKHOP_BROWSER` | on | `off`: no browser, also in the `browser` image. |
| `TRACKHOP_FOLDERS_BASE` | none | The folder (inside the container) that holds each person's folder, on a server shared by several people: whoever is not an admin chooses folders (backups, missing songs, games, Kodi, Clone Hero, a shared playlist's folder) only in `<it>/<user name>`, and may [watch](export-playlist-csv#watched-folder) only that one. Without it only the admin chooses folders. An AI assistant sets a folder only in here, and none without it; the API sets `watchedFolder` only in here when it is set. |
| `PUID`, `PGID` | the image's own user | The user and group that own the data folder and run Trackhop, for a folder that has to stay yours on a NAS (Unraid: `99` and `100`). Never `0`: Trackhop does not run as root. |
| `SPOTIFY_CLIENT_ID`, `TIDAL_CLIENT_ID`, `DEEZER_APP_ID`, `GOOGLE_CLIENT_ID`, `LASTFM_API_KEY` | none | Your keys, if you'd rather pass them here than type them in the page. |
| `TICKETMASTER_API_KEY` | none | A Ticketmaster Consumer Key (never its secret) for Tools › Concerts, for everyone on this server; each person can also save their own in Settings. Without one, MusicBrainz's dates only. |
| `SETLISTFM_API_KEY` | none | A setlist.fm API key for setlist.fm links and Tools › Setlists, for everyone on this server; each person can also save their own in Settings. |
| `LASTFM_SHARED_SECRET` | none | The "Shared secret" of your Last.fm API key: needed only to love tracks on Last.fm. |
| `DEEZER_REDIRECT_URL` | `<SONGPORT_URL>/callback` | Deezer's redirect, which must be `https`. |

Everything lives in the `/data` volume: `store.json` (syncs, reports, match cache, settings),
`tokens.json` (sign-ins, readable only by the container's user), `songport.log`, and `csv/` for
playlist files. Back that folder up and you have backed up Trackhop.

The folder must be writable by the user Trackhop runs as (`PUID`, or the image's own). A folder
created by Docker for a bind mount is given to that user at the start; on a network share that
refuses it (NFS, SMB) Trackhop starts anyway when it can write there, and otherwise says which
`PUID`/`PGID` to set.

**Going back a version** (`:2.3.0` → `:2.2.6`) is fine for the syncs themselves. Settings that only
the newer version has are left at their defaults, and a version from 2.3 on keeps the newer file
beside the data as `store.json.newer-…`; going forward again later reads it as before.

## Services

| Service | On the server | What you need |
|---|---|---|
| Spotify | yes | Your own key from developer.spotify.com (Spotify gives it only to Premium accounts) |
| YouTube | yes | Your own Google OAuth client (with its secret): [step by step](youtube-google-key), or [guided in Google Cloud Shell](https://console.cloud.google.com/?cloudshell=true&cloudshell_git_repo=https://github.com/xlollx/trackhop&cloudshell_tutorial=cloudshell/youtube-google-key.md&cloudshell_workspace=cloudshell) |
| TIDAL | yes | Your own key from developer.tidal.com |
| iBroadcast (preview) | yes | Your own app (*Apps › developer* on media.ibroadcast.com): its client ID, with the redirect shown in the page. Nothing is shared, no secret is kept |
| Deezer | yes (preview) | An app id you already have (Deezer makes no new ones) and an `https` address; without one, *Deezer (web)* below |
| Navidrome / Subsonic, Jellyfin, Emby (preview) | yes | The server's address and your login; Jellyfin also with [Quick Connect](#jellyfin-quick-connect) |
| Plex | yes | **Sign in with Plex** and pick your server, or its address and token |
| Koel (preview) | yes | The server's address, your Koel email and the Subsonic API key from your Koel profile (*Profile › Subsonic*), not your Koel password |
| Funkwhale (preview) | yes | The pod's address, your username and the Subsonic password from *Settings › Subsonic*, not your account password |
| Synology Audio Station (experimental) | yes | Your NAS address with the DSM port and your DSM login; no 2-step verification on that account. [More](synology-audio-station) |
| Last.fm | yes, as a source; Loved tracks also as a target | Your user name (a public profile is read without a key). To love tracks: an API key and secret of a **Last.fm Pro** account and your password once (only the session Last.fm gives back is kept), or the cookies of a browser signed in to last.fm (unofficial) |
| ListenBrainz | yes (preview); a target too with your token | Your user name; add your user token to write playlists and loved tracks |
| SoundCloud | yes, as a source (unofficial) | Nothing: pick it as the source of a new sync and paste a public set or likes link. [More](soundcloud) |
| NetEase Cloud Music, QQ Music, Anghami | yes, as sources (unofficial) | Nothing: pick one as the source of a new sync and paste a public playlist link. [More](netease-qq-music) |
| JioSaavn | yes, as a source (unofficial) | Nothing: pick it as the source of a new sync and paste a public playlist, album or song link |
| Gaana | yes (unofficial, experimental) | Paste the session of a browser signed in to gaana.com, see [below](#gaana-unofficial); or nothing: pick **Gaana (public links, unofficial)** as the source and paste a public playlist link. [More](gaana) |
| Yandex Music | yes, as a source (unofficial, experimental, not yet tried by us on a real account) | A token of your own; it works only where Yandex Music does, the server's country included. [More](yandex-music) |
| Audiomack | yes (unofficial, experimental) | The `otoken` and `osecret` cookies of a browser signed in to audiomack.com, see [below](#audiomack-unofficial) |
| CSV files | yes | Put them in `csv/` inside the data volume |
| YouTube Music | yes (unofficial, experimental) | The cookies of a browser where you are signed in: [see below](#youtube-music-unofficial) |
| Spotify (web) | only with [Trackhop's browser](#sign-in-with-the-browser): Spotify changed its page; or use your own key above (unofficial, experimental) | The `sp_dc` cookie of a browser where you are signed in: [see below](#spotify-and-deezer-without-a-key-unofficial) |
| Deezer (web) | yes (unofficial) | The `arl` cookie of a browser where you are signed in: [see below](#spotify-and-deezer-without-a-key-unofficial) |
| LiveOne, Qobuz (web) | yes (unofficial) | A session copied from a browser where you are signed in: [LiveOne](#liveone-unofficial), [Qobuz](#qobuz-unofficial) |
| Anghami (web) | yes (unofficial, preview) | A session copied from a browser where you are signed in: [Anghami](#anghami-unofficial) |
| Apple Music, SoundCloud with your account (unofficial, preview) | yes, with [Trackhop's browser](#sign-in-with-the-browser) | Your usual sign-in, in a window inside Trackhop's page |
| Amazon Music (unofficial, preview) | yes, with [Trackhop's browser](#sign-in-with-the-browser), after a notice | The same. [Read this first](#amazon-music-on-linux) |

The connectors that take a session copied from a browser can use that same window instead: nothing to
copy.

## Sign in with the browser

*(Preview: tried by us on made-up pages only, not yet on real accounts. Google, Spotify, Apple,
SoundCloud or Amazon may refuse a sign-in there: then Trackhop says so, and where a session can be
pasted that way stays.)*

A server has no screen, so Trackhop brings its own browser: an ordinary Chromium that runs next to it
and whose window you see and use inside Trackhop's page, from a computer or a phone. Open
**Services**, pick the service, press **Sign in with the browser** and sign in as you always do; then
press **I have signed in**. The window's own address bar shows where you are. While you sign in nothing
controls that browser. What you type goes through Trackhop's page and server to that window, as through
a remote screen: Trackhop does not save it and writes it nowhere. Once the window is closed it reads the
session from the browser's profile, and keeps it in the data volume like the pasted ones.

**It needs a password on Trackhop** (`SONGPORT_PASSWORD`): without one the button is not there, because
anyone who reaches the server could use the browser and the accounts signed in there. With one, that
password opens them too: choose a good one.

With it these work here: **Apple Music** without a key, **SoundCloud** with your account, **Amazon
Music**, and without copying cookies **YouTube Music**, **Spotify (web)**, **Deezer (web)**,
**Audiomack**, **LiveOne**, **Tunefind**, **Gaana**, **Qobuz** and **Anghami**. The browser also opens
by itself, unseen, when one of them needs its session renewed.

**Two containers** (the better way, wherever you have a compose file). The second one runs the image with
the browser. It has no way to the internet but through Trackhop, and cannot see Trackhop's data:

```yaml
services:
  trackhop:
    image: ghcr.io/xlollx/trackhop:latest
    container_name: trackhop
    restart: unless-stopped
    ports:
      - "8080:8080"
    volumes:
      - ./trackhop-data:/data
    environment:
      SONGPORT_URL: http://127.0.0.1:8080
      SONGPORT_PASSWORD: choose-one
      TZ: Europe/Rome
      TRACKHOP_BROWSER_HOST: trackhop-browser
    networks: [default, browser]

  trackhop-browser:
    image: the-image-with-the-browser
    container_name: trackhop-browser
    command: browser
    restart: unless-stopped
    security_opt:
      - no-new-privileges:true
      # Turns on Chromium's own sandbox, which Docker's default rules refuse: read below what it costs.
      # - seccomp=unconfined
    volumes:
      - trackhop-browser:/browser
    networks: [browser]

networks:
  browser:
    internal: true

volumes:
  trackhop-browser:
```

Keep both on the same machine, never publish a port of the second container, and put no other container
on the `browser` network: what passes there is not encrypted. Its volume holds the profiles, where your
accounts are signed in: a copy of it is as good as your passwords. Delete it and you sign in again,
nothing else; signing out of a service in Trackhop deletes that service's profile.

**One container** (CapRover, Dokploy, Unraid, a NAS that runs one container per app): easier, and **less
protected**. The browser is in the same container as Trackhop, with the container's own network: a page
that broke out of Chromium would be next to the server and could reach your home network, past the
limits below. Use two containers wherever you can. Otherwise change the image
from `ghcr.io/xlollx/trackhop:latest` to **the image with the browser** and keep the rest: same
volume, same settings. It is the same Trackhop with the browser inside; go back by changing the image
again.

- **CapRover**: the app's *Deployment* tab, *Deploy via ImageName*.
- **Dokploy**: the image's line in the service's compose file.
- **Unraid**: *Docker*, the container, *Edit*, **Repository**.
- **Umbrel**: its apps run as a fixed user, and the browser must not share that user with your data: it
  needs the second container, which our Umbrel app does not have yet.

**What it takes.** The browser starts only for a sign-in or a renewal, one at a time, and closes by
itself: give the server 1 GB of free memory for those moments. The image with the browser is about
480 MB to download (the plain image is 130) and 1.1 GB on disk. It is made again every week with
Chromium's security updates, also when Trackhop has no new version: pull it now and then, as you do for
the other one.

**Does it work here?** `docker exec trackhop-browser trackhop-entrypoint browser check` (in one
container, `docker exec trackhop …`) opens a window on an empty page and says so.

**Good to know**

- **Use https** if you open Trackhop from outside your home: the page shows a warning on plain http,
  because a password is typed there.
- The window closes after 5 minutes without a tap, and 30 minutes at most. One person at a time uses the
  browser: on a server with several people the others are asked to wait.
- The pages in that browser reach only the internet, by IPv4: Trackhop refuses your home network, itself
  and any IPv6 address. They open no files, download nothing and do not see your clipboard (what you paste
  is typed as text). This holds as long as Chromium does: see the next point and *One container* above.
- **Chromium's own sandbox** keeps a page that finds a hole in Chromium shut in. Docker's default rules
  refuse what it needs, so it is usually off, and the sign-in page and the log say so:
  [how to turn it on](#chromiums-own-sandbox).
- A CAPTCHA, a code by text message, a confirmation on your phone: answer them in the window as you
  would anywhere. Trackhop never answers for you.
- Turn it off in **Settings**, or with `TRACKHOP_BROWSER=off`.
- `TRACKHOP_BROWSER_KEY`, the same long text on both containers, is needed only if several Trackhops
  share a Docker network: without it the browser's container keeps to the first Trackhop that called it.

### Chromium's own sandbox

Chromium shuts each page in a box of its own, made with the system's *namespaces*. Docker's default
filter of system calls (*seccomp*) refuses them to a container's programs: seen with Docker 28 and 29. Then
Trackhop starts Chromium without its sandbox, and only the container is left around the page. In that
container there are the profiles of everybody who signed in there.

`docker logs trackhop-browser` says how it is, and so does
`docker exec trackhop-browser trackhop-entrypoint browser check`:

> Chromium's own sandbox: OFF, because this container's rules refuse it.

To turn it on, take away Docker's filter **from the second container only**: in the compose file above,
the line `- seccomp=unconfined` under `security_opt`; with `docker run`,
`--security-opt seccomp=unconfined`. Start it again: it says *on* where the computer's own system allows
it. If it still says *OFF*, the refusal is that system's and not Docker's: take the line out again, because
then it costs what follows and gives nothing.

What it costs: the programs in that container may then ask the system's kernel for things Docker normally
refuses. With two containers it is a good exchange: that container has no way to the internet of its own,
runs the browser as an ordinary user and holds nothing of Trackhop's. With one container it is not: the filter would go
from the server too.

### Amazon Music on Linux

Trackhop shows this before the first sign-in, and does nothing until you accept it:

> **Amazon Music on Linux: read this first**
>
> Amazon Music does not support Linux. To open it, Trackhop presents itself to Amazon as a Windows
> computer. This is not an official way and Trackhop has no ties to Amazon. Amazon can stop accepting it
> at any time, ask you to sign in again or limit your account. You use it at your own risk: the
> developers of Trackhop are not liable for blocks or losses on the account.

It applies to Docker and to Trackhop Desktop on Linux; on Windows and macOS nothing is changed. Trackhop
only opens the player to read and write your playlists, at a gentle pace: it plays and downloads
nothing. If Amazon says no, Trackhop stops, tells you, and does not try again until you sign in again.
If Amazon's page says that the browser is not supported *after* you entered your password, press **I
have signed in** all the same: the sign-in is done. **Turn off Amazon Music here**, on its page, signs
out and forgets your answer.

### More than one account or server

A service can be on the list more than once: two Jellyfin servers (yours and your parents'), two
Spotify accounts, Navidrome at home and at the office. In **Services**, pick
*Jellyfin: Add another account* in **Add a service** (or **Add another account** at the foot of the
service's page), give it a name if you like ("Jellyfin di casa"), then sign in to it as to the
first. Each account keeps its own sign-in; the name can be changed later on its page.

New syncs offer every account on both sides, so a playlist can go from one Jellyfin server to the
other. Only a playlist onto itself is refused. An extra account that a sync uses cannot be removed:
delete or change those syncs first. The main account is removed as before.

Extra accounts work for the official connections (Spotify, YouTube, TIDAL, Deezer with your own
key, which every account of the service shares), the personal servers (Navidrome / Subsonic,
Jellyfin, Emby, Plex), Last.fm and ListenBrainz, and for the connectors signed in with pasted
cookies (YouTube Music, Spotify and Deezer web, LiveOne, Anghami, Qobuz): each account pastes its
own cookies, from a browser signed in to that account, and keeps its own session apart from the
others.

The extra accounts and their names are part of the set-up: *Tools › Backup & restore* and
`GET /api/v1/config` carry them, without the sign-ins, as for the main ones. In
`GET /api/v1/services` an extra account's `id` is `jellyfin@2`, with `serviceId` and `slot`; that id
is the one to use in the other calls. A data folder from an older version reads as it did.
With [several people](#several-people-on-one-server), each person's accounts are their own.

### A music server on the same computer

Inside the container `localhost` is the container itself, not your computer. For a Navidrome, Jellyfin, Emby or Plex
that runs beside Trackhop write:

- the address your computer has on the network, such as `http://192.168.1.10:4533`; or
- the name of its container, such as `http://navidrome:4533`, when the two are in the same compose file or on the same
  Docker network.

Trackhop Desktop is not in a container: there `http://localhost:4533` works.

### Jellyfin Quick Connect

Jellyfin behind single sign-on, or a user without a Jellyfin password: on the Jellyfin service's
page, under the sign-in form, enter the server's address and choose **Sign in with Quick Connect**.
Trackhop shows a code; on a device where you are already signed in to Jellyfin, open your profile ›
*Quick Connect* and enter it. The page notices the approval within a few seconds and signs in. If
Quick Connect is off on the server, the page says so (an administrator turns it on in
*Dashboard › General*). Emby has no Quick Connect.

## YouTube Music (unofficial)

The server talks to music.youtube.com the way the app's built-in YouTube Music connector does,
through the web player's own endpoints, signed in with the cookies of a browser where you are
signed in. It is **not an official API**: Google can change it or block it at any time, and it is
**experimental** on the server.

**Copy the cookies** (a desktop browser, Chrome, Edge or Firefox):

1. Open [music.youtube.com](https://music.youtube.com) and sign in with the account to sync.
2. Open the developer tools (<kbd>F12</kbd>, or <kbd>Ctrl</kbd>+<kbd>Shift</kbd>+<kbd>I</kbd>; on a
   Mac <kbd>Cmd</kbd>+<kbd>Option</kbd>+<kbd>I</kbd>) and pick the **Network** tab.
3. Reload the page, type `browse` in the filter box and click one of the requests that appear (any
   request to `music.youtube.com` will do).
4. Under **Headers**, then **Request Headers**, find `cookie:`, right-click its value and copy it
   (in Firefox: *Raw* view, then select the value).
5. In Trackhop, **Services**, **YouTube Music (unofficial, experimental)**, paste it in *Cookies* and press
   **Connect**. The page checks them with one call before saving.
6. If your playlists live on a **brand account** (a channel of its own under the same Google
   account), pick it under **Channel** on the same page once connected: the list shows the
   account's own channel and its brand accounts by name. Without a choice the account's own channel
   is used, as before.

A `cookies.txt` export or the JSON export of a cookie-editor extension works too: paste the file's
content. Only YouTube's and Google's cookies are kept. Optionally paste your browser's user agent
as well (type `navigator.userAgent` in the developer tools' *Console*): requests then look like that
browser's.

**What to know before using it:**

- **They are as good as your password.** The cookies give full access to that Google account. They
  are stored only in the data volume (`tokens.json`, readable by its owner only) and never written
  to the log. Consider a separate Google account for syncing.
- **They end.** Signing out of that browser session, changing the password or Google rotating them
  ends the cookies: paste fresh ones. To keep them alive longer, copy them from a browser profile
  you then leave alone (a private window ends its cookies when it closes), or sign in with
  [Trackhop's browser](#sign-in-with-the-browser), which renews them by itself.
- **Google's block.** Every call is plain HTTP, which Google's
  abuse detection ("Sorry… unusual traffic") stops sooner. When that happens Trackhop pauses
  YouTube Music for a few minutes, longer each time. Open music.youtube.com in a browser **on the same
  network as the server**, pass Google's check, then paste fresh cookies: that also lifts the pause.
- **Home beats datacenter.** Addresses of VPS and cloud providers are flagged far more often than a
  home connection: a server at home (a NAS, a Raspberry Pi) works best.

**Your own key.** The app's built-in keys only work with the app's own redirect (`songport://`),
so on the server every service that needs a key needs yours. Each service page in Trackhop lists
the steps and shows the exact redirect address to paste. The rules each service sets:

- **Spotify** accepts `http` only on `127.0.0.1`, otherwise `https`. Nothing to set up for that: when
  you open Trackhop at a LAN address (`http://192.168.x.x:8080`, a name), the service page shows
  `https://trackhop.org/oauth-return` as the redirect address. Register that one. It is a static page
  that only hands the sign-in's answer on to the address you opened Trackhop at, inside your own
  browser (the server puts that address in the sign-in's `state`); nothing is stored or sent anywhere
  else. If that address is not on a home network, the page shows it and asks before going on: say yes
  only if it is your Trackhop and you have just started the sign-in. The address comes from the page you opened, so a wrong `SONGPORT_URL` no longer matters.
  Alternatives: open Trackhop at `http://127.0.0.1:8080` from the server itself (then
  `<SONGPORT_URL>/callback` is accepted as it is), or put Trackhop behind a reverse proxy with https and
  set `SONGPORT_URL` to it.
- **Google (YouTube)**: create a *Web application* OAuth client, add the redirect address the service page shows (`https://trackhop.org/oauth-return`, or
  `<SONGPORT_URL>/callback` on `127.0.0.1`/`localhost`/https) as an
  authorized redirect URI, add your Gmail as a **test user**, and paste both the client ID and the
  client secret. Google accepts `http` only for `127.0.0.1` and `localhost`. Every click and every
  error: [YouTube Music with your own Google key](youtube-google-key).

Open the page at the same address as `SONGPORT_URL` (`127.0.0.1`, not `localhost`): the service
sends you back there after the sign-in. Spotify no longer accepts `localhost` at all.
- **Deezer** wants an `https` redirect.
- **TIDAL** takes the redirect you register.

Signing in from another computer than the server is fine, as long as `SONGPORT_URL` is the
address that computer's browser uses.

## Spotify and Deezer without a key (unofficial)

*Spotify (web)* and *Deezer (web)* talk to the web players' own backends, as the app's connectors of
the same name do, signed in with the cookies of a browser where you are signed in. **Not an
official API**: against the services' terms, they can stop working when the players change, and
they are **experimental** on the server. *Spotify (web)* needs
[Trackhop's browser](#sign-in-with-the-browser) since a change on Spotify's side: without it use
*Spotify* with your own key.

**Copy the cookie** (a desktop browser): sign in on [open.spotify.com](https://open.spotify.com)
or [deezer.com](https://www.deezer.com), open the developer tools (<kbd>F12</kbd>), then
**Application** (Firefox: **Storage**) › **Cookies** › `https://open.spotify.com` (or
`https://www.deezer.com`). Copy `sp_dc` for Spotify (with `sp_key` and `sp_t` when listed) or `arl`
for Deezer as `name=value`, several joined by `; `, and paste them in Trackhop, **Services**, in the
connector's *Cookies*. The `cookie:` header of a request, a `cookies.txt` or a JSON export work too.

On a Deezer **Family** plan, the connector's page then shows a *Profile* card: pick whose
playlists and favourites to use (the account holder's, or another profile the holder may switch
to). The choice is kept and every new session is moved there again; if Deezer refuses the switch,
the sync stops instead of using another profile. Also through the [API](#api) and `trackhop services profile deezer_bridge [<profile>]`.

The official *Deezer* connection is listed only when this server already has an app id
(`DEEZER_APP_ID` or one saved on its page): Deezer no longer accepts new apps that use its API.

The same cautions as YouTube Music apply: the cookies are as good as your password, and they end
when you sign out in that browser. Spotify's access token is read from the player page fetched with
the cookies: when that page answers as a signed-out visitor, Trackhop says the cookies have expired.
Paste fresh ones then.

open.spotify.com no longer puts the token in its page. With [Trackhop's browser](#sign-in-with-the-browser)
next to the server, Spotify's own web player runs there with your session and hands out the token, as in
the phone app.

## LiveOne (unofficial)

LiveOne (formerly Slacker Radio) has no public API: Trackhop goes through liveone.com's own web
player, unofficial and experimental, like the web connectors above. No developer key.

1. In a desktop browser, sign in to [liveone.com](https://www.liveone.com).
2. Open the developer tools (F12), then **Application** (**Storage** in Firefox) › **Local storage** ›
   `https://www.liveone.com`, and copy the whole value of **`slackerUser`** (it holds the refresh token).
3. In Trackhop, **Services › Add › LiveOne (web)**, paste it and press **Connect**.

Trackhop renews the session from the refresh token in it as the player does; it lasts until you sign out of
LiveOne in that browser. It is as good as your password: keep it to yourself.

What works: a free account's **presets**, shown as the liked songs, as a source and as a target
(songs are added, not removed); search. Not yet: playlists of your own (they need LiveOne's paid
plan), removing songs, and stations as a radio source (LiveOne plays them only in the US).

## Anghami (unofficial)

Anghami has no public API: Trackhop goes through play.anghami.com's own web player, unofficial and
experimental, like the web connectors above. No developer key. (Public playlist links work without any of
this: paste them as the source of a sync.)

1. In a desktop browser, sign in to [play.anghami.com](https://play.anghami.com).
2. Open the developer tools (F12), then **Network**; type `gateway` in the filter and open your library.
3. Right-click one of the `gateway.php` requests › **Copy** › **Copy URL**.
4. In Trackhop, **Services › Add › Anghami (web)**, paste it and press **Connect**.

The `sid` in that address is the session: it lasts until you sign out of Anghami in that browser, and
it is as good as your password, so keep it to yourself.

What works: your playlists and your liked songs, as a source and as a target (add, remove, create,
rename, delete); search.

## Qobuz (unofficial)

Qobuz gives its API only to approved partners: Trackhop goes through play.qobuz.com's own web
player, unofficial and experimental, like the web connectors above. No developer key.

1. In a desktop browser, sign in to [play.qobuz.com](https://play.qobuz.com).
2. Open the developer tools (F12), then **Network**; type `api.json` in the filter and open your playlists.
3. Right-click one of the requests › **Copy** › **Copy as cURL** (or copy its request headers).
4. In Trackhop, **Services › Add › Qobuz (web)**, paste it and press **Connect**.

What Trackhop keeps is the `X-User-Auth-Token` of that request: it lasts until you sign out of Qobuz in
that browser, and it is as good as your password, so keep it to yourself.

What works: your playlists and your favourite tracks, as a source and as a target (add, remove,
create, rename, public or private, delete); search, by ISRC first.

## Gaana (unofficial)

Gaana has no interface for other apps: Trackhop goes through gaana.com's own website, unofficial and
experimental, like the web connectors above. No developer key.

1. In a desktop browser, sign in to [gaana.com](https://gaana.com).
2. Open the developer tools (F12), then **Network**; type `token=` in the filter and open your library.
3. Right-click one of the requests to `api.gaana.com` › **Copy** › **Copy as cURL** (or copy the
   `uToken` entry under **Application › Local storage**).
4. In Trackhop, **Services › Add › Gaana (web)**, paste it and press **Connect**.

What Trackhop keeps is the `token` of that request: it lasts until you sign out of Gaana in that
browser, and it is as good as your password, so keep it to yourself.

What works: your playlists and your favourite songs, as a source and as a target (add, remove,
create, rename, delete); search, where a song with the same ISRC is the match. [More](gaana)

## Audiomack (unofficial)

Audiomack has no public API (its support says so): Trackhop goes through audiomack.com's own website,
unofficial and experimental, against Audiomack's terms and liable to stop working when the site changes. No
developer key: the values the site signs its requests with are read from the site's own scripts when
needed, never stored in Trackhop.

1. In a desktop browser, sign in to [audiomack.com](https://audiomack.com).
2. Open the developer tools (F12), then **Application** (**Storage** in Firefox) › **Cookies** › `https://audiomack.com`.
3. Copy the `otoken` and `osecret` cookies as `otoken=…; osecret=…`.
4. In Trackhop, **Services › Add › Audiomack (web)**, paste them and press **Connect**.

They are as good as your password: keep them to yourself. When the session ends Trackhop says to sign
in again: paste fresh ones.

What works: your playlists and your favourites (as liked songs), as a source and as a target (add,
remove, create, delete); search, matched by title, artist and length (Audiomack's search gives no
ISRC). No reordering and no renaming.

## Multi syncs

The same playlist on several services at once: a **multi sync**, as in the app. On the home page,
**New sync › Multi sync**, then choose at the top:

- **Copy from one**: what you change in the first one reaches the others. Pick the playlist it
  starts from, then those that receive.
- **Keep them equal**: what you add or remove in any of them reaches all the others. Tick the
  services, each with its playlist (one of yours, or a new one of the same name). The first time,
  songs are merged: every playlist gets the ones it lacks and none is removed. The order may differ
  from one service to another.

For each playlist there is one question, *If you change something in this playlist?*:

- **It reaches all the others**: they update each other.
- **It stays only here**: it gets the others' songs and keeps your additions.
- **It goes back like the others**: an exact copy; extra songs are removed. The page asks before it makes
  one of a playlist you already have. Asked for by a script, its own songs stay until you confirm
  (`confirm` in the API, `--yes` on the command line). Until then the card says *To confirm*: open it to
  see the songs that would go and to say yes.

Equal and receiving playlists can be in the same multi sync: those that only receive are listed
under the equal ones. Only a playlist that really can is kept equal: it must be yours, on a service
that lets Trackhop add and remove songs. One whose songs can't be removed only receives. One that can
only be read (a chart, a radio, someone else's playlist) can be the one *Copy from one* starts from,
nothing else. The page says why beside each, and the API refuses the rest with the same reason (400).

*Copy from one* only reads the playlist it starts from and never writes to it, in every multi sync made
from 2.5.0 on. One made before goes on as it did. A multi sync you already have with a playlist that
can't really be kept equal (on Apple Music where it refuses removals, one you follow, YouTube's Liked
music, the favourites of Gaana, Audius, Audiomack and Jamendo, which come with no count to check them against…) is not changed: its page says which one and why.

When a multi sync starts anew (handed over, brought with a file, a playlist added again), the songs of
the playlists that update each other are put together, and nothing is removed. What only a service
that never removes still has is not passed on, since you may have removed it elsewhere: the run says
how many songs, and how to pass one on.

**Create and sync** makes it and runs it a first time. A multi sync is one card on the home page,
with a plain line (*From Spotify to 2 playlists*, *3 playlists always equal*, *2 equal playlists, 1
that receives*), its services' logos with → or ⇄ between them, what its last run added and removed,
each song counted once (*1 song added on 6 services*; it opens the list, one row per song: *removed from 2: Deezer, TIDAL* or *removed from all 3*,
and the name each service used), the songs not found, its schedule, last run and state, **Sync now**
and **Open**.

Its page (**Open**) starts with what it is, its last run in songs, when it runs next and **Sync now**.
*Needs you* comes next, only when something does: removals on hold with the reason, songs not found
or to check, a service that failed, each with its button. Then the same choice, and the playlists by
what happens to them: each says how it stands and what the last run added and removed there, and
opens *What the last sync did here*, the songs of that run and of the four before it. Songs you ignored
in an earlier review are listed there too, each with **Let in again**: the next sync looks for it. The last five
runs are under them, each opening its songs. The names come from the run history kept on this server.
Under **More** a playlist has its question, **Change playlist** and **Remove from this sync** (the
playlist stays as it is). **+ Add a playlist** shows first the services that can be kept equal, then
those that only receive. Changing the choice or an answer first says what the next sync does because
of it, and nothing changes before **Save**. The page has the schedule, the name, *Pause* and
**Delete multi sync** too. While it runs, each playlist says *Waiting*, *Syncing*, *Done +2 −1* or
*Failed*. A run takes its syncs in one go: the changes of the playlists that update the others go
into the multi sync's own list first, one after the other, then that list into every playlist, up to
three at once and never two on one service, so a slow service does not hold the others back and one
run carries a change everywhere. Its schedule runs it the same way, as one run, never its services
each at its own time. A playlist's songs not found are in its review, as for any sync.

**See matches** (on its page and in its card's menu, in the app too) shows its songs one by one with the
song matched to each, on one of its playlists at a time: choose it at the top. The songs are all there
at once, no service is asked; **Read the playlist** only adds the names of those on that service. A
match can be changed or forgotten there, as in any sync's matches.

A card *multi sync with no playlist to start from* is one whose first sync was deleted by itself from
the command line, the API or an assistant, which earlier versions allowed: it still runs on the
others. **Delete multi sync** ends it (every playlist stays as it is); **Open** can choose the one it
starts from.

These are the app's multi syncs, made and run by the same engine: one handed over from the phone
([how](#hand-a-sync-over-to-the-server)), or brought with a configuration file, works the same here.
On a server with [several people](#several-people-on-one-server), each person's multi syncs are their own.

## Radio syncs

A radio sync listens to an internet radio in the hours you choose and saves the songs it plays to a
playlist on any service: the morning show's music in your Spotify, a station's evening mix on
YouTube Music. On the home page, **New radio sync**:

1. **Find the station** by name (from [radio-browser.info](https://www.radio-browser.info), a free
   directory of some 50,000 radios), or paste its stream's address.
2. **Pick where the songs go**: a service, then a playlist or a new one.
3. **Pick the days and the hours.** The same time twice listens all day; an end before the start runs
   past midnight (Friday 22:00–02:00 listens into Saturday night).

While its window is open, Trackhop reads the title of each song the station sends with its stream
(Icecast and Shoutcast do, as most internet radios and the streams of FM stations); the audio itself
is read and dropped, never kept. Each new song is noted once in a File playlist of its own
(*Radio - <station>*), the station's announcements, adverts and news left out, and the sync takes
them to your playlist every 10 minutes and once more when the window closes, matched as any sync.
Its card wears a radio and says what is on air.

A station that sends no titles is reported on the card ("this stream sends no song titles"): try
another of its streams (an MP3 one rather than HLS), or another station. Listening uses the
station's bandwidth (128 kbps is about 60 MB an hour) on the server and on Trackhop Desktop, which
are always on. The Android app has radio syncs too: there the phone samples the stream every 2
minutes, on Wi‑Fi by default, instead of listening throughout ([guide](radio)).

## Several people on one server

One container can serve the whole household: each person signs in with their own user name and
password and has a Trackhop of their own, with their own services, syncs, files, backups and log.
Nobody sees the others'. Add `SONGPORT_MULTIUSER`:

```yaml
    environment:
      SONGPORT_URL: http://<NAS-IP>:8080   # example: http://192.168.1.10:8080
      SONGPORT_PASSWORD: choose-one        # the admin's password
      SONGPORT_MULTIUSER: "true"
```

1. Open the page and sign in as **admin** (or the name in `SONGPORT_USER`, if you set one), with
   `SONGPORT_PASSWORD`.
2. In **Users**, add each person with a user name and what they may use (below), then **Create an
   invitation link** and send it to them (a message, an email…).
3. They open the link, choose their own password and are in: they connect their own services. From
   then on they sign in at the same address with their name and password. The 👤 link with their
   name, in the top bar, is where they change their password or sign out.

- **Invitation links** work once, for 7 days, and are shown only when made. Lost or expired? In
  **Users**, *New link* makes another (the old one stops working); *Cancel invitation* ends it. The
  link starts with `SONGPORT_URL`, so set that to the address the others reach. Rather choose the
  password yourself? Under *Or choose their password yourself*, then tell them name and password.

- **What each person may use**, ticked by the admin in **Users** and changed there at any time:
  - *Co-admin*: manages the others as the admin does (not themselves: another admin does that).
  - *Unofficial connectors*: YouTube Music, Spotify and Deezer with browser cookies; NetEase, QQ
    Music, JioSaavn, Gaana and SoundCloud links; Yandex Music. Off, they are not even offered. A service may limit an account that
    uses them, so it is the admin's call.
  - *Radio syncs*: the server listens to a station for hours, with its bandwidth.
  - *Folders on the server*: backups copied to a folder of the server.
  - *API and command line*: the API's token, the webhook and the `trackhop` command.

  A new person gets everything but co-admin; people added with 0.6.0 too. A change restarts that
  person's Trackhop (a sync running at that moment starts again at its next turn). Each person sees
  what they may use under their name.
- **Forgotten passwords.** Someone else's: the admin (or a co-admin) sets a new one in **Users** ›
  *Forgot the password?*; they are signed out everywhere and can change it afterwards. The admin's:
  it is `SONGPORT_PASSWORD` in the container's settings (the Compose file, or the container's
  environment in Portainer, Unraid, Synology…): read it there, or set a new one and restart the
  container. Nothing else changes, and the admin's old sessions end.
- **What was there stays the admin's.** A server used by one person before carries on as the
  admin's Trackhop: same services, same syncs. The others start empty.
- **Scheduled syncs run for everyone**, signed in or not.
- **Data**: each person's is in `/data/users/<name>`, the admin's in `/data` as before. Removing
  someone stops their Trackhop and moves their folder to `/data/users-removed`, to delete when you
  no longer need it.
- **Sign-ins to the services** come back to the person who started them, through the same
  `SONGPORT_URL`: nothing to set per person. With your own Spotify or Google keys, they are shared by
  everyone on the server; Spotify's own limits on how many people a key in development mode serves
  apply.
- **The command line** works for each person: `docker exec trackhop trackhop --user anna status`
  (without `--user`, the admin's). The API's token is per person too (Tools › API), and says whose
  Trackhop answers.
- **Folders of the server** (the copies of the backups, the missing songs, the games, Kodi, Clone Hero, the folder a shared playlist's group meets in): each person picks their own folder in the place you set with `TRACKHOP_FOLDERS_BASE`, or one inside it: `/people/anna` with `TRACKHOP_FOLDERS_BASE=/people`. Without that place only whoever manages the server chooses folders. A folder chosen before 2.6.0 stays as it is.
- **A [watched folder](export-playlist-csv#watched-folder)**: only the one with the person's user name in that place (`/people/anna`), not one inside it; without it, nobody but whoever manages the server can watch a folder. Whoever manages it may choose any on the page.
- **Addresses the server calls for someone**: the people you add make the server call the addresses
  they give (their Jellyfin or Navidrome, a webhook, a radio stream), from your network. The server's
  own address (`localhost`, `127.0.0.1`) and link-local ones (`169.254.…`, a cloud's metadata) are
  refused to everyone but the admin; the rest of your network is not: add only people you trust.
- Each person's Trackhop takes some memory of its own: fine for a household, not meant for strangers
  sharing one server.

Without `SONGPORT_MULTIUSER` nothing changes: one Trackhop, one password, any user name.

## One-click installs

The same image, installed from the app store of your server's system:

- **Umbrel**: *App Store › ⋯ › Community App Stores*, add `https://github.com/xlollx/umbrel-apps`,
  then *Trackhop* in the *Trackhop App Store*. It opens on port 8642, behind Umbrel's own sign-in.
- **Unraid**: *Apps* (Community Applications), search **Trackhop**. The template keeps the data in
  `/mnt/user/appdata/trackhop` with `PUID` 99 and `PGID` 100, like Unraid's other apps. By
  hand it is *Docker › Add Container* ([how](playlist-sync-nas#per-system)).
- **CapRover**: *Apps › One-Click Apps/Databases*, search **Trackhop**: choose an app name and a
  password (at least 8 characters). Turn on HTTPS for the app before signing in.
- **Dokploy**: in a project, *Create Service › Template*, search **Trackhop**, then *Create* and
  *Deploy*. Dokploy makes a password for you: it is `SONGPORT_PASSWORD` in the service's
  *Environment* tab. Turn on HTTPS for its domain before signing in.

## On Azure

[![Deploy to Azure](https://aka.ms/deploytoazurebutton)](https://portal.azure.com/#create/Microsoft.Template/uri/https%3A%2F%2Fraw.githubusercontent.com%2Fxlollx%2FTrackhop%2Fmain%2Fpackaging%2Fazure%2Fazuredeploy.json)

No server at home? The button creates Trackhop on **Azure Container Apps** in your own subscription:
a small app that is always on, with an HTTPS address, and its data on an Azure Files share. You choose a
name, a region, a user name and a password; the address is shown at the end of the deployment.
It is billed to your Azure subscription: about $5 a month in most regions when it sits idle between syncs, up to about $15 if it is busy all the time (estimate from Azure's list prices for Container Apps after its monthly free grant; storage costs cents) (check the
[pricing calculator](https://azure.microsoft.com/pricing/calculator/) for your region); to remove it, delete the resource group.
From a datacenter, use the official connectors: the unofficial ones are blocked more often.
Details: [packaging/azure](https://github.com/xlollx/Trackhop/tree/main/packaging/azure).

## On Render or Railway

Two more ways to have Trackhop online without a server, in your own account and billed by the
provider:

- **Render**: [Deploy to Render](https://render.com/deploy?repo=https://github.com/xlollx/Trackhop)
  creates the service with a disk for its data (a disk needs a paid instance) and a random password,
  shown in the service's *Environment*. The address is Render's own `https://…onrender.com`.
- **Railway**: [Deploy on Railway](https://railway.com/deploy/NC9rYj?referralCode=a8qH2n) creates the
  service with a volume and a random password (in the service's *Variables*), on Railway's
  `https://…up.railway.app` address.

As on Azure, the official connectors work best from a datacenter.

## Behind a reverse proxy

Point the proxy at port 8080 and set `SONGPORT_URL` to the public `https://` address. Trackhop
needs nothing else: no websockets. `/health` answers `ok` without a password, for health checks.

If the pages open but every button answers that Trackhop did not take the change, the proxy passes on a `Host` that is
not the address in your browser and `SONGPORT_URL` does not say it either. Set `SONGPORT_URL`, or make the proxy keep the
address: `proxy_set_header Host $http_host;` with nginx, `ProxyPreserveHost On` with Apache.

Wrong passwords make the client that sent them wait, longer each time (a few seconds, up to 15
minutes). Many of them for one account, from anywhere, make new clients wait up to a minute too;
where you signed in before is never kept waiting. Behind a proxy that client is the one the proxy names in
`X-Forwarded-For` (or `X-Real-IP`): Caddy and Traefik send it by themselves; with nginx add
`proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;`. Trackhop believes that header only
from a proxy on the same machine or a private network. Without it, everyone comes from the proxy's
address and shares one client's wait. The same wrong password sent again and again (an old bookmark, a
monitor with a stale password) counts once.

A browser that signed in once is remembered for 30 days (a cookie only your password can make): its
own tries count apart from everyone else's. So where every visitor arrives from one address and there
is no proxy to tell them apart (Docker Desktop on Windows or macOS, rootless Docker or Podman with the
port open), a bot guessing passwords does not lock you out of a browser you have used before. A new
browser still shares the wait with the bot: sign in from one you used before, or put a reverse proxy in front.

### Under a sub-path

To serve Trackhop at `https://host/trackhop/`, set `SONGPORT_URL=https://host/trackhop`. Links,
forms and redirects then carry `/trackhop`, and the sign-in callback is
`https://host/trackhop/callback`. The proxy may strip the prefix or keep it: both work.

**AI assistants that sign in** (Claude, ChatGPT…) may look for the sign-in at the root of the address,
outside the sub-path. If one cannot connect, send these two addresses to Trackhop too, as they are
(with `trackhop` as in your `SONGPORT_URL`): `/.well-known/oauth-authorization-server/trackhop` and
`/.well-known/oauth-protected-resource/trackhop/mcp`. With nginx:

```nginx
location = /.well-known/oauth-authorization-server/trackhop { proxy_pass http://127.0.0.1:8080; }
location = /.well-known/oauth-protected-resource/trackhop/mcp { proxy_pass http://127.0.0.1:8080; }
```

## On your phone, as an app

Trackhop's page can sit on your phone's home screen and open full screen, like an app (a PWA):
the syncs keep running on the server, so it works with the phone off too.

- **iPhone, iPad**: open the page in Safari, *Share › Add to Home Screen*. The first time it opens
  from the home screen it asks for the password again (it keeps its own sign-in).
- **Android**: open the page in Chrome. With an `https://` address (a [reverse proxy](#behind-a-reverse-proxy),
  Tailscale…), *⋮ › Install app*; on a plain `http://192.168.…` address Chrome only offers
  *⋮ › Add to Home screen*, a shortcut that opens in the browser.

It shows the server's pages live, nothing is kept on the phone; if the server is off or out of
reach, it says so. Connect the services (Spotify and the others) from a browser: their sign-in can
leave the home-screen app and not come back to it.

## How it runs

- Scheduled syncs (hourly, every 6 hours, daily, weekly) start on their own; the page also has
  *Run now*, *Pause* and *Stop*. *Stop all*, on the home page while syncs run, also reaches the ones
  that wait for their place: they do not start.
- A scheduled run whose two sides are unchanged since last time is skipped, as in the app.
- A scheduled run that finds no network is retried after 15 minutes.
- **Two-way**: tick it in a new sync's form or on a sync's page, between two existing playlists of
  yours, and Trackhop also makes the reverse sync (marked ↔), so what you add on either side reaches
  the other. The ↔ sync follows the first one's timing, colour, label, tags and star. With *removals
  too*, a track you remove on one side is removed on the other. Untick it and the ↔ sync is deleted;
  the playlists stay as they are. *Turn off* and *Delete* on either of the two act on both.
- **Removals held back**: a run that would remove a quarter or more of the destination (or of what
  a two-way pair had in common) keeps those tracks, because a playlist the service listed only in
  part looks the same. The sync then says *N removals held back*: open it to see them, tick *Remove
  these N tracks* and run. The confirmation serves one run started by hand, within 12 hours; a
  scheduled run never removes them.
- **Many syncs at once**: when four or more syncs read or write the same service (Spotify, YouTube
  Music, the unofficial web connectors…) within the same half hour, the service can take it for
  unusual traffic and turn some away. The home page then shows a card, as the app does: *Got it*
  hides it until the group changes, *Show them* lists those syncs, *Spread them* shows new times
  (each sync a little after the one before; days and frequency stay) and saves them only after
  *Confirm*. The same from the [API](#api) (`/api/v1/syncs/crowded`, `/api/v1/syncs/spread`) and
  the [command line](cli) (`trackhop crowded`, `trackhop spread`).
- The log is in the page, in `docker logs trackhop` (or the name you gave the container), and in
  `songport.log`.
- The times are the container's time zone: set `TZ` ([Start it](#start-it)), or a sync set for 07:30
  runs at 07:30 UTC.
- A sync running for more than 6 hours that has not moved for half an hour is reported in the log
  and on the Notifications page, with its page to stop it: it is never stopped by itself. Two run
  at a time, so the others would wait behind it.
- **Backups** (*Tools › Backup & restore*) keep the last 5 versions of each playlist under **File
  playlists**; older ones go by themselves. The backup folder, if you set one, keeps every version
  unless you choose for how long (*How long to keep the copies in that folder*: for ever from the start,
  or 30 days to a year). Then the older copies are deleted after each backup: only files Trackhop wrote,
  never the newest copy of a playlist or of the set-up, and nothing else in the folder.
- **After you restore a set-up**, Trackhop says what a file cannot bring and you choose again here:
  when the automatic backups run, the folders, and the playlists shared with other people, which need
  a new invite. The settings become the file's; the lists (blocklist, artists and venues you follow,
  services, labels) are joined with yours. The webhook (its address is a secret) is only in the
  encrypted file, and the API token only when you tick *Also the API token*: scripts that use it then
  go on where you restore the file, and nobody can read the token in it. A set-up file that is too large for the memory Trackhop has
  is refused: give it more with `-e JAVA_OPTS=-Xmx2g`.
- **Asking for help**: `GET /api/v1/diagnostics` (or `trackhop diagnostics`) gives the same report
  as the app's Log page: version, system, services, syncs, the last runs and the log since a time
  (`?since=24h`), without tokens, cookies, e-mail addresses, your servers' addresses or your user
  name in folder paths; the names of syncs, playlists and tracks only with `?names=true`.
  `POST /api/v1/report` (or `trackhop report`) makes a GitHub issue ready from it and gives you the
  link that opens it prefilled: nothing is sent, you read it and send it. If GitHub already has an
  issue for the same error (a signature hidden in the text, looked up without an account), it tells
  you to add a comment there, or to update when a newer version fixed it.

## Tools

The page's **Tools** are the app's: Export a playlist, File playlists (upload any format, download
CSV, M3U, XSPF, JSPF or text), **Full backup** (by hand, daily or weekly, optionally copied to a
folder: mount one, for example `-v /mnt/nas/trackhop:/backups`, and enter `/backups`),
**Duplicates**, **Unplayable tracks**, **MusicBrainz tags** (the songs on your Navidrome, Jellyfin, Emby or Plex server without them), **[Missing on my server](self-hosted-playlist-sync#missing-on-my-server)** (the tracks of your playlists your own server lacks, to tick and download, or kept up to date in a [folder](missing-on-my-server#save-the-list-to-a-folder-by-itself): one click on **Use Trackhop's data folder** (files in `lists/` of your data volume), or a volume of your own, such as `-v /srv/music-lists:/lists`), **AI playlists** and, on Docker only, **[Lyrics](#lyrics)**. Long runs go on in the background: their
page refreshes until the result, and you can leave it.

Since 2.2 the app's other tools are here too: **To fix** (every song your syncs could not find or
matched loosely, in one list, fixed once for every sync: the link on the home page), **Settings ›
Schedules** (a timing kept once for many syncs) and **Select › Edit…** on the home page (the
schedule, colour or removals of several syncs at once), a sync's **Preview** and its matching
choices (how close a match must be, explicit versions, same album, studio versions only, the
source's order), the weekly check for **Unplayable tracks**, **Repeats across playlists**, **Duplicate playlists**,
**Add a song from a link**, **Recent transfers**, **Vanished songs**, **Two subscriptions**,
**Compatibility**, **Roast my playlist**, extending a playlist with your AI, **Mark as listened**,
**Lifetime stats**, **My records** (Discogs), **Venues** and the **Concert diary**, **Shared
playlists** (joining one as a member) and, on a playlist's page, a new playlist from it (copy,
merge, split, sort, shuffle), its universal link and its cover. The Services page has a search and
the app's filters, and each connected service a **Test the connection** button.

**Settings › Blocklist** keeps artists and songs out of every playlist Trackhop fills: a sync, a
Discover playlist, a radio, a generated playlist (`trackhop blocklist add "Artist"` or
`"Artist - Title"`; the same list as the app's). Songs already there stay, and each run says how
many it left out. A sync's matching choices also have **Only that version** next to the explicit
ones: with "Prefer the clean version" it adds only clean versions, and a song the destination has
only as explicit is skipped and named in the run (`--explicit-only` in `trackhop edit`).

**Songs from a text** (since 2.6) lists the songs a discussion, a chat or an article names: copy the
text and paste it, untick what is no song, and keep the rest as a File playlist, from which a sync
or a transfer goes on. The text is read on your server and not kept, and no page is opened. Only
with *Ask your AI too* ticked, for that one text, is it sent to the provider of your own AI, other
people's words included. Also `trackhop songs` and `POST /api/v1/tools/songs`.

The same page opens an **exported chat**: Telegram Desktop's `result.json` (format JSON) or WhatsApp's
`.txt` or `.zip`, of any size. Its audio files, links to a song and names become the same list, in the
order of the chat. The file is read as it arrives and not kept; no other message, no name of a person
and no number is shown, saved, logged or sent, and no AI is asked. A reverse proxy in front may have a
limit of its own for uploads. Also `trackhop songs result.json` and `POST /api/v1/tools/chat`.
See [Turn a chat into a playlist](chat-to-playlist).

**Playlists for NewPipe** (since 2.6; on the page of the *File playlists*, under *Other apps*) adds
playlists to a copy of your own NewPipe backup. In
NewPipe, *Settings › Backup and restore › Export database*; here, choose that `.zip` and the
playlists; then import the new file in NewPipe, which replaces what it has with what is in the file.
Everything else in it is as it was, and your backup is not changed: keep it, importing it again
brings NewPipe back. A backup too large for the memory this server has is refused with a line that
says so. Also `trackhop newpipe` and `POST /api/v1/tools/newpipe`.

**Which edition of an album, and on YouTube the song or its video** (since 2.6): when a new song is
on the destination in several editions and they are the same recording (same title, artists and
length), *Settings › Album edition* and each sync's options choose the *Original album* or the
*Deluxe or remaster*. *Whatever is there*, the choice from the start, does as before. *On YouTube:
song or video* does the same between the record's audio and the video; *Video* asks YouTube once
more for each new song; with your own Google API key it chooses among what the search brought, which
may be a lyric video. Neither takes a concert, a remix or a compilation in the song's place, a song
found in one edition only is taken as it is, and what is already in a playlist, or was matched
before, is not changed. `trackhop edit <sync> --edition original --media song`.

**Keep the description up to date** (since 2.6, off until you tick it in a sync's options): when the
description of the source changes, the destination's changes at the next sync. It writes only over
an empty description, or one it wrote itself: if you change it there, it stays yours, the run says so
once, and the sync no longer follows. To start again, empty it there and turn the option off and
on. A source with no description never empties the destination's. It is for syncs between two
playlists, where the destination lets a description be changed; not for a multi sync or a shared
playlist. In a two-way sync the first playlist leads. `trackhop edit <sync> --follow-description`.

**Your own files in a Spotify playlist** (Spotify's *local files*) are left out of a sync unless it
is told otherwise (since 2.6): with **Your own files too** in the sync's options
(`trackhop edit <sync> --own-files`), Trackhop searches the other service for their title, artist
and album, which goes there as any search does, and adds the songs it finds. The files themselves
are never read, sent, changed or taken off, and a file gone from Spotify removes nothing.

Trackhop 2.5.0 and older do not know this option, and would take those songs for songs to remove. So
when you bring a set-up of this version to an older one, or go back to an older version, a sync with
the option only adds songs there and removes none: its page says *Only add new tracks*, and it is best
left so. Back here with a set-up or a data folder that an older version has saved, set the option and
the removals of that sync again.

## Lyrics

Trackhop can give a music library on the server its lyrics: for each audio file without them, it
asks [LRCLIB](https://lrclib.net), a free archive written by its users, and saves what it finds next
to the file, synced lyrics as `<name>.lrc` and plain ones as `<name>.txt`. Navidrome, Jellyfin and
Plex show them in their players after their next library scan. Only on Docker, not in the app or in
Trackhop Desktop.

Mount the music folder and name it in `SONGPORT_MUSIC`:

```yaml
services:
  trackhop:
    image: ghcr.io/xlollx/trackhop:latest
    volumes:
      - ./trackhop-data:/data
      - /path/to/music:/music
    environment:
      SONGPORT_MUSIC: /music
```

The container runs as user 999, so it needs to be allowed to write in that folder (and only to add
files; it changes none): `sudo setfacl -R -m u:999:rwX -m d:u:999:rwX /path/to/music` gives it that
without changing the files' owner. Do not mount it `:ro`.

Then **Tools › Lyrics** looks through the whole library or one folder of it. The artist, title,
album and length come from the files' tags (or from names like `Artist - Title.mp3` when a file has
none); a title with "Remastered", "(feat. …)" or "(with …)" is tried again without them, and the
length has to match within a few seconds, so a live version does not get the studio lyrics.

- Files that already have lyrics, beside them or in their tags, are left as they are; nothing is
  overwritten.
- A file LRCLIB does not know is asked again after a month, or now with *Ask again*. Anyone can add
  the missing ones on lrclib.net.
- *Every week* looks only at what has no lyrics yet, so new albums get theirs on their own.
- *Synced lyrics only* skips the plain ones.

For each file, its artist, title, album and length are sent to LRCLIB, nothing else. Lyrics are
protected by copyright: they are for your own listening. On a server shared by several people,
only the admin sees this tool.

### Synced lyrics from your server

**Tools › Synced lyrics** works on a connected server instead of a
folder: it lists the songs your Navidrome (or other Subsonic server), Jellyfin, Emby, Plex or Lyrion
server has no lyrics for, looks them up on LRCLIB (one song a second) and shows what it found
(synced, plain or none) before anything is written. Then *Add* writes them:

- **Jellyfin** (10.9 or newer) takes them through its API, with an account allowed to manage lyrics
  (administrators are). This works from the app too.
- **Navidrome, Emby and Plex** read lyrics from a file next to the music, named like it: synced as
  `<name>.lrc`, plain as `<name>.txt`. Trackhop writes them there, on Desktop and Docker only, once
  the admin has set the server's music folder on the tool's page: the path the server reports (for
  example `/music` in Navidrome's container) and the same folder here. On Docker, mount it
  read-write, as for Lyrics above (no `:ro`, writable by user 999). Navidrome reports the real path
  only with `ND_SUBSONIC_DEFAULTREPORTREALPATH=true`; without it no file is found and nothing is
  written.
- **Lyrion** has no way for apps to add lyrics: its songs are only listed. **Mopidy** has no lyrics.

Only new files are made: a song with lyrics, or with a `.lrc` or `.txt` next to it, is left as it
is, and nothing is replaced or deleted. A song that fails is left untouched and the rest go on; the
log has one line for the run. The server shows the new lyrics after its next library scan.

## AI playlists

### No key needed

The first form on **Tools › AI playlist** needs no AI and no key, and it is the same on every build
(Android, Docker, Desktop). Type one to five artists you like, or pick a playlist of yours (its most
frequent artists are the starting point, its own tracks are left out), a length (25, 50, 100) and
how adventurous: *Familiar* keeps to the closest artists and their best-known songs, *Discovery*
skips the obvious names and the biggest hits. Trackhop then asks open music data:

- [MusicBrainz](https://musicbrainz.org) for who the artists are (one request a second, as it asks);
- [ListenBrainz](https://listenbrainz.org) for the artists their listeners play alongside them, and for
  each artist's most played recordings;
- Deezer's public catalogue for an artist ListenBrainz will not tell about: since 2026 ListenBrainz
  answers anonymous requests only from its cache. Connect ListenBrainz with your token (Services)
  and ListenBrainz answers for every artist.

It mixes them, a few songs per artist and never the same song twice, searches them on the service
you chose like any sync, and creates the playlist (or saves it into File). Building a list takes
from a few seconds to a minute or two for 100 tracks; the page shows how far it is. In the app
it is **Tools › Playlist generator › No key needed**, the mode the card opens in while no AI is set
up, with the list shown for a look before anything is created.

### With your AI

Describe a playlist; your own AI writes it and Trackhop creates it on a service (or saves it into
File). Trackhop has no AI of its own and sends the AI only your description. Free ways:

- **A free key**: [OpenRouter](https://openrouter.ai/keys) with a model whose name ends in `:free`,
  [Groq](https://console.groq.com/keys), or [Google Gemini](https://aistudio.google.com/apikey).
- **A model on your own machine, no key at all**: [Ollama](https://ollama.com) next to Trackhop.
  With Docker Compose:

  ```yaml
  services:
    trackhop:
      image: ghcr.io/xlollx/trackhop:latest
      ports: ["8080:8080"]
      volumes: ["./trackhop-data:/data"]
      environment:
        SONGPORT_PASSWORD: choose-one
    ollama:
      image: ollama/ollama
      volumes: ["ollama:/root/.ollama"]
  volumes:
    ollama:
  ```

  Then `docker compose exec ollama ollama pull llama3.2` (about 2 GB; a bigger model knows more
  music but needs more memory), and in **Tools › AI playlist** choose *OpenAI-compatible*, address
  `http://ollama:11434/v1`, model `llama3.2`. With Trackhop Desktop, install Ollama on the computer
  and use `http://localhost:11434/v1`.

What the AI proposes is searched on the service like any sync, so a track it made up is simply not
found.

## Notifications

A short message on your phone or in a chat when a sync ends with something to know: in
**Settings › Notifications**, add as many channels as you like, each with its own events (a sync
added or removed tracks, a sync failed or a sign-in expired, tracks to review, removals waiting for
your confirmation, a weekly [New releases](new-releases) sync found new music of your artists, a scheduled
sync went ahead without a copy of its destination), and
try it with **Send test**. The Android app has the same channels, in *Settings › Notification
channels*: there their keys are kept encrypted on the phone and never exported either. The message says the sync's name, `+added
−removed` and the error's first line: never your tokens or your server's address. Sending happens
apart from the sync (10 seconds at most per channel); a channel that fails is noted in the log and
never fails the sync. Tokens are kept in the data folder like the sign-ins, shown masked
(`••••abcd`), and left out of the plain `.trackhop` set-up file: after restoring it on another server,
enter them again (the channels wait, turned off). The encrypted full backup carries them. On a server for several people each has their own.

- **Telegram**: make a bot with [@BotFather](https://t.me/BotFather) (`/newbot`) and paste its token;
  send your bot a message, then enter your chat id (@userinfobot tells it; a channel's `@name` works
  once the bot is an admin there).
- **ntfy**: subscribe to a topic in the ntfy app and enter it; the server is `https://ntfy.sh` or your
  own. On ntfy.sh anyone who knows a topic can read it: pick one hard to guess, or use an access
  token for a protected topic.
- **Gotify**: in Gotify, *Apps › Create application*; enter the server's address and the app's token.
- **Discord**: the channel's *Settings › Integrations › Webhooks › New webhook › Copy webhook URL*.
- **Slack**: an app with an [incoming webhook](https://api.slack.com/messaging/webhooks) for a
  channel; paste its URL.
- **Matrix**: an account (a bot's, best) that is in the room: the homeserver, its access token
  (Element: *Settings › Help & About › Access token*) and the room's id (`!…:server`, in *Room
  settings › Advanced*).
- **Pushover**: your user key (pushover.net's front page) and the API token of an application you
  create there.
- **Apprise**: your [Apprise API](https://github.com/caronc/apprise-api)'s address with the key of a
  saved configuration (`…/notify/<key>`), and optionally a tag (only the services with that tag).

From a terminal, `trackhop notify` lists the channels and `trackhop notify test <name or id>` sends a
test. For the whole run as JSON (Home Assistant, n8n), use the [webhook](#api) instead.

The **Notifications** page (in the menu) lists what was sent to your channels in the last 30 days, with the
channels that took it and a link to the sync, its review or the page it is about; `trackhop notifications` shows the same.

## API

Other tools (Home Assistant, n8n, Node-RED, a script) can do what the page does: make and change
syncs, run them and review what they did, read and edit playlists, bring in files, set up
notifications. Turn it on in **Tools › API**: make a token (shown once; only its hash is kept) and send
it as `Authorization: Bearer <token>`. It is separate from the page's password; on Trackhop Desktop
only the computer itself can reach it. From a terminal or a script, the [`trackhop` command](cli)
does the same with less typing: `docker exec trackhop trackhop run --all`, no token needed inside
the container. [Recipes](api-recipes) has ready-to-copy scripts for common jobs. The same token lets an AI assistant use Trackhop at `/mcp` (Model Context Protocol): [how](cli#with-an-ai-assistant-mcp).

**Permissions** (preview). When you make the token you choose what it may do: *Read only*, *Run syncs* or
*Everything* (the default), or one by one. Reading is always in; the others are `syncs.run` (run,
stop, pause and resume syncs, and act on what a run left for review), `syncs.manage` (make, change,
move and delete syncs, File playlists), `playlists.write` (make playlists, add and remove tracks,
remove duplicates, back up) and `settings` (settings, notifications, followed artists, Lidarr,
Hopback, reports). A call outside them answers `403` with the permission it needs. Signing in to
services, the configuration, updates and reset need every permission. Tokens made before permissions
existed may do everything, as before. `GET /api/v1/scopes` lists them.

**AI assistants that sign in (OAuth)** (preview). Assistants that run in the cloud (Claude, ChatGPT, Grok,
Muse) connect to `https://your-server/mcp` and sign in on Trackhop's own page, with no token to
copy: Trackhop is its own small OAuth 2.1 server (PKCE, a token for an hour, renewed while the
assistant uses it at least once every 30 days). On the page you choose what the assistant may do, with the same permissions. It needs the
API on, `SONGPORT_PASSWORD` set, and `SONGPORT_URL` set to the `https://` address the assistant
reaches (a [reverse proxy](#behind-a-reverse-proxy), a tunnel, or Tailscale). Every connected
assistant is listed under **Tools › API**, *Connected assistants*, where you change what it may do
or take its access back; turning the API off ends them all. `SONGPORT_OAUTH=false` turns this
sign-in off for the whole server. Step by step: [AI agents in the cloud](ai-agents). This is new:
please check what an assistant does, and [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).

Every call is also described in `GET /api/v1/openapi.json` (OpenAPI 3, no token needed: it holds
nothing of yours), for the tools that read one, such as Postman or a generated client. Ids in paths
are the ones the lists give: a sync's `id`, a run's `id`, a service's `id` (`spotify`, `ytm`,
`navidrome_1`…), a playlist's `id`. Refusals answer `{"error": "why"}` with a 4xx code.

**General**

| Call | What it does |
|---|---|
| `GET /api/v1/status` | Version, how many syncs, which are running, the last run. `features`: what this version knows that an older one would leave out without a word (`ownFiles`, `edition` and `followDescription`, since 2.6.0). |
| `GET /api/v1/metrics` | The syncs as Prometheus metrics (text). |
| `GET /api/v1/stats` | Your numbers: tracks moved, time saved, busiest route, top artists. |
| `GET /api/v1/statistics` | Tools › Statistics' numbers, from the run history this server keeps (up to a year): each day's runs (each week's beyond 92 days) that ended well, failed or were skipped, the tracks added and removed, and how many tracks were not found as of that day; each sync's numbers, the syncs that fail most, the last backup. `?days=30` (1 to 366), `?sync=<id>`. |
| `GET /api/v1/statistics/runs` | The run history itself, newest first: one line per run (skipped runs of a sync in a row on one day share one), with the numbers of `/metrics`. `?sync=<id>`, `?since=7d` (or a date), `?limit=100` (up to 1000), `?offset=`. `?format=csv`: the same as a CSV file, one line a run with the sync's services and playlists, the whole history unless `limit` is given; no keys or sign-ins in it. |
| `GET /api/v1/tasks` | The background tasks (backups, duplicates, lyrics), running or ended in the last hour. |
| `GET /api/v1/tasks/{task}` | One background task: its progress, whether it is done, its error. |
| `GET /api/v1/log` | The server's last log lines (admin only). |
| `GET /api/v1/diagnostics` | A report for asking for help (admin only): version, system, services, syncs, the last runs and the log since a time (`?since=24h`; `90m`, `7d`, `2w`), without the keys, addresses and account names it recognizes; names of syncs, playlists and tracks only with `?names=true`. Read it before you post it. With the last error and its signature. |
| `POST /api/v1/report` | A GitHub issue made ready, never sent (admin only): `title`, `body`, `newIssueUrl` (prefilled). GitHub is searched for the error's signature first: `suggestion` is `new`, `comment` (an open issue has it: `comment` and `commentUrl`), `update` (fixed in a newer version, `latest`) or `comment_closed`. Body: `{"since"?, "names"?, "title"?, "description"?}`. |
| `GET /api/v1/scopes` | The permissions (scopes) a token or an assistant can have, each with what it allows; `granted`: what this call's own token or assistant may do; `token`: what the API token may do; `oauth`: whether assistants can sign in. |
| `PATCH /api/v1/token` | Change what the API token may do: `{"scopes": ["read", "syncs.run"]}` (`read` is always in; `"all"` for everything). Needs a token with every permission, or the command's own key. |
| `GET /api/v1/oauth/grants` | The AI assistants signed in with OAuth: `id`, `client` (the name it gave itself), `redirectHost`, `user`, `scopes`, `created`, `lastUsed`; `enabled`, and the `mcp` address they connect to. |
| `PATCH /api/v1/oauth/grants/{grant}` | Change what a connected assistant may do (narrower or wider), without signing in again: `{"scopes": [...]}`. The grant's `id`, or its name when only one has it. |
| `DELETE /api/v1/oauth/grants/{grant}` | Take access back from one connected assistant: its tokens stop working at once. |
| `DELETE /api/v1/oauth/grants` | Take access back from every connected assistant. |

**Syncs**

| Call | What it does |
|---|---|
| `GET /api/v1/syncs` | Every sync with its source, target, timing, label, tags and last result; `?tag=genre:metal`, `?label=` and `?favorite=true` narrow the list. |
| `POST /api/v1/syncs` | Make a sync; `"twoWay": true` also makes the reverse sync (marked ↔). An `"id"` of your own makes it safe to repeat: a sync with that id already there is answered as it is. `"ownFilesHeld"` (the app's hand-over): the target's songs, by id, that came from your own files and stay whatever becomes of them. |
| `POST /api/v1/syncs/run-all` | Start every sync that is turned on. |
| `POST /api/v1/syncs/stop-all` | Stop every sync: the ones at work (what is written stays) and the ones that wait for their place, which do not start and are "stopped" in the history, not failed. Answers how many, `{"stopped": 3}` (0 when nothing runs). The next run goes on as usual. |
| `POST /api/v1/syncs/pause-all` | Pause every sync under way: the ones at work wait at their next step, the ones that wait for their place start paused. Answers how many (`paused`). A sync its schedule starts later is not held. |
| `POST /api/v1/syncs/resume-all` | Let every paused sync go on. Answers how many (`resumed`). |
| `POST /api/v1/syncs/run` | Start a group of syncs: those with a tag (`?tag=genre:metal`), wearing a label (`?label=`) or starred (`?favorite=true`), turned on. |
| `GET /api/v1/tags` | The tag keys the syncs use, each with its values. |
| `GET /api/v1/labels` | The labels: the ready colours and your own, each with its name and how many syncs wear it. |
| `POST /api/v1/labels` | Name a ready colour, or save a colour of your own as a label. |
| `PATCH /api/v1/labels/{label}` | Rename a label or give it another colour: its syncs follow. |
| `DELETE /api/v1/labels/{label}` | Delete a label: its syncs keep their colour, without the name. |
| `GET /api/v1/syncs/{sync}` | One sync and its last runs. `fresh` says whether its source is as it was at the last run (`current`, `changed`, `unknown`; `null` until checked, in the background); `?fresh=check` looks it up now. `ownFilesHeld`, when there are any: the target's songs that came from your own files. |
| `PATCH /api/v1/syncs/{sync}` | Change a sync: any of name, enabled, schedule, every, at, days, changes, follows, color, label, tags, favorite, twoWay, twoWayRemovals (on a sync of a [multi sync](#multi-syncs), turning twoWay off is refused, 409: use the multi sync's calls, also to change how it follows); `policy` (how close a match must be: `{"strictness": "lenient" \| "normal" \| "strict", "explicit": "clean" \| "either" \| "explicit", "explicitOnly", "sameAlbum", "studioOnly", "edition": "any" \| "original" \| "deluxe" \| "settings", "media": "any" \| "song" \| "video" \| "settings"}`; `explicitOnly` makes the explicit choice a rule: only that version, a song the destination has only the other way is skipped and listed in the run's `noVersionTracks`) `followDescription` (the destination's description changes when the source's does; never one written there by hand) and `keepOrder` (the destination keeps the source's order). |
| `DELETE /api/v1/syncs/{sync}` | Delete a sync (the playlists stay as they are); the other half of a two-way pair goes with it. A sync of a [multi sync](#multi-syncs) is refused (409): delete the multi sync, or take its playlist out of it. |
| `POST /api/v1/syncs/{sync}/run` | Start a sync now; anyway=true after a run held back by the target's size check; `{"confirmRemovals": true}` lets this run make the removals a run holds back. |
| `POST /api/v1/syncs/{sync}/stop` | Stop a running sync. |
| `POST /api/v1/syncs/{sync}/pause` | Pause a running sync. |
| `POST /api/v1/syncs/{sync}/resume` | Resume a paused sync. |
| `POST /api/v1/syncs/{sync}/enable` | Turn a sync's schedule on (both halves of a two-way pair). |
| `POST /api/v1/syncs/{sync}/disable` | Turn a sync's schedule off (both halves of a two-way pair). |
| `POST /api/v1/syncs/{sync}/move` | Move a sync in the list: a position from 1, or up, down, top, bottom. |
| `GET /api/v1/syncs/{sync}/preview` | What a run would do now, without changing anything. |
| `GET /api/v1/syncs/{sync}/why` | Why a track was not matched (`?track=<id from the last run's not found>` or `?q=Artist - Title`): the closest candidates with their score, the threshold and the parts of the score. |
| `GET /api/v1/syncs/{sync}/decisions` | The review's choices between the sync's two services (ignored, matched by hand, kept), each with when it was made. |
| `POST /api/v1/syncs/{sync}/decisions` | Bring in review choices made elsewhere: `{"decisions": [{"source": "<id>", "kind": "ignore" \| "match" \| "keep", "track": "<id>", "at": 1731234567890}]}`; the newest choice of each track wins, and the answer lists them all. |
| `GET /api/v1/syncs/crowded` | Whether many syncs reach one service at about the same time: the service, the time, the syncs, `dismissed` (the page's *Got it*) and `canSpread`. |
| `POST /api/v1/syncs/spread` | New times for those syncs (`changes`: `from`, `to`): only shown, saved with `?apply=true` (or `{"apply": true}`). |
| `POST /api/v1/syncs/bulk` | Change several syncs at once, as **Select › Edit…** on the page: `{"syncs": ["<id>"], "schedule"?: "<saved schedule>" \| "every"?: 360, "at"?, "label"? (null takes it off), "changes"?: "add" \| "mirror", "ratings"?: "off" \| "own" \| "all", "keepOrder"?, "renews"?, "strictness"?: "loose" \| "normal" \| "strict", "explicit"?: "either" \| "explicit" \| "clean", "sameAlbum"?, "studioOnly"?, "artistsDiffer"?, "enabled"?}`. Both halves of a two-way pair and all of a multi sync follow; two-way syncs and archives keep their own removals. |
| `GET /api/v1/schedules` | The saved schedules (**Settings › Schedules**): `id`, `name`, `timing`, `every`, `at`, `days`, the `syncs` that follow each, `nextRun`. A sync follows one with `"savedSchedule"` in `PATCH /api/v1/syncs/{sync}` (its id or name; `null` gives it its own timing again). |
| `POST /api/v1/schedules` | Save a schedule: `{"name"?, "every": 1440, "at"?: "07:30", "days"?: [6, 7]}` (it must run by itself: 60 to 10080 minutes). |
| `GET /api/v1/schedules/{schedule}` | One saved schedule, by its id or name. |
| `PATCH /api/v1/schedules/{schedule}` | Change it: every sync that follows it takes the new timing at once. |
| `DELETE /api/v1/schedules/{schedule}` | Delete it: its syncs keep running at the same times, as their own timing. |
| `GET /api/v1/profiles` | The profiles for syncs (**Settings › Sync profiles**): `id`, `name`, the options each holds, named as those of a sync, and `canRemove`. |
| `POST /api/v1/profiles` | Save a profile: `{"name", "sync"?: "<a sync to take the options from>", "every"?, "at"?, "days"?, "savedSchedule"?, "changes"?: "add" \| "mirror" \| "archive", "follows"?, "keepOrder"?, "strictness"?, "explicit"?, "explicitOnly"?, "sameAlbum"?, "studioOnly"?, "artistsDiffer"?, "blocklist"?, "aiFilter"?, "copyCover"?, "ratings"?}`. What is left out stays as each sync has it. Never a playlist, a service or an account. |
| `GET /api/v1/profiles/{profile}` | One profile, by its id or name. |
| `PATCH /api/v1/profiles/{profile}` | Change it (`null` takes an option out): no sync changes. |
| `DELETE /api/v1/profiles/{profile}` | Delete it: the syncs it was given to keep their options. |
| `POST /api/v1/profiles/{profile}/apply` | Copy its options onto `{"syncs": ["<id>"]}`: the answer says what changed and on how many. Syncs that would start removing songs are listed and their removals left out unless `"removals": true`; with `"dryRun": true` nothing is changed. |
| `GET /api/v1/blocklist` | The blocklist (**Settings › Blocklist**): artists and songs never added anywhere, by a sync, a Discover playlist, a radio or a generated playlist. `count` and `entries`: `n`, `kind` (`artist` or `song`), `artist`, `title`, `line`, `added`. Songs already on a playlist stay; a run's `blocked` says how many it left out. |
| `POST /api/v1/blocklist` | Block an artist (all their songs, as a guest too) or one song: `{"artist", "title"?}` or `{"lines": ["Artist", "Artist - Title"]}`. Answers `added` and the list. |
| `DELETE /api/v1/blocklist/{entry}` | Take an entry off: its number (`n`) or its line (`Artist` or `Artist - Title`). |

**Multi syncs**

| Call | What it does |
|---|---|
| `GET /api/v1/multi` | The multi syncs: each with its `source` (the playlist it starts from, or the first of those kept equal), its `targets` (the others: `syncId`, `service`, `playlist`, `count` after the last run, and `way`, what happens when you change something in it: `two_way`, it reaches all the others; `keep`, it stays only there; `exact`, it goes back like the others; while it runs, `phase`: `waiting`, `now`, `done`, `failed`), its timing, `running`, `paused` (that run, held by a pause; its schedule is `enabled`), and `lastResult` added up (the targets' playlists only; `songsAdded` on `servicesAdded` services and `songsRemoved` from `servicesRemoved` count each song once). Each playlist has its own `lastResult`: `added`, `removed`, `notFound`, `rejected`, `notAdded`, `keptOut` (songs you ignored before), `heldRemovals`, `ok`, `error` and `runId`, whose songs are in `GET /api/v1/runs/{run}`. `copyOnly`: the playlist it starts from is only read, never written. |
| `POST /api/v1/multi` | Make a multi sync: `{"source": {"service", "playlist"}, "targets": [{"service", "playlist"?, "way"?}], "name"?, "every"?, "at"?, "days"?, "enabled"?, "run"?, "confirm"?}`. With every `way` `two_way` the playlists are kept equal; with none the others copy from the source, which is only read, so it may be someone else's playlist. `two_way` on a playlist that cannot be kept equal (not yours, a service that never removes…), or with such a source, is a 400 with the reason. With `"confirm": true` the songs that only a playlist made an exact copy has may be removed; without it they are kept, and that target says `"unconfirmed": true`. A target without `playlist` gets a new one named after the multi sync; `way` is `keep` unless said. An `id` of your own (16 characters, `0-9a-f`) makes it safe to repeat: the app's hand-over sends its own. |
| `GET /api/v1/multi/{multi}` | One multi sync, as in the list. |
| `DELETE /api/v1/multi/{multi}` | Delete a multi sync and its syncs; every playlist stays as it is. |
| `POST /api/v1/multi/{multi}/run` | Sync now, as one run: the changes of the playlists that update the others first, then every playlist gets them, up to three at once, never two on one service. |
| `POST /api/v1/multi/{multi}/stop` | Stop its run whole: the playlists at work stop (what is written stays), the ones that wait do not start and are "stopped" in the history, not failed. The next run goes on as usual. `POST /api/v1/syncs/{sync}/stop` stops one of its syncs only. |
| `POST /api/v1/multi/{multi}/pause` | Pause its run whole: the playlists at work wait at their next step, the ones that come after start paused (`paused` is `true` in its answer). 409 when it is not running. |
| `POST /api/v1/multi/{multi}/resume` | Let a paused run go on, whole. 409 when it is not running. |
| `POST /api/v1/multi/{multi}/targets` | Add a playlist: `{"service", "playlist"?, "way"?, "confirm"?}`; `confirm` as above. |
| `PATCH /api/v1/multi/{multi}/targets/{target}` | Change what a playlist does, `{"way": "exact"}` (with `"confirm": true`, also for one that is an exact copy already, the songs only it has may go), or make it the source, the one the sync starts from, `{"source": true}` (the old one stays, `two_way`; with `"copyOnly": true` too, it only receives from then on, or leaves the multi sync where nothing can be written to it). What the playlist cannot do is a 400 with the reason. `{target}` is its `syncId`. |
| `DELETE /api/v1/multi/{multi}/targets/{target}` | Remove a playlist from the multi sync; the playlist stays as it is. |

A multi sync's syncs are in `GET /api/v1/syncs` too, each with `multi` (the multi sync's `id` and
`name`; `null` for any other sync). Delete them, or change how they follow, with these calls, which
keep the multi sync whole: one of them deleted, or its two-way turned off, by itself is refused (409). A multi sync without `source` is one
whose source was deleted by itself in an earlier version: delete it, or make one of the others the source.

**Runs**

| Call | What it does |
|---|---|
| `GET /api/v1/syncs/{sync}/runs` | A sync's runs, newest first. |
| `GET /api/v1/runs` | Every run, newest first; sync= for one sync's. |
| `GET /api/v1/runs/{run}` | One run with its tracks (added, removed, not found, to check) and its notes. `keptOutTracks`: the songs left out because you ignored them before, each with the `service` it was ignored from when that was another playlist of a multi sync. `rejected` counts the songs found that the destination refused when added, never among `notFound`; `rejectedTracks` gives each with the service's answer (they are in `notFoundTracks` too, to fix in the review). `before`: what its playlist was just before it, `null` when nothing is kept: `service`, `playlist` and `version` for the time machine's restore, `at`, `tracks`, `exact` (true: just before the run, and all of it), `own` (true: that run's own copy; false: only the nearest version kept), `unread` (songs the run could not read there: a few, and nothing can be taken out by its copy; more, and it kept none) and `unsure` (the service gave no count, and the copy may lack the last songs: nothing can be taken out by it either). |
| `GET /api/v1/runs/{run}/review` | A run's review: not found, to check, removed. Among the not found, `rejectedTracks` are the songs the destination found and refused when they were added, each with the service's answer (`reason`); `rejectedBy` names that service. |
| `POST /api/v1/runs/{run}/review` | Review a run: ignore, keep, discard, pick, replace or restore. Answers `done`, `tracks` (the songs it was about) and `review` (what is left). |
| `GET /api/v1/tofix` | To fix: every song the last run of every sync that is on left not found or matched loosely, once per pair of services (`key`, `kind` `not_found` or `to_check`, `track`, `suggestion` with its `score` in %, `on`, `syncs`); `?by=service` groups them by the service they are missing on; `q=` (words of the title, artist or album), `why=` (`suggested`, `nothing`, `uncertain`, `refused`), `sync=` and `on=` narrow the list; `later` lists those set aside. |
| `POST /api/v1/tofix` | Fix songs of To fix for every sync between the same two services, in their playlists at once: `{"action": "use" \| "ignore" \| "later" \| "back" \| "pick", "keys": ["<key>"] \| "all", "choice"?}` (`pick`: one song, `choice` a link, "Artist - Title" or its id there). |

**Services**

| Call | What it does |
|---|---|
| `GET /api/v1/services` | The services added, and whether each is connected; each account apart (`id` `jellyfin@2`, with `serviceId` and `slot`). `web` marks the unofficial ones; `q=` finds them by name or account, `kind=` `official`, `web` or `connected` narrows the list. |
| `GET /api/v1/catalog` | Every service the server can add, with its category and other names ("Navidrome" finds Subsonic); `q` searches, `category` narrows (`streaming`, `server`, `radio`, `listening`, `regional`, `files`…). |
| `GET /api/v1/services/{service}` | One service: connected, account, and what it can do. YouTube (official API) adds `quota`: the day's `units` and `searches` this Trackhop used, of `unitsDaily` and `searchesDaily`. |
| `POST /api/v1/services/{service}/test` | Test the connection: three calls, one after the other (who is signed in, the playlist list, one search), each with `ok` and what the service answered (`detail`). Read only. |
| `GET /api/v1/radio/stations` | Radio stations by name (`q=`), from the radio directory: `name`, `stream`, `homepage`, `country`, to add one. |
| `POST /api/v1/services/radio` | A radio station as a service of its own: `{"station", "stream", "homepage"?, "name"?, "color"?}`. One per station (the same stream again is the same one; the first is `radio`, the next `radio@2`…). A sync from it: `POST /api/v1/syncs` with `"source": {"service": "radio@2"}` and, optionally, `"radio": {"days": [1,2,3,4,5], "start": "08:00", "end": "10:00"}` (every day 08:00 to 10:00 when left out). |
| `POST /api/v1/services/shazam` | Shazam as a service (one): a sync from it (`"source": {"service": "shazam"}`) brings every song you Shazam, from My Shazam Tracks on Spotify, every hour. |
| `DELETE /api/v1/services/{service}` | Takes a radio station or Shazam away; refused (409) while a sync comes through it. |
| `GET /api/v1/services/{service}/search` | Look for a track: q is "Artist - Title" or a link. |
| `GET /api/v1/services/{service}/signin` | [Signing in with the browser](#sign-in-with-the-browser): `offered`, `state` (`none`, `opening`, `open`, `checking`, `done`, `failed`), `message` when it failed, and `page`, the service's page in Trackhop. |
| `POST /api/v1/services/{service}/signin` | Trackhop Desktop: opens the sign-in window of this computer's browser; `{"done": true}` or `{"cancel": true}` ends it, `{"store": "music.amazon.de"}` picks Amazon Music's store. On Docker a 409 gives the page to open. Also `trackhop services signin <service>`. |
| `GET /api/v1/services/{service}/profile` | Deezer (web) on a Family plan: its profiles, the one the account acts as marked (`selected`), the holder's (`holder`). |
| `PUT /api/v1/services/{service}/profile` | Deezer (web) on a Family plan: act as another profile, `{"profile": "id or name"}`; Deezer refusing the switch is a 409 and the profile before stays. |
| `POST /api/v1/services/{service}/reconnect` | Reconnect: the account's session renewed now (`renewed`); when it cannot be, the account is signed out (`signedOut`) and `signIn` is the page to sign in again; neither means the service could not be reached and nothing changed. Also `trackhop reconnect <service>`. |
| `POST /api/v1/services/{service}/playlists/{playlist}/new` | A new playlist on the same service from this one: `{"op": "copy" \| "merge" \| "split" \| "sort" \| "group" \| "shuffle", "with"?: ["<playlist>"], "size"?: 50, "parts"?: [{"name", "artists"?, "albums"?, "songs"?, "positions"?}], "rest"?: "part", "by"?: "artist", "then"?: "album", "dropDuplicates"?: true, "name"?, "preview"?: true}`. Sort `by`: `artist`, `title`, `album`, `year`, `added`, `duration`, `reverse`, with `then` a second key (songs equal on both keep their order). Group `by`: `artist` or `album`: the songs of one are brought together where the first is, in their order. Split by `size` songs, or into 2 to 5 named `parts` by artists, albums, songs (ids or titles) or positions (from 1): a song goes in one part only (its own pick first, then its album, then its artist); `"rest": "part"` makes the songs in no part one more part, else they stay only in the original. `"preview": true` answers `{before, after}` at once and makes nothing. The original never changes. Otherwise a background task. |
| `GET /api/v1/services/{service}/scan` | Library scan, read only: the songs in more than one of your playlists (`repeats`: `track` and its `playlists`) and the liked songs in no playlist (`likedInNoPlaylist`). Reads every playlist once: a large library takes a while. |
| `GET /api/v1/services/{service}/ai-songs` | [AI-made songs](ai-made-songs): what the last look found: `list` (`artists`, `updated`, `url`) and `result`: `look` (its mark), `songs`, `sure`, `toCheck` (known by the name only), `percentAtLeast` (from the sure ones), and per playlist `found` (`n`, its number within the look, `track`, `artist`, `sure`, `why`: `artist_id`; by the name only `artist_name`, or `same_name` for a name of one word; `featuring`, in neither figure). `running` while a look is at work, `complete: false` when it was stopped. |
| `POST /api/v1/services/{service}/ai-songs` | Look now, at `{"playlist"?}` or at all of them: a background `task`; it only reads. One that was stopped goes on where it was, unless `{"again": true}`. |
| `POST /api/v1/services/{service}/ai-songs/stop` | Stop the look; what was read stays. |
| `POST /api/v1/services/{service}/ai-songs/remove` | Take found songs out of their playlists: `{"songs": [{"playlist", "id"}]}` or `{"all": true}` (the sure ones; with `"byName": true` those to check too); with `"to"` (a playlist of yours) or `"newPlaylist"` (a name) they are moved. Only with `"confirm": true`: otherwise it answers what would go, per playlist, with the syncs that would remove them elsewhere too (`reaches`: `sync`, `service`) and those that would put them back (`putBackBy`). `"look"`: refused if there was another look since. Once done: `removed`, `left` and `why`. |
| `POST /api/v1/services/{service}/ai-songs/undo` | Undo the last removal or move, then the one before it (the last five are kept): `back`, how many songs. |
| `POST /api/v1/ai-songs/not-ai` | An artist the list is wrong about: `{"artist"}`, for good and on every service; `"ai": true` takes it back. |
| `GET /api/v1/services/{service}/coverage` | [How much of this service's music others have](how-much-of-my-music): `targets` (the services that can be asked) and `results`, one for each looked at: `songs`, `found`, `inDoubt`, `missing`, `percent`, `percentAtMost`, `ended` (0: not finished, see `stopped`). An estimate. |
| `GET /api/v1/services/{service}/coverage/{to}` | One of them whole: `missingSongs`, `doubts` and `byPlaylist`. |
| `POST /api/v1/services/{service}/coverage` | Look now: `{"to", "playlist"?}`, a background `task`; nothing is written on either service. One that was stopped goes on where it was, unless `{"again": true}`. |
| `POST /api/v1/services/{service}/coverage/stop` | Stop that look; what was found is kept. |
| `GET /api/v1/playing` | [The song playing now](add-playing-song), as the connected accounts say: `playing`, each with its `service` and `song`; with nothing playing, `last`. `notRead`: the accounts that did not answer. |
| `POST /api/v1/playing/add` | It goes into one of your playlists: `{"service", "playlist"}`, when that service has it for sure (`already`: it was there). 409 when nothing is playing (`"last": true` takes the song played last), more than one song is, or it was not found. |
| `GET /api/v1/services/{service}/moved` | [After tidying your files](moved-files), on a personal server: its dated `copies`, and what the last look found: `result.playlists` with `at`, `songs` (`was`, `now` or null, `sure`; `possible` when more than one file could be it: `now` is the closest), `takenOut`, `gone`, `undoneBy`. |
| `POST /api/v1/services/{service}/moved` | Look now for the songs the lists lost with the files: a background `task`; it only reads. `{"asOf"?}`: by the lists of that day (`copies[].at`). |
| `POST /api/v1/services/{service}/moved/stop` | Stop that look. |
| `POST /api/v1/services/{service}/moved/copy` | Before the files are touched: a dated copy of every list, kept here. |
| `POST /api/v1/services/{service}/moved/apply` | Put songs back: `{"songs": [{"playlist", "id"}]}` (`id`: `was.id`) or `{"all": true}` (the sure ones). Nothing is removed. Answers `added`, `lists` and `failed`. |
| `GET /api/v1/services/{service}/twins` | Playlist twins: the copies of one playlist on the service (same name, or nine songs in ten the same): each `group` with its `copies` (`id`, `name`, `tracks`, the `syncs` that use it, `notInKept`) and the one proposed to `keep`. |
| `GET /api/v1/services/{service}/playlists/{playlist}/link` | The playlist as universal links (`trackhop.org/open`), which open it on any service; a long playlist takes several (`url`, `part`, `parts`, `first`, `last`, `songs`, `total`); `qr` is the link as an SVG QR code where it is short enough for one. `?with=all`, or some services (`?with=spotify,tidal`): the link also opens the whole playlist there, this one and the ones your syncs keep the same as it; `playlists` then lists them (`service`, `name`, `url`, `opens`: `everyone`, `link`, `nobody` or `unknown`, and `inLink`). One that nobody else can open is left out; nothing is made public. |
| `POST /api/v1/services/{service}/playlists/{playlist}/follow` | Let whoever has the playlist's link follow it with their own Trackhop, on their own service: a copy kept up to date, while yours can stay private. `{"name"?, "server"?}`: a name to show them, another ntfy server than ntfy.sh. Whoever has the link can read the playlist, also if it is passed on; only you can change it. Then `GET …/link?follow=1` gives the link with the invitation in it. Both need full access. |
| `DELETE /api/v1/services/{service}/playlists/{playlist}/follow` | Stop: who follows it gets nothing new and keeps the copy they have. |
| `POST /api/v1/services/{service}/playlists/{playlist}/updates` | Offer to tell who got this playlist's link when it changes: `messages` are the texts ready to send, with what changed since the last one (`came`, `went`) and the link; Trackhop sends nothing itself. `{"sent": true}` once a message went out: the next one starts from it. It counts for the message given last, or for the one you name with `"number"` (409 when it isn't known here any more). 502 when the service doesn't list the whole playlist. |
| `GET /api/v1/services/{service}/playlists/{playlist}/updates` | The same answer, without counting anything as sent; a list not given before gets the next `number`. Only `on: false` where it is off. |
| `DELETE /api/v1/services/{service}/playlists/{playlist}/updates` | No more offers for it; the copies others made stay as they are. |
| `POST /api/v1/links` | The link, or the whole message, of such a playlist: `{"link"}` says what it would do (`state`: `new`, `update` with `add` and `remove`, both empty when only the order is new, `same`, `missing`, `part` with `have` and `of`, `too_long` with `of` and `most`); with `service` it makes a copy there, with `"apply": true` it updates the copy you have. Only songs that came with these links are ever removed. |
| `PUT /api/v1/services/{service}/playlists/{playlist}/cover` | Put a cover on a playlist of yours, where the service takes one (`canSetCover` in `GET /api/v1/services/{service}`): a drawn one (`{"variant": 0}`: from its title and artists, no AI; another number, another cover) or an image of yours as the body (`Content-Type: image/jpeg` or `image/png`). |
| `POST /api/v1/services/{service}/twins` | Keep one copy and delete the others, each saved in Files first: `{"group", "keep": "<playlist id>", "addMissing"?: true}`. A copy a sync uses is never deleted. |
| `GET /api/v1/services/{service}/channels` | YouTube Music (web): the profiles the account can act as (its own channel, brand accounts), each with `playlists` and `likedSongs` (`library=false` skips those reads), `current`, and `suggested`: the profile your music seems to be on when the one in use is empty. |
| `POST /api/v1/services/{service}/channels` | YouTube Music (web): read and write as this profile from now on: `{"id": "<profile id>"}`, `""` for the account's own channel. |
| `PUT /api/v1/services/{service}/address` | A personal server's second address, for away from home: `{"away": "https://…"}`, or `null` to take it away. |
| `PUT /api/v1/services/{service}/headers` | A personal server's extra HTTP headers, for a server behind an authenticating proxy: `{"headers": "Name: value\nName: value"}`, or `null` to take them away. The answer lists their names (`extraHeaders`), never their values. |
| `POST /api/v1/plex/{account}/signin` | Sign in with Plex: answers the `url` to open and approve, and `signin`, the id to ask with (`account` is `plex`, or `plex@2`). `{"headers"}` for a server behind a proxy that asks for them. |
| `POST /api/v1/plex/{account}/signin/{signin}` | Whether it was approved: `state` is `waiting`, `pick` (several `servers`: send `{"machine"}`) or `connected`. |
| `GET /api/v1/plex/{account}/search` | Plex: songs of the library by title (`?q=`), to pick one for the calls below. |
| `GET /api/v1/plex/{account}/sounds-like` | Plex: songs that sound like one (`?track=`), from the server's sonic analysis (Plex Pass). |
| `GET /api/v1/plex/{account}/sonic-adventure` | Plex: a journey from one song to another through songs that sound alike (`?from=&to=`). |
| `GET /api/v1/plex/{account}/home-users` | Plex: the users the server is shared with (Plex Home), for a copy. |
| `POST /api/v1/plex/{account}/playlists/{playlist}/copy` | Copy a Plex playlist into a user's library on the same server: `{"user": "<id>"}`. |
| `GET /api/v1/convert` | A track on another service: track is "Artist - Title" or a link, to the service's id. |
| `POST /api/v1/convert` | Several tracks on another service. |
| `GET /api/v1/matches/export` | The saved matches as a CSV file, streamed row by row (`kind=` all, chosen, automatic, not_found or ignored; `to=` a target service; `q=` words of a song or artist). Columns: kind, source_service, source_id, source_title, source_artist, target_service, target_id, target_title, target_artist, decided_at. |
| `DELETE /api/v1/matches?to=` | Forget every saved match to one service (`to=` its id, e.g. `subsonic`), for a library scanned anew or imported again: the next syncs search those songs again. Songs ignored there stay ignored. |
| `POST /api/v1/tracks/open` | A song's or playlist's link on your own service: `{"link", "service"?}`; without `service` the one of *Settings › Open music links on* (`openOn`). Answers `url` and `how` (`same`: the link is of that service; `song`; `playlist`; `search`: a search there, the exact song is not known) and `song`. |
| `POST /api/v1/tracks/link` | A song's link from any service, on one of yours: `{"link", "service", "playlist"?, "choice"?}`. Answers `source` (the song the link is about), `exact` (the same recording there, where song.link knows it), `candidates` (with their `score` in %) and `best`; with `playlist` (one of yours) the best, or `choice` (a candidate's id), is added: `added`. |
| `GET /api/v1/wanted` | Missing on my server: the tracks your syncs to your own server (Navidrome, Jellyfin, Emby, Plex, Lyrion, Mopidy) could not find, each once, with artist, title, album, length, ISRC, MusicBrainz id (when your syncs' lookups found it), the syncs that miss it and when it was first seen. `?format=json` (default), `csv`, `m3u`, `text` or `lidarr`; `group=album`, `all=true` (with the ticked ones), `sync=`, `service=`, `since=7d` (or `24h`, `2026-11-01`). `scope=all` lists instead the tracks not found by every sync, on any service, and `on=spotify` keeps those missing on one service. |
| `GET /api/v1/releases` | New releases: the albums, EPs and singles the artists of a playlist released lately (Deezer and MusicBrainz, no account). `?service=spotify&playlist=<id>` (or `playlist=spotify:<id>`), `days=30` (1 to 365), `upcoming=true` adds what is announced, `artists=50` (up to 100), `tracks=true` adds the songs. Each artist is cached a day; a first search takes about a second per artist. The answer's `source` is the source of a weekly "New releases" sync: `POST /api/v1/syncs` with it, `"schedule": "weekly"`, `"changes": "archive"`. |
| `POST /api/v1/wanted/file-playlist` | Saves the same list (`{"name": "Not found on Spotify", "scope": "all", "on": "spotify"}`, plus `sync`, `service`, `since`) as a new File playlist, to sync on to any service. |
| `POST /api/v1/wanted/got` | Tick entries as got (`{"ids": ["…"]}`; `"got": false` puts them back). |
| `POST /api/v1/wanted/rescan` | For the entries ticked as got: your server (Navidrome and the other Subsonic servers, Jellyfin, Emby, Plex) reads its files again, then the syncs that missed them run. Answers a `task`. |
| `POST /api/v1/wanted/import` | The app's own missing list (`{"tracks": [{"title", "artists", "album"?, "durationMs"?, "isrc"?}], "device"?}`, up to 5000 tracks, 2 MB): joins the list, tagged `app`; each send replaces that device's previous one. |
| `POST /api/v1/wanted/lidarr/send` | Preview: send to Lidarr, your own (off until `lidarrUrl` and `lidarrApiKey` are saved: `PATCH /api/v1/settings`, or the page): each song of the list is looked up on MusicBrainz and Lidarr is told to look for the single or album that holds it, nothing else (`{"dryRun"?: true, "research"?: true, "sync"?: "name or id"}`). An artist Lidarr does not have is added with none of its albums; an artist it has is left as it is; only that album is monitored and searched, once. `dryRun` lists what would be sent and changes nothing (Lidarr is not called). Answers `counts`, one entry per `songs` (`status`: `planned`, `monitored`, `already`, `unavailable`, `unmatched`, `deferred`, `failed`, with the `album` chosen), `addedArtists`, `errors` and `notes`. A call asks MusicBrainz for about 45 seconds at most: what is left says `deferred`, and the same call again goes on. `409` when Lidarr is not set up. |
| `POST /api/v1/wanted/lidarr/test` | Preview: tests the connection to Lidarr: the saved address and key, or `{"url", "apiKey"}` given (a saved key is only ever sent to the address it was saved with, so another address needs its own key). Answers `ok` with Lidarr's `version`, the `qualityProfile`, `metadataProfile` (and `metadataAllowsSingles`) and `rootFolder` a new artist would get, or `ok: false` with `error` (an address that redirects says where it leads: redirects are never followed). `400` for an address that is not `http://` or `https://`. |
| `POST /api/v1/device-logs` | The app's own log (`{"device": "a1b2c3d4", "name"?, "trigger"?: "manual" or "failed-sync", "log": "…"}`, up to 1 MB), without the tokens, e-mails and addresses the app recognizes: kept per device (the last 20, for the days chosen on Tools › Device logs, 14 by default), never sent anywhere. |
| `GET /api/v1/device-logs` | The devices that sent logs: `device`, `name`, `last` (epoch ms), `count`, `bytes`; and `days` kept. |
| `GET /api/v1/device-logs/{device}` | One device's logs (`at`, `trigger`, `size`); `?at=<time>` gives that log as text. |
| `DELETE /api/v1/device-logs/{device}` | Deletes a device's logs, or one with `?at=<time>`. |
| `GET /api/v1/concerts` | Concerts of a playlist's artists: `?service=spotify&playlist=<id or name>&country=IT`. The upcoming dates (date, time, city, venue, country, link, source) of the artists the playlist holds most, from Ticketmaster (your key in Settings, or `TICKETMASTER_API_KEY`) and MusicBrainz, a date both know once; artists without dates get search links; `notes` (the day's Ticketmaster limit reached, coverage) and `attribution` to show with them. Asked only on this call; answers kept a day per artist and country. `artists=` (names separated by commas) looks up only those, all of them. |
| `GET /api/v1/setlists` | Setlists of a playlist's artists: `?service=spotify&playlist=<id or name>`. The latest setlist.fm setlists (up to 5 each) of the artists the playlist holds most: date, venue, city, country, tour, `url` (its setlist.fm page), `songs` (title, `coverOf`, `tape`, `encore`) and `tracks` ("Artist - Title", tapes left out, ready for a playlist). Needs a setlist.fm key (Settings, or `SETLISTFM_API_KEY`); `notes` (the day's limit reached…) and `attribution` to show with them. Asked only on this call; answers kept a week per artist. `?link=` a setlist.fm link gives that concert alone (`setlist`, `tracks`). `artists=` (names separated by commas) looks up only those, all of them. |
| `GET /api/v1/transfers` | Recent transfers: the File playlists sent once to a service (a setlist, a pasted list), newest first, for a week: `name`, `created`, `target`, `running`, `result` (`added`, `alreadyThere`, `notFound`, `rejected`: found but refused by the service when added, `toReview`, `runId` for `GET /api/v1/runs/{run}/review`). |
| `GET /api/v1/vanished` | Vanished songs: what left your playlists, from the dated backup copies and what mirror syncs removed, newest first (`track`, `where`, `lastSeen`, `sync`). Not the playlists that renew themselves (a daylist, Discover Weekly). |
| `POST /api/v1/transfers` | Send a File playlist once to a service, as a new playlist there: `{"file": "<File playlist>", "to": "<service>", "name"?}`. Not a sync. |
| `GET /api/v1/transfers/{transfer}` | One recent transfer. |
| `DELETE /api/v1/transfers/{transfer}` | Take it off the list; the playlist it made stays. |
| `GET /api/v1/copies` | Copies before big syncs: before a sync that adds or removes 100 songs or more (`bigChanges`), the first run of a new multi sync or several syncs made at once (a transfer of many playlists), the destination's playlists and library are saved as they were, in one dated file. `keep` (copies kept for each service, `0`: none) and `copies`, newest first: `id`, `service`, `serviceName`, `takenAt`, `reason` (the sync), `lists`, `tracks`, `unread`. A copy that cannot be made stops a run started by hand before it writes anything; `POST /api/v1/syncs/{sync}/run?anyway=true` goes ahead without one. A scheduled run goes ahead without it and says so: `copyWarning` in its result (and in the `sync.finished` webhook), a line on the Notifications page, and the channels that want it. |
| `PATCH /api/v1/copies` | How many copies of each service are kept: `{"keep": 5}` (0, 3, 5 or 10; 0 turns the copies off). |
| `GET /api/v1/copies/{copy}` | A copy compared with the service as it is now: what a restore would do, list by list (`id`, `name`, `action`: `add_missing`, `recreate`, `copy` or `same`, `tracks`, `newName` for a copy). |
| `DELETE /api/v1/copies/{copy}` | Delete a copy. |
| `POST /api/v1/copies/{copy}/restore` | Restore a copy, as a background task (`GET /api/v1/tasks/{task}`): only additions. Missing liked songs, albums and artists are added back; a playlist gone or changed since is made again, private, with the copy's songs in its order. Nothing is removed. `{"lists"?: ["<id>"]}` restores only those. CLI: `trackhop copies`, `copies show`, `copies restore`, `copies rm`, `copies keep`. |
| `GET /api/v1/timemachine` | The playlist time machine: how playlists were at earlier dates, noted as syncs, copies and backups read them (nothing is asked for it). days (how far back it goes; 0: off), bytes (the room it takes) and playlists, the one that changed last first: service, serviceName, playlist (its id), name, versions, tracks, changed, since (the oldest version). room is how many bytes there are in all; when they are full, shortened names the playlists whose older versions were dropped for it and notFollowed those with none. |
| `PATCH /api/v1/timemachine` | How many days back the versions go: 0 (off, and the versions kept are deleted), 30, 90 or 365. Body: `{"days": 90}`. |
| `GET /api/v1/timemachine/{service}/{playlist}` | A playlist's versions, newest first: id, at, from (seen: read by a sync or a backup; copy: a copy before a big sync; backup: a dated backup file; run: the copy made just before a sync changed the playlist), tracks, how many songs came and left since the version before, and for liked songs the account they were read from. |
| `DELETE /api/v1/timemachine/{service}/{playlist}` | Forget a playlist's versions; copies before big syncs and backup files stay. |
| `GET /api/v1/timemachine/{service}/{playlist}/{version}` | One version: its songs. with=<another version's id> adds what differs between the two (leftSince, cameSince); with=now reads the playlist on its service and adds the same against it, the ways back that make sense (missing, copy, exact), undoneBy (the syncs with removals that write this playlist and would undo it), alsoUsedBy (the other syncs of this playlist, which may bring back what exact takes out or carry the change to other playlists), nextRuns (every sync of the playlist that is on, by name: effect again, its next run makes the same changes again; both, a two-way or multi sync, which brings back what was taken out and gives the others what was put back; carried, it takes the same songs out of the playlist it copies to; given, it adds there the songs put back here; scheduled, it runs by itself), gone (no longer on the service), incomplete (why nothing can be taken out by this version: some songs were not read then), seen (says which songs exact would remove: send it with restore) and problem (why it cannot be touched now, as when the service does not give it whole: only a copy is possible). |
| `POST /api/v1/timemachine/{service}/{playlist}/{version}/restore` | Go back (a background task: GET /tasks/{task}). missing: the songs that left are added again, nothing removed; copy: a new private playlist as it was, this one untouched; exact: the playlist itself as it was, songs that came since removed, unless most of the old ones could not be put back. The playlist is read again right before it is written; not read whole, nothing is. exact needs seen, as with=now gave it (since 2.6.0; missing and copy do not): without it, or when other songs than those would be removed, the answer is 409 and nothing is changed; without it the answer has the songs (leftSince, cameSince), nextRuns, and send, the body to send to go ahead. Never exact by a version that was not read whole (incomplete). pause=true turns off first the syncs of nextRuns that are scheduled, which would undo it, and needs the syncs.manage permission too; the answer names them (paused), and they stay off until turned on again (on by themselves if the restore fails). Body: `{"how": "missing" \| "copy" \| "exact", "seen"?: "…", "pause"?: false}`. |
| `GET /api/v1/chats` | The user's own Telegram chats used for music. id (the notification channel that holds the bot and the chat), name, bot, listen (the songs written there are taken: the chat is the source of syncs, service "chat", playlist its id), commands (/sync and /last answer there), songs (how many), syncs (those that read it), diary (the playlists whose new songs the bot writes there, each with error when the last look failed), lastRead, problem (null, or code and says: what is wrong and what to do). |
| `POST /api/v1/chats/find` | The chats that wrote to a bot in the last two days, to choose one: id, name, type, topic. The bot is given by its token, or by a Telegram notification channel that has it. Body: `{"token"} \| {"channel"}`. |
| `POST /api/v1/chats` | Use a chat for music. The answer says what is wrong with it, if something is (a group whose messages the bot is not given, for one). The bot is the user's own; the token is kept with the notification channels' and never given back. Body: `{"token" \| "channel", "chat": "<id>", "topic"?, "name"?}`. |
| `GET /api/v1/chats/{chat}` | One of them, by its id or name. |
| `PATCH /api/v1/chats/{chat}` | Change it: only what is given. The diary is replaced whole; a playlist new in it starts from what it holds then, nothing of that is written in the chat. Body: `{"listen"?: true, "commands"?: false, "diary"?: [{"service", "playlist"}]}`. |
| `DELETE /api/v1/chats/{chat}` | Stop using a chat and forget its list of songs; refused while a sync reads it. The messages in Telegram and the playlists stay. |
| `GET /api/v1/chats/{chat}/songs` | The songs taken from it, the first written first: id, title, artist, link, at, and results (how each ended, by sync: ok, missing, unsure). Never who wrote. |
| `DELETE /api/v1/chats/{chat}/songs/{song}` | Take a song off the list; the message and the playlists already filled keep it. |
| `GET /api/v1/playlist-notices` | News about your playlists, newest first: `id`, `kind` (`watched`: a playlist you keep an eye on; `swapped`: songs your service put in the place of yours; `gone`: songs no longer there; `folder` and `folder_ask`: playlists new in a folder or a followed profile, started or waiting for your answer; `again`: songs that did not play, that you kept or removed, and that play again), `service`, `playlist`, `name`, `at`, `seen`, `summary`, `counts`, and the songs (`came`, `went`, `swapped` with `was` and `now`; for `again`, a list `again` with `was`, `now` and `why`: `removed`, `kept`, or `plays`, which asks nothing). |
| `POST /api/v1/playlist-notices/seen` | Mark one as seen (`{"id"}`), or all of them with an empty body: what is seen is not sent to the channels. |
| `POST /api/v1/playlist-notices/{notice}/answer` | Answer about one song swapped or gone: `{"answer": "fine" \| "mine", "song": "<id of the song that was>"}`. `fine`: it stays as it is and is not brought up again; `mine` (swapped only): your version goes back in its place, if the service still has it. `outcome`: `fine`, `done`, `added`, `nothing` or `not_there`. For songs that play again: `{"answer": "yes" \| "no", "song"?}`. `yes` puts a song you removed back in its place, and the version that plays in the place of one you kept; `no` never asks again; without `song`, all of them. `outcome`: `done`, `nothing`, `not_now` or `no`, and `songs` has one for each. |
| `DELETE /api/v1/playlist-notices/{notice}` | Take one off the list. Nothing changes in the playlist; songs swapped or gone count as fine as they are. |
| `GET /api/v1/watched` | The playlists you keep an eye on, yours or anybody's: once a day each is read, and what came and went is in GET /playlist-notices (kind watched) and goes to the notification channels that take the playlists' news. service, playlist, name, since, lastLook, and failingSince and why when it could not be read. most: how many there can be. |
| `POST /api/v1/watched` | Keep an eye on one more: a playlist of a connected service, or a link to one. It is read now, so what cannot be read is refused now, with the reason; so is a list that renews itself. Body: `{"service", "playlist"} or {"link"}`. |
| `DELETE /api/v1/watched/{service}/{playlist}` | Stop keeping an eye on it; its news go too. |
| `POST /api/v1/watched/look` | Look at all of them now (a background task: GET /tasks/{task}). |
| `GET /api/v1/folders` | The folders of playlists [kept in sync](sync-playlists#playlists-in-folders), and the [public profiles followed](sync-playlists#follow-a-public-profile): once a day each is read, and a playlist that came to it, or to a folder inside it, gets a sync of its own to a new playlist. `id`, `kind` (`folder` or `profile`), `service`, `folder` (its id there), `name`, `to`, `schedule`, `placing`, `since`, `lastLook`, `waiting` (more than 10 new at once wait for an answer), and `failingSince` and `why` when it could not be read. |
| `POST /api/v1/folders` | Keep a folder in sync: each playlist in it that has no sync to that service gets one now (`syncs`: their ids). `folder` is an id or a name ("Rock / 90s"). With `link`, the link of a public profile, in place of `service` and `folder`, its playlists are followed the same way; more than 10 wait for an answer from the start. Body: `{"service" and "folder", or "link", "to", "schedule"?, "placing"?: "folder" or "prefix" or "none"}`. |
| `GET /api/v1/folders/profile` | `?link=`: the public playlists of the [profile](sync-playlists#follow-a-public-profile) a link belongs to, before following it: `service`, `profile`, `name`, `playlists` (`id`, `name`, `tracks`). |
| `POST /api/v1/folders/look` | Look at all of them now (a background task: GET /tasks/{task}). |
| `POST /api/v1/folders/{folder}/answer` | Answer for the playlists that wait: `{"answer": "yes"}` starts a sync for each, `"no"` leaves them alone for good. |
| `DELETE /api/v1/folders/{folder}` | Stop keeping it in sync. The syncs it has made stay. |
| `GET /api/v1/where` | Where is this song? The songs with these words, and in which of your playlists each is, on every connected service: places (service, playlist, name, position, track, readAt; otherVersion: how it is called there when it is a live, a remix...) and missing (the playlists that go with those, a copy or the other side of a sync, and lack it). It looks in what Trackhop has read already, and asks no service: old says how many playlists were read over a month ago. Query: `q=`. |
| `POST /api/v1/where/refresh` | Read your playlists again for GET /where, on every service or one (a background task: GET /tasks/{task}). On YouTube it takes at most a fifth of the day's quota; the rest waits for the next time. Body: `{"service"?}`. |
| `POST /api/v1/where/remove` | Take a song out of one playlist, as GET /where names it. The playlist is read again first: without confirm it says what would happen (copies: how many go, for a service that takes every copy; putBackBy: syncs that may put it back; reaches: syncs that take it out of other playlists too); with confirm it is done. 409 when the song is no longer there. Body: `{"service", "playlist", "track": "<id>", "position"?, "confirm"?: true}`. |
| `POST /api/v1/where/add` | Add a song where it is missing: from names it as GET /where does. Without confirm it says which song it would be on that service; 409 when the playlist has it, or no song there is surely this one. Body: `{"service", "playlist", "from": {"service", "playlist", "track"}, "confirm"?: true}`. |
| `GET /api/v1/rules/recipes` | Ready-made playlists by rules for the services connected now: id, name, about, usable (false: about says why), lists (what you choose: taken from, left out, or none) and least (how many of them). POST /rules and /rules/preview take the id as recipe. |
| `GET /api/v1/rules` | The playlists by rules: lists put together (from) less others (minus), and what a song must be to stay. Each is a source of syncs: POST /syncs with source {"service": "rules", "playlist": "<id>"}. id, name, from and minus (service, playlist, name), in (any or all of the from lists), artists, notArtists, genres, yearFrom, yearTo, addedDays, explicit (true, false, null: either), unjudged, limit (0: all), order (listed, added_new, added_old, year_new, year_old, artist, title), usedBy. |
| `POST /api/v1/rules` | Make a playlist by rules. unjudged says what happens to a song whose service does not say what a rule asks (no year, no genre): leave it out, or keep it; it is named either way in the sync's report. With `recipe` (an id of `GET /api/v1/rules/recipes`) and `lists` (`[{"service", "playlist"}]`) the rules are filled in; what else is given changes them. Body: `{"name", "from": [{"service", "playlist"}], "in"?: "any" \| "all", "minus"?: [{"service", "playlist"}], "artists"?: [], "notArtists"?: [], "genres"?: [], "yearFrom"?, "yearTo"?, "addedDays"?, "explicit"?, "unjudged"?: "leave" \| "keep", "limit"?, "order"?}`. |
| `GET /api/v1/rules/{rules}` | One playlist by rules. |
| `PATCH /api/v1/rules/{rules}` | Change it: only the fields given (lists are replaced whole). Body: `{"yearFrom": 1990, "yearTo": 1999}`. |
| `DELETE /api/v1/rules/{rules}` | Delete it; refused while a sync or another playlist by rules reads it (usedBy). The playlists made from it stay. |
| `GET /api/v1/rules/{rules}/tracks` | What the rules give now, read from the lists behind them: tracks, unjudged (each song that could not be judged, with what was missing: artist, genre, year, added, explicit) lists (tracks read) and notes (the same in words, and from when a list without dates can answer addedDays). An error when one of the lists cannot be read whole: a sync adds and removes nothing then. |
| `POST /api/v1/rules/preview` | The same for rules not saved: the body of POST /rules, or id and the changes to one that is. Body: `{"id"?, "from"?: [{"service", "playlist"}], ...}`. |
| `POST /api/v1/rules/merge` | Merge playlists of one service into a new one and keep it up to date, in one call: a playlist by rules made of them (rules) and the sync that fills the new playlist from it (sync), every day unless a timing is given. songs: now (the default) holds what the playlists hold at each run, so songs that left them leave it too; all keeps every song and only grows. says tells it in a sentence. The playlist is made by the first run: POST /syncs/{sync}/run, or wait for its time. For lists that change by themselves (Release Radar, Discover Weekly, daily mixes). Body: `{"service", "playlists": ["<id or name>", "<id or name>"], "name"?, "songs"?: "now" \| "all", "schedule"? \| "every"?, "at"?, "days"?}`. |
| `POST /api/v1/rules/likes` | All the user's likes in a new playlist on a service, by date, kept up to date, in one call: a playlist by rules made of the Liked songs of every connected service (rules) and the sync that fills the new playlist from it (sync), every day unless a timing is given. Each song is there once, by the first day it was liked; the latest is on top where the service lets songs be moved, else at the end. Liked songs themselves are only read. The playlist is made by the first run: POST /syncs/{sync}/run, or wait for its time. Body: `{"service", "name"?, "schedule"? \| "every"?, "at"?, "days"?}`. |
| `GET /api/v1/records` | Records and merch of a playlist's artists: `?service=spotify&playlist=<id or name>&currency=EUR`. For each artist their CDs, vinyl and cassettes on Discogs (title, year, formats, link; with your Discogs token in Settings, `forSale`, `lowestPrice`, `currency`, `sellUrl`), the records (`shopRecords`, with their `format`) and the other merch (`merch`) on sale in their own shops (Shopify, Bandcamp, WooCommerce, Big Cartel, Squarespace or the shop pages of their own site), their official site, shop, Bandcamp and social pages from MusicBrainz, and shop searches. `&kind=records` leaves the merch out, `&kind=merch` leaves Discogs and the shops' records out. Plain links; `records` is `null` when Discogs was not asked (`slowedDown`); show `attribution` with them. `artists=` (names separated by commas) looks up only those, all of them. |
| `GET /api/v1/records/mine` | My records, with your Discogs token: `?kind=collection` (the default: `items` and the collection's `value`) or `wantlist` (`items` and their `markets`: `forSale`, `lowest`, `currency`). As last read; `refresh=true` reads Discogs again. |
| `GET /api/v1/records/search` | Find a record on Discogs to add: `?q=` artist and title, or a barcode (8 to 14 digits). `release`, `title`, `artist`, `year`, `formats`, `url`, `thumb`. |
| `GET /api/v1/records/mine/link` | Your wantlist as a [link to share](https://trackhop.org/guide/records#a-wish-list-to-share): `links` with `url`, `part`, `parts`, `first`, `last`, `records`, `total` and `qr`. `?releases=` only those release numbers, `&name=` the list's name. |
| `POST /api/v1/records/mine` | Add a record: `{"kind": "wantlist" or "collection", "release": 1362037}` (from the search). To the collection it goes in Uncategorized, a second copy if you have it already. |
| `POST /api/v1/records/mine/bought` | A wanted record bought: `{"release"}` puts it in the collection, then takes it off the wantlist. |
| `POST /api/v1/records/mine/remove` | Take records off a list: `{"kind", "confirm": true, "items": [{"release", "instance", "folder"}]}` (up to 100; a collection's copy is named by its `instance` and `folder`, as `GET /records/mine` shows them; the wantlist's by `release`). Without `"confirm": true` nothing is removed. Only the items named come off: another copy of the same record stays. CLI: `trackhop my-records search`, `add`, `bought`, `remove ... --yes`. |
| `GET /api/v1/venues` | The venues you follow and your city; `?nights=true` adds their dates of the coming weeks (`date`, `artist`, `venue`, `city`, `url`). |
| `GET /api/v1/venues/search` | Find a venue to follow: `?q=` its name, `country=` a two-letter code. |
| `POST /api/v1/venues` | Follow a venue, as the search found it: `{"id", "name", "city"?, "country"?}`. |
| `DELETE /api/v1/venues/{venue}` | Stop following a venue. |
| `GET /api/v1/diary` | Your concert diary from setlist.fm (a key needed): `?user=` your setlist.fm user name (kept), `refresh=true` reads it again. `concerts`, `artists`, `venues`, `topArtist` and the `setlists`, the latest first. |
| `POST /api/v1/diary` | Adds the concerts of a CSV file of yours (`{"csv": "date,artist,venue,city\n…"}`, a column for the date and one for the artist needed): with setlist.fm's or alone, without its key. Answers `added`, `known`, `skipped`. |
| `DELETE /api/v1/diary` | Takes the concerts that came from files out of the diary; setlist.fm's stay. |
| `GET /api/v1/tools/nolyrics` | Synced lyrics: the songs on a Navidrome (or other Subsonic), Jellyfin, Emby, Plex or Lyrion server without lyrics, with their file's `path` where the server reports it (`?service=subsonic`; not needed when only one is connected). `support` is `api` (Jellyfin), `files` (`.lrc`/`.txt` next to the music) or `report` (Lyrion); `canAdd` says whether lyrics can be added from here. Read only. |
| `POST /api/v1/tools/nolyrics/lookup` | Looks the songs without lyrics up on LRCLIB, about one a second: `?limit=25&offset=0` (`next` gives the following batch). Each is `synced`, `plain`, `none` or `error`. Writes nothing. |
| `POST /api/v1/tools/nolyrics/save` | Adds what the last lookup found: through Jellyfin's API, or as new `.lrc`/`.txt` files in the music folder set on the page. Songs with lyrics by now are kept as they are; nothing is replaced or deleted. |
| `GET /api/v1/tools/mbtags` | The songs on a Navidrome, Jellyfin, Emby or Plex server without MusicBrainz tags (`?service=subsonic`; not needed when only one is connected). Read only; a large library takes a while. |
| `GET /api/v1/tools/unplayable/weekly` | The weekly look at your playlists for songs that no longer play or were swapped: `enabled`, `again`, the `services` it asks, how many notification `channels` take its news (those with "News about your playlists"), the `last` look and the `next`. |
| `PATCH /api/v1/tools/unplayable/weekly` | Turn it on or off: `{"enabled": true}`; `{"again": true}` for the look for songs that did not play and that you kept or removed, which works without the other too. It never changes anything: what it finds is in `GET /api/v1/playlist-notices`, told to your channels once a day at most. |
| `POST /api/v1/tools/unplayable/weekly/run` | Look at every playlist now (a background task: `GET /api/v1/tasks/{task}`). |
| `POST /api/v1/tools/ai/extend` | Extend a playlist with your own AI (**Tools › Playlist generator**): `{"service", "playlist": "<id or name>", "description"?, "count"?: 10, "into"?: "end" \| "new", "name"?}`. The songs already there go to the AI with the description (or alone: more of the same); only the songs found on the service are added. A background task. |
| `POST /api/v1/tools/roast` | Roast a playlist with your own AI: `{"service", "playlist": "<id or name>", "level"?: "gentle" \| "spicy" \| "savage", "explicit"?}`. Only the playlist's name and a summary of its songs go to the AI. Answers `playlist`, `level` and `roast`. |
| `POST /api/v1/tools/songs` | The songs a text names (**Tools › Songs from a text**): `{"text", "ai"?}`. Each once, with `sure`, `times` and its link; `ai` asks your own AI too, which gets the text. Nothing is saved; `POST /api/v1/files/songs` saves them. |
| `POST /api/v1/tools/chat` | The songs of an exported chat: the body is the file, Telegram Desktop's `result.json` or WhatsApp's `.txt` or `.zip`, of any size. The same `songs` as above, with `durationMs` where known, and `read`: how many `messages`, and how many songs came as `audio`, `links` and `names`, from how many `chats`. `more` when it names more than 10,000 songs. Nothing is saved, and no AI is asked. |
| `POST /api/v1/files/chat` | The same, saved as a File playlist: `?name=My%20chat`, only the sure songs (`&all=true`: every one). |
| `POST /api/v1/tools/newpipe` | Playlists for NewPipe: the body is your NewPipe backup (the `.zip`), `?service=ytm&playlist=<id or name>` the playlists to add (`playlist` once for each). The answer has `backup`, the new `.zip` in base64, or with `&keep=true` a `file` to fetch; `added` and `leftOut`. Not in the Microsoft Store's package. |
| `GET /api/v1/tools/newpipe/{file}` | The `.zip` a call with `keep=true` made, for an hour; only the last one is kept. |
| `POST /api/v1/tools/overlap` | Two subscriptions: how much of your libraries on two connected services (liked songs and your own playlists, up to sixty each) is on both: `{"a": "<service>", "b": "<service>"}`. Answers `songsA`, `songsB`, `both`, `percent`, `coveredA`, `coveredB`, `verdict` (`same`, `a_in_b`, `b_in_a`, `partial`, `apart`), `summary`, `onlyA`, `onlyB`. |
| `POST /api/v1/tools/compatibility` | Compatibility of two playlists, yours and a friend's (one of yours, or a public link): `{"a": {"service", "playlist"} \| {"link"}, "b": {...}}`. Answers `score` (0-100), `songsA`, `songsB`, `commonPercent`, `common`, `sharedArtists`, `forA` (what A would likely enjoy from B) and `forB`. |

**Discover**

| Call | What it does |
|---|---|
| `GET /api/v1/hopback` | Hopback from real listening or from your libraries: the sources (`source`, `service`, `connector`, the `periods` each can tell (your own server: `all`, and `month`, `half_year` and `year` once a [copy of its counts](#your-servers-play-counts-month-by-month) is a month old), `countsPlays`; a music service's library has `library: true`, its `source` being `library:<service>` where that service's plays are a source too) and every Hopback made (`hopback`), newest first: top artists and songs (with their plays where the service counts them), musical age, decades, covers, period, `from`, `libraries` (what was read of each library, when not all of it), `since` (the day the plays are counted from, for a period of your own server) and `card`. |
| `POST /api/v1/hopback` | Make a Hopback from what you played on Last.fm, ListenBrainz, your own server's play counts, Spotify (official or web), Deezer, TIDAL or YouTube Music: `{"source": "lastfm", "period": "month"}` (`half_year`, `year`; the nearest one the service can tell). Or from the playlists and liked songs of one or more music services: `{"source": "qobuz"}`, `{"source": "library:spotify,ytmusic"}`, or with the playlists picked, `{"libraries": [{"service": "spotify", "playlists": ["id1", "id2"], "liked": false}, {"service": "ytmusic"}]}` (`playlists` left out: every one you made; the same song on two services counts once). Without `source`, the best service connected. Kept in your history, as in the app; it can take a minute (the songs' years and covers are looked up). |
| `GET /api/v1/hopback/libraries/{service}` | What a music service's library offers a Hopback: its liked songs (`liked`, or null) and the playlists you made there (`playlists`: `id`, `name`, `tracks`, -1 when not told), and `max`, the lists read at most. |
| `GET /api/v1/hopback/{hopback}` | One Hopback, by its id or `latest`. `change`, for a month whose plays Last.fm's API or ListenBrainz count: its `plays`, `playsBefore` (the month before), the `difference` and `topArtistBefore`; `null` otherwise. `covered`: what the figures are of, in words (the service, from when to when, plays counted or a ranking). |
| `GET /api/v1/hopback/left-out` | The songs and artists left out of Hopback and of the lifetime stats' lists: `leftOut`, each with `id`, `artist` and `title` (null: the artist, with every song). |
| `POST /api/v1/hopback/left-out` | Leave one out: `{"artist": "Sleep Sounds"}`, or with a `title` only that song. The Hopbacks already made change too; nothing does on any service. |
| `DELETE /api/v1/hopback/left-out/{entry}` | Put one back, by its `id`. |
| `GET /api/v1/hopback/{hopback}/songs` | The songs of a Hopback made from plays, the most played first (`title`, `artists`, `album`, `isrc`), and the `name` its playlist would have. |
| `POST /api/v1/hopback/{hopback}/playlist` | Save those songs as a playlist: `{"to": "deezer"}` makes a new one on that service, once (`transfer`, as in `/api/v1/transfers`); without `to` only a File playlist (`file`). `name` is the playlist's, if you want your own. |
| `GET /api/v1/hopback/{hopback}/card` | Its card as a PNG image: a plainer card than the app's, with the same figures. |
| `GET /api/v1/poster` | A playlist poster's contents: `?service=spotify&playlist=<id or name>&layout=classic` (`minimal`, `bold`). The songs it lists, those you play most first (from the playlist's own server, else the first listening service connected; `fromPlays` marks them), the `lineup` of its most present artists, the `palette` from its cover (`ground`, `groundEnd`, `ink`, `accent`), its header, a `note` on where the plays came from and `coverPrompt`, the words for an image AI. The page draws the poster: **Tools › Playlist poster**. |
| `GET /api/v1/followed` | The artists you follow, what each is checked for (`releases`, `concerts`, `merch`, `records`) and whether `muted`; whether the look runs on a schedule (`enabled`, `every` day or week), the concerts' `country`, how many notification `channels` take the news, and the `latest` news. |
| `PATCH /api/v1/followed` | Turn the scheduled look on or off, every day or week: `{"enabled": true, "every": "week"}`. |
| `POST /api/v1/listens` | Mark as listened: an album (`album`, a Deezer album id, with `albumTitle` and `albumArtist`), a playlist (`service`, `playlist`) or a list (`text`) sent to Last.fm and ListenBrainz (`lastfm`, `listenbrainz`; both connected ones by default) as listens, one song after the other, ending at `at` (`2026-11-24T21:00` or epoch ms; now by default; starting then with `"finished": false`). Last.fm takes the last 14 days only. |
| `GET /api/v1/tools/lifetime` | Lifetime stats, as last read from your service's export of your listening history: `sources`, `from`, `to`, `plays`, `ms`, `timed`, `artists`, `tracks`, `clock`, `topArtists`, `topTracks`, `years`; `null` when none was read. |
| `PUT /api/v1/tools/lifetime` | Read an export of your listening history (Spotify's extended streaming history, YouTube's Takeout, Deezer's export, Apple Music's Play Activity: the `.zip`, a `.json`, the `.xlsx` or the `.csv`) sent as the body; only the sums are kept. |
| `DELETE /api/v1/tools/lifetime` | Forget the lifetime stats. |
| `POST /api/v1/followed` | Follow an artist: `{"name": "Muse", "merch": false}` (your defaults for what is left out). |
| `PATCH /api/v1/followed/{artist}` | Mute an artist (still followed, nothing said) or turn it on again, or change what it is checked for: `{"muted": true}`, `{"records": false}`. |
| `DELETE /api/v1/followed/{artist}` | Stop following an artist. |
| `POST /api/v1/followed/check` | Look every artist followed up now, a background task (`{"task": "…"}`). |

The followed artists are looked up on the schedule, as in the app: their new releases, their concerts in
the country picked last in Concerts, their new merch and records. The first look only takes note of what
is there; what is new later goes to your [notification channels](notification-channels) that take the
**New releases** event. Each person on a shared server has their own list, news and channels. Concerts
also reads the tour dates on Spotify's artist pages when you have **Spotify (web)** connected
(unofficial): only when you search, a few concert pages per artist, kept like the other dates.

**Playlists**

| Call | What it does |
|---|---|
| `GET /api/v1/services/{service}/playlists` | A service's playlists and library entries. `folders=1` adds the folders each is in, where they can be read. |
| `POST /api/v1/services/{service}/playlists` | Make a playlist. |
| `PATCH /api/v1/services/{service}/playlists/{playlist}` | Rename a playlist. |
| `DELETE /api/v1/services/{service}/playlists/{playlist}` | Delete a playlist. |
| `GET /api/v1/services/{service}/playlists/{playlist}/tracks` | A playlist's tracks. |
| `POST /api/v1/services/{service}/playlists/{playlist}/tracks` | Adds tracks, searched and matched as a sync does: `{"tracks": [{"title": "…", "artist": "…"}, {"link": "https://open.spotify.com/track/…"}, {"id": "…"}, "Artist - Title"]}`. Tracks already there are skipped (`"allowDuplicates": true` to add them anyway); the answer lists what was added, already there and not found. |
| `DELETE /api/v1/services/{service}/playlists/{playlist}/tracks` | Remove tracks. |
| `POST /api/v1/services/{service}/playlists/{playlist}/tracks/remove` | Remove tracks (for tools that cannot send a body with DELETE). |
| `GET /api/v1/services/{service}/playlists/{playlist}/duplicates` | The tracks a playlist holds more than once. |
| `POST /api/v1/services/{service}/playlists/{playlist}/duplicates/remove` | Remove the extra copies (a background task). |
| `GET /api/v1/services/{service}/playlists/{playlist}/export` | A playlist as a file: csv, m3u, xspf, jspf, wpl, zpl, txt or json (Soundiiz). |

**Files**

| Call | What it does |
|---|---|
| `GET /api/v1/files` | The File playlists. |
| `POST /api/v1/files/text` | A playlist pasted as text saved as a File playlist: `{"name"?, "text": "Artist - Title\nArtist - Title"}` (numbers in front and your own name patterns are understood). Answers the file's `name` and its `tracks`. |
| `POST /api/v1/files/songs` | The songs a text names, saved as a File playlist: `{"text", "name"?, "ai"?, "all"?}` (the sure ones; `all`: every one). |
| `GET /api/v1/files/{file}` | A File playlist, in a format: csv, m3u, xspf, jspf, wpl, zpl, txt or json (Soundiiz). |
| `PUT /api/v1/files/{file}` | Bring in a playlist file (CSV, M3U, PLS, XSPF, JSPF, WPL/ZPL, iTunes XML, rekordbox XML, JSON, text) as the body, of any size: it is read a piece at a time. From an Apple Music/iTunes library or a rekordbox collection each of your playlists becomes a file; `?playlists=A,B` picks them by name, `?whole=true` adds the library as one file. The backup of InnerTune, OuterTune, Metrolist, ViMusic, RiMusic or NewPipe (`.zip`, `.backup` or `.db`) works the same way. |
| `POST /api/v1/files/{file}` | The same as PUT, for tools that only POST. |
| `PUT /api/v1/files/{file}?update=<playlist>` | Since 2.6.0: the file's songs take the place of those of a File playlist that is here, whose syncs, groups and matches go on. The answer says `added`, `removed` and `same`; `&preview=true` only says them. An empty, cut or unreadable file changes nothing (400); one with none of its songs, or that would take many out, is asked about (409) and goes with `&anyway=true`. `GET /status` lists `fileUpdate` under `features` where it is known: an older version leaves `update` out and imports a second playlist. |
| `POST /api/v1/files/{file}/undo` | The songs it had before its last update from a file, back in one step; what a sync added since stays. |
| `DELETE /api/v1/files/{file}` | Delete a File playlist. |
| `POST /api/v1/files/zip` | Several File playlists in one .zip, in a format. |
| `GET /api/v1/files/settings` | How names in imported files are read: the layout and your own patterns. |
| `PUT /api/v1/files/settings` | Set the layout (AUTO, ARTIST_TITLE, ARTIST_ALBUM_TITLE, CUSTOM) and the patterns. |
| `POST /api/v1/files/try` | Try patterns on a line from a file, without saving them. |

**Playlist descriptions**

| Call | What it does |
|---|---|
| `POST /api/v1/settings/descriptionSignature/remove` | Take "Synced with Trackhop" off the end of the descriptions of the playlists Trackhop wrote to (a background task, 202; the rest of each description stays) and turn the switch off. The switch itself is `descriptionSignature` in `PATCH /api/v1/settings` (`true` or `false`, shown by `GET /api/v1/settings`): on by default, the line goes after the text a description already has, once, and never where it would not fit. 409 while one still runs. |

<a id="your-servers-play-counts-month-by-month"></a>
**Your servers' play counts, month by month**

| Call | What it does |
|---|---|
| `DELETE /api/v1/settings/playHistory/copies` | Delete the monthly copies of your personal servers' play counts kept here: `deleted`, how many. They cannot be made again: a server only knows today's total. The switch is `playHistory` in `PATCH /api/v1/settings` (on by default); `GET /api/v1/settings` tells how many copies are kept (`playHistoryCopies`). With the switch on, a new copy is taken within a day. |

**Check for updates now**

| Call | What it does |
|---|---|
| `POST /api/v1/updates/check` | Ask GitHub for the latest version now (the admin's), as Settings › Updates › Check now does: `answered`, `version`, `checkedAt`, and `latest` and `url` (null when there is no newer one). 409 while the check is off. |

**Backups**

| Call | What it does |
|---|---|
| `GET /api/v1/backup` | The full backup: running, last run, schedule. |
| `POST /api/v1/backup` | Back up every playlist now (a background task). |
| `POST /api/v1/reset` | Start from scratch: deletes everything in the data folder and stops Trackhop. Only from the same computer (`127.0.0.1`, not through a proxy; in the container: `docker exec`), on a Trackhop for one person. Body `{"confirm": "RESET"}`. Save `GET /api/v1/config` first. |
| `GET /api/v1/config` | The whole set-up as a .trackhop file; history=true with the runs. |
| `POST /api/v1/config` | Bring a .trackhop file back in (the body); dryRun=true only says what it holds. An encrypted file needs its password in the `X-Backup-Password` header (never in the address), or, for a password with characters outside ASCII, the Base64 of its UTF-8 bytes in `X-Backup-Password-Base64`; replacesDevice=true keeps its scheduled syncs on, replaceSignIns=true replaces the sign-ins already here. After an import, `chooseAgain` says what was on where the file comes from and is to be chosen again here (automatic backups, folders, playlists shared with other people). `matches` counts them all, `chosenMatches` those chosen by hand. |
| `POST /api/v1/config/encrypted` | The whole set-up with its sign-ins (tokens, client secrets, pasted web cookies) as an encrypted .trackhop file, locked with the `password` of the JSON body (at least 10 characters; lost, nobody can open the file). The webhook is in it too; the API token only with `apiToken`, and nobody can read it in the file: whoever has it goes on using it where the file is brought in. |

**Settings**

| Call | What it does |
|---|---|
| `GET /api/v1/settings` | The settings the page offers. Send to Lidarr's address and choices are there too, and `lidarrApiKeySet` (whether its API key is saved: the key itself is never shown). |
| `PATCH /api/v1/settings` | Change settings: theme, backupSchedule, backupFolder, backupKeepDays (days the copies there are kept; 0, the default, for ever), wantedFolder, wantedFolderFormats, wantedFolderPerSync, watchedFolder (since 2.6.0: a folder whose playlist files become [File playlists](export-playlist-csv#watched-folder) and update them when they change; only read, empty stops it; `GET` says how each file stands in `watchedFolderState`), updatesCheck, playHistory, edition (`any`, `original`, `deluxe`), media (`any`, `song`, `video`), hopbackNotice (since 2.6.0: once a month, in its first days, a [notice](hopback#a-reminder-once-a-month) that last month's Hopback can be made; off by default), and Send to Lidarr's `lidarrUrl`, `lidarrApiKey` (write only), `lidarrQualityProfile`, `lidarrMetadataProfile`, `lidarrRootFolder` and `lidarrAutoSend`. |

**Web plugins**

These calls, but the first, need a token with full access. More in [Web plugins](web-plugins).

| Call | What it does |
|---|---|
| `GET /api/v1/plugins` | The web plugins installed (`id`, `name`, address, `enabled`, what each may do) and those of the Trackhop list. |
| `POST /api/v1/plugins/find` | Find a plugin by its address, its id or its trackhop.org/plugins link: `{"address": "…"}`. The answer says what it asks, with a `token` valid 15 minutes; `needsAddress` when it runs on a server of yours. |
| `POST /api/v1/plugins/address` | The address of your server for such a plugin: `{"token": "…", "address": "…"}`. |
| `POST /api/v1/plugins/install` | Install the plugin found, with the capabilities you allow: `{"token": "…", "allow": ["playlists"], "key": "…"}`, the key only when it needs one. |
| `POST /api/v1/plugins/refresh` | Check the Trackhop list now (it is checked once a day by itself). |
| `POST /api/v1/plugins/{id}` | Turn a plugin on or off (`enabled`), change what it may do (`allow`), approve the update that waits (`approve`, its id) or change its `key`. |
| `DELETE /api/v1/plugins/{id}` | Remove a plugin, with its key and everything it kept. Trackhop Community with reports sent asks for `?reports=delete` or `?reports=leave`. |

**Report a problem**

With the plugin Trackhop Community, the admin only, with full access. More in [Reporting a problem](reporting-a-problem).

| Call | What it does |
|---|---|
| `GET /api/v1/community` | Whether the plugin is added and takes reports now, and the reports sent from here with the developer's answer. |
| `POST /api/v1/community/draft` | The exact text of a report, for you to read, with its `sha256` and a `token` valid 15 minutes. It sends nothing. `{"names": true}` leaves the playlists' names in, `{"log": false}` leaves the log out. |
| `POST /api/v1/community/send` | Send the text you read, once: `{"token": "…", "sha256": "…", "note": "…"}`, the note if you want one. Answers with the report's code and the day it deletes itself. |
| `GET /api/v1/community/{code}` | One report sent from here: its text and the developer's answer. |
| `DELETE /api/v1/community/{code}` | Delete a report from the database, at once. |

**Updates**

| Call | What it does |
|---|---|
| `GET /api/v1/updates` | Whether a new version is out and whether [one click](#update-with-one-click) can install it (the admin's): `version`, `docker` (this server runs in Docker), `check` (the twice-a-day check is on), `checkedAt`, `latest` and `url` (null when there is none), `updatedBy`, and `updater`: `url`, `tokenSet` (the token is never given back), `ready` (one click can update) and `askedAt`. |
| `PUT /api/v1/updates/updater` | Set the updater you run beside Trackhop (Docker only): body `{"url": "http://trackhop-updater:8080", "token": "…"}`; a token left out keeps the one saved, for the same address only: another address wants the token again (400). Answers as `GET /api/v1/updates`. |
| `DELETE /api/v1/updates/updater` | Forget the updater's address and token. |
| `POST /api/v1/updates/now` | Ask the updater to update Trackhop now (Docker only): 202 as soon as it has taken the request, and Trackhop restarts in a moment. 409: this is not Docker, no updater is set up, or it is busy; 502: it cannot be reached, refuses the token or has no update call; 504: it did not answer in time. |

**Notifications**

| Call | What it does |
|---|---|
| `GET /api/v1/webhook` | The webhook: address, whether a secret is set, its events. |
| `PUT /api/v1/webhook` | Set the webhook. |
| `DELETE /api/v1/webhook` | Turn the webhook off. |
| `GET /api/v1/notifications` | The notification channels, their tokens masked. |
| `GET /api/v1/notifications/kinds` | The kinds of channel, their settings and the events. |
| `POST /api/v1/notifications` | Add a channel. |
| `PATCH /api/v1/notifications/{channel}` | Change a channel (a secret left out keeps its value). |
| `DELETE /api/v1/notifications/{channel}` | Remove a channel. |
| `POST /api/v1/notifications/{channel}/test` | Send a test message. |
| `GET /api/v1/notifications/history` | What was sent to the channels, newest first, with each one's result and the page it leads to (`url`). |
| `POST /api/v1/notifications/history/read` | Mark one entry as read (`{"id"}`), or all of them. |
| `DELETE /api/v1/notifications/history` | Clear the history. |

**Locks**

| Call | What it does |
|---|---|
| `POST /api/v1/locks` | Reserve a playlist before writing to it: `{"target": "spotify\|37i9dQZF1DX…", "holder": "Pixel 8", "ttl": 600}` (seconds, 30 to 3600). 200 with the reservation's `id` and `until`; 409 with who holds it (`holder`) and `until` when. [Coordinate with my server](#coordinate-with-my-server) |
| `PUT /api/v1/locks/{lock}` | Renew a reservation for `ttl` seconds from now; 404 once it ended: reserve it again. |
| `DELETE /api/v1/locks/{lock}` | Give a reservation back. |

**Shared playlists**

A [shared playlist](shared-playlists) can meet on this server: the app makes the group's mailbox
with your token and puts the group's key (`thg_…`) in the invite. That key opens the two `items`
calls of its own group and nothing else here. [More](#shared-playlists-on-this-server)

| Call | What it does |
|---|---|
| `GET /api/v1/groups` | The mailboxes of shared playlists kept here: `id`, `name`, `items`, `bytes`, `cursor`, `created`, `lastWrite`. |
| `GET /api/v1/shared` | The shared playlists this Trackhop is in as a member (**Tools › Shared playlists**): `id`, `name`, `transport`, `syncId` and the `members`. |
| `POST /api/v1/shared` | Join a shared playlist from its invite link: `{"link", "service", "name"?, "playlist"?}`. Or make one of a playlist of yours, and get its `invite`: `{"group": "<its name>", "service", "playlist"?, "name"?, "meets"?}`. `meets` is `ntfy` (the default: an encrypted channel on ntfy.sh, or on `server`), `folder` (with `folder`, one the others see too) or `server` (this server's mailbox). An ntfy server that needs a sign-in takes `token`, or `user` and `password`. |
| `GET /api/v1/shared/{group}` | One of them, with its `invite` and `code`, `where` it meets, `waitsUntil` (its changes wait for the ntfy server's limit) and the `chats` that feed it. Needs a token with every scope: the invite holds the group's key. |
| `PUT /api/v1/shared/{group}/chat` | Let one of your [Telegram chats](chat-to-playlist) feed the group: `{"chat"}`. |
| `DELETE /api/v1/shared/{group}` | Leave it: the others are told, your playlist stays as it is. |
| `POST /api/v1/groups` | Make a group's mailbox (the app does it): `{"group": "<16 hex>", "creator": "<the creator's public key>", "name"?, "follow"?}`; with `follow` only the creator's songs are taken. Answers the group's `key`, shown once; only its hash is kept. |
| `GET /api/v1/groups/{group}` | One mailbox: its name, items, bytes, cursor, created, last write. |
| `DELETE /api/v1/groups/{group}` | Delete a mailbox and everything in it: its key stops working. |
| `POST /api/v1/groups/{group}/key` | A new key for the group (answered once): the old one stops working at once. |
| `GET /api/v1/groups/{group}/items` | The group's signed items stored after `?since=` (a cursor; 0 for all), oldest first, about 2 MB at most: `{"cursor", "more", "cards", "rosters", "events"}`. Read again from `cursor` while `more` is true. With the group's key or your token. |
| `POST /api/v1/groups/{group}/items` | Store a member's signed items: `{"cards"?: […], "rosters"?: […], "events"?: […]}`; each is kept once. Answers `added` and `cursor`. With the group's key or your token. Where others only follow (`follow`), the creator's app adds its own proof in `X-Trackhop-Creator`; anyone else can leave a card and nothing more, and calls are counted by the address they come from. |

**Lyrics**

| Call | What it does |
|---|---|
| `GET /api/v1/lyrics` | Lyrics for the music folder (Docker, admin): state and last run. |
| `POST /api/v1/lyrics` | Looks for lyrics now (202, with a task id): `?folder=Queen/Jazz` for one folder, `&synced=true` for synced lyrics only, `&retry=true` to ask again for the ones not found. [Lyrics](#lyrics) |
`GET /health` answers `ok` with no token: for Docker's health check, Uptime Kuma or a reverse proxy.
It answers `503` when the scheduler has not run for several minutes (the pages work, but scheduled
syncs would not start until a restart). The image has a `HEALTHCHECK` that calls it once a minute,
so `docker ps`, Portainer and Unraid show such a container as *unhealthy*; an `autoheal` container
or your monitor can restart it. Out of memory, the server ends and Docker's restart policy starts
it again.

```sh
curl -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/syncs
curl -X POST -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/syncs/run-all
```

**Making and changing a sync.** The same checks as the page: the playlists must be ones the
services list, a playlist cannot sync onto itself. Without `target.playlist`, a new playlist is
made at the first run. The timing is `schedule` (`manual`, `hourly`, `every_6h`, `daily`,
`weekly`) or `every` in minutes, with `at` (`"07:30"`) and `days` (1 = Monday … 7 = Sunday);
`changes` is `add` (only add), `mirror` (also remove what leaves the source) or `archive` (keep
every track ever seen); `color` a name (`teal`) or `#RRGGBB`. A `PATCH` changes only what it names.

**Two-way.** `"twoWay": true` on `POST /syncs` or on a `PATCH` also makes the reverse sync (marked
↔, `"twin": true` in the list) between two existing playlists of yours; `"twoWayRemovals": true`
lets removals travel too. The ↔ sync follows the first one's timing, colour, label, tags and star.
`"twoWay": false` on the first sync deletes the ↔ one; the playlists stay as they are.

**Removals held back.** A run that would remove a quarter or more of the destination keeps those
tracks and says how many in its result (`heldRemovals`). `GET /syncs/{sync}/preview` lists them
(`toRemove`, with `removalsNeedConfirmation`). To let one run make them, start it with
`{"confirmRemovals": true}` (what the preview shows at that moment), or with the ids you saw,
`{"confirmRemovals": ["<id>", …]}`, so that nothing else goes. Scheduled runs never make them.

```sh
curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"confirmRemovals": true}' http://127.0.0.1:8080/api/v1/syncs/<sync>/run
```

```sh
curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"source": {"service": "spotify", "playlist": "37i9dQZEVXcJZyENOWUFo7"}, "target": {"service": "ytm"},
       "name": "Discover Weekly", "schedule": "weekly", "days": [1], "at": "08:00", "changes": "archive"}' \
  http://127.0.0.1:8080/api/v1/syncs
```

**Favourites, labels and tags.** Three ways to group syncs, the same as on the page and in the
app. `favorite` (true or false) stars a sync: starred syncs are listed first. A sync wears one
`label`, which is its card's colour: the eight ready colours are labels already (`"label": "teal"`),
and `POST /api/v1/labels` with `{"color": "teal", "name": "Gym"}` names one, or saves a colour of
your own (`"#12A594"`) as a named label; `label` takes a label's id or its name, and the card takes
its colour. `tags` are pairs of your own, `{"genre": "metal", "mood": "gym", "kids": ""}`: the
value may be empty; in a `PATCH`, `tags` replaces the sync's tags.

`GET /api/v1/syncs?tag=genre:metal` lists the syncs with that tag (`tag=genre` for the key
whatever its value; several split by commas, all wanted; case and accents do not matter),
`?label=Gym` those wearing a label, `?favorite=true` the starred ones. The same three on
`POST /api/v1/syncs/run` start that group, the syncs turned on only, and answer with the ones
started:

```sh
curl -X PATCH -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"tags": {"genre": "metal", "mood": "gym"}, "favorite": true}' \
  http://127.0.0.1:8080/api/v1/syncs/$SYNC
curl -X POST -H "Authorization: Bearer $TOKEN" "http://127.0.0.1:8080/api/v1/syncs/run?tag=mood:gym"
```

**Reviewing a run.** `GET /api/v1/runs/{run}/review` lists what a run could not find, the matches
to check and what it removed, each with its source id; `POST` the same address does what the
page's review does: `{"action": "ignore", "tracks": ["<id>"]}` (or `"tracks": "all"`), `keep` and
`discard` for matches to check, `pick` and `replace` with `"choice": "Artist - Title"` (or a link,
or the track's id on the destination), and `restore` to put back what the run removed.

**Webhook.** With an address set in Tools › API (or `PUT /api/v1/webhook`), Trackhop POSTs its
events there as JSON: `sync.finished` (the sync, and the run with its added and not-found tracks)
and `backup.finished` (services, failures) unless you choose otherwise; `sync.started`,
`sync.failed` (a failed run sends both `sync.finished` and `sync.failed`) and `wanted.added` (a run
to your own server found tracks missing there for the first time: `sync`, `count`, `tracks` as
`GET /api/v1/wanted` gives them) and `multi.finished` (a multi sync's run ended: `multi` with its id and name, and the totals `ran`, `failed`, `added`, `removed`, `notFound`, `ok`) when you tick them. Three more, off until you tick them, are sent once when the
thing happens and not again at every sync:

- `signin.expired`: a service ended a sign-in, so its syncs wait for you to sign in again: `service`,
  `serviceName`, `account` (Trackhop's id for it). Sign-ins are checked twice a day; a sync that fails
  before that sends `sync.failed`. It comes again only after the sign-in worked once more.
- `removals.held`: a sync starts to hold removals back for you to confirm, or holds more than before:
  `sync`, `run`, `count`. Confirm them in the sync's preview, or with `POST /api/v1/syncs/{sync}/run`.
- `songs.notfound`: songs a sync did not find that its run before had not missed: `sync`, `run`,
  `count`, `tracks` (`id`, `artist`, `title`, `album`, `isrc`). For a sync to your own server,
  `wanted.added` tells nearly the same: tick one of the two.

They carry no token, no account name and no address. With a
secret, `X-Trackhop-Signature: sha256=<hex>` is the HMAC-SHA256 of the body. In Home Assistant, a
*Webhook* trigger with that address starts an automation (a notification when tracks were not
found, say); a `rest_command` that POSTs to `/api/v1/syncs/run-all` starts every sync from one.

**Lidarr.** `GET /api/v1/wanted?format=lidarr` answers in the shape of Lidarr's *Custom List*
import list: a JSON array of `{"MusicBrainzId": "<artist MBID>", "ArtistName": "…"}`, one per artist
of the list whose MusicBrainz id is known (Lidarr reads `MusicBrainzId` only, and adds artists, not
single tracks). Lidarr cannot send a token, so Tools › Missing on my server › Where the list goes › *Lidarr* shows a list URL with
its own `key=`: it opens that call and nothing else, and changes when you make a new token. In
Lidarr: *Settings › Import Lists › + › Custom List*, List URL that address.

**Send to Lidarr (preview).** This is new: please check the result in Lidarr and [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).
Instead of whole artists, Trackhop can tell your own Lidarr to look for just the
album or single that holds each missing song: Tools › Missing on my server › Where the list goes › *Lidarr*, the same
from `POST /api/v1/wanted/lidarr/send`, `trackhop wanted lidarr-send` and the MCP tool
`send_missing_to_lidarr`. It is off until you save Lidarr's address and API key (the key is kept on
this server like your other sign-ins, travels only in an encrypted backup, is never shown again and is
only sent to the address it was saved with: a redirect is not followed, so an address that redirects, say
from http to https, is refused with where it leads, and you save that one). Each song is looked up on MusicBrainz (about one a
second, the answers kept); an artist Lidarr does not have is added with none of its albums, an artist
it has is left exactly as it is, and only the album of the song is monitored and searched, once.
Trackhop only passes the request on to your own Lidarr: what it does next is set up in Lidarr.
*Show what would be sent* (`dryRun`) lists, per song, the album or single it would send, and changes nothing. With Lidarr's default
*Standard* metadata profile, which leaves out Singles and EPs, a song whose single Lidarr does not
have is sent as its album; choose a profile that allows singles to get the single itself. *Send
automatically after each sync* sends only the songs a sync has just added to the list, in the
background; the ones already missing are sent with the button. A song Lidarr could not take yet (it was
still setting the artist up, or did not answer) is sent again after a later sync, at most once an hour.

**Prometheus and Grafana.** `/api/v1/metrics` speaks Prometheus' text format: the syncs, whether each one's
last run ended well, the runs that failed, the songs added and removed, the tracks not found, and when each sync and the last backup ran.
The folder [`packaging/grafana`](https://github.com/xlollx/Trackhop/tree/main/packaging/grafana) has a
Grafana dashboard for it, and a Compose file that starts Trackhop, Prometheus and Grafana together with
the dashboard already in place:

```sh
git clone --depth 1 https://github.com/xlollx/Trackhop && cd Trackhop/packaging/grafana
cp .env.example .env     # write two passwords in it (Trackhop's page, Grafana's admin user) and set TZ
docker compose up -d     # Trackhop alone, for now
```

Make a token in **Tools › API**, with *Read only* chosen (the dashboard changes nothing, so its token does
not need to), and save it as the file `secrets/trackhop-token` (in an editor, so that it stays out of your
shell history). Then let only Prometheus' user read it (on Linux), and start the rest:

```sh
sudo chown 65534 secrets/trackhop-token && sudo chmod 400 secrets/trackhop-token
docker compose --profile monitoring up -d
```

Open `http://127.0.0.1:3000`, sign in as `admin` with the Grafana password from `.env`: the dashboard
*Trackhop sync server* is the first page, and fills as the syncs run. A new token is only a new file:
Prometheus reads it on every scrape. The folder's README also covers adding Prometheus and Grafana to a
Trackhop you already run, and what to do when the *Server* tile says *Down*.

With a Prometheus and a Grafana of your own, scrape the server with the token (*Read only* is enough) in a
file that only Prometheus' user can read, so that it is not in the configuration:

```yaml
scrape_configs:
  - job_name: trackhop
    metrics_path: /api/v1/metrics
    authorization:
      credentials_file: /etc/prometheus/trackhop-token
    static_configs:
      - targets: ["trackhop:8080"]
```

and in Grafana choose *Dashboards › New › Import*, upload `dashboards/trackhop-dashboard.json` from that
folder and pick your Prometheus.

**Statistics without Grafana.** Tools › Statistics charts your runs over time (ended well or
failed), the tracks added and removed, the share not found, the syncs that fail most and the last
backup. It reads the run history Trackhop keeps for this: `run-history.json` in the data folder
(each person's own on a shared server), a year at most, never sent anywhere. A run's numbers there
are the metrics' own: `added`, `removed`, `notFound` and `sourceTracks` are what
`trackhop_sync_last_added`, `_last_removed`, `_last_not_found` and `_source_tracks` give after it.
After a run with nothing to do, or one that failed before reading its source, those last two read 0,
while the page's "not found now" keeps each sync's latest run that did read it. The same numbers: `GET /api/v1/statistics`, `trackhop statistics`, or the MCP tool `get_sync_statistics`.

**Playlists and tracks.** A Home Assistant button that adds the song playing in the kitchen to a
playlist, or a script that collects the songs a radio played:

```sh
curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"tracks": ["Daft Punk - Digital Love", {"link": "https://open.spotify.com/track/2VEZx7NWsZ1D0eJ4uv5Fym"}]}' \
  http://127.0.0.1:8080/api/v1/services/ytm/playlists/PLxxxxxxxx/tracks
```

`GET /api/v1/convert?track=Daft%20Punk%20-%20Digital%20Love&to=tidal` finds a track on another
service as a sync would, with how sure the match is.

**Scripts.** Push a playlist file and sync it, save the set-up every night, bring it back elsewhere:

```sh
curl -X POST -H "Authorization: Bearer $TOKEN" --data-binary @mix.m3u http://127.0.0.1:8080/api/v1/files/mix.m3u
curl -H "Authorization: Bearer $TOKEN" -o trackhop-$(date +%F).trackhop http://127.0.0.1:8080/api/v1/config
curl -X POST -H "Authorization: Bearer $TOKEN" --data-binary @trackhop.trackhop "http://127.0.0.1:8080/api/v1/config?dryRun=true"
```

## Coordinate with my server

The same sync on a phone and on this server would add what is missing twice when both run at
once. In the app, **Settings › Advanced › Coordinate with my server** takes this server's address
(`http://192.168.1.10:8080`, or the address of your reverse proxy) and an API token made in
**Tools › API**. Then, before a run writes to a playlist, the phone reserves it here for ten minutes
and renews the reservation every few minutes while it runs; the reservation is given back at the end,
and ends by itself if the phone dies on the way.

If the server has two addresses, one on your home network and one from outside (a domain or a
tunnel), fill in **Address away from home** too: the phone uses the home one on Wi-Fi and the
away one on mobile data, and tries the other if one does not answer. It works the same for the
reservations, the syncs you hand over to this server, **Tools › My server** and the review. With
only one address everything works as before. The row in Settings shows which one answered last.

- The playlist is reserved by the other side (this server is writing there, or the phone is): the run
  is skipped, with the note "Running on Pixel 8: skipped" (or "Running on Trackhop server: skipped" on
  the phone). No error and no notification; the next scheduled run tries again.
- The server cannot be reached, or refuses the token: the phone syncs as without the option and its
  log says so. Syncs never wait for the server.
- A two-way pair reserves both playlists. File playlists are each device's own and are not reserved.
- On a shared server, each person's reservations are their own, like their syncs.

### Hand a sync over to the server

With the address and token set, a sync's menu in the app has **Hand over to the server**. One tap
makes the same sync here (`POST /api/v1/syncs`), with this server's own accounts: the app first asks
which services are connected here (`GET /api/v1/services`) and, when one is missing, says which to
connect on this page. The app never sends its own accounts or tokens, only the two services, the
playlists' ids, the timing and the changes mode. A sync this server already has (the same two
playlists) is not made twice. From then on this server runs it on its schedule;
the phone keeps the card, marked **On server**, and no longer runs it. The card's run button starts
it here (`POST /api/v1/syncs/{sync}/run`), and the card shows this server's last run, with a button
to review what it left. **Bring back to this phone** in the same menu deletes the sync here (the
playlists stay as they are) and turns it on again on the phone.

A two-way pair goes as one request (`POST /api/v1/syncs` with `twoWay`, and `twoWayRemovals` when the
pair follows removals): the server makes both halves, and both of the phone's cards are marked. A
[multi sync](#multi-syncs) goes whole, as one request (`POST /api/v1/multi`): the same playlists, each
doing what it did, with this server's accounts for each of its services; every sync of it on the phone is
marked and no longer runs there. Its own list of songs does not travel: this server fills its own
from the source and the two-way targets at the first run, as after a configuration file. **Bring back
to this phone** deletes it here (`DELETE /api/v1/multi/{multi}`; the playlists stay as they are) and
turns it on again on the phone. Radio syncs, Shazam syncs and syncs of File playlists stay on the phone, and so
does a sync that takes your own files (*Your own files too*) while this server is older than 2.6.0:
it would take those songs off, so the app asks (`GET /api/v1/status`) and says to update it first. Deleting a handed-over card on the phone leaves the sync here: delete it on this page.

### Review choices on both sides

For a sync handed over, and for a sync that is the same on both (the same two playlists) once you
tap **Share review choices** beside it in Tools › My server, the review's choices travel both ways: tracks ignored, a track picked by hand, a match kept. Each side
keeps when each choice was made, and for each track the newest choice wins on both
(`POST /api/v1/syncs/{sync}/decisions`). The app exchanges them when it hands a sync over, brings it
back, or reads this server's syncs (Tools › My server). A clock ahead of the server's counts as the
server's time.

### The server from the phone

**Tools › My server** in the app lists this server's syncs with how each stands, its last run and
its timing; a button runs one now, and the review button opens its last run's review: ignore a track not
found, or keep a match. Picking another track is done on this page. Nothing else on the server is
changed from the phone.

If the server cannot be reached, the app says so and changes nothing.

Trackhop Desktop answers only the computer it runs on, so a phone can coordinate with a Docker
server; Desktop's own syncs still respect reservations made through its API by scripts on that
computer. Any tool can use the same calls ([Locks](#api)): reserve, renew while writing, give back.

### Shared playlists on this server

With the address and token set, the app offers one more way for a [shared playlist](shared-playlists)'s
members to meet: **My Trackhop server**. This server's own page (*Tools › Shared playlists*) offers it too. Creating the group makes a mailbox for it here
(`POST /api/v1/groups`) and a key for that group alone, which goes in the invite. Members join with
the invite only: they need no account here, and the key opens nothing else (no syncs, settings,
services or other groups). Each member's Trackhop sends its signed changes and reads the others'
(`/api/v1/groups/{group}/items`).

- This server keeps what the group writes in `<data>/groups/<group>`: track names, artists and
  ISRCs, each member's name and service, the curators' list, who made each change and when. It does not
  need to be trusted with who may write: each member checks the signatures and the curators' list,
  as with a shared folder. It only takes items that are signed by whoever they name, each once.
- Nothing is removed by age. A mailbox stays under 100,000 items and 16 MB, and all of them
  together under 256 MB: when one gets there, it keeps what the members would count (each track's
  latest action per curator, the newest curators' list and member cards) and drops the rest. Calls
  are limited to 30 writes and 120 reads a minute per group, 4 MB per call, 20,000 new items a
  minute.
- **A new key** (`POST /api/v1/groups/{group}/key`) ends the old one at once: members then need a
  new invite. Deleting the mailbox (`DELETE /api/v1/groups/{group}`) ends the group here. Turning
  the API off in Tools › API closes the mailboxes too, until a token is made again.
- Trackhop Desktop answers only its own computer: for a group, use a Docker server the members can
  reach. On a shared server, a mailbox belongs to the person whose token made it.

## Not there yet

- No `arm/v7` image: a 32-bit Raspberry Pi or an older NAS needs a 64-bit system (`arm64`) or `amd64`.
- Spotify without a key (the web connector) does not work on the server since 11/2026 without
  [Trackhop's browser](#sign-in-with-the-browser): Spotify refuses it there, and the page says so. It
  stays experimental.

The playlist poster is on the page (**Tools › Playlist poster**), and the compatibility of two playlists too (**Tools › Compatibility**), without the app's picture card to share.

[Back to the guide](./)
