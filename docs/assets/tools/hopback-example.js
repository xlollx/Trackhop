// "See an example" on /hopback: the story of a listener who does not exist, for who has no file yet. The artists and the
// songs are made up, in the page's language (tools.yml, js.hopback.example), and so are the figures here.
import { EN } from './hopback-cards.js';

const ARTIST_MINUTES = [2580, 1940, 1610, 1290, 1120];
/** The top songs: how many plays, and which of the artists' (its index). */
const SONG_PLAYS = [[96, 0], [81, 2], [74, 0], [62, 1], [58, 3]];
const MINUTES = 31000;

/**
 * The example as mount() takes it: { model, strings }, from its words [w] and the cards' own [cardWords] (none: English).
 * No year, and "example" in place of "Year Rewind", in every card's top line and in the files' names: a picture saved
 * from it cannot be taken for someone's year.
 */
export function example(w, cardWords = {}) {
  const S = { ...EN, ...cardWords };
  return {
    model: {
      id: 'example', year: null, listening: true,
      what: w.what, from: w.tag, periodLine: w.tag,
      source: { name: w.tag, mark: '?' },
      plays: 9400, minutes: MINUTES, songs: 1240, artists: 210, days: 365, share: ARTIST_MINUTES[0] / MINUTES,
      topArtists: w.artists.map((name, i) => ({ name, count: ARTIST_MINUTES[i], unit: 'minutes' })),
      topSongs: w.songs.map((title, i) => ({ title, artist: w.artists[SONG_PLAYS[i][1]], plays: SONG_PLAYS[i][0] })),
      decades: [], discoveries: w.artists.slice(3),
    },
    strings: {
      ...cardWords,
      subtitle: w.tag,
      needle_eb: w.tag + ' · ' + S.needle_eb,
      heavy_eb: w.tag + ' · ' + S.heavy_no1,
      file: 'hopback-example-{card}.png',
      video_file: 'hopback-example-label.{ext}',
      video_file_tape: 'hopback-example-tape.{ext}',
    },
  };
}
