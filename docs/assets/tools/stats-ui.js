// /stats: a playlist file read in the browser, what it holds worked out (stats.js) and a card to share
// drawn on a canvas (card.js, as /hopback does). This script makes no request and stores nothing.
import { safeName } from './playlist.js';
import { playlistStats, clock } from './stats.js';
import { drawCard, cardBlob, LOOKS } from './card.js';
import { strings, fmt, num, el, save } from './ui.js';
import { listDrop, count } from './list-ui.js';

const T = strings.stats;
const root = document.getElementById('stats-tool');
const $ = (sel) => root.querySelector(sel);
const part = (name) => $('[data-t="' + name + '"]');
const cards = { story: $('[data-card="story"]'), square: $('[data-card="square"]') };
const story = $('.wr-story');

let shown = null, look = 'beam';

/** 3 661 000 ms as "1 h 1 min", 40 000 as "0:40". */
function span(ms) {
  if (ms < 60000) return clock(ms);
  const m = Math.round(ms / 60000);
  return m >= 60 ? fmt(T.hm, { h: num(Math.floor(m / 60)), m: m % 60 }) : fmt(T.min, { m });
}

// ---------------------------------------------------------------- the charts

/** A column chart as a list: every item says its own value in text, the bars are for the eye. */
function cols(box, rows) {
  const max = Math.max(...rows.map((r) => r.value));
  box.replaceChildren(...rows.map((r, i) => {
    const top = max > 0 && r.value === max;
    const text = r.short + ': ' + count(T.artist_songs, r.value);
    const bar = el('span', { class: 'bar', 'aria-hidden': 'true', title: text });
    bar.style.height = Math.max(3, max > 0 ? r.value / max * 100 : 0) + '%';
    return el('li', { class: top ? 'pk' : null },
      el('span', { class: 'wr-sr', text: top ? fmt(T.most, { text }) : text }),
      top ? el('span', { class: 'val', 'aria-hidden': 'true', text: num(r.value) }) : null,
      bar,
      el('span', { class: 'lab', 'aria-hidden': 'true', text: r.short }));
  }));
}

function rank(box, rows) {
  const max = Math.max(1, ...rows.map((r) => r.value));
  box.replaceChildren(...rows.map((r, i) => {
    const name = el('span', { class: 'nm', text: r.name });
    if (r.sub) name.append(el('small', { text: r.sub }));
    const line = el('i');
    line.style.width = Math.max(2, Math.round(r.value * 100 / max)) + '%';
    return el('li', {}, el('span', { class: 'n', text: String(i + 1) }), name, el('span', { class: 'v', text: r.text }), el('span', { class: 'b', 'aria-hidden': 'true' }, line));
  }));
}

// ---------------------------------------------------------------- the page

/** The decades (or, within one decade, the years) as the columns of a chart: [{ short, value }]. */
function yearRows(s) {
  return s.decades.length >= 2
    ? s.decades.map((d) => ({ short: fmt(T.decade, { d: d.decade }), value: d.songs }))
    : s.years.map((y) => ({ short: String(y.year), value: y.songs }));
}

function render(list) {
  const s = playlistStats(list.tracks, { top: 10, extremes: 5 });
  shown = { list, s };
  part('file').textContent = list.name + ' · ' + count(strings.songs_n, s.songs);

  // Totals
  const timed = s.timed > 0;
  part('big').textContent = timed ? span(s.totalMs) : num(s.songs);
  part('big').classList.toggle('long', part('big').textContent.length > 7);
  part('unit').textContent = timed ? T.of_music : T.songs;
  part('as').textContent = !timed ? T.no_lengths : s.timed < s.songs ? fmt(T.some_lengths, { timed: num(s.timed), songs: num(s.songs) }) : '';
  const trio = [[T.songs, num(s.songs)], [T.artists, num(s.artists)]];
  if (s.albums) trio.push([T.albums, num(s.albums)]);
  if (timed) trio.push([T.average, clock(s.averageMs)]);
  part('trio').replaceChildren(...trio.map(([k, v]) => el('div', {}, el('dt', { text: k }), el('dd', { text: v }))));

  // Who is in it most
  rank(part('artists'), s.topArtists.map((a) => ({
    name: a.name, sub: a.ms > 0 ? span(a.ms) : '', value: a.songs, text: count(T.artist_songs, a.songs),
  })));
  part('artists-panel').hidden = !s.topArtists.length;

  // Years and decades, where the file has them
  const rows = yearRows(s);
  story.querySelector('[data-ch="years"]').hidden = !rows.length;
  if (rows.length) {
    cols(part('years'), rows);
    part('years-cap').textContent = [
      s.oldest === s.newest ? String(s.oldest) : fmt(T.span, { oldest: s.oldest, newest: s.newest }),
      s.dated < s.songs ? fmt(T.some_years, { dated: num(s.dated), songs: num(s.songs) }) : '',
    ].filter(Boolean).join(' ');
  }

  // Longest and shortest
  story.querySelector('[data-ch="lengths"]').hidden = !s.longest.length;
  const song = (x) => ({ name: x.title, sub: x.artist, value: x.durationMs, text: clock(x.durationMs) });
  rank(part('longest'), s.longest.map(song));
  rank(part('shortest'), s.shortest.map(song));

  story.hidden = false;
  drawCards();
  story.scrollIntoView({ block: 'start', behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' });
}

// ---------------------------------------------------------------- the cards

function drawCards() {
  if (!shown) return;
  const { list, s } = shown;
  const topDecades = s.decades.length >= 2 ? s.decades.slice().sort((a, b) => b.songs - a.songs || a.decade - b.decade).slice(0, 5) : [];
  const artist = s.topArtists[0];
  const timed = s.timed > 0;
  // The card's own summary (the shape card.js draws): names, never counts of plays; no clock.
  const summary = {
    topArtists: s.topArtists.slice(0, 5).map((a) => ({ name: a.name })),
    topSongs: topDecades.length ? topDecades.map((d) => ({ title: fmt(T.decade, { d: d.decade }) })) : s.longest.slice(0, 5).map((x) => ({ title: x.title })),
    topArtist: artist ? { name: artist.name } : null,
    loudestHour: -1,
  };
  const t = {
    label: list.base,
    big: num(s.songs),
    unit: timed ? fmt(T.card_unit_time, { time: span(s.totalMs) }) : T.songs,
    topArtist: T.card_top_artist,
    together: artist ? count(T.card_together, artist.songs) : '',
    artists: T.card_top_artists,
    songs: topDecades.length ? T.card_top_decades : T.card_longest,
    hour: '', loudest: '',
    type: topDecades.length ? fmt(T.card_type, { d: topDecades[0].decade }) : '',
    tail: [count(strings.songs_n, s.songs), count(T.artists_n, s.artists)].join(' · '),
    streak: '',
  };
  const alt = [
    t.label, t.big + ' ' + t.unit,
    artist ? T.card_top_artist + ': ' + artist.name : '',
    summary.topArtists.length ? T.card_top_artists + ': ' + summary.topArtists.map((a) => a.name).join(', ') : '',
    summary.topSongs.length ? t.songs + ': ' + summary.topSongs.map((x) => x.title).join(', ') : '',
  ].filter(Boolean).join('. ') + '.';
  drawCard(cards.story, summary, t, look, false);
  drawCard(cards.square, summary, t, look, true);
  cards.story.setAttribute('aria-label', fmt(T.card_alt_story, { text: alt }));
  cards.square.setAttribute('aria-label', fmt(T.card_alt_square, { text: alt }));
  for (const b of root.querySelectorAll('[data-save]')) b.disabled = false;
}

for (const b of root.querySelectorAll('[data-save]')) {
  b.addEventListener('click', async () => {
    if (!shown) return;
    const kind = b.dataset.save;
    save(await cardBlob(cards[kind]), fmt(kind === 'story' ? T.file_story : T.file_square, { name: safeName(shown.list.base) }));
  });
}
$('.wr-themes').addEventListener('change', (e) => {
  if (LOOKS[e.target.value]) look = e.target.value;
  drawCards();
});

listDrop(root, (lists) => render(lists[0]), { max: 1 });
