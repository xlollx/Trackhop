// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { ACTS, actKey, isOneAct } from './acts.js';
import { splitArtists } from './playlist.js';

test('acts: a name is compared without capitals, accents, "the", a "feat." tail and the "&"', () => {
  assert.equal(actKey('Earth, Wind & Fire'), actKey('EARTH WIND AND FIRE'));
  assert.equal(actKey('Chitãozinho & Xororó'), 'chitaozinho and xororo');
  assert.equal(actKey('The Beatles'), 'beatles');
  assert.equal(actKey('Beatles, The'), 'beatles');
  assert.equal(actKey('AC/DC'), 'ac dc');
  assert.equal(actKey('Simon & Garfunkel feat. Paul McCartney'), actKey('Simon & Garfunkel'));
  assert.ok(isOneAct('simon and garfunkel'));
  assert.ok(isOneAct('Earth Wind & Fire'));
  assert.ok(isOneAct('Dan + Shay'));
  assert.ok(isOneAct('Tyler, the Creator'));
  assert.ok(!isOneAct('Drake'));
  assert.ok(!isOneAct('Simon'));
  assert.ok(!isOneAct(''));
  assert.ok(!isOneAct(null));
});

test('acts: the spellings are all different acts', () => {
  assert.equal(new Set(ACTS.map(actKey)).size, ACTS.length);
});

test('acts: the file readers keep every act whole, alone or with others, and still split the names around it', () => {
  for (const act of ACTS) assert.deepEqual(splitArtists(act), [act], act);
  for (const act of ACTS) assert.deepEqual(splitArtists(act + ', Paul McCartney'), [act, 'Paul McCartney'], act);
  for (const act of ACTS) assert.deepEqual(splitArtists('Paul McCartney; ' + act), ['Paul McCartney', act], act);
  // the longest act wins, and a name that is not one stays its own
  assert.deepEqual(splitArtists('Crosby, Stills, Nash & Young'), ['Crosby, Stills, Nash & Young']);
  assert.deepEqual(splitArtists('Crosby, Stills & Nash, Neil Young'), ['Crosby, Stills & Nash', 'Neil Young']);
  assert.deepEqual(splitArtists('Hall & Oates, Sam & Dave'), ['Hall & Oates', 'Sam & Dave']);
  assert.deepEqual(splitArtists('Garfunkel & Simon'), ['Garfunkel', 'Simon']);
  // a band told by its "& The …" is one act too
  assert.deepEqual(splitArtists('Nick Cave & The Bad Seeds'), ['Nick Cave & The Bad Seeds']);
  assert.deepEqual(splitArtists('Bob Marley & the Wailers, Lauryn Hill'), ['Bob Marley & the Wailers', 'Lauryn Hill']);
  assert.deepEqual(splitArtists('Drake, The Weeknd'), ['Drake', 'The Weeknd']);
});
