// node --test docs/assets/tools/*.test.mjs
// No test here asks MusicBrainz anything: the client gets a fetch, a clock and a sleep of its own.
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MusicBrainz, MusicBrainzDown, VARIOUS_ARTISTS, UNKNOWN_ARTIST, albumKey, albumTitle, artistKey, escapeLucene, estimateSeconds,
  isrcNorm, lidarrJson, lidarrText, lookUp, mbid, namesToAsk, sleepFor, tally, wantedAlbums, wantedArtists,
} from './lidarr.js';
import { track, parseText } from './playlist.js';

const RADIOHEAD = 'a74b1b7f-71a5-4011-9441-d0b5e4122711';
const NIRVANA_US = '5b11f4ce-a62d-471e-81fc-a69a8278c7da';
const NIRVANA_UK = '9282c8b4-ca0b-4c6b-b7e3-4f7762dfc4d6';
const RG_OK = 'b1392450-e666-3926-a536-22c65f834433';
const RG_LIVE = 'c1392450-e666-3926-a536-22c65f834433';
const RG_VA = 'd1392450-e666-3926-a536-22c65f834433';

const song = (artists, title, album = '', isrc = null) => track(title, artists, album, 0, isrc);
const credit = (id, name, credited = name) => ({ name: credited, artist: { id, name } });

/** A MusicBrainz that answers from [answer](url, n): { status, body }, or an Error to throw. A clock that only the waits move. */
function world(answer, options = {}) {
  const calls = [];
  const sleeps = [];
  let clock = 1_000_000;
  const fetch = async (url, init) => {
    const u = new URL(url);
    calls.push({ at: clock, url: u, init });
    const r = answer(u, calls.length);
    if (init?.signal?.aborted) throw new DOMException('cancelled', 'AbortError');
    if (r instanceof Error) throw r;
    return new Response(r.status === 503 ? null : JSON.stringify(r.body ?? {}), { status: r.status ?? 200 });
  };
  const sleep = async (ms, signal) => {
    if (signal?.aborted) throw new DOMException('cancelled', 'AbortError');
    sleeps.push(ms);
    clock += ms;
  };
  return { mb: new MusicBrainz({ fetch, sleep, now: () => clock, ...options }), calls, sleeps };
}

const want = (name, { albums = [], isrcs = [], names } = {}) => ({ key: artistKey(name), names: names || [name], albums, isrcs, songs: 1 });
const search = (u) => u.searchParams.get('query');

test('lidarr: the search text is escaped as Lucene wants, and ids and ISRCs are checked', () => {
  assert.equal(escapeLucene('AC/DC'), 'AC\\/DC');
  assert.equal(escapeLucene('P!nk'), 'P\\!nk');
  assert.equal(escapeLucene('"Weird Al" Yankovic'), '\\"Weird Al\\" Yankovic');
  assert.equal(escapeLucene('Florence + the Machine (live)'), 'Florence \\+ the Machine \\(live\\)');
  assert.equal(escapeLucene('a && b || c'), 'a \\&& b \\|| c');
  assert.equal(escapeLucene('Beyoncé'), 'Beyoncé');
  assert.equal(mbid(` ${RADIOHEAD.toUpperCase()} `), RADIOHEAD);
  assert.equal(mbid('not-an-id'), null);
  assert.equal(mbid(null), null);
  assert.equal(isrcNorm('gb-aye-93-00106'), 'GBAYE9300106');
  assert.equal(isrcNorm('GB-AYE9300106'), 'GBAYE9300106');
  assert.equal(isrcNorm('GBAYE930010X'), null);
  assert.equal(isrcNorm('GBAYE93001'), null);
});

test('lidarr: names compare without capitals, accents, "the" and "&"', () => {
  assert.equal(artistKey('Earth, Wind & Fire'), artistKey('EARTH & WIND & FIRE'));
  assert.equal(artistKey('Beyoncé'), artistKey('beyonce'));
  assert.equal(artistKey('The Beatles'), 'beatles');
  assert.notEqual(artistKey('Radiohead'), artistKey('Radio Head'));
  assert.equal(albumTitle('Abbey Road (Super Deluxe Edition)'), 'Abbey Road');
  assert.equal(albumTitle('Rumours - Expanded Edition'), 'Rumours');
  assert.equal(albumTitle('Nevermind'), 'Nevermind');
  assert.equal(albumKey('OK Computer (Collector\'s Edition)'), albumKey('OK Computer'));
});

test('lidarr: the names to ask for: the first credit, the whole name first for a band cut before its "The"', () => {
  assert.deepEqual(namesToAsk(['Radiohead']), ['Radiohead']);
  assert.deepEqual(namesToAsk(['Drake', 'Rihanna']), ['Drake']);
  assert.deepEqual(namesToAsk(['Simon & Garfunkel']), ['Simon & Garfunkel']);
  assert.deepEqual(namesToAsk(['Simon & Garfunkel', 'Paul McCartney']), ['Simon & Garfunkel']);
  assert.deepEqual(namesToAsk(['Nick Cave', 'The Bad Seeds']), ['Nick Cave & The Bad Seeds', 'Nick Cave']);
  assert.deepEqual(namesToAsk([' ', '']), []);
  assert.deepEqual(namesToAsk([]), []);
});

test('lidarr: an act read from a file is asked for whole, as the file spells it; several artists are still several', () => {
  const csv = 'title,artist\nThe Boxer,Simon & Garfunkel\nSeptember,"Earth, Wind & Fire"\nThunderstruck,AC/DC\n' +
    'EARFQUAKE,"Tyler, The Creator"\nRed Right Hand,Nick Cave & The Bad Seeds\nJumbotron,"Drake, Future"\nNo Stylist,Drake & Future\n' +
    'Cabriolet,"Guè, ANNA, Sfera Ebbasta"\n';
  const tracks = parseText('list.csv', csv).tracks;
  assert.deepEqual(tracks.map((t) => namesToAsk(t.artists)), [
    ['Simon & Garfunkel'], ['Earth, Wind & Fire'], ['AC/DC'], ['Tyler, The Creator'], ['Nick Cave & The Bad Seeds'],
    ['Drake'], ['Drake'], ['Guè'],
  ]);
  assert.deepEqual(wantedArtists(tracks).map((w) => [w.key, w.songs]), [
    ['simon garfunkel', 1], ['earth wind fire', 1], ['ac dc', 1], ['tyler the creator', 1], ['nick cave the bad seeds', 1], ['drake', 2], ['gue', 1],
  ]);
});

test('lidarr: the artists of a playlist, each once, with their albums and ISRCs', () => {
  const tracks = [
    song(['Radiohead'], 'Creep', 'Pablo Honey', 'GBAYE9300106'),
    song(['radiohead', 'Thom Yorke'], 'Karma Police', 'OK Computer (Collector\'s Edition)', 'GBAYE9700028'),
    song(['Radiohead'], 'Airbag', 'OK Computer', 'GBAYE9700027'),
    song(['Various Artists'], 'Hits', 'Now 1'),
    song([], 'No artist'),
    song(['Simon & Garfunkel'], 'The Boxer', 'Bridge over Troubled Water'),
    song(['Björk'], 'Army of Me', '', 'not an isrc'),
  ];
  const w = wantedArtists(tracks);
  assert.deepEqual(w.map((x) => [x.key, x.names, x.songs]), [
    ['radiohead', ['Radiohead'], 3],
    ['simon garfunkel', ['Simon & Garfunkel'], 1],
    ['bjork', ['Björk'], 1],
  ]);
  assert.deepEqual(w[0].albums, ['Pablo Honey', 'OK Computer (Collector\'s Edition)']);
  assert.deepEqual(w[0].isrcs, ['GBAYE9300106', 'GBAYE9700028']);
  assert.deepEqual(w[2].isrcs, []);
});

test('lidarr: the albums of a playlist, each once, an album of one artist', () => {
  const tracks = [
    song(['Radiohead'], 'Creep', 'Pablo Honey'),
    song(['Radiohead'], 'Anyone Can Play Guitar', 'Pablo Honey (Collector\'s Edition)'),
    song(['Radiohead'], 'Airbag', 'OK Computer'),
    song(['Pavement'], 'Gold Soundz', 'Pablo Honey'),
    song(['Björk'], 'Army of Me'),
    song(['Various Artists'], 'x', 'Now 1'),
  ];
  const a = wantedAlbums(tracks);
  assert.deepEqual(a.map((x) => [x.artistKey, x.album, x.albumKey, x.songs]), [
    ['radiohead', 'Pablo Honey', 'pablo honey', 2],
    ['radiohead', 'OK Computer', 'ok computer', 1],
    ['pavement', 'Pablo Honey', 'pablo honey', 1],
  ]);
});

test('lidarr: the list has the shape the Trackhop server serves, and each id once', () => {
  const list = lidarrJson([
    { id: RADIOHEAD.toUpperCase(), name: 'Radiohead' },
    { id: NIRVANA_US, name: '' },
    { id: RADIOHEAD, name: 'Radiohead again' },
    { id: VARIOUS_ARTISTS, name: 'Various Artists' },
    { id: UNKNOWN_ARTIST, name: '[unknown]' },
    { id: 'nonsense', name: 'Nobody' },
    { id: null, name: 'Nobody' },
  ]);
  assert.deepEqual(list, [{ MusicBrainzId: RADIOHEAD, ArtistName: 'Radiohead' }, { MusicBrainzId: NIRVANA_US }]);
  assert.deepEqual(Object.keys(list[0]), ['MusicBrainzId', 'ArtistName']);
  const text = lidarrText([{ id: RADIOHEAD, name: 'Radiohead' }]);
  assert.deepEqual(JSON.parse(text), [{ MusicBrainzId: RADIOHEAD, ArtistName: 'Radiohead' }]);
  assert.ok(text.endsWith(']\n'));
  assert.equal(lidarrText([]), '[]\n');
  assert.deepEqual(estimateSeconds(10), [11, 22]);
});

test('lidarr: an ISRC leads to the artist, asked as the app asks it, with no header added', async () => {
  const w = world((u) => ({ body: { recordings: [{ id: 'r', 'artist-credit': [credit(RADIOHEAD, 'Radiohead')] }] } }));
  const r = await w.mb.resolveArtist(want('Radiohead', { albums: ['Pablo Honey'], isrcs: ['GBAYE9300106'] }));
  assert.deepEqual(r, { status: 'found', id: RADIOHEAD, name: 'Radiohead', by: 'isrc' });
  assert.equal(w.calls.length, 1);
  assert.equal(w.calls[0].url.href, 'https://musicbrainz.org/ws/2/isrc/GBAYE9300106?fmt=json&inc=artist-credits');
  assert.equal('headers' in w.calls[0].init, false);
  assert.equal(w.calls[0].init.credentials, 'omit');
});

test('lidarr: an ISRC that leads to other artists is not trusted: the name is searched', async () => {
  const w = world((u) => (u.pathname.includes('/isrc/')
    ? { body: { recordings: [{ id: 'r', 'artist-credit': [credit(NIRVANA_UK, 'Karaoke Hits')] }] } }
    : { body: { artists: [{ id: RADIOHEAD, name: 'Radiohead' }, { id: NIRVANA_UK, name: 'Radiohead Tribute Band' }, { id: NIRVANA_US, name: 'Radio Head' }] } }));
  const r = await w.mb.resolveArtist(want('radiohead', { isrcs: ['GBAYE9300106', 'GBAYE9700028'] }));
  assert.deepEqual(r, { status: 'found', id: RADIOHEAD, name: 'Radiohead', by: 'name' });
  assert.deepEqual(w.calls.map((c) => c.url.pathname.replace('/ws/2/', '')), ['isrc/GBAYE9300106', 'isrc/GBAYE9700028', 'artist']);
  assert.equal(search(w.calls[2].url), 'artist:"radiohead"');
  assert.equal(w.calls[2].url.searchParams.get('limit'), '10');
  assert.equal(w.calls[2].url.searchParams.get('fmt'), 'json');
});

test('lidarr: the credited name counts as well as the artist\'s own, accents and "&" aside', async () => {
  const w = world(() => ({ body: { recordings: [{ id: 'r', 'artist-credit': [credit(RADIOHEAD, 'Ye', 'Kanye West')] }] } }));
  assert.equal((await w.mb.resolveArtist(want('KANYE WEST', { isrcs: ['USUM71900001'] }))).id, RADIOHEAD);
  const b = world(() => ({ body: { artists: [{ id: NIRVANA_US, name: 'Earth, Wind & Fire' }] } }));
  const r = await b.mb.resolveArtist(want('x', { names: ['Earth & Wind & Fire', 'Earth'] }));
  assert.deepEqual([r.status, r.id, r.name], ['found', NIRVANA_US, 'Earth, Wind & Fire']);
  assert.equal(b.calls.length, 1);
});

test('lidarr: the name is looked up for the whole act first, then for the first credit', async () => {
  const w = world((u) => ({ body: { artists: search(u).includes('Bad Seeds') ? [] : [{ id: RADIOHEAD, name: 'Nick Cave' }] } }));
  const r = await w.mb.resolveArtist(want('Nick Cave & The Bad Seeds', { names: ['Nick Cave & The Bad Seeds', 'Nick Cave'] }));
  assert.deepEqual([r.status, r.name], ['found', 'Nick Cave']);
  assert.deepEqual(w.calls.map((c) => search(c.url)), ['artist:"Nick Cave & The Bad Seeds"', 'artist:"Nick Cave"']);
});

test('lidarr: namesakes are told apart by an album of theirs, or left out', async () => {
  const hits = { artists: [{ id: NIRVANA_US, name: 'Nirvana' }, { id: NIRVANA_UK, name: 'NIRVANA' }, { id: RADIOHEAD, name: 'Nirvana Tribute' }] };
  const has = (id) => (u) => (u.pathname.endsWith('/artist') ? { body: hits } : { body: { count: search(u).includes(`arid:${id}`) ? 1 : 0 } });
  const one = world(has(NIRVANA_US));
  assert.deepEqual(await one.mb.resolveArtist(want('Nirvana', { albums: ['Nevermind (Deluxe Edition)'] })), { status: 'found', id: NIRVANA_US, name: 'Nirvana', by: 'album' });
  assert.equal(search(one.calls[1].url), `releasegroup:"Nevermind" AND arid:${NIRVANA_US}`);
  assert.equal(one.calls[1].url.searchParams.get('limit'), '1');
  assert.equal(one.calls[1].url.pathname, '/ws/2/release-group');
  assert.equal(one.calls.length, 3);

  const both = world((u) => (u.pathname.endsWith('/artist') ? { body: hits } : { body: { count: 2 } }));
  assert.deepEqual(await both.mb.resolveArtist(want('Nirvana', { albums: ['Nevermind'] })), { status: 'several' });

  const none = world((u) => (u.pathname.endsWith('/artist') ? { body: hits } : { body: { count: 0 } }));
  assert.deepEqual(await none.mb.resolveArtist(want('Nirvana', { albums: ['Nevermind', 'In Utero'] })), { status: 'several' });

  const noAlbum = world(() => ({ body: hits }));
  assert.deepEqual(await noAlbum.mb.resolveArtist(want('Nirvana')), { status: 'several' });
  assert.equal(noAlbum.calls.length, 1);
});

test('lidarr: nothing found is an answer, and it is remembered, so is what was found', async () => {
  const w = world((u) => ({ body: u.pathname.includes('/isrc/') ? {} : { artists: [] } }), {});
  const first = await w.mb.resolveArtist(want('Nobody At All', { isrcs: ['GBAYE9300106'] }));
  assert.deepEqual(first, { status: 'none' });
  assert.equal(w.calls.length, 2);
  assert.deepEqual(await w.mb.resolveArtist(want('nobody at all', { isrcs: ['GBAYE9300106'] })), { status: 'none' });
  assert.equal(w.calls.length, 2);
  const missing = world(() => ({ status: 404, body: {} }));
  assert.deepEqual(await missing.mb.resolveArtist(want('Nobody', { isrcs: ['GBAYE9300106'] })), { status: 'none' });
  assert.equal(missing.mb.failures, 0);
  const found = world(() => ({ body: { artists: [{ id: RADIOHEAD, name: 'Radiohead' }] } }));
  await found.mb.resolveArtist(want('Radiohead'));
  await found.mb.resolveArtist(want('RADIOHEAD'));
  assert.equal(found.calls.length, 1);
});

test('lidarr: at most a request a second, whatever the answers', async () => {
  const w = world(() => ({ body: { artists: [] } }));
  for (const n of ['A', 'B', 'C', 'D']) await w.mb.resolveArtist(want(n));
  const gaps = w.calls.slice(1).map((c, i) => c.at - w.calls[i].at);
  assert.equal(gaps.length, 3);
  assert.ok(gaps.every((g) => g >= 1100), String(gaps));
  assert.equal(w.mb.requests, 4);
});

test('lidarr: a busy MusicBrainz gets one more try after a wait, never at once, and the failure is not remembered', async () => {
  let busy = 2;
  const w = world(() => (busy-- > 0 ? { status: 503 } : { body: { artists: [{ id: RADIOHEAD, name: 'Radiohead' }] } }));
  assert.deepEqual(await w.mb.resolveArtist(want('Radiohead')), { status: 'failed' });
  assert.equal(w.calls.length, 2);
  assert.ok(w.calls[1].at - w.calls[0].at >= 6000);
  assert.equal(w.mb.failures, 1);
  assert.equal((await w.mb.resolveArtist(want('Radiohead'))).status, 'found');
  assert.equal(w.calls.length, 3);
  assert.equal(w.mb.failures, 0);

  // refused once, answered the second time: found
  let once = true;
  const b = world(() => (once ? ((once = false), { status: 503 }) : { body: { artists: [{ id: RADIOHEAD, name: 'Radiohead' }] } }));
  assert.equal((await b.mb.resolveArtist(want('Radiohead'))).status, 'found');
  assert.equal(b.calls.length, 2);

  // offline: fetch itself fails
  const off = world(() => new TypeError('Failed to fetch'));
  assert.deepEqual(await off.mb.resolveArtist(want('Radiohead')), { status: 'failed' });
  assert.equal(off.calls.length, 2);
});

test('lidarr: three failed questions in a row stop the run, an answer in between does not', async () => {
  const down = world(() => ({ status: 503 }));
  assert.equal((await down.mb.resolveArtist(want('A'))).status, 'failed');
  assert.equal((await down.mb.resolveArtist(want('B'))).status, 'failed');
  await assert.rejects(down.mb.resolveArtist(want('C')), MusicBrainzDown);

  let n = 0;
  const flaky = world(() => (++n === 5 ? { body: { artists: [] } } : { status: 503 }));
  assert.equal((await flaky.mb.resolveArtist(want('A'))).status, 'failed');
  assert.equal((await flaky.mb.resolveArtist(want('B'))).status, 'failed');
  assert.equal((await flaky.mb.resolveArtist(want('C'))).status, 'none');
  assert.equal((await flaky.mb.resolveArtist(want('D'))).status, 'failed');
  assert.equal((await flaky.mb.resolveArtist(want('E'))).status, 'failed');
});

test('lidarr: cancelling stops at once, before the request or while it waits', async () => {
  const w = world(() => ({ body: { artists: [] } }));
  const ac = new AbortController();
  ac.abort();
  await assert.rejects(w.mb.resolveArtist(want('A'), { signal: ac.signal }), { name: 'AbortError' });
  assert.equal(w.calls.length, 0);

  const later = new AbortController();
  const b = world((u, n) => {
    if (n === 2) later.abort();
    return { body: { artists: [{ id: RADIOHEAD, name: 'A' }] } };
  });
  const wants = [want('A'), want('B'), want('C')];
  const run = await lookUp(wants, (x, o) => b.mb.resolveArtist(x, o), { signal: later.signal });
  assert.equal(run.stopped, 'cancelled');
  assert.deepEqual(run.results.map((r) => [r.want.key, r.status]), [['a', 'found']]);
  assert.equal(b.calls.length, 2);
  assert.deepEqual(tally(run, 3), { found: 1, none: 0, several: 0, failed: 0, left: 2 });

  const timer = new AbortController();
  setTimeout(() => timer.abort(), 5);
  await assert.rejects(sleepFor(10_000, timer.signal), { name: 'AbortError' });
  await sleepFor(1);
});

test('lidarr: a run reports its progress, and what it found when MusicBrainz stops answering', async () => {
  const steps = [];
  const w = world((u) => (u.searchParams.get('query').includes('"A"') ? { body: { artists: [{ id: RADIOHEAD, name: 'A' }] } } : { status: 503 }));
  const wants = ['A', 'B', 'C', 'D', 'E'].map((n) => want(n));
  const run = await lookUp(wants, (x, o) => w.mb.resolveArtist(x, o), { onStep: (s) => steps.push([s.done, s.total, s.want?.key ?? null]) });
  assert.equal(run.stopped, 'down');
  assert.deepEqual(run.results.map((r) => [r.want.key, r.status]), [['a', 'found'], ['b', 'failed'], ['c', 'failed']]);
  assert.deepEqual(steps, [[0, 5, 'a'], [1, 5, 'b'], [2, 5, 'c'], [3, 5, 'd'], [3, 5, null]]);
  assert.deepEqual(tally(run, 5), { found: 1, none: 0, several: 0, failed: 2, left: 2 });

  const fine = world(() => ({ body: { artists: [] } }));
  const all = await lookUp(wants.slice(0, 2), (x, o) => fine.mb.resolveArtist(x, o));
  assert.equal(all.stopped, null);
  assert.equal(all.results.length, 2);
});

test('lidarr: an album is the release group of that title with the artist among its credits, the plain album before the rest', async () => {
  const groups = [
    { id: RG_LIVE, title: 'OK Computer', 'primary-type': 'Album', 'secondary-types': ['Live'], score: 100, 'artist-credit': [credit(RADIOHEAD, 'Radiohead')] },
    { id: RG_VA, title: 'OK Computer', 'primary-type': 'Album', score: 100, 'artist-credit': [credit(VARIOUS_ARTISTS, 'Various Artists')] },
    { id: 'e1392450-e666-3926-a536-22c65f834433', title: 'OK Computer OKNOTOK 1997 2017', 'primary-type': 'Album', score: 99, 'artist-credit': [credit(RADIOHEAD, 'Radiohead')] },
    { id: RG_OK, title: 'OK Computer', 'primary-type': 'Album', score: 98, 'artist-credit': [credit(RADIOHEAD, 'Radiohead')] },
    { id: 'f1392450-e666-3926-a536-22c65f834433', title: 'OK Computer', 'primary-type': 'Single', score: 100, 'artist-credit': [credit(RADIOHEAD, 'Radiohead')] },
  ];
  const w = world(() => ({ body: { 'release-groups': groups } }));
  const [album] = wantedAlbums([song(['Radiohead'], 'Airbag', 'OK Computer (Collector\'s Edition)')]);
  const r = await w.mb.resolveAlbum(album);
  assert.deepEqual(r, { status: 'found', id: RG_OK, title: 'OK Computer', type: 'Album', artistId: RADIOHEAD, artistName: 'Radiohead' });
  assert.equal(w.calls[0].url.pathname, '/ws/2/release-group');
  assert.equal(search(w.calls[0].url), 'releasegroup:"OK Computer" AND artist:"Radiohead"');
  assert.equal(w.calls[0].url.searchParams.get('limit'), '5');
  // asked again for the same album: remembered
  await w.mb.resolveAlbum(album);
  assert.equal(w.calls.length, 1);
});

test('lidarr: an album nobody has, another artist\'s, or one only "Various Artists" has, is not found', async () => {
  const other = [{ id: RG_OK, title: 'Pablo Honey', 'primary-type': 'Album', score: 100, 'artist-credit': [credit(NIRVANA_US, 'Pavement')] }];
  const w = world(() => ({ body: { 'release-groups': other } }));
  const [honey] = wantedAlbums([song(['Radiohead'], 'Creep', 'Pablo Honey')]);
  assert.deepEqual(await w.mb.resolveAlbum(honey), { status: 'none' });
  const va = world(() => ({ body: { 'release-groups': [{ id: RG_VA, title: 'Pablo Honey', 'primary-type': 'Album', score: 100, 'artist-credit': [credit(VARIOUS_ARTISTS, 'Various Artists')] }] } }));
  assert.deepEqual(await va.mb.resolveAlbum(honey), { status: 'none' });
  const down = world(() => ({ status: 503 }));
  assert.deepEqual(await down.mb.resolveAlbum(honey), { status: 'failed' });
});

test('lidarr: an album by a band the list cut before its "The" is asked for the whole name, then the first credit', async () => {
  const w = world(() => ({ body: { 'release-groups': [] } }));
  const [album] = wantedAlbums([song(['Nick Cave', 'The Bad Seeds'], 'Red Right Hand', 'Let Love In')]);
  assert.deepEqual(await w.mb.resolveAlbum(album), { status: 'none' });
  assert.deepEqual(w.calls.map((c) => search(c.url)), [
    'releasegroup:"Let Love In" AND artist:"Nick Cave & The Bad Seeds"',
    'releasegroup:"Let Love In" AND artist:"Nick Cave"',
  ]);
  // an act the file had whole is asked for once, by its name
  const once = world(() => ({ body: { 'release-groups': [] } }));
  const [boxer] = wantedAlbums(parseText('list.csv', 'title,artist,album\nThe Boxer,Simon & Garfunkel,Bridge over Troubled Water\n').tracks);
  assert.deepEqual(await once.mb.resolveAlbum(boxer), { status: 'none' });
  assert.deepEqual(once.calls.map((c) => search(c.url)), ['releasegroup:"Bridge over Troubled Water" AND artist:"Simon & Garfunkel"']);
});
