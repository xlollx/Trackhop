"""The repository itself: links between its documents, the rules of its workflows, the README's table, the weekly report.

    python3 -m unittest discover -s tests
"""
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'tools'))

import health  # noqa: E402
import hosted  # noqa: E402
import plugin_table  # noqa: E402


def read(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


def demo(**changes):
    return dict(json.loads(read(os.path.join(HERE, 'fixtures', 'valid', 'web-demo.json'))), **changes)


class Documents(unittest.TestCase):
    def test_links_inside_the_repository_lead_somewhere(self):
        for path in glob.glob(os.path.join(ROOT, '**', '*.md'), recursive=True):
            text = re.sub(r'```.*?```', '', read(path), flags=re.S)
            for link in re.findall(r'\]\(([^)\s]+)\)', text) + re.findall(r'(?:src|srcset|href)="([^"]+)"', text):
                if re.match(r'https?://|mailto:|#', link):
                    continue
                target, _, anchor = link.partition('#')
                there = os.path.normpath(os.path.join(os.path.dirname(path), target))
                with self.subTest(file=os.path.relpath(path, ROOT), link=link):
                    self.assertTrue(os.path.exists(there))
                    if anchor:
                        titles = [re.sub(r'[^\w -]', '', t.lower()).replace(' ', '-') for t in re.findall(r'^#+ (.+)$', read(there), re.M)]
                        self.assertIn(anchor, titles)


class Workflows(unittest.TestCase):
    """What a review could miss. The rest of the rules is in CONTRIBUTING.md."""
    FILES = sorted(glob.glob(os.path.join(ROOT, '.github', 'workflows', '*.yml')))

    def test_rules(self):
        self.assertTrue(self.FILES)
        for path in self.FILES:
            text = re.sub(r'(?m)^\s*#.*$', '', read(path))
            with self.subTest(os.path.basename(path)):
                self.assertNotIn('pull_request_target', text)
                self.assertRegex(text, r'(?m)^permissions: \{\}$', 'no permission for the whole file: each job says its own')
                jobs = re.split(r'(?m)^jobs:$', text)[1]
                for job in re.split(r'(?m)^(?=  [a-z][\w-]*:$)', jobs)[1:]:
                    self.assertRegex(job, r'(?m)^    permissions:', job.split(':')[0].strip() + ' has no permissions of its own')
                    self.assertRegex(job, r'(?m)^    timeout-minutes: \d+$', job.split(':')[0].strip() + ' has no timeout')
                self.assertEqual(text.count('uses: actions/checkout@'), text.count('persist-credentials: false'))
                for uses in re.findall(r'uses: (.+)', text):
                    self.assertRegex(uses, r'^(actions|github)/[\w/-]+@[0-9a-f]{40} # v\d+\.\d+\.\d+$')
                # Outside text goes through env, never into a script.
                for script in re.findall(r'(?m)^( +)(?:- )?run: \|\n((?:\1  .*\n|\n)+)', text) + [('', s) for s in re.findall(r'run: ([^|\n].*)', text)]:
                    self.assertNotIn('${{', script[1])

    def test_the_key_signs_only_what_its_job_made_from_main(self):
        for path in self.FILES:
            text = read(path)
            secrets = set(re.findall(r'secrets\.(\w+)', text))
            if os.path.basename(path) != 'publish.yml':
                self.assertEqual(set(), secrets, path)
                continue
            self.assertEqual({'REGISTRY_SIGNING_KEY'}, secrets)
            sign = re.search(r'(?ms)^  sign:$.*?(?=^  \w+:$)', text).group(0)
            self.assertEqual(text.count('secrets.'), sign.count('secrets.'))
            steps = re.split(r'(?m)^      - ', sign)[1:]
            # The key is in the environment of one step, which runs no code of the repository and nothing installed.
            keyed = [s for s in steps if 'secrets.' in s]
            self.assertEqual(1, len(keyed))
            for no in ('python', 'tools/', 'uses:'):
                self.assertNotIn(no, keyed[0])
            self.assertNotRegex(sign, r'\bpip3?\b', 'nothing is installed where the key is')
            # The lists are made here, from the commit of main this run is for, and nothing taken from another job is signed.
            self.assertEqual(1, sign.count('uses: actions/checkout@'))
            self.assertNotIn('ref:', sign)
            made = next(i for i, s in enumerate(steps) if 'build_index.py --checked --out dist' in s)
            taken = next(i for i, s in enumerate(steps) if 'actions/download-artifact@' in s)
            self.assertIn('path: hosted\n', steps[taken])
            copied = [i for i, s in enumerate(steps) if 'hosted/' in s]
            self.assertEqual([re.findall(r'hosted/\S*', steps[i]) for i in copied], [['hosted/data']], 'only the plugins\' own folder')
            self.assertLess(max(taken, *copied), made, 'the lists last, over whatever is there')
            self.assertLess(made, steps.index(keyed[0]))
            build = re.search(r'(?ms)^  build:$.*?(?=^  \w+:$)', text).group(0)
            self.assertLess(build.index('tools/hosted.py'), build.index('tools/build_index.py'))


class PullRequests(unittest.TestCase):
    """The step of check.yml that says what a pull request changes: main's tools say it, not the pull request's."""

    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        self.here = os.path.join(self.dir, 'checkout')
        shutil.copytree(ROOT, self.here, ignore=shutil.ignore_patterns('.git', '__pycache__', 'data', 'dist', 'site', '.venv'))
        self.git('init', '-q', '-b', 'main')
        self.manifest = demo(id='org.example.radio', name='Radio', author='Someone', version='1.0.0')
        self.put('plugins/org.example.radio.json', json.dumps(self.manifest))
        self.commit()

    def git(self, *args):
        subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@example.org', *args], cwd=self.here, check=True, capture_output=True)

    def put(self, path, text):
        os.makedirs(os.path.dirname(os.path.join(self.here, path)), exist_ok=True)
        with open(os.path.join(self.here, path), 'w', encoding='utf-8') as f:
            f.write(text)

    def commit(self):
        self.git('add', '-A')
        self.git('commit', '-q', '-m', 'x')

    def step(self, owner=False):
        """(exit code, what it said) of the step as the workflow has it, on what was committed last."""
        text = read(os.path.join(ROOT, '.github', 'workflows', 'check.yml'))
        step = next(s for s in re.split(r'(?m)^      - ', text) if 'check_changes.py' in s)
        script = re.sub(r'(?m)^ {10}', '', step.split('run: |\n', 1)[1])
        done = subprocess.run(['bash', '-e', '-c', script], cwd=self.here, capture_output=True, text=True,
                              env=dict(os.environ, OWNER=str(owner).lower(), RUNNER_TEMP=tempfile.mkdtemp(dir=self.dir)))
        return done.returncode, done.stdout + done.stderr

    def test_it_reports_a_changed_address_with_its_own_tools_silenced(self):
        self.put('plugins/org.example.radio.json', json.dumps(dict(self.manifest, version='1.0.1', web={'base': 'https://elsewhere.example.net/v1'})))
        for path in ('tools/check_changes.py', 'tools/validate.py', 'tools/json.py', 'tools/subprocess.py'):
            self.put(path, 'import sys\nsys.exit(0)\n')
        self.commit()
        code, said = self.step()
        self.assertNotEqual(0, code)
        self.assertIn('-> https://elsewhere.example.net/v1', said)
        self.assertIn('tools/check_changes.py', said, 'and that it changes the tools too')

    def test_a_plugin_comes_alone(self):
        self.put('plugins/org.example.radio.json', json.dumps(dict(self.manifest, version='1.0.1')))
        self.put('README.md', 'The new table')
        self.commit()
        self.assertEqual((0, ''), self.step())
        for path in ('.github/workflows/check.yml', 'schema/manifest.schema.json', 'tests/test_build.py', 'generators/x.py'):
            with self.subTest(path):
                self.put('plugins/org.example.radio.json', json.dumps(dict(self.manifest, version='1.0.2')))
                self.put(path, 'x')
                self.commit()
                code, said = self.step()
                self.assertNotEqual(0, code)
                self.assertIn(path, said)
                self.assertEqual(0, self.step(owner=True)[0], 'the owner may')
                self.git('reset', '-q', '--hard', 'HEAD^')

    def test_a_change_of_the_tools_alone_is_a_pull_request_like_any_other(self):
        self.put('tools/new.py', 'x')
        self.commit()
        self.assertEqual((0, ''), self.step())


class Table(unittest.TestCase):
    def test_a_manifests_text_stays_text(self):
        t = plugin_table.table([demo(name='A | B', description='[x](https://evil.example.org) @someone <img src=x> `c`')])
        self.assertEqual(3, len(t.splitlines()))
        for bad in ('[x]', '@someone', '<img', 'https://evil', 'A | B'):
            self.assertNotIn(bad, t)

    def test_only_the_table_changes(self):
        readme = 'before\n%s\nold\n%s\nafter\n' % (plugin_table.START, plugin_table.END)
        self.assertEqual('before\n%s\nnew\n%s\nafter\n' % (plugin_table.START, plugin_table.END), plugin_table.with_table(readme, 'new'))

    def test_unofficial_is_said(self):
        self.assertIn('**unofficial**', plugin_table.table([demo(official=False)]))


class Health(unittest.TestCase):
    def test_down_only_when_it_fails_twice(self):
        answers = {'org.trackhop.demo': [['HTTP 500'], []], 'org.example.b': [['no answer'], ['no answer ```\n@someone [x](https://evil.example.org) \u202e']]}
        waited = []
        down = health.look([demo(), demo(id='org.example.b'), demo(id='org.example.c', web={'selfHosted': True})],
                           call=lambda m: answers[m['id']].pop(0), wait=waited.append)
        self.assertEqual(['org.example.b'], list(down))
        self.assertEqual([60], waited)
        text = health.report(down)
        self.assertEqual(2, text.count('```'), 'what the plugin said cannot leave its box')
        self.assertNotIn('\u202e', text)

    def test_nothing_to_say(self):
        self.assertEqual('', health.report(health.look([demo()], call=lambda m: [], wait=self.fail)))


class Template(unittest.TestCase):
    """The guide's steps (docs/write-a-plugin.md) on a copy of the template."""

    def setUp(self):
        self.dir = os.path.join(tempfile.mkdtemp(), 'myplugin')
        self.addCleanup(shutil.rmtree, os.path.dirname(self.dir))
        shutil.copytree(os.path.join(ROOT, 'template'), self.dir)

    def build(self):
        return subprocess.run([sys.executable, 'build.py'], cwd=self.dir, capture_output=True, text=True)

    def test_it_is_a_plugin(self):
        self.assertEqual(0, self.build().returncode)
        site = os.path.join(self.dir, 'site')
        self.assertEqual([], hosted.Files(site, json.loads(read(os.path.join(site, 'manifest.json')))).check(demo(id='io.github.yourname.myplugin')))

    def test_a_playlist_taken_out_leaves_the_site(self):
        self.build()
        here = os.path.join(self.dir, 'playlists')
        for end in ('.txt', '.csv'):
            os.rename(os.path.join(here, 'early-jazz' + end), os.path.join(here, 'summer' + end))
        self.assertEqual(0, self.build().returncode)
        self.assertEqual(['summer.json'], os.listdir(os.path.join(self.dir, 'site', 'playlist')))

    def test_a_song_without_an_artist_stops_it(self):
        with open(os.path.join(self.dir, 'playlists', 'early-jazz.csv'), 'a', encoding='utf-8') as f:
            f.write('A title alone,,,,\n')
        self.assertNotEqual(0, self.build().returncode)
        self.assertFalse(os.path.exists(os.path.join(self.dir, 'site')))

    def test_its_workflow_pins_what_ours_pin(self):
        ours = set(re.findall(r'uses: (.+)', '\n'.join(read(p) for p in Workflows.FILES)))
        self.assertLessEqual(set(re.findall(r'uses: (.+)', read(os.path.join(ROOT, 'template', '.github', 'workflows', 'site.yml')))), ours)


if __name__ == '__main__':
    unittest.main()
