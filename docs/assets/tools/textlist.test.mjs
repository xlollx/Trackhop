// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { parseLine, parseList, creditsOf, artistsOf, unquote, statusOf, rowTracks } from './textlist.js';
import { encode, parseText, reader, artistLine, OUTPUTS } from './playlist.js';

const pair = (r) => (r ? [r.artists, r.title] : null);

test('text list: "Artist - Title" with a hyphen, an en dash and an em dash', () => {
  assert.deepEqual(pair(parseLine('Daft Punk - Around the World')), [['Daft Punk'], 'Around the World']);
  assert.deepEqual(pair(parseLine('Björk – Army of Me')), [['Björk'], 'Army of Me']);
  assert.deepEqual(pair(parseLine('Portishead — Glory Box')), [['Portishead'], 'Glory Box']);
  assert.deepEqual(parseLine('  Daft Punk   -   Around the World  '), { title: 'Around the World', artists: ['Daft Punk'], album: '', how: 'dash', status: 'ok' });
});

test('text list: a dash inside a name is not a separator, the first dash with spaces is', () => {
  assert.deepEqual(pair(parseLine('JAY-Z - Empire State of Mind')), [['JAY-Z'], 'Empire State of Mind']);
  assert.deepEqual(pair(parseLine('Blink-182 - All the Small Things')), [['Blink-182'], 'All the Small Things']);
  assert.deepEqual(pair(parseLine('Pink Floyd - Wish You Were Here - 2011 Remaster')), [['Pink Floyd'], 'Wish You Were Here - 2011 Remaster']);
});

test('text list: "Title by Artist", split at the last "by"', () => {
  assert.deepEqual(parseLine('Creep by Radiohead'), { title: 'Creep', artists: ['Radiohead'], album: '', how: 'by', status: 'guess' });
  assert.deepEqual(pair(parseLine('Stand by Me by Ben E. King')), [['Ben E. King'], 'Stand by Me']);
  assert.deepEqual(pair(parseLine('Blinded by the Light by Manfred Mann\'s Earth Band')), [['Manfred Mann\'s Earth Band'], 'Blinded by the Light']);
  // a dash wins over "by": the dash is how the list is written
  assert.deepEqual(pair(parseLine('Bohemian Rhapsody - Queen')), [['Bohemian Rhapsody'], 'Queen']);
  assert.deepEqual(pair(parseLine('Queen - Stand by Me')), [['Queen'], 'Stand by Me']);
});

test('text list: a line with no artist is a title to fix, a lone dash or "by" is not a split', () => {
  assert.deepEqual(parseLine('Karma Police'), { title: 'Karma Police', artists: [], album: '', how: 'title', status: 'fix' });
  assert.equal(parseLine('Karma Police - ').status, 'fix');
  assert.equal(parseLine('- Karma Police').title, 'Karma Police');
  assert.equal(parseLine('Karma Police by ').status, 'fix');
  assert.equal(parseLine('Blinded by the Light').status, 'guess');
});

test('text list: the order of a dash can be turned round', () => {
  assert.deepEqual(pair(parseLine('Creep - Radiohead', { order: 'title-artist' })), [['Radiohead'], 'Creep']);
  assert.deepEqual(pair(parseLine('Creep\tRadiohead', { order: 'title-artist' })), [['Radiohead'], 'Creep']);
  assert.deepEqual(pair(parseLine('Creep by Radiohead', { order: 'title-artist' })), [['Radiohead'], 'Creep']);
});

test('text list: numbers, bullets, markdown and quotes around a line are taken off', () => {
  const lines = [
    '1. Radiohead - Creep', '2) Björk – Army of Me', '- Massive Attack - Teardrop', '* **Portishead** - Glory Box', '• Air - Sexy Boy',
    '"Blur" - "Song 2"', '“Sia” - “Chandelier”', '#3 Nirvana - Lithium', '"Beck - Loser"', '__Pulp__ - `Common People`', '10. Suede - Animal Nitrate,',
  ];
  assert.deepEqual(lines.map((l) => pair(parseLine(l))), [
    [['Radiohead'], 'Creep'], [['Björk'], 'Army of Me'], [['Massive Attack'], 'Teardrop'], [['Portishead'], 'Glory Box'], [['Air'], 'Sexy Boy'],
    [['Blur'], 'Song 2'], [['Sia'], 'Chandelier'], [['Nirvana'], 'Lithium'], [['Beck'], 'Loser'], [['Pulp'], 'Common People'], [['Suede'], 'Animal Nitrate'],
  ]);
  assert.equal(unquote('"Hello"'), 'Hello');
  assert.equal(unquote('"Hello" by "Adele"'), '"Hello" by "Adele"');
  assert.equal(unquote('"'), '"');
});

test('text list: numbers like "1 - " go only where most of the list has them', () => {
  const numbered = parseList('1 - Radiohead - Creep\n2 - Björk - Army of Me\n03 - Massive Attack - Teardrop\n').rows;
  assert.deepEqual(numbered.map(pair), [[['Radiohead'], 'Creep'], [['Björk'], 'Army of Me'], [['Massive Attack'], 'Teardrop']]);
  // one such line in a list is a song: the artist "1999", not a number
  const plain = parseList('Prince - Purple Rain\n1999 - Prince\n50 Cent - In da Club\n3 - Eurythmics\nSade - Smooth Operator\n').rows;
  assert.deepEqual(plain.map(pair), [[['Prince'], 'Purple Rain'], [['1999'], 'Prince'], [['50 Cent'], 'In da Club'], [['3'], 'Eurythmics'], [['Sade'], 'Smooth Operator']]);
  // titles that start with a number are not numbering
  assert.deepEqual(pair(parseLine('21 Guns - Green Day')), [['21 Guns'], 'Green Day']);
  assert.deepEqual(pair(parseLine('7 Rings by Ariana Grande')), [['Ariana Grande'], '7 Rings']);
});

test('text list: columns pasted from a spreadsheet, with the album as a third column', () => {
  assert.deepEqual(parseLine('Radiohead\tCreep\tPablo Honey'), { title: 'Creep', artists: ['Radiohead'], album: 'Pablo Honey', how: 'tab', status: 'ok' });
  assert.deepEqual(pair(parseLine('Tyler, The Creator\tEARFQUAKE')), [['Tyler, The Creator'], 'EARFQUAKE']);
  // a dash inside a column is part of the column
  assert.deepEqual(pair(parseLine('Pink Floyd\tShine On You Crazy Diamond - Parts I-V')), [['Pink Floyd'], 'Shine On You Crazy Diamond - Parts I-V']);
  const sheet = parseList('Artist\tTitle\tAlbum\nRadiohead\tCreep\tPablo Honey\nBjörk\tArmy of Me\n');
  assert.equal(sheet.skipped, 1);
  assert.deepEqual(sheet.rows.map((r) => [r.n, r.title, r.album]), [[2, 'Creep', 'Pablo Honey'], [3, 'Army of Me', '']]);
});

test('text list: a name is not split at a comma, an ampersand or a slash, only at "feat." and ";"', () => {
  assert.deepEqual(creditsOf('AC/DC'), ['AC/DC']);
  assert.deepEqual(creditsOf('Simon & Garfunkel'), ['Simon & Garfunkel']);
  assert.deepEqual(creditsOf('Earth, Wind & Fire'), ['Earth, Wind & Fire']);
  assert.deepEqual(creditsOf('Tyler, The Creator'), ['Tyler, The Creator']);
  assert.deepEqual(creditsOf('Drake feat. Rihanna'), ['Drake', 'Rihanna']);
  assert.deepEqual(creditsOf('Drake FT Rihanna'), ['Drake', 'Rihanna']);
  assert.deepEqual(creditsOf('Calvin Harris; Rihanna'), ['Calvin Harris', 'Rihanna']);
  assert.deepEqual(creditsOf('Calvin Harris ;Rihanna;  '), ['Calvin Harris', 'Rihanna']);
  assert.deepEqual(creditsOf('Daft Punk featuring Pharrell Williams'), ['Daft Punk', 'Pharrell Williams']);
  assert.deepEqual(creditsOf('Featherweight'), ['Featherweight']);
  assert.deepEqual(pair(parseLine('AC/DC - Thunderstruck')), [['AC/DC'], 'Thunderstruck']);
  assert.deepEqual(pair(parseLine('Drake feat. Rihanna - Take Care')), [['Drake', 'Rihanna'], 'Take Care']);
});

test('text list: a whole list, with what is left out counted and the line numbers kept', () => {
  const text = [
    '# Road trip', '', 'Daft Punk - Around the World', '---', '', '2. Björk – Army of Me', 'Karma Police', 'Creep by Radiohead', '**', '\t',
  ].join('\r\n');
  const { rows, skipped } = parseList(text);
  assert.equal(skipped, 3);
  assert.deepEqual(rows.map((r) => [r.n, r.line, r.title, r.artists, r.status]), [
    [3, 'Daft Punk - Around the World', 'Around the World', ['Daft Punk'], 'ok'],
    [6, '2. Björk – Army of Me', 'Army of Me', ['Björk'], 'ok'],
    [7, 'Karma Police', 'Karma Police', [], 'fix'],
    [8, 'Creep by Radiohead', 'Creep', ['Radiohead'], 'guess'],
  ]);
  assert.deepEqual(parseList(''), { rows: [], skipped: 0 });
  assert.deepEqual(parseList('\n\n  \n'), { rows: [], skipped: 0 });
});

test('text list: a row the visitor has edited counts as checked', () => {
  const guess = parseList('Creep by Radiohead').rows[0];
  assert.equal(statusOf(guess), 'guess');
  assert.equal(statusOf({ ...guess, edited: true }), 'ok');
  assert.equal(statusOf({ ...guess, edited: true, artists: [] }), 'fix');
  assert.equal(statusOf({ ...guess, edited: true, title: ' ' }), 'fix');
  assert.equal(statusOf(parseList('Radiohead - Creep').rows[0]), 'ok');
});

test('text list: the rows as songs and as the files the page writes', () => {
  const rows = parseList('Daft Punk - Around the World\nAC/DC - Thunderstruck\nTyler, The Creator\tEARFQUAKE\tIGOR\nKarma Police').rows;
  rows[3].artists = ['Radiohead'];
  const songs = rowTracks(rows);
  assert.deepEqual(songs.map((t) => [t.title, t.artists, t.album, t.durationMs, t.isrc]), [
    ['Around the World', ['Daft Punk'], '', 0, null],
    ['Thunderstruck', ['AC/DC'], '', 0, null],
    ['EARFQUAKE', ['Tyler, The Creator'], 'IGOR', 0, null],
    ['Karma Police', ['Radiohead'], '', 0, null],
  ]);
  assert.equal(encode('csv', 'x', songs), 'title,artist,album,duration_ms,isrc\r\nAround the World,Daft Punk,,,\r\nThunderstruck,AC/DC,,,\r\nEARFQUAKE,"Tyler, The Creator",IGOR,,\r\nKarma Police,Radiohead,,,\r\n');
  assert.equal(encode('text', 'x', songs), 'Daft Punk - Around the World\nAC/DC - Thunderstruck\nTyler, The Creator - EARFQUAKE\nRadiohead - Karma Police\n');
  assert.match(encode('m3u8', 'x', songs), /^#EXTM3U\r\n#EXTINF:-1,Daft Punk - Around the World\r\nDaft Punk - Around the World\r\n/);
  assert.match(encode('xspf', 'x', songs), /<track><title>Thunderstruck<\/title><creator>AC\/DC<\/creator><\/track>/);
  // a row with no title left is not a song; the visitor's removed rows are not passed in at all
  assert.deepEqual(rowTracks([{ title: '  ', artists: ['A'], album: '' }]), []);
  // and what the page writes reads back as the same songs through the file reader
  const again = parseText('list.csv', encode('csv', 'x', rowTracks(parseList('Daft Punk - Around the World\nBjörk - Army of Me').rows))).tracks;
  assert.deepEqual(again.map((t) => [t.artists, t.title]), [[['Daft Punk'], 'Around the World'], [['Björk'], 'Army of Me']]);
});

test('text list: an artist is written as it was typed, in every format the page writes', () => {
  const typed = [
    ['AC/DC', 'Thunderstruck', ['AC/DC']],
    ['Simon & Garfunkel', 'The Boxer', ['Simon & Garfunkel']],
    ['Earth, Wind & Fire', 'September', ['Earth, Wind & Fire']],
    ['Tyler, The Creator', 'EARFQUAKE', ['Tyler, The Creator']],
    ['Drake feat. Rihanna', 'Take Care', ['Drake', 'Rihanna']],
    ['Calvin Harris; Rihanna', 'This Is What You Came For', ['Calvin Harris', 'Rihanna']],
    ['Guè, ANNA, Sfera Ebbasta', 'Cabriolet', ['Guè, ANNA, Sfera Ebbasta']],
  ];
  const rows = parseList(typed.map(([a, title]) => a + ' - ' + title).join('\n')).rows;
  assert.deepEqual(rows.map((r) => r.artists), typed.map(([, , names]) => names));
  assert.deepEqual(rows.map((r) => r.artistCredit), [undefined, undefined, undefined, undefined, 'Drake feat. Rihanna', 'Calvin Harris; Rihanna', undefined]);
  const songs = rowTracks(rows);
  assert.deepEqual(songs.map(artistLine), typed.map(([a]) => a));
  for (const out of Object.keys(OUTPUTS)) {
    const text = encode(out, 'x', songs);
    let back;
    if (out === 'text') { const r = reader('text'); r.push(text); back = r.end().tracks; } else back = parseText('x.' + OUTPUTS[out], text).tracks;
    assert.deepEqual(back.map(artistLine), typed.map(([a]) => a), out);
    assert.deepEqual(back.map((t) => t.title), typed.map(([, title]) => title), out);
  }
  assert.equal(encode('csv', 'x', songs.slice(4, 6)), 'title,artist,album,duration_ms,isrc\r\nTake Care,Drake feat. Rihanna,,,\r\nThis Is What You Came For,"Calvin Harris; Rihanna",,,\r\n');
  // what the visitor types instead is what is written; names changed some other way are written as names
  assert.deepEqual(artistsOf('Drake; Future'), { artists: ['Drake', 'Future'], artistCredit: 'Drake; Future' });
  assert.deepEqual(artistsOf(' "AC/DC" '), { artists: ['AC/DC'] });
  assert.deepEqual(artistsOf(''), { artists: [] });
  assert.equal(artistLine({ ...songs[4], artists: ['Drake'] }), 'Drake');
  assert.deepEqual(rowTracks([{ title: 'Song', artists: [], artistCredit: 'Gone', album: '' }]).map(artistLine), ['']);
});
