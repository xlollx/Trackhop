package com.xlollx.songport.ytmbridge

/**
 * What runs inside the Amazon Music player's page and talks through `AmzBridge`: the app's WebView
 * gives it one with `@JavascriptInterface`, Desktop's and Docker's browser with a binding. No Android here.
 */
object AmazonScripts {
    /**
     * What the desktop player checks before it starts (taken from its own code, see the traffic
     * capture): not Linux, no touch, FLAC in MP4 through MSE and Widevine, a window.chrome.
     * Nothing is ever played here, so the codec answers are given.
     */
    private val AS_WINDOWS = """
        try { Object.defineProperty(Navigator.prototype, 'platform', { get: function(){ return 'Win32'; }, configurable: true }); } catch(e){}
        try { Object.defineProperty(Navigator.prototype, 'maxTouchPoints', { get: function(){ return 0; }, configurable: true }); } catch(e){}
        try {
          var isType = MediaSource.isTypeSupported.bind(MediaSource);
          MediaSource.isTypeSupported = function(t){ return /audio\/mp4/.test(String(t)) ? true : isType(t); };
        } catch(e){}
        try {
          var realEme = navigator.requestMediaKeySystemAccess.bind(navigator);
          var stub = function(ks, cfgs){
            var cfg = (cfgs && cfgs[0]) || {};
            return { keySystem: ks, getConfiguration: function(){ return cfg; },
              createMediaKeys: function(){ return Promise.resolve({
                createSession: function(){ return { addEventListener: function(){}, removeEventListener: function(){}, generateRequest: function(){ return Promise.resolve(); }, update: function(){ return Promise.resolve(); }, close: function(){ return Promise.resolve(); }, closed: Promise.resolve() }; },
                setServerCertificate: function(){ return Promise.resolve(true); } }); } };
          };
          navigator.requestMediaKeySystemAccess = function(ks, cfgs){ return realEme(ks, cfgs).catch(function(){ return stub(ks, cfgs); }); };
        } catch(e){}
        try { if (!window.chrome) window.chrome = { runtime: {}, app: { isInstalled: false }, loadTimes: function(){ return {}; }, csi: function(){ return {}; } }; } catch(e){}
    """.trimIndent()

    /**
     * Mirrors the HTTP headers of the player's own GraphQL calls (CSRF triple, device and session
     * ids), and the body headers of its skill API calls for the accounts still on it (issue #35).
     */
    private val MIRROR = """
        // A page in place of the player: said, so the error names it instead of a silent timeout.
        var probe = function(){
          try {
            var t = String(document.body && document.body.innerText || '');
            var m = t.match(/[^\n]*(Update Chrome|Aggiornare Chrome|no longer supported|non è più supportat|Get the app|Scarica l.app|Open the app|Apri l.app)[^\n]*/i);
            if (m && AmzBridge.page) AmzBridge.page(m[0]);
          } catch(e){}
        };
        setTimeout(probe, 8000); setTimeout(probe, 20000);
        // The GraphQL endpoint the player has used since October 2026: its HTTP headers (CSRF triple,
        // device and session ids) are what a request needs besides the cookies.
        // Also an EU-side host for the "Rest of Europe" accounts served on music.amazon.com
        // (gql-eu…, eu.gql…): whatever host carries "gql" under music.amazon.
        var gqlHostOf = function(u){ try { var h = new URL(String(u||''), location.href).host; return /^[a-z0-9-]*gql[a-z0-9.-]*\.music\.amazon\./.test(h) ? h : null; } catch(e) { return null; } };
        var isGql = function(u){ return gqlHostOf(u) != null; };
        // The older skill API (issue #35): some "Rest of Europe" accounts' players call only
        // <region>.web.skill.music.a2z.com/api/<method>, with the x-amzn-* headers inside the JSON
        // body (a JSON string under "headers") next to the userHash. Host, method, those headers and
        // the userHash go to the Bridge, with whether this page has called GraphQL too.
        var skillOf = function(u){ try { var x = new URL(String(u||''), location.href); return /^(na|eu|fe)\.web\.skill\.music\.a2z\.com$/.test(x.host) && /^\/api\//.test(x.pathname) ? x : null; } catch(e) { return null; } };
        var skill = function(x, b){
          try {
            if (!AmzBridge.skill) return;
            var h = '', uh = '';
            try {
              var j = (typeof b === 'string') ? JSON.parse(b) : null;
              if (j && j.headers != null) h = (typeof j.headers === 'string') ? j.headers : JSON.stringify(j.headers);
              if (j && j.userHash != null) uh = String(j.userHash);
            } catch(e){}
            AmzBridge.skill(x.host, x.pathname.split('/').pop(), h, uh, navigator.userAgent, !!window.__amzSawGql);
          } catch(e){}
        };
        var plain = function(h){
          var out = {};
          try {
            if (!h) return out;
            if (typeof h.forEach === 'function' && !(h instanceof Array)) h.forEach(function(v, k){ out[k] = String(v); });
            else if (h instanceof Array) h.forEach(function(p){ out[p[0]] = String(p[1]); });
            else Object.keys(h).forEach(function(k){ out[k] = String(h[k]); });
          } catch(e){}
          return out;
        };
        var grab = function(h, u){
          try {
            var gh = gqlHostOf(u); if (gh) { window.__amzGqlHost = gh; if (AmzBridge.gqlHost) AmzBridge.gqlHost(gh); }
            var o = plain(h); if (o['csrf-token']) { window.__amzLast = o; AmzBridge.headers(JSON.stringify(o), navigator.userAgent, location.host); }
          } catch(e){}
        };
        // A call Trackhop asks for, sent by the page itself with the headers the player last used.
        window.__amzCall = function(id, body){
          var done = function(st, t){ try { AmzBridge.result(id, st, String(t)); } catch(e){} };
          try {
            var h = {}, last = window.__amzLast || {};
            Object.keys(last).forEach(function(k){ h[k] = last[k]; });
            h['content-type'] = 'application/json';
            h['accept'] = 'application/graphql-response+json, application/json';
            if (h['x-amzn-trace-start']) h['x-amzn-trace-start'] = String(Date.now());
            window.fetch('https://' + (window.__amzGqlHost || ('gql.' + location.host)) + '/', { method: 'POST', headers: h, body: body, credentials: 'include' })
              .then(function(r){ return r.text().then(function(t){ done(r.status, t); }); })
              .catch(function(e){ done(-1, e); });
          } catch(e) { done(-1, e); }
        };
        // Where the player's other requests go (host and path only): if Amazon moves its API again,
        // the error says where to, instead of "no calls".
        var other = function(u){ try { if (!AmzBridge.other) return; var x = new URL(String(u), location.href); AmzBridge.other(x.host + x.pathname.split('/').slice(0, 3).join('/')); } catch(e){} };
        var of = window.fetch;
        if (of) window.fetch = function(input, init){
          var url = (typeof input === 'string') ? input : (input && input.url) || '';
          if (isGql(url)) { window.__amzSawGql = 1; grab((init && init.headers) || (input && input.headers), url); }
          else { var sk = skillOf(url); if (sk) skill(sk, init && init.body); other(url); }
          var p = of.apply(this, arguments);
          // How Amazon answers the player's own calls: tells "the session is refused" from "our
          // copy of the player's request is refused".
          if (isGql(url) && AmzBridge.status) try {
            var op = ''; try { op = JSON.parse(String((init && init.body) || '{}')).operationName || ''; } catch(e){}
            p.then(function(r){ try { AmzBridge.status(op, r.status); } catch(e){} }, function(){});
          } catch(e){}
          return p;
        };
        var oo = XMLHttpRequest.prototype.open, os = XMLHttpRequest.prototype.send, osh = XMLHttpRequest.prototype.setRequestHeader;
        XMLHttpRequest.prototype.setRequestHeader = function(k, v){ (this.__h = this.__h || []).push([k, v]); return osh.apply(this, arguments); };
        XMLHttpRequest.prototype.open = function(m, u){ this.__u = u; return oo.apply(this, arguments); };
        XMLHttpRequest.prototype.send = function(b){
          if (isGql(this.__u)) { window.__amzSawGql = 1; grab(this.__h, this.__u); }
          else { var sk = skillOf(this.__u); if (sk) skill(sk, b); other(this.__u); }
          return os.apply(this, arguments);
        };
    """.trimIndent()

    private const val ONCE = "if (window.__amzHdr) return; window.__amzHdr = 1;"

    /** On a phone, and on Linux: the player's browser checks met, so that it starts at all, and its calls mirrored. */
    val HOOK = "(function(){\n$ONCE\n$AS_WINDOWS\n$MIRROR\n})();"

    /** In a browser the player supports as it is (Windows, macOS): its calls mirrored, nothing about the browser touched. */
    val WATCH = "(function(){\n$ONCE\n$MIRROR\n})();"

    /** The configuration object, retried while the single page application boots. */
    val CONFIG = """
        (function(){
          if (window.__amzCfg) return; window.__amzCfg = 1;
          var tries = 0;
          var look = function(){
            try {
              var c = window.amznMusic && window.amznMusic.appConfig;
              if (c) { AmzBridge.config(JSON.stringify(c), navigator.userAgent); return; }
            } catch(e){}
            if (++tries < 30) setTimeout(look, 1000);
          };
          look();
        })();
    """.trimIndent()
}
