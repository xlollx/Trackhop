// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { needleOrder, javaHash, rpm, SPEEDS, namePalette, tones, hex, contrast, dominant, plan, cards, heading, labelLines, fromSummary, EN, esc, cleanSong, cleanArtist, tidy, trackLines, armPose, NEEDLE, TURN, SITE, countdown, look, INKS, inkColour, decadeBar, decadeColour, decadeInk, decadeShort, DECADE_RAMP, DECADE_OTHER, VIDEO, VIDEO_TYPES, videoFrames, videoAngle, videoAt, videoType, recordable, videoName,
  TAPES, TAPE_MIN, offersTape, tapeChoice, shownTape, tapeSongs, tapeText, reelAngles, REEL_TURNS, REEL_SPOKES, handwritten, fitSong, fitText } from './hopback-cards.js';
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
  assert.ok(lib.includes('Fresh') && lib.includes('released in 1961'));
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

test('every card says where it is from: trackhop.org/hopback once, by the wordmark (the label prints it on its record)', () => {
  assert.equal(SITE, 'trackhop.org/hopback');
  for (const m of [listening, library, { ...listening, topSongs: [] }]) {
    for (const c of cards(m)) {
      const times = c.html.split(SITE).length - 1;
      if (c.kind === 'label') { assert.equal(times, 0, 'the label draws it on its canvas'); continue; }
      assert.equal(times, 1, c.kind);
      // By the small wordmark in the foot; on the cover (whose foot is "tap"), under the big one.
      if (c.kind === 'rewind') assert.match(c.html, /class="hb-wm hb-wmbig"[\s\S]*?<\/h2><p class="hb-site-big"><span class="hb-site">trackhop\.org\/hopback</);
      else assert.match(c.html, /<div class="hb-ft"><span class="hb-brand"><span class="hb-wm [^"]*"[\s\S]*?<\/span><span class="hb-site">trackhop\.org\/hopback<\/span><\/span><span class="hb-pg">\d+ \/ \d+<\/span><\/div>/);
    }
  }
});

test('the lists count down: the No. 5 first, the No. 1 last after a longer pause', () => {
  assert.deepEqual(countdown(5), [3250, 2250, 1600, 950, 300]);
  assert.deepEqual(countdown(1), [300]);
  const five = { ...listening, topSongs: ['V', 'W', 'X', 'Y', 'Z'].map((t, i) => ({ title: 'Song ' + t, artist: 'Band ' + t, plays: 60 - i * 9 })) };
  for (const [m, kind] of [[five, 'songs'], [{ ...listening, topSongs: [] }, 'artists'], [library, 'present']]) {
    const html = cards(m).find((c) => c.kind === kind).html;
    const d = [...html.matchAll(/<li class="hb-rv" style="--i:(\d+);--d:(\d+)ms">/g)].map((x) => [+x[1], +x[2]]);
    assert.equal(d.length, 5, kind);
    assert.deepEqual(d.map(([i]) => i), [0, 1, 2, 3, 4]);
    // From the last row up, each later than the one below it; the No. 1 last, after the longest wait.
    for (let k = 0; k < 4; k++) assert.ok(d[k][1] > d[k + 1][1], kind + ' ' + k);
    assert.ok(d[0][1] - d[1][1] > d[1][1] - d[2][1]);
  }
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
  // Under the title, its artist and when it came out; no label beside it.
  assert.ok(b.includes(EN.side_b_played) && b.includes('Very Old<small>Band Q · released in 1958</small>'));
  assert.ok(!b.includes(EN.added_last));
  // Nothing to tell: side A alone.
  assert.ok(!kind({ ...old, oldest: null }, 'sides').includes('hb-b2'));
  // A library: its latest addition and its oldest song.
  const lib = kind(library, 'sides');
  assert.ok(lib.includes('Fresh<small>Band A · added last</small>') && lib.includes('Old<small>Band Z · released in') && lib.includes(EN.side_b_lib));
  // Side A of a library says where the artists are, not how they were played.
  assert.ok(lib.includes(EN.side_a_lib) && !lib.includes(EN.side_a_sub));
  // The speed card says its speed in one sentence, no age bands.
  const at = (age) => kind({ ...listening, age }, 'speed');
  assert.ok(at(22).includes(EN.speed_78) && at(30).includes(EN.speed_45) && at(50).includes(EN.speed_33));
  assert.ok(!at(22).includes('up to 25'));
  // No age: the top decade.
  const sp = kind({ ...listening, age: null }, 'speed');
  assert.ok(sp.includes('hb-dec') && sp.includes(EN.speed_no_age) && !sp.includes('hb-on'));
  assert.ok(sp.includes(listening.decades[0].decade + 's'));
});

test('the counter tells only real counts: none from a ranking (songs and artists 0), titled plainly', () => {
  const ranking = { ...listening, plays: 0, minutes: 0, songs: 0, artists: 0 };
  assert.ok(!plan(ranking).includes('counter'));
  const out = cards(ranking);
  assert.equal(out.length, plan(ranking).length);
  assert.ok(out.every((c, i) => c.html.includes('Card ' + (i + 1) + ' of ' + out.length)));
  const counted = cards({ ...listening, plays: 0, minutes: 0 }).find((c) => c.kind === 'counter').html;
  assert.ok(counted.includes(EN.counter_t) && counted.includes(EN.counter_sub) && !/contagiri|odometer/i.test(EN.counter_t + EN.counter_sub));
  const lib = cards(library).find((c) => c.kind === 'counter');
  if (lib) assert.ok(lib.html.includes(EN.counter_sub_lib));
});

test("video titles made plain (HopbackDeck.cleanSong's cases)", () => {
  assert.deepEqual(cleanSong('Band A - "Song" (Official Video)', 'Band A'), ['Song', 'Band A']);
  assert.deepEqual(cleanSong('Song [Official Audio]', 'Band A - Topic'), ['Song', 'Band A']);
  assert.deepEqual(cleanSong('Song (Lyric Video) (Official Music Video)', 'Band A'), ['Song', 'Band A']);
  assert.deepEqual(cleanSong('Band A - Song (Visualizer)', 'BandAVEVO', ['Band A']), ['Song', 'Band A']);
  assert.deepEqual(cleanSong('Band A - Song', 'Band A Music'), ['Song', 'Band A']);
  // A tag followed by a full stop, the title in quotes (as YouTube Music shows some uploads).
  assert.deepEqual(cleanSong('Band A - "Song" [Official Audio].', 'Band A'), ['Song', 'Band A']);
  // A dash that is part of the title stays; an artist whose name ends in "Music" stays whole.
  assert.deepEqual(cleanSong('Love - Live at Wembley', 'Queen'), ['Love - Live at Wembley', 'Queen']);
  assert.equal(cleanArtist('Massive Music'), 'Massive Music');
  assert.equal(cleanArtist('Band A Official', ['Band A']), 'Band A');
  // Nothing is left empty.
  assert.deepEqual(cleanSong('(Official Video)', 'X'), ['(Official Video)', 'X']);
  const m = tidy({ topArtists: [{ name: 'Band A' }], topSongs: [{ title: 'Band A - Hit (Official Video)', artist: 'Band A - Topic', plays: 3 }], oldest: { title: '"Old" [Audio]', artist: 'Band A', year: 1970 }, discoveries: ['Band AVEVO'] });
  assert.deepEqual([m.topSongs[0].title, m.topSongs[0].artist, m.oldest.title, m.discoveries[0]], ['Hit', 'Band A', 'Old', 'Band A']);
});

test("heavy rotation: the No. 1's own song, shown once the record stops; none when the ranking names none of theirs", () => {
  const heavy = (m) => cards(m).find((c) => c.kind === 'heavy').html;
  const own = { ...listening, topSongs: [{ title: 'Other Hit', artist: 'Someone Else', plays: 9 }, { title: 'Mine', artist: listening.topArtists[0].name, plays: 4 }] };
  assert.ok(heavy(own).includes('Mine') && heavy(own).includes(EN.heavy_song));
  const none = { ...listening, topArtists: listening.topArtists.map(({ song, ...a }) => a), topSongs: [{ title: 'Other Hit', artist: 'Someone Else', plays: 9 }] };
  assert.ok(heavy(own).includes('hb-mini hb-late'));
  // Another artist's song under the No. 1 would read as theirs: it has its own card ("Your top songs").
  assert.ok(!heavy(none).includes('Other Hit') && !heavy(none).includes('hb-mini'));
});

test('the arms land on their records, from inside their stages', () => {
  for (const [g, w, h] of [[NEEDLE, 304, 208], [TURN, 312, 300]]) {
    const target = [g.c[0] + Math.cos(g.at) * g.on * g.r, g.c[1] + Math.sin(g.at) * g.on * g.r];
    const p = armPose(g.pivot, target);
    assert.ok(Math.hypot(p.stylus[0] - target[0], p.stylus[1] - target[1]) < 1e-6);
    // On the record, on its outer grooves (not the label, not off the edge).
    const d = Math.hypot(p.stylus[0] - g.c[0], p.stylus[1] - g.c[1]);
    assert.ok(d > g.r * 0.6 && d < g.r, String(d));
    for (const [x, y] of [p.pivot, p.bend, p.stylus]) assert.ok(x >= 0 && x <= w && y >= 0 && y <= h, x + ',' + y);
    // Lifted (-22°) the stylus is off the record, to its right.
    const up = armPose(g.pivot, target, -22);
    assert.ok(Math.hypot(up.stylus[0] - g.c[0], up.stylus[1] - g.c[1]) > g.r && up.stylus[0] > p.stylus[0]);
  }
});

test("the label's tracklist stays inside the label, smaller then cut when long", () => {
  const measure = (t, size) => t.length * size * 0.55;
  const lr = 110;
  const long = ['A very very long artist name that goes on and on', 'Short', 'Another quite long name of a band', 'X', 'The Last One With A Long Name'];
  const lines = trackLines(long, lr, measure);
  assert.equal(lines.length, 5);
  for (const l of lines) {
    const far = (l.y + lr * 0.02) / lr, room = 2 * Math.sqrt(0.74 * 0.74 - far * far) * lr;
    assert.ok(measure(l.text, l.size) <= room + 1e-9, l.text);
    assert.ok(l.size >= lr * 0.068 - 1e-9 && l.size <= lr * 0.088 + 1e-9);
    // Above the rim's print (from 0.8 of the radius), below the hole.
    assert.ok(l.y > lr * 0.1 && l.y + l.size * 0.25 < lr * 0.8);
  }
  assert.ok(lines[0].text.endsWith('…') && lines[1].text === '2 Short');
});

test("the label's look: light and crimson unless kept otherwise, the app's colours", () => {
  assert.deepEqual(look(), { dark: false, ink: 'crimson' });
  assert.deepEqual(look({ dark: true, ink: 'teal' }), { dark: true, ink: 'teal' });
  assert.deepEqual(look({ dark: 'yes', ink: 'gold' }), { dark: false, ink: 'crimson' });
  assert.equal(INKS.length, 6);
  assert.equal(inkColour('crimson'), '#A3263F');
  // Each keeps the cream print readable (4.5:1).
  for (const [, c] of INKS) assert.ok(contrast(int(c), 0xF6E3E7) >= 4.5, c);
});

test('tidy is idempotent, and a channel name reaches the label plain', () => {
  const raw = { ...listening, topArtists: [{ name: 'Band A - Topic', count: 0 }, { name: 'Band AVEVO', count: 0 }, ...listening.topArtists.slice(1)], topSongs: [{ title: 'Band A - Hit (Official Video)', artist: 'Band A Music', plays: 2 }] };
  const once = tidy(raw);
  assert.deepEqual(tidy(once), once);
  assert.equal(once.topArtists[0].name, 'Band A');
  assert.equal(once.topArtists[1].name, 'Band A');
  const names = trackLines(once.topArtists.map((a) => a.name), 110, (t, size) => t.length * size * 0.5).map((l) => l.text);
  assert.equal(names[0], '1 Band A');
  assert.deepEqual([once.topSongs[0].title, once.topSongs[0].artist], ['Hit', 'Band A']);
});

test('your decades: a block per decade in the order of time, the small ones together at the left (HopbackDeck.decadeBar)', () => {
  const d = (decade, percent) => ({ decade, percent });
  const yt = decadeBar([d(2020, 43), d(2010, 39), d(2000, 17), d(1990, 1)]);
  assert.deepEqual(yt.map((b) => [b.decade, b.percent, b.rank]), [[0, 1, -1], [2000, 17, 2], [2010, 39, 1], [2020, 43, 0]]);
  assert.ok(yt[0].other);
  assert.deepEqual(decadeBar([d(2020, 56), d(2010, 44)]).map((b) => b.decade), [2010, 2020]);
  assert.deepEqual(decadeBar([d(1990, 100)]).map((b) => [b.decade, b.rank]), [[1990, 0]]);
  // 101 in all: no others block.
  assert.equal(decadeBar([d(2000, 34), d(1990, 34), d(1980, 33)]).length, 3);
  // The top decade keeps the gold where it is in time, even unsorted.
  assert.deepEqual(decadeBar([d(2000, 20), d(1990, 50), d(2010, 30)]).map((b) => [b.decade, b.rank]), [[1990, 0], [2000, 2], [2010, 1]]);
  assert.deepEqual(decadeBar([d(1960, 2)]).map((b) => [b.decade, b.percent]), [[0, 98], [1960, 2]]);
  assert.deepEqual(decadeBar([]), []);
  assert.deepEqual([1910, 1920, 1990, 2000, 2010].map(decadeShort), [1910, 20, 90, 2000, 2010]);
});

test('your decades: every figure reads on its block at 4.5:1, the top one gold', () => {
  for (const c of [...DECADE_RAMP, DECADE_OTHER]) assert.ok(contrast(parseInt(c.slice(1), 16), parseInt(decadeInk(c).slice(1), 16)) >= 4.5, c);
  assert.equal(decadeColour({ rank: 0 }), '#E9C27A');
  assert.equal(decadeColour({ rank: -1 }), DECADE_OTHER);
  assert.equal(decadeInk('#E9C27A'), '#17150F');
  assert.equal(decadeInk(DECADE_OTHER), '#F5F2EC');
});

test('your decades: the card says the top share, its decade, and one plain sentence', () => {
  const base = { year: 2026, listening: true, topArtists: [{ name: 'A' }], decades: [{ decade: 2020, percent: 43 }, { decade: 2010, percent: 39 }, { decade: 2000, percent: 17 }, { decade: 1990, percent: 1 }] };
  const html = cards(base, EN).find((c) => c.kind === 'grooves').html;
  assert.ok(html.includes('>43%<') && html.includes('2020s'));
  assert.ok(html.includes('this decade'));
  assert.ok(html.includes('others 1%'));
  // The figure only on a block wide enough: not on the 1 % one.
  assert.equal((html.match(/<span class="hb-dblk[^>]*><b>/g) || []).length, 3);
  const old = cards({ ...base, decades: [{ decade: 1990, percent: 56 }, { decade: 2000, percent: 44 }] }, EN).find((c) => c.kind === 'grooves').html;
  assert.ok(old.includes('from the 90s.'), old);
  assert.ok(!old.includes('others'));
  const lib = cards({ ...base, listening: false }, EN).find((c) => c.kind === 'grooves').html;
  assert.ok(lib.includes('Your playlists are mostly') && lib.includes('songs in your playlists'));
});

test('the label video: whole turns over 6 s at 30 fps, so the last frame runs into the first', () => {
  assert.equal(videoFrames(), 180);
  assert.equal(VIDEO.width, 1080); assert.equal(VIDEO.height, 1920);
  assert.equal(videoAngle(0), 0);
  assert.equal(videoAngle(videoFrames()), videoAngle(0));
  const step = 360 * VIDEO.turns / videoFrames();
  for (let i = 1; i < videoFrames(); i++) assert.ok(Math.abs(videoAngle(i) - videoAngle(i - 1) - step) < 1e-9);
  assert.ok(Math.abs(videoAngle(videoFrames() - 1) + step - 360 * VIDEO.turns) < 1e-9);
  assert.equal(videoAt(30), 1000);
  assert.equal(videoAt(videoFrames()), 6000);
});

test('the label video: MP4 where the browser records it, else WebM, else no button', () => {
  // Safari, recent Chrome: H.264 in MP4.
  assert.deepEqual(videoType((t) => t.startsWith('video/mp4')), { mime: 'video/mp4;codecs=avc1.42E01E', type: 'video/mp4', ext: 'mp4' });
  // Only the plain MP4.
  assert.deepEqual(videoType((t) => t === 'video/mp4'), { mime: 'video/mp4', type: 'video/mp4', ext: 'mp4' });
  // Firefox, Chromium: WebM.
  assert.deepEqual(videoType((t) => t.startsWith('video/webm')), { mime: 'video/webm;codecs=vp9', type: 'video/webm', ext: 'webm' });
  assert.equal(videoType(() => false), null);
  // A check that throws is a no.
  assert.equal(videoType(() => { throw new Error('x'); }), null);
  assert.equal(VIDEO_TYPES[VIDEO_TYPES.length - 1], 'video/webm');
  // No MediaRecorder, or a canvas that cannot be captured: no video.
  const Canvas = function () {}; Canvas.prototype.captureStream = function () {};
  const Rec = { isTypeSupported: (t) => t === 'video/webm' };
  assert.equal(recordable({}), null);
  assert.equal(recordable({ MediaRecorder: Rec }), null);
  assert.equal(recordable({ MediaRecorder: Rec, HTMLCanvasElement: function () {} }), null);
  assert.deepEqual(recordable({ MediaRecorder: Rec, HTMLCanvasElement: Canvas }), { mime: 'video/webm', type: 'video/webm', ext: 'webm' });
  assert.equal(recordable({ MediaRecorder: { isTypeSupported: () => false }, HTMLCanvasElement: Canvas }), null);
});

test('all time: said where the year goes, on the cover and the label; a year stays as it was', () => {
  const all = cards({ ...listening, span: 'All time' });
  for (const kind of ['rewind', 'label']) assert.equal(all.find((c) => c.kind === kind).title, 'All time');
  const cover = all.find((c) => c.kind === 'rewind').html;
  assert.ok(cover.includes('<p class="hb-rw"><span>All time</span></p>') && !cover.includes('2026') && !cover.includes(EN.subtitle));
  assert.equal(heading(listening, EN), EN.subtitle + ' · 2026');
  assert.equal(cards(listening).find((c) => c.kind === 'label').title, EN.subtitle + ' · 2026');
  // The site's "all years" has no wording of its own.
  assert.equal(heading({ ...listening, year: null }, EN), EN.subtitle);
});

test('the label video is named as the pictures', () => {
  assert.equal(videoName(EN, 2026, 'mp4'), 'hopback-2026-label.mp4');
  assert.equal(videoName(EN, null, 'webm'), 'hopback-hopback-label.webm');
  assert.equal(videoName(EN, 2026, 'mp4', true), 'hopback-2026-tape.mp4');
  assert.equal(videoName({ video_file: 'x-{year}.{ext}' }, 2026, 'mp4', true), 'x-2026.mp4');
});

test('the cassette: offered with three top songs or more, the record unless chosen, the clear cassette first', () => {
  const songs = (n) => ({ topSongs: Array.from({ length: n }, (_, i) => ({ title: 'S' + i, artist: 'A' + i })) });
  assert.equal(TAPE_MIN, 3);
  assert.deepEqual([0, 2, 3, 5, 9].map((n) => offersTape(songs(n))), [false, false, true, true, true]);
  assert.equal(offersTape({}), false);
  assert.deepEqual(TAPES, ['cassette', 'case', 'player']);
  assert.deepEqual(tapeChoice(), { songs: false, tape: 'cassette' });
  assert.deepEqual(tapeChoice({ songs: true, tape: 'player' }), { songs: true, tape: 'player' });
  assert.deepEqual(tapeChoice({ songs: 'yes', tape: 'reel' }), { songs: false, tape: 'cassette' });
  // Shown only when chosen and offered: with two songs the record stays, whatever was kept.
  assert.equal(shownTape(songs(5), { songs: true, tape: 'case' }), 'case');
  assert.equal(shownTape(songs(2), { songs: true, tape: 'case' }), null);
  assert.equal(shownTape(songs(5), { songs: false, tape: 'case' }), null);
  assert.equal(tapeSongs(songs(9)).length, 5);
  assert.equal(tapeText({ topSongs: [{ title: 'Hit', artist: 'Band' }, { title: 'Two', artist: '' }] }), '1 Hit – Band, 2 Two');
});

test("the video's reels: whole spokes at the loop, so its last frame runs into its first", () => {
  const n = videoFrames(), step = 360 / REEL_SPOKES;
  assert.deepEqual(REEL_TURNS.map((t) => 360 * t), [480, 720]);
  assert.deepEqual(reelAngles(0), [0, 0]);
  // Over the video each reel turns a whole number of spokes: the frame after the last looks like the first.
  for (const t of REEL_TURNS) assert.ok(Math.abs(((360 * t) / step) - Math.round((360 * t) / step)) < 1e-9);
  assert.deepEqual(reelAngles(n), reelAngles(0));
  // Clockwise and steady: each frame a little further, the right reel faster (it holds less tape).
  for (let i = 1; i < n; i++) {
    const [l0, r0] = reelAngles(i - 1), [l, r] = reelAngles(i);
    assert.ok(Math.abs(l - l0 - 480 / n) < 1e-9 && Math.abs(r - r0 - 720 / n) < 1e-9);
  }
  // The last step, into the loop, is a frame's step too: one step past the last frame is the first, a spoke on.
  const [lz, rz] = reelAngles(n - 1);
  for (const v of [lz + 480 / n, rz + 720 / n]) assert.ok(Math.abs(v / step - Math.round(v / step)) < 1e-9, String(v));
});

test('the hand: Caveat writes Latin, its accents and Cyrillic; a line with anything else is in Outfit', () => {
  for (const t of ['Master of Puppets – Metallica', 'Straße', 'Łódź', 'Güzel Şarkı', 'Кино — Группа крови', 'Café…', 'Ångström']) assert.ok(handwritten(t), t);
  for (const t of ['夜に駆ける', 'あ', '한국', 'Ωmega', 'Song 中', 'Ελλάδα']) assert.equal(handwritten(t), false, t);
  // A letter and its accent apart are one character once composed.
  assert.ok(handwritten('Cafe\u0301'));
});

test("a song's line on a cassette: smaller first, then the artist cut, then the title, never wider than its room", () => {
  const width = (t, a, size) => (t.length + (a ? a.length + 1 : 0)) * size;
  // Fits at full size.
  assert.deepEqual(fitSong('Hit', 'Band', 100, 10, 8, width), { title: 'Hit', artist: 'Band', size: 10 });
  // Made smaller, not cut: 9 characters at 10 is 90.
  assert.deepEqual(fitSong('Hit', 'Bando', 80, 10, 8, width), { title: 'Hit', artist: 'Bando', size: 8.5 });
  // At the floor, the artist cut while three of its letters stay.
  const a = fitSong('Title', 'A long artist', 100, 10, 8, width);
  assert.equal(a.size, 8);
  assert.equal(a.title, 'Title');
  assert.ok(a.artist.endsWith('…') && a.artist.length >= 4);
  assert.ok(width(a.title, a.artist, a.size) <= 100);
  // No room for the artist: left out, the title cut.
  const t = fitSong('A very very long title indeed', 'Artist', 100, 10, 8, width);
  assert.equal(t.artist, '');
  assert.ok(t.title.endsWith('…') && width(t.title, '', t.size) <= 100);
  // The title alone fits: kept whole, without its artist.
  assert.deepEqual(fitSong('Thirteen char', 'Artist name', 104, 8, 8, width), { title: 'Thirteen char', artist: '', size: 8 });
  // Long words and every length: never over its room.
  for (let n = 1; n < 80; n += 7) {
    const f = fitSong('x'.repeat(n), 'y'.repeat(n), 120, 12, 9, width);
    assert.ok(width(f.title, f.artist, f.size) <= 120, String(n));
  }
  const one = fitText('Seitenüberschrift', 60, 10, 6, (x, size) => x.length * size);
  assert.ok(one.text.length * one.size <= 60 && one.size === 6 && one.text.endsWith('…'));
});

test("the cassette's words: English by default, every one of them", () => {
  for (const k of ['pick_label', 'pick_artists', 'pick_songs', 'tape_styles', 'tape_cassette', 'tape_case', 'tape_player', 'tape_type', 'tape_alt']) assert.ok(EN[k], k);
  for (const k of TAPES) assert.ok(EN['tape_' + k], k);
});
