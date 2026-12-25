# The plugins hosted here

**Songs by year** and **Songs by genre and language** are folders of JSON files on this repository's site. There is no server:
nobody can see who reads which playlist, except GitHub, which serves the files.

## What is in the lists

Up to 100 songs each, at most five of the same artist. The first is the song with a Wikipedia page in the most languages. It is a
measure of how known a song is around the world, not of how good it is or how often it is played, and it has the
habits of Wikipedia: songs of the Eurovision Song Contest, for one, have pages in many languages.

- **Years and decades** go by the first publication Wikidata knows. A year needs 25 songs to have a list.
- **Genres** are the ones Wikidata names, which are not always the ones you would.
- **Languages** hold songs in that language only, from 1950 on. Songs with a political meaning are among them when they are
  well known: nobody picks or judges the songs.

A wrong year or a missing performer is best corrected on [Wikidata](https://www.wikidata.org/): each song's address is in
the files, and the lists follow within a week.

## How they are made

1. Every Tuesday the [Data](../.github/workflows/data.yml) workflow runs the [generators](../generators), each of which asks its
   [source](sources.md) and writes a folder per plugin.
2. A playlist that came out empty, or without more than a quarter of the songs it had, is not taken: **the last good one stays**
   (`Folder.put` in [static_plugin.py](../generators/static_plugin.py)). The same when the source does not answer; the
   run is then red. When the change is wanted, *Run workflow* has a box to take it.
3. The files go to the branch `data`, as one commit that replaces the one before: the repository does not grow.
4. [Publish](../.github/workflows/publish.yml) checks every file with [hosted.py](../tools/hosted.py) and puts them on the site,
   beside the list. One missing or broken playlist stops it: the site stays as it was.

The first time, start Data by hand (*Actions → Data → Run workflow*): until it has run, Publish stops and says so.

## By hand

```sh
python3 generators/wikidata_songs.py --out data      # about ten minutes
python3 tools/hosted.py --data data --out site
python3 -m http.server -d site                       # http://localhost:8000/data/songs-by-year/playlists.json
```

## A new one

A generator uses Python's standard library, `static_plugin.py`, and a source with a line in [sources.md](sources.md) that says what
allows it. It needs a test on recorded answers, one of them with the source down, a step in `data.yml`, and a manifest in `plugins/` with
the address `https://xlollx.github.io/trackhop-plugins/data/<name>`. Only the maintainer's plugins are hosted here; for
yours, start from the [template](write-a-plugin.md).
