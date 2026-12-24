// "Make a new Hopback from" on Trackhop Desktop and Docker (WrappedWeb.kt's form): ONE listening source (a radio,
// with the period) or SEVERAL libraries (checkboxes), never both; under each library ticked, "Playlists: …" opens
// the playlists' filter, which writes its choice in the form's hidden fields ("playlists:<connector>": "all" or a
// JSON list of ids; "liked:<connector>": "1" or "0"). Without this script the form still works: whole libraries.

const form = document.getElementById('make');
const dialog = document.getElementById('hb-filter');

if (form) {
  const radios = [...form.querySelectorAll('input[name="source"]')];
  const libs = [...form.querySelectorAll('.hb-lib')];
  const periods = [...form.querySelectorAll('input[name="period"]')];
  const summary = document.getElementById('hb-summary');
  const go = document.getElementById('hb-go');
  const shelves = new Map();

  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
  const nf = new Intl.NumberFormat(document.documentElement.lang || undefined);
  const songs = (n) => (n === 1 ? '1 song' : nf.format(n) + ' songs');
  const field = (lib, name) => lib.querySelector(`input[name="${name}:${CSS.escape(lib.dataset.connector)}"]`);
  const box = (lib) => lib.querySelector('input[name="library"]');

  /** What [lib] reads, from its hidden fields. */
  function pick(lib) {
    const raw = field(lib, 'playlists').value;
    let ids = null;
    if (raw && raw !== 'all') { try { ids = JSON.parse(raw); } catch { ids = null; } }
    return { all: ids === null, ids: new Set(ids || []), liked: field(lib, 'liked').value !== '0' };
  }

  /** "all (12) + liked songs", "4 of 23 + liked songs", "liked songs only": as the app's row says it. */
  function value(p, shelf) {
    const total = shelf ? shelf.playlists.length : null;
    const n = p.all ? -1 : (shelf ? shelf.playlists.filter((l) => p.ids.has(l.id)).length : p.ids.size);
    const base = p.all ? (total === null ? 'all' : `all (${total})`) : n === 0 ? 'none' : total === null ? String(n) : `${n} of ${total}`;
    const liked = p.liked && (!shelf || shelf.liked);
    if (!liked) return base;
    return n === 0 ? 'liked songs only' : base + ' + liked songs';
  }

  async function shelf(connector) {
    if (!shelves.has(connector)) {
      shelves.set(connector, fetch(`${form.getAttribute('action')}/playlists/${encodeURIComponent(connector)}`, { headers: { Accept: 'application/json' } })
        .then(async (r) => {
          // The phone slept past the sign-in: the answer is a sign-in page, not the list.
          if (r.status === 401 || r.redirected) throw new Error('Your sign-in has ended: open this page again to sign in.');
          const j = await r.json(); if (!r.ok) throw new Error(j.error || r.statusText); return j; }));
      shelves.get(connector).catch(() => shelves.delete(connector));
    }
    return shelves.get(connector);
  }

  function refresh() {
    const ticked = libs.filter((l) => box(l).checked);
    const heard = radios.find((r) => r.checked);
    form.classList.toggle('hb-libs', ticked.length > 0);
    for (const lib of libs) {
      const on = box(lib).checked;
      const btn = lib.querySelector('.hb-pl');
      btn.hidden = !on || !dialog.showModal; // Safari before 15.4 has no dialog: whole libraries there.
      if (on) {
        const p = pick(lib);
        const b = btn.querySelector('b');
        const known = lib.shelf || null;
        b.textContent = value(p, known);
        b.classList.toggle('hb-some', !(p.all && p.liked));
        if (!known) shelf(lib.dataset.connector).then((s) => { lib.shelf = s; refresh(); }).catch(() => {});
      }
    }
    if (ticked.length) summary.textContent = `${ticked.length} ${ticked.length === 1 ? 'service' : 'services'} · duplicate songs count once`;
    else if (heard) {
      const name = heard.closest('.hb-row').querySelector('b').textContent;
      const { periods: told, first } = heard.closest('.hb-row').dataset;
      // The period chosen where this service can tell it, else what it does tell ("All time").
      const per = periods.find((p) => p.checked && told.split(' ').includes(p.value));
      summary.textContent = name + ' · ' + (per ? per.nextElementSibling.textContent : first);
    } else summary.textContent = '';
    go.disabled = !ticked.length && !heard;
  }

  // One listening source, or libraries: picking one clears the other.
  for (const r of radios) r.addEventListener('change', () => { if (r.checked) for (const l of libs) box(l).checked = false; refresh(); });
  for (const lib of libs) {
    box(lib).addEventListener('change', () => { if (box(lib).checked) for (const r of radios) r.checked = false; refresh(); });
    lib.querySelector('.hb-pl').addEventListener('click', () => open(lib));
  }
  for (const p of periods) p.addEventListener('change', refresh);
  refresh();

  /** The filter of [lib]'s playlists, full screen on a phone: liked songs on top, then the playlists the user made. */
  async function open(lib) {
    const name = lib.dataset.name;
    const st = pick(lib);
    let query = '';
    dialog.innerHTML = `<div class="hf"><header><button type="button" class="hf-x" aria-label="Close">×</button><h2 id="hb-filter-title">${esc(name)} playlists</h2></header><p class="hf-list">Reading your playlists…</p></div>`;
    dialog.querySelector('.hf-x').onclick = () => dialog.close();
    if (!dialog.open) dialog.showModal();
    let s;
    try { s = lib.shelf || await shelf(lib.dataset.connector); lib.shelf = s; } catch (e) {
      dialog.querySelector('.hf-list').innerHTML = `<span class="err">${esc(e.message)}</span>`;
      return;
    }
    const lists = s.playlists;
    const on = (l) => st.all || st.ids.has(l.id);
    const count = (l) => (l.tracks >= 0 ? songs(l.tracks) : 'song count not given');
    const tile = (l) => (l.image ? `<img class="hf-tile" src="${esc(l.image)}" alt="" loading="lazy" referrerpolicy="no-referrer">` : '<span class="hf-tile" aria-hidden="true">♫</span>');
    const row = (key, title, sub, checked, pic) =>
      `<label class="hb-row">${pic}<span class="hb-txt"><b>${esc(title)}</b><small>${esc(sub)}</small></span><input type="checkbox" data-k="${esc(key)}"${checked ? ' checked' : ''}></label>`;
    function current() {
      const kept = lists.filter((l) => st.ids.has(l.id)).map((l) => l.id);
      const every = !st.all && lists.length > 0 && kept.length === lists.length;
      return { all: st.all || every, ids: kept, liked: st.liked };
    }
    function render() {
      const q = query.trim().toLowerCase();
      const shown = q ? lists.filter((l) => l.name.toLowerCase().includes(q)) : lists;
      const n = st.all ? lists.length : lists.filter((l) => st.ids.has(l.id)).length;
      const head = `${n} ${n === 1 ? 'playlist' : 'playlists'} of ${lists.length}` + (st.liked && s.liked ? ' + liked songs' : '');
      const c = current();
      const read = [...(c.liked && s.liked ? [s.liked] : []), ...(c.all ? lists : lists.filter((l) => st.ids.has(l.id)))].slice(0, s.max || 60);
      const pls = read.filter((l) => l !== s.liked);
      const likedCount = c.liked && s.liked ? s.liked.tracks : 0;
      const upTo = pls.some((l) => l.tracks < 0) ? null : pls.reduce((a, l) => a + l.tracks, 0) + Math.max(0, likedCount);
      const once = 'songs in more than one playlist count once';
      const foot = upTo === null ? 'Songs in more than one playlist count once' : `Up to ${songs(upTo)}${c.liked && s.liked && likedCount < 0 ? ' plus liked songs' : ''} · ${once}`;
      const can = (c.liked && s.liked) || n > 0;
      dialog.querySelector('.hf').innerHTML =
        `<header><button type="button" class="hf-x" aria-label="Close">×</button><h2 id="hb-filter-title">${esc(name)} playlists</h2></header>` +
        `<input type="search" placeholder="Search your playlists" aria-label="Search your playlists" value="${esc(query)}">` +
        `<div class="hf-bar"><span>${esc(head)}</span><button type="button" data-all>All</button><button type="button" data-none>None</button></div>` +
        '<div class="hf-list">' +
        (s.liked && !q ? '<h3>Favourites</h3>' + row('liked', s.liked.name || 'Liked songs', count(s.liked), st.liked, '<span class="hf-tile hf-heart" aria-hidden="true">♥</span>') : '') +
        `<h3>Your playlists <small>${lists.length}</small></h3>` +
        shown.map((l) => row('p:' + l.id, l.name, count(l), on(l), tile(l))).join('') +
        '<p class="hb-note">Only the playlists you made are here: the ones you follow aren\'t read.</p></div>' +
        `<footer><p>${esc(foot)}</p><button type="button" data-done${can ? '' : ' disabled'}>Done</button></footer>`;
      const f = dialog.querySelector('.hf');
      f.querySelector('.hf-x').onclick = () => dialog.close();
      const search = f.querySelector('input[type=search]');
      search.oninput = () => { query = search.value; render(); const again = dialog.querySelector('input[type=search]'); again.focus(); again.setSelectionRange(query.length, query.length); };
      f.querySelector('[data-all]').onclick = () => { st.all = true; st.ids = new Set(); render(); };
      f.querySelector('[data-none]').onclick = () => { st.all = false; st.ids = new Set(); render(); };
      for (const cb of f.querySelectorAll('input[data-k]')) cb.onchange = () => {
        const k = cb.dataset.k;
        if (k === 'liked') st.liked = cb.checked;
        else {
          const id = k.slice(2);
          if (st.all) { st.all = false; st.ids = new Set(lists.map((l) => l.id)); }
          if (cb.checked) st.ids.add(id); else st.ids.delete(id);
        }
        render();
      };
      f.querySelector('[data-done]').onclick = () => {
        const p = current();
        field(lib, 'playlists').value = p.all ? 'all' : JSON.stringify(p.ids);
        field(lib, 'liked').value = p.liked ? '1' : '0';
        dialog.close();
        refresh();
      };
    }
    render();
  }
}
