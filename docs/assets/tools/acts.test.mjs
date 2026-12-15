// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { ACTS, artistKey, isOneAct, regroup } from './acts.js';
import { splitArtists } from './playlist.js';

test('acts: a name is compared without capitals, accents, "the", "&" and "and"', () => {
  assert.equal(artistKey('Earth, Wind & Fire'), artistKey('EARTH WIND AND FIRE'));
  assert.equal(artistKey('Beyoncé'), artistKey('beyonce'));
  assert.equal(artistKey('The Beatles'), 'beatles');
  assert.ok(isOneAct('simon and garfunkel'));
  assert.ok(isOneAct('Earth Wind & Fire'));
  assert.ok(!isOneAct('Drake'));
  assert.ok(!isOneAct(''));
});

test('regroup: the pieces of a known act the reader split are one name again, as it is spelled', () => {
  assert.deepEqual(regroup(['Simon', 'Garfunkel']), ['Simon & Garfunkel']);
  assert.deepEqual(regroup(['Earth', 'Wind', 'Fire']), ['Earth, Wind & Fire']);
  assert.deepEqual(regroup(['AC', 'DC']), ['AC/DC']);
  assert.deepEqual(regroup(['Tyler', 'The Creator']), ['Tyler, The Creator']);
  assert.deepEqual(regroup(['years', 'YEARS']), ['Years & Years']);
  assert.deepEqual(regroup(['Zé Neto', 'Cristiano']), ['Zé Neto & Cristiano']);
});

test('regroup: an act among other names, before or after, and the longest act wins', () => {
  assert.deepEqual(regroup(['Simon', 'Garfunkel', 'Paul McCartney']), ['Simon & Garfunkel', 'Paul McCartney']);
  assert.deepEqual(regroup(['Paul McCartney', 'Simon', 'Garfunkel']), ['Paul McCartney', 'Simon & Garfunkel']);
  assert.deepEqual(regroup(['Hall', 'Oates', 'Sam', 'Dave']), ['Hall & Oates', 'Sam & Dave']);
  assert.deepEqual(regroup(['Crosby', 'Stills', 'Nash', 'Young']), ['Crosby, Stills, Nash & Young']);
  assert.deepEqual(regroup(['Crosby', 'Stills', 'Nash']), ['Crosby, Stills & Nash']);
  assert.deepEqual(regroup(['Crosby', 'Stills', 'Nash', 'Neil Young']), ['Crosby, Stills & Nash', 'Neil Young']);
});

test('regroup: what is not a known act is left as it is, in order', () => {
  assert.deepEqual(regroup(['Drake', 'The Weeknd']), ['Drake', 'The Weeknd']);
  assert.deepEqual(regroup(['Nick Cave', 'The Bad Seeds']), ['Nick Cave', 'The Bad Seeds']);
  assert.deepEqual(regroup(['Simon & Garfunkel']), ['Simon & Garfunkel']);
  assert.deepEqual(regroup(['Simon and Garfunkel']), ['Simon and Garfunkel']);
  assert.deepEqual(regroup(['Radiohead']), ['Radiohead']);
  assert.deepEqual(regroup(['Garfunkel', 'Simon']), ['Garfunkel', 'Simon']);
  assert.deepEqual(regroup(['Simon', 'Paul McCartney', 'Garfunkel']), ['Simon', 'Paul McCartney', 'Garfunkel']);
});

test('regroup: blanks go, spaces are trimmed, nothing is nothing', () => {
  assert.deepEqual(regroup([' Simon ', '', 'Garfunkel ']), ['Simon & Garfunkel']);
  assert.deepEqual(regroup([' ', '']), []);
  assert.deepEqual(regroup([]), []);
  assert.deepEqual(regroup(undefined), []);
  assert.deepEqual(regroup(null), []);
  const names = ['Simon', 'Garfunkel'];
  regroup(names);
  assert.deepEqual(names, ['Simon', 'Garfunkel'], 'the list given is not changed');
});

test('regroup: every act, split by the file readers, comes back as it was spelled', () => {
  for (const act of ACTS) assert.deepEqual(regroup(splitArtists(act)), [act], act);
  // and written once more it stays
  for (const act of ACTS) assert.deepEqual(regroup(regroup(splitArtists(act))), [act], act);
});

test('acts: the spellings are all different acts', () => {
  assert.equal(new Set(ACTS.map(artistKey)).size, ACTS.length);
});
