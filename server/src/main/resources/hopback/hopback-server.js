// One Hopback's page on Trackhop Desktop and Docker (WrappedWeb.kt, HopbackStoryWeb.kt): its story, from the model
// the page carries. Without this script the page shows its plain list. The covers' addresses are this server's
// own ("cover/3" under the page's address): their colours can be read and they go into a saved picture.
import { mount } from './hopback-story.js';

const box = document.getElementById('hb-story');
const data = document.getElementById('hb-model');
const base = document.getElementById('hb-base');
if (box && data && base) {
  const m = JSON.parse(data.textContent);
  const at = (u) => (u ? new URL(u, base.href).href : null);
  for (const a of m.topArtists || []) a.cover = at(a.cover);
  for (const s of m.topSongs || []) s.cover = at(s.cover);
  m.covers = (m.covers || []).map(at).filter(Boolean);
  document.documentElement.classList.add('hb-js');
  mount(box, m, { strings: m.strings || {}, lang: document.documentElement.lang || 'en', sample: true });
}
