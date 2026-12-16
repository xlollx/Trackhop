// Acts whose name reads as several artists: an "&", a comma or a slash in it ("Simon & Garfunkel", "Earth, Wind & Fire",
// "AC/DC", "Tyler, The Creator"). The playlist readers never split one of them (splitArtists in playlist.js), as the app's
// own reader does not (Matcher.kt's list of bands). No import: playlist.js loads this, and match.js loads playlist.js.

/**
 * A name as the list compares it, as the app's normalizeArtist does: capitals, accents, a "feat." tail, "&" or "+" for
 * "and", punctuation and a leading "the" aside.
 */
export function actKey(s) {
  return String(s ?? '').normalize('NFD').replace(/\p{Mn}+/gu, '').toLowerCase()
    .replace(/\s+(?:feat\.?|ft\.?|featuring|vs\.?)\s+.*$/u, ' ').replace(/,\s*the\s*$/, '')
    .replace(/[&+]/g, ' and ').replace(/\$/g, 's').replace(/[’'`´]/g, '')
    .replace(/[^\p{L}\p{N}]+/gu, ' ').trim().replace(/^the /, '');
}

/**
 * The acts, in their own spelling: the app's list of bands it never splits (Matcher.kt). A band told by its "& The ..."
 * ("Nick Cave & The Bad Seeds") is not here: the readers keep those whole by that rule.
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
  'Tyler, The Creator', 'AC/DC',
];

const KEYS = new Set(ACTS.map(actKey));

/** Whether [name], written however the capitals, the accents and the "&" go, is one of the acts. */
export const isOneAct = (name) => KEYS.has(actKey(name));
