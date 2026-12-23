#!/usr/bin/env python3
"""The demo web plugin: a complete Trackhop plugin (contract API 1) in one file, standard library only.

    python3 server.py                          # http://127.0.0.1:8080, as a self-hosted plugin "org.example.demo"
    python3 server.py --host 0.0.0.0           # reachable from a phone on the same network
    python3 server.py --base https://demo.trackhop.org/plugin/v1   # as published: the registry's manifest as it is

Run locally, it calls itself org.example.demo and says it is self-hosted, so the GitHub and F-Droid
builds of Trackhop, Desktop and Docker can add it by its address (Settings > Plugins > Add by address:
http://<this computer's address>:8080). Behind https at its published address (--base), it serves the
registry's own manifest (plugins/org.trackhop.demo.json).

Two playlists of recordings old enough to be in the public domain in the US. Read-only: playlists,
links (https://demo.trackhop.org/p/<playlist>) and search.
"""
import argparse
import json
import os
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
REGISTRY_MANIFEST = os.path.join(HERE, '..', '..', 'plugins', 'org.trackhop.demo.json')
PAGE = 3
MAX_BODY = 64 * 1024


def track(tid, title, artists, year, duration_s, album=''):
    t = {'id': tid, 'title': title, 'artists': artists, 'durationMs': duration_s * 1000, 'explicit': False,
         'url': 'https://demo.trackhop.org/t/' + tid}
    if album:
        t['album'] = album
    t['year'] = year  # an extra field: readers ignore what they do not know
    return t


PLAYLISTS = {
    'early-jazz': {
        'playlist': {'id': 'early-jazz', 'name': 'Early jazz and blues', 'description': 'Recordings from 1917 to 1923.',
                     'owned': False, 'url': 'https://demo.trackhop.org/p/early-jazz'},
        'tracks': [
            track('odjb-livery', 'Livery Stable Blues', ['Original Dixieland Jass Band'], 1917, 191),
            track('smith-crazy', 'Crazy Blues', ['Mamie Smith'], 1920, 201),
            track('jolson-swanee', 'Swanee', ['Al Jolson'], 1920, 168),
            track('harris-stlouis', 'St. Louis Blues', ['Marion Harris'], 1920, 196),
            track('oliver-dipper', 'Dippermouth Blues', ["King Oliver's Creole Jazz Band"], 1923, 152),
        ],
    },
    'opera-arias': {
        'playlist': {'id': 'opera-arias', 'name': 'Opera arias, 1904-1910', 'owned': False,
                     'url': 'https://demo.trackhop.org/p/opera-arias'},
        'tracks': [
            track('caruso-furtiva', 'Una furtiva lagrima', ['Enrico Caruso'], 1904, 166, "L'elisir d'amore"),
            track('caruso-giubba', 'Vesti la giubba', ['Enrico Caruso'], 1907, 205, 'Pagliacci'),
            track('melba-addio', 'Addio, del passato', ['Nellie Melba'], 1910, 214, 'La traviata'),
        ],
    },
}

LINK = re.compile(r'^https://demo\.trackhop\.org/p/([a-z0-9-]{1,64})$')


def manifest(base):
    with open(REGISTRY_MANIFEST, encoding='utf-8') as f:
        m = json.load(f)
    if base:
        m['web'] = {'base': base}
    else:
        # Not the listed plugin, so neither its id nor Trackhop's name.
        m['id'] = 'org.example.demo'
        m['author'] = 'Demo'
        m['web'] = {'selfHosted': True}
        m.pop('play', None)
    return m


def page(pid, number):
    """(answer, status) of page [number] (1, 2, ...) of a playlist."""
    p = PLAYLISTS.get(pid)
    if p is None:
        return error('not_found', 'No such playlist'), 404
    start = (number - 1) * PAGE
    if number < 1 or start >= max(1, len(p['tracks'])):
        return error('not_found', 'No such page'), 404
    answer = {'playlist': dict(p['playlist'], count=len(p['tracks'])), 'tracks': p['tracks'][start:start + PAGE]}
    if start + PAGE < len(p['tracks']):
        answer['next'] = 'playlist/%s.json?page=%d' % (pid, number + 1)
    return answer, 200


def search(q):
    title = q.get('title') if isinstance(q.get('title'), str) else ''
    artists = [a for a in q.get('artists', []) if isinstance(a, str)] if isinstance(q.get('artists'), list) else []
    limit = q.get('limit') if isinstance(q.get('limit'), int) and not isinstance(q.get('limit'), bool) else 5
    words = set(re.findall(r'\w+', title.lower()))
    found = []
    for p in PLAYLISTS.values():
        for t in p['tracks']:
            score = len(words & set(re.findall(r'\w+', t['title'].lower())))
            if any(a.lower() in (x.lower() for x in t['artists']) for a in artists):
                score += 2
            if score:
                found.append((score, t))
    found.sort(key=lambda st: -st[0])
    return {'tracks': [t for _, t in found[:max(1, min(limit, 50))]]}


def error(code, message):
    return {'error': {'code': code, 'message': message}}


class Handler(BaseHTTPRequestHandler):
    server_version = 'TrackhopDemoPlugin/1'
    base = None

    def answer(self, obj, status=200):
        body = json.dumps(obj, ensure_ascii=False).encode('utf-8')
        self.send_response(status)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        self.wfile.write(body)

    def path_and_query(self):
        path, _, query = self.path.partition('?')
        return path, query

    def do_GET(self):
        path, query = self.path_and_query()
        if path == '/manifest.json':
            return self.answer(manifest(self.base))
        if path == '/playlists.json':
            return self.answer({'playlists': [dict(p['playlist'], count=len(p['tracks'])) for p in PLAYLISTS.values()]})
        m = re.match(r'^/playlist/([a-z0-9-]{1,64})\.json$', path)
        if m:
            number = 1
            if query:
                q = re.match(r'^page=([1-9][0-9]{0,3})$', query)
                if not q:
                    return self.answer(error('bad_request', 'Unknown query'), 400)
                number = int(q.group(1))
            return self.answer(*page(m.group(1), number))
        return self.answer(error('not_found', 'Not part of this plugin'), 404)

    def do_POST(self):
        path, _ = self.path_and_query()
        try:
            length = int(self.headers.get('Content-Length', '0'))
        except ValueError:
            length = -1
        if length < 0 or length > MAX_BODY:
            return self.answer(error('too_large', 'Request too large'), 413)
        try:
            body = json.loads(self.rfile.read(length).decode('utf-8'))
        except ValueError:
            return self.answer(error('bad_request', 'Not JSON'), 400)
        if not isinstance(body, dict):
            return self.answer(error('bad_request', 'Not a JSON object'), 400)
        if path == '/resolve':
            m = LINK.match(body.get('url') if isinstance(body.get('url'), str) else '')
            if not m:
                return self.answer(error('not_found', 'Not a link of this plugin'), 404)
            return self.answer(*page(m.group(1), 1))
        if path == '/search':
            return self.answer(search(body))
        return self.answer(error('not_found', 'Not part of this plugin'), 404)

    def log_message(self, fmt, *args):
        # The method and path only: never a body.
        sys.stderr.write('%s %s\n' % (self.command, self.path_and_query()[0]))


def make_server(host='127.0.0.1', port=8080, base=None):
    handler = type('DemoHandler', (Handler,), {'base': base})
    return ThreadingHTTPServer((host, port), handler)


def main(argv):
    ap = argparse.ArgumentParser(description='The Trackhop demo web plugin.')
    ap.add_argument('--host', default='127.0.0.1')
    ap.add_argument('--port', type=int, default=8080)
    ap.add_argument('--base', help='its published https address (then it serves the registry manifest as is)')
    args = ap.parse_args(argv[1:])
    server = make_server(args.host, args.port, args.base)
    print('Demo plugin on http://%s:%d' % (args.host, server.server_address[1]), file=sys.stderr)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
