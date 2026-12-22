// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { example } from './hopback-example.js';
import { cards, plan, offersTape, say, videoName, EN } from './hopback-cards.js';

const words = { tag: 'Made-up example', what: 'No year', artists: ['A one', 'B two', 'C three', 'D four', 'E five'], songs: ['s1', 's2', 's3', 's4', 's5'] };

test('the example: the cards an export gives, the No. 1 the most played', () => {
  const { model } = example(words);
  assert.deepEqual(plan(model), ['rewind', 'needle', 'heavy', 'songs', 'counter', 'sides', 'label']);
  assert.ok(offersTape(model));
  for (const list of [model.topArtists.map((a) => a.count), model.topSongs.map((s) => s.plays)]) {
    assert.equal(list.length, 5);
    assert.deepEqual(list, [...list].sort((x, y) => y - x));
  }
});

test('the example says so on every card and in its files, and has no year', () => {
  const { model, strings } = example(words, { heavy_no1: 'N. 1' });
  const S = { ...EN, ...strings };
  assert.equal(model.year, null);
  // The label's heading is the subtitle, drawn on its canvas; the other cards have it in their markup.
  assert.equal(S.subtitle, words.tag);
  for (const c of cards(model, S)) {
    if (c.kind !== 'label') assert.ok(c.html.replace(/aria-label="[^"]*"/g, '').includes(words.tag), c.kind);
    assert.ok(!c.html.includes(EN.subtitle), c.kind);
  }
  assert.ok(cards(model, S).find((c) => c.kind === 'heavy').html.includes(words.tag + ' · N. 1'));
  assert.equal(say(S.file, { year: 'hopback', card: 'heavy' }), 'hopback-example-heavy.png');
  assert.equal(videoName(S, null, 'mp4'), 'hopback-example-label.mp4');
  assert.equal(videoName(S, null, 'mp4', true), 'hopback-example-tape.mp4');
});
