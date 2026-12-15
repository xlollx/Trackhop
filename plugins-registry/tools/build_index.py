#!/usr/bin/env python3
"""Builds the files Trackhop reads from plugins/*.json.

    python3 tools/build_index.py --out dist [--generated 2026-12-15T10:00:00Z]

Writes, in --out:
  index.json       every plugin                                   {"index": 1, "generated", "plugins": [...]}
  index-play.json  official web plugins with "play": true only    (same format)
  trust.json       app plugins: id, package, certificates, lowest version code
                                                                  {"trust": 1, "generated", "apps": [...]}
The publishing workflow signs each file afterwards (<file>.sig, Ed25519, base64).

"generated" is the time of the last commit in the workflow (--generated, or SOURCE_DATE_EPOCH, or now):
Trackhop refuses a file older than the copy it already has, so it must never go back.
Nothing is written when a manifest has a problem (exit code 1).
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
TRUST_FORMAT = 1
MAX_PLUGINS = 500                  # PluginCatalog.MAX_PLUGINS in the app
MAX_INDEX_BYTES = 1_000_000        # PluginRegistry.MAX_INDEX_BYTES
MAX_TRUST_BYTES = 300_000          # PluginTrust


def first_party(package):
    """Trackhop's own packages: the app trusts them by its built-in list only, never by trust.json."""
    return package == 'com.xlollx.songport' or package.startswith('com.xlollx.songport.')


def on_play(m):
    return m.get('kind') == 'web' and m.get('play') is True and m.get('official') is True


def certificate(text):
    return text.replace(':', '').upper()


def generated_now(arg):
    if arg:
        datetime.datetime.strptime(arg, '%Y-%m-%dT%H:%M:%SZ')  # the one form every reader parses
        return arg
    epoch = os.environ.get('SOURCE_DATE_EPOCH')
    when = datetime.datetime.fromtimestamp(int(epoch), datetime.timezone.utc) if epoch else datetime.datetime.now(datetime.timezone.utc)
    return when.strftime('%Y-%m-%dT%H:%M:%SZ')


def load(plugins_dir):
    """(manifests sorted by id, problems)."""
    manifests, problems, ids = [], [], {}
    for name in sorted(os.listdir(plugins_dir)):
        if not name.endswith('.json'):
            continue
        with open(os.path.join(plugins_dir, name), encoding='utf-8') as f:
            text = f.read()
        found = validate.problems(text, name)
        if found:
            problems += ['%s: %s' % (name, p) for p in found]
            continue
        m = validate.load_strict(text)
        if m['id'] in ids:
            problems.append('%s: the id is also used by %s' % (name, ids[m['id']]))
            continue
        ids[m['id']] = name
        manifests.append(m)
    if len(manifests) > MAX_PLUGINS:
        problems.append('more than %d plugins: Trackhop reads only the first %d' % (MAX_PLUGINS, MAX_PLUGINS))
    return sorted(manifests, key=lambda m: m['id']), problems


def build(manifests, generated):
    """{file name: bytes}."""
    def encode(obj):
        return (json.dumps(obj, ensure_ascii=False, separators=(',', ':')) + '\n').encode('utf-8')

    apps = []
    for m in manifests:
        if m['kind'] != 'app':
            continue
        android = m['app']['android']
        if first_party(android['package']):
            continue
        apps.append({
            'id': m['id'],
            'package': android['package'],
            'certificates': [certificate(c) for c in android['certificates']],
            'minVersionCode': android.get('minVersionCode', 1),
        })
    files = {
        'index.json': encode({'index': INDEX_FORMAT, 'generated': generated, 'plugins': manifests}),
        'index-play.json': encode({'index': INDEX_FORMAT, 'generated': generated, 'plugins': [m for m in manifests if on_play(m)]}),
        'trust.json': encode({'trust': TRUST_FORMAT, 'generated': generated, 'apps': apps}),
    }
    for name, limit in (('index.json', MAX_INDEX_BYTES), ('index-play.json', MAX_INDEX_BYTES), ('trust.json', MAX_TRUST_BYTES)):
        if len(files[name]) > limit:
            raise ValueError('%s is %d bytes, Trackhop reads at most %d' % (name, len(files[name]), limit))
    return files


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--plugins', default=os.path.join(os.path.dirname(HERE), 'plugins'))
    ap.add_argument('--out', required=True)
    ap.add_argument('--generated', help='UTC time as 2026-12-15T10:00:00Z (default: SOURCE_DATE_EPOCH or now)')
    args = ap.parse_args(argv[1:])
    manifests, problems = load(args.plugins)
    if problems:
        for p in problems:
            print(p)
        return 1
    try:
        files = build(manifests, generated_now(args.generated))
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
