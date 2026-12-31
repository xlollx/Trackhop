// A wish list of records inside a link (trackhop.org/wishlist#…): read and written here, and by the app
// (android/core/…/sync/WishlistLink.kt says the format; keep the two in step: wishlist.fixtures.json is read by both
// tests). Everything in a link is somebody else's text: cut to length, numbers checked, never HTML.
import { b64, inflate } from './open.js';

export const MAX_FRAGMENT = 3900, MAX_FIELD = 120, MAX_RECORDS = 500;
export const FORMATS = ['Vinyl', 'CD', 'Cassette'];

export const clean = (s) => {
  const out = String(s ?? '').replace(/[\p{Cc}\u2028\u2029]+/gu, ' ').trim();
  return out.length <= MAX_FIELD ? out : out.slice(0, MAX_FIELD).trimEnd().replace(/[\uD800-\uDBFF]$/, '');
};
const year = (s) => (/^(1[89]|20|21)\d\d$/.test(s) ? s : '');
const release = (s) => (/^[1-9]\d{0,11}$/.test(s) ? s : '');

const line = (r) => [clean(r.title), clean(r.artist), clean(r.format), year(String(r.year || '')), release(String(r.release || '')), clean(r.note)]
  .join('\t').replace(/\t+$/, '');

/** The list a text says; an error when it is not one of ours or has no record. */
export function parse(text) {
  const [head, ...lines] = text.split('\n').map((l) => l.split('\t'));
  const [kind, part, parts, first] = (head[1] || '').split(':');
  if (head.length < 4 || head[0] !== '1' || kind !== 'W') throw new Error('format');
  const records = lines.slice(0, MAX_RECORDS).map((f) => ({
    title: clean(f[0]), artist: clean(f[1]), format: clean(f[2]), year: year(f[3] || ''), release: release(f[4] || ''), note: clean(f[5]),
  })).filter((r) => r.title);
  if (!records.length) throw new Error('empty');
  const n = (s) => (/^\d{1,5}$/.test(s || '') ? Number(s) : 0);
  const many = n(parts) > 1;
  return { name: clean(head.slice(3).join(' ')), records, total: Math.max(n(head[2]), records.length), part: many ? n(part) || 1 : 1, parts: many ? n(parts) : 1, first: many ? n(first) || 1 : 1 };
}

export const read = async (fragment) => parse(await inflate(b64(fragment)));

/** The list as a fragment. */
export async function write(name, records) {
  const lines = records.map(line).filter((l) => l && l[0] !== '\t');
  const text = [`1\tW\t${lines.length}\t${clean(name)}`, ...lines].join('\n');
  const packed = new Uint8Array(await new Response(new Blob([text]).stream().pipeThrough(new CompressionStream('deflate-raw'))).arrayBuffer());
  let bin = '';
  for (const b of packed) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** A record of each line of a pasted list: "Artist - Title", or a title alone. */
export const fromLines = (text) => text.split('\n').map((l) => l.trim()).filter(Boolean).slice(0, MAX_RECORDS).map((l) => {
  const at = l.search(/\s[-–—]\s/);
  return at < 0 ? { title: clean(l), artist: '' } : { artist: clean(l.slice(0, at)), title: clean(l.slice(at + 3)) };
}).filter((r) => r.title);

/** Where to look for a record: its own page on Discogs when the link says which it is, and searches by name. Plain links. */
export function places(r) {
  const q = encodeURIComponent((r.artist + ' ' + r.title).trim());
  return [
    ['Discogs', r.release ? 'https://www.discogs.com/release/' + r.release : 'https://www.discogs.com/search/?type=release&q=' + q],
    ['Bandcamp', 'https://bandcamp.com/search?item_type=a&q=' + q],
    ['eBay', 'https://www.ebay.com/sch/i.html?_nkw=' + (r.format ? q + encodeURIComponent(' ' + r.format.split(',')[0]) : q)],
  ];
}
