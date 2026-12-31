#!/usr/bin/env python3
"""Checks notices.json and builds the file of notices Trackhop reads (docs/notices.md).

    python3 tools/build_notices.py [--out dist] [--generated 2027-01-10T08:00:00Z]

notices.json is the list as it is written by hand: [] when there is nothing to say. Writes, in --out:
  notices.json     {"format": 1, "generated", "notices": [...]}, without the notices whose last day is over
Says each notice in words, for whoever looks at the run. Nothing is written when one has a problem (exit code 1).

"generated" is the time of the run: the number that only grows. Trackhop refuses a file older than the copy it has,
so an old one served again changes nothing. Python's standard library alone: it runs where the key is.
"""
import argparse
import datetime
import json
import os
import re
import sys
from urllib.parse import urlsplit

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import build_index  # noqa: E402
import validate  # noqa: E402

FORMAT = 1                          # SiteNotices.FORMAT in the app, and the limits under it
MAX_NOTICES = 5
MAX_TEXT = 300
MAX_DAYS = 90
LANGUAGES = ('en', 'it', 'fr', 'de', 'es', 'pt-BR', 'pl', 'ru', 'tr', 'zh', 'ja', 'ko')
PLACES = {'app': 'Trackhop from GitHub and F-Droid', 'store': 'the store versions', 'server': 'Docker, Desktop and iPhone'}
NEEDED = {'id', 'from', 'to', 'until', 'in', 'text'}
FIELDS = NEEDED | {'services', 'link'}
# What the store versions and their texts never speak of.
NOT_IN_STORES = re.compile(r'bridge|plug-?in|unofficial|\bapk\b|github', re.I)


def day(value):
    try:
        return datetime.datetime.strptime(value, '%Y-%m-%d').date() if isinstance(value, str) and len(value) == 10 else None
    except ValueError:
        return None


def version(value):
    m = re.fullmatch(r'(\d{1,4})\.(\d{1,4})\.(\d{1,4})', value) if isinstance(value, str) else None
    return tuple(int(n) for n in m.groups()) if m else None


def ours(link):
    """A page of https://trackhop.org, written plainly."""
    if not isinstance(link, str) or not re.fullmatch(r'[!-~]{1,300}', link) or '\\' in link:
        return False
    try:
        u = urlsplit(link)
    except ValueError:
        return False
    return u.scheme == 'https' and u.netloc == 'trackhop.org'


def words(tag, text, store):
    """What is wrong with a notice's text in one language."""
    if tag not in LANGUAGES:
        yield 'no such language in Trackhop: %s' % quoted(tag)
        return
    if not isinstance(text, str) or not text.strip() or len(text) > MAX_TEXT:
        yield 'text %s: from 1 to %d characters' % (tag, MAX_TEXT)
        return
    if not text.isprintable():
        yield 'text %s: one line, with no hidden character' % tag
    if '://' in text or 'www.' in text.lower() or re.search(r'<[a-z/!]', text, re.I):
        yield 'text %s: plain words only, no address ("link" has it) and no HTML' % tag
    if store and NOT_IN_STORES.search(text):
        yield 'text %s: not a word for the store versions: %s' % (tag, NOT_IN_STORES.search(text).group())


def quoted(value):
    """Somebody else's words in a line of the log: on one line, never the start of one."""
    return json.dumps(value)[:60]


def problems(notice, today):
    """What is wrong with one notice, in words."""
    if not isinstance(notice, dict):
        return ['a notice is {"id": ..., "text": {...}, ...}']
    out = ['no field %s' % quoted(f) for f in sorted(NEEDED - set(notice))] + ['unknown field %s' % quoted(f) for f in sorted(set(notice) - FIELDS)]
    if out:
        return out
    if not isinstance(notice['id'], str) or not re.fullmatch(r'[a-z0-9-]{1,40}', notice['id']):
        out.append('id: small letters, digits and hyphens, 40 at most')
    services = notice.get('services', [])
    if not isinstance(services, list) or not all(isinstance(s, str) and re.fullmatch(r'[a-z0-9_-]{1,40}', s) for s in services):
        out.append('services: a list of service ids, like ["deezer"]')
    first, last = version(notice['from']), version(notice['to'])
    if not first or not last or first > last:
        out.append('from, to: the first and the last version that show it, like "2.6.0"')
    until = day(notice['until'])
    if not until:
        out.append('until: its last day, like "2027-01-31"')
    elif until > today + datetime.timedelta(days=MAX_DAYS):
        out.append('until: %d days from now at most' % MAX_DAYS)
    places = notice['in']
    if not isinstance(places, list) or not places or not all(isinstance(p, str) and p in PLACES for p in places):
        out.append('in: a list of app, store, server')
        places = []
    if not isinstance(notice['text'], dict) or 'en' not in notice['text']:
        out.append('text: {"en": "..."} at least')
    else:
        for tag, text in notice['text'].items():
            out += words(tag, text, 'store' in places)
    if 'link' in notice and not ours(notice['link']):
        out.append('link: a page of https://trackhop.org')
    return out


def check(notices, today):
    """What is wrong with the whole list."""
    if not isinstance(notices, list):
        return ['notices.json is a list: [] when there is nothing to say']
    out = ['%s: %s' % (quoted(n.get('id')) if isinstance(n, dict) else '?', p) for n in notices for p in problems(n, today)]
    ids = [n['id'] for n in notices if isinstance(n, dict) and isinstance(n.get('id'), str)]
    out += ['%s: used twice' % quoted(i) for i in sorted(set(ids)) if ids.count(i) > 1]
    if len(current(notices, today) if not out else notices) > MAX_NOTICES:
        out.append('more than %d notices at once' % MAX_NOTICES)
    return out


def current(notices, today):
    return [n for n in notices if day(n['until']) >= today]


def said(notices, today):
    """The list in words, as Markdown."""
    if not notices:
        return 'No notice: nothing is shown in Trackhop.\n'
    out = ''
    for n in notices:
        over = day(n['until']) < today
        out += '- **%s**: %s\n' % (n['id'], 'its last day was %s, **left out**' % n['until'] if over else 'shown until %s, in %s, versions %s to %s, on the card of: %s' % (
            n['until'], ' and '.join(PLACES[p] for p in n['in']), n['from'], n['to'], ', '.join(n.get('services', [])) or 'no service (the bell only)'))
        out += '  > %s\n' % n['text']['en']
        missing = [tag for tag in LANGUAGES if tag not in n['text']]
        if missing and not over:
            out += '  > (in English for: %s)\n' % ', '.join(missing)
    return out


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--file', default=os.path.join(os.path.dirname(HERE), 'notices.json'))
    ap.add_argument('--out', help='where to write it; without, it is only checked')
    ap.add_argument('--generated', help='UTC time as 2027-01-10T08:00:00Z (default: SOURCE_DATE_EPOCH or now)')
    args = ap.parse_args(argv[1:])
    generated = build_index.generated_now(args.generated)
    today = day(generated[:10])
    with open(args.file, encoding='utf-8') as f:
        text = f.read()
    try:
        notices = validate.load_strict(text)
    except ValueError as e:
        print('notices.json: not valid JSON: %s' % e)
        return 1
    found = check(notices, today)
    if found:
        print('\n'.join('notices.json: ' + p for p in found))
        return 1
    print(said(notices, today), end='')
    if args.out:
        os.makedirs(args.out, exist_ok=True)
        doc = {'format': FORMAT, 'generated': generated, 'notices': current(notices, today)}
        with open(os.path.join(args.out, 'notices.json'), 'wb') as f:
            f.write((json.dumps(doc, ensure_ascii=False, separators=(',', ':')) + '\n').encode('utf-8'))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
