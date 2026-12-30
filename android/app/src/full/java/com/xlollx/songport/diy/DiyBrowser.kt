package com.xlollx.songport.diy

import android.net.Uri
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the guide's page and the hidden page of a do-it-yourself service have in common. The browser is this phone's own and says so:
 * the site gets no invented identity, and whatever it asks to be sure of a person is the person's to answer.
 */
object DiyBrowser {
    /** Tests only: answers in the site's place. */
    @Volatile var site: ((WebResourceRequest) -> WebResourceResponse?)? = null

    fun dress(web: WebView, desktop: Boolean) {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        if (desktop) wide(web)
    }

    /** "The site's computer version": the same browser without the word "Mobile", as a tablet says it, on a wide page. */
    fun wide(web: WebView) {
        web.settings.apply {
            userAgentString = wideAgent(WebSettings.getDefaultUserAgent(web.context))
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) runCatching {
            val own = WebSettingsCompat.getUserAgentMetadata(web.settings)
            WebSettingsCompat.setUserAgentMetadata(web.settings, androidx.webkit.UserAgentMetadata.Builder(own).setMobile(false).build())
        }
    }

    fun wideAgent(own: String): String = own.replace(" Mobile ", " ").replace(Regex(" Mobile$"), "")

    /** Whether this WebView can show a site to the guide: a script at a page's start, and a way to be told that says which page is speaking. Those before 2020 cannot. */
    val canWatch: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    /**
     * Has the page at [start] and its site's other hosts tell [heard] what they ask and what they get, with the origin of the page that speaks and whether it is the
     * whole page, both as the browser has them. Only for a page loaded after this, and never while the user signs in. Answers how to end it; null where [canWatch] is false.
     */
    fun watch(web: WebView, start: String, heard: (Uri, Boolean, String) -> Unit): (() -> Unit)? {
        if (!canWatch) return null
        val site = DiyGuide.siteOf(Uri.parse(start).host.orEmpty())
        val pages = setOf("https://$site", "https://*.$site")
        WebViewCompat.addWebMessageListener(web, NAME, pages) { _, message, origin, main, _ -> message.data?.let { heard(origin, main, it) } }
        val script = WebViewCompat.addDocumentStartJavaScript(web, script(NAME), pages)
        return { script.remove(); WebViewCompat.removeWebMessageListener(web, NAME) }
    }

    /** What the pages of the site speak to while the guide looks. */
    const val NAME = "TrackhopGuide"

    /**
     * Copies each `fetch` and `XMLHttpRequest` of the page to [name], question and answer, and the page itself once: `<key` as a call leaves, `>key {…}` as its answer
     * comes (nothing after the key: not for the guide). The page gets what it asked for, untouched. Of the headers only the names. While the page has a password field
     * nothing is copied: that is a sign-in, and `!` says so once the user can see it.
     */
    fun script(name: String): String = """
        (function(){
          if (window !== window.top || window.__thGuide) return; window.__thGuide = 1;
          var sink = window[${JsonPrimitive(name)}]; if (!sink) return;
          var MOST = ${RecipeLimits.ANSWER_BYTES}, n = 0, mark = Math.random().toString(36).slice(2) + '.';
          var tell = sink.postMessage.bind(sink), told = false;
          var asks = function(){ if (!told) { told = true; tell('!'); } };
          var secret = function(){
            try {
              var all = document.querySelectorAll('input[type=password]');
              for (var i = 0; i < all.length; i++) if (all[i].getClientRects().length) asks();
              return told || all.length > 0;
            } catch (e) { return told; }
          };
          document.addEventListener('focusin', function(e){ var t = e.composedPath ? e.composedPath()[0] : e.target; if (t && t.type === 'password') asks(); }, true);
          var abs = function(u){ try { return new URL(String(u), location.href).href; } catch (e) { return ''; } };
          var left = function(url){
            if (url.slice(0, 8) !== 'https://' || secret()) return null;
            var k = mark + (n++); try { tell('<' + k); } catch (e) { return null; } return k;
          };
          var came = function(k, o){
            if (!k) return;
            try {
              if (!o || secret()) { tell('>' + k + ' '); return; }
              o.page = location.href;
              if (o.answer && o.answer.length > MOST) o.answer = o.answer.slice(0, MOST + 1);
              if (o.body && o.body.length > 200000) o.body = null;
              tell('>' + k + ' ' + JSON.stringify(o));
            } catch (e) { try { tell('>' + k + ' '); } catch (e2) {} }
          };
          var media = function(type){ return /^(?:image|audio|video|font)\/|css|wasm/i.test(type || ''); };
          var binary = function(type){ return /protobuf|grpc|msgpack|octet-stream|thrift/i.test(type || ''); };
          var names = function(h){
            var out = [];
            try {
              if (!h) return out;
              if (h instanceof Array) h.forEach(function(p){ out.push(String(p[0])); });
              else if (typeof h.forEach === 'function') h.forEach(function(v, k){ out.push(String(k)); });
              else out = Object.keys(h);
            } catch (e) {}
            return out;
          };
          var text = function(b){
            try {
              if (b == null) return null;
              if (typeof b === 'string') return b;
              if (b instanceof URLSearchParams) return b.toString();
              if (b instanceof FormData) { var o = new URLSearchParams(); b.forEach(function(v, k){ if (typeof v === 'string') o.append(k, v); }); return o.toString(); }
            } catch (e) {}
            return null;
          };
          var real = window.fetch;
          if (real) window.fetch = function(input, init){
            var k = null, req = null, body = null;
            try {
              var whole = input && typeof input === 'object' && 'url' in input ? input : null;
              req = { method: String((init && init.method) || (whole && whole.method) || 'GET').toUpperCase(), url: abs(whole ? whole.url : input),
                      headers: names((init && init.headers) || (whole && whole.headers)) };
              k = left(req.url);
              if (k) body = init && init.body != null ? Promise.resolve(text(init.body)) : whole && req.method !== 'GET' ? whole.clone().text().catch(function(){ return null; }) : Promise.resolve(null);
            } catch (e) {}
            var p = real.apply(this, arguments);
            if (k) p.then(function(r){
              req.status = r.status; req.type = r.headers.get('content-type');
              if (media(req.type)) { came(k, null); return; }
              return Promise.all([body, binary(req.type) ? null : r.clone().text()]).then(function(a){ req.body = a[0]; req.answer = a[1]; came(k, req); });
            }).catch(function(){ came(k, null); });
            return p;
          };
          var X = XMLHttpRequest.prototype, open = X.open, send = X.send, head = X.setRequestHeader;
          X.open = function(m, u){ this.__th = { method: String(m).toUpperCase(), url: abs(u), headers: [] }; return open.apply(this, arguments); };
          X.setRequestHeader = function(h){ if (this.__th) this.__th.headers.push(String(h)); return head.apply(this, arguments); };
          X.send = function(b){
            var x = this, req = x.__th, k = req ? left(req.url) : null;
            if (k) {
              req.body = text(b);
              x.addEventListener('loadend', function(){
                try {
                  req.status = x.status; req.type = x.getResponseHeader('content-type');
                  if (!x.status || media(req.type)) { came(k, null); return; }
                  req.answer = x.responseType === '' || x.responseType === 'text' ? String(x.responseText) : x.responseType === 'json' ? JSON.stringify(x.response) : null;
                  came(k, req);
                } catch (e) { came(k, null); }
              });
            }
            return send.apply(this, arguments);
          };
          var own = left(location.href);
          var whole = function(){ came(own, { method: 'GET', url: location.href, headers: [], status: 200, type: 'text/html', answer: document.documentElement.outerHTML }); };
          if (own) { if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', whole); else whole(); }
        })();
    """.trimIndent()

    /** What [script] sends, as the search takes it; null for what is not for it. */
    fun captured(json: String): Captured? {
        if (json.isEmpty()) return null
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return null
        fun text(k: String) = if (o.isNull(k)) null else o.optString(k)
        val url = text("url")?.takeIf { it.startsWith("https://") } ?: return null
        val names = o.optJSONArray("headers")?.let { a -> (0 until minOf(a.length(), 60)).map { a.optString(it) } }.orEmpty()
        return Captured(text("method") ?: "GET", url, names.filter { it.length in 1..64 }.toSet(), text("body"), o.optInt("status", 200), text("type"), text("answer"), text("page"))
    }
}
