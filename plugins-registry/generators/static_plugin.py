"""What every generator here needs: polite requests, and a folder of JSON files that is a plugin.

Python's standard library only. A generator makes `<folder>/playlists.json` and `<folder>/playlist/<id>.json`
as docs/contract.md says. The rules this file keeps, so that each generator does not have to:

- a playlist is written whole or not at all, and never replaced by an empty one, by one much shorter or by one
  with most of its songs changed: the last good file stays (`Folder.put`);
- a playlist once offered stays offered, whatever happens to its source;
- what is in the folder from last time is not trusted: no link is followed, no id is a path;
- files are the same, byte by byte, when the songs are the same.
"""
import datetime
import json
import os
import re
import time
import unicodedata
import urllib.error
import urllib.request

MAX_ANSWER = 30_000_000
PLAYLIST_ID = re.compile(r'[a-z0-9][a-z0-9-]{0,99}')
MAX_FILE = 1_900_000   # Trackhop reads 2 MB
MAX_TRACKS = 5000      # in one answer


class SourceError(Exception):
    """The source did not answer, or not with what was expected."""


def user_agent():
    """Says who asks and where to complain: sources want it. On GitHub, this repository's address."""
    contact = os.environ.get('GENERATOR_CONTACT') or (
        'https://github.com/' + os.environ['GITHUB_REPOSITORY'] if os.environ.get('GITHUB_REPOSITORY') else 'run by hand')
    return 'static-plugin-generator/1.0 (%s)' % contact


class Source:
    """One request at a time, with a pause between two, a time limit, a size limit and a few tries."""

    def __init__(self, pause=1.0, timeout=70, tries=4, opener=urllib.request.urlopen, sleep=time.sleep, clock=time.monotonic):
        self.pause, self.timeout, self.tries, self.opener, self.sleep, self.clock = pause, timeout, tries, opener, sleep, clock
        self.asked = 0

    def _whole(self, r):
        """The answer's bytes. The time limit of a connection starts again at every byte; this one does not."""
        end, raw = self.clock() + 2 * self.timeout, bytearray()
        while part := r.read1(1 << 16):
            raw += part
            if len(raw) > MAX_ANSWER:
                raise SourceError('an answer larger than %d MB' % (MAX_ANSWER // 1_000_000))
            if self.clock() > end:
                raise OSError('too slow')
        return bytes(raw)

    def json(self, url, data=None, headers=None):
        """The JSON answer of a GET, or of a POST of [data] (bytes). SourceError when there is none."""
        wait, why = 5, None
        for attempt in range(self.tries):
            self.sleep(self.pause if attempt == 0 else wait)
            self.asked += 1
            req = urllib.request.Request(url, data=data, headers=dict({'User-Agent': user_agent(), 'Accept': 'application/json'}, **(headers or {})))
            try:
                with self.opener(req, timeout=self.timeout) as r:
                    raw = self._whole(r)
                return json.loads(raw.decode('utf-8'))
            except urllib.error.HTTPError as e:
                why = 'HTTP %d' % e.code
                if e.code not in (408, 425, 429) and e.code < 500:
                    break
                asked_for = e.headers.get('Retry-After', '') if e.headers else ''
                wait = min(int(asked_for), 300) if asked_for.isdigit() else wait * 3
            except (urllib.error.URLError, OSError, ValueError) as e:
                why = '%s: %s' % (type(e).__name__, e)
                wait *= 3
        raise SourceError(why)


def text(value, limit):
    """One line without the characters Trackhop takes out, at most [limit] long; None when nothing is left."""
    if not isinstance(value, str):
        return None
    kept = ''.join(' ' if c in '\t\r\n' else c for c in value
                   if c in '\t\r\n\u200c\u200d' or unicodedata.category(c) not in ('Cc', 'Cf', 'Cs', 'Zl', 'Zp'))
    return re.sub(r' +', ' ', kept).strip()[:limit].strip() or None


def _write(path, value):
    data = (json.dumps(value, ensure_ascii=False, separators=(',', ':')) + '\n').encode('utf-8')
    if len(data) > MAX_FILE:
        raise ValueError('%s would be %d bytes' % (os.path.basename(path), len(data)))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path + '.new', 'wb') as f:
        f.write(data)
    os.replace(path + '.new', path)


def _read(path):
    try:
        with open(path, encoding='utf-8') as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


class Folder:
    """The files of one plugin. Put its playlists in, then `finish`."""

    def __init__(self, path, log=print):
        self.path, self.log = path, log
        for where, folders, files in os.walk(path):
            for f in [where] + [os.path.join(where, n) for n in folders + files]:
                if os.path.islink(f):
                    raise ValueError('%s is a link: nothing here makes one' % f)
        old = _read(os.path.join(path, 'playlists.json'))
        old = old if isinstance(old, dict) else {}
        self.updated = old.get('updated')
        # The last good playlists, by id: those whose file is still there and has songs.
        self.playlists = {}
        offered = old.get('playlists')
        for p in offered if isinstance(offered, list) else []:
            if isinstance(p, dict) and self.tracks(p.get('id')):
                self.playlists[p['id']] = p
        self.written = 0

    @staticmethod
    def _id(pid):
        return isinstance(pid, str) and PLAYLIST_ID.fullmatch(pid) is not None

    def _file(self, pid):
        if not self._id(pid):
            raise ValueError('not an id for a file: %r' % pid)
        return os.path.join(self.path, 'playlist', pid + '.json')

    def tracks(self, pid):
        """The songs of a playlist as the last good file has them ([] when there is none)."""
        page = _read(self._file(pid)) if self._id(pid) else None
        return page.get('tracks') or [] if isinstance(page, dict) else []

    def put(self, pid, name, description, tracks, at_least=10, may_lose=0.25):
        """
        Writes a playlist, or keeps the last good one and says why: fewer than [at_least] songs, or more than the
        share [may_lose] of the songs it had now gone. Returns whether the new one was taken.
        """
        seen, whole = set(), []
        for t in tracks:
            if not t.get('id') or not t.get('title') or not t.get('artists'):
                raise ValueError('%s: a song without an id, a title or artists' % pid)
            if t['id'] not in seen:
                seen.add(t['id'])
                whole.append(t)
        before = {t['id'] for t in self.tracks(pid)}
        gone = len(before - seen)
        if len(whole) < at_least or len(whole) > MAX_TRACKS:
            self.log('%s: %d songs, %s' % (pid, len(whole), 'the last good list stays' if before else 'not offered'))
            return False
        if before and gone > may_lose * len(before):
            self.log('::warning::%s: %d of its %d songs would go, the last good list stays' % (pid, gone, len(before)))
            return False
        playlist = {'id': pid, 'name': text(name, 200), 'description': text(description, 1000), 'count': len(whole)}
        _write(self._file(pid), {'playlist': playlist, 'tracks': whole})
        self.playlists[pid] = playlist
        self.written += 1
        return True

    def finish(self, order=lambda p: p['name'], now=None):
        """Writes playlists.json. "updated" moves only when at least one playlist was made anew: it says how old the data is."""
        if not self.playlists:
            raise SourceError('no playlist at all: nothing written')
        if self.written:
            self.updated = (now or datetime.datetime.now(datetime.timezone.utc)).strftime('%Y-%m-%dT%H:%M:%SZ')
        _write(os.path.join(self.path, 'playlists.json'), {'updated': self.updated, 'playlists': sorted(self.playlists.values(), key=order)})
