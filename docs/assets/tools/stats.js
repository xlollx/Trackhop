// /stats: what a playlist holds, worked out from its file: how long it plays, who is in it most, which
// years and decades its songs are from (where the file says), its longest and shortest songs. Pure:
// stats-ui.js shows it and draws the card (card.js).
import { normalizeArtist, normalizeTitle } from './match.js';
import { regroup } from './acts.js';

/** 1994 as 1990. */
export const decadeOf = (year) => Math.floor(year / 10) * 10;

/** 3 661 000 ms as "1:01:01", 221 000 as "3:41". */
export function clock(ms) {
  const s = Math.max(0, Math.round(ms / 1000));
  const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, r = s % 60;
  const two = (n) => String(n).padStart(2, '0');
  return h ? h + ':' + two(m) + ':' + two(r) : m + ':' + two(r);
}

/** Whole days, hours and minutes of [ms] (the seconds are rounded into the minutes). */
export function parts(ms) {
  const minutes = Math.round(Math.max(0, ms) / 60000);
  return { days: Math.floor(minutes / 1440), hours: Math.floor(minutes / 60) % 24, minutes: minutes % 60 };
}

/**
 * The figures of a list of songs:
 *   songs, artists (how many), albums (how many);
 *   totalMs and timed (the songs that have a length: a file without lengths gives none), averageMs;
 *   topArtists  [{ name, songs, ms }]: every credited artist counts once for each song they are on (an act that
 *               the file readers split, such as Simon & Garfunkel, is one artist), most songs first, then most time;
 *               the first [top];
 *   years [{ year, songs }] and decades [{ decade, songs }] in order, dated (how many songs have a year),
 *               oldest and newest year; empty where the file has no years;
 *   longest and shortest  [{ title, artist, durationMs }], [extremes] of each, songs with a length only.
 */
export function playlistStats(tracks, { top = 5, extremes = 3 } = {}) {
  let totalMs = 0, timed = 0, dated = 0;
  const artists = new Map(), albums = new Set(), years = new Map();
  for (const t of tracks) {
    const ms = t.durationMs > 0 ? t.durationMs : 0;
    if (ms) { totalMs += ms; timed++; }
    const seen = new Set();
    const credits = regroup(t.artists);
    for (const name of credits) {
      const key = normalizeArtist(name);
      if (!key || seen.has(key)) continue;
      seen.add(key);
      let a = artists.get(key);
      if (!a) artists.set(key, a = { songs: 0, ms: 0, spellings: new Map() });
      a.songs++;
      a.ms += ms;
      const clean = String(name).trim();
      a.spellings.set(clean, (a.spellings.get(clean) || 0) + 1);
    }
    // One album under its edition names ("Currents", "Currents (Deluxe Edition)"), told apart by the artist.
    const album = normalizeTitle(t.album || '');
    if (album) albums.add(album + '|' + normalizeArtist(credits[0] || ''));
    if (t.year != null) { dated++; years.set(t.year, (years.get(t.year) || 0) + 1); }
  }
  const named = (a) => {
    // The spelling most songs use; the first one seen when they tie.
    let best = '', most = 0;
    for (const [spelling, n] of a.spellings) if (n > most) { best = spelling; most = n; }
    return best;
  };
  const topArtists = [...artists.values()]
    .map((a) => ({ name: named(a), songs: a.songs, ms: a.ms }))
    .sort((x, y) => y.songs - x.songs || y.ms - x.ms || x.name.localeCompare(y.name, 'en'))
    .slice(0, top);
  const yearList = [...years].map(([year, songs]) => ({ year, songs })).sort((a, b) => a.year - b.year);
  const decades = new Map();
  for (const y of yearList) decades.set(decadeOf(y.year), (decades.get(decadeOf(y.year)) || 0) + y.songs);
  const lengths = tracks.filter((t) => t.durationMs > 0).map((t, i) => ({ title: t.title, artist: regroup(t.artists).join(', '), durationMs: t.durationMs, i }));
  const longest = lengths.slice().sort((a, b) => b.durationMs - a.durationMs || a.i - b.i);
  const shortest = lengths.slice().sort((a, b) => a.durationMs - b.durationMs || a.i - b.i);
  const strip = ({ title, artist, durationMs }) => ({ title, artist, durationMs });
  return {
    songs: tracks.length,
    artists: artists.size,
    albums: albums.size,
    totalMs, timed,
    averageMs: timed ? Math.round(totalMs / timed) : 0,
    topArtists,
    years: yearList,
    decades: [...decades].map(([decade, songs]) => ({ decade, songs })).sort((a, b) => a.decade - b.decade),
    dated,
    oldest: yearList.length ? yearList[0].year : null,
    newest: yearList.length ? yearList[yearList.length - 1].year : null,
    longest: timed >= 2 ? longest.slice(0, extremes).map(strip) : [],
    shortest: timed >= 2 ? shortest.slice(0, extremes).map(strip) : [],
  };
}
