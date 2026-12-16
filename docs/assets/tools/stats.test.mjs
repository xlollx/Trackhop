// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { playlistStats, clock, parts, decadeOf } from './stats.js';
import { track, parseText } from './playlist.js';

const t = (artists, title, ms = 0, extra = {}) => Object.assign(track(title, [].concat(artists), '', ms), extra);

test('clock and parts: lengths and totals as they are read out', () => {
  assert.equal(clock(221000), '3:41');
  assert.equal(clock(3661000), '1:01:01');
  assert.equal(clock(59600), '1:00');
  assert.equal(clock(0), '0:00');
  assert.deepEqual(parts(0), { days: 0, hours: 0, minutes: 0 });
  assert.deepEqual(parts((26 * 60 + 41) * 60000), { days: 1, hours: 2, minutes: 41 });
  assert.deepEqual(parts(89 * 1000), { days: 0, hours: 0, minutes: 1 });
  assert.equal(decadeOf(1994), 1990);
  assert.equal(decadeOf(2000), 2000);
});

test('total time, average, and songs without a length left out of both', () => {
  const s = playlistStats([t('A', 'one', 180000), t('B', 'two', 240000), t('C', 'no length', 0)]);
  assert.deepEqual([s.songs, s.timed, s.totalMs, s.averageMs], [3, 2, 420000, 210000]);
  const none = playlistStats([t('A', 'x'), t('B', 'y')]);
  assert.deepEqual([none.songs, none.timed, none.totalMs, none.averageMs, none.longest, none.shortest], [2, 0, 0, 0, [], []]);
  const empty = playlistStats([]);
  assert.deepEqual([empty.songs, empty.artists, empty.topArtists, empty.decades, empty.oldest], [0, 0, [], [], null]);
});

test('top artists: once per song for each artist credited, whatever the spelling, most songs first', () => {
  const list = [
    t(['Beyoncé', 'JAY-Z'], 'Crazy in Love', 236000),
    t('Beyonce', 'Halo', 261000),
    t('JAY-Z', 'Encore', 200000),
    t(['The Strokes'], 'Reptilia', 220000),
    t(['Strokes', 'Strokes'], 'Last Nite', 193000),
    t('Bonobo', 'Kerala', 245000),
  ];
  const s = playlistStats(list, { top: 3 });
  assert.deepEqual(s.topArtists, [
    { name: 'Beyoncé', songs: 2, ms: 497000 },
    { name: 'JAY-Z', songs: 2, ms: 436000 },
    { name: 'The Strokes', songs: 2, ms: 413000 },
  ]);
  assert.equal(s.artists, 4);
  // Ties on the songs: the one with more time first, then by name.
  const tied = playlistStats([t('B', 'x', 1000), t('A', 'y', 1000), t('C', 'z', 5000)]).topArtists.map((a) => a.name);
  assert.deepEqual(tied, ['C', 'A', 'B']);
});

test('top artists: an act read from a file is one artist, as the file spells it; several artists are still several', () => {
  const csv = 'title,artist,album,duration_ms\n' +
    'The Boxer,Simon & Garfunkel,Bridge over Troubled Water,308000\n' +
    'Cecilia,Simon and Garfunkel,Bridge over Troubled Water,175000\n' +
    'Duet,"Simon & Garfunkel, Paul McCartney",,200000\n' +
    'Thunderstruck,AC/DC,The Razors Edge,292000\n' +
    'Crew Love,"Drake, The Weeknd",Take Care,209000\n' +
    'One Dance,Drake,Views,173000\n' +
    'Jumbotron,"Drake, Future",,180000\n' +
    'September,"Earth, Wind & Fire",,215000\n' +
    'Cabriolet,"Guè, ANNA, Sfera Ebbasta",,190000\n';
  const s = playlistStats(parseText('Mix.csv', csv).tracks, { top: 10 });
  assert.deepEqual(s.topArtists.map((a) => [a.name, a.songs]), [
    ['Simon & Garfunkel', 3], ['Drake', 3], ['AC/DC', 1], ['Earth, Wind & Fire', 1], ['The Weeknd', 1], ['Paul McCartney', 1],
    ['ANNA', 1], ['Guè', 1], ['Sfera Ebbasta', 1], ['Future', 1],
  ]);
  assert.equal(s.artists, 10);
  // one album by an act written two ways is one album (Bridge over Troubled Water), the songs without one are none
  assert.equal(s.albums, 4);
  // the song lists name the artists as the file did
  const short = playlistStats(parseText('Mix.csv', csv).tracks, { extremes: 9 }).shortest.map((x) => x.artist);
  assert.deepEqual(short, ['Drake', 'Simon and Garfunkel', 'Drake, Future', 'Guè, ANNA, Sfera Ebbasta', 'Simon & Garfunkel, Paul McCartney',
    'Drake, The Weeknd', 'Earth, Wind & Fire', 'AC/DC', 'Simon & Garfunkel']);
});

test('the spelling most songs use is the one shown', () => {
  const s = playlistStats([t('Sigur Rós', 'a'), t('Sigur Ros', 'b'), t('Sigur Ros', 'c')]);
  assert.deepEqual(s.topArtists, [{ name: 'Sigur Ros', songs: 3, ms: 0 }]);
});

test('albums: one album under its edition names, the same title by two artists is two', () => {
  const a = (artist, album) => Object.assign(track('x', [artist], album), {});
  const s = playlistStats([a('Tame Impala', 'Currents'), a('Tame Impala', 'Currents (Deluxe Edition)'), a('Other', 'Currents'), a('Tame Impala', '')]);
  assert.equal(s.albums, 2);
});

test('years and decades: only the songs that have one, in order', () => {
  const s = playlistStats([t('A', 'a', 0, { year: 1994 }), t('B', 'b', 0, { year: 1999 }), t('C', 'c', 0, { year: 2013 }), t('D', 'd'), t('E', 'e', 0, { year: 1994 })]);
  assert.deepEqual(s.years, [{ year: 1994, songs: 2 }, { year: 1999, songs: 1 }, { year: 2013, songs: 1 }]);
  assert.deepEqual(s.decades, [{ decade: 1990, songs: 3 }, { decade: 2010, songs: 1 }]);
  assert.deepEqual([s.dated, s.oldest, s.newest], [4, 1994, 2013]);
  const none = playlistStats([t('A', 'a')]);
  assert.deepEqual([none.years, none.decades, none.dated, none.newest], [[], [], 0, null]);
});

test('longest and shortest: songs with a length only, the first of two equal ones first', () => {
  const list = [t('A', 'mid', 200000), t('B', 'zero', 0), t('C', 'long', 600000), t('D', 'short', 60000), t('E', 'mid2', 200000), t('F', 'long2', 600000)];
  const s = playlistStats(list, { extremes: 2 });
  assert.deepEqual(s.longest.map((x) => x.title), ['long', 'long2']);
  assert.deepEqual(s.shortest.map((x) => x.title), ['short', 'mid']);
  assert.deepEqual(s.longest[0], { title: 'long', artist: 'C', durationMs: 600000 });
  // With a single length there is nothing to compare it with.
  assert.deepEqual(playlistStats([t('A', 'only', 1000), t('B', 'none')]).longest, []);
});

test('from a file: an Exportify CSV with years, worked through readers to the figures', () => {
  const csv = '"Track Name","Artist Name(s)","Album Name","Release Date","Duration (ms)"\n' +
    '"Kerala","Bonobo","Migration","2017-01-13",245000\n' +
    '"Cirrus","Bonobo","The North Borders","2013-03-29",350000\n' +
    '"Gorilla","Little Simz","Grey Area","2019-03-01",200000\n';
  const s = playlistStats(parseText('Mix.csv', csv).tracks);
  assert.deepEqual([s.songs, s.artists, s.albums, s.totalMs], [3, 2, 3, 795000]);
  assert.deepEqual(s.topArtists[0], { name: 'Bonobo', songs: 2, ms: 595000 });
  assert.deepEqual(s.decades, [{ decade: 2010, songs: 3 }]);
  assert.deepEqual([s.oldest, s.newest], [2013, 2019]);
});
