"""The published files: what each holds, and the signatures the app checks.

    python3 -m unittest discover -s tests
"""
import base64
import contextlib
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'tools'))

import build_index  # noqa: E402
import check_changes  # noqa: E402

GENERATED = '2026-12-15T10:00:00Z'


def fixture(name):
    with open(os.path.join(HERE, 'fixtures', 'valid', name), encoding='utf-8') as f:
        return json.load(f)


class Build(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        for name in ('web-demo.json', 'web-selfhosted.json', 'app-connector.json', 'web-writer.json'):
            m = fixture(name)
            with open(os.path.join(self.dir, m['id'] + '.json'), 'w', encoding='utf-8') as f:
                json.dump(m, f)

    def tearDown(self):
        shutil.rmtree(self.dir)

    def built(self):
        manifests, problems = build_index.load(self.dir)
        self.assertEqual([], problems)
        return {k: json.loads(v) for k, v in build_index.build(manifests, GENERATED).items()}

    def test_every_file(self):
        files = self.built()
        self.assertEqual(['org.example.bridgelike', 'org.example.writer', 'org.trackhop.demo', 'org.trackhop.server'],
                         [p['id'] for p in files['index.json']['plugins']])
        self.assertEqual(1, files['index.json']['index'])
        self.assertEqual(GENERATED, files['index.json']['generated'])

    def test_the_play_index_holds_official_web_plugins_with_play_only(self):
        files = self.built()
        self.assertEqual(['org.trackhop.demo', 'org.trackhop.server'], [p['id'] for p in files['index-play.json']['plugins']])
        for p in files['index-play.json']['plugins']:
            self.assertEqual(('web', True, True), (p['kind'], p['play'], p['official']))

    def test_trust_lists_app_plugins_without_names(self):
        trust = self.built()['trust.json']
        self.assertEqual(1, trust['trust'])
        self.assertEqual([{'id': 'org.example.bridgelike', 'package': 'org.example.connector',
                           'certificates': ['AB' * 32, 'CD' * 32], 'minVersionCode': 3}], trust['apps'])

    def test_trackhops_own_packages_are_never_in_trust(self):
        m = fixture('app-connector.json')
        m['id'], m['app']['android']['package'] = 'org.trackhop.bridge', 'com.xlollx.songport.ytmbridge'
        with open(os.path.join(self.dir, 'org.trackhop.bridge.json'), 'w', encoding='utf-8') as f:
            json.dump(m, f)
        files = self.built()
        self.assertIn('org.trackhop.bridge', [p['id'] for p in files['index.json']['plugins']])
        self.assertNotIn('com.xlollx.songport.ytmbridge', [a['package'] for a in files['trust.json']['apps']])

    def test_one_bad_manifest_stops_the_build(self):
        with open(os.path.join(self.dir, 'org.example.bad.json'), 'w', encoding='utf-8') as f:
            f.write('{"manifest": 1, "id": "org.example.bad",}')
        manifests, problems = build_index.load(self.dir)
        self.assertTrue(problems)
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(1, build_index.main(['build_index.py', '--plugins', self.dir, '--out', os.path.join(self.dir, 'out')]))
        self.assertFalse(os.path.exists(os.path.join(self.dir, 'out')))

    def test_generated_is_always_utc(self):
        self.assertEqual(GENERATED, build_index.generated_now(GENERATED))
        with self.assertRaises(ValueError):
            build_index.generated_now('2026-12-15T10:00:00+01:00')
        os.environ['SOURCE_DATE_EPOCH'] = '1800000000'
        try:
            self.assertEqual('2027-01-15T08:00:00Z', build_index.generated_now(None))
        finally:
            del os.environ['SOURCE_DATE_EPOCH']

    def test_the_example_plugins_build(self):
        manifests, problems = build_index.load(os.path.join(ROOT, 'plugins'))
        self.assertEqual([], problems)
        build_index.build(manifests, GENERATED)


class SignedFixture(unittest.TestCase):
    """tests/fixtures/signed: made by make_signed_fixture.sh the way the publish workflow signs."""
    DIR = os.path.join(HERE, 'fixtures', 'signed')

    @unittest.skipUnless(shutil.which('openssl'), 'openssl not installed')
    def test_signatures_check_with_openssl(self):
        with open(os.path.join(self.DIR, 'key.pub')) as f:
            raw = base64.b64decode(f.read())
        self.assertEqual(32, len(raw))
        tmp = tempfile.mkdtemp()
        try:
            pub = os.path.join(tmp, 'pub.der')
            with open(pub, 'wb') as f:
                f.write(bytes.fromhex('302a300506032b6570032100') + raw)
            for name in ('index.json', 'index-play.json', 'trust.json'):
                sig = os.path.join(tmp, name + '.bin')
                with open(os.path.join(self.DIR, name + '.sig')) as f:
                    signature = base64.b64decode(f.read())
                with open(sig, 'wb') as f:
                    f.write(signature)
                r = subprocess.run(['openssl', 'pkeyutl', '-verify', '-pubin', '-keyform', 'DER', '-inkey', pub, '-rawin',
                                    '-in', os.path.join(self.DIR, name), '-sigfile', sig], capture_output=True)
                self.assertEqual(0, r.returncode, name + ': ' + r.stdout.decode() + r.stderr.decode())
        finally:
            shutil.rmtree(tmp)


class Changes(unittest.TestCase):
    def run_check(self, status, new, old=None, owner=False):
        return check_changes.check('base', owner, read_old=lambda p: json.dumps(old), read_new=lambda p: json.dumps(new),
                                   listed=[(status, 'plugins/%s.json' % new['id'])])

    def test_a_change_needs_a_higher_version(self):
        old = fixture('app-connector.json')
        same = dict(old, description='Changed.')
        problems, _ = self.run_check('M', same, old)
        self.assertTrue(problems)
        self.assertEqual([], self.run_check('M', dict(same, version='1.12.1'), old)[0])
        self.assertTrue(self.run_check('M', dict(same, version='1.9.9'), old)[0])

    def test_trackhops_own_ids_and_packages_are_for_the_owner(self):
        demo = fixture('web-demo.json')
        self.assertTrue(self.run_check('A', demo)[0])
        self.assertEqual([], self.run_check('A', demo, owner=True)[0])
        app = fixture('app-connector.json')
        app['app']['android']['package'] = 'com.xlollx.songport.other'
        self.assertTrue(self.run_check('A', app)[0])

    def test_asking_for_play_is_pointed_out(self):
        m = dict(fixture('web-writer.json'), official=True, play=True)
        m.pop('notice', None)
        _, notes = self.run_check('A', m)
        self.assertTrue(any('play' in n for n in notes))


if __name__ == '__main__':
    unittest.main()
