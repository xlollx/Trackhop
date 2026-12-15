"""The registry's checks accept every valid fixture and refuse every invalid one.

The app reads the same files in its tests (android/core/.../plugins/PluginManifestTest.kt), so a rule
that changes on one side and not the other fails one of the two.

    python3 -m unittest discover -s tests
"""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), 'tools'))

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
