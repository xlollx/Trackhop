// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { needleOrder, javaHash, rpm, SPEEDS, namePalette, tones, hex, contrast, dominant, plan, cards, labelLines, fromSummary, EN, esc } from './hopback-cards.js';
import { Listening } from './listening.js';

const int = (h) => parseInt(h.slice(1), 16);
const near = (a, b) => [16, 8, 0].every((sh) => Math.abs((int(a) >> sh & 255) - (int(b) >> sh & 255)) <= 1);

test('record speed: 78 up to 25, 45 from 26 to 40, 33⅓ from 41, none without an age', () => {
  assert.deepEqual([10, 25, 26, 40, 41, 80].map(rpm), ['78', '78', '45', '45', '33⅓', '33⅓']);
  assert.equal(rpm(null), null);
  assert.equal(rpm(undefined), null);
  assert.equal(SPEEDS.length, 3);
});

test("a name's colours are the app's (CoverArt.namePalette, PosterPalette.tones)", () => {
  // Reference values from :core (CoverArt.namePalette, PosterPalette.tones Classic) for the same names.
  assert.deepEqual(namePalette('Band B').map(hex), ['#8C2061', '#D84426', '#8326BA', '#43E49E', '#371027']);
  assert.deepEqual(namePalette('Velvet Harbour').map(hex), ['#8C2042', '#D88B26', '#9C26BA', '#43E499', '#37101C']);
  assert.deepEqual(namePalette('Ottavio Sun').map(hex), ['#20588C', '#3E26D8', '#26BAA1', '#E49B43', '#102437']);
  const t = tones([], 'Band B');
  assert.equal(t.ground, '#3D192F');
  assert.equal(t.groundEnd, '#180B13');
  assert.ok(near(t.accent, '#42E49E'), t.accent);
  // From a cover's colours: the ground takes the main one's hue, the accent the most colourful one.
  const c = tones([0x2E7A8C, 0xF39A78, 0x174552], 'x');
  assert.equal(c.ground, '#19363D');
  assert.equal(c.groundEnd, '#0B1618');
  assert.ok(near(c.accent, '#F0845B'), c.accent);
});

test('every ground reads: white and the accent at 4.5:1 or more', () => {
  for (let i = 0; i < 300; i++) {
    const t = tones(i % 3 ? [] : [(i * 2654435761) & 0xffffff, (i * 40503) & 0xffffff], 'artist ' + i);
    for (const g of [t.ground, t.groundEnd]) assert.ok(contrast(0xffffff, int(g)) >= 4.5, t.ground);
    assert.ok(contrast(int(t.accent), int(t.ground)) >= 4.5, JSON.stringify(t));
    // The muted text (78 % white) on the lighter end of the ground.
    const r = int(t.ground) >> 16 & 255, g = int(t.ground) >> 8 & 255, b = int(t.ground) & 255;
    const mute = (v) => Math.round(v + (245 - v) * 0.78);
    assert.ok(contrast((mute(r) << 16) | (mute(g) << 8) | mute(b), int(t.ground)) >= 4.5);
  }
});

test("a picture's main colours, most present first", () => {
  const px = [];
  for (let i = 0; i < 300; i++) px.push(200, 30, 40, 255);
  for (let i = 0; i < 100; i++) px.push(20, 60, 200, 255);
  for (let i = 0; i < 50; i++) px.push(0, 0, 0, 0);
  const d = dominant(new Uint8ClampedArray(px));
  assert.deepEqual(d.map(hex), ['#C81E28', '#143CC8']);
});

const listening = {
  year: 2026, listening: true, what: 'The last 12 months of your plays on Last.fm', from: 'From your listening on Last.fm', periodLine: 'Last.fm · last 12 months',
  source: { name: 'Last.fm', mark: 'L', color: '#c4140b' }, plays: 8214, songs: 1906, artists: 538, days: 365, age: 31, bornIn: 1995,
  topArtists: ['A', 'B', 'C', 'D', 'E'].map((n, i) => ({ name: 'Band ' + n, count: 400 - i * 50, unit: 'plays' })),
  topSongs: [{ title: 'Hit', artist: 'Band A', plays: 64 }],
  decades: [{ decade: 2010, percent: 38 }, { decade: 2000, percent: 30 }], discoveries: ['New One'],
};
const library = {
  ...listening, listening: false, plays: 0, hours: 40, topSongs: [], discoveries: [],
  topArtists: listening.topArtists.map((a) => ({ name: a.name, count: 10, unit: 'songs' })),
  newest: { title: 'Fresh', artist: 'Band A' }, oldest: { title: 'Old', artist: 'Band Z', year: 1961 },
};

test('which cards: the ones whose figures are there', () => {
  assert.deepEqual(plan(listening), ['rewind', 'needle', 'heavy', 'songs', 'counter', 'grooves', 'speed', 'sides', 'label']);
  assert.deepEqual(plan(library), ['rewind', 'needle', 'heavy', 'present', 'counter', 'grooves', 'speed', 'sides', 'label']);
  assert.deepEqual(plan({ ...listening, age: null, decades: [] }), ['rewind', 'needle', 'heavy', 'songs', 'counter', 'sides', 'label']);
  // A listening Hopback without songs (TIDAL's artists alone): its artists, in order.
  assert.ok(plan({ ...listening, topSongs: [] }).includes('artists'));
  // Two artists: no guess; one: still its side A (HopbackDeck.cards); none: the cover, the counter and the label.
  assert.ok(!plan({ ...listening, topArtists: listening.topArtists.slice(0, 2) }).includes('needle'));
  assert.ok(plan({ ...listening, topArtists: listening.topArtists.slice(0, 1) }).includes('sides'));
  // No musical age but decades: the speed card stays, telling the top decade.
  assert.ok(plan({ ...listening, age: null }).includes('speed'));
  assert.deepEqual(plan({ ...listening, topArtists: [], topSongs: [], decades: [], age: null }), ['rewind', 'counter', 'label']);
});

test('the cards: one section each, values escaped, a library never says plays', () => {
  const evil = { ...listening, topArtists: [{ name: '<img src=x onerror=alert(1)>', count: 3, unit: 'plays' }, ...listening.topArtists.slice(1)] };
  const out = cards(evil);
  assert.equal(out.length, plan(evil).length);
  const html = out.map((c) => c.html).join('');
  assert.ok(!html.includes('<img src=x'));
  assert.ok(html.includes(esc('<img src=x onerror=alert(1)>')));
  const lib = cards(library).map((c) => c.html).join('');
  assert.ok(lib.includes(EN.present_t));
  // No count of plays anywhere (a number or a label of plays), though the words may say "not by plays".
  assert.ok(!/(\d|>)\s*plays?\b/i.test(lib.replace(/data-[a-z]+="[^"]*"/g, '')), 'a library Hopback has no plays');
  assert.ok(/(\d|>)\s*plays?\b/i.test(cards(listening).map((c) => c.html).join('')));
  assert.ok(lib.includes('Fresh') && lib.includes('oldest · 1961'));
  // The share of the No. 1 is said only when it is known and not more than half.
  const heavy = (m) => cards(m).find((c) => c.kind === 'heavy').html;
  assert.ok(heavy({ ...listening, share: 0.05 }).includes('1 in every 20'));
  assert.ok(!heavy({ ...listening, share: 0 }).includes('in every'));
  assert.ok(heavy({ ...listening, share: 0 }).includes('more than anyone else'));
  // A ranking without counts: No. 1.
  const ranked = { ...listening, topArtists: listening.topArtists.map((a) => ({ name: a.name, count: 0 })) };
  assert.ok(heavy(ranked).includes(EN.heavy_no1));
  // Another language's words, with plurals and numbers its own way.
  const it = cards(library, { ...EN, present_t: 'Artisti più presenti', units: { ...EN.units, songs: ['brano', 'brani'] } }, (n) => n.toLocaleString('it')).map((c) => c.html).join('');
  assert.ok(it.includes('Artisti più presenti') && it.includes('brani'));
  // The counter's wheels keep the language's thousands separator.
  const counter = (num) => cards(listening, EN, num).find((c) => c.kind === 'counter').html;
  assert.ok(counter((n) => n.toLocaleString('it')).includes('<span class="hb-sep" aria-hidden="true">.</span>'));
  assert.ok(counter((n) => n.toLocaleString('en')).includes('<span class="hb-sep" aria-hidden="true">,</span>'));
});

test("the label's lines", () => {
  assert.deepEqual(labelLines(listening, EN), ['8,214 plays · 1,906 songs · 538 artists', 'Musical age 31 · mostly the 2010s']);
  assert.deepEqual(labelLines({ ...listening, minutes: 30000, age: null, decades: [] }, EN), ['30,000 minutes · 8,214 plays · 538 artists']);
});

test('the site: a year of an export as the story, with the artists new that year', () => {
  const l = new Listening(true, (d) => [d.getUTCFullYear(), d.getUTCHours(), d.getUTCMonth(), d.getUTCDate(), d.getUTCMinutes()]);
  const at = (y, m, d) => new Date(Date.UTC(y, m, d, 12));
  for (let i = 0; i < 5; i++) l.at('Old song', 'Band Old', 200000, at(2025, 3, 1 + i));
  for (let i = 0; i < 8; i++) l.at('Old song', 'Band Old', 200000, at(2026, 3, 1 + i));
  for (let i = 0; i < 6; i++) l.at('New song', 'Band New', 200000, at(2026, 4, 1 + i));
  for (let i = 0; i < 3; i++) l.at('Other', 'band new two', 200000, at(2026, 5, 1 + i));
  const s = l.summary(2026);
  assert.deepEqual(s.discoveries, ['Band New', 'band new two']);
  assert.deepEqual(l.summary(2025).discoveries, []);
  assert.deepEqual(l.summary(null).discoveries, []);
  const words = { what_year: 'Your {year} on {source}', what_all: 'All your years on {source}', from: 'From your {source} data', period_year: '{source} · {year}', period_all: '{source} · all time' };
  const m = fromSummary(s, 'Spotify', 'spotify', words);
  assert.equal(m.what, 'Your 2026 on Spotify');
  assert.equal(m.minutes, Math.round(17 * 200000 / 60000));
  assert.equal(m.topArtists[0].unit, 'minutes');
  assert.equal(m.topArtists[0].name, 'Band Old');
  assert.deepEqual(m.discoveries, ['Band New', 'band new two']);
  // No decades, no age: no grooves, no record speed.
  const kinds = plan(m);
  assert.ok(!kinds.includes('grooves') && !kinds.includes('speed') && kinds.includes('sides') && kinds.includes('counter'));
  const all = fromSummary(l.summary(null), 'Spotify', 'spotify', words);
  assert.equal(all.year, null);
  assert.equal(all.what, 'All your years on Spotify');
  // YouTube's history has no durations: plays.
  const yt = new Listening(false);
  yt.at('Song', 'Band', null, at(2026, 1, 1));
  assert.equal(fromSummary(yt.summary(2026), 'YouTube Music', 'youtube', words).topArtists[0].unit, 'plays');
});

test("the wordmark: the site's SVG outlines, split into the letters that hop", async () => {
  const { readFileSync } = await import('node:fs');
  const { WORDMARK } = await import('./hopback-wordmark.js');
  const subs = (d) => d.match(/M[^M]*/g).sort();
  for (const [kind, file] of [['l', 'hopback-wordmark.svg'], ['d', 'hopback-wordmark-reversed.svg']]) {
    const d = readFileSync(new URL('../' + file, import.meta.url), 'utf8').match(/ d="([^"]+)"/)[1];
    const p = WORDMARK[kind];
    assert.deepEqual(subs(p.h + p.o + p.p + p.back), subs(d), file);
  }
});

// From the JVM (jshell): Collections.shuffle([0, 1, 2], new Random(id.hashCode())), the No. 1 moved to the end when first.
const REF = { lx3k9q2: [2, 1, 0], m0abcdef: [2, 0, 1], 'spotify-2026': [1, 0, 2] };

test("the needle's order is HopbackDeck.needlePicks', the No. 1 never first", () => {
  // Java's String.hashCode.
  assert.equal(javaHash('abc'), 96354);
  assert.equal(javaHash('hopback-2026'), -601114625);
  // The Kotlin reference (java.util.Random(id.hashCode().toLong()), Collections.shuffle, No. 1 moved to the end).
  assert.deepEqual(needleOrder('lx3k9q2', 3), REF['lx3k9q2']);
  assert.deepEqual(needleOrder('m0abcdef', 3), REF['m0abcdef']);
  assert.deepEqual(needleOrder('spotify-2026', 3), REF['spotify-2026']);
  for (let i = 0; i < 200; i++) {
    const o = needleOrder('id' + i, 3);
    assert.notEqual(o[0], 0);
    assert.deepEqual([...o].sort(), [0, 1, 2]);
    assert.deepEqual(needleOrder('id' + i, 3), o);
  }
  assert.deepEqual(needleOrder('x', 1), [0]);
  // The server's order wins.
  const html = cards({ ...listening, needle: [2, 0, 1] }).find((c) => c.kind === 'needle').html;
  const names = [...html.matchAll(/<b>([^<]+)<\/b><\/button>/g)].map((x) => x[1]);
  assert.deepEqual(names, [2, 0, 1].map((k) => esc(listening.topArtists[k].name)));
});

test('side B and the speed card as the deck tells them', () => {
  const kind = (m, k) => cards(m).find((c) => c.kind === k).html;
  // A listening Hopback without discoveries: the oldest song played on side B.
  const old = { ...listening, discoveries: [], oldest: { title: 'Very Old', artist: 'Band Q', year: 1958 } };
  const b = kind(old, 'sides');
  assert.ok(b.includes(EN.side_b_played) && b.includes('Very Old · Band Q') && b.includes('oldest · 1958'));
  assert.ok(!b.includes(EN.newest));
  // Nothing to tell: side A alone.
  assert.ok(!kind({ ...old, oldest: null }, 'sides').includes('hb-b2'));
  // A library: its latest addition and its oldest song.
  const lib = kind(library, 'sides');
  assert.ok(lib.includes('Fresh · Band A') && lib.includes('Old · Band Z') && lib.includes(EN.side_b_lib));
  // No age: the top decade.
  const sp = kind({ ...listening, age: null }, 'speed');
  assert.ok(sp.includes('hb-dec') && sp.includes(EN.speed_no_age) && !sp.includes('hb-on'));
  assert.ok(sp.includes(listening.decades[0].decade + 's'));
});
