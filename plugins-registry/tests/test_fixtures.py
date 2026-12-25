"""The registry's checks accept every valid fixture and refuse every invalid one.

The app reads the same files in its tests (android/core/.../plugins/PluginManifestTest.kt), so a rule
that changes on one side and not the other fails one of the two.

    python3 -m unittest discover -s tests
"""
import contextlib
import io
import json
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), 'tools'))

import build_index  # noqa: E402
import validate  # noqa: E402


def read(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


def fixtures(kind):
    d = os.path.join(HERE, 'fixtures', kind)
    return [(f, read(os.path.join(d, f))) for f in sorted(os.listdir(d)) if f.endswith('.json')]


class Fixtures(unittest.TestCase):
    def test_valid(self):
        for name, text in fixtures('valid'):
            with self.subTest(name):
                self.assertEqual([], validate.problems(text))

    def test_invalid(self):
        self.assertGreater(len(fixtures('invalid')), 40)
        for name, text in fixtures('invalid'):
            with self.subTest(name):
                self.assertTrue(validate.problems(text), name + ' should be refused')

    def test_words_the_store_versions_do_not_say(self):
        """A rule of this list alone: the app does not have it (its own tests forbid the same words in its texts)."""
        self.assertGreater(len(fixtures('invalid-in-stores')), 3)
        for name, text in fixtures('invalid-in-stores'):
            with self.subTest(name), tempfile.TemporaryDirectory() as d:
                self.assertEqual([], validate.problems(text), 'only the words are wrong')
                m = json.loads(text)
                for play in (True, False):
                    path = os.path.join(d, m['id'] + '.json')
                    with open(path, 'w', encoding='utf-8') as f:
                        json.dump(dict(m, play=play), f)
                    said = io.StringIO()
                    with contextlib.redirect_stdout(said), contextlib.redirect_stderr(io.StringIO()):
                        code = validate.main(['x', path])
                    self.assertEqual((play, play), (code == 1, bool(build_index.load(d)[1])), said.getvalue())
        for name, text in fixtures('valid'):
            self.assertEqual([], validate.store_words(json.loads(text)), name)
        self.assertEqual([], validate.store_words({'play': True, 'name': 'Pineapple bridges', 'description': 'The bridged amazons'}), 'whole words')

    def test_strict_json(self):
        for text in ('{"a": 1, "a": 2}', '{"a": 1,}', '{"a": NaN}', '{"a": Infinity}', '{"a": hello}', '{"a": 01}'):
            with self.subTest(text):
                with self.assertRaises(ValueError):
                    validate.load_strict(text)

    def test_patterns(self):
        self.assertIsNone(validate.pattern_problem('https://*.bandcamp.com/album/*'))
        self.assertIsNone(validate.pattern_problem('https://*.example.co.uk/*'))
        for p in ('https://*.com/*', 'https://*.co.uk/*', 'https://a.*.example.org/*', 'https://192.168.1.1/*',
                  'https://localhost/*', 'https://example.org/*/*/*/*/*', 'https://Example.org/*'):
            with self.subTest(p):
                self.assertIsNotNone(validate.pattern_problem(p))

    def test_hosts(self):
        self.assertTrue(validate.is_public_name('demo.trackhop.org'))
        for h in ('localhost', '192.168.1.10', 'nas.local', '10.0.0.1', 'printer', '1.2.3.4', 'fd00::1'):
            with self.subTest(h):
                self.assertFalse(validate.is_public_name(h))


if __name__ == '__main__':
    unittest.main()
