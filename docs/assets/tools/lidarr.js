// /lidarr-list: Lidarr's "Custom List" from a playlist file. The list is an array of artists by MusicBrainz id, the shape
// the Trackhop server serves for "List for Lidarr": [{ "MusicBrainzId": "<artist id>", "ArtistName": "<name>" }]. Lidarr reads
// only the id (CustomImport.cs); the name is for the people reading the file.
// The ids come from MusicBrainz, asked from the visitor's browser (https://musicbrainz.org/doc/MusicBrainz_API): the rules of
// the app's MusicBrainz.kt, ported: one lookup per artist (the first credit of a song), by an ISRC of theirs first, then by
// exact name; namesakes told apart by an album of theirs, or left out (a wrong artist in Lidarr is worse than a missing one).
// At most one request a second. No header is added: the API's CORS answer to a request with a custom header is a 503, and a
// browser may not set User-Agent; the page's origin goes along as the Referer.
import { normalizeArtist, normalizeTitle } from './match.js';

export const MB_BASE = 'https://musicbrainz.org/ws/2';
export const PACE_MS = 1100;
/** MusicBrainz' "Various Artists" and "[unknown]": never an artist for Lidarr. */
export const VARIOUS_ARTISTS = '89ad4ac3-39f7-470e-963a-56509c546377';
export const UNKNOWN_ARTIST = '125ec42a-7229-4250-afc5-e057484327fe';
const NOT_ARTISTS = new Set([VARIOUS_ARTISTS, UNKNOWN_ARTIST]);
const NOT_ARTIST_NAMES = new Set(['various artists', 'various', 'unknown artist', 'unknown', 'no artist']);

const MBID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const ISRC = /^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$/;
const LUCENE = /([+\-!(){}[\]^"~*?:\\/]|&&|\|\|)/g;
const EMPTY = Symbol('empty');

/** [s] as a MusicBrainz id (lowercase), or null when it is not one. */
export function mbid(s) {
  const t = String(s ?? '').trim().toLowerCase();
  return MBID.test(t) ? t : null;
}

/** [s] as an ISRC (capitals, no dashes), or null. */
export function isrcNorm(s) {
  const t = String(s ?? '').trim().toUpperCase().replace(/-/g, '');
  return ISRC.test(t) ? t : null;
}

/** Text for the inside of a quoted phrase of a MusicBrainz (Lucene) search: its special characters escaped. */
export const escapeLucene = (s) => String(s).replace(LUCENE, '\\$1');

/** An artist's name to compare by: capitals, accents, "&" and "and", "the", punctuation aside. */
export const artistKey = (s) => normalizeArtist(s).split(' ').filter((w) => w && w !== 'and').join(' ');

const ALBUM_EDITION = /\s*(?:[(\[][^)\]]*\b(?:expanded|reissue|re-issue|special|collector'?s?|legacy|platinum|super|complete|japan(?:ese)?|international|tour|bonus|deluxe|remaster\w*|edition|anniversary|version|\d{4})\b[^)\]]*[)\]]|\s[-–—:]\s*[^-–—:]*\b(?:edition|deluxe|expanded|remaster\w*|reissue|version)\b.*$)/gi;
/** An album's title without its edition: "Abbey Road (Super Deluxe Edition)" as "Abbey Road". */
export function albumTitle(s) {
  const t = String(s ?? '').trim();
  return t.replace(ALBUM_EDITION, ' ').replace(/\s+/g, ' ').trim() || t;
}
/** An album's title to compare by. */
export const albumKey = (s) => normalizeTitle(albumTitle(s));

// Names that read as two but are one act (the list of Matcher.kt's oneAct, by artistKey).
const ONE_ACT = new Set([
  'Simon & Garfunkel', 'Earth, Wind & Fire', 'Hall & Oates', 'Daryl Hall & John Oates', 'Crosby, Stills & Nash',
  'Crosby, Stills, Nash & Young', 'Emerson, Lake & Palmer', 'Blood, Sweat & Tears', 'Peter, Paul & Mary',
  'Mumford & Sons', 'Belle & Sebastian', 'Iron & Wine', 'Chase & Status', 'Above & Beyond', 'Years & Years',
  'Angus & Julia Stone', 'Brooks & Dunn', 'Big & Rich', 'Dan + Shay', 'Sam & Dave', 'Ike & Tina Turner',
  'Ashford & Simpson', 'Peaches & Herb', 'Womack & Womack', 'Of Monsters and Men', 'Coheed and Cambria',
  'Seals and Crofts', 'Loggins & Messina', 'Captain & Tennille', 'She & Him', 'Matt & Kim', 'Love and Rockets',
  'Jorge & Mateus', 'Henrique & Juliano', 'Chitãozinho & Xororó', 'Zé Neto & Cristiano', 'Maiara & Maraisa',
  'Simone & Simaria', 'Matheus & Kauan', 'Bruno & Marrone', 'Zezé Di Camargo & Luciano', 'Victor & Leo',
  'Of Mice & Men', 'Dimitri Vegas & Like Mike', 'Tegan and Sara', 'Axwell & Ingrosso', 'W&W', 'Macklemore & Ryan Lewis',
  'For King & Country', 'Nina & Frederik', 'Zager and Evans', 'Jan & Dean', 'Chad & Jeremy', 'Flatt & Scruggs',
].map(artistKey));

// ---------------------------------------------------------------- what to look up

/**
 * The names to ask MusicBrainz for, for the credits of a song ([artists], as the file reader split them): the first
 * credit. Where the reader split one act in two ("Simon" "Garfunkel", "Nick Cave" "The Bad Seeds") the whole name comes first
 * and the first credit after it: "Nick Cave & The Bad Seeds" before "Nick Cave".
 */
export function namesToAsk(artists) {
  const c = (artists || []).map((a) => String(a ?? '').trim()).filter(Boolean);
  if (!c.length) return [];
  if (c.length >= 2 && ONE_ACT.has(artistKey(c.join(' ')))) return [c.join(' & '), c[0]];
  if (c.length >= 2 && /^the\s/i.test(c[1])) return [`${c[0]} & ${c[1]}`, c[0]];
  return [c[0]];
}

const notAnArtist = (name) => NOT_ARTIST_NAMES.has(artistKey(name));
const pushUnique = (list, value, same) => { if (value && !list.some((x) => same(x, value))) list.push(value); };

/**
 * The artists of [tracks], each once, in the order they first appear:
 * [{ key, names (what to ask for, in order), albums (up to 3 titles of theirs), isrcs (up to 2), songs }].
 * "Various Artists" and unknown artists are not artists.
 */
export function wantedArtists(tracks) {
  const by = new Map();
  for (const t of tracks) {
    const names = namesToAsk(t.artists);
    if (!names.length || notAnArtist(names[0])) continue;
    const key = artistKey(names[0]);
    if (!key) continue;
    let w = by.get(key);
    if (!w) by.set(key, (w = { key, names, albums: [], isrcs: [], songs: 0 }));
    w.songs++;
    if (w.albums.length < 3 && t.album && albumKey(t.album)) pushUnique(w.albums, t.album, (a, b) => albumKey(a) === albumKey(b));
    const isrc = isrcNorm(t.isrc);
    if (isrc && w.isrcs.length < 2) pushUnique(w.isrcs, isrc, (a, b) => a === b);
  }
  return [...by.values()];
}

/**
 * The albums of [tracks], each once (an album of one artist): [{ key, names, artistKey, album, albumKey, songs }].
 * A song with no album is left out.
 */
export function wantedAlbums(tracks) {
  const by = new Map();
  for (const t of tracks) {
    const names = namesToAsk(t.artists);
    if (!names.length || notAnArtist(names[0]) || !t.album) continue;
    const ak = albumKey(t.album);
    const who = artistKey(names[0]);
    if (!ak || !who) continue;
    const key = `${who}|${ak}`;
    let w = by.get(key);
    if (!w) by.set(key, (w = { key, names, artistKey: who, album: String(t.album).trim(), albumKey: ak, songs: 0 }));
    w.songs++;
  }
  return [...by.values()];
}

/** About how long [n] lookups take, in seconds: [low, high] (an artist is one request, or two or more where the ISRC did not settle it). */
export const estimateSeconds = (n, pace = PACE_MS) => [Math.ceil((n * pace) / 1000), Math.ceil((n * 2 * pace) / 1000)];

// ---------------------------------------------------------------- the list

/**
 * Lidarr's list: [{ MusicBrainzId, ArtistName }], each id once, in order. [picks]: [{ id, name }]; a pick with no valid id is
 * left out, one with no name has no ArtistName (as the server leaves it).
 */
export function lidarrJson(picks) {
  const seen = new Set();
  const out = [];
  for (const p of picks) {
    const id = mbid(p?.id);
    if (!id || seen.has(id) || NOT_ARTISTS.has(id)) continue;
    seen.add(id);
    const name = String(p.name ?? '').trim();
    out.push(name ? { MusicBrainzId: id, ArtistName: name } : { MusicBrainzId: id });
  }
  return out;
}

/** The file to save. */
export const lidarrText = (picks) => JSON.stringify(lidarrJson(picks), null, 2) + '\n';

// ---------------------------------------------------------------- the client

/** MusicBrainz did not answer, again and again: the run stops. */
export class MusicBrainzDown extends Error {
  constructor() {
    super('MusicBrainz is not answering');
    this.name = 'MusicBrainzDown';
  }
}

const abortError = () => new DOMException('The lookup was cancelled.', 'AbortError');
const isAbort = (e) => e && (e.name === 'AbortError' || e.code === 20);

/** A wait that a cancel ends. */
export function sleepFor(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(abortError());
    const done = () => { clearTimeout(timer); signal?.removeEventListener('abort', stop); };
    const stop = () => { done(); reject(abortError()); };
    const timer = setTimeout(() => { done(); resolve(); }, ms);
    signal?.addEventListener('abort', stop, { once: true });
  });
}

const distinctById = (list) => {
  const seen = new Set();
  return list.filter((x) => (seen.has(x.id) ? false : seen.add(x.id)));
};

const TYPE_RANK = { Album: 0, EP: 1, Single: 2 };

/**
 * The MusicBrainz API from a browser, as politely as the app asks it: one request at a time, at most one a second, no retry
 * right after a refusal (one, after a wait), the run stopped after [maxFailures] refusals in a row. Answers are remembered in
 * memory for as long as the page is open, "nothing found" too; a request that failed is not.
 * [fetch], [sleep] and [now] are the browser's; the tests give their own.
 */
export class MusicBrainz {
  constructor({ fetch: doFetch, sleep = sleepFor, now = () => Date.now(), paceMs = PACE_MS, retryWaitMs = 6000, maxFailures = 3, base = MB_BASE } = {}) {
    this.doFetch = doFetch || ((...a) => globalThis.fetch(...a));
    this.sleep = sleep;
    this.now = now;
    this.paceMs = paceMs;
    this.retryWaitMs = retryWaitMs;
    this.maxFailures = maxFailures;
    this.base = base;
    this.cache = new Map();
    this.failures = 0;
    this.last = -Infinity;
    this.requests = 0;
  }

  /** One GET of [path] under ws/2: the parsed JSON, EMPTY for 404 and 400 (it knows nothing of that), null when it did not answer. */
  async get(path, params, signal) {
    const url = `${this.base}/${path}?${new URLSearchParams(params)}`;
    for (let attempt = 0; attempt < 2; attempt++) {
      const wait = this.last + this.paceMs - this.now();
      if (wait > 0) await this.sleep(wait, signal);
      if (signal?.aborted) throw abortError();
      this.last = this.now();
      this.requests++;
      let res = null;
      try {
        res = await this.doFetch(url, { signal, credentials: 'omit' });
      } catch (e) {
        if (isAbort(e) || signal?.aborted) throw isAbort(e) ? e : abortError();
      }
      if (res && res.ok) {
        try {
          const json = await res.json();
          this.failures = 0;
          return json;
        } catch (e) {
          if (isAbort(e) || signal?.aborted) throw isAbort(e) ? e : abortError();
        }
      } else if (res && (res.status === 404 || res.status === 400)) {
        this.failures = 0;
        return EMPTY;
      }
      // Busy (503), refused, offline: a wait, then one more try. Never a request right after the refusal.
      if (attempt === 0) await this.sleep(this.retryWaitMs, signal);
    }
    if (++this.failures >= this.maxFailures) {
      this.failures = 0;
      throw new MusicBrainzDown();
    }
    return null;
  }

  async _remember(key, ask) {
    if (this.cache.has(key)) return this.cache.get(key);
    const value = await ask();
    if (value != null) this.cache.set(key, value);
    return value;
  }

  /** The artists credited on the recordings of an ISRC: [{ id, name, credited }]; empty when MusicBrainz knows none, null when it did not answer. */
  artistsOfIsrc(isrc, signal) {
    const k = isrcNorm(isrc);
    if (!k) return Promise.resolve([]);
    return this._remember(`isrc|${k}`, async () => {
      const j = await this.get(`isrc/${k}`, { fmt: 'json', inc: 'artist-credits' }, signal);
      if (j == null) return null;
      const out = [];
      for (const rec of j === EMPTY ? [] : j.recordings || []) {
        for (const c of rec['artist-credit'] || []) {
          const id = mbid(c?.artist?.id);
          if (id) out.push({ id, name: String(c.artist.name || ''), credited: String(c.name || '') });
        }
      }
      return out;
    });
  }

  /** The artists called exactly [name] (capitals, accents and "&" aside): [{ id, name }]; empty when none is, null when it did not answer. */
  artistsByName(name, signal) {
    const key = artistKey(name);
    if (!key) return Promise.resolve([]);
    return this._remember(`name|${key}`, async () => {
      const j = await this.get('artist', { query: `artist:"${escapeLucene(name)}"`, fmt: 'json', limit: 10 }, signal);
      if (j == null) return null;
      const hits = (j === EMPTY ? [] : j.artists || [])
        .map((a) => ({ id: mbid(a?.id), name: String(a?.name || '') }))
        .filter((a) => a.id && !NOT_ARTISTS.has(a.id) && artistKey(a.name) === key);
      return distinctById(hits);
    });
  }

  /** Whether the artist [id] has a release group called [album]; null when MusicBrainz did not answer. */
  hasReleaseGroup(id, album, signal) {
    const key = albumKey(album);
    if (!key) return Promise.resolve(false);
    return this._remember(`has|${id}|${key}`, async () => {
      const j = await this.get('release-group', { query: `releasegroup:"${escapeLucene(albumTitle(album))}" AND arid:${id}`, fmt: 'json', limit: 1 }, signal);
      if (j == null) return null;
      return j === EMPTY ? false : Number(j.count) > 0;
    });
  }

  /** The release groups of an album by an artist, as MusicBrainz lists them; null when it did not answer. */
  releaseGroups(artist, album, signal) {
    const key = `rgs|${artistKey(artist)}|${albumKey(album)}`;
    return this._remember(key, async () => {
      const q = `releasegroup:"${escapeLucene(albumTitle(album))}" AND artist:"${escapeLucene(artist)}"`;
      const j = await this.get('release-group', { query: q, fmt: 'json', limit: 5 }, signal);
      if (j == null) return null;
      return j === EMPTY ? [] : j['release-groups'] || [];
    });
  }

  /**
   * The artist [want] (from [wantedArtists]) as MusicBrainz knows them:
   *   { status: 'found', id, name, by: 'isrc' | 'name' | 'album' },
   *   { status: 'none' }     no artist of that name,
   *   { status: 'several' }  namesakes that no album of theirs tells apart,
   *   { status: 'failed' }   MusicBrainz did not answer (asking again may do).
   * Throws AbortError when [signal] is aborted, MusicBrainzDown when it stopped answering.
   */
  async resolveArtist(want, { signal } = {}) {
    const keys = new Set(want.names.map(artistKey));
    let failed = false;
    for (const isrc of want.isrcs || []) {
      const credits = await this.artistsOfIsrc(isrc, signal);
      if (credits == null) { failed = true; continue; }
      // The recording's artist, by the name the file has: an ISRC that leads to other artists is not trusted.
      const mine = distinctById(credits.filter((c) => !NOT_ARTISTS.has(c.id) && (keys.has(artistKey(c.name)) || keys.has(artistKey(c.credited)))));
      if (mine.length === 1) return { status: 'found', id: mine[0].id, name: mine[0].name, by: 'isrc' };
    }
    for (const name of want.names) {
      const hits = await this.artistsByName(name, signal);
      if (hits == null) { failed = true; continue; }
      if (hits.length === 1) return { status: 'found', id: hits[0].id, name: hits[0].name, by: 'name' };
      if (hits.length > 1) return this._namesakes(hits, want.albums || [], signal);
    }
    return { status: failed ? 'failed' : 'none' };
  }

  /** Namesakes told apart by an album of theirs: the one artist that has one of the albums, or none. */
  async _namesakes(hits, albums, signal) {
    const titles = albums.filter((a) => albumKey(a)).slice(0, 3);
    if (!titles.length) return { status: 'several' };
    const withAlbum = [];
    let unknown = false;
    for (const hit of hits.slice(0, 5)) {
      for (const title of titles) {
        const has = await this.hasReleaseGroup(hit.id, title, signal);
        if (has === null) unknown = true;
        if (has === true) { withAlbum.push(hit); break; }
      }
      if (withAlbum.length > 1) break;
    }
    if (withAlbum.length === 1) return { status: 'found', id: withAlbum[0].id, name: withAlbum[0].name, by: 'album' };
    return { status: withAlbum.length === 0 && unknown ? 'failed' : 'several' };
  }

  /**
   * The album [want] (from [wantedAlbums]): { status: 'found', id (the release group), title, type, artistId, artistName },
   * or { status: 'none' } / { status: 'failed' } as for an artist. The title must be the album's and one of the credits the artist's.
   */
  async resolveAlbum(want, { signal } = {}) {
    const keys = new Set(want.names.map(artistKey));
    let failed = false;
    for (const name of want.names) {
      const groups = await this.releaseGroups(name, want.album, signal);
      if (groups == null) { failed = true; continue; }
      const found = pickAlbum(groups, want.albumKey, keys);
      if (found) return { status: 'found', ...found };
    }
    return { status: failed ? 'failed' : 'none' };
  }
}

/** Of the release groups MusicBrainz found, the album asked for: same title, one of the artist's credits, the plain album before the single, the live one or the compilation. */
export function pickAlbum(groups, wantedKey, artistKeys) {
  const found = [];
  for (const rg of groups) {
    const id = mbid(rg?.id);
    if (!id || normalizeTitle(rg.title) !== wantedKey) continue;
    const credit = (rg['artist-credit'] || []).find((c) => {
      const aid = mbid(c?.artist?.id);
      return aid && !NOT_ARTISTS.has(aid) && (artistKeys.has(artistKey(c.artist.name)) || artistKeys.has(artistKey(c.name)));
    });
    if (!credit) continue;
    const type = rg['primary-type'] || '';
    const rank = (TYPE_RANK[type] ?? 3) + ((rg['secondary-types'] || []).length ? 10 : 0);
    found.push({ rank, score: Number(rg.score) || 0, id, title: String(rg.title), type, artistId: mbid(credit.artist.id), artistName: String(credit.artist.name || credit.name || '') });
  }
  found.sort((a, b) => a.rank - b.rank || b.score - a.score);
  if (!found.length) return null;
  const { rank, score, ...best } = found[0];
  return best;
}

// ---------------------------------------------------------------- the run

/**
 * Asks about each of [wants] in turn ([ask](want, { signal }) is resolveArtist or resolveAlbum of a client).
 * Returns { results: [{ want, ...answer }], stopped }: stopped is 'cancelled' (signal aborted) or 'down' (MusicBrainz stopped
 * answering) and the results are what was found before; null when all were asked. [onStep]({ done, total, want }) before each.
 */
export async function lookUp(wants, ask, { signal, onStep } = {}) {
  const results = [];
  let stopped = null;
  for (const want of wants) {
    onStep?.({ done: results.length, total: wants.length, want });
    try {
      results.push({ want, ...(await ask(want, { signal })) });
    } catch (e) {
      if (isAbort(e)) stopped = 'cancelled';
      else if (e instanceof MusicBrainzDown) stopped = 'down';
      else throw e;
      break;
    }
  }
  onStep?.({ done: results.length, total: wants.length, want: null });
  return { results, stopped };
}

/** What a run of [lookUp] found, counted: { found, none, several, failed, left (not asked) }. */
export function tally(run, total) {
  const n = { found: 0, none: 0, several: 0, failed: 0, left: Math.max(0, total - run.results.length) };
  for (const r of run.results) n[r.status]++;
  return n;
}
