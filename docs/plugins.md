---
title: Trackhop plugins
description: "Plugins add playlists, links and search to Trackhop from other sources. The Trackhop plugin list, and how to add a plugin on Android, Desktop and Docker."
---
<style>
  /* The parts about every plugin show only in the full view (never in the view for the store versions, ?from=play). */
  [data-full] { display: none; }
  html.plugins-full [data-full] { display: block; }
  .plugin { border: 1px solid rgba(127,127,127,.35); border-radius: 12px; padding: 12px 16px; margin: 12px 0; }
  .plugin.picked { border-color: #5b3fd9; box-shadow: 0 0 0 2px rgba(91,63,217,.25); }
  .plugin h3 { margin: 0 0 4px; }
  .plugin .meta { opacity: .75; font-size: .9em; }
  .plugin .notice { font-size: .9em; }
</style>

# Plugins

Plugins add playlists, links and search to Trackhop from sources it does not include. A **web plugin**
is an address on the web that answers a small, open interface: Trackhop reads its answers and never
runs its code, and before it adds one it shows what the plugin asks to do and lets you choose.

**To add one:** in Trackhop, open Tools › Web plugins and pick it from the list. On Desktop and
Docker: Tools › Web plugins, or `trackhop plugins add <id>`. From version 2.6.0; the versions from Google Play, AppGallery
and the Microsoft Store list the official ones, and take any other by its address. [The guide](/guide/web-plugins) has the rest.

<div id="plugin-list" aria-live="polite"><p>Loading the plugin list…</p></div>
<noscript><p>The plugin list needs JavaScript. In Trackhop, Tools › Web plugins shows the same list.</p></noscript>

<p id="plugins-show-all" hidden><a class="button" href="/plugins">Show all plugins</a></p>

<div data-full markdown="1">

## Plugin apps

Some plugins are Android apps you install yourself, outside Trackhop. They are not
in this list. How they talk to Trackhop:
[the connector interface](/plugin-interface).

## Making a plugin

A web plugin is a manifest (`manifest.json`) and a few JSON answers: its playlists, the links it reads,
search. The GET part works from static hosting. [The guide](/guide/write-a-plugin) shows how, from the smallest
one. The interface, the manifest format, a complete demo plugin and the checks a plugin goes through before it is listed are in the
[Trackhop plugin list's repository](https://github.com/xlollx/trackhop-plugins).

</div>

<script>
(function () {
  var params = new URLSearchParams(location.search);
  var fromPlay = params.get('from') === 'play';
  var picked = params.get('id') || decodeURIComponent((location.hash || '').slice(1));
  if (!fromPlay) document.documentElement.classList.add('plugins-full');
  else document.getElementById('plugins-show-all').hidden = false;
  var BASE = 'https://xlollx.github.io/trackhop-plugins/';
  var box = document.getElementById('plugin-list');

  function el(tag, text, cls) {
    var e = document.createElement(tag);
    if (text != null) e.textContent = String(text);
    if (cls) e.className = cls;
    return e;
  }
  function link(href, text) {
    // Only https addresses from the list, opened without handing this page over.
    if (typeof href !== 'string' || href.indexOf('https://') !== 0) return null;
    var a = el('a', text);
    a.href = href;
    a.rel = 'noopener nofollow';
    return a;
  }
  function forStores(p) { return p.kind === 'web' && p.play === true && p.official === true; }

  function show(list) {
    box.textContent = '';
    var shown = list.filter(function (p) { return p && typeof p.id === 'string' && (!fromPlay || forStores(p)); });
    if (!shown.length) { box.appendChild(el('p', 'No plugin is listed yet.')); return; }
    shown.forEach(function (p) {
      var card = el('div', null, 'plugin');
      card.id = p.id;
      if (p.id === picked) card.className += ' picked';
      card.appendChild(el('h3', p.name));
      var meta = [p.author ? 'by ' + p.author : '', p.version ? 'version ' + p.version : '', p.official ? '' : 'unofficial']
        .filter(Boolean).join(' · ');
      card.appendChild(el('div', meta, 'meta'));
      card.appendChild(el('p', p.description));
      if (!p.official && p.notice) card.appendChild(el('p', p.notice, 'notice'));
      var caps = p.capabilities || {};
      var does = ['playlists', 'links', 'search', 'write'].filter(function (k) { return caps[k] === true; });
      if (does.length) card.appendChild(el('div', 'It can: ' + does.join(', '), 'meta'));
      var id = el('div', null, 'meta');
      id.appendChild(document.createTextNode('Id: '));
      id.appendChild(el('code', p.id));
      card.appendChild(id);
      var links = el('p');
      [link(p.homepage, 'Home page'), link(p.source, 'Source')].forEach(function (a) {
        if (a) { if (links.childNodes.length) links.appendChild(document.createTextNode(' · ')); links.appendChild(a); }
      });
      if (links.childNodes.length) card.appendChild(links);
      box.appendChild(card);
    });
    if (picked && document.getElementById(picked)) document.getElementById(picked).scrollIntoView();
  }

  fetch(BASE + (fromPlay ? 'index-play.json' : 'index.json'), { credentials: 'omit' })
    .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); })
    .then(function (index) {
      if (index.index !== 1 || !Array.isArray(index.plugins)) throw new Error('format');
      show(index.plugins);
    })
    .catch(function () {
      box.textContent = '';
      box.appendChild(el('p', 'The plugin list is not available right now. In Trackhop, Tools › Web plugins shows it too.'));
    });
})();
</script>
