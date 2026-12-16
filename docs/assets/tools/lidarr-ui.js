// /lidarr-list: a playlist file read in the browser, and Lidarr's "Custom List" made from it: the artists of its
// songs, or of its albums, by MusicBrainz id. The ids are asked of musicbrainz.org from here (lidarr.js), one request
// a second, and only when the visitor presses the button: artist names, album titles and ISRCs go to MusicBrainz and
// nowhere else. Nothing is stored.
import { strings, fmt, num, el, save } from './ui.js';
import { listDrop, count } from './list-ui.js';
import { safeName } from './playlist.js';
import {
  MusicBrainz, lookUp, tally, lidarrText, wantedArtists, wantedAlbums, estimateSeconds,
} from './lidarr.js';

const T = strings.lidarr;
const root = document.getElementById('lidarr-tool');
const $ = (sel) => root.querySelector(sel);
const job = $('.ld-job'), result = $('.ld-result'), go = $('.ld-go'), progressBox = $('.ld-progress');
const mb = new MusicBrainz();
const ARTIST_URL = 'https://musicbrainz.org/artist/', GROUP_URL = 'https://musicbrainz.org/release-group/';

let list = null, mode = 'artists', wants = [], run = null, controller = null;
const unticked = new Set();   // what the visitor took off the list, by want key

const albumsMode = () => mode === 'albums';
const nameOf = (want) => (albumsMode() ? want.names[0] + ' - ' + want.album : want.names[0]);

function minutes(seconds) { return Math.max(1, Math.ceil(seconds / 60)); }
function timeText(n) {
  const [low, high] = estimateSeconds(n);
  if (high <= 60) return T.under_minute;
  return minutes(low) === minutes(high) ? fmt(T.about, { m: num(minutes(high)) }) : fmt(T.about_range, { a: num(minutes(low)), b: num(minutes(high)) });
}

/** What the file would ask: how many, how long it takes. */
function plan() {
  wants = albumsMode() ? wantedAlbums(list.tracks) : wantedArtists(list.tracks);
  run = null;
  result.hidden = true;
  $('.ld-plan').textContent = wants.length
    ? fmt(albumsMode() ? T.plan_albums : T.plan_artists, { n: num(wants.length), time: timeText(wants.length) })
    : albumsMode() ? T.no_albums : T.no_artists;
  go.disabled = !wants.length;
  go.textContent = T.go;
}

function show(file) {
  list = file;
  mode = 'artists';
  for (const input of root.querySelectorAll('input[name="ld-mode"]')) input.checked = input.value === mode;
  $('.ld-name').textContent = file.name;
  $('.ld-meta').textContent = count(strings.songs_n, file.tracks.length);
  unticked.clear();
  plan();
  job.hidden = false;
  job.scrollIntoView({ block: 'nearest' });
}

// ---------------------------------------------------------------- the lookup

function step({ done, total, want }) {
  progressBox.querySelector('progress').value = total ? done / total : 0;
  progressBox.querySelector('.tool-progress-text').textContent = want ? fmt(T.progress, { done: num(done + 1), total: num(total), name: nameOf(want) }) : '';
}

async function start() {
  if (controller || !wants.length) return;
  controller = new AbortController();
  go.disabled = true;
  progressBox.hidden = false;
  for (const input of root.querySelectorAll('input[name="ld-mode"]')) input.disabled = true;
  const ask = albumsMode() ? (w, o) => mb.resolveAlbum(w, o) : (w, o) => mb.resolveArtist(w, o);
  try {
    run = await lookUp(wants, ask, { signal: controller.signal, onStep: step });
    go.textContent = run.stopped || tally(run, wants.length).failed ? T.go_again : T.go;
    draw();
  } catch (e) {
    console.error(e);
    $('.tool-errors').append(el('p', { text: T.err_lookup }));
  } finally {
    controller = null;
    progressBox.hidden = true;
    go.disabled = false;
    for (const input of root.querySelectorAll('input[name="ld-mode"]')) input.disabled = false;
  }
}

$('.ld-cancel').addEventListener('click', () => { if (controller) controller.abort(); });
go.addEventListener('click', start);

// ---------------------------------------------------------------- the result

const link = (href, text) => el('a', { href, target: '_blank', rel: 'noopener', text });

/** The artists that go into the list: the ticked ones that were found. */
function picks() {
  return run.results.filter((r) => r.status === 'found' && !unticked.has(r.want.key))
    .map((r) => (albumsMode() ? { id: r.artistId, name: r.artistName } : { id: r.id, name: r.name || r.want.names[0] }));
}

/** [text] on [button] for a moment, then its own label again (also when it is pressed again meanwhile). */
const timers = new WeakMap();
function flash(button, text) {
  if (!button.dataset.label) button.dataset.label = button.textContent;
  button.textContent = text;
  clearTimeout(timers.get(button));
  timers.set(button, setTimeout(() => { button.textContent = button.dataset.label; }, 1600));
}

function refresh() {
  const n = new Set(picks().map((p) => p.id)).size;
  $('.ld-picked').textContent = n ? count(T.picked, n) : T.none_picked;
  for (const b of root.querySelectorAll('.ld-save, .ld-copy')) b.disabled = !n;
}

function draw() {
  const t = tally(run, wants.length);
  const found = run.results.filter((r) => r.status === 'found');
  const lines = [fmt(albumsMode() ? T.found_albums : T.found_artists, { found: num(t.found), n: num(wants.length) })];
  if (run.stopped === 'cancelled') lines.push(count(T.left, t.left));
  if (run.stopped === 'down') lines.push(T.down, count(T.left, t.left));
  $('.ld-summary').textContent = lines.join(' ');

  $('.ld-list').replaceChildren(...found.map((r) => {
    const box = el('input', { type: 'checkbox', checked: !unticked.has(r.want.key), onchange: (e) => {
      if (e.target.checked) unticked.delete(r.want.key); else unticked.add(r.want.key);
      refresh();
    } });
    const text = el('span', { class: 't' });
    if (albumsMode()) {
      text.append(el('b', { text: r.title }), ' ', el('small', { text: '· ' + r.artistName + (r.type ? ' · ' + r.type : '') + ' · ' }), link(GROUP_URL + r.id, T.on_mb));
    } else {
      text.append(el('b', { text: r.name || r.want.names[0] }), ' ', el('small', { text: '· ' + T.by[r.by] + ' · ' }), link(ARTIST_URL + r.id, T.on_mb));
    }
    return el('li', {}, el('label', { class: 'tool-chk' }, box, text, el('span', { class: 'n', text: count(strings.songs_n, r.want.songs) })));
  }));

  const rest = run.results.filter((r) => r.status !== 'found');
  const details = $('.ld-rest');
  details.hidden = !rest.length;
  details.querySelector('summary').textContent = fmt(T.rest_h, { n: num(rest.length) });
  details.querySelector('ul').replaceChildren(...rest.map((r) => el('li', {}, el('span', { text: nameOf(r.want) }), el('small', { class: 'tool-muted', text: ' · ' + T.why[r.status] }))));

  const albums = $('.ld-albums');
  albums.hidden = !albumsMode() || !found.length;
  result.hidden = false;
  refresh();
  result.scrollIntoView({ block: 'nearest' });
}

$('.ld-save').addEventListener('click', () => {
  save(new Blob([lidarrText(picks())], { type: 'application/json;charset=utf-8' }), fmt(T.file, { name: safeName(list.base) }));
});

/** Puts [text] on the clipboard and says so on [button] (the browser may refuse: then it says that). */
async function copyText(button, text) {
  try {
    await navigator.clipboard.writeText(text);
    flash(button, T.copied);
  } catch (err) { flash(button, T.copy_failed); }
}
$('.ld-copy').addEventListener('click', (e) => copyText(e.currentTarget, lidarrText(picks())));
$('.ld-copy-albums').addEventListener('click', (e) => {
  const lines = run.results.filter((r) => r.status === 'found' && !unticked.has(r.want.key)).map((r) => `${r.artistName} - ${r.title}  ${GROUP_URL}${r.id}`);
  copyText(e.currentTarget, lines.join('\n') + '\n');
});

for (const input of root.querySelectorAll('input[name="ld-mode"]')) {
  input.addEventListener('change', () => {
    if (!input.checked) return;
    mode = input.value;
    unticked.clear();
    plan();
  });
}

listDrop(root, (lists) => show(lists[0]), { max: 1 });
