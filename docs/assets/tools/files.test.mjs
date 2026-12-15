// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { OUTPUT_LIST, TYPES, sameOutput, tracksOf, baseName } from './files.js';
import { encode, OUTPUTS, track } from './playlist.js';

test('every file the pages write has a type, an ending and an encoder', () => {
  const songs = [track('Creep', ['Radiohead'], 'Pablo Honey', 238640, 'GBAYE9300106')];
  for (const o of OUTPUT_LIST) {
    assert.ok(TYPES[o], o);
    assert.ok(OUTPUTS[o], o);
    assert.ok(encode(o, 'Night drive', songs).includes('Creep'), o);
  }
});

test('the output that keeps the kind of file that came in', () => {
  assert.equal(sameOutput('csv'), 'csv');
  assert.equal(sameOutput('m3u'), 'm3u8');
  assert.equal(sameOutput('pls'), 'm3u8');
  assert.equal(sameOutput('xspf'), 'xspf');
  assert.equal(sameOutput('json'), 'jspf');
  assert.equal(sameOutput('text'), 'text');
  assert.equal(sameOutput('wpl'), 'wpl');
  // a library, an OPML list or anything else goes out as CSV
  assert.equal(sameOutput('itunes'), 'csv');
  assert.equal(sameOutput(undefined), 'csv');
  for (const f of ['csv', 'm3u', 'pls', 'xspf', 'json', 'text', 'wpl', 'itunes']) assert.ok(OUTPUT_LIST.includes(sameOutput(f)), f);
});

test('the name of a file without its ending', () => {
  assert.equal(baseName('Night drive.m3u8'), 'Night drive');
  assert.equal(baseName('road.trip.2024.csv'), 'road.trip.2024');
  assert.equal(baseName('no ending'), 'no ending');
  assert.equal(baseName('.hidden'), '.hidden');
});

test('the songs of a file that was read, as one list', () => {
  const a = track('A'), b = track('B');
  assert.deepEqual(tracksOf({ tracks: [a, b] }), [a, b]);
  assert.deepEqual(tracksOf({ library: { asOneList: () => [b] } }), [b]);
  assert.deepEqual(tracksOf({}), []);
});
