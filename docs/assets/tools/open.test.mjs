// node --test docs/assets/tools/*.test.mjs
// The fragments below were made with java.util.zip.Deflater and java.util.Base64, called as
// UniversalLink.encode does (BEST_COMPRESSION, raw, base64url without padding).
import test from 'node:test';
import assert from 'node:assert/strict';
import { read } from './open.js';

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
