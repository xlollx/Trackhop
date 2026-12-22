// node --test docs/assets/tools/*.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { relayTarget } from './oauth-return.js';

const state = (address) => 'r4nd0m.' + Buffer.from(address).toString('base64url');
const home = (address) => relayTarget(state(address))?.home;

test('an address at home gets the answer at once', () => {
  for (const a of ['http://192.168.1.10:8080', 'http://10.0.0.5', 'http://172.16.0.2:8080', 'http://172.31.9.9', 'http://100.101.2.3:8080',
    'http://169.254.7.7', 'http://nas:8080', 'http://nas.local:8080', 'http://trackhop.lan', 'http://music.home.arpa', 'http://[fd12:3456::1]:8080',
    'http://[fe80::1]', 'http://192.168.1.10:8080/trackhop']) {
    assert.equal(home(a + '/callback'), true, a);
  }
  assert.equal(relayTarget(state('http://192.168.1.10:8080/callback')).url, 'http://192.168.1.10:8080/callback');
});

test('any other host is asked about first', () => {
  for (const a of ['http://evil.example', 'http://8.8.8.8', 'http://172.32.0.1', 'http://100.128.0.1', 'http://192.168.1.10.evil.example',
    'http://nas.local.evil.example', 'http://evil.example.', 'http://134744072', 'http://[2001:db8::1]', 'http://[fc::1]', 'http://nas.localx.com']) {
    assert.equal(home(a + '/callback'), false, a);
  }
});

test('what is no Trackhop callback gets nothing', () => {
  for (const a of ['https://evil.example/callback', 'http://u:p@192.168.1.10/callback', 'http://192.168.1.10/callback?x=1', 'http://192.168.1.10/callback#x',
    'http://192.168.1.10/other', 'javascript:alert(1)//callback', 'ftp://192.168.1.10/callback', 'not an address']) {
    assert.equal(relayTarget(state(a)), null, a);
  }
  for (const s of ['', null, 'plain', 'x.', 'x.%%%']) assert.equal(relayTarget(s), null, String(s));
});
