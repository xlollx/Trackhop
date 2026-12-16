// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { reorder, hasDates, datedCount, ORDERS } from './reorder.js';
import { track, parseText, encode } from './playlist.js';
import { label } from './match.js';

const t = (artist, title, added) => {
  const x = track(title, artist ? [artist] : []);
  if (added != null) x.addedAt = added;
  return x;
};
const names = (list) => list.map(label);

test('title A to Z and Z to A: capitals and accents do not count, numbers read as numbers', () => {
  const list = [t('X', 'banana'), t('X', 'Éclair'), t('X', 'apple'), t('X', 'Track 10'), t('X', 'Track 2'), t('X', 'Cherry')];
  assert.deepEqual(reorder(list, 'title-az').map((x) => x.title), ['apple', 'banana', 'Cherry', 'Éclair', 'Track 2', 'Track 10']);
  assert.deepEqual(reorder(list, 'title-za').map((x) => x.title), ['Track 10', 'Track 2', 'Éclair', 'Cherry', 'banana', 'apple']);
});

test('artist A to Z and Z to A: songs of one artist by title, songs without an artist last either way', () => {
  const list = [t('Wet Leg', 'Ur Mum'), t('', 'Untitled'), t('architects', 'Nihilist'), t('Wet Leg', 'Chaise Longue'), t('Bonobo', 'Kerala')];
  assert.deepEqual(names(reorder(list, 'artist-az')), ['architects - Nihilist', 'Bonobo - Kerala', 'Wet Leg - Chaise Longue', 'Wet Leg - Ur Mum', 'Untitled']);
  // Z to A turns the artists around; within an artist the songs stay A to Z.
  assert.deepEqual(names(reorder(list, 'artist-za')), ['Wet Leg - Chaise Longue', 'Wet Leg - Ur Mum', 'Bonobo - Kerala', 'architects - Nihilist', 'Untitled']);
});

test('title sort: the same title by two artists is told apart by the artist; a full tie keeps the order it had', () => {
  const list = [t('B', 'Intro'), t('A', 'Intro'), t('A', 'Intro', 5), t('C', 'Alpha')];
  const out = reorder(list, 'title-az');
  assert.deepEqual(names(out), ['C - Alpha', 'A - Intro', 'A - Intro', 'B - Intro']);
  assert.equal(out[1], list[1]);
  assert.equal(out[2], list[2]);
});

test('date added: oldest or newest first, songs without a date last, in the order they had', () => {
  const list = [t('A', 'no date 1'), t('B', 'mid', 2000), t('C', 'old', 1000), t('D', 'no date 2'), t('E', 'new', 3000)];
  assert.deepEqual(reorder(list, 'added-old').map((x) => x.title), ['old', 'mid', 'new', 'no date 1', 'no date 2']);
  assert.deepEqual(reorder(list, 'added-new').map((x) => x.title), ['new', 'mid', 'old', 'no date 1', 'no date 2']);
  assert.equal(hasDates(list), true);
  assert.equal(datedCount(list), 3);
  assert.equal(hasDates([t('A', 'x')]), false);
  assert.equal(hasDates([]), false);
});

test('the list given is never changed', () => {
  const list = [t('B', 'b'), t('A', 'a'), t('C', 'c')];
  const copy = list.slice();
  for (const order of ORDERS) reorder(list, order);
  assert.deepEqual(list, copy);
  for (const x of list) assert.ok(list.includes(x));
});

test('shuffle: a permutation, as the random numbers decide; the last of them cannot step out of the list', () => {
  const list = ['a', 'b', 'c', 'd', 'e'].map((x) => t('', x));
  // random() always 0: every step swaps with the first position.
  assert.deepEqual(reorder(list, 'shuffle', { random: () => 0 }).map((x) => x.title), ['b', 'c', 'd', 'e', 'a']);
  // random() just under 1: every song swaps with itself, the list stays as it is.
  assert.deepEqual(reorder(list, 'shuffle', { random: () => 0.9999999 }).map((x) => x.title), ['a', 'b', 'c', 'd', 'e']);
  // A real run: the same songs, none lost or doubled.
  for (let i = 0; i < 20; i++) {
    const out = reorder(list, 'shuffle');
    assert.equal(out.length, 5);
    assert.deepEqual([...out].sort((x, y) => x.title.localeCompare(y.title)), list);
  }
  assert.deepEqual(reorder([], 'shuffle'), []);
  assert.deepEqual(reorder([t('', 'solo')], 'shuffle').map((x) => x.title), ['solo']);
});

test('an unknown order is refused', () => {
  assert.throws(() => reorder([t('A', 'a')], 'sideways'));
});

test('from a file and back: a CSV with Exportify dates, newest first, written as M3U8 and as CSV', () => {
  const csv = '"Track Name","Artist Name(s)","Added At"\n"Old","A","2020-01-01T00:00:00Z"\n"New","B","2024-01-01T00:00:00Z"\n"Mid","C","2022-06-01T00:00:00Z"\n';
  const tracks = parseText('Liked.csv', csv).tracks;
  assert.ok(hasDates(tracks));
  const out = reorder(tracks, 'added-new');
  assert.deepEqual(out.map((x) => x.title), ['New', 'Mid', 'Old']);
  assert.equal(encode('m3u8', 'Liked', out), '#EXTM3U\r\n#EXTINF:-1,B - New\r\nB - New\r\n#EXTINF:-1,C - Mid\r\nC - Mid\r\n#EXTINF:-1,A - Old\r\nA - Old\r\n');
  assert.equal(encode('csv', 'Liked', out), 'title,artist,album,duration_ms,isrc\r\nNew,B,,,\r\nMid,C,,,\r\nOld,A,,,\r\n');
});

test('from a file and back: the artists are written as the file had them ("AC/DC", "Simon & Garfunkel", "Drake & Future")', () => {
  const csv = 'title,artist\nThe Boxer,Simon & Garfunkel\nEARFQUAKE,"Tyler, The Creator"\nThunderstruck,AC/DC\nSeptember,"Earth, Wind & Fire"\n' +
    'Jumbotron,Drake & Future\nCabriolet,"Guè, ANNA, Sfera Ebbasta"\n';
  const out = reorder(parseText('Mix.csv', csv).tracks, 'artist-az');
  assert.deepEqual(names(out), ['AC/DC - Thunderstruck', 'Drake & Future - Jumbotron', 'Earth, Wind & Fire - September',
    'Guè, ANNA, Sfera Ebbasta - Cabriolet', 'Simon & Garfunkel - The Boxer', 'Tyler, The Creator - EARFQUAKE']);
  assert.equal(encode('csv', 'Mix', out), 'title,artist,album,duration_ms,isrc\r\nThunderstruck,AC/DC,,,\r\nJumbotron,Drake & Future,,,\r\n' +
    'September,"Earth, Wind & Fire",,,\r\nCabriolet,"Guè, ANNA, Sfera Ebbasta",,,\r\nThe Boxer,Simon & Garfunkel,,,\r\nEARFQUAKE,"Tyler, The Creator",,,\r\n');
  assert.equal(encode('text', 'Mix', out.slice(0, 2)), 'AC/DC - Thunderstruck\nDrake & Future - Jumbotron\n');
  assert.deepEqual(out.map((x) => x.artists.length), [1, 2, 1, 3, 1, 1]);
});
