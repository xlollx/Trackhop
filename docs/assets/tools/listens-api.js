// Listens asked for by user name, for /hopback without an export: ListenBrainz (its public API, no token)
// and Last.fm (user.getRecentTracks, which needs the site's API key: see LASTFM_API_KEY). The visitor's
// browser asks the service directly, with no cookies; nothing goes to Trackhop. The listens become the
// same Listening that listening.js makes from an export, so the page, its charts and its cards are the same.
import { ToolError, check } from './io.js';
import { Listening } from './listening.js';

/**
 * The site's Last.fm API key (an "API key" from last.fm/api/account/create, never the shared secret).
 * Empty: the page does not offer Last.fm at all. It is the one place the key goes.
 */
export const LASTFM_API_KEY = '';

export const LB_API = 'https://api.listenbrainz.org/1/';
export const LASTFM_API = 'https://ws.audioscrobbler.com/2.0/';
/** The most listens asked for in one go: enough for years of listening, and a few megabytes on a phone. */
export const CAP = 100000;
const LB_PAGE = 1000;
const LASTFM_PAGE = 200;
/** The pause between two requests, one after the other: these are free services, asked politely. */
const GAP = { listenbrainz: 350, lastfm: 260 };
const TRIES = 6;

/** A wait that ends early, as "cancelled", when [signal] aborts. */
export function sleep(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal && signal.aborted) { reject(new ToolError('cancelled')); return; }
    const done = () => { if (signal) signal.removeEventListener('abort', stop); };
    const timer = setTimeout(() => { done(); resolve(); }, ms);
    const stop = () => { clearTimeout(timer); done(); reject(new ToolError('cancelled')); };
    if (signal) signal.addEventListener('abort', stop);
  });
}

/** The user name in what was typed: the name itself, @name, or the address of the profile on either site. */
export function userName(text) {
  let s = String(text || '').trim();
  const page = /(?:listenbrainz\.org|last\.fm|lastfm\.[a-z.]+)\/(?:[a-z]{2}\/)?user\/([^/?#\s]+)/i.exec(s);
  if (page) { try { s = decodeURIComponent(page[1]); } catch (e) { s = page[1]; } }
  return s.replace(/^@/, '').trim();
}

const header = (headers, name) => {
  const v = headers && typeof headers.get === 'function' ? headers.get(name) : null;
  const n = v == null || v === '' ? NaN : Number(v);
  return Number.isFinite(n) ? n : null;
};

/**
 * JSON from [url], asked once at a time. A 429, a 5xx or a network error is asked again after the wait the
 * service gives (Retry-After, X-RateLimit-Reset-In) or a growing one; [verdict] reads a service's own errors
 * in the body ("retry", a ToolError, or null when the answer is good). 404 is no-user.
 */
async function ask(url, o) {
  for (let attempt = 0; ; attempt++) {
    check(o.signal);
    let res;
    try {
      res = await o.fetch(url, { signal: o.signal, credentials: 'omit' });
    } catch (e) {
      check(o.signal);
      if (attempt + 1 >= TRIES) throw new ToolError('no-answer', o.name);
      await o.wait(1500 * (attempt + 1), o.signal);
      continue;
    }
    let data = null;
    try { data = await res.json(); } catch (e) { /* not JSON: judged by the status */ }
    const said = o.verdict ? o.verdict(res.status, data) : null;
    if (said instanceof ToolError) throw said;
    if (said === 'retry' || res.status === 429 || res.status >= 500) {
      if (attempt + 1 >= TRIES) throw new ToolError('busy', o.name);
      const s = header(res.headers, 'retry-after') ?? header(res.headers, 'x-ratelimit-reset-in') ?? 2 * (attempt + 1);
      await o.wait(Math.min(60, Math.max(1, s)) * 1000 + 250, o.signal);
      continue;
    }
    if (res.status === 404 || res.status === 400) throw new ToolError('no-user', o.name);
    if (!res.ok || data == null || typeof data !== 'object') throw new ToolError('no-answer', o.name);
    return { data, headers: res.headers };
  }
}

/** The wait before the next request: the usual gap, or until the window resets when it is used up. */
function gap(headers, ms) {
  const left = header(headers, 'x-ratelimit-remaining');
  const reset = header(headers, 'x-ratelimit-reset-in');
  if (left != null && left <= 1 && reset != null) return Math.min(60, Math.max(0, reset)) * 1000 + 250;
  return ms;
}

/**
 * The listens as they arrive, newest first, into a Listening. The listens of the oldest year reached are held
 * back until an older one begins: when the cap stops the asking in the middle of a year, that year is left out
 * rather than shown in part (unless it is the only one).
 */
class Collector {
  constructor(stats, cap) {
    this.stats = stats; this.cap = cap; this.count = 0; this.held = []; this.heldYear = null; this.left = null;
  }
  /** One listen; false once the cap is reached. */
  push(ts, title, artist) {
    title = String(title || '').trim();
    if (!title) return true;
    const when = new Date(ts * 1000);
    const year = this.stats.clock(when)[0];
    if (year !== this.heldYear) { this.flush(); this.heldYear = year; }
    this.held.push([title, String(artist || '').trim(), when]);
    this.count++;
    return this.count < this.cap;
  }
  flush() {
    for (const [title, artist, when] of this.held) this.stats.at(title, artist, null, when);
    this.held = [];
  }
  /** [complete]: the history was read to its start (or to the date asked for). */
  end(complete) {
    if (complete || !this.stats.yearList().length) this.flush();
    else { this.left = this.heldYear; this.count -= this.held.length; this.held = []; }
  }
}

function setup(opts, name) {
  return {
    name,
    fetch: opts.fetch || ((...a) => globalThis.fetch(...a)),
    wait: opts.wait || sleep,
    signal: opts.signal,
    cap: opts.cap || CAP,
    since: Number(opts.since) > 0 ? Math.floor(Number(opts.since)) : 0,
    now: Math.floor((opts.now != null ? opts.now : Date.now()) / 1000),
    onProgress: opts.onProgress || (() => {}),
  };
}

/** What both give back: the Listening, how many listens it has, whether the cap cut it, and a year left out. */
const result = (stats, col, capped) => {
  if (!stats.yearList().length) throw new ToolError('empty');
  return { stats, listens: col.count, capped, left: col.left };
};

// ---------------------------------------------------------------- ListenBrainz

/** One listen of ListenBrainz's API: its time (seconds), the song and the artist as they were sent. */
export function lbListen(l) {
  if (!l || typeof l !== 'object') return null;
  const ts = Number(l.listened_at), md = l.track_metadata || {};
  if (!Number.isFinite(ts) || ts <= 0) return null;
  return { ts, title: md.track_name || '', artist: md.artist_name || '' };
}

/**
 * The public listens of a ListenBrainz user: /1/user/{name}/listens, 1000 at a time, newest first, going back
 * with max_ts (exclusive) until the start of the history, [since] (seconds) or the cap. Options: since, cap,
 * signal (Cancel), onProgress({ listens, done }) with done from 0 to 1, clock (as Listening's), and fetch,
 * wait and now for the tests. Throws ToolError no-user, empty, busy, no-answer or cancelled.
 */
export async function listenBrainz(user, opts = {}) {
  const o = setup(opts, 'ListenBrainz');
  o.verdict = (status) => (status === 404 || status === 400 ? new ToolError('no-user', user) : null);
  const base = LB_API + 'user/' + encodeURIComponent(user) + '/listens';
  const stats = new Listening(false, opts.clock);
  const col = new Collector(stats, o.cap);
  let maxTs = null, edge = null, edgeKeys = new Set(), latest = null, oldest = null, capped = false, complete = false, headers = null;
  o.onProgress({ listens: 0, done: 0 });
  for (let page = 0; ; page++) {
    if (page) await o.wait(gap(headers, GAP.listenbrainz), o.signal);
    const q = new URLSearchParams({ count: String(LB_PAGE) });
    if (maxTs != null) q.set('max_ts', String(maxTs));
    const answer = await ask(base + '?' + q.toString(), o);
    headers = answer.headers;
    const p = answer.data.payload || {};
    const listens = (Array.isArray(p.listens) ? p.listens : []).map(lbListen).filter(Boolean);
    if (latest == null) latest = Number(p.latest_listen_ts) || (listens[0] && listens[0].ts) || o.now;
    if (oldest == null && Number(p.oldest_listen_ts) > 0) oldest = Number(p.oldest_listen_ts);
    if (!listens.length) { complete = true; break; }
    let low = Infinity, fresh = 0, past = false;
    const keyOf = (l) => l.ts + '\u0001' + l.title + '\u0001' + l.artist;
    for (const l of listens) {
      if (l.ts < o.since) { past = true; break; }
      low = Math.min(low, l.ts);
      const key = keyOf(l);
      // The listens of the second the last page ended on come again: those already counted are passed over.
      if (l.ts === edge && edgeKeys.has(key)) continue;
      fresh++;
      if (!col.push(l.ts, l.title, l.artist)) { capped = true; break; }
    }
    const floor = Math.max(o.since, oldest || 0);
    const span = Math.max(1, latest - floor);
    o.onProgress({ listens: col.count, done: low === Infinity ? 1 : Math.min(1, Math.max(0, (latest - low) / span)) });
    if (past || capped) { complete = past; break; }
    if (low === Infinity || (oldest != null && low <= oldest)) { complete = true; break; }
    if (fresh === 0) {
      // A whole page within one second, all seen: go past that second.
      maxTs = low; edge = null; edgeKeys = new Set();
    } else {
      // max_ts is exclusive: low + 1 asks again for the rest of the second the page ended on.
      const keys = new Set(listens.filter((l) => l.ts === low).map(keyOf));
      if (low === edge) for (const k of edgeKeys) keys.add(k);
      maxTs = low + 1; edge = low; edgeKeys = keys;
    }
  }
  col.end(complete);
  return result(stats, col, capped);
}

// ---------------------------------------------------------------- Last.fm

/** One track of user.getRecentTracks: null for the one playing now (it has no date yet). */
export function lastfmTrack(t) {
  if (!t || typeof t !== 'object') return null;
  if (t['@attr'] && String(t['@attr'].nowplaying) === 'true') return null;
  const ts = Number(t.date && t.date.uts);
  if (!Number.isFinite(ts) || ts <= 0) return null;
  const a = t.artist;
  const artist = a == null ? '' : typeof a === 'string' ? a : a['#text'] || a.name || '';
  return { ts, title: t.name || '', artist };
}

const LASTFM_ERRORS = { 6: 'no-user', 17: 'private', 10: 'no-answer', 26: 'no-answer' };

/**
 * The scrobbles of a Last.fm user: user.getRecentTracks, 200 a page, newest first, between [since] and the
 * moment the asking began (so the pages do not move while they are read). Options as for listenBrainz(), and
 * apiKey (LASTFM_API_KEY by default; without one: ToolError no-key). Throws no-user, private (the profile hides
 * its listening), empty, busy, no-answer or cancelled.
 */
export async function lastfm(user, opts = {}) {
  const key = opts.apiKey != null ? opts.apiKey : LASTFM_API_KEY;
  if (!key) throw new ToolError('no-key');
  const o = setup(opts, 'Last.fm');
  o.verdict = (status, data) => {
    const code = data && typeof data === 'object' ? Number(data.error) : NaN;
    if (!Number.isFinite(code)) return null;
    if (LASTFM_ERRORS[code]) return new ToolError(LASTFM_ERRORS[code], code === 6 || code === 17 ? user : 'Last.fm');
    return 'retry'; // 29 rate limit, 8 and 16 the service's own trouble, 11 offline
  };
  const stats = new Listening(false, opts.clock);
  const col = new Collector(stats, o.cap);
  let pages = 1, capped = false, headers = null;
  o.onProgress({ listens: 0, done: 0 });
  for (let page = 1; page <= pages; page++) {
    if (page > 1) await o.wait(gap(headers, GAP.lastfm), o.signal);
    const q = new URLSearchParams({ method: 'user.getrecenttracks', user, api_key: key, format: 'json', limit: String(LASTFM_PAGE), page: String(page), to: String(o.now) });
    if (o.since) q.set('from', String(o.since));
    const answer = await ask(LASTFM_API + '?' + q.toString(), o);
    headers = answer.headers;
    const rt = answer.data.recenttracks;
    if (!rt || typeof rt !== 'object') throw new ToolError('no-answer', o.name);
    const attr = rt['@attr'] || {};
    pages = Math.max(1, Number(attr.totalPages) || 1);
    const list = Array.isArray(rt.track) ? rt.track : rt.track ? [rt.track] : [];
    for (const t of list) {
      const l = lastfmTrack(t);
      if (!l) continue;
      if (!col.push(l.ts, l.title, l.artist)) { capped = true; break; }
    }
    o.onProgress({ listens: col.count, done: Math.min(1, page / pages) });
    if (capped || !list.length) break;
  }
  col.end(!capped);
  return result(stats, col, capped);
}

/** The sources asked for by user name: those the page offers (Last.fm only with a key). */
export const REMOTE = {
  listenbrainz: { get: listenBrainz, ready: () => true },
  lastfm: { get: lastfm, ready: () => !!LASTFM_API_KEY },
};
