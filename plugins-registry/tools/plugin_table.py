#!/usr/bin/env python3
"""Writes the table of plugins in README.md from plugins/*.json.

    python3 tools/plugin_table.py           # writes it
    python3 tools/plugin_table.py --check   # exit code 1 when README.md is not up to date (CI)
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, HERE)

import build_index  # noqa: E402

START = '<!-- plugins:start (made by tools/plugin_table.py) -->'
END = '<!-- plugins:end -->'
DOES = {'playlists': 'playlists', 'links': 'links', 'search': 'search', 'write': 'writes'}


def cell(text):
    """A manifest's text inside a table: never a link, an image, a tag, a mention or a new column."""
    return re.sub(r'([\\`*_{}\[\]()#+!|<>~@&:])', lambda m: '&#%d;' % ord(m.group(1)), str(text))


def table(manifests):
    if not manifests:
        return 'The first plugins are on their way.'
    rows = ['| Plugin | What it does | By | Source |', '|---|---|---|---|']
    for m in sorted(manifests, key=lambda m: m['name'].lower()):
        does = ', '.join(DOES[k] for k in DOES if m['capabilities'].get(k) is True)
        kind = 'official sources' if m['official'] else '**unofficial**'
        rows.append('| **%s**<br>`%s` | %s<br>%s · %s | %s | [code](%s) |' % (
            cell(m['name']), m['id'], cell(m['description']), does, kind, cell(m['author']), m['source'].replace('|', '%7C').replace(')', '%29').replace('(', '%28')))
    return '\n'.join(rows)


def with_table(readme, text):
    before, rest = readme.split(START, 1)
    return before + START + '\n' + text + '\n' + END + rest.split(END, 1)[1]


def main(argv):
    manifests, problems = build_index.load(os.path.join(ROOT, 'plugins'))
    if problems:
        print('\n'.join(problems))
        return 1
    path = os.path.join(ROOT, 'README.md')
    with open(path, encoding='utf-8') as f:
        old = f.read()
    new = with_table(old, table(manifests))
    if '--check' in argv[1:]:
        if old != new:
            print('README.md: the table of plugins is not up to date. Run: python3 tools/plugin_table.py')
            return 1
        return 0
    if old != new:
        with open(path, 'w', encoding='utf-8') as f:
            f.write(new)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
