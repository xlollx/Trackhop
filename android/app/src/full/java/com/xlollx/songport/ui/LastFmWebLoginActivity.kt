package com.xlollx.songport.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.xlollx.songport.R
import com.xlollx.songport.auth.SafeWebViewClient
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebSession
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Sign in on last.fm (website)" (#134, GitHub and F-Droid builds only, where [LastFmWeb.enabled]):
 * last.fm's own sign-in page in a WebView. The person signs in there; the password is typed into
 * last.fm's page and never read, logged or kept by Trackhop (no script runs on the sign-in form).
 *
 * The sign-in is seen as done when the site's cookie jar holds the session and CSRF cookies and the
 * page has left the sign-in form ([LastFmWebSession.signedIn], checked on every page and once a
 * second). The user's name comes from the page's own-profile link in the header, else from the
 * address the site sent the browser to (`/user/<name>`), else from the account. The cookies of
 * last.fm become one `Cookie` header kept with the account's other secrets (encrypted, never logged:
 * [LastFmProvider.signInWeb]); then the WebView's last.fm cookies and stored data are deleted, so the
 * only copy of the session is the account's.
 *
 * The page runs in its own browser profile where the engine has profiles, so clearing it touches no
 * other sign-in; elsewhere only last.fm's cookies and storage are deleted from the shared jar.
 */
class LastFmWebLoginActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) { super.attachBaseContext(AppLocale.wrap(newBase)) }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var provider: LastFmProvider
    private val handler = Handler(Looper.getMainLooper())
    /** A check or a save is under way, or the sign-in is over: no second one. */
    private var busy = false
    private var finished = false

    private val poll = object : Runnable {
        override fun run() {
            if (finished) return
            check(manual = false)
            handler.postDelayed(this, POLL_MS)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_CONNECTOR) ?: LastFmProvider.SERVICE
        val p = Providers.byId(id) as? LastFmProvider
        if (p == null || !LastFmWeb.enabled) { finish(); return }
        provider = p
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(24, 12, 24, 12) }
        bar.addView(TextView(this).apply {
            text = getString(R.string.lastfm_web_signin_hint)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        // A page that answers something unexpected never traps the person here.
        bar.addView(Button(this).apply { text = getString(R.string.lastfm_web_signin_check); setOnClickListener { check(manual = true) } })
        bar.addView(Button(this).apply { text = getString(R.string.cancel); setOnClickListener { finish() } })
        status = TextView(this).apply {
            textSize = 14f; setPadding(24, 16, 24, 16); setBackgroundColor(0x33FF5252); visibility = View.GONE
        }
        val frame = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        web = WebView(this).apply { layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        ownProfile(web)
        frame.addView(web)
        root.addView(bar); root.addView(status); root.addView(frame)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        jar().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web, true) }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
        }
        web.webViewClient = object : SafeWebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                // Web links stay on the page; an app's scheme (intent:, a store) is ignored.
                request.url.scheme != "http" && request.url.scheme != "https"
            override fun onPageFinished(view: WebView, url: String?) { check(manual = false) }
        }
        onBackPressedDispatcher.addCallback(this) { if (web.canGoBack()) web.goBack() else finish() }
        // A new sign-in starts signed out (a session left by an interrupted one is not taken as this one);
        // made anew (the system recreated the screen), the page just opens again.
        if (savedInstanceState == null) clearSite { web.loadUrl(LastFmWebSession.LOGIN_URL) } else web.loadUrl(LastFmWebSession.LOGIN_URL)
        handler.postDelayed(poll, POLL_MS)
    }

    /** The last.fm cookies of the page's jar, as one `Cookie` header. */
    private fun cookies(): String = runCatching {
        val j = jar()
        LastFmWebSession.cookieHeader(*LastFmWebSession.COOKIE_URLS.map { j.getCookie(it) }.toTypedArray())
    }.getOrDefault("")

    /**
     * Signed in? Then the name is read from the page (its own-profile links only) and the session
     * saved. [manual]: the person tapped Done, and is told what is missing.
     */
    private fun check(manual: Boolean) {
        if (busy || finished || !::web.isInitialized) return
        val url = web.url
        val c = cookies()
        if (!LastFmWebSession.signedIn(c, url)) {
            if (manual) say(getString(R.string.lastfm_web_signin_not_yet))
            return
        }
        busy = true
        // Never on the sign-in form (signedIn says the page left it): only the header's profile links are read.
        web.evaluateJavascript(OWN_LINKS_JS) { raw ->
            val html = runCatching { org.json.JSONArray("[${raw ?: "null"}]").optString(0, "") }.getOrDefault("")
            val name = LastFmWebSession.userFromPage(html) ?: LastFmWebSession.userFromUrl(url)
            save(name, c)
        }
    }

    private fun save(name: String?, cookies: String) {
        val env = AndroidEnv.of(this)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { provider.signInWeb(env, name, cookies) } }
            result.onSuccess { user ->
                finished = true
                com.xlollx.songport.sync.SessionKeepAlive.noticeSignIn(applicationContext, provider.id)
                clearSite {}
                setResult(RESULT_OK, Intent().putExtra(EXTRA_MESSAGE, getString(R.string.lastfm_web_signin_done, user)))
                finish()
            }.onFailure { e ->
                busy = false
                val other = (e as? ProviderException)?.code == LastFmProvider.OTHER_USER
                say(e.userMessage(this@LastFmWebLoginActivity))
                // Signed in as someone else: signed out of the page, to sign in as the account's user.
                if (other) { busy = true; clearSite { busy = false; web.loadUrl(LastFmWebSession.LOGIN_URL) } }
            }
        }
    }

    private fun say(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    /**
     * The page's profile where the engine has profiles: its cookies and storage are its own, and
     * deleting them touches no other sign-in.
     */
    @SuppressLint("RequiresFeature")
    private fun ownProfile(w: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(w, PROFILE)
        }
    }

    @SuppressLint("RequiresFeature")
    private fun profile() = if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) null
        else runCatching { ProfileStore.getInstance().getOrCreateProfile(PROFILE) }.getOrNull()

    private fun jar(): CookieManager = profile()?.cookieManager ?: CookieManager.getInstance()

    /**
     * Deletes what the page keeps of last.fm: in its own profile, all of it; in the shared jar (no
     * profiles), last.fm's cookies one by one and its sites' stored data. Then [then], on the main thread.
     */
    private fun clearSite(then: () -> Unit) {
        val p = profile()
        if (p != null) {
            runCatching { p.webStorage.deleteAllData() }
            p.cookieManager.removeAllCookies { p.cookieManager.flush(); then() }
            return
        }
        runCatching {
            val j = CookieManager.getInstance()
            for (site in LastFmWebSession.COOKIE_URLS) {
                val names = j.getCookie(site)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }.orEmpty()
                for (n in names) {
                    j.setCookie(site, "$n=; Max-Age=0; Path=/")
                    j.setCookie(site, "$n=; Max-Age=0; Path=/; Domain=.last.fm")
                }
            }
            j.flush()
            LastFmWebSession.COOKIE_URLS.forEach { WebStorage.getInstance().deleteOrigin(it) }
        }
        then()
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        // Left without signing in: nothing of last.fm stays in the WebView either.
        if (isFinishing && !finished && ::web.isInitialized) runCatching { clearSite {} }
        if (::web.isInitialized) runCatching { web.clearHistory(); web.clearFormData(); web.destroy() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CONNECTOR = "connector"
        /** In the result: what to tell the person (signed in as …). */
        const val EXTRA_MESSAGE = "message"
        private const val PROFILE = "trackhop-lastfm"
        private const val POLL_MS = 1_000L

        /** The header's own-profile links of the page shown, as tags only (no text, no form field). */
        internal const val OWN_LINKS_JS = """(function(){var out=[];var a=document.querySelectorAll('a');for(var i=0;i<a.length;i++){var c=String(a[i].className||'');var l=a[i].getAttribute('data-analytics-label')||'';if(/auth-link|user-nav-link--profile|masthead-avatar/.test(c)||l==='profile'){out.push('<a class="'+c+'" data-analytics-label="'+l+'" href="'+(a[i].getAttribute('href')||'')+'">');}}return out.join('\n');})()"""

        fun intent(ctx: Context, connectorId: String): Intent =
            Intent(ctx, LastFmWebLoginActivity::class.java).putExtra(EXTRA_CONNECTOR, connectorId)
    }
}
