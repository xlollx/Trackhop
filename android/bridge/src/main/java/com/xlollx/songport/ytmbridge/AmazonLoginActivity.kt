package com.xlollx.songport.ytmbridge

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import kotlin.concurrent.thread

/**
 * Amazon sign-in inside a WebView. Amazon redirects music.amazon.com to the account's regional site;
 * as soon as the cookie jar of that site holds an `at-*` token the session is stored encrypted and
 * the screen closes. The account name is fetched afterwards and is not required: a web player that
 * answers something unexpected must not leave the user trapped in this screen, so there is also a
 * "Done" button that closes it with whatever session is there.
 */
class AmazonLoginActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) { super.attachBaseContext(AppLocale.wrap(newBase)) }
    private lateinit var web: WebView
    private lateinit var hintView: TextView
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var left = false
    /** When the player's page first showed a signed-in cookie jar; 0 while not on the player. */
    private var signedSince = 0L
    /** The player's configuration on this sign-in (the account's store), once its page gave it. */
    @Volatile private var playerConfig: kotlinx.serialization.json.JsonObject? = null
    /** When the player's headers were first seen without its configuration yet; 0 before. */
    private var readySince = 0L
    /** The account's own regional site, once the player was found ready on another: the sign-in goes on there. */
    private var movedTo: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Disclaimer.require(this) { if (openToOtherApps() && AmazonSession.isConnected(applicationContext)) askFirst() else setup() }
    }

    /**
     * Whether other apps can start this screen: they can in Trackhop Bridge, where Trackhop starts it
     * from outside, not in Trackhop's own build. Who started it is not known there (Trackhop does not
     * start it for a result, and the released versions never will).
     */
    private fun openToOtherApps(): Boolean =
        runCatching { packageManager.getActivityInfo(componentName, 0).exported }.getOrDefault(true)

    /** Signed in already: a new sign-in replaces the session kept here, so only the person starts it. */
    private fun askFirst() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bridge_amazon_title)
            .setMessage(R.string.bridge_amazon_again)
            .setCancelable(false)
            .setPositiveButton(R.string.bridge_amazon_again_yes) { _, _ -> setup() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> setResult(RESULT_CANCELED); finish() }
            .show()
            // A tap through another app's window does not count as the person's answer.
            .getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setup() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(24, 12, 24, 12) }
        val hint = TextView(this).apply {
            text = getString(R.string.bridge_login_hint)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hintView = hint
        val doneButton = Button(this).apply {
            text = getString(R.string.bridge_login_done)
            setOnClickListener { capture(manual = true) }
        }
        bar.addView(hint); bar.addView(doneButton)
        web = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(bar); root.addView(web)
        setContentView(root)
        BridgeInsets.fit(root)

        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web, true) }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        // The desktop player: its own calls are accepted on this session (traffic capture, 1.0.57).
        web.settings.useWideViewPort = true
        web.settings.loadWithOverviewMode = true
        BridgeUa.apply(this, web)
        // The player runs here, in front of the user: the surest place to see the headers it builds
        // for its own API calls, which are the only thing carrying an access token.
        val early = AmazonBridge.install(this, web) { cfg -> playerConfig = cfg }
        web.webViewClient = object : SafeWebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (!early) view.evaluateJavascript(AmazonBridge.HOOK, null)
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (!early) view.evaluateJavascript(AmazonBridge.HOOK, null)
                if (AmazonClient.isMusicDomain(Uri.parse(url).host)) view.evaluateJavascript(AmazonBridge.CONFIG, null)
                capture()
            }
        }
        onBackPressedDispatcher.addCallback(this) {
            if (web.canGoBack()) web.goBack() else { setResult(RESULT_CANCELED); finish() }
        }
        // A new sign-in starts from an empty jar: old Amazon cookies would ride along with the new ones.
        val wiped = AmazonSession.wipeCookies()
        // And the player's headers of the last session: only those of this sign-in may close the screen.
        AmazonSession.forgetHeaders(applicationContext)
        BridgeNet.log("amazon", "sign-in started ($wiped old Amazon cookies removed first; ${BridgeUa.describe()})")
        // The site Trackhop asked for (the person's choice when adding the account), else where the
        // last session worked (kept across a sign-out), else the device country's site.
        // Without the extra (a Trackhop from before the choice), the SIM's country comes before the locale's (#10).
        val asked = intent.getStringExtra(EXTRA_SITE)?.takeIf { it in AmazonClient.DOMAINS }
        val start = AmazonSession.lastDomain(applicationContext)
        val first = AmazonClient.firstSite(asked, start, telephonyCountry(), java.util.Locale.getDefault().country)
        when {
            asked != null -> BridgeNet.log("amazon", "sign-in starts on $first, the store chosen in Trackhop")
            start != null -> if (first != DEFAULT_DOMAIN) BridgeNet.log("amazon", "sign-in starts on $first, where the last session worked")
            first != DEFAULT_DOMAIN -> BridgeNet.log("amazon", "sign-in starts on $first, the site of this device's country")
        }
        web.loadUrl("https://$first/")
        // The player is a single page app: navigation does not always report a finished page.
        handler.postDelayed(object : Runnable {
            override fun run() { if (!left && !isFinishing) { capture(); handler.postDelayed(this, 1500) } }
        }, 1500)
    }

    /** The SIM, else the network country (no permission needed); null when unknown. */
    private fun telephonyCountry(): String? = runCatching {
        val tm = getSystemService(TELEPHONY_SERVICE) as android.telephony.TelephonyManager
        tm.simCountryIso.takeIf { it.isNotBlank() } ?: tm.networkCountryIso.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Closes the screen with the session once the player has really started for this account.
     *
     * Cookies alone are not that signal. Amazon signs you in on amazon.com first, then sends an
     * Italian account to music.amazon.it, whose own sign-in hop still has to complete: closing on the
     * first `at-*` cookie kept music.amazon.com, and every later request was sent back to the sign-in
     * page. What proves the player runs is the set of headers it builds for its first call, seen by
     * the hook installed in this WebView. So the automatic close waits for those, and only after a
     * long patience on the player's page, or when the user taps Done, falls back to the cookies.
     */
    private fun capture(manual: Boolean = false) {
        if (left) return
        val cm = CookieManager.getInstance()
        val app = applicationContext
        val current = Uri.parse(web.url ?: "").host?.takeIf { AmazonClient.isMusicDomain(it) }
        // Amazon runs the player for a signed-out visitor too (26/11: its headers were there one second
        // after the sign-in page opened, and the screen closed on music.amazon.com as soon as the
        // password went in, before the account's own site). Headers and a configuration seen while no
        // Amazon site holds a signed-in session are that visitor's: forgotten, so only the player of
        // the signed-in account can say where the account belongs.
        if (!manual && AmazonClient.DOMAINS.keys.none { AmazonSession.looksSignedIn(cm.getCookie("https://$it")) }) {
            if (AmazonSession.headersAt(app) != 0L) AmazonSession.forgetHeaders(app)
            playerConfig = null
            readySince = 0L
        }
        // Moved to the account's own site: ready once the player there has made its call.
        val ready = AmazonBridge.ready(app) && movedTo.let { it == null || AmazonSession.headersHost(app) == it }

        if (!manual && ready && movedTo == null) {
            val seenOn = AmazonSession.headersHost(app) ?: current
            val cfg = playerConfig
            if (cfg == null && seenOn != null) {
                // The account's store is in the player's configuration: a few seconds to read it first.
                if (readySince == 0L) readySince = System.currentTimeMillis()
                if (System.currentTimeMillis() - readySince < CONFIG_WAIT_MS) return
            }
            val c = cfg?.let { AmazonClient.Config(it) }
            val home = seenOn?.let { AmazonClient.regionalDomain(it, AmazonSession.gqlHost(app), c?.raw?.get("marketplaceId")?.let { m -> (m as? kotlinx.serialization.json.JsonPrimitive)?.content }, c?.musicTerritory) }
            if (home != null) {
                movedTo = home
                signedSince = 0L
                BridgeNet.log("amazon", "the player started on $seenOn, but the account belongs to $home: the sign-in goes on there")
                web.loadUrl("https://$home/")
                return
            }
        }

        if (!manual && !ready) {
            // On the player's page with a signed-in jar: tell the user why the screen stays, and start
            // the patience clock. Off the player (a sign-in page again): reset it, the user is typing.
            val onPlayer = current != null && AmazonSession.looksSignedIn(cm.getCookie("https://$current"))
            if (!onPlayer) { signedSince = 0L; hintView.text = getString(R.string.bridge_login_hint); return }
            if (signedSince == 0L) { signedSince = System.currentTimeMillis(); hintView.text = getString(R.string.bridge_login_finishing) }
            if (System.currentTimeMillis() - signedSince < PATIENCE_MS) return
        }

        // The site to keep: where the player's headers were seen, else the player page on screen;
        // any signed-in Amazon domain only as a last resort (Done, or patience over).
        val candidates = listOfNotNull(movedTo, AmazonSession.headersHost(app).takeIf { ready }, current) + AmazonClient.DOMAINS.keys
        val hit = candidates.distinct()
            .map { it to cm.getCookie("https://$it") }
            .firstOrNull { (_, ck) -> AmazonSession.looksSignedIn(ck) }
        if (hit == null) {
            if (manual) Toast.makeText(this, R.string.bridge_login_not_signed_in, Toast.LENGTH_LONG).show()
            return
        }
        val host = hit.first
        val cookies = hit.second ?: return
        val turn = AmazonSession.turn.next { AmazonSession.save(app, cookies, host, null) }
        AmazonClient.forgetConfig()
        BridgeNet.log("amazon", "connected on $host (${if (ready) "player started" else if (manual) "Done tapped" else "after waiting"}, " +
            "${cookies.split(';').size} cookies)")
        // The display name comes from the player configuration; a failure here is not a failed login.
        thread {
            val name = runCatching { AmazonClient(app).config(host, cookies).customerName }.getOrNull()
            if (name != null) AmazonSession.turn.during(turn) { AmazonSession.saveAccount(app, name) }
        }
        leave()
    }

    private fun leave() {
        if (left) return
        left = true
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        const val ACTION = "com.xlollx.songport.ytmbridge.AMAZON_LOGIN"
        /** Optional extra from Trackhop: a key of [AmazonClient.DOMAINS], the Amazon store the account belongs to. */
        const val EXTRA_SITE = "site"
        /** Where a sign-in starts when no session worked here before: Amazon moves the account to its own site. */
        private const val DEFAULT_DOMAIN = "music.amazon.com"
        /** How long the player's configuration (the account's store) is waited for once its headers are seen. */
        private const val CONFIG_WAIT_MS = 10_000L
        /** How long to stay on the player's page waiting for its first call before settling for the cookies. */
        private const val PATIENCE_MS = 60_000L
    }
}
