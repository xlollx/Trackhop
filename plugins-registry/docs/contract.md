# The contract (API 1)

What Trackhop asks a plugin, and what the plugin answers. All paths are under the plugin's base address (`web.base` in its
[manifest](manifest.md)). Answers are JSON objects in UTF-8.

| Capability | Request | Answer |
|---|---|---|
| (always) | `GET manifest.json` | the manifest; its `id` is the listed one |
| `playlists` | `GET playlists.json` | `{"playlists": [Playlist]}` |
| `playlists` | `GET playlist/<id>.json` | `{"playlist": Playlist, "tracks": [Track], "next": "<path under base>"}`, with `next` only when there is more |
| `links` | `POST resolve` `{"url"}` | `{"playlist": Playlist, "tracks": [Track]}` or `{"track": Track}` |
| `search` | `POST search` `{"title", "artists", "album", "durationMs", "isrc", "limit"}` | `{"tracks": [Track]}` |
| `write` | `POST create` `{"name", "description"}` | `{"playlist": Playlist}` |
| `write` | `POST add`, `POST remove` `{"playlist", "tracks": [id]}` | `{}` |

The `GET` part works on static hosting: a plugin can be a folder of JSON files on GitHub Pages. Today Trackhop uses
`playlists` and `links`; a plugin with `search` or `write` is not listed until it uses them too.

## Playlist

| Field | | |
|---|---|---|
| `id` | needed | At most 200 characters, without `/` and `\`. It never changes: syncs keep it. |
| `name` | needed | At most 200 characters |
| `description` | | At most 1000 characters |
| `count` | | Number of songs |
| `owned` | | `true` when it belongs to the person whose key it is |
| `url` | | A page about it |

## Track

| Field | | |
|---|---|---|
| `id` | needed | At most 200 characters. The same song keeps the same id. |
| `title` | needed | At most 300 characters. As on the record: no "(official video)". |
| `artists` | needed | A list of names, the main one first |
| `album` | | |
| `durationMs` | | Whole milliseconds |
| `isrc` | | 12 characters, no dashes |
| `explicit` | | `true` or `false` |
| `url` | | |

Trackhop finds each song on the user's service by title, artists, album, length and ISRC. The more of them you give, the
fewer songs end up "to review". Leave out a field you do not know, never guess it. Fields that are not in these
tables are ignored.

## Rules

- **Whole or not at all.** A track without an id or a title, a page that comes twice or a limit passed is an error of the
  whole playlist, never a shorter one: a sync that also removes would take the missing songs for removed ones.
- **When something is wrong, answer an error**: a 4xx or 5xx status, optionally with
  `{"error": {"code": "...", "message": "..."}}`. The message may be shown to the user.
- **Limits:** 2 MB, 5,000 items and 32 levels in an answer; 200 pages and 20,000 songs in a playlist; 10 seconds to connect and 30 for an answer.
- **Strict JSON:** no comments, no trailing commas, no key twice in one object.
- **No redirects, no cookies.** Trackhop follows none and keeps none. `http://` works only for a self-hosted plugin on
  the user's home network.
- **At most 4 calls at once**; after 5 failures in a row Trackhop leaves the plugin alone for 5 minutes.
- Addresses in an answer are never opened by Trackhop.
- A plugin with `auth.type: key` gets the key in the header it declares, and nothing else about the user. The user agent is
  `Trackhop (plugin API 1)`, the same for everybody.

`python3 tools/conformance.py <base address>` checks most of this. The contract only grows by new optional
fields.
