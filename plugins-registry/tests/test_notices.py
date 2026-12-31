"""notices.json: what tools/build_notices.py lets through, and the file it makes.

    python3 -m unittest discover -s tests
"""
import contextlib
import datetime
import io
import json
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'tools'))

import build_notices  # noqa: E402
import check_changes  # noqa: E402

TODAY = datetime.date(2027, 1, 10)


def notice(**changes):
    n = {'id': 'one', 'services': ['example'], 'from': '2.6.0', 'to': '2.6.1', 'until': '2027-01-20', 'in': ['app', 'server'], 'text': {'en': 'A fix is on its way.'}}
    n.update(changes)
    return {k: v for k, v in n.items() if v is not None}


class Notices(unittest.TestCase):
    def test_the_file_of_the_repository(self):
        # Whatever day it is: a notice that ended may stay until the next one is written.
        with contextlib.redirect_stdout(io.StringIO()) as said:
            self.assertEqual(0, build_notices.main(['build_notices.py']), said.getvalue())

    def test_the_example_of_the_guide(self):
        with open(os.path.join(ROOT, 'docs', 'notices.md'), encoding='utf-8') as f:
            example = f.read().split('```json\n')[1].split('```')[0]
        self.assertEqual([], build_notices.check(json.loads(example), datetime.date(2027, 1, 10)))

    def test_good_ones(self):
        for n in (notice(), notice(services=None), notice(services=[]), notice(link='https://trackhop.org/whats-new'), notice(until='2027-01-10'), notice(until='2027-04-10'),
                  notice(until='2026-12-31'), notice(**{'in': ['store'], 'text': {'en': 'x' * 300, 'pt-BR': 'Olá'}})):
            self.assertEqual([], build_notices.check([n], TODAY), n)

    def test_what_is_refused(self):
        for change in (
            {'id': 'Not An Id'}, {'id': 7}, {'id': None}, {'id': 'a\n::error::b'}, {'until': '2027-04-11'}, {'until': 'soon'}, {'until': '2027-1-9'}, {'until': None},
            {'from': '2.6'}, {'from': '2.10.0', 'to': '2.9.0'}, {'to': 3}, {'in': []}, {'in': ['everywhere']}, {'in': 'app'}, {'in': [['app']]},
            {'services': 'example'}, {'services': ['Example Music']}, {'text': 'Hello'}, {'text': {'it': 'Ciao'}}, {'text': {'en': 'x', 'xx': 'y'}}, {'text': {'en': ' '}},
            {'text': {'en': 'x' * 301}}, {'text': {'en': 'See https://example.org'}}, {'text': {'en': 'See www.example.org'}}, {'text': {'en': '<b>Now</b>'}},
            {'text': {'en': 'two\nlines'}}, {'text': {'en': 'turned \u202eround'}}, {'in': ['app', 'store'], 'text': {'en': 'Update the Bridge.'}},
            {'link': 'https://example.org/'}, {'link': 'http://trackhop.org/'}, {'link': 'https://trackhop.org@example.org/'}, {'link': 'https://trackhop.org:444/'},
            {'link': 'https://github.com/xlollx/Trackhop'}, {'link': 'https://trackhop.org\\@example.org/'}, {'link': 'https://sub.trackhop.org/'}, {'link': 'javascript:alert(1)'},
            {'html': 'x'}, {'button': 'Update'},
        ):
            with self.subTest(change):
                found = build_notices.check([notice(**change)], TODAY)
                self.assertTrue(found)
                self.assertNotIn('\n', ''.join(found), 'one line each: nothing written there starts a line of the log')
        for whole in ({}, None, 'x', [7], [notice(), notice()], [notice(id='n%d' % i) for i in range(6)]):
            with self.subTest(whole):
                self.assertTrue(build_notices.check(whole, TODAY))

    def test_what_is_written(self):
        with tempfile.TemporaryDirectory() as d:
            source = os.path.join(d, 'mine.json')

            def run(text, generated='2027-01-10T08:00:00Z'):
                with open(source, 'w', encoding='utf-8') as f:
                    f.write(text)
                with contextlib.redirect_stdout(io.StringIO()) as said:
                    code = build_notices.main(['build_notices.py', '--file', source, '--out', os.path.join(d, 'out'), '--generated', generated])
                return code, said.getvalue()

            code, said = run(json.dumps([notice(id='over', until='2027-01-09'), notice(id='now')]))
            self.assertEqual(0, code)
            self.assertIn('**left out**', said)
            made = os.path.join(d, 'out', 'notices.json')
            with open(made, encoding='utf-8') as f:
                self.assertEqual({'format': 1, 'generated': '2027-01-10T08:00:00Z', 'notices': [notice(id='now')]}, json.load(f))
            os.remove(made)
            for bad in ('[', '{"a": 1, "a": 2}', json.dumps([notice(until='soon')])):
                self.assertEqual(1, run(bad)[0])
                self.assertFalse(os.path.exists(made))
            self.assertEqual((0, 'No notice: nothing is shown in Trackhop.\n'), run('[]'))

    def test_only_the_owner_writes_one(self):
        for owner in (True, False):
            problems, notes = check_changes.check('x', owner, listed=[('M', 'notices.json')], others=['notices.json'])
            self.assertEqual((0, 1) if owner else (1, 0), (len(problems), len(notes)))


if __name__ == '__main__':
    unittest.main()
