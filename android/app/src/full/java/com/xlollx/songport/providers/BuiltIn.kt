package com.xlollx.songport.providers

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.xlollx.songport.ytmbridge.AmazonCaptureActivity
import com.xlollx.songport.ytmbridge.AmazonLoginActivity
import com.xlollx.songport.ytmbridge.BridgeCore
import com.xlollx.songport.ytmbridge.LoginActivity
import com.xlollx.songport.ytmbridge.VerifyActivity
import com.xlollx.songport.ytmbridge.WebLoginActivity
import com.xlollx.songport.ytmbridge.YtmClient
import com.xlollx.songport.ytmbridge.pending

/**
 * GitHub and F-Droid build: the web connectors (YouTube Music, Amazon Music, the Spotify, Apple Music,
 * Deezer and LiveOne web sign-in, SoundCloud) run inside Trackhop, from the :bridge module. They answer the same methods the Trackhop
 * Bridge app answers through its ContentProvider, called in-process: no second app, no signature check.
 */
object BuiltIn {
    const val available = true

    /** Connectors in a Gradle module of their own ([ConnectorModule]), which only this build depends on. */
    fun ownConnectors(): List<Providers.Factory> = listOf(com.xlollx.songport.yandex.YandexModule()).connectors()

    /** Read-only link sources that no store build has, not even through a plugin (their texts are src/full/res/values/links.xml). */
    fun ownLinkSources(): List<MusicProvider> = listOf(LineMusicProvider, AwaProvider, MiguProvider)

    /** The web connectors' own HTTP clients join the app's connections log. */
    fun onAppStart(ctx: Context, interceptor: okhttp3.Interceptor) {
        val app = ctx.applicationContext
        com.xlollx.songport.ytmbridge.BridgeNet.interceptor = interceptor
        com.xlollx.songport.ytmbridge.BridgeNet.logSink = { tag, message -> com.xlollx.songport.data.Diagnostics.log(app, tag, message) }
        // The web sign-ins' own questions wear the app's style.
        com.xlollx.songport.ytmbridge.SheetLook.colors = { com.xlollx.songport.ui.sheetColors(it) }
        com.xlollx.songport.sync.TikTokShare.recognizer = PluginRelay.recognizer(app)
        // Concerts: Vivaticket's dates in Italy, read from its site (unofficial; asked by this app itself here,
        // in the store builds only through a connector plugin that reads it: see PluginRelay.install).
        com.xlollx.songport.sync.Vivaticket.enabled = true
        // Last.fm without a working API key (#134): the public profile pages, read only (unofficial too).
        LastFmWeb.enabled = true
        // and TicketOne's, its pages read in a WebView out of sight (unofficial too).
        com.xlollx.songport.sync.TicketOne.reader = PluginRelay.ticketOneReader(app)
        // Last.fm's pages asked as this phone's browser engine asks (#238) and, when the site answers a browser check, read once in a WebView out of sight.
        LastFmWeb.browserUserAgent = { com.xlollx.songport.ui.LastFmHiddenPage.userAgent(app) }
        LastFmWeb.pageReader = com.xlollx.songport.ui.LastFmHiddenPage.reader(app)
        LastFmWeb.pageWriter = com.xlollx.songport.ui.LastFmHiddenPage.writer(app)
        AmazonCaptureActivity.forgetOld(app)
        // The do-it-yourself services: asked for only while their switch is on (DiySwitch).
        com.xlollx.songport.diy.AppDiy.install(app)
    }

    /**
     * setlist.fm's own site in the app, without a setlist.fm key: the person browses it ([artist]'s
     * search, or a pasted [link]) and makes a playlist of the concert page they open. Its label first.
     */
    fun setlistSite(ctx: Context, artist: String?, link: String? = null): Pair<String, Intent>? =
        ctx.getString(com.xlollx.songport.R.string.setlists_browse) to com.xlollx.songport.ui.SetlistSiteActivity.intent(ctx, artist, link)

    /** The app is in the background with nothing to do: the web players' hidden pages no call needs are closed. */
    fun releaseIdle() = BridgeCore.releaseIdle()

    fun call(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle =
        BridgeCore.call(ctx.applicationContext, method, arg, extras)

    /** The sign-in screen of [action]; [slot] names an extra account ("2", "3"…), "" the primary one. */
    fun loginIntent(ctx: Context, action: String, slot: String = ""): Intent? = when (action) {
        YouTubeBridgeProvider.LOGIN_ACTION -> Intent(ctx, LoginActivity::class.java).apply { if (slot.isNotEmpty()) putExtra(BridgePlugin.EXTRA_SLOT, slot) }
        AmazonBridgeProvider.LOGIN_ACTION -> Intent(ctx, AmazonLoginActivity::class.java)
        SpotifyBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.SPOTIFY, slot)
        AppleBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.APPLE, slot)
        DeezerBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.DEEZER, slot)
        SoundCloudBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.SOUNDCLOUD)
        LiveOneBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.LIVEONE, slot)
        AnghamiBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.ANGHAMI, slot)
        QobuzBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.QOBUZ, slot)
        GaanaBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.GAANA, slot)
        AudiomackBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.AUDIOMACK, slot)
        TunefindBridgeProvider.LOGIN_ACTION -> WebLoginActivity.intent(ctx, WebLoginActivity.TUNEFIND)
        else -> null
    }

    /**
     * Extra entries for a connector's menu: Google's own page while it blocks YouTube Music, the
     * traffic capture that helps fix Amazon Music when its web player changes.
     */
    fun extraActions(ctx: Context, serviceId: String, developer: Boolean): List<Pair<String, Intent>> = when (serviceId) {
        YouTubeBridgeProvider.SERVICE ->
            if (YtmClient.Verification.pending(ctx)) listOf(ctx.getString(com.xlollx.songport.ytmbridge.R.string.bridge_verify_google) to Intent(ctx, VerifyActivity::class.java))
            else emptyList()
        // The capture is a development aid: shown only with developer options on.
        AmazonBridgeProvider.SERVICE ->
            if (developer) listOf(ctx.getString(com.xlollx.songport.ytmbridge.R.string.bridge_amazon_capture) to Intent(ctx, AmazonCaptureActivity::class.java)) else emptyList()
        else -> emptyList()
    }

    /**
     * "Sign in on last.fm (website)" (#134): last.fm's own sign-in page in a WebView, whose session
     * lets [connectorId]'s Last.fm account love tracks without an API key. Here, where the unofficial
     * sources are allowed ([LastFmWeb.enabled]); the store builds answer null.
     */
    fun lastFmWebSignIn(ctx: Context, connectorId: String): Intent? =
        if (!LastFmWeb.enabled) null else com.xlollx.songport.ui.LastFmWebLoginActivity.intent(ctx, connectorId)

    /** The traffic capture of another site's web player (a service being added): a development aid. */
    fun captureIntent(ctx: Context, url: String): Intent? = Intent(ctx, AmazonCaptureActivity::class.java).putExtra(AmazonCaptureActivity.EXTRA_URL, url)
}
