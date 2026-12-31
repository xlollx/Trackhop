#!/usr/bin/env python3
"""Calls every listed plugin with a fixed address the way Trackhop does, and writes what is wrong.

    python3 tools/health.py --out report.md

The report is Markdown, empty when every plugin answers. What a plugin answered is quoted as plain text:
it can hold no link, no mention and no markup. Used by the weekly workflow (.github/workflows/health.yml).
A plugin gets a second try, a minute later, before it is called down. Exit code 0 in both cases.
"""
import argparse
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, HERE)

import build_index  # noqa: E402
import conformance  # noqa: E402

MAX_LINES = 10


def plain(text):
    """One line of a code block: printable ASCII, no backtick, short."""
    return ''.join(c if ' ' <= c <= '~' and c != '`' else '?' for c in str(text))[:200]


def look(manifests, call=lambda m: conformance.Plugin(m['web']['base']).run(m['id']), wait=time.sleep, pause=60):
    """{id: problems} of the plugins that do not answer as they should, twice in a row."""
    first = [m for m in manifests if m['web'].get('base') and call(m)]
    if not first:
        return {}
    wait(pause)
    again = {m['id']: call(m) for m in first}
    return {pid: found for pid, found in again.items() if found}


def report(down):
    if not down:
        return ''
    out = ['These listed plugins do not answer as Trackhop expects. Each was tried twice, a minute apart.', '']
    for pid, found in sorted(down.items()):
        out += ['### `%s`' % pid, '', '```text'] + [plain(p) for p in found[:MAX_LINES]]
        if len(found) > MAX_LINES:
            out.append('and %d more' % (len(found) - MAX_LINES))
        out += ['```', '']
    out += ['To look closer: `python3 tools/conformance.py <address>`. This issue is updated every week and closes by itself.', '']
    return '\n'.join(out)


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--out', required=True)
    args = ap.parse_args(argv[1:])
    manifests, problems = build_index.load(os.path.join(ROOT, 'plugins'))
    if problems:
        print('\n'.join(problems))
        return 1
    down = look(manifests)
    with open(args.out, 'w', encoding='utf-8') as f:
        f.write(report(down))
    print('%d plugins, %d down' % (len(manifests), len(down)), file=sys.stderr)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
