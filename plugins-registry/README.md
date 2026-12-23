# Trackhop plugins

The list of plugins Trackhop offers in Settings › Web plugins and on
[trackhop.org/plugins](https://trackhop.org/plugins). One file per plugin in `plugins/`, added and
changed by pull request. Trackhop reads only the signed files this repository publishes, never this
folder directly.

> This folder is the skeleton of the repository `xlollx/trackhop-plugins`, kept in the Trackhop
> repository until that repository exists. Copy it as the root of the new repository (its
> `.github/workflows` then become the repository's workflows). The entry in `plugins/` is an
> example: the demo plugin's address is a placeholder until the demo is deployed.

## What a plugin is

An https address that answers a small HTTP+JSON contract (below). Data only: Trackhop never downloads or
runs a plugin's code. Works on Android, Desktop and Docker.

## Adding or changing a plugin

1. Write `plugins/<id>.json` (the id is reverse-DNS of a domain you control: `org.example.radio`).
   The format is `schema/manifest.schema.json`; `tests/fixtures/valid/` has complete examples.
2. Check it: `pip install "jsonschema>=4.18"`, then `python3 tools/validate.py`.
   For a plugin with a fixed address, `python3 tools/conformance.py <base address>` calls it the
   way Trackhop does.
3. Open a pull request. Every change of an existing plugin needs a higher `version`.

What the checks refuse, besides the schema: an address that is not https or not a public domain (no
IP address, no home-network name, no port, no user, no query), a link pattern wider than one site, a
key written twice in one object, comments, a manifest over 64 KB. `official: false` needs a `notice`
(shown before the user allows the plugin); `play: true` needs an official plugin. Ids under
`org.trackhop.` are reserved for Trackhop itself, and so is the word "Trackhop" in a plugin's name or
author. Texts cannot hold characters that do not show or that turn the reading direction (zero-width
ones, line separators, tag characters).

**Changes only the owner of this repository merges.** `tools/check_changes.py` prints them, old → new, and
fails the pull request of anybody else: another address, another way to send the key, `official`, more link patterns, and anything
in `off.json`. In Trackhop the same changes wait for each user, who sees the old and the new value; a key
is deleted when the server changes.

### Rules for what may be listed

- An official plugin uses only a service's official, documented interface or public data.
- Anything else is `official: false` with a plain `notice` of what it does and what can go wrong.
- `play: true` marks a plugin the Google Play and AppGallery versions of Trackhop may offer. Only
  official plugins can have it, and the maintainer decides on each.
- No plugin may ask for a password: a key the user pastes (`auth.type: key`) is sent only to the
  plugin's own address.

## What is published

The `publish` workflow runs on every push to `main`, and once a week by itself, and publishes on GitHub Pages:

| File | Content | Read by |
|---|---|---|
| `index.json` | every plugin | Trackhop from GitHub, F-Droid, Desktop, Docker |
| `index-play.json` | official plugins with `play: true` only | Trackhop from Google Play, AppGallery, the Microsoft Store |
| `<file>.sig` | Ed25519 signature of each file (base64) | |

Trackhop checks each signature against the public key built into the app, keeps the last good copy,
refreshes it once a day, works offline from the copy, and refuses a file older than the one it has. Each
file says which list it is (`channel`: `full` or `play`), so that one can never be served in place of the
other, and when it was written (`generated`). After 30 days without a new one Trackhop says that the list
is old: that is what the weekly run is for. GitHub stops scheduled workflows in a repository that has had
no commit for 60 days: it sends a mail, and one button in the Actions tab starts them again.
A plugin taken out of `plugins/` stops in every Trackhop at its next daily look.

`off.json` is for plugins built into Trackhop: `["org.trackhop.<name>"]` switches one off. That is all the list
can do to them: their address and manifest are the ones inside the app.
The formats (`"index": 1`, `"manifest": 1`) only ever grow by new optional fields; a new
format number is skipped by older apps.

`python3 tools/build_index.py --out dist` builds the two files locally (without signatures).

## Signing key (once, by the maintainer)

```sh
openssl genpkey -algorithm ed25519 -out registry-key.pem       # keep it offline
openssl pkey -in registry-key.pem -pubout -outform DER | tail -c 32 | base64
```

- The second line prints the public key: it goes into `PluginRegistry.KEYS` in the Trackhop app
  (`android/core/.../plugins/PluginRegistry.kt`). Until it is there, and
  `PluginsSwitch.ON` is set, Trackhop shows nothing about plugins.
- The content of `registry-key.pem` goes into the repository secret `REGISTRY_SIGNING_KEY`.
- To change key: add the new public key to `KEYS` next to the old one, release, wait for the old
  versions to fade, then sign with the new key and remove the old one.

## The plugin contract (API 1)

All paths are under the plugin's base address. Answers are JSON objects (at most 2 MB each).

| Capability | Request | Answer |
|---|---|---|
| (always) | `GET manifest.json` | the manifest |
| playlists | `GET playlists.json` | `{"playlists": [Playlist]}` |
| playlists | `GET playlist/<id>.json` | `{"playlist": Playlist, "tracks": [Track], "next": "<path under base>"}` (`next` only when there is more) |
| links | `POST resolve` `{"url"}` | `{"playlist": Playlist, "tracks": [Track]}` or `{"track": Track}` |
| search | `POST search` `{"title", "artists", "album", "durationMs", "isrc", "limit"}` | `{"tracks": [Track]}` |
| write | `POST create` `{"name", "description"}` | `{"playlist": Playlist}` |
| write | `POST add`, `POST remove` `{"playlist", "tracks": [id]}` | `{}` |

- Playlist: `{"id", "name", "description"?, "count"?, "owned"?, "url"?}`
- Track: `{"id", "title", "artists": [..], "album"?, "durationMs"?, "isrc"?, "explicit"?, "url"?}`
- A playlist is read whole or not at all: a track without an id or a title, a page that repeats or a
  limit passed is an error of the whole read, never a shorter list (a sync that mirrors removals would
  take what is missing for removed). At most 150,000 values in one answer: use `next` for more.
- Errors: an HTTP error status, optionally with `{"error": {"code": "...", "message": "..."}}`.
- No redirects (Trackhop does not follow them), no cookies. A plugin with `auth.type: key` receives the
  key in the header it declares.
- The GET part works on static hosting: a plugin can be a folder of JSON files on GitHub Pages.

`examples/demo-source/` is a complete plugin in one Python file (standard library only).
