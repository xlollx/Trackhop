#!/usr/bin/env python3
"""Playlists of songs from Wikidata: by year and decade, by genre and language.

    python3 generators/wikidata_songs.py --out data          # both plugins, about ten minutes

Wikidata's data is in the public domain (CC0). "Best known" is one plain measure: in how many languages
Wikipedia has a page about the song. Nobody's chart, no opinion, no listening data.

Source: the Wikidata Query Service, about 150 questions a week, one after the other (docs/sources.md).
"""
import argparse
import datetime
import os
import re
import sys
import unicodedata
import urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from static_plugin import Folder, Source, SourceError, text  # noqa: E402

SPARQL = 'https://query.wikidata.org/sparql'
ENTITY = 'http://www.wikidata.org/entity/'
# Song, single, music track with vocals, instrumental single, audio track. Albums are none of these.
KINDS = ('Q7366', 'Q134556', 'Q105543609', 'Q55850593', 'Q7302866')
SIZE = 100
PER_ARTIST = 5     # else a decade is Queen, Madonna and Michael Jackson
FIRST_YEAR = 1956  # before, too few songs have their year in Wikidata
MAX_ARTISTS = 3    # more: usually everybody who ever sang it, not who made it
NEW_ENOUGH = 1950  # for languages: before, many of the songs with a page are marches and anthems
LABELS = ('en', 'mul', 'de', 'fr', 'es', 'it', 'nl', 'sv', 'pl', 'pt')
ISRC = re.compile(r'^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$')

GENRES = {
    'alternative-rock': ('Alternative rock', 'Q11366'), 'blues': ('Blues', 'Q9759'), 'blues-rock': ('Blues rock', 'Q193355'),
    'chanson': ('Chanson', 'Q1062400'), 'country': ('Country', 'Q83440'), 'dance-pop': ('Dance-pop', 'Q211756'),
    'disco': ('Disco', 'Q58339'), 'electropop': ('Electropop', 'Q188450'), 'eurodance': ('Eurodance', 'Q216961'),
    'folk-rock': ('Folk rock', 'Q186472'), 'funk': ('Funk', 'Q164444'), 'glam-rock': ('Glam rock', 'Q76092'), 'grunge': ('Grunge', 'Q11365'),
    'hard-rock': ('Hard rock', 'Q83270'), 'heavy-metal': ('Heavy metal', 'Q38848'), 'hip-hop': ('Hip-hop', 'Q11401'),
    'house': ('House', 'Q20502'), 'indie-rock': ('Indie rock', 'Q183504'), 'j-pop': ('J-pop', 'Q131578'), 'jazz': ('Jazz', 'Q8341'),
    'k-pop': ('K-pop', 'Q213665'), 'latin-pop': ('Latin pop', 'Q547137'), 'new-wave': ('New wave', 'Q187760'), 'nu-metal': ('Nu metal', 'Q263734'),
    'pop': ('Pop', 'Q37073'), 'pop-punk': ('Pop-punk', 'Q487914'), 'progressive-rock': ('Progressive rock', 'Q49451'),
    'psychedelic-rock': ('Psychedelic rock', 'Q206159'), 'reggae': ('Reggae', 'Q9794'), 'reggaeton': ('Reggaeton', 'Q202930'),
    'rnb': ('Contemporary R&B', 'Q850412'), 'rock': ('Rock', 'Q11399'), 'rock-and-roll': ('Rock and roll', 'Q7749'), 'soft-rock': ('Soft rock', 'Q217191'),
    'soul': ('Soul', 'Q131272'), 'synth-pop': ('Synth-pop', 'Q1298934'), 'thrash-metal': ('Thrash metal', 'Q483352'), 'trap': ('Trap', 'Q2913982'),
}
LANGUAGES = {
    'dutch': ('Dutch', 'Q7411'), 'finnish': ('Finnish', 'Q1412'), 'french': ('French', 'Q150'), 'german': ('German', 'Q188'),
    'hebrew': ('Hebrew', 'Q9288'), 'hindi': ('Hindi', 'Q1568'), 'italian': ('Italian', 'Q652'), 'japanese': ('Japanese', 'Q5287'),
    'korean': ('Korean', 'Q9176'), 'portuguese': ('Portuguese', 'Q5146', 'Q750553'), 'russian': ('Russian', 'Q7737'),
    'spanish': ('Spanish', 'Q1321'), 'swedish': ('Swedish', 'Q9027'), 'turkish': ('Turkish', 'Q256'),
}


class Wikidata:
    def __init__(self, source=None):
        self.source = source or Source()

    def rows(self, query):
        """The answer's rows as plain dicts. SourceError when the answer is cut or not one."""
        body = urllib.parse.urlencode({'query': query}).encode('ascii')
        answer = self.source.json(SPARQL, body, {'Accept': 'application/sparql-results+json', 'Content-Type': 'application/x-www-form-urlencoded'})
        try:
            return [{k: str(v['value']) for k, v in row.items()} for row in answer['results']['bindings']]
        except (KeyError, TypeError, AttributeError) as e:
            raise SourceError('an answer that is not a table (%s)' % e) from None

    def table(self, prop, least):
        """{song id: (Wikipedia pages, {values of [prop]})} of every song with a performer and [least] pages or more."""
        out = {}
        for kind in KINDS:
            rows = self.rows('SELECT DISTINCT ?s ?links ?v WHERE { ?s wdt:P31 wd:%s ; wikibase:sitelinks ?links . FILTER(?links >= %d) ?s wdt:P175 [] ; wdt:%s ?v }'
                             % (kind, least, prop))
            if not rows and kind in KINDS[:3]:
                raise SourceError('no song at all of kind %s' % kind)
            for r in rows:
                if not r.get('links', '').isdigit() or 'v' not in r:
                    raise SourceError('a row that is not a song: %s' % str(r)[:80])
                out.setdefault(item(r['s']), (int(r['links']), set()))[1].add(r['v'].replace(ENTITY, ''))
        return out

    def details(self, songs):
        """{song id: track} of the ones that have a name and a performer."""
        out = {}
        for i in range(0, len(songs), 150):
            facts = {}
            for r in self.rows(DETAILS % (' '.join('wd:' + s for s in songs[i:i + 150]), ', '.join('"%s"' % x for x in LABELS))):
                facts.setdefault(item(r['s']), []).append((r['k'], r.get('p', ''), r.get('n', '0'), r['v']))
            for s, rows in facts.items():
                t = track(s, rows)
                if t:
                    out[s] = t
        return out


DETAILS = '''SELECT DISTINCT ?s ?k ?p ?n ?v WHERE { VALUES ?s { %s }
 { ?s rdfs:label ?v . BIND(LANG(?v) AS ?l) FILTER(?l IN (%s)) BIND(CONCAT("label:", ?l) AS ?k) }
 UNION { ?s wdt:P1476 ?v . BIND("title" AS ?k) }
 UNION { ?page schema:about ?s ; schema:isPartOf <https://en.wikipedia.org/> ; schema:name ?v . BIND("page" AS ?k) }
 UNION { ?s schema:description ?v . FILTER(LANG(?v) = "en") BIND("about" AS ?k) }
 UNION { ?s wdt:P175 ?p . ?p wikibase:sitelinks ?n ; rdfs:label ?v . FILTER(LANG(?v) IN ("en", "mul")) BIND(CONCAT("artist:", LANG(?v)) AS ?k) }
 UNION { ?s wdt:P175 ?p . ?p wikibase:sitelinks ?n . ?page schema:about ?p ; schema:isPartOf <https://en.wikipedia.org/> ; schema:name ?v . BIND("artist:page" AS ?k) }
 UNION { ?s wdt:P1243 ?v . BIND("isrc" AS ?k) }
 UNION { ?s p:P2047/psn:P2047/wikibase:quantityAmount ?v . BIND("seconds" AS ?k) }
}'''


def item(uri):
    q = uri[len(ENTITY):] if uri.startswith(ENTITY) else ''
    if not re.match(r'^Q[1-9][0-9]*$', q):
        raise SourceError('not an item: %s' % uri[:80])
    return q


def plain(s):
    s = unicodedata.normalize('NFKD', s).casefold()
    return ''.join(c for c in s if c.isalnum())


def bare(s):
    """A page's or a label's name without what Wikipedia adds to tell it apart, and without a single's other side."""
    s = re.sub(r' \((?:[^()]* )?(?:song|single|composition|instrumental|track)\)$', '', s)
    return s.split(' / ')[0].strip()


def name_of(rows):
    """
    The song's name: its English label when another source in the item agrees (the English page, the title, another
    language's label), else what those agree on. One label is one edit away from a joke.
    """
    labels = {k[6:]: bare(v) for k, _, _, v in rows if k.startswith('label:')}
    others = [bare(v) for k, _, _, v in rows if k in ('page', 'title')] + [v for lang, v in sorted(labels.items()) if lang not in ('en', 'mul')]
    label = labels.get('en') or labels.get('mul')
    if label and (not others or plain(label) in {plain(o) for o in others}):
        return label
    counts = {}
    for o in others:
        counts.setdefault(plain(o), []).append(o)
    best = max(counts.values(), key=len, default=None)
    return best[0] if best and len(best) > 1 else next((bare(v) for k, _, _, v in rows if k == 'page'), None) or label


def performers(rows):
    """
    Who made it, the main one first. Wikidata names everybody who ever sang it, without saying who was first; the
    song's short description does ("1986 single by Europe"). When it names nobody, all of them, the best known first.
    """
    found = {}
    for k, p, n, v in rows:
        if k.startswith('artist:'):
            found.setdefault(p, [int(n), {}])[1][k[7:]] = v
    names = []
    for _, (_, by) in sorted(found.items(), key=lambda e: (-e[1][0], e[0])):
        # The page's title before the label: it is harder to change for fun.
        n = text(re.sub(r' \([^()]*\)$', '', by.get('page') or by.get('en') or by.get('mul') or ''), 200)
        if not n:
            return []
        names.append(n)
    about = ' '.join(v for k, _, _, v in rows if k == 'about')
    at = {n: re.search(r'(?<!\w)%s(?!\w)' % re.escape(n), about, re.I) for n in names}
    named = sorted((n for n in names if at[n]), key=lambda n: at[n].start())
    names = named or names
    return names if len(names) <= MAX_ARTISTS else []


def track(song, rows):
    title, names = text(name_of(rows), 300), performers(rows)
    if not title or not names:
        return None
    t = {'id': song, 'title': title, 'artists': names, 'url': 'https://www.wikidata.org/wiki/' + song}
    # Only what is not in doubt: two lengths or two codes are two recordings.
    seconds = {float(v) for k, _, _, v in rows if k == 'seconds'}
    if len(seconds) == 1 and 60 <= min(seconds) <= 1800:
        t['durationMs'] = int(min(seconds) * 1000)
    codes = {v.replace('-', '').upper() for k, _, _, v in rows if k == 'isrc'}
    if len(codes) == 1 and ISRC.match(min(codes)):
        t['isrc'] = min(codes)
    return t


def chosen(ranked, tracks, before, size=SIZE):
    """
    [size] songs, the best known first, a few of each artist. A song that was in the list stays while it is near
    enough: at the edge many have the same number of pages, and a sync should not add and remove them every week.
    """
    good, seen, of = [], set(), {}
    for t in filter(None, (tracks.get(s) for s in ranked)):
        artist = plain(t['artists'][0]) or t['artists'][0]
        same = (plain(t['title']) or t['title'], artist)
        if same not in seen and of.get(artist, 0) < PER_ARTIST:
            seen.add(same)
            of[artist] = of.get(artist, 0) + 1
            good.append(t)
    kept = {t['id'] for t in good[:int(size * 1.2)] if t['id'] in before}
    for t in good:
        if len(kept) >= size:
            break
        kept.add(t['id'])
    return [t for t in good if t['id'] in kept]


def first_year(days):
    """The year of the earliest date; None when none is one."""
    years = [int(d[:4]) for d in days if re.match(r'^\d{4}-', d)]
    return min(years) if years else None


def best(table, wanted, least, limit):
    """[song id] of the ones [wanted] says yes to, the best known first; the older item first among equals."""
    ids = [s for s, (links, values) in table.items() if links >= least and wanted(s, values)]
    return sorted(ids, key=lambda s: (-table[s][0], int(s[1:])))[:limit]


KNOWN = 'the best known first: the ones with a Wikipedia page in the most languages. At most %d of each artist. From Wikidata (public domain).' % PER_ARTIST


def by_year(wikidata, today):
    """[(playlist id, name, description, [song id])]: the newest year first, then the decades."""
    songs = wikidata.table('P577', 3)
    year = {s: first_year(days) for s, (_, days) in songs.items()}
    lists = []
    for y in range(today.year, FIRST_YEAR - 1, -1):
        lists.append(('year-%d' % y, 'Songs of %d' % y, 'Songs first published in %d, %s' % (y, KNOWN),
                      best(songs, lambda s, _: year[s] == y, 3, 250)))
    for d in range(today.year // 10 * 10, FIRST_YEAR // 10 * 10 - 1, -10):
        lists.append(('decade-%ds' % d, 'Songs of the %ds' % d, 'Songs first published from %d to %d, %s' % (d, d + 9, KNOWN),
                      best(songs, lambda s, _: year[s] and d <= year[s] <= d + 9, 8, 500)))
    return lists


def by_genre(wikidata, today):
    """The same for genres, then languages. A song in two languages is in neither list."""
    genres, tongues, days = wikidata.table('P136', 3), wikidata.table('P407', 2), wikidata.table('P577', 2)
    lists = []
    for k, (name, q) in sorted(GENRES.items(), key=lambda e: e[1][0].casefold()):
        lists.append(('genre-' + k, name, '%s songs, %s' % (name, KNOWN), best(genres, lambda _, of: q in of, 3, 500)))
    for k, (name, *qs) in LANGUAGES.items():
        lists.append(('language-' + k, 'Songs in ' + name, 'Songs in %s, %s' % (name, KNOWN), best(
            tongues, lambda s, of: of <= set(qs) and (first_year(days.get(s, (0, ()))[1]) or 0) >= NEW_ENOUGH, 2, 300)))
    return lists


def make(folder, wikidata, lists, may_lose):
    """Fills [folder], keeping the order of [lists]. Nothing is written before Wikidata has answered everything."""
    known = wikidata.details(sorted({s for *_, ids in lists for s in ids}, key=lambda s: int(s[1:])))
    for pid, name, about, ids in lists:
        folder.put(pid, name, about, chosen(ids, known, {t['id'] for t in folder.tracks(pid)}), at_least=25, may_lose=may_lose)


PLUGINS = {'songs-by-year': by_year, 'songs-by-genre': by_genre}


def main(argv, wikidata=None, now=None):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--out', required=True, help='folder with a folder per plugin; the last good files are read from it')
    ap.add_argument('--only', choices=sorted(PLUGINS))
    ap.add_argument('--accept-losses', action='store_true', help='take playlists that lost many songs too: after a change of the rules here, for example')
    args = ap.parse_args(argv[1:])
    now = now or datetime.datetime.now(datetime.timezone.utc)
    wikidata = wikidata or Wikidata()
    bad = 0
    for plugin, lists_of in PLUGINS.items():
        if args.only not in (None, plugin):
            continue
        folder = Folder(os.path.join(args.out, plugin))
        order = {}
        try:
            lists = lists_of(wikidata, now)
            order = {pid: i for i, (pid, *_) in enumerate(lists)}
            make(folder, wikidata, lists, 1 if args.accept_losses else 0.25)
            folder.finish(lambda p: order.get(p['id'], len(order)), now)
        except SourceError as e:
            print('%s: %s. What was there stays.' % (plugin, e))
        print('%s: %d playlists made, %d offered' % (plugin, folder.written, len(folder.playlists)))
        bad += not folder.written
    # Red when a plugin got nothing new, so that somebody looks: what was there is still there.
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
