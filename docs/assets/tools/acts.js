// Acts whose name has an "&", a comma or a slash in it. The playlist readers split an artist field at those ("Simon & Garfunkel"
// becomes "Simon" and "Garfunkel") and the separator is gone after that. What is known to be one act is put back together here,
// so a list of artists (stats, a Lidarr lookup) does not count one act as two or three.
import { normalizeArtist } from './match.js';

/** An artist's name to compare by: capitals, accents, "&" and "and", "the", punctuation aside. */
export const artistKey = (s) => normalizeArtist(s).split(' ').filter((w) => w && w !== 'and').join(' ');

/**
 * The acts, in their own spelling: the app's list of bands it never splits (Matcher.kt), and two more that the readers
 * of the site cut ("AC/DC" at the slash, "Tyler, The Creator" at the comma). A band told only by its "& The ..." is not
 * here: after the split "Nick Cave" "The Bad Seeds" cannot be told from two artists on one song.
 */
export const ACTS = [
  'Simon & Garfunkel', 'Earth, Wind & Fire', 'Hall & Oates', 'Daryl Hall & John Oates', 'Crosby, Stills & Nash',
  'Crosby, Stills, Nash & Young', 'Emerson, Lake & Palmer', 'Blood, Sweat & Tears', 'Peter, Paul & Mary',
  'Mumford & Sons', 'Belle & Sebastian', 'Iron & Wine', 'Chase & Status', 'Above & Beyond', 'Years & Years',
  'Angus & Julia Stone', 'Brooks & Dunn', 'Big & Rich', 'Dan + Shay', 'Sam & Dave', 'Ike & Tina Turner',
  'Ashford & Simpson', 'Peaches & Herb', 'Womack & Womack', 'Of Monsters and Men', 'Coheed and Cambria',
  'Seals and Crofts', 'Loggins & Messina', 'Captain & Tennille', 'She & Him', 'Matt & Kim', 'Love and Rockets',
  'Jorge & Mateus', 'Henrique & Juliano', 'Chitãozinho & Xororó', 'Zé Neto & Cristiano', 'Maiara & Maraisa',
  'Simone & Simaria', 'Matheus & Kauan', 'Bruno & Marrone', 'Zezé Di Camargo & Luciano', 'Victor & Leo',
  'Of Mice & Men', 'Dimitri Vegas & Like Mike', 'Tegan and Sara', 'Axwell & Ingrosso', 'W&W', 'Macklemore & Ryan Lewis',
  'For King & Country', 'Nina & Frederik', 'Zager and Evans', 'Jan & Dean', 'Chad & Jeremy', 'Flatt & Scruggs',
  'AC/DC', 'Tyler, The Creator',
];

const BY_KEY = new Map(ACTS.map((name) => [artistKey(name), name]));

/** Whether [name], written however the capitals and the "&" go, is one of the acts. */
export const isOneAct = (name) => BY_KEY.has(artistKey(name));

/**
 * [credits], the names of a song's artists as a file reader split them, with the pieces of a known act put back together
 * under the act's own spelling: ["Simon", "Garfunkel", "Paul McCartney"] as ["Simon & Garfunkel", "Paul McCartney"].
 * From each name the longest run of names that is an act is taken, as the app's own split does ("Crosby", "Stills", "Nash",
 * "Young" is one act, not "Crosby, Stills & Nash" and "Young"). Blank names are left out; a name that is one credit already
 * ("Simon & Garfunkel") stays as it is.
 */
export function regroup(credits) {
  const names = (credits || []).map((c) => String(c ?? '').trim()).filter(Boolean);
  const out = [];
  for (let i = 0; i < names.length;) {
    let j = names.length;
    while (j > i + 1 && !isOneAct(names.slice(i, j).join(' '))) j--;
    if (j > i + 1) {
      out.push(BY_KEY.get(artistKey(names.slice(i, j).join(' '))));
      i = j;
    } else {
      out.push(names[i]);
      i++;
    }
  }
  return out;
}
