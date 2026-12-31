#!/usr/bin/env python3
"""Builds the files Trackhop reads from plugins/*.json.

    python3 tools/build_index.py --out dist [--generated 2026-12-15T10:00:00Z] [--checked]

Writes, in --out:
  index.json       every plugin                                   {"index": 1, "channel": "full", "generated", "plugins": [...], "off"?: [...]}
  index-play.json  official plugins with "play": true only        (same format)
The publishing workflow signs each file afterwards (<file>.sig, Ed25519, base64).

"generated" is the time of the last commit in the workflow (--generated, or SOURCE_DATE_EPOCH, or now):
Trackhop refuses a file older than the copy it already has, so it must never go back.
"channel" is "full" in index.json and "play" in index-play.json: signed, so that neither file passes
for the other in an app that asks for one of them.
"off" is off.json, when there is one: ids of plugins built into Trackhop that every Trackhop is to
switch off. It is all the registry can do to those: a manifest here with one of their ids is not used.
Nothing is written when a manifest has a problem (exit code 1).
--checked is for the job that signs: the manifests of this very commit passed every check in the job before, so they are
only read strictly here, and Python's standard library is enough: no package is installed where the key is.
"""
import argparse
import datetime
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import validate  # noqa: E402

INDEX_FORMAT = 1
MAX_PLUGINS = 500                  # PluginCatalog.MAX_PLUGINS in the app
MAX_INDEX_BYTES = 1_000_000        # PluginRegistry.MAX_INDEX_BYTES


def on_play(m):
    return m.get('play') is True and m.get('official') is True


def generated_now(arg):
    if arg:
        datetime.datetime.strptime(arg, '%Y-%m-%dT%H:%M:%SZ')  # the one form every reader parses
        return arg
    epoch = os.environ.get('SOURCE_DATE_EPOCH')
    when = datetime.datetime.fromtimestamp(int(epoch), datetime.timezone.utc) if epoch else datetime.datetime.now(datetime.timezone.utc)
    return when.strftime('%Y-%m-%dT%H:%M:%SZ')


def named(text, name):
    """The problems of a manifest that was checked before: strict JSON, an object, in the file of its id."""
    try:
        m = validate.load_strict(text)
    except ValueError as e:
        return ['not valid JSON: %s' % e]
    return [] if isinstance(m, dict) and '%s.json' % m.get('id') == name else ['not the manifest of this id']


def load(plugins_dir, checked=False):
    """(manifests sorted by id, problems)."""
    manifests, problems, ids = [], [], {}
    for name in sorted(os.listdir(plugins_dir)):
        if not name.endswith('.json'):
            continue
        with open(os.path.join(plugins_dir, name), encoding='utf-8') as f:
            text = f.read()
        found = named(text, name) if checked else validate.problems(text, name)
        if found:
            problems += ['%s: %s' % (name, p) for p in found]
            continue
        m = validate.load_strict(text)
        if validate.store_words(m):
            problems += ['%s: %s' % (name, p) for p in validate.store_words(m)]
            continue
        if m['id'] in ids:
            problems.append('%s: the id is also used by %s' % (name, ids[m['id']]))
            continue
        ids[m['id']] = name
        manifests.append(m)
    if len(manifests) > MAX_PLUGINS:
        problems.append('more than %d plugins: Trackhop reads only the first %d' % (MAX_PLUGINS, MAX_PLUGINS))
    return sorted(manifests, key=lambda m: m['id']), problems


def load_off(path):
    """The ids of off.json ([] without the file)."""
    if not os.path.exists(path):
        return []
    with open(path, encoding='utf-8') as f:
        ids = validate.load_strict(f.read())
    if not isinstance(ids, list) or not all(isinstance(i, str) and i.startswith('org.trackhop.') for i in ids):
        raise ValueError('off.json: a list of org.trackhop.* ids')
    return sorted(set(ids))


def build(manifests, generated, off=()):
    """{file name: bytes}."""
    def encode(obj):
        return (json.dumps(obj, ensure_ascii=False, separators=(',', ':')) + '\n').encode('utf-8')

    def index(channel, plugins):
        return encode(dict({'index': INDEX_FORMAT, 'channel': channel, 'generated': generated, 'plugins': plugins}, **({'off': list(off)} if off else {})))

    files = {
        'index.json': index('full', manifests),
        'index-play.json': index('play', [m for m in manifests if on_play(m)]),
    }
    for name in files:
        if len(files[name]) > MAX_INDEX_BYTES:
            raise ValueError('%s is %d bytes, Trackhop reads at most %d' % (name, len(files[name]), MAX_INDEX_BYTES))
    return files


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--plugins', default=os.path.join(os.path.dirname(HERE), 'plugins'))
    ap.add_argument('--out', required=True)
    ap.add_argument('--generated', help='UTC time as 2026-12-15T10:00:00Z (default: SOURCE_DATE_EPOCH or now)')
    ap.add_argument('--checked', action='store_true', help='the manifests passed the checks before: no schema needed')
    args = ap.parse_args(argv[1:])
    manifests, problems = load(args.plugins, args.checked)
    if problems:
        for p in problems:
            print(p)
        return 1
    try:
        files = build(manifests, generated_now(args.generated), load_off(os.path.join(args.plugins, os.pardir, 'off.json')))
    except ValueError as e:
        print(e)
        return 1
    os.makedirs(args.out, exist_ok=True)
    for name, data in files.items():
        with open(os.path.join(args.out, name), 'wb') as f:
            f.write(data)
    print('%d plugins, %d for the store builds' % (len(manifests), sum(1 for m in manifests if on_play(m))), file=sys.stderr)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
