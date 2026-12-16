// /text-to-playlist: a list typed or pasted as text, read line by line (textlist.js) into rows the visitor can
// correct, and written as a playlist file. This script makes no request and stores nothing.
import { parseList, artistsOf, statusOf, rowTracks } from './textlist.js';
import { strings, fmt, num, el } from './ui.js';
import { saveRow, count, icon } from './list-ui.js';

const T = strings.text;
const root = document.getElementById('text-tool');
const $ = (sel) => root.querySelector(sel);
const area = $('.tx-text'), nameInput = $('.tx-name-in'), result = $('.tx-result'), box = $('.tx-rows');
const LIMIT = 500;

let rows = [], skipped = 0, order = 'artist-title', all = false, only = false, timer = 0;
// What the visitor changed, by line (and which of identical lines): it stays while the text is edited around it.
const edits = new Map(), removed = new Set();

function parse() {
  const r = parseList(area.value, { order });
  const seen = new Map();
  skipped = r.skipped;
  rows = r.rows.map((row) => {
    const k = seen.get(row.line) || 0;
    seen.set(row.line, k + 1);
    return { ...row, key: row.line + '\u0000' + k };
  }).filter((row) => !removed.has(row.key)).map((row) => {
    const e = edits.get(row.key);
    return e ? { ...row, title: e.title, artists: e.artists, artistCredit: e.artistCredit, edited: true } : row;
  });
  all = false;
  draw();
}

function counts() {
  const c = { guess: 0, fix: 0, songs: 0 };
  for (const r of rows) {
    const s = statusOf(r);
    if (s !== 'ok') c[s]++;
    if (r.title.trim()) c.songs++;
  }
  return c;
}

function summary() {
  const c = counts();
  $('.tx-summary').textContent = rows.length
    ? [count(strings.songs_n, c.songs), c.guess ? count(T.to_check, c.guess) : '', c.fix ? count(T.to_fix, c.fix) : ''].filter(Boolean).join(' · ')
    : T.none;
  $('.tx-skipped').textContent = skipped ? count(T.skipped, skipped) : '';
  $('.tx-only-label').hidden = !(c.guess || c.fix);
  download.button.disabled = !c.songs;
  if (only && !(c.guess || c.fix)) { only = false; $('.tx-only').checked = false; }
}

function rowEl(r) {
  const status = el('span', { class: 'tx-status' });
  const line = el('div', { class: 'tx-row' });
  const paint = () => {
    const s = statusOf(r);
    status.className = 'tx-status ' + s;
    status.textContent = T.status[s];
    line.dataset.status = s;
  };
  const changed = () => {
    r.edited = true;
    edits.set(r.key, { title: r.title, artists: r.artists, artistCredit: r.artistCredit });
    paint();
    summary();
  };
  // The artist as it was typed ("Drake feat. Rihanna"): what the file gets.
  const artist = el('input', { class: 'tx-artist', value: r.artistCredit || r.artists.join('; '), placeholder: T.artist, 'aria-label': fmt(T.artist_of, { n: num(r.n) }),
    oninput: (e) => { const who = artistsOf(e.target.value); r.artists = who.artists; r.artistCredit = who.artistCredit; changed(); } });
  const title = el('input', { class: 'tx-title', value: r.title, placeholder: T.title, 'aria-label': fmt(T.title_of, { n: num(r.n) }),
    oninput: (e) => { r.title = e.target.value; changed(); } });
  const remove = el('button', { type: 'button', class: 'mg-btn', 'aria-label': fmt(T.remove, { n: num(r.n) }), title: fmt(T.remove, { n: num(r.n) }),
    onclick: () => { removed.add(r.key); rows = rows.filter((x) => x !== r); draw(); } }, icon('M6 6l12 12M18 6L6 18'));
  line.append(el('span', { class: 'n', text: String(r.n) }), artist, title, status, remove);
  paint();
  return line;
}

function draw() {
  result.hidden = !area.value.trim();
  if (result.hidden) return;
  summary();
  const list = only ? rows.filter((r) => statusOf(r) !== 'ok') : rows;
  const shown = all ? list : list.slice(0, LIMIT);
  box.replaceChildren(...shown.map(rowEl));
  const more = $('.tx-more');
  more.hidden = shown.length >= list.length;
  more.textContent = fmt(T.show_all, { n: num(list.length) });
}

const download = saveRow($('.tx-save'), {
  label: T.download,
  tracks: () => rowTracks(rows),
  name: () => nameInput.value.trim() || T.default_name,
});
nameInput.placeholder = T.default_name;
area.placeholder = T.placeholder;

area.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(parse, 200); });
for (const input of root.querySelectorAll('input[name="tx-order"]')) {
  input.addEventListener('change', () => { order = input.value; parse(); });
}
$('.tx-only').addEventListener('change', (e) => { only = e.target.checked; all = false; draw(); });
$('.tx-more').addEventListener('click', () => { all = true; draw(); });
