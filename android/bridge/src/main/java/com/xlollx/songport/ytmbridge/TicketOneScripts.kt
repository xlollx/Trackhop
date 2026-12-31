package com.xlollx.songport.ytmbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What is read of TicketOne's pages and which ones may be opened ([TicketOnePage] says how), apart from any browser: tested on the JVM, used on the iPhone too. */
object TicketOneScripts {
    private val PAGES = Regex("""^/(search|artist)/""")

    fun hostOf(url: String): String = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: "?"

    /** A page of the site (any path): where its own navigation (a redirect, a reload after the cookie choice) may go. */
    fun onSite(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val host = hostOf(url)
        return host == "www.ticketone.it" || host == "ticketone.it"
    }

    /** What Trackhop may ask to open: the search and the artists' pages of www.ticketone.it, nothing else. */
    fun allowed(url: String): Boolean {
        if (!url.startsWith("https://") || hostOf(url) != "www.ticketone.it") return false
        val path = runCatching { java.net.URI(url).rawPath }.getOrNull().orEmpty()
        return PAGES.containsMatchIn(path)
    }

    /** The collector's value: evaluateJavascript hands back the returned string as a JSON literal. */
    fun decode(value: String): JsonObject? = decodeString(value)?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    fun decodeString(value: String): String? = runCatching { (Json.parseToJsonElement(value) as? JsonPrimitive)?.takeIf { it.isString }?.content }.getOrNull()

    /**
     * Reads what the page shows, touching nothing. `state`: "challenge" (a check page), "found"
     * (JSON-LD events or event links), "empty" (the search says no results), "consent" (a cookie
     * banner over a page with nothing yet), "none" (not rendered yet). Assumed markers, all
     * defensive: event pages under /event/, artist pages under /artist/<slug>/; a card is the
     * nearest list item, article or "card"/"item"/"event" box around an event link.
     */
    val COLLECT = """
(function(){
  var out = {v: 1, state: 'none', url: String(location.href), title: String(document.title || ''), ld: [], cards: [], artists: []};
  try {
    var txt = function(el){ return el ? String(el.innerText || el.textContent || '').replace(/[ \t ]+/g, ' ').replace(/\s*\n\s*/g, '\n').trim() : ''; };
    var head = (out.title + '\n' + (document.body ? txt(document.body).slice(0, 3000) : '')).toLowerCase();
    if (document.querySelector('iframe[src*="captcha"],iframe[src*="challenge"],#challenge-form,#challenge-running,.g-recaptcha,.h-captcha,#px-captcha,[id*="captcha"]') ||
        /captcha|access denied|accesso negato|verify you are (a )?human|non sono un robot|pardon our interruption|request unsuccessful|attention required|you have been blocked|sei stato bloccato/.test(head)) {
      out.state = 'challenge'; return JSON.stringify(out);
    }
    var total = 0, i;
    var scripts = document.querySelectorAll('script[type="application/ld+json"]');
    for (i = 0; i < scripts.length && out.ld.length < 30; i++) {
      var t = String(scripts[i].textContent || '');
      if (t.length < 100000 && total + t.length < 150000) { out.ld.push(t); total += t.length; }
    }
    var abs = function(h){ try { return new URL(h, location.href).href; } catch (e) { return ''; } };
    var imgOf = function(el){
      var im = el && el.querySelector('img'); if (!im) return '';
      var s = im.getAttribute('src') || '';
      if (!s || s.indexOf('data:') === 0) s = im.getAttribute('data-src') || String(im.getAttribute('srcset') || im.getAttribute('data-srcset') || '').trim().split(' ')[0] || '';
      return s ? abs(s) : '';
    };
    var seen = {};
    var links = document.querySelectorAll('a[href]');
    for (i = 0; i < links.length; i++) {
      var a = links[i];
      var path = abs(a.getAttribute('href')).split('#')[0];
      if (!/^https:\/\/(www\.)?ticketone\.it\//.test(path)) continue;
      if (/\/artist\/[^\/?#]+\/?(\?.*)?$/.test(path)) {
        if (!seen['a' + path] && out.artists.length < 40) { seen['a' + path] = 1; out.artists.push({href: path, text: txt(a).slice(0, 120)}); }
        continue;
      }
      if (!/\/event\//.test(path) || seen['e' + path] || out.cards.length >= 100) continue;
      seen['e' + path] = 1;
      var box = a.closest('li,article,[class*="card"],[class*="item"],[class*="listing"],[class*="event"]') || a.parentElement || a;
      if (box === document.body || box === document.documentElement) box = a;
      var tm = box.querySelector('time[datetime]');
      var name = box.querySelector('h1,h2,h3,h4,[class*="title"],[class*="name"]');
      out.cards.push({href: path, title: (txt(name) || a.getAttribute('title') || a.getAttribute('aria-label') || txt(a)).slice(0, 200),
        text: txt(box).slice(0, 400), time: tm ? String(tm.getAttribute('datetime') || '') : '', img: imgOf(box)});
    }
    if (/"@type"\s*:\s*(\[[^\]]*)?"[A-Za-z]*Event"/.test(out.ld.join('\n')) || out.cards.length) { out.state = 'found'; return JSON.stringify(out); }
    if (/nessun risultato|nessun evento trovato|non (abbiamo trovato|ci sono) (risultati|eventi)|\b0 risultati|no results found/.test(head)) { out.state = 'empty'; return JSON.stringify(out); }
    var banner = document.querySelector('#onetrust-banner-sdk,#onetrust-consent-sdk,#usercentrics-root,#usercentrics-cmp-ui,#CybotCookiebotDialog,#didomi-host,#cmpbox,#cmpwrapper,[id*="cookie-consent"],[class*="cookie-consent"],[id*="consent-banner"],[class*="consent-banner"],[role="dialog"][aria-label*="ookie"]');
    if (banner) {
      var cs = getComputedStyle(banner);
      if (cs.display !== 'none' && cs.visibility !== 'hidden') out.state = 'consent';
    }
  } catch (e) { out.error = String(e); }
  return JSON.stringify(out);
})();
""".trimIndent()

    /**
     * Picks only the necessary cookies, if the banner offers that (the known banners' "reject
     * all" leaves only those too): "clicked", else "none". Nothing else on the page is touched.
     */
    val CONSENT = """
(function(){
  try {
    var roots = [document];
    var uc = document.querySelector('#usercentrics-root,#usercentrics-cmp-ui');
    if (uc && uc.shadowRoot) roots.push(uc.shadowRoot);
    var known = ['#onetrust-reject-all-handler', '[data-testid="uc-deny-all-button"]', '#CybotCookiebotDialogBodyButtonDecline', '#didomi-notice-disagree-button', '.cmpboxbtnno'];
    var only = /^(accetta |consenti |usa |accept |allow |use )?(solo |soltanto |only )?(i |the )?(cookie |cookies )?(strettamente |strictly )?necessar(i|y)( cookies?)?( only)?$|^rifiuta( tutti| tutto)?$|^reject all$|^continua senza accettare$/i;
    for (var r = 0; r < roots.length; r++) {
      for (var k = 0; k < known.length; k++) { var el = roots[r].querySelector(known[k]); if (el) { el.click(); return 'clicked'; } }
      var buttons = roots[r].querySelectorAll('button,[role="button"],input[type="button"]');
      for (var b = 0; b < buttons.length; b++) {
        var t = String(buttons[b].innerText || buttons[b].value || '').replace(/\s+/g, ' ').trim();
        if (only.test(t)) { buttons[b].click(); return 'clicked'; }
      }
    }
  } catch (e) {}
  return 'none';
})();
""".trimIndent()
}
