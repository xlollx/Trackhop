package com.xlollx.songport.ytmbridge

import android.content.Context

/**
 * QQ Music through y.qq.com's web player ([QqMusicWebClient]): the user signs in once on the site's own
 * page inside a WebView (with QQ or WeChat); the site keeps the account's number and its music key in
 * cookies, which the sign-in screen reads from the cookie jar (or takes from the clipboard) and keeps
 * encrypted in [session].
 */
object QqMusicBridge {
    val session = WebSession("qqmusic", listOf("y.qq.com", "qq.com"))

    /** The session of one account: the primary's, or an extra slot's own (see [Slots]). */
    fun session(slot: String): WebSession = session.forSlot(slot)

    /** The app's side of [QqMusicWebClient]: the WebView sign-in in [session]. */
    fun host(ctx: Context, slot: String = Slots.PRIMARY): WebHost = object : WebHost {
        private val sess = session(slot)
        private val turn = sess.turn.now
        /** The WebView's jar while it still holds the sign-in, the copy saved at sign-in otherwise; only the cookies the calls need, of all those of qq.com. */
        override fun cookies(): String? {
            val stored = sess.cookies(ctx) ?: return null
            return runCatching { sess.jar().getCookie(QqMusicWebClient.SITE) }.getOrNull()?.let { QqMusicWebClient.sessionIn(it) } ?: stored
        }
        override fun account(): String? = sess.account(ctx)
        override fun get(key: String): String? = sess.get(ctx, key)
        /** Nothing for a session signed out meanwhile. */
        override fun put(key: String, value: String?) { sess.turn.during(turn) { sess.put(ctx, key, value) } }
        override val userAgent: String get() = BridgeUa.desktop(ctx)
        override val slot: String get() = sess.slot
    }

    /** Asks for the playlists with [cookies], kept nowhere: throws what is wrong with them. Blocking. */
    fun tried(ctx: Context, cookies: String): String = QqMusicWebClient(object : WebHost {
        override fun cookies(): String = cookies
        override fun account(): String? = null
        override fun get(key: String): String? = null
        override fun put(key: String, value: String?) {}
        override val userAgent: String = BridgeUa.desktop(ctx)
        override val cacheScope: String get() = "tried"
    }).probe()

    /** The account's name, read once after sign-in. Blocking; never on the main thread. */
    fun accountName(ctx: Context, slot: String = Slots.PRIMARY): String? = QqMusicWebClient(ctx.applicationContext, slot).probe()
}

/** The client as the app builds it, from a Context; [slot] names an extra account. */
fun QqMusicWebClient(ctx: Context, slot: String = Slots.PRIMARY): QqMusicWebClient = QqMusicWebClient(QqMusicBridge.host(ctx, slot))
