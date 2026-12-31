// node --test docs/assets/tools/*.test.mjs
// The fragments below were made with java.util.zip.Deflater and java.util.Base64, called as
// UniversalLink.encode does (BEST_COMPRESSION, raw, base64url without padding).
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { inflate, b64, read } from './open.js';

// The same links LinkTwinsTest.kt reads in the app.
const fixtures = JSON.parse(readFileSync(new URL('./open.fixtures.json', import.meta.url), 'utf8'));

test('one track', async () => {
  const d = await read('M-QM4TTkdM4sKTm8QKGsNL8kkQuZw-mbmZfI6RniZGBgZmxgYGBiBAA');
  assert.equal(d.single, true);
  assert.deepEqual(d.items, [{ title: 'Città vuota', artist: 'Mina', isrc: 'ITB006300042' }]);
});

test('a playlist, with accents, symbols and a song without ISRC', async () => {
  const d = await read('M-QM4DTidC0uSSxJVXg0o4HLqTQ_T6EsMzE9PTNfQSM4I7EoVaEkI1XBJ78sVZPTObUYJOBclJqbn5eZl8npGRLqa25oamBgbGzMFZKfXZnP6ZGZnVhUqhBakpiSqKPwdF370yWznk_Z8Lh50uOm1Y-bV3MCAA');
  assert.equal(d.single, false);
  assert.equal(d.name, 'Estate ☀');
  assert.deepEqual([d.total, d.part, d.parts, d.first], [2, 1, 1, 1]);
  assert.deepEqual(d.items[1], { title: 'Tokyo', artist: 'Hikaru Utada, 宇多田ヒカル', isrc: '' });
});

test('the second of three links of a long playlist', async () => {
  const d = await read('M-QMsDKyMrYyNjDkNDMx4AzKT0xRKCnKLODyyC8oOLy2ID8nJ5EzODO9tEgh6PDmYk53J8dIVwNTAwMLCwMuXz1HPU89BY2czLJUTU5HZ30XZx0F99LU4hJOAA');
  assert.equal(d.name, 'Road trip');
  assert.deepEqual([d.single, d.total, d.part, d.parts, d.first, d.items.length], [false, 640, 2, 3, 301, 2]);
});

test('a link with no songs, of another version, cut short or not ours is refused', async () => {
  for (const f of ['M-QM4TTgdM0tKKkEAA', 'M-IM4DTk9EksSS3icuR04gQA', 'M-QM4TTkdM4sKTm8QKGsNL8kkQuZw', '', '%%%', 'not-a-link']) {
    await assert.rejects(() => read(f), undefined, 'accepted: ' + f);
  }
});

test('links of released versions and with the same playlist elsewhere, the ones the app\'s test reads', async () => {
  for (const f of [...fixtures.released, ...fixtures.twins]) {
    const d = await read(f.fragment);
    assert.deepEqual([d.name, d.single, d.total, d.part, d.parts, d.first], [f.name, f.single, f.total, f.part, f.parts, f.first], f.name);
    if (f.titles) assert.deepEqual(d.items.map((i) => i.title), f.titles);
    assert.deepEqual(d.twins.map((t) => [t.service, t.id]), f.twins);
    assert.deepEqual(d.twins.map((t) => t.url), f.urls || []);
  }
});

test('the reader of 2.5.0 finds the songs in a link with the same playlist elsewhere', async () => {
  // docs/assets/tools/open.js as released with 2.5.0.
  function released(text) {
    const lines = text.split('\n');
    const head = lines[0].split('\t');
    if (head.length < 4 || head[0] !== '1') throw new Error('format');
    const items = lines.slice(1)
      .map((l) => { const f = l.split('\t'); return { title: f[0] || '', artist: f[1] || '', isrc: f[2] || '' }; })
      .filter((i) => i.title);
    if (!items.length) throw new Error('empty');
    const kind = head[1].split(':');
    const parts = parseInt(kind[2], 10) > 1 ? parseInt(kind[2], 10) : 1;
    return {
      single: kind[0] === 'T', total: parseInt(head[2], 10) || items.length, name: head.slice(3).join('\t'), items,
      part: parts > 1 ? (parseInt(kind[1], 10) || 1) : 1, parts, first: parts > 1 ? (parseInt(kind[3], 10) || 1) : 1,
    };
  }
  for (const f of fixtures.twins) {
    const d = released(await inflate(b64(f.fragment)));
    assert.deepEqual([d.name, d.single, d.total, d.part, d.parts, d.first], [f.name, f.single, f.total, f.part, f.parts, f.first]);
    assert.deepEqual(d.items.map((i) => i.title), f.titles);
  }
  // One sent again when it changes is an ordinary playlist to it; the changes alone it says it cannot read.
  for (const f of fixtures.update) {
    const text = await inflate(b64(f.fragment));
    if (f.page === 'only') assert.throws(() => released(text), /format/, f.what);
    else assert.deepEqual(released(text).items.map((i) => i.title), f.songs, f.what);
  }
  // It says it cannot read an album or an artist, rather than show a song of that name.
  for (const f of fixtures.one) { const text = await inflate(b64(f.fragment)); assert.throws(() => released(text), /format/, f.what); }
});

test('an invitation to follow the playlist: handed to the app only in its own shape', async () => {
  for (const f of fixtures.follow) {
    const d = await read(f.fragment);
    assert.equal(d.follow ? (d.follow.newer ? 'newer' : 'ok') : 'none', f.reads, f.what);
    if (d.follow) assert.equal(d.follow.url, 'songport://join#' + f.fields);
    assert.deepEqual([d.name, d.items.length, d.twins.length], ['Road trip', 2, f.twins], f.what);
  }
  for (const f of [...fixtures.released, ...fixtures.twins]) assert.equal((await read(f.fragment)).follow, null);
});

test('an album and an artist, in a version of their own', async () => {
  for (const f of fixtures.one) {
    if (f.reads === 'newer' || f.reads === 'none') { await assert.rejects(() => read(f.fragment), undefined, f.what); continue; }
    const d = await read(f.fragment);
    assert.deepEqual([d.kind, d.single, d.items], [f.reads, true, [{ title: f.title, artist: f.artist, isrc: f.upc }]], f.what);
  }
  for (const f of [...fixtures.released, ...fixtures.twins, ...fixtures.follow]) assert.equal((await read(f.fragment)).kind, '');
});

test('a playlist that is sent again when it changes: what changed, and which message it is', async () => {
  for (const f of fixtures.update) {
    const d = await read(f.fragment);
    const u = d.update;
    assert.equal(!u ? 'none' : u.after ? 'only' : u.added.length || u.gone ? 'changes' : 'copy', f.page, f.what);
    assert.deepEqual(d.items.map((i) => i.title), f.songs, f.what);
    if (u) assert.deepEqual([u.number, u.after, u.added.map((i) => i.title), u.removed, u.gone], [f.number, f.after, f.added, f.removed, f.gone], f.what);
  }
  for (const f of [...fixtures.released, ...fixtures.twins, ...fixtures.follow]) assert.equal((await read(f.fragment)).update, null);
});

test('a short link that unpacks to a book is refused, and one as long as ours is read', async () => {
  const { deflateRawSync } = await import('node:zlib');
  const link = (text) => deflateRawSync(Buffer.from(text), { level: 9 }).toString('base64url');
  const bomb = link('1\tP\t900000\tMix' + '\na'.repeat(900000));
  assert.ok(bomb.length < 6000);
  await assert.rejects(() => read(bomb), /too long/);
  await assert.rejects(() => read(link('1\tP\t1\tMix\n' + 'a'.repeat(300000))), /too long/);
  await assert.rejects(() => read(link('1\tP\t2001\tMix' + '\na'.repeat(2001))), /too long/);
  assert.equal((await read(link('1\tP\t300\tMix' + '\na\tb'.repeat(300)))).items.length, 300);
});
