// Hopback's story cards: which cards a Hopback has, their colours and their markup. Shared by the site's /hopback
// (from a data export, in the browser) and by the page of Trackhop Desktop and Docker (from a Hopback kept there):
// the server keeps a copy of this file in server/src/main/resources/hopback/, the same bytes (a test checks it).
// Nothing here touches the page: hopback-story.js puts the cards on it. Every value put in the markup is escaped.
import { WORDMARK, WM_BOX } from './hopback-wordmark.js';

// ---------------------------------------------------------------- record speed (musical age)

/** The rule of "Record speed": 78 up to 25, 45 from 26 to 40, 33⅓ from 41. Ours, in one place. */
export const SPEEDS = [{ upTo: 25, rpm: '78' }, { upTo: 40, rpm: '45' }, { upTo: Infinity, rpm: '33⅓' }];
export const rpm = (age) => (age == null || !Number.isFinite(age) ? null : SPEEDS.find((s) => age <= s.upTo).rpm);

// ---------------------------------------------------------------- colour (the app's CoverArt and PosterPalette)

const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
export const hex = (c) => '#' + (c & 0xffffff).toString(16).padStart(6, '0').toUpperCase();
const rgb = (r, g, b) => (clamp(r, 0, 255) << 16) | (clamp(g, 0, 255) << 8) | clamp(b, 0, 255);

/** CoverArt.hsl: hue in degrees, saturation and lightness 0..1. Channels are cut, not rounded, as there. */
export function hsl(h, s, l) {
  const hh = ((h % 360) + 360) % 360;
  const c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs((hh / 60) % 2 - 1)), m = l - c / 2;
  const [r, g, b] = [[c, x, 0], [x, c, 0], [0, c, x], [0, x, c], [x, 0, c], [c, 0, x]][Math.min(5, Math.floor(hh / 60))];
  return rgb(Math.trunc((r + m) * 255), Math.trunc((g + m) * 255), Math.trunc((b + m) * 255));
}
export function toHsl(c) {
  const r = (c >> 16 & 255) / 255, g = (c >> 8 & 255) / 255, b = (c & 255) / 255;
  const mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2;
  if (mx === mn) return [0, 0, l];
  const d = mx - mn, s = l > 0.5 ? d / (2 - mx - mn) : d / (mx + mn);
  const h = (mx === r ? (g - b) / d + (g < b ? 6 : 0) : mx === g ? (b - r) / d + 2 : (r - g) / d + 4) * 60;
  return [h, s, l];
}
export function luminance(c) {
  const ch = (v) => { const s = v / 255; return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4); };
  return 0.2126 * ch(c >> 16 & 255) + 0.7152 * ch(c >> 8 & 255) + 0.0722 * ch(c & 255);
}
export function contrast(a, b) {
  const x = luminance(a), y = luminance(b);
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}
const WHITE = 0xffffff;
function deepen(c, ratio = 4.6) {
  const [h, s, l0] = toHsl(c);
  let l = l0, out = c;
  while (contrast(WHITE, out) < ratio && l > 0.02) { l -= 0.02; out = hsl(h, s, l); }
  return out;
}
/** PosterPalette.standOut: [c] made lighter or darker, same hue, until it reaches [ratio] against [against]. */
export function standOut(c, against, ratio) {
  const [h, s, l0] = toHsl(c);
  const up = luminance(against) < 0.18;
  let l = l0, out = c;
  while (contrast(out, against) < ratio && (up ? l < 0.97 : l > 0.03)) { l += up ? 0.02 : -0.02; out = hsl(h, s, l); }
  return out;
}

// CoverArt.seed (64-bit FNV-1a of the name) and java.util.Random, so a name gets the app's colours.
const M64 = (1n << 64n) - 1n, M48 = (1n << 48n) - 1n;
export function seed(name) {
  let h = 0xcbf29ce484222325n;
  for (const ch of name.trim().toLowerCase()) for (let i = 0; i < ch.length; i++) { h ^= BigInt(ch.charCodeAt(i)); h = (h * 0x100000001b3n) & M64; }
  return h;
}
export function javaRandom(s) {
  let state = (s ^ 0x5deece66dn) & M48;
  const next = (bits) => { state = (state * 0x5deece66dn + 0xbn) & M48; return Number(state >> BigInt(48 - bits)); };
  return {
    nextInt(bound) {
      if ((bound & -bound) === bound) return Number((BigInt(bound) * BigInt(next(31))) >> 31n);
      let bits, val;
      do { bits = next(31); val = bits % bound; } while (bits - val + (bound - 1) > 0x7fffffff);
      return val;
    },
  };
}
/** Java's String.hashCode, as a signed 32-bit number. */
export function javaHash(str) {
  let h = 0;
  for (let i = 0; i < str.length; i++) h = (Math.imul(h, 31) + str.charCodeAt(i)) | 0;
  return h;
}

/**
 * HopbackDeck.needlePicks: the first three top artists (their indexes), shuffled by java.util.Random seeded with the
 * Hopback's id (Collections.shuffle), the No. 1 moved to the end when it comes first.
 */
export function needleOrder(id, count) {
  const top = [...Array(Math.min(3, count)).keys()];
  if (top.length < 2) return top;
  const r = javaRandom(BigInt(javaHash(String(id))));
  for (let i = top.length; i > 1; i--) { const j = r.nextInt(i); [top[i - 1], top[j]] = [top[j], top[i - 1]]; }
  return top[0] === 0 ? [...top.slice(1), 0] : top;
}

/** CoverArt.namePalette: five colours from a name alone (when there is no cover to read). */
export function namePalette(name) {
  const rnd = javaRandom(seed(name));
  const h = rnd.nextInt(360), spread = 25 + rnd.nextInt(30);
  return [deepen(hsl(h, 0.62, 0.34)), hsl(h + spread, 0.70, 0.50), hsl(h - spread, 0.66, 0.44), hsl(h + 180 + rnd.nextInt(40) - 20, 0.75, 0.58), hsl(h, 0.55, 0.14)];
}

/**
 * PosterPalette.tones, Classic: a dark ground in the hue of the cover's main colour (saturation at most 42 %,
 * lightness 17 % down to 7 %), white ink, and the cover's most colourful colour pushed to 4.5:1 against the
 * ground. [colours] are a cover's main colours, most present first; none: the colours of [name].
 */
export function tones(colours, name) {
  const cs = colours && colours.length ? colours : (() => { const p = namePalette(name || ''); return [p[0], p[3]]; })();
  const base = toHsl(cs[0]);
  const score = (c) => { const [, s, l] = toHsl(c); return s * (1 - Math.abs(l - 0.55)); };
  const hv = toHsl(cs.reduce((a, c) => (score(c) > score(a) ? c : a), cs[0]));
  const vivid = hv[1] < 0.15 ? hsl(40, 0.3, 0.86) : hsl(hv[0], Math.max(hv[1], 0.5), clamp(hv[2], 0.45, 0.65));
  const ground = hsl(base[0], Math.min(base[1], 0.42), 0.17);
  return { ground: hex(ground), groundEnd: hex(hsl(base[0], Math.min(base[1], 0.38), 0.07)), ink: hex(WHITE), accent: hex(standOut(vivid, ground, 4.5)) };
}

/** CoverArt.dominant: the main colours of a picture's pixels (RGBA bytes, as getImageData gives), most present first. */
export function dominant(px, k = 5) {
  const weight = new Float64Array(4096), sr = new Float64Array(4096), sg = new Float64Array(4096), sb = new Float64Array(4096), n = new Uint32Array(4096);
  for (let i = 0; i + 3 < px.length; i += 4) {
    if (px[i + 3] < 128) continue;
    const r = px[i], g = px[i + 1], b = px[i + 2], box = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
    weight[box] += 0.35 + toHsl(rgb(r, g, b))[1];
    sr[box] += r; sg[box] += g; sb[box] += b; n[box]++;
  }
  const boxes = [];
  for (let i = 0; i < 4096; i++) if (n[i]) boxes.push(i);
  boxes.sort((a, b) => weight[b] - weight[a]);
  const out = [];
  for (const box of boxes) {
    const c = rgb(Math.trunc(sr[box] / n[box]), Math.trunc(sg[box] / n[box]), Math.trunc(sb[box] / n[box]));
    // Colours close to one already kept are the same colour.
    if (out.some((o) => Math.abs((o >> 16 & 255) - (c >> 16 & 255)) + Math.abs((o >> 8 & 255) - (c >> 8 & 255)) + Math.abs((o & 255) - (c & 255)) < 48)) continue;
    out.push(c);
    if (out.length >= k) break;
  }
  return out;
}

// ---------------------------------------------------------------- texts

/**
 * The cards' words in English. A page passes its own language's in their place (the site from tools.yml);
 * a pair is one and many. {name} is filled in; <b>…</b> is the one markup a text may hold (values are escaped).
 */
export const EN = {
  subtitle: 'Year Rewind',
  lead: ['{what}, pressed onto one record. Tap through.', '{what}, pressed onto {n} records. Tap through, one side at a time.'],
  tap: 'Tap to drop the needle',
  needle_eb: 'Before the reveal',
  needle_t: 'Guess your No. 1',
  needle_sub: 'Who did you play most? Tap one of the three records below.',
  needle_sub_lib: 'Who has the most songs here? Tap one of the three records below.',
  needle_hint: 'Your top three, shuffled. Pick one.',
  needle_right: 'Right on the groove. <b>{name}</b>, {count}.',
  needle_wrong: 'Close, but no: <b>{name}</b> came first ({count}).',
  needle_right_rank: 'Right on the groove: <b>{name}</b>.',
  needle_wrong_rank: 'Close, but no: <b>{name}</b> came first.',
  heavy_eb: 'Heavy rotation · your No. 1',
  heavy_share: '<b>{count}</b>, about 1 in every {n} things you played.',
  heavy_share_min: '<b>{count}</b>: about one minute in every {n} you listened.',
  heavy_most: '<b>{count}</b>, more than anyone else.',
  heavy_rank: 'First on your {service} list.',
  heavy_no1: 'No. 1',
  heavy_song: 'Their song you played most',
  songs_t: 'Most played songs',
  songs_sub: 'The ones you played most often.',
  artists_t: 'Most played artists',
  artists_sub: 'The ones you went back to.',
  present_t: 'Most present artists',
  present_sub: 'Counted by songs in your playlists and liked songs, not by plays.',
  counter_t: 'How much music',
  counter_sub: 'The different songs and artists you played in this period.',
  counter_sub_lib: 'The different songs and artists in your playlists and liked songs.',
  c_plays: 'plays', c_songs: 'songs', c_artists: 'artists', c_minutes: 'minutes', c_hours: 'hours',
  c_minutes_small: 'of listening',
  c_hours_small: 'of music saved',
  day_plays: ['That is about <b>1 play a day</b>.', 'That is about <b>{n} plays a day</b>.'],
  day_minutes: ['That is about <b>1 minute a day</b>.', 'That is about <b>{n} minutes a day</b>.'],
  grooves_eb: 'When your music is from',
  grooves_t: 'Your decades',
  grooves_sub: 'How much of the music you played came out in each decade.',
  grooves_sub_lib: 'How many of the songs in your playlists came out in each decade.',
  grooves_other: 'others {p}',
  grooves_now: 'You mostly listen to music from this decade.',
  grooves_now_lib: 'Your playlists are mostly music from this decade.',
  grooves_mostly: 'You mostly listen to music from the {d}.',
  grooves_mostly_lib: 'Your playlists are mostly music from the {d}.',
  pct: '{n}%',
  decade: '{d}s',
  speed_eb: 'Your musical age, as a turntable says it',
  speed_t: 'Record speed',
  speed_age: 'Musical age {age}',
  speed_born: 'You listen like someone born in {year}.',
  speed_decade: '{p} of your songs come from it.',
  speed_no_age: 'Your services did not say when your songs came out, so no musical age this time.',
  speed_78: 'Young music: your record spins at full speed.',
  speed_45: 'The pace of singles: not too fast, not too slow.',
  speed_33: 'The pace of albums: it turns slowly and plays long.',
  side_a: 'Side A',
  side_a_sub: 'The ones you kept spinning.',
  side_a_lib: 'The ones most present in your playlists.',
  side_b: 'Side B',
  side_b_sub: 'New to you this time.',
  side_b_lib: 'The newest and the oldest.',
  side_b_played: 'The oldest release among the songs you played.',
  discovery: 'discovery',
  added_last: 'added last',
  released: 'released in {year}',
  label_records: 'TRACKHOP RECORDS',
  label_side: 'SIDE',
  label_rpm: 'RPM',
  label_age: 'Musical age {age}',
  label_decade: 'mostly the {d}s',
  label_dark: 'Dark background',
  label_light: 'Light background',
  label_ink: 'Label colour {i} of {n}',
  label_inks: 'Label colour',
  // The last card's top songs as a cassette, in place of the record (its own controls, not on the picture).
  pick_label: 'What the picture shows',
  pick_artists: 'Artists',
  pick_songs: 'Songs',
  tape_styles: 'Cassette style',
  tape_cassette: 'Cassette',
  tape_case: 'Case',
  tape_player: 'Player',
  tape_type: 'TYPE I',
  tape_alt: 'Your Hopback as a cassette: {text}',
  units: { plays: ['play', 'plays'], songs: ['song', 'songs'], minutes: ['minute', 'minutes'] },
  // The page around the cards.
  see_all: 'See all',
  story: 'Story',
  save: 'Save image',
  share: 'Share',
  save_story: 'Save 9:16',
  save_square: 'Save 1:1',
  prev: 'Previous card',
  next: 'Next card',
  pos: 'Card {i} of {n}',
  making: 'Making the image…',
  failed: 'This browser could not make this image. The label (the last card) can still be saved.',
  label_alt: 'Your Hopback as a record label: {text}',
  file: 'hopback-{year}-{card}.png',
  hold: 'Press and hold the picture to save it to your photos.',
  close: 'Close',
  download: 'Download',
  video: 'Video',
  video_making: 'Making the video…',
  cancel: 'Cancel',
  video_webm: 'Some apps only take MP4: on iPhone and in recent Chrome the video comes out as MP4.',
  video_failed: 'This browser could not make the video. The image can still be saved.',
  video_hold: 'Share sends the video to an app; Download keeps it.',
  video_file: 'hopback-{year}-label.{ext}',
  video_file_tape: 'hopback-{year}-tape.{ext}',
};

/** A text with its values: a pair picks by n; numbers are written by [num]; values never carry markup. */
export function say(text, values = {}, num = String) {
  if (Array.isArray(text)) text = values.n === 1 ? text[0] : text[1];
  return String(text).replace(/\{(\w+)\}/g, (m, k) => (values[k] == null ? m : typeof values[k] === 'number' ? num(values[k]) : String(values[k])));
}
export const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
/** [text] as markup: escaped, with its own <b>…</b> kept. */
function rich(text, values, num) {
  return esc(say(text, values, num)).replace(/&lt;b&gt;/g, '<b>').replace(/&lt;\/b&gt;/g, '</b>');
}
const initials = (name) => {
  const words = String(name || '?').replace(/^the\s+/i, '').split(/[\s\-_/&+.]+/).filter(Boolean);
  const pick = words.length > 1 ? words[0][0] + words[1][0] : (words[0] || '?').slice(0, 2);
  return pick.toLocaleUpperCase();
};

// ---------------------------------------------------------------- which cards

/**
 * The cards of a Hopback, in order, from what it has. [m] is the page's model (see README of hopback-story.js):
 * a card whose figures are missing is left out (no ages: no Record speed; no decades: no grooves).
 */
export function plan(m) {
  const a = m.topArtists || [];
  const out = ['rewind'];
  if (a.length >= 3) out.push('needle');
  if (a.length) out.push('heavy');
  // As HopbackDeck.cards: the songs played most; else the artists (most present in a library), when more than the No. 1.
  if ((m.topSongs || []).length) out.push('songs');
  else if (a.length >= 2) out.push(m.listening ? 'artists' : 'present');
  if (counters(m).length) out.push('counter');
  if ((m.decades || []).length) out.push('grooves');
  // No musical age: the speed card tells the top decade instead.
  if (rpm(m.age) || (m.decades || []).length) out.push('speed');
  if (a.length) out.push('sides');
  out.push('label');
  return out;
}

/** The counter's rows: value, unit word, small line; the first is the big one. */
function counters(m) {
  const rows = [];
  if (m.minutes > 0) rows.push({ v: m.minutes, k: 'c_minutes', s: 'c_minutes_small' });
  else if (m.plays > 0) rows.push({ v: m.plays, k: 'c_plays' });
  // The different songs and artists (a model gives them only when they are counts, never a ranking's length).
  if (m.songs > 0) rows.push({ v: m.songs, k: 'c_songs' });
  if (m.artists > 0) rows.push({ v: m.artists, k: 'c_artists' });
  if (!m.listening && m.hours > 0) rows.push({ v: m.hours, k: 'c_hours', s: 'c_hours_small' });
  return rows.slice(0, 3);
}

// ---------------------------------------------------------------- pieces

function wordmark(kind = 'd', cls = '') {
  const p = WORDMARK[kind];
  return '<span class="hb-wm ' + cls + '" aria-hidden="true"><svg viewBox="0 0 ' + WM_BOX.w + ' ' + WM_BOX.h + '" fill="currentColor" fill-rule="evenodd">' +
    '<g class="hb-wm-hop"><path class="hb-wm-h" d="' + p.h + '"/><path class="hb-wm-o" d="' + p.o + '"/><path class="hb-wm-p" d="' + p.p + '"/></g>' +
    '<path d="' + p.back + '"/></svg></span>';
}

/** A cover: the picture when there is one, over its initials on the name's own colours (shown if it does not load). */
function cover(url, name, cls = '') {
  const p = namePalette(name || '');
  return '<span class="hb-cv ' + cls + '" style="--ca:' + hex(p[1]) + ';--cb:' + hex(p[4]) + ';--cc:' + hex(p[3]) + '"><span class="hb-ini">' + esc(initials(name)) + '</span>' +
    (url ? '<img src="' + esc(url) + '" alt="" loading="lazy" decoding="async" referrerpolicy="no-referrer">' : '') + '</span>';
}
function disc(inner, cls = '', labelInset = '') {
  return '<span class="hb-disc ' + cls + '"><span class="hb-spin">' + (inner ? '<span class="hb-lbl"' + (labelInset ? ' style="inset:' + labelInset + '"' : '') + '>' + inner + '</span>' : '') + '</span><span class="hb-sheen"></span><span class="hb-hole"></span></span>';
}
function source(m) {
  const s = m.source || {};
  return s.name ? '<span class="hb-svc" style="background:' + esc(s.color || '#55525a') + '" aria-hidden="true">' + esc(s.mark || s.name.slice(0, 2).toLowerCase()) + '</span>' : '';
}
function eyebrow(m, text, withSource = true) {
  return '<p class="hb-eb">' + (withSource ? source(m) : '') + '<span>' + esc(text) + '</span></p>';
}
/** Where Hopback lives, by its wordmark on every card: a card shared on its own still says whose it is. */
export const SITE = 'trackhop.org/hopback';
/** The site alone, where [SITE] does not fit (a record's rim, a cassette's print). */
export const SITE_SHORT = 'trackhop.org';
const site = () => '<span class="hb-site">' + SITE + '</span>';
/** A card's foot: the small wordmark and the site (or [left], the site then shown by the big wordmark), "i / n" on the right. */
function foot(i, n, left = 'wm') {
  return '<div class="hb-ft">' + (left === 'wm' ? '<span class="hb-brand">' + wordmark('d') + site() + '</span>' : left) + '<span class="hb-pg">' + i + ' / ' + n + '</span></div>';
}
/**
 * The lists' countdown: the rows come from the last up to the No. 1, 650 ms apart, the No. 1 after a longer pause
 * (the app's ListRow.reveal). Milliseconds from the card's start, by row (0: the No. 1).
 */
export function countdown(rows) {
  return Array.from({ length: rows }, (_, k) => 300 + (rows - 1 - k) * 650 + (k === 0 && rows > 1 ? 350 : 0));
}
function countText(S, num, a) {
  return a.count > 0 && a.unit ? num(a.count) + ' ' + say(S.units[a.unit], { n: a.count }) : '';
}

/**
 * The app's ArmPose: a tone arm from [pivot] whose stylus (the end of its headshell) rests on [stylus] at [lift] 0;
 * [lift] degrees turn it about the pivot (negative: anticlockwise, off a record on its left). A tube straight down
 * from the pivot, bent towards the stylus: the same shape at any size.
 */
export function armPose(pivot, stylus, lift = 0) {
  const [BEND_Y, TIP_X, TIP_Y] = [0.76, -0.24, 0.97];
  const dx = stylus[0] - pivot[0], dy = stylus[1] - pivot[1];
  const k = Math.hypot(dx, dy) / Math.hypot(TIP_X, TIP_Y);
  const a = Math.atan2(dy, dx) - Math.atan2(TIP_Y, TIP_X) + lift * Math.PI / 180;
  const at = (x, y) => [pivot[0] + (x * Math.cos(a) - y * Math.sin(a)) * k, pivot[1] + (x * Math.sin(a) + y * Math.cos(a)) * k];
  return { pivot, bend: at(0, BEND_Y), stylus: at(TIP_X, TIP_Y) };
}
/** "Drop the needle"'s plinth (304 × 208): the record's centre and radius, and its arm, the stylus on the outer grooves. */
export const NEEDLE = { c: [110, 104], r: 88, pivot: [266, 30], at: 0.49, on: 0.86 };
/** Heavy rotation's stage (312 × 300): the record 280 wide at (8, 14), and its arm. */
export const TURN = { c: [148, 154], r: 140, pivot: [288, 34], at: 0.61, on: 0.84 };
const onRecord = (g) => [g.c[0] + Math.cos(g.at) * g.on * g.r, g.c[1] + Math.sin(g.at) * g.on * g.r];
/** The arm of [g] (NEEDLE or TURN) as an SVG over its whole stage, down on the record; CSS turns its group about the pivot. */
function armSvg(g, w, h, big) {
  const p = armPose(g.pivot, onRecord(g)), f = (v) => v.toFixed(1);
  const [px, py] = p.pivot, [bx, by] = p.bend, [sx, sy] = p.stylus;
  const ink = big ? '#ece6da' : '#d9d4ca', base = big ? '#9d978d' : '#8f8b84';
  const deg = Math.atan2(sy - by, sx - bx) * 180 / Math.PI, head = Math.min(24, Math.hypot(sx - bx, sy - by));
  return '<svg class="hb-arm" viewBox="0 0 ' + w + ' ' + h + '" aria-hidden="true"><rect x="' + f(px - 12) + '" y="' + f(py - 24) + '" width="24" height="18" rx="3" fill="' + base + '"/>' +
    '<g class="hb-armg" style="transform-origin:' + f(px) + 'px ' + f(py) + 'px">' +
    '<path d="M' + f(px) + ' ' + f(py) + ' L' + f(bx) + ' ' + f(by) + ' L' + f(sx) + ' ' + f(sy) + '" fill="none" stroke="' + ink + '" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>' +
    '<g transform="rotate(' + f(deg) + ' ' + f(sx) + ' ' + f(sy) + ')"><rect x="' + f(sx - head) + '" y="' + f(sy - 7) + '" width="' + f(head) + '" height="14" rx="3" fill="' + ink + '"/><circle cx="' + f(sx - 3) + '" cy="' + f(sy) + '" r="2.2" fill="#2b2b30"/></g>' +
    '<circle cx="' + f(px) + '" cy="' + f(py) + '" r="15" fill="' + (big ? 'rgba(0,0,0,.45)' : '#2b2b30') + '" stroke="' + ink + '" stroke-width="4"/><circle cx="' + f(px) + '" cy="' + f(py) + '" r="6" fill="' + ink + '"/></g></svg>';
}

// ---------------------------------------------------------------- the label's look and tracklist

/** The label's colours (HopbackLabel.INKS, the same keys): each keeps the cream print at 4.5:1 or better. */
export const INKS = [['crimson', '#A3263F'], ['cobalt', '#2E4FA0'], ['teal', '#146B66'], ['forest', '#2F6A3F'], ['plum', '#6A3486'], ['amber', '#9A4A12']];
/** A look as kept ({dark, ink}), made whole: a light ground and the crimson label unless told otherwise. */
export function look(v) {
  const ink = v && INKS.some(([k]) => k === v.ink) ? v.ink : INKS[0][0];
  return { dark: !!(v && v.dark === true), ink };
}
export const inkColour = (key) => (INKS.find(([k]) => k === key) || INKS[0])[1];

/**
 * HopbackLabel.trackLines: the label's tracklist for a label [lr] round, up to five lines from 0.27 to 0.66 of the
 * radius below the centre, each no wider than the chord of a circle of 0.74 of the radius at its height; a line too
 * wide is set smaller, down to 0.068 of the radius, then cut with an ellipsis. [measure](text, size) gives a width.
 */
export function trackLines(names, lr, measure) {
  const step = lr * 0.098, top = lr * 0.27;
  return names.slice(0, 5).map((a, i) => {
    const y = top + i * step, far = (y + lr * 0.02) / lr;
    const room = 2 * Math.sqrt(Math.max(0, 0.74 * 0.74 - far * far)) * lr;
    let size = lr * 0.088, text = (i + 1) + ' ' + a;
    while (measure(text, size) > room && size > lr * 0.068) size = Math.max(lr * 0.068, size - lr * 0.004);
    if (measure(text, size) > room) {
      let keep = a.length;
      while (keep > 1 && measure((i + 1) + ' ' + a.slice(0, keep).trimEnd() + '…', size) > room) keep--;
      text = (i + 1) + ' ' + a.slice(0, keep).trimEnd() + '…';
    }
    return { text, y, size };
  });
}

// ---------------------------------------------------------------- the cassette (the top songs, in place of the record)

/** The cassette's styles (HopbackCassette.Style, the same keys): a clear cassette with a printed label, an open case with a card written by hand, a portable player. */
export const TAPES = ['cassette', 'case', 'player'];
/** The fewest top songs a cassette is offered with (HopbackDeck.TAPE_MIN): with fewer, the record only. */
export const TAPE_MIN = 3;
export const offersTape = (m) => ((m && m.topSongs) || []).length >= TAPE_MIN;
/** What the last card shows, as kept ({songs, tape}), made whole: the record (the artists) unless told otherwise, the clear cassette first. */
export function tapeChoice(v) {
  return { songs: !!(v && v.songs === true), tape: v && TAPES.includes(v.tape) ? v.tape : TAPES[0] };
}
/** The cassette's style the last card shows for [m] with [choice] (tapeChoice), or null: the record. */
export const shownTape = (m, choice) => (choice && choice.songs && offersTape(m) ? (TAPES.includes(choice.tape) ? choice.tape : TAPES[0]) : null);
/** The cassette's songs: up to five, title and artist. */
export const tapeSongs = (m) => ((m && m.topSongs) || []).slice(0, 5).map((s) => ({ title: String(s.title || ''), artist: String(s.artist || '') }));
/** The cassette as words (the picture's text alternative): "1 Title – Artist", one per song. */
export const tapeText = (m) => tapeSongs(m).map((s, i) => (i + 1) + ' ' + s.title + (s.artist ? ' – ' + s.artist : '')).join(', ');

/**
 * The reels in the video (HopbackVideoPlan.reels): over its 6 seconds the left one turns 1⅓ times and the right one
 * twice, clockwise. Each hub has REEL_SPOKES spokes and nothing else that shows a turn, so a turn by a multiple of 60°
 * looks the same: the last frame runs into the first without a jump.
 */
export const REEL_TURNS = [4 / 3, 2], REEL_SPOKES = 6;
export function reelAngles(i) {
  const n = VIDEO.fps * VIDEO.seconds, f = (((i % n) + n) % n) / n;
  return REEL_TURNS.map((t) => 360 * t * f);
}

/**
 * The characters of hopback-caveat.woff2 (Caveat SemiBold), as ranges of code points (HopbackCassette.CAVEAT, the same):
 * a hand-written line with any other character (Chinese, Japanese, Korean, Greek...) is written in Outfit instead.
 */
export const CAVEAT = '20-7E A0-17E 18F 192 1C4-1CC 1D4 1E5 1E7 1E9-1EB 1EF 1F1-1F5 1FA-21B 21F 237 259 292 2BC 2C6-2C7 2C9 2D8-2DD 300-304 306-308 30A-30C 30F 311 323 326-328 335 3BC ' +
  '400-45F 462-463 46A-46B 472-475 48A-4A5 4A8-4FF 510-513 51A-51D 524-529 52E-52F 1E0C-1E0D 1E24-1E25 1E44-1E45 1E5A-1E5B 1E62-1E63 1E6C-1E6D 1E80-1E85 1E92-1E93 1EB8-1EB9 1EBC-1EBD ' +
  '1ECA-1ECD 1EE4-1EE5 1EF2-1EF3 1EF8-1EF9 2010 2013-2014 2018-201A 201C-201E 2020-2022 2026 2030 2032-2033 2039-203A 2044 2052 2070 2074-2079 2080-2089 20A1 20A3-20A4 20A6 20A9 20AC 20AE ' +
  '20B4 20B8-20BA 20BD 2116 2120 2122 2153-2154 215B-215E 2212 2215 2219 2248 2260 2264-2265 27E8-27E9 FB00-FB04';
const CAVEAT_RANGES = CAVEAT.split(' ').map((r) => { const [a, b] = r.split('-').map((x) => parseInt(x, 16)); return [a, b == null ? a : b]; });
/** Whether Caveat writes all of [text] (NFC, so a letter and its accent are one character where they can be). */
export function handwritten(text) {
  for (const ch of String(text).normalize('NFC')) {
    const cp = ch.codePointAt(0);
    if (!CAVEAT_RANGES.some(([a, b]) => cp >= a && cp <= b)) return false;
  }
  return true;
}

/** [t] shortened to fit [fits] with an ellipsis ("…"), by whole characters; never less than one character. */
function ellipsize(t, fits) {
  const ch = Array.from(t);
  let keep = ch.length;
  while (keep > 1 && !fits(ch.slice(0, keep).join('').trimEnd() + '…')) keep--;
  return ch.slice(0, keep).join('').trimEnd() + '…';
}
/**
 * A song's line on a cassette (HopbackCassette.fitSong): [width](title, artist, size) gives the line's width ("" for no
 * artist). Set at [max], smaller down to [min] while it is too wide for [room]; still too wide, the artist is cut with
 * an ellipsis while three of its letters stay, else left out and the title cut. Never wider than [room] but for a
 * single letter and its ellipsis.
 */
export function fitSong(title, artist, room, max, min, width, step = 0.5) {
  let size = max;
  while (width(title, artist, size) > room && size > min) size = Math.max(min, size - step);
  if (width(title, artist, size) <= room) return { title, artist, size };
  if (artist) {
    const a = ellipsize(artist, (x) => width(title, x, size) <= room);
    if (Array.from(a).length >= 4 && width(title, a, size) <= room) return { title, artist: a, size };
  }
  if (width(title, '', size) <= room) return { title, artist: '', size };
  return { title: ellipsize(title, (x) => width(x, '', size) <= room), artist: '', size };
}
/** A single text at [max] down to [min], then cut (the cassette's other lines: a side's name, a heading). */
export function fitText(text, room, max, min, width, step = 0.5) {
  const r = fitSong(text, '', room, max, min, (t, a, size) => width(t, size), step);
  return { text: r.title, size: r.size };
}

// ---------------------------------------------------------------- video titles (HopbackDeck.cleanSong)

const VIDEO_TAG = /\s*[(\[]\s*(?:official\s+)?(?:hd\s+|4k\s+)?(?:music\s+video|lyrics?\s+video|video\s+oficial|video|audio|visuali[sz]er|lyrics?)(?:\s+(?:hd|4k))?\s*[)\]]\s*\.?\s*$/i;
const TOPIC = /\s+-\s+topic$/i;
const CHANNEL = /^(.+?)\s*(?:music|official|official channel)$/i;
const QUOTES = [['"', '"'], ['“', '”'], ['„', '“'], ['«', '»'], ["'", "'"], ['‘', '’']];
/** Matcher.normalizeArtist, near enough for telling a channel's name from its artist's: no accents, case, "the", punctuation or spaces. */
const squash = (s) => String(s || '').normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/&/g, ' and ').replace(/^the\s+/, '').replace(/[^\p{L}\p{N}]+/gu, '');
/** HopbackDeck.cleanArtist: "X - Topic" is X; "XVEVO", "X Music", "X Official" are X only when X is one of [known]. */
export function cleanArtist(artist, known = []) {
  const a = String(artist || '').trim().replace(TOPIC, '').trim();
  const match = (x) => { const k = squash(x); return k ? known.find((n) => squash(n) === k) : undefined; };
  if (a.length > 4 && /vevo$/i.test(a)) { const m = match(a.slice(0, -4)); if (m) return m.trim(); }
  const c = CHANNEL.exec(a);
  if (c) { const m = match(c[1]); if (m) return m.trim(); }
  return a || String(artist || '').trim();
}
/** HopbackDeck.cleanSong: a video's tags, a leading "Artist - " that repeats the artist, wrapping quotes, all taken off. */
export function cleanSong(title, artist, known = []) {
  const untag = (t) => { let x = String(t || '').trim(); for (;;) { const y = x.replace(VIDEO_TAG, '').trim(); if (y === x || !y) return x; x = y; } };
  let t = untag(title);
  const dash = /\s+[-–—]\s+/.exec(t);
  const prefix = dash ? t.slice(0, dash.index).trim() : null;
  const a = cleanArtist(artist, prefix ? [...known, prefix] : known);
  if (prefix && squash(prefix) && (squash(prefix) === squash(a) || squash(prefix) === squash(artist))) t = untag(t.slice(dash.index + dash[0].length));
  for (const [o, c] of QUOTES) {
    if (t.length > 2 && t[0] === o && t[t.length - 1] === c && t.split(c).length - 1 <= 2) { t = t.slice(1, -1).trim(); break; }
  }
  return [t.trim() || String(title || '').trim(), a];
}
/** HopbackDeck.tidy: the model's songs and artists as the cards say them. */
export function tidy(m) {
  const known = (m.topArtists || []).map((a) => String(a.name || '').trim().replace(TOPIC, ''));
  const song = (s) => { if (!s) return s; const [title, artist] = cleanSong(s.title, s.artist, known); return { ...s, title, artist }; };
  return {
    ...m,
    topArtists: (m.topArtists || []).map((a) => ({ ...a, name: cleanArtist(a.name, known.filter((n) => n !== String(a.name).trim())), song: a.song ? { ...a.song, title: cleanSong(a.song.title, a.name, known)[0] } : a.song })),
    topSongs: (m.topSongs || []).map(song), oldest: song(m.oldest), newest: song(m.newest),
    discoveries: (m.discoveries || []).map((d) => cleanArtist(d, known)),
  };
}

function odometer(n, big, num) {
  const s = String(Math.max(0, Math.round(n))), digits = s.split('');
  // The thousands separator of the page's language (4,444 in English, 4.444 in Italian).
  const sep = (String(num(1000000)).match(/[^0-9]/) || [','])[0];
  const w = big ? 50 : 36, h = big ? 76 : 54, fs = big ? 54 : 37;
  // Long numbers get narrower wheels so the row still fits the card.
  const k = Math.min(1, (big ? 190 : 180) / ((w + 3) * digits.length + 6 * Math.floor((digits.length - 1) / 3)));
  let out = '<span class="hb-odo" role="img" aria-label="' + esc(num(Number(s))) + '" style="--w:' + (w * k).toFixed(1) + 'px;--h:' + (h * k).toFixed(1) + 'px;--fs:' + (fs * k).toFixed(1) + 'px">';
  digits.forEach((d, i) => {
    const fromEnd = digits.length - 1 - i;
    if (i > 0 && fromEnd % 3 === 2) out += '<span class="hb-sep" aria-hidden="true">' + esc(sep) + '</span>';
    // The last wheel turns three times round, the others twice; the further left, the later and shorter.
    const pos = (fromEnd === 0 ? 3 : 2) * 10 + Number(d);
    let strip = '';
    for (let j = 0; j <= pos; j++) strip += '<span>' + (j % 10) + '</span>';
    out += '<span class="hb-dg" aria-hidden="true" style="--pos:' + pos + ';--dur:' + (1.7 - fromEnd * 0.15).toFixed(2) + 's;--del:' + (0.3 + i * 0.08).toFixed(2) + 's"><span class="hb-strip">' + strip + '</span></span>';
  });
  return out + '</span>';
}

// ---------------------------------------------------------------- your decades (HopbackDeck.decadeBar)

/** A decade under this share (%) goes into "others"; at most this many decades have a block of their own. */
export const DECADE_FOLD = 3, DECADE_BLOCKS = 5;
/** The blocks' colours by rank (0: the top decade, gold), then muted: one warm ramp; the others' block; the dark ink. */
export const DECADE_RAMP = ['#E9C27A', '#BFAE86', '#8E8571', '#736C5B', '#6B6454'], DECADE_OTHER = '#5A5446', DECADE_INK = '#17150F';

/**
 * HopbackDeck.decadeBar: the bar of "Your decades", a block per decade in the order of time ({decade, percent, rank}:
 * rank 0 is the top decade), the others (decades not kept, and the ones under DECADE_FOLD %) together in one block at
 * the left end ({decade: 0, rank: -1, other: true}). The top decade always has its own block.
 */
export function decadeBar(decades) {
  const ds = [...(decades || [])].sort((x, y) => y.percent - x.percent);
  if (!ds.length) return [];
  const kept = ds.filter((d, i) => i === 0 || d.percent >= DECADE_FOLD).slice(0, DECADE_BLOCKS);
  const other = Math.max(0, 100 - kept.reduce((t, d) => t + d.percent, 0));
  const blocks = kept.map((d, rank) => ({ decade: d.decade, percent: d.percent, rank })).sort((x, y) => x.decade - y.decade);
  return other > 0 ? [{ decade: 0, percent: other, rank: -1, other: true }, ...blocks] : blocks;
}
export const decadeColour = (b) => (b.rank < 0 ? DECADE_OTHER : DECADE_RAMP[Math.min(b.rank, DECADE_RAMP.length - 1)]);
/** The ink of the figure on a block of [colour]: the dark one or the light one, whichever reads better. */
export function decadeInk(colour) {
  const c = parseInt(colour.slice(1), 16);
  return contrast(c, 0x17150f) >= contrast(c, 0xf5f2ec) ? DECADE_INK : '#F5F2EC';
}
/** A decade as a sentence says it: the 1920s to the 1990s by their last two digits (the 90s), the others whole. */
export const decadeShort = (d) => (d >= 1920 && d <= 1990 ? d - 1900 : d);

function grooves(m, S, num) {
  const bar = decadeBar(m.decades), total = Math.max(1, bar.reduce((t, b) => t + b.percent, 0));
  const top = [...m.decades].sort((x, y) => y.percent - x.percent)[0];
  const pct = (p) => say(S.pct, { n: p }, num);
  const name = (b) => (b.other ? say(S.grooves_other, { p: pct(b.percent) }) : say(S.decade, { d: b.decade }));
  // The card's year (else this one): is the top decade this one, or one gone by?
  const year = m.year != null ? Number(m.year) : new Date().getFullYear();
  const now = Math.floor(year / 10) * 10 === top.decade;
  const sentence = now ? (m.listening ? S.grooves_now : S.grooves_now_lib)
    : say(m.listening ? S.grooves_mostly : S.grooves_mostly_lib, { d: say(S.decade, { d: decadeShort(top.decade) }) });
  // The bar is 312 wide (the 360 sheet less its sides), less 3 between blocks; a figure only where it fits (16px Outfit).
  const room = 312 - 3 * (bar.length - 1);
  const blocks = bar.map((b, i) => {
    const colour = decadeColour(b), text = pct(b.percent), fits = room * b.percent / total >= text.length * 9.6 + 18;
    return '<span class="hb-dblk" style="--i:' + i + ';flex:' + b.percent + ' 1 0;background:' + colour + ';color:' + decadeInk(colour) + '">' + (fits ? '<b>' + esc(text) + '</b>' : '') + '</span>';
  }).join('');
  const label = bar.map((b) => (b.other ? name(b) : name(b) + ' ' + pct(b.percent))).join(', ');
  const legend = [...bar.filter((b) => !b.other), ...bar.filter((b) => b.other)]
    .map((b) => '<span><i style="background:' + decadeColour(b) + '"></i>' + esc(name(b)) + '</span>').join('');
  return '<p class="hb-dhero"><b class="hb-num">' + esc(pct(top.percent)) + '</b><span>' + esc(say(S.decade, { d: top.decade })) + '</span></p>' +
    '<div class="hb-dbar" role="img" aria-label="' + esc(label) + '">' + blocks + '</div>' +
    '<div class="hb-dleg" aria-hidden="true">' + legend + '</div><p class="hb-dsay">' + esc(sentence) + '</p>';
}

function strobe() {
  let s = '';
  [[268, 180, 5], [258, 162, 4.6], [248, 135, 4.2], [238, 108, 3.8]].forEach(([r, n, w], row) => {
    for (let k = 0; k < n; k++) {
      const a = (k / n) * 2 * Math.PI, x = 280 + r * Math.cos(a), y = 280 + r * Math.sin(a);
      s += '<rect x="' + (x - w / 2).toFixed(1) + '" y="' + (y - 2.2).toFixed(1) + '" width="' + w + '" height="4.4" rx="1" fill="' + (row === 1 ? '#E9C27A' : 'rgba(235,230,220,.55)') + '" transform="rotate(' + (a * 180 / Math.PI + 90).toFixed(1) + ' ' + x.toFixed(1) + ' ' + y.toFixed(1) + ')"/>';
    }
  });
  return '<div class="hb-platter" aria-hidden="true"><svg viewBox="0 0 560 560"><g class="hb-strobe">' + s + '<circle cx="280" cy="280" r="226" fill="none" stroke="rgba(255,255,255,.06)"/><circle cx="280" cy="280" r="30" fill="#2a2930"/><circle cx="280" cy="280" r="6" fill="#bdb8ae"/></g></svg></div>';
}

// ---------------------------------------------------------------- the cards

/** Each card's own colours: from its cover's colours when the page could read them ([colours] by name), else from its name. */
function paint(name, colours) {
  const t = tones(colours && colours[name], name);
  return '--g1:' + t.ground + ';--g2:' + t.groundEnd + ';--ac:' + t.accent;
}

/**
 * The cards of [m], as markup: one <section class="hb-c"> each, 360 × 640 (the label is drawn on a canvas by
 * hopback-story.js; its section here holds the canvas). [S] are the words, [num] writes a number, [colours]
 * the main colours read from covers so far (by artist or song name).
 */
export function cards(model, S = EN, num = (n) => n.toLocaleString('en'), colours = {}) {
  const m = tidy(model);
  const kinds = plan(m), n = kinds.length;
  const a = m.topArtists || [], songs = m.topSongs || [];
  const one = a[0];
  const out = [];
  const year = m.year != null && !m.span ? String(m.year) : '', head = heading(m, S);
  kinds.forEach((kind, idx) => {
    const i = idx + 1;
    let body = '', style = '', title = '', after = '';
    switch (kind) {
      case 'rewind': {
        const sleeve = (m.covers && m.covers.length ? m.covers : a.map((x) => x.cover)).slice(0, 9);
        const names = a.map((x) => x.name);
        const tiles = Array.from({ length: 9 }, (_, k) => cover(sleeve[k] || null, (names[k % Math.max(1, names.length)] || m.source?.name || 'hopback') + (k >= names.length ? ' ' + k : ''), sleeve[k] ? '' : 'hb-pat'));
        style = paint(one ? one.name : (m.source?.name || 'hopback'), colours);
        title = head;
        body = eyebrow(m, m.from || '') +
          '<div class="hb-stage"><div class="hb-sleeve">' + tiles.join('') + '</div>' +
          disc('<svg class="hb-lblsvg" viewBox="0 0 100 100" aria-hidden="true"><defs><path id="hb-i-top" d="M50 50 m-38 0 a38 38 0 1 1 76 0"/></defs><text class="hb-svgd" font-weight="600" font-size="10.5" letter-spacing="1.6" fill="#f6e3e7" text-anchor="middle"><textPath href="#hb-i-top" startOffset="50%">HOPBACK' + (year ? ' · ' + esc(year) : '') + '</textPath></text><text x="50" y="76" class="hb-svgd" font-weight="600" font-size="9" letter-spacing="1" fill="#f6e3e7" text-anchor="middle">' + esc(S.label_side) + ' A</text></svg>', 'hb-spinning hb-crimson', '31%') + '</div>' +
          '<h2 class="hb-big-wm">' + wordmark('d', 'hb-wmbig') + '<span class="hb-sr">hopback</span></h2>' + '<p class="hb-site-big">' + site() + '</p>' +
          '<p class="hb-rw">' + (m.span ? '<span>' + esc(m.span) + '</span>' : esc(S.subtitle) + (year ? ' · <span>' + esc(year) + '</span>' : '')) + '</p>' +
          '<p class="hb-lead">' + rich(S.lead, { what: m.what || '', n: n - 1 }, num) + '</p>' +
          foot(i, n, '<span class="hb-tapnext">' + esc(S.tap) + ' <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12h14M13 6l6 6-6 6"/></svg></span>');
        break;
      }
      case 'needle': {
        // Three of the top artists in HopbackDeck.needlePicks' order: the server's (m.needle), else the same from the id.
        const three = a.slice(0, 3).map((x, k) => ({ x, k }));
        const given = Array.isArray(m.needle) && m.needle.length === three.length && [...m.needle].sort().every((k, j) => k === j) ? m.needle : null;
        const picks = (given || needleOrder(m.id || three.map((t) => t.x.name).join('|'), three.length)).map((k) => three[k]);
        title = S.needle_t;
        const right = (x) => x.count > 0 ? say(S.needle_right, { name: x.name, count: countText(S, num, x) }) : say(S.needle_right_rank, { name: x.name });
        const wrong = (x) => x.count > 0 ? say(S.needle_wrong, { name: x.name, count: countText(S, num, x) }) : say(S.needle_wrong_rank, { name: x.name });
        body = eyebrow(m, S.needle_eb, false) +
          '<h2 class="hb-t">' + esc(S.needle_t) + '</h2><p class="hb-sub">' + esc(m.listening ? S.needle_sub : S.needle_sub_lib) + '</p>' +
          '<div class="hb-plinth"><div class="hb-mat">' + disc('<span class="hb-onmat"></span>', '', '30%') + '<span class="hb-spindle"></span></div>' + armSvg(NEEDLE, 304, 208, false) + '</div>' +
          '<div class="hb-picks">' + picks.map(({ x, k }) => '<button class="hb-pick" type="button" data-ok="' + (k === 0 ? 1 : 0) + '">' +
            '<span class="hb-ring">' + disc(cover(x.cover, x.name), '', '24%') + '</span><b>' + esc(x.name) + '</b></button>').join('') + '</div>' +
          '<p class="hb-answer" aria-live="polite" data-right="' + esc(rich(right(one), {})) + '" data-wrong="' + esc(rich(wrong(one), {})) + '">' + esc(S.needle_hint) + '</p>' +
          foot(i, n);
        style = '--g1:#151517;--g2:#09090A;--ac:#E9C27A';
        break;
      }
      case 'heavy': {
        style = paint(one.name, colours);
        title = one.name;
        const count = countText(S, num, one);
        const figure = one.count > 0 ? num(one.count) : S.heavy_no1;
        const unitWord = one.unit ? say(S.units[one.unit], { n: one.count }).toUpperCase() : '';
        let line;
        if (!(one.count > 0)) line = esc(say(S.heavy_rank, { service: m.source?.name || '' }));
        else if (m.share > 0 && m.share <= 0.5) line = rich(one.unit === 'minutes' ? S.heavy_share_min : S.heavy_share, { count, n: Math.max(2, Math.round(1 / m.share)) }, num);
        else line = rich(S.heavy_most, { count }, num);
        // The No. 1's own song played most, shown once the record stops; none when the ranking names no song of
        // theirs (the song played most of all has its own card: under the No. 1 it would read as theirs).
        const song = songs.find((s) => s.artist && squash(s.artist) === squash(one.name)) || one.song;
        body = eyebrow(m, S.heavy_eb) +
          '<div class="hb-stage hb-turn">' + disc(cover(one.cover, one.name, 'hb-duo'), '', '26%') +
          '<span class="hb-sticker"><span class="hb-n' + (figure.length > 5 ? ' hb-long' : '') + '">' + esc(figure) + '</span>' + (one.count > 0 ? '<span class="hb-u">' + esc(unitWord) + '</span>' : '') + '</span>' + armSvg(TURN, 312, 300, true) + '</div>' +
          '<h2 class="hb-who' + (one.name.length > 18 ? ' hb-long' : '') + '">' + esc(one.name) + '</h2><p class="hb-line">' + line + '</p>' +
          (song ? '<div class="hb-mini hb-late">' + cover(song.cover, song.title, 'hb-sq') + '<div><small>' + esc(S.heavy_song) + '</small><b>' + esc(song.title) + '</b></div>' +
            (song.plays > 0 ? '<span class="hb-num">' + esc(num(song.plays)) + ' <small>' + esc(say(S.units.plays, { n: song.plays })) + '</small></span>' : '') + '</div>' : '') +
          foot(i, n);
        break;
      }
      case 'songs':
      case 'artists':
      case 'present': {
        const isSongs = kind === 'songs';
        const rows = isSongs ? songs.slice(0, 5).map((s) => ({ name: s.title, sub: s.artist, count: s.plays, unit: 'plays', cover: s.cover }))
          : a.slice(0, 5).map((x) => ({ name: x.name, count: x.count, unit: x.unit, cover: x.cover }));
        const max = Math.max(1, ...rows.map((r) => r.count || 0));
        const reveal = countdown(rows.length);
        style = paint(rows[0].sub ? rows[0].name : rows[0].name, colours);
        title = S[kind + '_t'];
        body = eyebrow(m, m.periodLine || m.source?.name || '') +
          '<h2 class="hb-t">' + esc(S[kind + '_t']) + '</h2><p class="hb-sub">' + esc(S[kind + '_sub']) + '</p>' +
          '<ol class="hb-rows">' + rows.map((r, k) => '<li class="hb-rv" style="--i:' + k + ';--d:' + reveal[k] + 'ms"><span class="hb-ix">' + (k + 1) + '</span>' +
            (isSongs ? '<span class="hb-sl">' + cover(r.cover, r.name, 'hb-sq') + disc('', 'hb-peek') + '</span>' : cover(r.cover, r.name, 'hb-av')) +
            '<span class="hb-tx"><b>' + esc(r.name) + '</b>' + (r.sub ? '<small>' + esc(r.sub) + '</small>' : '') +
            (r.count > 0 ? '<span class="hb-bar"><i style="width:' + Math.max(4, Math.round(r.count * 100 / max)) + '%"></i></span>' : '') + '</span>' +
            (r.count > 0 ? '<span class="hb-ct"><b class="hb-num">' + esc(num(r.count)) + '</b><small>' + esc(say(S.units[r.unit], { n: r.count })) + '</small></span>' : '') + '</li>').join('') + '</ol>' +
          foot(i, n);
        break;
      }
      case 'counter': {
        const rows = counters(m);
        style = paint((a[1] || a[0] || {}).name || 'counter', colours);
        title = S.counter_t;
        const first = rows[0];
        const perDay = m.days > 1 && (first.k === 'c_plays' || first.k === 'c_minutes') ? Math.round(first.v / m.days) : 0;
        body = eyebrow(m, m.periodLine || m.source?.name || '') +
          '<h2 class="hb-t">' + esc(S.counter_t) + '</h2><p class="hb-sub">' + esc(m.listening ? S.counter_sub : S.counter_sub_lib) + '</p>' +
          rows.map((r, k) => '<div class="hb-cnt' + (k === 0 ? ' hb-first' : '') + '">' + odometer(r.v, k === 0, num) + '<div class="hb-lb">' + esc(S[r.k]) + (r.s ? '<small>' + esc(S[r.s]) + '</small>' : '') + '</div></div>').join('') +
          (perDay >= 1 ? '<p class="hb-note">' + rich(first.k === 'c_plays' ? S.day_plays : S.day_minutes, { n: perDay }, num) + '</p>' : '') +
          foot(i, n);
        break;
      }
      case 'grooves': {
        style = paint((a[2] || a[0] || {}).name || 'grooves', colours);
        title = S.grooves_t;
        body = eyebrow(m, S.grooves_eb) + '<h2 class="hb-t">' + esc(S.grooves_t) + '</h2><p class="hb-sub">' + esc(m.listening ? S.grooves_sub : S.grooves_sub_lib) + '</p>' + grooves(m, S, num) + foot(i, n);
        break;
      }
      case 'speed': {
        const r = rpm(m.age);
        style = paint((a[3] || a[0] || {}).name || 'speed', colours);
        title = S.speed_t;
        const top = (m.decades || [])[0];
        body = eyebrow(m, S.speed_eb) + '<h2 class="hb-t">' + esc(S.speed_t) + '</h2>' +
          '<div class="hb-speeds" aria-hidden="true">' + ['33⅓', '45', '78'].map((s) => '<span' + (s === r ? ' class="hb-on"><i></i>' : '>') + s + '</span>').join('') + '</div>' +
          (r
            ? '<p class="hb-rpm"><b class="hb-num">' + r + '</b><span>rpm</span></p>' +
              '<p class="hb-age">' + esc(say(S.speed_age, { age: m.age }, num)) + '</p>' +
              (m.bornIn ? '<p class="hb-sub">' + esc(say(S.speed_born, { year: String(m.bornIn) })) + '</p>' : '') +
              '<p class="hb-rule hb-says">' + esc(S[{ '78': 'speed_78', '45': 'speed_45', '33⅓': 'speed_33' }[r]]) + '</p>'
            // No musical age (HopbackDeck.speedTellsDecade): the decade most of the songs are from.
            : '<p class="hb-rpm"><b class="hb-num hb-dec">' + esc(say(S.decade, { d: String(top.decade) })) + '</b></p>' +
              '<p class="hb-age">' + esc(say(S.speed_decade, { p: top.percent + '%' })) + '</p>' +
              '<p class="hb-rule">' + esc(S.speed_no_age) + '</p>') + foot(i, n);
        after = strobe();
        break;
      }
      case 'sides': {
        // Side B as HopbackDeck.sideB: a listening Hopback's discoveries; else the songs at the ends (the oldest played; a library's latest addition too).
        const found = m.listening ? (m.discoveries || []).slice(0, 3) : [];
        // A song: its title, and under it its artist and what makes it one of the ends ("released in 2011").
        const song = (x, why) => ({ name: x.title, sub: [x.artist, why].filter(Boolean).join(' · ') });
        const same = m.newest && m.oldest && m.newest.title === m.oldest.title && m.newest.artist === m.oldest.artist;
        const bRows = found.length
          ? found.map((d) => ({ name: d, v: S.discovery }))
          : [!m.listening && m.newest && !same && song(m.newest, S.added_last), m.oldest && song(m.oldest, m.oldest.year ? say(S.released, { year: String(m.oldest.year) }) : '')].filter(Boolean);
        const aTones = tones(colours[one.name], one.name), bName = (bRows[0] && bRows[0].name) || (a[1] || one).name, bTones = tones(colours[bName], bName + ' b');
        style = '--g1:' + aTones.ground + ';--g2:' + aTones.groundEnd + ';--ac:' + aTones.accent + ';--b1:' + bTones.ground + ';--b2:' + bTones.groundEnd;
        title = S.side_a + (bRows.length ? ' / ' + S.side_b : '');
        body = '<div class="hb-a' + (bRows.length ? '' : ' hb-only') + '"><div class="hb-side">' + eyebrow(m, m.periodLine || m.source?.name || '') +
          '<h2 class="hb-h3"><span class="hb-badge">A</span>' + esc(S.side_a) + '</h2><p class="hb-sub">' + esc(m.listening ? S.side_a_sub : S.side_a_lib) + '</p>' +
          '<ol class="hb-tl">' + a.slice(0, 5).map((x, k) => '<li class="hb-rv" style="--i:' + k + '"><span class="hb-k">A' + (k + 1) + '</span><span class="hb-nm">' + esc(x.name) + '</span><span class="hb-v">' + esc(countText(S, num, x)) + '</span></li>').join('') + '</ol></div>' +
          (bRows.length ? '' : foot(i, n)) + '</div>' +
          (bRows.length ? '<div class="hb-seam" aria-hidden="true"></div><span class="hb-flip" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="#F5F2EC" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M4 12a8 8 0 0 1 13.7-5.6L20 8.7"/><path d="M20 4v4.7h-4.7"/><path d="M20 12a8 8 0 0 1-13.7 5.6L4 15.3"/><path d="M4 20v-4.7h4.7"/></svg></span>' +
            '<div class="hb-b"><div class="hb-side"><h2 class="hb-h3"><span class="hb-badge hb-b2">B</span>' + esc(S.side_b) + '</h2><p class="hb-sub">' + esc(found.length ? S.side_b_sub : m.listening ? S.side_b_played : S.side_b_lib) + '</p>' +
            '<ol class="hb-tl">' + bRows.map((r, k) => '<li><span class="hb-k">B' + (k + 1) + '</span><span class="hb-nm">' + esc(r.name) + (r.sub ? '<small>' + esc(r.sub) + '</small>' : '') + '</span>' + (r.v ? '<span class="hb-v">' + esc(r.v) + '</span>' : '') + '</li>').join('') + '</ol></div>' + foot(i, n) + '</div>' : '');
        break;
      }
      case 'label': {
        title = head;
        body = '<canvas class="hb-label" width="1080" height="1920" role="img" aria-label="' + esc(say(S.label_alt, { text: labelLines(m, S, num).join('. ') })) + '"></canvas>';
        break;
      }
    }
    out.push({ kind, title, html: '<section class="hb-c hb-c-' + kind + '" data-kind="' + kind + '" style="' + style + '" role="group" aria-roledescription="card" aria-label="' + esc(say(S.pos, { i, n }) + ': ' + title) + '"><div class="hb-in">' + body + '</div>' + after + '</section>' });
  });
  return out;
}

/** The line beside the wordmark: "Year Rewind · 2026", or [m]'s span alone ("All time"), which is no year rewound. */
export const heading = (m, S) => m.span || S.subtitle + (m.year != null ? ' · ' + m.year : '');

/** The label's lines under the record: the figures, then the age and the decade, as the 9:16 card prints them. */
export function labelLines(m, S, num = (n) => n.toLocaleString('en')) {
  const figs = [m.minutes > 0 ? [m.minutes, 'minutes'] : null, m.plays > 0 ? [m.plays, 'plays'] : null, m.songs > 0 ? [m.songs, 'songs'] : null]
    .filter(Boolean).slice(0, 2).map(([v, u]) => num(v) + ' ' + say(S.units[u], { n: v }));
  if (m.artists > 0) figs.push(num(m.artists) + ' ' + S.c_artists);
  const second = [m.age != null ? say(S.label_age, { age: m.age }, num) : null, m.decades && m.decades[0] ? say(S.label_decade, { d: m.decades[0].decade }) : null].filter(Boolean);
  return [figs.join(' · '), second.join(' · ')].filter(Boolean);
}

// ---------------------------------------------------------------- the label as a video

/**
 * The label's video (as the app's VideoPlan): 6 seconds at 30 frames a second, 1080 × 1920, the record turning whole
 * turns (one: the 10 rpm of the label on screen), so its last frame runs into its first and it loops without a jump.
 */
export const VIDEO = { fps: 30, seconds: 6, turns: 1, width: 1080, height: 1920, bits: 8000000 };
export const videoFrames = () => VIDEO.fps * VIDEO.seconds;
/** The record's turn on frame [i], in degrees. */
export const videoAngle = (i) => (360 * VIDEO.turns * (i % videoFrames())) / videoFrames();
/** When frame [i] is due, in ms from the start. */
export const videoAt = (i) => (i * 1000) / VIDEO.fps;

/** What MediaRecorder is asked for, best first: MP4 (H.264) where the browser makes it, else WebM. */
export const VIDEO_TYPES = ['video/mp4;codecs=avc1.42E01E', 'video/mp4;codecs=avc1', 'video/mp4', 'video/webm;codecs=vp9', 'video/webm;codecs=vp8', 'video/webm'];
/** The first of VIDEO_TYPES [supported] takes (MediaRecorder.isTypeSupported): {mime, type, ext}; null with none. */
export function videoType(supported) {
  for (const mime of VIDEO_TYPES) {
    let ok = false;
    try { ok = !!supported(mime); } catch (e) { /* taken as no */ }
    if (ok) { const type = mime.split(';')[0]; return { mime, type, ext: type === 'video/mp4' ? 'mp4' : 'webm' }; }
  }
  return null;
}
/** The video's type in [g] (a window): null where a canvas cannot be recorded (no MediaRecorder, no captureStream). */
export function recordable(g = globalThis) {
  const R = g.MediaRecorder, C = g.HTMLCanvasElement;
  if (!R || typeof R.isTypeSupported !== 'function' || !C || typeof C.prototype.captureStream !== 'function') return null;
  return videoType((t) => R.isTypeSupported(t));
}
/** The video's file name ("hopback-2026-label.mp4", or "hopback-2026-tape.mp4" for the cassette). */
export const videoName = (S, year, ext, tape = false) =>
  say((tape && S.video_file_tape) || S.video_file, { year: year != null ? String(year) : 'hopback', ext });

// ---------------------------------------------------------------- the site's model (from a data export)

const SOURCE_MARKS = { spotify: { mark: 'S', color: '#1DB954' }, apple: { mark: '♪', color: '#FA2D48' }, youtube: { mark: '▶', color: '#FF0000' } };

/**
 * A year (or all years: year null) of the site's listening.js as the story's model: what an export has (minutes,
 * plays, the top five, discoveries against the years before), nothing it has not (no covers, decades or ages).
 * [w] are the site's words for the source lines (tools.yml, js.hopback.story).
 */
export function fromSummary(s, name, key, w) {
  const all = s.year == null, byTime = !!s.durations, a0 = s.topArtist;
  const v = { year: String(s.year), source: name };
  return {
    // A stable id for the needle's order: the same export, year and service give the same order.
    id: key + '-' + (all ? 'all' : s.year),
    year: all ? null : s.year,
    listening: true,
    what: say(all ? w.what_all : w.what_year, v),
    from: say(w.from, v),
    periodLine: say(all ? w.period_all : w.period_year, v),
    source: { name, ...(SOURCE_MARKS[key] || {}) },
    plays: s.plays || 0,
    minutes: byTime ? s.minutes || 0 : 0,
    songs: s.songs || 0,
    artists: s.artists || 0,
    days: s.range ? s.range.days : 0,
    share: a0 && a0.share > 0 ? a0.share : 0,
    topArtists: (s.topArtists || []).map((a, i) => ({
      name: a.name, count: byTime ? a.minutes : a.plays, unit: byTime ? 'minutes' : 'plays',
      song: i === 0 && a0 && a0.song ? { title: a0.song } : null,
    })),
    topSongs: (s.topSongs || []).map((t) => ({ title: t.title, artist: t.artist, plays: t.plays })),
    decades: [],
    discoveries: s.discoveries || [],
  };
}
