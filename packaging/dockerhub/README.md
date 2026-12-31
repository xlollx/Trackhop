# Trackhop server

Trackhop keeps your playlists and liked songs in sync between music services: Spotify, YouTube
Music, TIDAL, Deezer, SoundCloud and more, your own Navidrome or other Subsonic server, Jellyfin,
Emby, Plex or Kodi, with Last.fm, ListenBrainz, charts, radio and playlist files as sources
([every service](https://trackhop.org/services)). This image is its sync engine behind a web page,
for a home server, a NAS or a VPS: scheduled syncs run there whether or not your phone is on.

![Trackhop's web page: the syncs, each with its services, schedule and last run](https://trackhop.org/assets/readme/desktop-syncs.webp)

Free and open source, no ads, no account with us.

## Run it

```sh
docker run -d --name trackhop \
  -p 8080:8080 \
  -v trackhop-data:/data \
  -e SONGPORT_URL=http://127.0.0.1:8080 \
  -e SONGPORT_PASSWORD=choose-one \
  -e TZ=Europe/Rome \
  xlollx/trackhop:latest
```

Then open `http://127.0.0.1:8080` (any user name, the password you chose). Everything is kept in
the `/data` volume. `TZ` is your time zone, so a sync set for 07:30 runs at 07:30 where you are.
The image runs on `amd64` and `arm64`.

With Docker Compose:

```yaml
services:
  trackhop:
    image: xlollx/trackhop:latest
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
```

For the whole household, add `SONGPORT_MULTIUSER=true`: you sign in as `admin` (or `SONGPORT_USER`)
with the password, invite the others from **Users** with a link, and each person has their own
services and syncs ([how](https://trackhop.org/guide/docker#several-people-on-one-server)).

## Update

The page says when a new version is out (**Settings › Updates**). Pull the image and start the
container again (`docker compose pull && docker compose up -d`); everything stays in the volume.
Trackhop never gets the Docker socket: to have new versions installed at night, or with one click from
that page, run the small updater beside it
([how](https://trackhop.org/guide/docker#update-automatically)).

## Keep the "missing on my server" list in a folder

Trackhop can write the list of songs your own server lacks to a folder, after every sync, for Lidarr or an
importer (**Tools › Missing on my server › Also save to a folder**). Mount a volume for it and write its
path in that field:

```yaml
services:
  trackhop:
    volumes:
      - ./trackhop-data:/data
      - /srv/music-lists:/lists   # then enter /lists in Trackhop
```

With `docker run`, add `-v /srv/music-lists:/lists`. Files made by Trackhop are `trackhop-missing.*` and
`trackhop-missing-lidarr.json`; any other file in the folder is never overwritten.

## Tags

- `latest`: the newest release.
- `2.3.12` and so on: a given release of Trackhop Desktop & Server, which never changes
  ([releases](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true)).
- `browser`: the same Trackhop with a browser beside it, to sign in to the web players inside its page
  instead of copying cookies ([how](https://trackhop.org/guide/docker#sign-in-with-the-browser)). Much
  larger, and made again every week with the browser's security updates.

The same image is on the GitHub Container Registry as `ghcr.io/xlollx/trackhop`.

## More

- [trackhop.org](https://trackhop.org): the Android app and Desktop (Windows, macOS, Linux) too.
- [The Docker guide](https://trackhop.org/guide/docker): settings, services, reverse proxy,
  notifications, API.
- [Source code](https://github.com/xlollx/Trackhop) (AGPL-3.0-only) and
  [issues](https://github.com/xlollx/Trackhop/issues).
