---
title: "Write a Trackhop plugin: three JSON files on a free web site"
description: "How a Trackhop web plugin works and how to make one: the manifest, the playlists, the songs, a small server in Python for links, how to check it, put it on GitHub Pages for free and get it listed."
bridge: false
---

# Write a plugin

A plugin gives Trackhop playlists from a place it does not know: a radio, a magazine's best songs of the year, your own
picks. Making one is less than it sounds: **it is a few files on a web site**, there is no app to build, and it costs nothing.

Do you only want to add and use them? That is in [Web plugins](web-plugins).

## How it works

1. A person adds your plugin, from the list or by its address.
2. Trackhop reads `manifest.json` there: who you are and what the plugin does. The person sees it and allows it, or not.
3. Trackhop asks for your playlists, and for the songs of the one that is chosen.
4. Trackhop looks for each song on the person's service, by title, artists, album, length and ISRC, and writes it there.

Your plugin only answers. **Trackhop never runs its code**, it never gets an account or a list of the person's, and it
cannot touch their playlists. That is why a folder of files is enough.

## The smallest plugin

Three files. Put your own GitHub name in place of `yourname`.

**`manifest.json`** says who it is:

```json
{
  "manifest": 1,
  "id": "io.github.yourname.myplugin",
  "kind": "web",
  "name": "Summer picks",
  "version": "1.0.0",
  "description": "My songs for the summer, new every June.",
  "author": "Your name",
  "license": "0BSD",
  "source": "https://github.com/yourname/myplugin",
  "official": true,
  "minAppVersion": { "android": "2.6.0", "desktop": "2.6.0", "docker": "2.6.0" },
  "capabilities": { "playlists": true },
  "auth": { "type": "none" },
  "web": { "base": "https://yourname.github.io/myplugin" }
}
```

**`playlists.json`** lists the playlists:

```json
{ "playlists": [ { "id": "summer", "name": "Summer", "count": 2 } ] }
```

**`playlist/summer.json`** has the songs of that one:

```json
{
  "playlist": { "id": "summer", "name": "Summer", "count": 2 },
  "tracks": [
    { "id": "s1", "title": "Crazy Blues", "artists": ["Mamie Smith"], "durationMs": 201000 },
    { "id": "s2", "title": "Say Say Say", "artists": ["Paul McCartney", "Michael Jackson"], "album": "Pipes of Peace" }
  ]
}
```

A song needs an `id`, a `title` and its `artists`. The `album`, the length (`durationMs`) and the `isrc` are optional, but with them
Trackhop finds the right recording more often. Leave out what you do not know, and write titles as on the record.

## Make yours from the template

You do not have to write the JSON by hand. The [template](https://github.com/xlollx/trackhop-plugins/tree/main/template) is a complete
plugin: you write the songs in a spreadsheet, it makes the files. You need Python 3.10 or newer and a GitHub account.

1. [Download the repository](https://github.com/xlollx/trackhop-plugins/archive/refs/heads/main.zip) and copy its folder `template`.
2. In `playlists/`, each playlist is a `.txt` with its name and a `.csv` with its songs (`title,artists,album,seconds,isrc`).
3. In `plugin.json`, write your name, the id and the address.
4. Run `python3 build.py`: the plugin is in the folder `site`.
5. Put the folder in a **public** repository on GitHub, choose *Settings → Pages → Source: GitHub Actions*, then *Actions → Site → Run workflow*.

Each step, with the commands: [the full guide](https://github.com/xlollx/trackhop-plugins/blob/main/docs/write-a-plugin.md).

## Try it

From the repository you downloaded, this calls your plugin the way Trackhop does and says what is wrong:

```sh
python3 tools/conformance.py https://yourname.github.io/myplugin
```

Then add it to your own Trackhop: *Tools › Web plugins › Add by address*, and paste `https://yourname.github.io/myplugin`.
It works at once, also when it is not in the list, and you can give that address to your friends.

## Songs that change by themselves

Let a program write the files, every day or every week: in the template, change `playlists()` in `build.py` and turn on the
`schedule` of `.github/workflows/site.yml`. GitHub runs it for free. For instance, songs from a public JSON file:

```python
import json, urllib.request

def playlists():
    with urllib.request.urlopen('https://example.org/chart.json', timeout=30) as r:
        songs = json.load(r)
    if len(songs) < 50:
        raise SystemExit('Only %d songs: the site stays as it was' % len(songs))
    yield 'chart', 'This week', 'The fifty most played', [
        {'id': s['id'], 'title': s['title'], 'artists': s['artists']} for s in songs]
```

- **Fail rather than give less.** A sync can remove the songs that are no longer in your playlist. If the source is down or answers
  with half of them, stop with an error, as above.
- **The same song keeps the same id**, wherever it is in the list.
- **The source must allow it.** Open data and documented interfaces often do; copying a web page mostly does not.

## A plugin that reads links

With `"links": true` your plugin opens the links people paste. It needs a small server, because it answers a question: Trackhop
sends `POST resolve` with `{"url": "…"}`, and you answer with a playlist and its songs, or with one song. In the manifest
you say which links are yours:

```json
"capabilities": { "playlists": true, "links": true },
"urlPatterns": ["https://example.org/show/*"]
```

Any language will do. A complete server in one Python file, with playlists, links and a key, is
[the demo plugin](https://github.com/xlollx/trackhop-plugins/blob/main/examples/demo-source/server.py).

## What Trackhop asks, in short

| It asks | You answer |
|---|---|
| `GET manifest.json` | the manifest |
| `GET playlists.json` | `{"playlists": […]}` |
| `GET playlist/<id>.json` | `{"playlist": …, "tracks": […]}`, and `"next"` when there is another page |
| `POST resolve` with a link | `{"playlist": …, "tracks": […]}` or `{"track": …}` |

- An address in `https`, without redirects. Strict JSON: no comments, no trailing commas.
- At most 2 MB and 5,000 songs in an answer, 20,000 songs in a playlist.
- When something is wrong, answer with an HTTP error (4xx or 5xx), never with an empty list.
- A plugin that needs an account takes a key the person pastes, never a password.

All the fields and limits: [the contract](https://github.com/xlollx/trackhop-plugins/blob/main/docs/contract.md) and
[the manifest](https://github.com/xlollx/trackhop-plugins/blob/main/docs/manifest.md).

## Get it in the list

Listed plugins are shown to everyone in *Tools › Web plugins*. Open a pull request on
[trackhop-plugins](https://github.com/xlollx/trackhop-plugins) with your manifest as `plugins/<id>.json`:
[what is asked](https://github.com/xlollx/trackhop-plugins/blob/main/CONTRIBUTING.md). In short: open source, songs that you may
publish, no data about people, and a way to reach you. The plugin stays yours, and new playlists or songs need no other request.

## When something does not work

| What you see | What it is |
|---|---|
| `HTTP 404` for `manifest.json` | The site is not there yet, or the address has a typing mistake: capital letters count |
| `redirected to …` | Often `http` for `https`, or a `/` at the end: write the last address |
| `not strict JSON` | A comma too many, a comment, or an error page instead of the file |

Stuck? [Ask in the Discussions](https://github.com/xlollx/Trackhop/discussions/categories/q-a).
