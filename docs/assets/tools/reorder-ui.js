// /reorder: a playlist file read in the browser, its songs put in another order (reorder.js) and the file
// written again. This script makes no request and stores nothing.
import { artistLine } from './playlist.js';
import { sameOutput } from './files.js';
import { reorder, ORDERS, hasDates, datedCount } from './reorder.js';
import { strings, fmt, num, el } from './ui.js';
import { listDrop, saveRow, count } from './list-ui.js';

const T = strings.reorder;
const root = document.getElementById('reorder-tool');
const result = root.querySelector('.ro-result');
const PREVIEW = 100;
const DATED = new Set(['added-old', 'added-new']);

let current = null, order = 'title-az';

const day = (ms) => new Date(ms).toLocaleDateString(strings.lang, { year: 'numeric', month: 'short', day: 'numeric', timeZone: 'UTC' });

function preview() {
  const { ordered } = current;
  const dated = DATED.has(order);
  const rows = ordered.slice(0, PREVIEW).map((t) => el('li', {},
    el('span', { class: 't', text: t.title },
      t.artists.length ? el('small', { text: ' · ' + artistLine(t) }) : null),
    dated ? el('span', { class: 'n', text: t.addedAt != null ? day(t.addedAt) : T.no_date }) : null));
  root.querySelector('.ro-list').replaceChildren(...rows);
  root.querySelector('.ro-first').textContent = ordered.length > PREVIEW ? fmt(T.first_n, { n: num(PREVIEW), total: num(ordered.length) }) : '';
}

function apply() {
  current.ordered = reorder(current.list.tracks, order, { locale: strings.lang });
  root.querySelector('.ro-again').hidden = order !== 'shuffle';
  preview();
}

function show(list) {
  const total = list.tracks.length;
  const dates = hasDates(list.tracks), undated = total - datedCount(list.tracks);
  current = { list, ordered: list.tracks };
  order = 'title-az';
  root.querySelector('.ro-name').textContent = list.name;
  root.querySelector('.ro-meta').textContent = count(strings.songs_n, total);
  const choices = root.querySelector('.ro-orders');
  choices.replaceChildren(el('legend', { text: T.order }),
    ...ORDERS.map((o) => el('label', { class: 'ro-order' },
      el('input', { type: 'radio', name: 'ro-order', value: o, checked: o === order, disabled: DATED.has(o) && !dates, onchange: () => { order = o; apply(); } }),
      el('span', { text: T.orders[o] }))));
  root.querySelector('.ro-note').textContent = !dates ? T.no_dates : undated ? count(T.some_undated, undated) : '';
  const again = root.querySelector('.ro-again');
  again.textContent = T.shuffle_again;
  again.onclick = apply;
  const row = saveRow(root.querySelector('.ro-save'), {
    start: sameOutput(list.format), label: T.download, suffix: ' - ' + T.suffix,
    tracks: () => current.ordered, name: () => current.list.base,
  });
  row.button.disabled = !total;
  apply();
  result.hidden = false;
  result.scrollIntoView({ block: 'nearest' });
}

listDrop(root, (lists) => show(lists[0]), { max: 1 });
