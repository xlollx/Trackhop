// trackhop.org/wishlist: a wish list of records read from the address, or made by hand (wishlist.js, wishlist-words.js).
import { read, write, clean, fromLines, places, FORMATS, MAX_FRAGMENT, MAX_FIELD, MAX_RECORDS } from './wishlist.js';
import { WORDS } from './wishlist-words.js';

const T = WORDS[document.documentElement.lang] || WORDS.en;
const fmt = (s, v) => s.replace(/\{(\w+)\}/g, (_, k) => v[k]);

/** An element with its attributes and children; text is always text. */
function el(tag, attrs = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) if (k.startsWith('on')) e.addEventListener(k.slice(2), v); else if (v != null) e.setAttribute(k, v);
  e.append(...kids.filter((k) => k != null));
  return e;
}
const word = (f) => T[f] || f;
const about = (r) => [r.format.split(', ').map(word).join(', '), r.year].filter(Boolean).join(' · ');

function heading(kicker, title, sub) {
  document.getElementById('kicker').textContent = kicker;
  document.getElementById('title').textContent = title;
  document.getElementById('sub').textContent = sub;
  document.title = title + ' · Trackhop';
}

const row = (r, end) => el('li', {}, el('div', { class: 't' }, el('b', {}, r.title), r.artist ? el('span', {}, r.artist) : null, about(r) ? el('span', {}, about(r)) : null, r.note ? el('span', { class: 'nt' }, r.note) : null), end);

function show(app, d) {
  heading(T.kicker, d.name || T.mine, d.parts > 1 ? fmt(T.part, { a: d.first, b: d.first + d.records.length - 1, n: d.total, p: d.part, q: d.parts }) : fmt(T.count, { n: d.records.length }));
  app.replaceChildren(
    el('ol', { class: 'wl' }, ...d.records.map((r) => row(r, el('div', { class: 'where' },
      ...places(r).map(([name, href]) => el('a', { href, target: '_blank', rel: 'noopener noreferrer', 'aria-label': `${name}: ${r.title}` }, name)))))),
    el('p', { class: 'note' }, T.gift),
    el('div', { class: 'actions' },
      el('button', { class: 'button-dl', type: 'button', onclick: () => edit(app, d.name, d.records) }, T.edit),
      el('button', { class: 'button-dl ghost', type: 'button', onclick: () => { history.pushState(null, '', location.pathname); edit(app, '', []); } }, T.own)));
}

function edit(app, listName, given) {
  heading(T.kicker, T.title, T.lead);
  let records = [...given];
  const field = (label, input) => el('label', {}, label, input);
  const input = (more = {}) => el('input', { type: 'text', maxlength: MAX_FIELD, autocomplete: 'off', ...more });
  const name = input({ placeholder: T.mine }), title = input({ required: '' }), artist = input(), note = input();
  name.value = listName;
  const format = el('select', {}, el('option', { value: '' }, T.any), ...FORMATS.map((f) => el('option', { value: f }, word(f))));
  const lines = el('textarea', { spellcheck: 'false', 'aria-label': T.lines, placeholder: T.lines });
  const list = el('ol', { class: 'wl' }), said = el('p', { role: 'status' }), size = el('p', { class: 'lim' });
  const link = el('input', { type: 'text', readonly: '', 'aria-label': T.link, onfocus: () => link.select() });
  const copy = el('button', { class: 'button-dl', type: 'button' }, T.copy);
  const send = navigator.share ? el('button', { class: 'button-dl ghost', type: 'button' }, T.send) : null;
  const pack = (rs) => write(name.value || T.mine, rs);

  let turn = 0;
  async function draw() {
    const mine = ++turn, frag = records.length ? await pack(records) : '';
    if (mine !== turn) return;
    list.replaceChildren(...records.map((r, i) => row(r, el('button', { class: 'x', type: 'button', 'aria-label': fmt(T.remove, { t: r.title }), title: fmt(T.remove, { t: r.title }),
      onclick: () => { records.splice(i, 1); said.textContent = ''; draw().then(() => (list.querySelectorAll('.x')[Math.min(i, records.length - 1)] || title).focus()); } }, '×'))));
    const over = frag.length > MAX_FRAGMENT;
    // The address holds the list being made: a reload or the browser's history finds it again, and nothing is stored.
    history.replaceState(null, '', location.pathname + (frag && !over ? '#' + frag : ''));
    link.value = frag && !over ? location.origin + location.pathname + '#' + frag : '';
    copy.disabled = !link.value;
    if (send) send.disabled = !link.value;
    size.textContent = records.length ? fmt(T.count, { n: records.length }) + ' · ' + fmt(T.size, { n: frag.length, m: MAX_FRAGMENT }) : T.empty;
    size.classList.toggle('over', over);
  }
  /** As many of [more] as the link has room for, said when some stay out. */
  async function add(more) {
    let fits = 0, no = Math.min(more.length, MAX_RECORDS - records.length) + 1;
    while (no - fits > 1) { const n = (fits + no) >> 1; if ((await pack([...records, ...more.slice(0, n)])).length <= MAX_FRAGMENT) fits = n; else no = n; }
    records = [...records, ...more.slice(0, fits)];
    said.textContent = fits < more.length ? fmt(T.full, { k: more.length - fits }) : '';
    await draw();
    return more.slice(fits);
  }
  name.addEventListener('input', draw);
  copy.addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(link.value); } catch { link.select(); document.execCommand('copy'); }
    copy.textContent = T.copied;
    setTimeout(() => { copy.textContent = T.copy; }, 2000);
  });
  if (send) send.addEventListener('click', () => navigator.share({ title: name.value || T.mine, url: link.value }).catch(() => {}));

  app.replaceChildren(el('div', { class: 'ed' },
    el('div', { class: 'card ed' }, field(T.name, name),
      el('form', { onsubmit: async (e) => {
        e.preventDefault();
        const r = { title: clean(title.value), artist: clean(artist.value), format: format.value, year: '', release: '', note: clean(note.value) };
        if (!r.title || (await add([r])).length) return;
        title.value = artist.value = note.value = '';
        title.focus();
      } }, field(T.record, title), field(T.artist, artist), field(T.format, format), field(T.note, note), el('button', { class: 'button-dl' }, T.add)),
      el('details', {}, el('summary', {}, T.several), el('div', { class: 'ed' }, lines, el('div', {}, el('button', { class: 'button-dl ghost', type: 'button', onclick: async () => {
        const left = await add(fromLines(lines.value).map((r) => ({ ...r, format: '', year: '', release: '', note: '' })));
        lines.value = left.map((r) => (r.artist ? r.artist + ' - ' : '') + r.title).join('\n');
      } }, T.add)))),
      said),
    list,
    el('div', { class: 'card ed lk' }, field(T.link, link), size, el('div', { class: 'actions' }, copy, send), el('p', { class: 'lim' }, T.limits))));
  return draw();
}

export async function start(app) {
  document.getElementById('privacy').textContent = T.privacy;
  const fail = (words) => { heading(T.kicker, 'Trackhop', ''); app.replaceChildren(el('div', { class: 'card' }, words)); };
  if (typeof DecompressionStream === 'undefined' || typeof CompressionStream === 'undefined') return fail(T.old);
  const fragment = location.hash.slice(1);
  if (!fragment) return edit(app, '', []);
  try { show(app, await read(fragment)); } catch { fail(T.bad); }
}
