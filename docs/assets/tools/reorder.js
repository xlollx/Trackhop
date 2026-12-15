// /reorder: the songs of a playlist in another order: by title or artist, A to Z or Z to A, by the date
// they were added (where the file says it), or shuffled. Pure: reorder-ui.js reads and writes the files.
import { artistLine } from './playlist.js';

export const ORDERS = ['title-az', 'title-za', 'artist-az', 'artist-za', 'added-old', 'added-new', 'shuffle'];

/** True when at least one song has a date added: a file that gives none cannot be put in that order. */
export const hasDates = (tracks) => tracks.some((t) => t.addedAt != null);

/** How many songs have a date added. */
export const datedCount = (tracks) => tracks.reduce((n, t) => n + (t.addedAt != null ? 1 : 0), 0);

const text = (s) => String(s || '').trim();

/**
 * [tracks] in [order], as a new list (the one given is not touched). Capitals, accents and the length
 * of a number do not count ("Track 2" before "Track 10"). Songs that tie keep the order they had, and
 * a song with nothing to sort by (no artist, no date) goes last whichever way it runs.
 * [random] gives a number from 0 up to but not including 1 (for the shuffle).
 */
export function reorder(tracks, order, { locale = 'en', random = Math.random } = {}) {
  const list = tracks.slice();
  if (order === 'shuffle') {
    // Fisher-Yates: every order is as likely as any other.
    for (let i = list.length - 1; i > 0; i--) {
      const j = Math.min(i, Math.floor(random() * (i + 1)));
      [list[i], list[j]] = [list[j], list[i]];
    }
    return list;
  }
  const collator = new Intl.Collator(locale, { sensitivity: 'base', numeric: true });
  const title = (t) => text(t.title), artist = (t) => text(artistLine(t));
  /** Words in one direction; a song with none is last in both. */
  const words = (get, down) => (a, b) => {
    const x = get(a), y = get(b);
    if (!x || !y) return x ? -1 : y ? 1 : 0;
    const c = collator.compare(x, y);
    return down ? -c : c;
  };
  let compare;
  if (order === 'title-az' || order === 'title-za') {
    const first = words(title, order === 'title-za'), second = words(artist, false); // the second thing to look at when two songs tie: always A to Z
    compare = (a, b) => first(a, b) || second(a, b);
  } else if (order === 'artist-az' || order === 'artist-za') {
    const first = words(artist, order === 'artist-za'), second = words(title, false);
    compare = (a, b) => first(a, b) || second(a, b);
  } else if (order === 'added-old' || order === 'added-new') {
    const down = order === 'added-new';
    compare = (a, b) => {
      const x = a.addedAt, y = b.addedAt;
      if (x == null || y == null) return x != null ? -1 : y != null ? 1 : 0;
      return down ? y - x : x - y;
    };
  } else {
    throw new Error('order ' + order);
  }
  return list.map((t, index) => ({ t, index })).sort((a, b) => compare(a.t, b.t) || a.index - b.index).map((k) => k.t);
}
