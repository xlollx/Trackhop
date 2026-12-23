// /merge: several playlist files read in the browser, joined in order into one list without the songs that
// are in it twice (merge.js, which matches as /duplicates does) and written as one file. This script makes
// no request and stores nothing.
import { label } from './match.js';
import { sameOutput } from './files.js';
import { mergeLists } from './merge.js';
import { strings, fmt, num, el } from './ui.js';
import { listDrop, saveRow, count, icon } from './list-ui.js';

const T = strings.merge;
const root = document.getElementById('merge-tool');
const result = root.querySelector('.mg-result');
const nameInput = root.querySelector('.mg-name-in');
const SHOWN = 300;

let files = [];       // [{ name, base, tracks, format }], in the order they are merged
let row = null;       // the download row
let current = null;   // what mergeLists made of them

const iconButton = (text) => el('button', { type: 'button', class: 'mg-btn', 'aria-label': text, title: text });

function move(i, by) {
  const j = i + by;
  if (j < 0 || j >= files.length) return;
  [files[i], files[j]] = [files[j], files[i]];
  render();
}

function render() {
  result.hidden = !files.length;
  if (!files.length) return;
  const merged = (current = mergeLists(files.map((f) => ({ name: f.name, tracks: f.tracks }))));

  root.querySelector('.mg-files').replaceChildren(...files.map((f, i) => {
    const c = merged.counts[i];
    const up = iconButton(T.up), down = iconButton(T.down), rm = iconButton(fmt(T.remove, { name: f.name }));
    up.append(icon('M12 19V6M6 12l6-6 6 6'));
    down.append(icon('M12 5v13M6 12l6 6 6-6'));
    rm.append(icon('M6 6l12 12M18 6L6 18'));
    up.disabled = i === 0;
    down.disabled = i === files.length - 1;
    up.onclick = () => move(i, -1);
    down.onclick = () => move(i, 1);
    rm.onclick = () => { files.splice(i, 1); render(); };
    return el('li', { class: 'mg-file' },
      el('span', { class: 'n', text: String(i + 1) }),
      el('span', { class: 't' }, el('b', { text: f.name }),
        el('small', { text: ' · ' + fmt(T.file_meta, { songs: count(strings.songs_n, c.songs), kept: num(c.kept), left: num(c.dropped) }) })),
      el('span', { class: 'mg-btns' }, up, down, rm));
  }));

  const dropped = merged.dropped;
  root.querySelector('.mg-summary').textContent = count(T.total, merged.tracks.length)
    + ' ' + (dropped.length ? count(T.dropped_n, dropped.length) : files.length > 1 ? T.none : T.none_one);
  const details = root.querySelector('.mg-dropped');
  details.hidden = !dropped.length;
  details.querySelector('summary').textContent = T.dropped_h;
  const place = (n, from) => fmt(T.position, { n: num(n), file: files[from].name });
  const items = dropped.slice(0, SHOWN).map((d) => el('li', {},
    el('span', { class: 't', text: label(d.track) },
      el('small', { text: ' · ' + place(d.at, d.from) + ' · ' + fmt(T.same_as, { place: place(d.of.at, d.of.from) }) + ' · ' + (d.why === 'isrc' ? T.why_isrc : T.why_same) }))));
  if (dropped.length > SHOWN) items.push(el('li', { class: 'tool-muted', text: fmt(T.more, { n: num(dropped.length - SHOWN) }) }));
  details.querySelector('.mg-dropped-list').replaceChildren(...items);
  if (row) row.button.disabled = !merged.tracks.length;
}

row = saveRow(root.querySelector('.mg-save'), {
  label: T.download,
  tracks: () => current.tracks,
  name: () => nameInput.value.trim() || T.default_name,
});
nameInput.placeholder = T.default_name;
root.querySelector('.mg-clear').onclick = () => { files = []; render(); };

listDrop(root, (lists) => {
  if (!files.length) row.set(sameOutput(lists[0].format));
  files.push(...lists);
  render();
  result.scrollIntoView({ block: 'nearest' });
});
