"""The demo plugin answers the contract, and the conformance check sees what Trackhop would refuse.

    python3 -m unittest discover -s tests
"""
import http.server
import json
import os
import sys
import threading
import unittest
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'tools'))
sys.path.insert(0, os.path.join(ROOT, 'examples', 'demo-source'))

import conformance  # noqa: E402
import server as demo  # noqa: E402
import validate  # noqa: E402

DIRECT = urllib.request.build_opener(urllib.request.ProxyHandler({}))


class Running:
    """A server on a free local port for the time of a test."""

    def __init__(self, server):
        self.server = server
        self.thread = threading.Thread(target=server.serve_forever, daemon=True)

    def __enter__(self):
        self.thread.start()
        return 'http://127.0.0.1:%d' % self.server.server_address[1]

    def __exit__(self, *exc):
        self.server.shutdown()
        self.server.server_close()


def post(url, data):
    req = urllib.request.Request(url, data=data, headers={'Content-Type': 'application/json'})
    try:
        with DIRECT.open(req, timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read())


class Demo(unittest.TestCase):
    def setUp(self):
        os.environ['no_proxy'] = os.environ['NO_PROXY'] = '127.0.0.1,localhost'

    def test_it_passes_the_conformance_check(self):
        with Running(demo.make_server(port=0)) as base:
            problems = conformance.Plugin(base).run(link='https://demo.trackhop.org/p/opera-arias')
            self.assertEqual([], problems)

    def test_its_manifests_are_valid(self):
        local = json.dumps(demo.manifest(None))
        self.assertEqual([], validate.problems(local))
        self.assertEqual('org.example.demo', json.loads(local)['id'])
        published = demo.manifest('https://demo.trackhop.org/plugin/v1')
        with open(demo.PUBLISHED_MANIFEST, encoding='utf-8') as f:
            self.assertEqual(json.load(f), published, 'at its address it serves its published manifest as it is')

    def test_pages_and_links(self):
        with Running(demo.make_server(port=0)) as base:
            with DIRECT.open(base + '/playlist/early-jazz.json', timeout=10) as r:
                first = json.loads(r.read())
            self.assertEqual(3, len(first['tracks']))
            self.assertEqual('playlist/early-jazz.json?page=2', first['next'])
            with DIRECT.open(base + '/' + first['next'], timeout=10) as r:
                second = json.loads(r.read())
            self.assertEqual(2, len(second['tracks']))
            self.assertNotIn('next', second)
            status, answer = post(base + '/resolve', b'{"url": "https://demo.trackhop.org/p/early-jazz"}')
            self.assertEqual((200, 'early-jazz'), (status, answer['playlist']['id']))
            status, answer = post(base + '/resolve', b'{"url": "https://demo.trackhop.org/p/none"}')
            self.assertEqual(404, status)
            self.assertEqual('not_found', answer['error']['code'])
            status, answer = post(base + '/search', b'{"title": "Swanee", "artists": ["Al Jolson"], "limit": 5}')
            self.assertEqual('jolson-swanee', answer['tracks'][0]['id'])
            self.assertEqual(400, post(base + '/search', b'{not json')[0])
            self.assertEqual(413, post(base + '/search', b'{"title": "' + b'x' * 70000 + b'"}')[0])


class Conformance(unittest.TestCase):
    """A plugin that breaks the contract is reported."""

    def setUp(self):
        os.environ['no_proxy'] = os.environ['NO_PROXY'] = '127.0.0.1,localhost'

    def serve(self, routes):
        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                status, body, headers = routes.get(self.path, (404, '{}', {}))
                self.send_response(status)
                for k, v in headers.items():
                    self.send_header(k, v)
                self.end_headers()
                self.wfile.write(body.encode('utf-8'))

            def log_message(self, *args):
                pass

        return Running(http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler))

    def test_broken_answers_are_reported(self):
        m = json.dumps(dict(demo.manifest(None), capabilities={'playlists': True}))
        m = json.loads(m)
        m.pop('urlPatterns')
        routes = {
            '/manifest.json': (200, json.dumps(m), {}),
            '/playlists.json': (200, '{"playlists": [{"id": "a", "name": "A"}], "playlists": []}', {}),
        }
        with self.serve(routes) as base:
            problems = conformance.Plugin(base).run()
        self.assertTrue(any('not strict JSON' in p for p in problems), problems)
        routes['/playlists.json'] = (200, '{"playlists": [{"id": "a", "name": "A"}]}', {})
        routes['/playlist/a.json'] = (200, '{"playlist": {"id": "a", "name": "A"}, "tracks": [{"id": "1", "title": "T", "artists": "one", "durationMs": 1.5}], "next": "../x.json"}', {})
        with self.serve(routes) as base:
            problems = conformance.Plugin(base).run()
        self.assertTrue(any('artists' in p for p in problems), problems)
        self.assertTrue(any('durationMs' in p for p in problems), problems)
        self.assertTrue(any('.next' in p for p in problems), problems)
        routes['/playlists.json'] = (302, '', {'Location': 'https://elsewhere.example.org/playlists.json'})
        with self.serve(routes) as base:
            problems = conformance.Plugin(base).run()
        self.assertTrue(any('redirect' in p for p in problems), problems)


if __name__ == '__main__':
    unittest.main()
