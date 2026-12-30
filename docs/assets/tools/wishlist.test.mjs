// node --test docs/assets/tools/*.test.mjs
// The fixtures' fragments were made with java.util.zip.Deflater, as the app does; WishlistLinkTest.kt makes the same ones.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { read, write, parse, fromLines, places, MAX_FIELD, MAX_FRAGMENT } from './wishlist.js';
import { WORDS } from './wishlist-words.js';

const fixtures = JSON.parse(readFileSync(new URL('./wishlist.fixtures.json', import.meta.url), 'utf8'));

test('the app\'s links are read', async () => {
  for (const { fragment, ...list } of fixtures) assert.deepEqual(await read(fragment), list);
});

test('a list made on the page is read back', async () => {
  const { records, name } = fixtures[0];
  const d = await read(await write(name, records));
  assert.deepEqual([d.name, d.records, d.parts], [name, records, 1]);
});

test('what is not a list is refused', async () => {
  for (const f of ['', '%%%', 'not-a-link', fixtures[0].fragment.slice(0, 40)]) await assert.rejects(() => read(f), undefined, f);
  for (const t of ['1\tP\t1\tMix\nSong\tBand', '2\tW\t1\tx\nA', '1\tW\t0\tx', '1\tW\t1\tx\n\tonly an artist']) assert.throws(() => parse(t), undefined, t);
});

test('a link is somebody else\'s text: cut, numbers checked, addresses made here', () => {
  const d = parse('1\tW:x:-2:9\t-5\tName\n' + 'a'.repeat(5000) + '\tb\tc\t19999\t12/../../evil\t\u0007note');
  const [r] = d.records;
  assert.deepEqual([r.title.length, r.year, r.release, r.note, d.parts, d.total], [MAX_FIELD, '', '', 'note', 1, 1]);
  for (const [, url] of places({ ...r, title: '"><script>', artist: '&x=#' })) {
    const u = new URL(url);
    assert.ok(['www.discogs.com', 'bandcamp.com', 'www.ebay.com'].includes(u.host) && u.protocol === 'https:' && !u.hash && !u.searchParams.has('x'), url);
  }
  assert.equal(places({ title: 'T', artist: 'A', format: '', release: '42' })[0][1], 'https://www.discogs.com/release/42');
});

test('lines pasted', () => {
  assert.deepEqual(fromLines(' Mira Holt - Paper Lanterns \n\nThe Go-Betweeners – Low-Fi\nSeven Umbrellas'), [
    { artist: 'Mira Holt', title: 'Paper Lanterns' }, { artist: 'The Go-Betweeners', title: 'Low-Fi' }, { title: 'Seven Umbrellas', artist: '' }]);
});

test('17 languages, every word in each, with its blanks', () => {
  assert.equal(Object.keys(WORDS).length, 17);
  const blanks = (s) => (s.match(/\{\w+\}/g) || []).sort().join();
  for (const [l, w] of Object.entries(WORDS)) for (const [k, s] of Object.entries(WORDS.en)) assert.equal(blanks(w[k] || '?{'), blanks(s), `${l}.${k}`);
  assert.equal(MAX_FRAGMENT, 3900);
});
