// /text-to-playlist: a list typed or pasted as text, one song a line, read into songs. "Artist - Title"
// (any dash, or a TAB between two spreadsheet columns), "Title by Artist", with or without numbers,
// bullets or quotes. It has a reader of its own and does not go through playlist.js' file readers:
// a pasted line like "Tyler, The Creator - EARFQUAKE" has a comma and would be taken for a CSV there, and
// their artist splitting (at "," "&" and "/") would cut a name that was typed as one. The artist is written to the
// file as it was typed ("Drake feat. Rihanna"), its names split only at ";" and "feat." for the rest.
import { track } from './playlist.js';

const DASH = /\s+[-–—]\s+/;
const BY = /\s+by\s+/gi;
const BULLET = /^[-*•·▪‣◦►▶]\s+/;
const NUMBER = /^(?:#\d{1,3}\s+|#?\d{1,3}\s*[.)]\s+)/;
const NUMBER_DASH = /^#?\d{1,3}\s*[-–—:]\s+(?=\S)/;
const CREDITS = /\s*;\s*|\s+(?:feat\.?|ft\.?|featuring)\s+/i;
const HEADING = /^(?:#{1,6}\s+\S|#EXT)/;
const RULE = /^[\s\-–—_=*#~.•·]+$/;
const COLUMN_NAME = /^(?:artists?|title|song|track|name|album|artista|titolo|canzone|brano)$/i;
const QUOTES = [['"', '"'], ['“', '”'], ['„', '“'], ['‘', '’'], ["'", "'"], ['«', '»'], ['「', '」']];

const blank = (s) => s == null || String(s).trim() === '';

/** One pair of quotes around the whole of [s] taken off: `"Hello"` as Hello. */
export function unquote(s) {
  const t = String(s).trim();
  for (const [open, close] of QUOTES) {
    if (t.length > 2 && t.startsWith(open) && t.endsWith(close) && !t.slice(1, -1).includes(open)) return t.slice(1, -1).trim();
  }
  return t;
}

/**
 * The artists of "Drake feat. Rihanna" or "Calvin Harris; Rihanna". Nothing else splits a name: "Simon & Garfunkel",
 * "AC/DC", "Earth, Wind & Fire" and "Tyler, The Creator" are one artist each, as they were typed.
 */
export function creditsOf(s) {
  return String(s).split(CREDITS).map(unquote).filter((a) => a);
}

/**
 * What was typed as the artist: { artists } (creditsOf), and the credit as it was typed, `artistCredit`, where the names
 * joined with ", " would read otherwise ("Drake feat. Rihanna", "Calvin Harris; Rihanna"): the file is written with it.
 */
export function artistsOf(s) {
  const artists = creditsOf(s);
  const credit = unquote(String(s).trim());
  return artists.length && credit && credit !== artists.join(', ') ? { artists, artistCredit: credit } : { artists };
}

/** What a line says once the bullet, the number and the markdown around it are off; null for a line with nothing in it. */
function clean(raw, dashNumbered) {
  let s = String(raw).replace(/[   ​﻿]/g, ' ').trim();
  if (!s || RULE.test(s) || HEADING.test(s)) return null;
  s = s.replace(BULLET, '').replace(NUMBER, '');
  if (dashNumbered) s = s.replace(NUMBER_DASH, '').replace(NUMBER, '');
  s = s.replace(/\*\*|__|`/g, '').replace(/[ \t]+/g, (m) => (m.includes('\t') ? '\t' : ' ')).replace(/[,;]+$/, '').trim();
  return unquote(s) || null;
}

/** The last " by " of [s] splits it: "Stand by Me by Ben E. King" is the song "Stand by Me" by Ben E. King. */
function splitBy(s) {
  let at = null;
  for (const m of s.matchAll(BY)) at = m;
  if (!at) return null;
  const left = s.slice(0, at.index), right = s.slice(at.index + at[0].length);
  return blank(left) || blank(right) ? null : [left, right];
}

/**
 * How one line reads: { title, artists, album, how, status } or null where the line has nothing in it, and
 * `artistCredit` where the artist was typed as several names (artistsOf).
 *   how     'dash' ("Artist - Title"), 'tab' (two columns), 'by' ("Title by Artist"), 'title' (no artist at all);
 *   status  'ok' (an artist and a title, split at a dash or a tab), 'guess' ("by": a title with "by" in it may
 *           have fooled it, so the page asks to have a look), 'fix' (a title and no artist: the page asks for one).
 * [order] 'artist-title' (the usual) or 'title-artist': which side of a dash or a TAB the artist is on.
 */
export function parseLine(raw, { order = 'artist-title', dashNumbered = false } = {}) {
  const s = clean(raw, dashNumbered);
  if (s == null) return null;
  const sides = (left, right) => (order === 'title-artist' ? [right, left] : [left, right]);
  const bare = () => ({ title: unquote(s), artists: [], album: '', how: 'title', status: 'fix' });
  let a, title, album = '', how;
  const cells = s.includes('\t') ? s.split('\t').map((c) => c.trim()).filter((c) => c) : [];
  if (cells.length >= 2) {
    [a, title] = sides(cells[0], cells[1]);
    album = unquote(cells[2] || '');
    how = 'tab';
  } else if (DASH.test(s)) {
    const m = DASH.exec(s);
    const left = s.slice(0, m.index), right = s.slice(m.index + m[0].length);
    if (blank(left) || blank(right)) return bare();
    [a, title] = sides(left, right);
    how = 'dash';
  } else {
    const by = splitBy(s);
    if (!by) return bare();
    [title, a] = by;
    how = 'by';
  }
  const who = artistsOf(a);
  title = unquote(title);
  if (!title) return null;
  if (!who.artists.length) return { title, artists: [], album, how: 'title', status: 'fix' };
  return { title, ...who, album, how, status: how === 'by' ? 'guess' : 'ok' };
}

/**
 * Text as rows: [{ n (the line's number, from 1), line (as written), title, artists, album, how, status }], and how many
 * lines were left out (a heading, a rule, the names of the columns of a spreadsheet). A list where most lines start with
 * "1 - ", "2 - " has those numbers taken off; "50 Cent - In da Club" and "1999 - Prince" are not numbered lines.
 */
export function parseList(text, { order = 'artist-title' } = {}) {
  const lines = String(text).split(/\r\n|\n|\r/);
  const filled = lines.filter((l) => !blank(l));
  const dashed = filled.filter((l) => NUMBER_DASH.test(l.replace(BULLET, '').trim())).length;
  const dashNumbered = dashed >= 2 && dashed * 5 >= filled.length * 3;
  const rows = [];
  let skipped = 0, first = true;
  lines.forEach((line, i) => {
    if (blank(line)) return;
    const head = first;
    first = false;
    const cells = line.split('\t').map((c) => c.trim()).filter((c) => c);
    if (head && cells.length >= 2 && cells.slice(0, 3).every((c) => COLUMN_NAME.test(c))) { skipped++; return; }
    const r = parseLine(line, { order, dashNumbered });
    if (!r) { skipped++; return; }
    rows.push({ n: i + 1, line: line.trim(), ...r });
  });
  return { rows, skipped };
}

/** What a row is after the visitor has edited it: an artist and a title is fine, a title alone is still to look at. */
export function statusOf(row) {
  if (blank(row.title) || !row.artists.length) return 'fix';
  return row.how === 'by' && !row.edited ? 'guess' : 'ok';
}

/** The songs of [rows] (the ones the visitor kept), in order, as the file readers make them, each artist as it was typed. */
export function rowTracks(rows) {
  return rows.filter((r) => !blank(r.title)).map((r) => {
    const t = track(r.title.trim(), r.artists, r.album || '');
    if (r.artistCredit && r.artists.length) t.artistCredit = r.artistCredit;
    return t;
  });
}
