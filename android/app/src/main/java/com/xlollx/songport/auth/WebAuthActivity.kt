package com.xlollx.songport.auth

import com.xlollx.songport.providers.*
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.platform.WebViewInfo
import com.xlollx.songport.shared.WebViewAge
import com.xlollx.songport.ui.AppLocale

/**
 * The official OAuth sign-in of a service, inside the app instead of a browser tab.
 *
 * A browser tab hands "Continue with Facebook" to the Facebook app when it is installed, and the
 * app's dialog often fails ("problems loading"), leaving the user with no way back to the service.
 * Here the service's own sign-in page runs in a WebView that keeps every link on the page (an app
 * scheme is ignored, a popup opens above the page) and only watches for the one address that ends
 * the flow, the redirect back to Trackhop, which it hands to [AuthCallbackActivity] as the browser
 * would. Nothing typed on the page is read: the page is the service's, the WebView only shows it.
 *
 * Google's sign-in refuses embedded views, so YouTube keeps the browser tab.
 */
class WebAuthActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) { super.attachBaseContext(AppLocale.wrap(newBase)) }

    private lateinit var web: WebView
    private lateinit var frame: FrameLayout
    private val popups = ArrayList<WebView>()
    private lateinit var oldNotice: TextView
    private var browserButton: Button? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL) ?: run { finish(); return }
        val service = intent.getStringExtra(EXTRA_SERVICE) ?: ""
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(24, 12, 24, 12) }
        bar.addView(TextView(this).apply {
            text = getString(R.string.web_auth_hint, service)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        // The page blocked inside the app (a bot check, "Oops"): the same sign-in in the phone's browser,
        // whose redirect comes back as well (the verifier and state wait as they are).
        if (intent.getBooleanExtra(EXTRA_BROWSER, false)) bar.addView(Button(this).apply {
            text = getString(R.string.web_auth_open_browser)
            setOnClickListener { AuthFlow.openInBrowser(this@WebAuthActivity, url, service); finish() }
        }.also { browserButton = it })
        bar.addView(Button(this).apply { text = getString(R.string.cancel); setOnClickListener { finish() } })
        frame = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        web = WebView(this).apply { layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        ownProfile(web)
        frame.addView(web)
        // "The WebView may be outdated": only after the sign-in went wrong on an old WebView, tappable to its Play page; never blocks.
        oldNotice = TextView(this).apply {
            textSize = 14f; setPadding(24, 16, 24, 16); setBackgroundColor(0x33FFB300); visibility = android.view.View.GONE
        }
        root.addView(bar); root.addView(oldNotice); root.addView(frame)
        setContentView(root)
        (profileCookies() ?: CookieManager.getInstance()).apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web, true) }
        setup(web)
        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val popup = WebView(this@WebAuthActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    ownProfile(this)
                    (profileCookies() ?: CookieManager.getInstance()).setAcceptThirdPartyCookies(this, true)
                    setup(this)
                    webChromeClient = object : WebChromeClient() {
                        override fun onCloseWindow(window: WebView) { closePopup(window) }
                    }
                }
                frame.addView(popup)
                popups += popup
                (resultMsg.obj as WebView.WebViewTransport).webView = popup
                resultMsg.sendToTarget()
                return true
            }
        }
        onBackPressedDispatcher.addCallback(this) {
            val top = popups.lastOrNull()
            when {
                top != null -> if (top.canGoBack()) top.goBack() else closePopup(top)
                web.canGoBack() -> web.goBack()
                else -> finish()
            }
        }
        // An account not signed in: the sign-in pages' cookies go first, or the page reopens the
        // account of an earlier sign-in in silence, with no way to choose another (#8).
        val jar = profileCookies()
        if (intent.getBooleanExtra(EXTRA_FRESH, false) && jar != null) jar.removeAllCookies { web.loadUrl(url) } else web.loadUrl(url)
    }

    /**
     * The official sign-ins' own browser profile, where the engine has profiles: their cookies never
     * mix with the web connectors' (the default profile), so clearing them touches nothing else.
     */
    @SuppressLint("RequiresFeature")
    private fun ownProfile(w: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(w, PROFILE)
        }
    }

    /** The cookies of that profile; null where the engine has no profiles (the default jar is then left alone). */
    @SuppressLint("RequiresFeature")
    private fun profileCookies(): CookieManager? =
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) null
        else runCatching { ProfileStore.getInstance().getOrCreateProfile(PROFILE).cookieManager }.getOrNull()

    private fun setup(w: WebView) {
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
            // Sign-in pages of third parties inside the service's page (Google's) refuse an embedded
            // view by its user agent: a desktop browser identity, at this phone's WebView version.
            userAgentString = desktopUserAgent()
        }
        // The client hints too (sec-ch-ua, navigator.userAgentData): a WebView says "Android WebView,
        // mobile" through them whatever the string says, and sign-in pages read them.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) runCatching {
            val full = Regex("""Chrome/([\d.]+)""").find(w.settings.userAgentString)?.groupValues?.get(1) ?: "140.0.0.0"
            val major = full.substringBefore('.')
            val brands = listOf(
                UserAgentMetadata.BrandVersion.Builder().setBrand("Chromium").setMajorVersion(major).setFullVersion(full).build(),
                UserAgentMetadata.BrandVersion.Builder().setBrand("Google Chrome").setMajorVersion(major).setFullVersion(full).build(),
                UserAgentMetadata.BrandVersion.Builder().setBrand("Not:A-Brand").setMajorVersion("99").setFullVersion("99.0.0.0").build(),
            )
            WebSettingsCompat.setUserAgentMetadata(w.settings, UserAgentMetadata.Builder()
                .setBrandVersionList(brands).setFullVersion(full).setPlatform("Windows").setPlatformVersion("15.0.0")
                .setArchitecture("x86").setBitness(64).setMobile(false).setModel("").build())
        }
        w.webViewClient = object : SafeWebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = handle(request.url)
            override fun onPageFinished(view: WebView, url: String) { if (WebViewAge.looksLikeSignInError(view.title)) signInFailed("error page \"${view.title.orEmpty().take(60)}\"") }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) { if (request.isForMainFrame) signInFailed("load error ${error.errorCode}") }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: android.webkit.WebResourceResponse) { if (request.isForMainFrame && errorResponse.statusCode >= 400) signInFailed("HTTP ${errorResponse.statusCode}") }
        }
    }

    /** The sign-in page failed: with an old WebView, say so (once) and write it to the log. */
    private fun signInFailed(what: String) {
        // Whatever the WebView's age: the browser is offered first.
        browserButton?.let { b -> b.setTypeface(b.typeface, android.graphics.Typeface.BOLD) }
        val wv = WebViewInfo.current(this) ?: return
        if (!WebViewAge.showAfterFailure(wv.versionName, failed = true)) return
        runCatching { Diagnostics.log(applicationContext, "web", "sign-in failed ($what) on an old WebView: ${wv.packageName} ${wv.versionName}, below ${WebViewAge.MIN_MAJOR}") }
        val play = WebViewAge.hasPlayPage(wv.packageName)
        oldNotice.text = getString(R.string.webview_old_notice, wv.versionName.orEmpty()) + if (play) "\n" + getString(R.string.webview_old_update) else ""
        oldNotice.setOnClickListener(if (play) android.view.View.OnClickListener { WebViewInfo.openPlay(this, wv) } else null)
        oldNotice.isClickable = play
        oldNotice.visibility = android.view.View.VISIBLE
    }

    /** The redirect ends the flow; web links stay on the page; app schemes (Facebook's, intents) are ignored. */
    private fun handle(uri: Uri): Boolean {
        val s = uri.toString()
        if (s.startsWith(AuthFlow.REDIRECT_URI)) {
            AuthFlow.fromInAppPage(uri)
            startActivity(Intent(this, AuthCallbackActivity::class.java).setData(uri))
            finish()
            return true
        }
        return uri.scheme != "http" && uri.scheme != "https"
    }

    private fun closePopup(w: WebView) {
        popups.remove(w)
        frame.removeView(w)
        runCatching { w.destroy() }
    }

    private fun desktopUserAgent(): String = runCatching {
        val ver = Regex("""Chrome/(\d+(?:\.\d+)*)""").find(WebSettings.getDefaultUserAgent(this))?.groupValues?.get(1)
        if (ver == null) FALLBACK_UA else "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$ver Safari/537.36"
    }.getOrDefault(FALLBACK_UA)

    override fun onDestroy() {
        popups.forEach { runCatching { it.destroy() } }
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_SERVICE = "service"
        /** Offer "Open in browser" (a code flow, whose redirect a browser brings back as well). */
        const val EXTRA_BROWSER = "browser"
        /** The account is not signed in: the profile's cookies are cleared first. */
        const val EXTRA_FRESH = "fresh"
        private const val PROFILE = "trackhop-official-signin"
        private const val FALLBACK_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    }
}
