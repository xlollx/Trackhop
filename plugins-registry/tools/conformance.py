#!/usr/bin/env python3
"""Calls a web plugin the way Trackhop does and reports what Trackhop would not accept.

    python3 tools/conformance.py https://plugin.example.org/v1          # one plugin, by its base address
    python3 tools/conformance.py https://plugin.example.org/v1 --link https://example.org/p/1
    python3 tools/conformance.py --changed <base commit>                # CI: the web plugins a pull request adds or changes

Read-only: manifest.json, playlists.json and the first pages of a playlist, search with a sample
query, resolve with --link. Never the write calls. Exit code 0: no problem; 1: problems (printed).
"""
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, HERE)

import validate  # noqa: E402

MAX_ANSWER = 2_000_000
TIMEOUT = 30
# Plugins of this repository: files of the site that Publish makes, checked there by tools/hosted.py.
HOSTED = 'https://xlollx.github.io/trackhop-plugins/'
ISRC = re.compile(r'^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$')
NEXT = re.compile(r"^[A-Za-z0-9._~-]+(/[A-Za-z0-9._~-]+)*(\?[A-Za-z0-9._~=&%+-]{0,300})?$")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise urllib.error.HTTPError(req.full_url, code, 'redirected to %s: Trackhop does not follow redirects' % newurl[:200], headers, fp)


OPENER = urllib.request.build_opener(NoRedirect)


class Plugin:
    def __init__(self, base, key=None, header=None):
        self.base = base.rstrip('/')
        self.headers = {'Accept': 'application/json', 'User-Agent': 'Trackhop conformance (plugin API 1)'}
        if key and header:
            self.headers[header] = key
        self.problems = []

    def problem(self, text):
        self.problems.append(text)

    def read(self, path, body):
        """The bytes of one answer, or None (with the problem noted)."""
        data = None if body is None else json.dumps(body).encode('utf-8')
        req = urllib.request.Request(self.base + '/' + path, data=data, headers=dict(self.headers, **({'Content-Type': 'application/json; charset=utf-8'} if data else {})))
        try:
            with OPENER.open(req, timeout=TIMEOUT) as r:
                return r.read(MAX_ANSWER + 1)
        except urllib.error.HTTPError as e:
            self.problem('%s: HTTP %d %s' % (path, e.code, e.reason))
            return None
        except (urllib.error.URLError, OSError) as e:
            self.problem('%s: no answer (%s)' % (path, e))
            return None

    def call(self, path, body=None):
        """The answer of one call as a dict, or None (with the problem noted)."""
        raw = self.read(path, body)
        if raw is None:
            return None
        if len(raw) > MAX_ANSWER:
            self.problem('%s: answer larger than 2 MB' % path)
            return None
        try:
            obj = validate.load_strict(raw.decode('utf-8'))
        except (ValueError, UnicodeDecodeError) as e:
            self.problem('%s: not strict JSON (%s)' % (path, e))
            return None
        if not isinstance(obj, dict):
            self.problem('%s: the answer must be a JSON object' % path)
            return None
        return obj

    def text(self, where, value, required, max_len):
        if value is None:
            if required:
                self.problem('%s: missing' % where)
            return
        if not isinstance(value, str) or not value.strip():
            self.problem('%s: a non-empty text' % where)
        elif len(value) > max_len:
            self.problem('%s: longer than %d characters (cut by Trackhop)' % (where, max_len))

    def playlist(self, where, p):
        if not isinstance(p, dict):
            self.problem('%s: a playlist object' % where)
            return
        self.text(where + '.id', p.get('id'), True, 200)
        self.text(where + '.name', p.get('name'), True, 200)
        self.text(where + '.description', p.get('description'), False, 1000)
        if 'count' in p and (not isinstance(p['count'], int) or isinstance(p['count'], bool) or p['count'] < 0):
            self.problem('%s.count: a whole number' % where)
        if 'owned' in p and not isinstance(p['owned'], bool):
            self.problem('%s.owned: true or false' % where)

    def track(self, where, t):
        if not isinstance(t, dict):
            self.problem('%s: a track object' % where)
            return
        self.text(where + '.id', t.get('id'), True, 200)
        self.text(where + '.title', t.get('title'), True, 300)
        if not isinstance(t.get('artists'), list) or not all(isinstance(a, str) for a in t['artists']):
            self.problem('%s.artists: a list of texts' % where)
        self.text(where + '.album', t.get('album'), False, 300)
        d = t.get('durationMs')
        if d is not None and (not isinstance(d, int) or isinstance(d, bool) or not 0 <= d <= 86_400_000):
            self.problem('%s.durationMs: milliseconds, a whole number' % where)
        if t.get('isrc') is not None and not (isinstance(t['isrc'], str) and ISRC.match(t['isrc'].upper())):
            self.problem('%s.isrc: an ISRC (CC-XXX-YY-NNNNN without dashes)' % where)
        if 'explicit' in t and not isinstance(t['explicit'], bool):
            self.problem('%s.explicit: true or false' % where)

    def items(self, where, answer, key, check):
        arr = answer.get(key)
        if not isinstance(arr, list):
            self.problem('%s: "%s" must be a list' % (where, key))
            return []
        if len(arr) > 5000:
            self.problem('%s: more than 5000 items in one answer' % where)
        for i, x in enumerate(arr[:5000]):
            check('%s.%s[%d]' % (where, key, i), x)
        return arr

    def page(self, where, answer):
        self.playlist(where + '.playlist', answer.get('playlist'))
        self.items(where, answer, 'tracks', self.track)
        nxt = answer.get('next')
        if nxt is not None and (not isinstance(nxt, str) or not NEXT.match(nxt) or '..' in nxt.split('?')[0].split('/')):
            self.problem('%s.next: a path under the base address (like playlist/x.json?page=2)' % where)
            return None
        return nxt

    def run(self, expected_id=None, link=None):
        m = self.call('manifest.json')
        if m is None:
            return self.problems
        found = validate.problems(json.dumps(m))
        for p in found:
            self.problem('manifest.json: ' + p)
        if found:
            return self.problems
        if expected_id and m.get('id') != expected_id:
            self.problem('manifest.json: the id is %s, the registry lists %s' % (m.get('id'), expected_id))
        caps = m.get('capabilities', {})
        if caps.get('playlists') is True:
            lists = self.call('playlists.json')
            first = None
            if lists is not None:
                arr = self.items('playlists.json', lists, 'playlists', self.playlist)
                first = next((p.get('id') for p in arr if isinstance(p, dict) and isinstance(p.get('id'), str)), None)
            if first:
                path = 'playlist/%s.json' % urllib.request.quote(first, safe='')
                for _ in range(3):
                    answer = self.call(path)
                    if answer is None:
                        break
                    path = self.page(path, answer)
                    if not path:
                        break
        if caps.get('search') is True:
            answer = self.call('search', {'title': 'Yesterday', 'artists': ['The Beatles'], 'durationMs': 125000, 'limit': 5})
            if answer is not None:
                self.items('search', answer, 'tracks', self.track)
        if caps.get('links') is True and link:
            answer = self.call('resolve', {'url': link})
            if answer is not None:
                if 'track' in answer:
                    self.track('resolve.track', answer['track'])
                else:
                    self.page('resolve', answer)
        return self.problems


def changed_web_plugins(base):
    """(id, base address) of the web plugins with a fixed address that a pull request adds or changes."""
    # Not the ones hosted here: their files are published after the merge.
    out = subprocess.run(['git', 'diff', '--name-only', '--diff-filter=AM', base, '--', 'plugins'], cwd=ROOT,
                         check=True, capture_output=True, text=True).stdout.split()
    found = []
    for path in out:
        try:
            with open(os.path.join(ROOT, path), encoding='utf-8') as f:
                m = validate.load_strict(f.read())
        except (OSError, ValueError):
            continue
        web = m.get('web') if isinstance(m, dict) else None
        if isinstance(web, dict) and isinstance(web.get('base'), str) and not web['base'].startswith(HOSTED):
            found.append((m.get('id'), web['base']))
    return found


def main(argv):
    args = argv[1:]
    if not args or args[0] in ('-h', '--help'):
        print(__doc__)
        return 2
    if args[0] == '--changed':
        targets = [(pid, base, None) for pid, base in changed_web_plugins(args[1])]
        if not targets:
            print('no plugin with an address of its own added or changed')
            return 0
    else:
        link = args[args.index('--link') + 1] if '--link' in args else None
        targets = [(None, args[0], link)]
    bad = 0
    for pid, base, link in targets:
        problems = Plugin(base).run(pid, link)
        for p in problems:
            print('%s: %s' % (pid or base, p))
        print('%s: %s' % (pid or base, 'ok' if not problems else '%d problem(s)' % len(problems)), file=sys.stderr)
        bad += bool(problems)
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
