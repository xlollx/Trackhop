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
        for name in ('web-demo.json', 'web-selfhosted.json', 'web-writer.json'):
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
        self.assertEqual(['org.example.writer', 'org.trackhop.demo', 'org.trackhop.server'],
                         [p['id'] for p in files['index.json']['plugins']])
        self.assertEqual(1, files['index.json']['index'])
        self.assertEqual(GENERATED, files['index.json']['generated'])
        self.assertEqual({'index.json': 'full', 'index-play.json': 'play'}, {k: f['channel'] for k, f in files.items()})

    def test_the_play_index_holds_official_plugins_with_play_only(self):
        files = self.built()
        self.assertEqual(['org.trackhop.demo', 'org.trackhop.server'], [p['id'] for p in files['index-play.json']['plugins']])
        for p in files['index-play.json']['plugins']:
            self.assertEqual((True, True), (p['play'], p['official']))

    def test_built_in_plugins_switched_off_are_in_both_files(self):
        self.assertNotIn('off', self.built()['index.json'])
        path = os.path.join(self.dir, 'off.json')
        with open(path, 'w', encoding='utf-8') as f:
            f.write('["org.trackhop.community"]')
        off = build_index.load_off(path)
        os.remove(path)
        for data in build_index.build(build_index.load(self.dir)[0], GENERATED, off).values():
            self.assertEqual(['org.trackhop.community'], json.loads(data)['off'])
        self.assertEqual([], build_index.load_off(path))

    def test_one_bad_manifest_stops_the_build(self):
        with open(os.path.join(self.dir, 'org.example.bad.json'), 'w', encoding='utf-8') as f:
            f.write('{"manifest": 1, "id": "org.example.bad",}')
        manifests, problems = build_index.load(self.dir)
        self.assertTrue(problems)
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(1, build_index.main(['build_index.py', '--plugins', self.dir, '--out', os.path.join(self.dir, 'out')]))
        self.assertFalse(os.path.exists(os.path.join(self.dir, 'out')))

    def test_a_manifest_nested_without_end_is_refused(self):
        for depth in (40, 20_000):
            text = json.dumps(fixture('web-demo.json'))[:-1] + ', "x": ' + '[' * depth + ']' * depth + '}'
            found = build_index.validate.problems(text, 'org.trackhop.demo.json')
            self.assertTrue(any('nested' in p for p in found), found)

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
            for name in ('index.json', 'index-play.json'):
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
        old = dict(fixture('web-writer.json'), version='1.12.0')
        same = dict(old, description='Changed.')
        problems, _ = self.run_check('M', same, old)
        self.assertTrue(problems)
        self.assertEqual([], self.run_check('M', dict(same, version='1.12.1'), old)[0])
        self.assertTrue(self.run_check('M', dict(same, version='1.9.9'), old)[0])

    def test_what_users_agreed_to_is_named_and_for_the_owner(self):
        old = fixture('web-writer.json')
        moved = dict(old, version='9.0.0', web={'base': 'https://elsewhere.example.net/v1'}, official=not old['official'],
                     auth={'type': 'key', 'label': 'Key', 'header': 'X-Other'}, capabilities=dict(old['capabilities'], links=True), urlPatterns=['https://open.example.com/*'])
        problems, _ = self.run_check('M', moved, old)
        for text in ('address changes: %s -> https://elsewhere.example.net/v1' % old['web']['base'], 'key changes: ', 'official changes: ', 'urlPatterns changes: '):
            self.assertTrue(any(text in p for p in problems), (text, problems))
        problems, notes = self.run_check('M', moved, old, owner=True)
        self.assertEqual([], problems)
        self.assertEqual(4, sum('changes: ' in n for n in notes))

    def test_switching_off_a_built_in_plugin_is_for_the_owner(self):
        for owner in (False, True):
            problems, notes = check_changes.check('base', owner, listed=[('M', 'off.json')])
            self.assertEqual((not owner, owner), (bool(problems), bool(notes)))

    def test_trackhops_own_ids_are_for_the_owner(self):
        demo = fixture('web-demo.json')
        self.assertTrue(self.run_check('A', demo)[0])
        self.assertEqual([], self.run_check('A', demo, owner=True)[0])

    def test_asking_for_play_is_pointed_out(self):
        m = dict(fixture('web-writer.json'), official=True, play=True)
        m.pop('notice', None)
        _, notes = self.run_check('A', m)
        self.assertTrue(any('play' in n for n in notes))


if __name__ == '__main__':
    unittest.main()
