# Trackhop server (beta)

Trackhop keeps your playlists in sync between music services: Spotify, YouTube, TIDAL, Navidrome
and other Subsonic servers, Jellyfin, Plex, with Last.fm, ListenBrainz, SoundCloud links and
playlist files as sources. This image is its sync engine behind a small web page, for a home
server, a NAS or a VPS: scheduled syncs run there whether or not your phone is on.

**Beta:** it works for everyday use, but pages and settings can still change between releases.

## Run it

```sh
docker run -d --name trackhop \
  -p 8080:8080 \
  -v trackhop-data:/data \
  -e SONGPORT_URL=http://127.0.0.1:8080 \
  -e SONGPORT_PASSWORD=choose-one \
  xlollx/trackhop:latest
```

Then open `http://127.0.0.1:8080` (any user name, the password you chose). Everything is kept in
the `/data` volume. The image runs on `amd64` and `arm64`.

For the whole household, add `-e SONGPORT_MULTIUSER=true`: you sign in as `admin` (or `SONGPORT_USER`) with the password,
invite the others from **Users** with a link, and each person has their own services and syncs
([how](https://trackhop.org/guide/docker#several-people-on-one-server)).

## Keep the "missing on my server" list in a folder

Trackhop can write the list of songs your own server lacks to a folder, after every sync, for Lidarr or an
importer (**Tools › Missing on my server › Also save to a folder**). Mount a volume for it and write its
path in that field:

```yaml
services:
  trackhop:
    volumes:
      - trackhop-data:/data
      - /srv/music-lists:/lists   # then enter /lists in Trackhop
```

With `docker run`, add `-v /srv/music-lists:/lists`. Files made by Trackhop are `trackhop-missing.*` and
`trackhop-missing-lidarr.json`; any other file in the folder is never overwritten.

## Tags

- `latest`: the newest release.
- `0.5.1` and so on: a given release of Trackhop Desktop & Server
  ([releases](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true)).

The same image is on the GitHub Container Registry as `ghcr.io/xlollx/trackhop`.

## More

- [The Docker guide](https://trackhop.org/guide/docker): Docker Compose, settings,
  services, reverse proxy, API.
- [Source code](https://github.com/xlollx/Trackhop) (AGPL-3.0-only) and
  [issues](https://github.com/xlollx/Trackhop/issues).
