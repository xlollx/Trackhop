# Web plugins for Trackhop (format 1)

A **web plugin** adds a read-only source to Trackhop: playlists people can sync from, and song
search. It is data, not code: a manifest listed in the Trackhop plugin registry, and a few HTTPS
endpoints on your own server that answer JSON. Trackhop (Android, Desktop, Docker) reads them; it
never runs anything of yours.

## Getting listed

Plugins are listed only through the registry, `xlollx/trackhop-plugins`: open a pull request that
adds `plugins/<id>.json`, your manifest. Its CI checks the manifest against
[`manifest.schema.json`](manifest.schema.json), and the registry then publishes `index.json`
([`index.schema.json`](index.schema.json)) with its signature, `index.json.sig`. Trackhop uses an
index only when the signature matches the registry's key, so nothing outside it can be installed.
[`index.sample.json`](index.sample.json) is an example (signed with a test key, never trusted by a
real build).

The registry sets `play` (only official APIs or public data: listed in the Google Play build too)
and `official` (Trackhop's own plugins).

## The manifest

| Field | |
|---|---|
| `manifestVersion` | `1` |
| `id` | Reverse-DNS, lower case, forever: `org.example.charts` |
| `name`, `version` (x.y.z), `author`, `homepage` (https), `license` (SPDX), `description` | Shown in the catalogue |
| `type` | `web` (this page) or `app` (a separate Android app; `packageName` and `signature.apkCertSha256`) |
| `capabilities` | `catalog`, `playlists.read`, `search` |
| `endpoint` | The base address of your endpoints, https, on one of `hosts` |
| `hosts` | The only hosts Trackhop will contact for your plugin (1 to 10, DNS names) |
| `permissions` | `tracks.metadata`: needed by `search`, and shown to the user |
| `minTrackhop` | The oldest Trackhop version that can use it |

## The endpoints

All `GET`, relative to `endpoint`, answering `application/json`:

| Capability | Request | Answer |
|---|---|---|
| `catalog` | `/catalog` | `{"playlists": [{"id", "name", "trackCount"?, "description"?}]}` (no covers in format 1) |
| `playlists.read` | `/playlists/{id}` | `{"id", "name", "trackCount"?, "description"?}` |
| `playlists.read` | `/playlists/{id}/tracks?offset=N` | `{"tracks": [{"id", "title", "artists": [], "album"?, "durationMs"?, "isrc"?}], "next": N2 or null}` |
| `search` | `/search?title=&artists=&album=&durationMs=&isrc=` | `{"tracks": [...]}`, at most 20 are read |

## What Trackhop does, and does not, send

- Requests go only to your declared `hosts`, over HTTPS, to public addresses. A redirect is not
  followed: answer where you were asked.
- No cookies, no sign-in, no token or key of any service, ever. The headers are `Accept` and
  `User-Agent` (`Trackhop/<version>`).
- `search` sends the title, artists, album, duration and ISRC of the song being looked up, and
  nothing else of it.
- Limits: 30 seconds and 2 MB an answer, 10 000 tracks and 200 pages a playlist, one playlist read
  at a time, two searches at a time.

An update of your manifest that adds hosts or permissions turns your plugin off for its users until
they turn it on again.
