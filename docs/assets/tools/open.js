// Reads the fragment of a universal link (trackhop.org/open#…), for docs/open.html. The format is the
// one android/core/…/sync/UniversalLink.kt writes: base64url (no padding) of raw DEFLATE of UTF-8 text,
// one record per line, fields separated by tabs. Keep the two in step (open.test.mjs).

export function b64(s) {
  s = s.replace(/-/g, '+').replace(/_/g, '/');
  while (s.length % 4) s += '=';
  const bin = atob(s), out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

// What a link's text is at most, in bytes and in lines, as in UniversalLink.kt: a few characters can unpack to a book.
const MAX_TEXT = 256 * 1024;
const MAX_LINES = 2000;

export async function inflate(bytes) {
  const reader = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw')).getReader();
  const pieces = [];
  let size = 0, lines = 1;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    for (const b of value) if (b === 10) lines++;
    if (size > MAX_TEXT || lines > MAX_LINES) { reader.cancel().catch(() => {}); throw new Error('too long'); }
    pieces.push(value);
  }
  const all = new Uint8Array(size);
  let at = 0;
  for (const p of pieces) { all.set(p, at); at += p.length; }
  return new TextDecoder('utf-8').decode(all);
}

// The same playlist on streaming services (2.6.0): a link says service=id, and the address is built here, from
// this list alone and only for an id of the shape the service gives its own. The app writes them from the same
// list (android/core/…/sync/LinkTwins.kt, SITES): keep the two in step.
const YOUTUBE_ID = /^(?:PL[A-Za-z0-9_-]{10,60}|(?:OLAK5uy_|RDCLAK5uy_)[A-Za-z0-9_-]{20,60})$/;
const TWINS = new Map([
  ['spotify', { name: 'Spotify', address: 'https://open.spotify.com/playlist/', id: /^[A-Za-z0-9]{22}$/ }],
  ['apple', { name: 'Apple Music', address: 'https://music.apple.com/us/playlist/', id: /^pl\.[A-Za-z0-9-]{8,64}$/ }],
  ['ytm', { name: 'YouTube Music', address: 'https://music.youtube.com/playlist?list=', id: YOUTUBE_ID }],
  ['youtube', { name: 'YouTube', address: 'https://www.youtube.com/playlist?list=', id: YOUTUBE_ID }],
  ['deezer', { name: 'Deezer', address: 'https://www.deezer.com/playlist/', id: /^[0-9]{1,20}$/ }],
  ['tidal', { name: 'TIDAL', address: 'https://tidal.com/browse/playlist/', id: /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/ }],
  ['qobuz', { name: 'Qobuz', address: 'https://open.qobuz.com/playlist/', id: /^[0-9]{1,20}$/ }],
  ['anghami', { name: 'Anghami', address: 'https://play.anghami.com/playlist/', id: /^[0-9]{1,20}$/ }],
  ['netease', { name: 'NetEase Cloud Music', address: 'https://music.163.com/#/playlist?id=', id: /^[0-9]{1,20}$/ }],
  ['qqmusic', { name: 'QQ Music', address: 'https://y.qq.com/n/ryqq/playlist/', id: /^[0-9]{1,20}$/ }],
]);
const MAX_TWINS = 10;

/** The twins among the fields of a link's first line, with their addresses: anything not known here is left out, one per service. */
function twins(fields) {
  const out = new Map();
  for (const f of fields.slice(0, MAX_TWINS * 2)) {
    const at = f.indexOf('=');
    const service = f.slice(0, Math.max(at, 0)), id = f.slice(at + 1), site = TWINS.get(service);
    if (site && site.id.test(id) && !out.has(service) && out.size < MAX_TWINS) out.set(service, { service, name: site.name, id, url: site.address + id });
  }
  return [...out.values()];
}

/**
 * The invitation to follow the playlist (2.6.0), as docs/join.html and the app take it (Invite, SharedGroups.kt), or
 * null: nothing but its own shape, and for the ways to meet known here a server and a key of theirs. One of a later
 * version is handed over too: the app on the phone may know it, and says so where it does not.
 */
function follow(fields) {
  const f = fields.find((x) => x.startsWith('follow='));
  const text = f ? f.slice(7) : '';
  if (!text || text.length > 1200 || !/^[A-Za-z0-9_.~%*&=+-]+$/.test(text)) return null;
  const p = new Map();
  try {
    for (const x of text.split('&')) { const at = x.indexOf('='); if (at > 0) p.set(x.slice(0, at), decodeURIComponent(x.slice(at + 1))); }
  } catch (e) { return null; }
  const is = (k, re) => re.test(p.get(k) || '');
  if (p.has('g') || p.has('c') || !is('v', /^[1-9][0-9]{0,3}$/) || !is('p', /^[0-9a-f]{16}$/) || !is('k', /^[A-Za-z0-9_-]{43}$/) || !is('t', /^[a-z0-9-]{1,20}$/)) return null;
  const way = p.get('t');
  if (way === 'folder') return null;
  const newer = p.get('v') !== '1' || (way !== 'ntfy' && way !== 'server') || [...p.keys()].some((k) => !/^[vpktnsxa]$/.test(k));
  if (!newer && !(is('s', /^https?:\/\/[^\s]+$/) && is('x', way === 'ntfy' ? /^[A-Za-z0-9_-]{43}$/ : /^thg_[A-Za-z0-9_-]{43}$/))) return null;
  return { newer, url: 'songport://join#' + text };
}

/**
 * An album or an artist (2.6.0): format version 2, so that a page or an app from before does not take it for a song
 * called like the album. For an artist the record is the name alone.
 */
function one(head, f) {
  const kind = { A: 'album', R: 'artist' }[head[1]];
  if (!kind || !(f[0] || '').trim()) throw new Error('format');
  const item = { title: f[0], artist: kind === 'album' ? f[1] || '' : '', isrc: /^[0-9]{8,14}$/.test(f[2] || '') ? f[2] : '' };
  return { kind, single: true, total: 1, name: head.slice(3).join('\t'), items: [item], part: 1, parts: 1, first: 1, twins: [], follow: null, update: null };
}

/**
 * A playlist that is sent again when it changes (2.6.0): the number of this message and, in a link with the changes
 * alone, of the one it follows. Only read here, to say what changed: the signature is checked by the app, which is
 * where something is written (LinkUpdates.kt).
 */
function update(fields) {
  const m = /^update=[A-Za-z0-9_-]{43}\.([1-9][0-9]{0,6})(?:\.([1-9][0-9]{0,6}))?$/.exec(fields.find((x) => x.startsWith('update=')) || '');
  if (!m) return null;
  const [count, ...names] = (fields.find((x) => x.startsWith('gone=')) || 'gone=').slice(5).split(',');
  const removed = [];
  for (const n of names.slice(0, 10)) { try { removed.push(decodeURIComponent(n)); } catch (e) { /* damaged: only counted */ } }
  return { number: +m[1], after: +(m[2] || 0), added: [], removed, gone: Math.max(/^[0-9]{1,6}$/.test(count) ? +count : 0, removed.length) };
}

/** What changed alone, for a list too long for one link: the songs that came are the ones to open. */
function changes(head, lines) {
  const u = update(head[1].split(':').slice(1));
  if (!u || !u.after) throw new Error('format');
  const all = lines.slice(1).map((l) => l.split('\t')).filter((f) => f[0]);
  const items = all.filter((f) => f[3] === '+').map((f) => ({ title: f[0], artist: f[1] || '', isrc: f[2] || '' }));
  const removed = all.filter((f) => f[3] === '-').map((f) => (f[1] ? f[1] + ' - ' : '') + f[0]);
  if (!items.length && !removed.length) throw new Error('empty');
  return {
    kind: '', single: false, total: parseInt(head[2], 10) || 0, name: head.slice(3).join('\t'), items, part: 1, parts: 1, first: 1, twins: [], follow: null,
    update: { ...u, added: items, removed, gone: removed.length },
  };
}

/** What the text says, or an error when it is not a link of ours or holds no song. */
export function parse(text) {
  const lines = text.split('\n');
  const head = lines[0].split('\t');
  if (head.length > 3 && head[0] === '2' && head[1].split(':')[0] === 'U') return changes(head, lines);
  if (head.length > 3 && head[0] === '2') return one(head, (lines[1] || '').split('\t'));
  if (head.length < 4 || head[0] !== '1') throw new Error('format');
  const added = [];
  const items = lines.slice(1)
    .map((l) => { const f = l.split('\t'), i = { title: f[0] || '', artist: f[1] || '', isrc: f[2] || '' }; if (i.title && f[3] === '+') added.push(i); return i; })
    .filter((i) => i.title);
  if (!items.length) throw new Error('empty');
  // "P:2:3:301": the second of three links of a long playlist, starting at its 301st song.
  const kind = head[1].split(':');
  const parts = parseInt(kind[2], 10) > 1 ? parseInt(kind[2], 10) : 1;
  const u = kind[0] === 'P' ? update(kind.slice(4)) : null;
  return {
    kind: '', single: kind[0] === 'T', total: parseInt(head[2], 10) || items.length, name: head.slice(3).join('\t'), items,
    part: parts > 1 ? (parseInt(kind[1], 10) || 1) : 1, parts, first: parts > 1 ? (parseInt(kind[3], 10) || 1) : 1,
    twins: kind[0] === 'P' ? twins(kind.slice(4)) : [],
    follow: kind[0] === 'P' ? follow(kind.slice(4)) : null,
    update: u && !u.after ? { ...u, added } : null,
  };
}

/** The songs a fragment carries. Rejects on anything incomplete or damaged. */
export async function read(fragment) {
  return parse(await inflate(b64(fragment)));
}
