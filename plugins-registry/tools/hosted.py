#!/usr/bin/env python3
"""Puts the files of the plugins hosted here into the site, after checking every one of them.

    python3 tools/hosted.py --data data --out dist

A plugin in plugins/ whose address is https://xlollx.github.io/trackhop-plugins/data/<name> has its playlists in
<data>/<name>, made by a generator (docs/hosted-plugins.md). This writes <out>/data/<name>: the plugin's manifest and
the playlists. Exit code 1, and nothing to publish, when a playlist is missing, empty or not as the contract says:
the site as it is stays up.
"""
import argparse
import datetime
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, HERE)

import build_index  # noqa: E402
import conformance  # noqa: E402

PREFIX = conformance.HOSTED + 'data/'
OLD_DAYS = 35


class Files(conformance.Plugin):
    """A plugin read from its folder, not from the web. [taken] are the files read, by path."""

    def __init__(self, folder, manifest):
        super().__init__('')
        self.folder = folder
        self.taken = {'manifest.json': (json.dumps(manifest, ensure_ascii=False, indent=2) + '\n').encode('utf-8')}

    def read(self, path, body):
        if path not in self.taken:
            try:
                # Of a playlist's id only the characters of a file name: '%2F' and the like stay as they are.
                with open(os.path.join(self.folder, *path.split('/')), 'rb') as f:
                    self.taken[path] = f.read(conformance.MAX_ANSWER + 1)
            except OSError:
                self.problem('%s: missing (has the Data workflow run?)' % path)
                return None
        return self.taken[path]

    def check(self, manifest):
        """Every playlist, not just the first; then none may be empty."""
        if self.run(manifest['id']):
            return self.problems
        playlists = self.call('playlists.json')['playlists']
        if not playlists:
            self.problem('playlists.json: no playlist')
        for p in playlists:
            path = 'playlist/%s.json' % p['id']
            answer = self.call(path)
            if answer is None:
                continue
            self.page(path, answer)
            tracks = answer.get('tracks') or []
            if not tracks or len(tracks) != p.get('count') or answer.get('playlist') != p:
                self.problem('%s: empty, or not the playlist that playlists.json names' % path)
        return self.problems

    def age(self, now):
        """Days since the generator last made something new; None when it does not say."""
        try:
            made = datetime.datetime.strptime(self.call('playlists.json')['updated'], '%Y-%m-%dT%H:%M:%SZ')
        except (KeyError, TypeError, ValueError):
            return None
        return (now - made.replace(tzinfo=datetime.timezone.utc)).days


def main(argv, root=ROOT):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--data', required=True, help='what the generators made: a folder per plugin')
    ap.add_argument('--out', required=True, help='the site')
    args = ap.parse_args(argv[1:])
    manifests, bad = build_index.load(os.path.join(root, 'plugins'))
    ready = []
    for m in manifests:
        base = m['web'].get('base', '')
        if not base.startswith(conformance.HOSTED):
            continue
        name = base[len(PREFIX):] if base.startswith(PREFIX) else ''
        if not name.replace('-', '').isalnum():
            bad.append('%s: a plugin hosted here has an address like %s<name>' % (m['id'], PREFIX))
            continue
        files = Files(os.path.join(args.data, name), m)
        bad += ['%s: %s' % (m['id'], p) for p in files.check(m)]
        ready.append((m['id'], name, files))
    if bad:
        print('\n'.join(bad))
        return 1
    for pid, name, files in ready:
        for path, data in files.taken.items():
            to = os.path.join(args.out, 'data', name, *path.split('/'))
            os.makedirs(os.path.dirname(to), exist_ok=True)
            with open(to, 'wb') as f:
                f.write(data)
        days = files.age(datetime.datetime.now(datetime.timezone.utc))
        if days is None or days > OLD_DAYS:
            print('::warning::%s: nothing new for %s days. See the last runs of the Data workflow.' % (pid, days))
    print('%d plugins hosted here' % len(ready), file=sys.stderr)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
