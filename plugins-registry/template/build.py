#!/usr/bin/env python3
"""Makes the plugin's site from plugin.json and playlists/: python3 build.py

playlists/<id>.txt   first line: the playlist's name; the rest: its description
playlists/<id>.csv   title,artists,album,seconds,isrc   (several artists: separated by ";")

Your songs come from somewhere else, a web page of yours or an open interface? Change `playlists()`: it gives
the same tuples, and may ask anybody it likes. When something is wrong let it fail: the site stays as it was,
and an empty playlist would make people's syncs remove songs.
"""
import csv
import hashlib
import json
import pathlib
import shutil
import sys

HERE = pathlib.Path(__file__).parent


def playlists():
    """(id, name, description, [track]) of each playlist."""
    for about in sorted((HERE / 'playlists').glob('*.txt')):
        name, _, description = about.read_text('utf-8').strip().partition('\n')
        with open(about.with_suffix('.csv'), encoding='utf-8-sig', newline='') as f:
            yield about.stem, name, ' '.join(description.split()), [track(row) for row in csv.DictReader(f)]


def track(row):
    title, artists = row['title'].strip(), [a.strip() for a in row['artists'].split(';') if a.strip()]
    # The same song keeps the same id, wherever it stands in the list.
    t = {'id': hashlib.sha256('\n'.join([title, *artists]).encode()).hexdigest()[:16], 'title': title, 'artists': artists}
    if row.get('album'):
        t['album'] = row['album'].strip()
    if row.get('seconds'):
        t['durationMs'] = int(float(row['seconds']) * 1000)
    if row.get('isrc'):
        t['isrc'] = row['isrc'].replace('-', '').strip().upper()
    return t


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=1) + '\n', 'utf-8')


def main():
    site, files, listed = HERE / 'site', {}, []
    for pid, name, description, tracks in playlists():
        if not name or not tracks or not all(t['title'] and t['artists'] for t in tracks):
            sys.exit('%s: it needs a name, and songs with a title and an artist each' % pid)
        if len({t['id'] for t in tracks}) < len(tracks):
            sys.exit('%s: the same song twice' % pid)
        p = {'id': pid, 'name': name, 'description': description, 'count': len(tracks)}
        files['playlist/%s.json' % pid] = {'playlist': p, 'tracks': tracks}
        listed.append(p)
    if not listed:
        sys.exit('No playlist in playlists/')
    files['playlists.json'] = {'playlists': listed}
    files['manifest.json'] = json.loads((HERE / 'plugin.json').read_text('utf-8'))
    # Everything is good: only now the old site goes.
    shutil.rmtree(site, ignore_errors=True)
    for path, value in files.items():
        write(site / path, value)
    print('Playlists in %s: %d' % (site, len(listed)))


if __name__ == '__main__':
    main()
