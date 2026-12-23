package com.xlollx.songport.ytmbridge

import android.content.Context

/**
 * Audiomack through audiomack.com's web player ([AudiomackWebClient]): the user signs in once on
 * Audiomack's own page inside a WebView (e-mail, Google, Apple, Facebook); the site then keeps its
 * session in two cookies (`otoken`, `osecret`), which the sign-in screen reads from the cookie jar
 * and keeps encrypted in [session]. The site's own values for signing requests are read from its
 * scripts by the client, never kept in Trackhop's sources.
 */
object AudiomackBridge {
    val session = WebSession("audiomack", listOf("audiomack.com", "www.audiomack.com", "api.audiomack.com"))
    const val ORIGIN = AudiomackWebClient.SITE
    const val LOGIN_URL = AudiomackWebClient.LOGIN_URL

    /** The session of one account: the primary's, or an extra slot's own (see [Slots]). */
    fun session(slot: String): WebSession = session.forSlot(slot)

    /** Signed in: both of the site's session cookies are there. */
    fun signedIn(cookies: String?): Boolean = AudiomackWebClient.sessionIn(cookies) != null

    /** The app's side of [AudiomackWebClient]: the WebView sign-in in [session]. */
    fun host(ctx: Context, slot: String = Slots.PRIMARY): WebHost = object : WebHost {
        private val sess = session(slot)
        private val turn = sess.turn.now
        /** The WebView's jar while it still holds the sign-in, the copy saved at sign-in otherwise. */
        override fun cookies(): String? {
            val stored = sess.cookies(ctx) ?: return null
            val live = runCatching { sess.jar().getCookie(ORIGIN) }.getOrNull()
            return if (signedIn(live)) live!! else stored
        }
        override fun account(): String? = sess.account(ctx)
        override fun get(key: String): String? = sess.get(ctx, key)
        /** Nothing for a session signed out meanwhile. */
        override fun put(key: String, value: String?) { sess.turn.during(turn) { sess.put(ctx, key, value) } }
        override val userAgent: String get() = BridgeUa.desktop(ctx)
        override val slot: String get() = sess.slot
    }

    /** The account's name, read once after sign-in. Blocking; never on the main thread. */
    fun accountName(ctx: Context, slot: String = Slots.PRIMARY): String? = AudiomackWebClient(ctx.applicationContext, slot).probe()
}

/** The client as the app builds it, from a Context; [slot] names an extra account. */
fun AudiomackWebClient(ctx: Context, slot: String = Slots.PRIMARY): AudiomackWebClient = AudiomackWebClient(AudiomackBridge.host(ctx, slot))
