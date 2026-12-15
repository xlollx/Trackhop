// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeLists } from './merge.js';
import { track, parseText, encode } from './playlist.js';
import { label } from './match.js';

const t = (artist, title, ms = 0, isrc = null) => track(title, artist ? [artist] : [], '', ms, isrc);
const names = (list) => list.map(label);

test('merge: the files one after the other, each song once, the first copy staying', () => {
  const a = { name: 'Road trip', tracks: [t('Bonobo', 'Kerala', 245000, 'GBCFB1700001'), t('Bryan Adams', 'Throne', 200000), t('Little Simz', 'Gorilla')] };
  const b = { name: 'Late night', tracks: [t('Fred again..', 'Delilah'), t('bonobo', 'Kerala - Single Version', 247000, 'GBCFB1700001'), t('Bryan Adams', 'Throne (Remastered 2011)', 201000), t('Khruangbin', 'Time (You and I)')] };
  const r = mergeLists([a, b]);
  assert.deepEqual(names(r.tracks), ['Bonobo - Kerala', 'Bryan Adams - Throne', 'Little Simz - Gorilla', 'Fred again.. - Delilah', 'Khruangbin - Time (You and I)']);
  assert.deepEqual(r.dropped.map((d) => [d.track.title, d.from, d.at, d.of.track.title, d.of.from, d.of.at, d.why]), [
    ['Kerala - Single Version', 1, 2, 'Kerala', 0, 1, 'isrc'],
    ['Throne (Remastered 2011)', 1, 3, 'Throne', 0, 2, 'same'],
  ]);
  assert.deepEqual(r.counts, [{ name: 'Road trip', songs: 3, kept: 3, dropped: 0 }, { name: 'Late night', songs: 4, kept: 2, dropped: 2 }]);
});

test('merge: a repeat inside one file goes too, another version stays, so does a much longer take', () => {
  const r = mergeLists([
    { name: 'One', tracks: [t('A', 'Song', 240000), t('B', 'Other'), t('A', 'Song', 241000), t('A', 'Song - Live', 250000), t('A', 'Song', 600000)] },
    { name: 'Two', tracks: [t('A', 'Song - Live', 251000), t('B', 'Other')] },
  ]);
  assert.deepEqual(names(r.tracks), ['A - Song', 'B - Other', 'A - Song - Live', 'A - Song']);
  assert.deepEqual(r.dropped.map((d) => [d.from, d.at, d.of.from, d.of.at]), [[0, 3, 0, 1], [1, 1, 0, 4], [1, 2, 0, 2]]);
  assert.deepEqual(r.counts.map((c) => [c.kept, c.dropped]), [[4, 1], [0, 2]]);
});

test('merge: nothing to drop, one list, no list', () => {
  const only = [t('A', 'a'), t('B', 'b')];
  const same = mergeLists([{ name: 'x', tracks: only }]);
  assert.deepEqual(same.tracks, only);
  assert.deepEqual(same.dropped, []);
  const none = mergeLists([]);
  assert.deepEqual([none.tracks, none.dropped, none.counts], [[], [], []]);
  const empty = mergeLists([{ name: 'x', tracks: [] }, { name: 'y', tracks: only }]);
  assert.deepEqual(empty.counts, [{ name: 'x', songs: 0, kept: 0, dropped: 0 }, { name: 'y', songs: 2, kept: 2, dropped: 0 }]);
});

test('merge: files of different kinds, read as the other tools read them, and written as one', () => {
  const csv = parseText('mix.csv', 'title,artist,album,duration_ms,isrc\nChaise Longue,Wet Leg,Wet Leg,197000,\nNihilist,Architects,,230000,\n').tracks;
  const m3u = parseText('mix.m3u8', '#EXTM3U\n#EXTINF:197,Wet Leg - Chaise Longue\nx.mp3\n#EXTINF:215,Idles - Gift Horse\ny.mp3\n').tracks;
  const r = mergeLists([{ name: 'mix', tracks: csv }, { name: 'mix2', tracks: m3u }]);
  assert.deepEqual(names(r.tracks), ['Wet Leg - Chaise Longue', 'Architects - Nihilist', 'Idles - Gift Horse']);
  assert.equal(r.dropped.length, 1);
  assert.equal(encode('text', 'Merged', r.tracks), 'Wet Leg - Chaise Longue\nArchitects - Nihilist\nIdles - Gift Horse\n');
});

test('merge: the artists are written as the files had them, and a song whose artists are written two ways is one song', () => {
  const csv = parseText('a.csv', 'title,artist,duration_ms\nThunderstruck,AC/DC,292000\nJumbotron,Drake & Future,180000\n').tracks;
  const m3u = parseText('b.m3u8', '#EXTM3U\n#EXTINF:180,Drake, Future - Jumbotron\nx.mp3\n#EXTINF:308,Simon & Garfunkel - The Boxer\ny.mp3\n' +
    '#EXTINF:215,Earth, Wind & Fire - September\nz.mp3\n').tracks;
  const r = mergeLists([{ name: 'A', tracks: csv }, { name: 'B', tracks: m3u }]);
  assert.deepEqual(r.dropped.map((d) => [d.track.title, d.from, d.of.from]), [['Jumbotron', 1, 0]]);
  assert.equal(encode('text', 'Merged', r.tracks), 'AC/DC - Thunderstruck\nDrake & Future - Jumbotron\nSimon & Garfunkel - The Boxer\nEarth, Wind & Fire - September\n');
  assert.match(encode('xspf', 'Merged', r.tracks), /<creator>AC\/DC<\/creator>[\s\S]*<creator>Drake &amp; Future<\/creator>[\s\S]*<creator>Simon &amp; Garfunkel<\/creator>/);
});
