#!/usr/bin/env python3
"""Checks what a pull request changes in plugins/, against its base commit.

    python3 tools/check_changes.py <base commit> [--owner]

- A changed plugin needs a higher "version" (Trackhop shows the update by it).
- Ids under org.trackhop. and Android packages under com.xlollx.songport are Trackhop's own:
  only the repository owner may add or change them (--owner, set by the workflow).
- A plugin that gains "play": true is printed for the maintainer, who decides on each.

Exit code 0: fine; 1: a problem (printed).
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, HERE)

import validate  # noqa: E402


def version(text):
    try:
        v = validate.load_strict(text).get('version')
        return tuple(int(x) for x in v.split('.'))
    except Exception:
        return None


def reserved(m):
    pkg = ((m.get('app') or {}).get('android') or {}).get('package') or ''
    pid = m.get('id') or ''
    return pid.startswith('org.trackhop.') or pkg == 'com.xlollx.songport' or pkg.startswith('com.xlollx.songport.')


def git(*args):
    return subprocess.run(['git', *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def changes(base):
    """[(status, path)] for plugins/*.json, renames split into a removal and an addition."""
    out = []
    for line in git('diff', '--name-status', '--no-renames', base, '--', 'plugins').splitlines():
        status, path = line.split('\t', 1)
        if path.endswith('.json'):
            out.append((status[0], path))
    return out


def check(base, owner, read_old=None, read_new=None, listed=None):
    read_old = read_old or (lambda p: git('show', '%s:%s' % (base, p)))
    read_new = read_new or (lambda p: open(os.path.join(ROOT, p), encoding='utf-8').read())
    problems, notes = [], []
    for status, path in (listed if listed is not None else changes(base)):
        if status == 'D':
            notes.append('%s: removed' % path)
            continue
        text = read_new(path)
        try:
            m = validate.load_strict(text)
        except Exception:
            continue  # validate.py reports it
        if not isinstance(m, dict):
            continue
        old = None
        if status == 'M':
            old_text = read_old(path)
            old = validate.load_strict(old_text) if version(old_text) else None
            if version(text) is None or version(old_text) is not None and version(text) <= version(old_text):
                problems.append('%s: a changed plugin needs a higher version than %s' % (path, (old or {}).get('version')))
        if reserved(m) or (old and reserved(old)):
            if not owner:
                problems.append("%s: org.trackhop.* ids and Trackhop's own packages are for the repository owner only" % path)
        if m.get('play') is True and not (old and old.get('play') is True):
            notes.append('%s: asks to be offered by the store builds ("play": true), the maintainer decides' % path)
    return problems, notes


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    problems, notes = check(argv[1], '--owner' in argv[2:])
    for n in notes:
        print('note: ' + n)
    for p in problems:
        print(p)
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
