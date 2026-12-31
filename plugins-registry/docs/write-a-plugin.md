# Write a plugin

In half an hour, from nothing to playlists that Trackhop can read. You need a GitHub account, and Python 3.10 or newer on your
computer. You do not need to know how to program for the first four steps, and nothing here costs money.

A plugin is **a few files on the web**: one that says who it is, one with its playlists, one for each playlist.

## 1. Copy the template (5 minutes)

[Download this repository](https://github.com/xlollx/trackhop-plugins/archive/refs/heads/main.zip) and take the folder
`template` out of it: a complete plugin with one playlist. Give it the name you want, `myplugin` here. In a
terminal, in that folder:

```sh
python3 build.py
```

It says `Playlists in …/site: 1`. (On Windows the command is `py build.py`.)

## 2. Put your songs in (10 minutes)

Each playlist is two files in `playlists/`, with the same name. The name is the playlist's id: small letters, digits and dashes, and it
never changes afterwards.

- `summer.txt`: the playlist's name on the first line, a description below it.
- `summer.csv`: the songs. Write it in a text editor, or in a spreadsheet and save it as CSV with commas:

  ```csv
  title,artists,album,seconds,isrc
  Crazy Blues,Mamie Smith,,201,
  Say Say Say,Paul McCartney;Michael Jackson,Pipes of Peace,235,
  ```

Only the title and the artist are needed. The others help Trackhop find the right recording. Leave out what you do
not know. Write titles as on the record, without "(official video)".

Delete the example, `early-jazz.txt` and `early-jazz.csv`, and run `python3 build.py` again.

## 3. Say who it is (5 minutes)

In `plugin.json`, with your GitHub name in small letters in place of `yourname`:

- `id`: `io.github.yourname.myplugin`. It never changes.
- `web.base`: `https://yourname.github.io/myplugin`, with no `/` at the end.
- `source`: `https://github.com/yourname/myplugin`.
- `name`, `description`, `author`: what people read, in English. The word "Trackhop" is not for these.
- `official`: `true` when the songs are your own choice, public data, or come from a service's official interface used as
  its terms allow. Otherwise `false`, with a `notice`: [what can be listed](../CONTRIBUTING.md#what-can-be-listed).

Then check it, from the folder of this repository you downloaded in step 1:

```sh
python3 -m venv .venv
. .venv/bin/activate                 # Windows: .venv\Scripts\activate
pip install -r tools/requirements.txt
python3 tools/validate.py ../myplugin/plugin.json
```

Now start your site on your computer, in your plugin's folder, and leave it running:

```sh
python3 build.py
python3 -m http.server 8000 -d site
```

In another terminal, from the downloaded folder, call it the way Trackhop does:

```sh
python3 tools/conformance.py http://localhost:8000
```

`ok` means that Trackhop can read it. Anything else says which file and what is wrong.

## 4. Put it on the web (5 minutes)

1. On GitHub, make a **public** repository called `myplugin`, and put the files of your folder in it, `.github` too
   (it is a hidden folder on some computers).
2. In the repository: *Settings → Pages → Source: GitHub Actions*.
3. *Actions → Site → Run workflow*. When it is green, your plugin is on the web:

   ```sh
   python3 tools/conformance.py https://yourname.github.io/myplugin
   ```

From now on, every change you push is on the web a minute later.

## 5. Get it listed (5 minutes)

Open a pull request here with your `plugin.json` as `plugins/io.github.yourname.myplugin.json`:
[how, and what is asked](../CONTRIBUTING.md#listing-your-plugin). New playlists and songs need nothing more; only a change of
`plugin.json` does, with a higher `version`.

## Songs that change by themselves

Change `playlists()` in `build.py`, so that it asks a source instead of reading the CSV files, and turn on the `schedule` in
`.github/workflows/site.yml`. Three rules:

- **The source must allow it.** Read its terms: open data and documented interfaces often do, a web page mostly
  does not. [Which ones we looked at](sources.md).
- **Fail rather than give less.** A sync can remove songs that are not in your playlist any more. When the source does
  not answer, or answers with half of the songs, let `build.py` stop with an error: the site stays as it was.
- **The same song keeps the same id.**

[wikidata_songs.py](../generators/wikidata_songs.py) is a complete example, and
[static_plugin.py](../generators/static_plugin.py) has the parts you may want to copy.

## With a server

A plugin that reads links, or that needs each user's own key, has to answer requests: any language and any host will do.
[The contract](contract.md) says what is asked, and the [demo plugin](../examples/demo-source/server.py) does all of it in one Python file.

## When something does not work

| What you see | What it is |
|---|---|
| `HTTP 404` for `manifest.json` | The site is not there yet, or `web.base` has a typing mistake. Names of repositories count capital letters. |
| `redirected to …` | The address changed, often `http` for `https` or a final `/`. Trackhop follows no redirect: write the last address. |
| `not strict JSON` | A comma too many, a comment, or the web page of an error instead of the file |
| `the id is …, the registry lists …` | `manifest.json` on your site is not the `plugin.json` you sent: push the new one |
| The Pages workflow is red at "deploy-pages" | *Settings → Pages → Source* is not *GitHub Actions* |

Still stuck? [Ask in Trackhop's Discussions](https://github.com/xlollx/Trackhop/discussions/categories/q-a).
