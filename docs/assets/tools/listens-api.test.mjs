// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { listenBrainz, lastfm, lbListen, lastfmTrack, userName, sleep, LASTFM_API_KEY, REMOTE } from './listens-api.js';
import { ToolError } from './io.js';

const utc = (d) => [d.getUTCFullYear(), d.getUTCHours(), d.getUTCMonth(), d.getUTCDate(), d.getUTCMinutes()];
const ts = (iso) => Date.parse(iso) / 1000;
const noWait = async () => {};

/** A Response as fetch gives it: a status, headers to read, a JSON body. */
function answer(body, status = 200, headers = {}) {
  const h = new Map(Object.entries(headers).map(([k, v]) => [k.toLowerCase(), String(v)]));
  return { status, ok: status >= 200 && status < 300, headers: { get: (k) => (h.has(k.toLowerCase()) ? h.get(k.toLowerCase()) : null) }, json: async () => body };
}

// ---------------------------------------------------------------- ListenBrainz

const lb = (iso, track, artist) => ({ listened_at: ts(iso), recording_msid: 'x', track_metadata: { track_name: track, artist_name: artist, release_name: 'r', additional_info: { duration_ms: 200000 } } });

/** A fake ListenBrainz: [all] newest first; answers /listens with count and max_ts (exclusive) as the API does. */
function fakeLb(all, { pageSize, extra } = {}) {
  const asked = [];
  const fetch = async (url) => {
    const u = new URL(url);
    asked.push(u);
    if (extra) { const r = extra(u, asked.length); if (r) return r; }
    if (!u.pathname.startsWith('/1/user/rob/')) return answer({ code: 404, error: 'Cannot find user: x' }, 404);
    const count = Math.min(Number(u.searchParams.get('count')), pageSize || 1000);
    const max = u.searchParams.has('max_ts') ? Number(u.searchParams.get('max_ts')) : Infinity;
    const listens = all.filter((l) => l.listened_at < max).slice(0, count);
    return answer({ payload: { count: listens.length, user_id: 'rob', listens, latest_listen_ts: all[0] ? all[0].listened_at : 0, oldest_listen_ts: all.length ? all[all.length - 1].listened_at : 0 } }, 200, { 'X-RateLimit-Remaining': 20, 'X-RateLimit-Reset-In': 5 });
  };
  return { fetch, asked };
}

test('ListenBrainz: one listen is one play at its instant, with no minutes', () => {
  assert.deepEqual(lbListen(lb('2026-03-01T10:00:00Z', 'Nihilist', 'Architects')), { ts: ts('2026-03-01T10:00:00Z'), title: 'Nihilist', artist: 'Architects' });
  assert.equal(lbListen({ listened_at: 'soon', track_metadata: {} }), null);
  assert.equal(lbListen(null), null);
});

test('ListenBrainz: the listens become the same figures an export gives', async () => {
  const all = [
    lb('2026-03-02T08:00:00Z', 'Chaise Longue', 'Wet Leg'),
    lb('2026-03-01T19:20:00Z', 'Nihilist', 'Architects'),
    lb('2026-03-01T19:10:00Z', 'Nihilist', 'Architects'),
    lb('2025-12-31T23:30:00Z', 'Starburster', 'Fontaines D.C.'),
  ];
  const { fetch, asked } = fakeLb(all);
  const progress = [];
  const r = await listenBrainz('rob', { fetch, wait: noWait, clock: utc, onProgress: (p) => progress.push(p) });
  assert.equal(r.listens, 4);
  assert.equal(r.capped, false);
  assert.deepEqual(r.stats.yearList(), [2025, 2026]);
  const s = r.stats.summary(2026);
  assert.equal(s.durations, false);
  assert.equal(s.plays, 3);
  assert.equal(s.minutes, 0);
  assert.equal(s.topArtist.name, 'Architects');
  assert.equal(s.topSong.title, 'Nihilist');
  assert.equal(s.topSong.plays, 2);
  assert.equal(s.loudestHour, 19);
  assert.deepEqual(s.discoveries, ['Architects', 'Wet Leg']);
  assert.equal(asked[0].searchParams.get('count'), '1000');
  assert.equal(asked[0].searchParams.has('max_ts'), false);
  assert.equal(progress.at(-1).done, 1);
  assert.equal(progress.at(-1).listens, 4);
});

test('ListenBrainz: pages go back with max_ts, and a second split across two pages is neither lost nor counted twice', async () => {
  // Three listens in the same second, cut by the page size after the second of them.
  const all = [
    lb('2026-05-01T12:00:00Z', 'A', 'One'),
    lb('2026-05-01T11:00:00Z', 'B', 'Two'),
    lb('2026-05-01T11:00:00Z', 'C', 'Three'),
    lb('2026-05-01T11:00:00Z', 'D', 'Four'),
    lb('2026-04-30T09:00:00Z', 'E', 'Five'),
  ];
  const { fetch, asked } = fakeLb(all, { pageSize: 3 });
  const waits = [];
  const r = await listenBrainz('rob', { fetch, wait: async (ms) => { waits.push(ms); }, clock: utc });
  assert.equal(r.listens, 5);
  const s = r.stats.summary(2026);
  assert.equal(s.plays, 5);
  assert.deepEqual(s.topSongs.map((t) => t.title).sort(), ['A', 'B', 'C', 'D', 'E']);
  // The second page asks again from the second the first one ended on (max_ts is exclusive).
  assert.equal(Number(asked[1].searchParams.get('max_ts')), ts('2026-05-01T11:00:00Z') + 1);
  // Polite: one request at a time, with a pause between them.
  assert.ok(waits.length >= 1 && waits.every((ms) => ms >= 300));
});

test('ListenBrainz: a whole page inside one second does not ask for it forever', async () => {
  const same = '2026-05-01T11:00:00Z';
  const all = [lb(same, 'A', 'x'), lb(same, 'B', 'x'), lb(same, 'C', 'x'), lb('2026-04-01T10:00:00Z', 'D', 'y')];
  // The fake only ever gives the first two of a second: the third cannot be reached, the rest must be.
  const { fetch, asked } = fakeLb(all, { pageSize: 2 });
  const r = await listenBrainz('rob', { fetch, wait: noWait, clock: utc });
  assert.ok(asked.length < 10);
  assert.ok(r.stats.summary(2026).topSongs.some((t) => t.title === 'D'));
});

test('ListenBrainz: since stops at that date, and the cap leaves out the year it cut in two', async () => {
  const all = [];
  for (let d = 0; d < 30; d++) all.push(lb(new Date(Date.UTC(2026, 2, 30 - d, 12)).toISOString(), 'S' + d, 'A' + (d % 3)));
  for (let d = 0; d < 10; d++) all.push(lb(new Date(Date.UTC(2025, 5, 20 - d, 12)).toISOString(), 'T' + d, 'B'));
  for (let d = 0; d < 10; d++) all.push(lb(new Date(Date.UTC(2024, 5, 20 - d, 12)).toISOString(), 'U' + d, 'C'));

  const since = await listenBrainz('rob', { fetch: fakeLb(all, { pageSize: 7 }).fetch, wait: noWait, clock: utc, since: ts('2025-01-01T00:00:00Z') });
  assert.deepEqual(since.stats.yearList(), [2025, 2026]);
  assert.equal(since.listens, 40);
  assert.equal(since.capped, false);

  const capped = await listenBrainz('rob', { fetch: fakeLb(all, { pageSize: 7 }).fetch, wait: noWait, clock: utc, cap: 35 });
  assert.equal(capped.capped, true);
  assert.equal(capped.left, 2025);
  assert.deepEqual(capped.stats.yearList(), [2026]);
  assert.equal(capped.listens, 30);

  // A cap inside the only year: that part is shown, there is nothing else.
  const one = await listenBrainz('rob', { fetch: fakeLb(all, { pageSize: 7 }).fetch, wait: noWait, clock: utc, cap: 12 });
  assert.deepEqual(one.stats.yearList(), [2026]);
  assert.equal(one.listens, 12);
  assert.equal(one.left, null);
});

test('ListenBrainz: 429 waits as long as the service says, then asks again', async () => {
  const all = [lb('2026-01-02T10:00:00Z', 'A', 'x')];
  let refused = 0;
  const { fetch } = fakeLb(all, { extra: () => (refused++ < 2 ? answer({ code: 429, error: 'Too many requests' }, 429, { 'Retry-After': 3 }) : null) });
  const waits = [];
  const r = await listenBrainz('rob', { fetch, wait: async (ms) => { waits.push(ms); }, clock: utc });
  assert.equal(r.listens, 1);
  assert.deepEqual(waits.slice(0, 2), [3250, 3250]);
});

test('ListenBrainz: a window used up waits for its reset before the next page', async () => {
  const all = [lb('2026-01-03T10:00:00Z', 'A', 'x'), lb('2026-01-02T10:00:00Z', 'B', 'x')];
  const inner = fakeLb(all, { pageSize: 1 });
  const fetch = async (url) => { const r = await inner.fetch(url); const body = await r.json(); return answer(body, 200, { 'X-RateLimit-Remaining': 0, 'X-RateLimit-Reset-In': 4 }); };
  const waits = [];
  await listenBrainz('rob', { fetch, wait: async (ms) => { waits.push(ms); }, clock: utc });
  assert.equal(waits[0], 4250);
});

test('ListenBrainz: always refused is "busy"; an unknown user, no listens, no network and Cancel each say so', async () => {
  const busy = async () => answer({}, 429);
  await assert.rejects(listenBrainz('rob', { fetch: busy, wait: noWait }), (e) => e instanceof ToolError && e.code === 'busy');
  await assert.rejects(listenBrainz('nobody', { fetch: fakeLb([]).fetch, wait: noWait }), (e) => e.code === 'no-user');
  await assert.rejects(listenBrainz('rob', { fetch: fakeLb([]).fetch, wait: noWait }), (e) => e.code === 'empty');
  await assert.rejects(listenBrainz('rob', { fetch: async () => { throw new TypeError('offline'); }, wait: noWait }), (e) => e.code === 'no-answer');
  const c = new AbortController();
  const all = [lb('2026-01-03T10:00:00Z', 'A', 'x'), lb('2026-01-02T10:00:00Z', 'B', 'x')];
  const { fetch } = fakeLb(all, { pageSize: 1 });
  await assert.rejects(listenBrainz('rob', { fetch, signal: c.signal, wait: (ms, signal) => { c.abort(); return sleep(ms, signal); } }), (e) => e.code === 'cancelled');
});

test('the user name: as typed, with @, or the address of the profile', () => {
  assert.equal(userName('  rob '), 'rob');
  assert.equal(userName('@rob'), 'rob');
  assert.equal(userName('https://listenbrainz.org/user/rob/'), 'rob');
  assert.equal(userName('listenbrainz.org/user/Some%20One?page=2'), 'Some One');
  assert.equal(userName('https://www.last.fm/it/user/rj'), 'rj');
  assert.equal(userName(''), '');
});

// ---------------------------------------------------------------- Last.fm

const fm = (iso, name, artist) => ({ name, artist: { mbid: '', '#text': artist }, album: { '#text': 'x' }, date: { uts: String(ts(iso)), '#text': 'x' } });

/** A fake user.getRecentTracks: [all] newest first, [perPage] a page. */
function fakeFm(all, { perPage = 2, extra } = {}) {
  const asked = [];
  const fetch = async (url) => {
    const u = new URL(url);
    asked.push(u);
    if (extra) { const r = extra(u, asked.length); if (r) return r; }
    if (u.searchParams.get('user') !== 'rj') return answer({ error: 6, message: 'User not found' }, 404);
    const page = Number(u.searchParams.get('page'));
    const pages = Math.max(1, Math.ceil(all.length / perPage));
    let track = all.slice((page - 1) * perPage, page * perPage);
    if (page === 1) track = [{ name: 'Now', artist: { '#text': 'Live' }, '@attr': { nowplaying: 'true' } }, ...track];
    return answer({ recenttracks: { track, '@attr': { user: 'rj', page: String(page), perPage: String(perPage), totalPages: String(pages), total: String(all.length) } } });
  };
  return { fetch, asked };
}

test('Last.fm: the API key is one constant, empty in the repository, and without it the source is hidden', async () => {
  assert.equal(LASTFM_API_KEY, '');
  assert.equal(REMOTE.lastfm.ready(), false);
  assert.equal(REMOTE.listenbrainz.ready(), true);
  await assert.rejects(lastfm('rj', { fetch: fakeFm([]).fetch, wait: noWait }), (e) => e.code === 'no-key');
});

test('Last.fm: a track as the API gives it; the one playing now has no date and is passed over', () => {
  assert.deepEqual(lastfmTrack(fm('2026-02-01T09:15:00Z', 'Song', 'Band')), { ts: ts('2026-02-01T09:15:00Z'), title: 'Song', artist: 'Band' });
  assert.deepEqual(lastfmTrack({ name: 'S', artist: { name: 'Ext' }, date: { uts: '1700000000' } }).artist, 'Ext');
  assert.equal(lastfmTrack({ name: 'Now', artist: { '#text': 'x' }, '@attr': { nowplaying: 'true' } }), null);
});

test('Last.fm: every page, with the end of the range fixed, into the same figures', async () => {
  const all = [
    fm('2026-02-03T21:00:00Z', 'Song', 'Band'),
    fm('2026-02-02T21:00:00Z', 'Song', 'Band'),
    fm('2026-02-01T09:00:00Z', 'Other', 'Else'),
    fm('2025-11-01T09:00:00Z', 'Old', 'Band'),
    fm('2025-10-01T09:00:00Z', 'Older', 'Band'),
  ];
  const { fetch, asked } = fakeFm(all);
  const now = Date.parse('2026-02-04T00:00:00Z');
  const r = await lastfm('rj', { apiKey: 'test-key', fetch, wait: noWait, clock: utc, now, since: ts('2025-01-01T00:00:00Z') });
  assert.equal(asked.length, 3);
  for (const u of asked) {
    assert.equal(u.searchParams.get('method'), 'user.getrecenttracks');
    assert.equal(u.searchParams.get('limit'), '200');
    assert.equal(u.searchParams.get('to'), String(now / 1000));
    assert.equal(u.searchParams.get('from'), String(ts('2025-01-01T00:00:00Z')));
  }
  assert.deepEqual(asked.map((u) => u.searchParams.get('page')), ['1', '2', '3']);
  assert.equal(r.listens, 5);
  assert.deepEqual(r.stats.yearList(), [2025, 2026]);
  const s = r.stats.summary(2026);
  assert.equal(s.plays, 3);
  assert.equal(s.topArtist.name, 'Band');
  assert.equal(s.topSong.plays, 2);
  assert.equal(s.loudestHour, 21);
});

test('Last.fm: one track comes as an object, not a list', async () => {
  const fetch = async () => answer({ recenttracks: { track: fm('2026-02-03T21:00:00Z', 'Only', 'One'), '@attr': { totalPages: '1' } } });
  const r = await lastfm('rj', { apiKey: 'k', fetch, wait: noWait, clock: utc });
  assert.equal(r.listens, 1);
});

test('Last.fm: its own errors: rate limit asked again, unknown user, hidden listening, a refused key', async () => {
  const all = [fm('2026-02-03T21:00:00Z', 'Song', 'Band')];
  let n = 0;
  const waits = [];
  const { fetch } = fakeFm(all, { extra: () => (n++ === 0 ? answer({ error: 29, message: 'Rate Limit Exceeded' }, 429) : null) });
  const r = await lastfm('rj', { apiKey: 'k', fetch, wait: async (ms) => { waits.push(ms); }, clock: utc });
  assert.equal(r.listens, 1);
  assert.equal(waits.length, 1);
  await assert.rejects(lastfm('ghost', { apiKey: 'k', fetch: fakeFm(all).fetch, wait: noWait }), (e) => e.code === 'no-user');
  await assert.rejects(lastfm('rj', { apiKey: 'k', fetch: async () => answer({ error: 17, message: 'Login: User required to be logged in' }), wait: noWait }), (e) => e.code === 'private');
  await assert.rejects(lastfm('rj', { apiKey: 'k', fetch: async () => answer({ error: 10, message: 'Invalid API key' }, 403), wait: noWait }), (e) => e.code === 'no-answer');
  await assert.rejects(lastfm('rj', { apiKey: 'k', fetch: async () => answer({ recenttracks: { track: [], '@attr': { totalPages: '0' } } }), wait: noWait }), (e) => e.code === 'empty');
});
