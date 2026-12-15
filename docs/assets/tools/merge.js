// /merge: several playlists as one, in the order they were added, without the songs that are in it
// already. The matching is /duplicates' (match.js): the same ISRC, or the same title, version and
// artists with a length that agrees; a live or remixed take stays a song of its own.
import { duplicateGroups, isrcOf } from './match.js';

/**
 * [lists] is [{ name, tracks }] in the order the files were added. The first copy of a song stays,
 * wherever it is (a repeat inside one file goes too); the merged order is each file's own, one after
 * the other. Returns:
 *   tracks   the merged list;
 *   dropped  the songs left out, in the order they came: { track, from, at, of: { track, from, at }, why },
 *            `from` the index of the list in [lists], `at` the song's place in it (from 1), `of` the copy that stays,
 *            `why` 'isrc' (the same recording) or 'same' (the same title and artists);
 *   counts   one per list: { name, songs, kept, dropped }.
 */
export function mergeLists(lists) {
  const all = [], origin = [];
  lists.forEach((l, from) => l.tracks.forEach((track, i) => { all.push(track); origin.push({ from, at: i + 1 }); }));
  const gone = new Map();
  for (const g of duplicateGroups(all)) for (const extra of g.extra) gone.set(extra, g);
  const counts = lists.map((l) => ({ name: l.name, songs: l.tracks.length, kept: 0, dropped: 0 }));
  const tracks = [], dropped = [];
  all.forEach((track, i) => {
    const g = gone.get(i);
    if (!g) { tracks.push(track); counts[origin[i].from].kept++; return; }
    counts[origin[i].from].dropped++;
    const keeper = all[g.keep], code = isrcOf(track);
    dropped.push({ track, ...origin[i], of: { track: keeper, ...origin[g.keep] }, why: code && code === isrcOf(keeper) ? 'isrc' : 'same' });
  });
  return { tracks, dropped, counts };
}
