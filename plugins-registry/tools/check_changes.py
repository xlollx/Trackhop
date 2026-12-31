#!/usr/bin/env python3
"""Checks what a pull request changes in plugins/, against its base commit.

    python3 tools/check_changes.py <base commit> [--owner]

- A changed plugin needs a higher "version" (Trackhop shows the update by it).
- Ids under org.trackhop. are Trackhop's own: only the repository owner may add or change them
  (--owner, set by the workflow).
- What a plugin's users agreed to (its address, its key's header, that it is official, the links it is
  sent) is printed old and new when it changes, and only the owner may change it: the apps ask each user again.
- A pull request of anybody else that adds or changes a plugin changes nothing but plugins/ and README.md: what
  checks it would come from it too.
- off.json (plugins built into Trackhop that are switched off) and notices.json (what Trackhop says to everybody) are the owner's.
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
    return str(m.get('id') or '').startswith('org.trackhop.')


def agreed(m):
    """What the user agreed to, by name, as PluginChange.of reads it in the app."""
    web = m.get('web') if isinstance(m.get('web'), dict) else {}
    auth = m.get('auth') if isinstance(m.get('auth'), dict) else {}
    return {
        'address': ('the user\'s server' if web.get('selfHosted') else str(web.get('base'))) + str(web.get('path') or ''),
        'key': ' '.join(str(auth[k]) for k in ('type', 'header', 'scheme') if auth.get(k)),
        'official': str(m.get('official')),
        'urlPatterns': ', '.join(sorted(map(str, m.get('urlPatterns') or []))) or 'none',
    }


def git(*args):
    return subprocess.run(['git', *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def changes(base):
    """[(status, path)] for plugins/*.json, off.json and notices.json, renames split into a removal and an addition."""
    out = []
    for line in git('diff', '--name-status', '--no-renames', base, '--', 'plugins', 'off.json', 'notices.json').splitlines():
        status, path = line.split('\t', 1)
        if path.endswith('.json'):
            out.append((status[0], path))
    return out


def besides(base):
    """What the last commit changes since [base] that a plugin's pull request has no reason to change."""
    return [p for p in git('diff', '--name-only', '--no-renames', '-z', base, 'HEAD').split('\0')
            if p and p != 'README.md' and not p.startswith('plugins/')]


def check(base, owner, read_old=None, read_new=None, listed=None, others=None):
    read_old = read_old or (lambda p: git('show', '%s:%s' % (base, p)))
    read_new = read_new or (lambda p: open(os.path.join(ROOT, p), encoding='utf-8').read())
    problems, notes = [], []
    if listed is None:
        listed, others = changes(base), besides(base)
    if others and not owner and any(path.startswith('plugins/') for _, path in listed):
        problems.append('a pull request with a plugin changes only plugins/ and README.md. Another one for: %s' % ', '.join(others[:20]))
    for status, path in listed:
        if path == 'off.json':
            (notes if owner else problems).append('off.json: switches off plugins built into Trackhop, for the repository owner only')
            continue
        if path == 'notices.json':
            (notes if owner else problems).append('notices.json: shown inside Trackhop to everybody, for the repository owner only')
            continue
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
        if old:
            before, after = agreed(old), agreed(m)
            for field in before:
                if before[field] != after[field]:
                    (notes if owner else problems).append('%s: %s changes: %s -> %s%s' % (path, field, before[field], after[field], '' if owner else ' (for the repository owner only)'))
        if reserved(m) or (old and reserved(old)):
            if not owner:
                problems.append("%s: org.trackhop.* ids are for the repository owner only" % path)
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
