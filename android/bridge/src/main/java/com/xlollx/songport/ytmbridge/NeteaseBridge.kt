package com.xlollx.songport.ytmbridge

import android.content.Context

/**
 * NetEase Cloud Music through music.163.com's web player ([NeteaseWebClient]): the user signs in once on
 * NetEase's own page inside a WebView; the site keeps its session in the `MUSIC_U` cookie, which the
 * sign-in screen reads from the cookie jar (or takes from the clipboard) and keeps encrypted in [session].
 * Before the page a notice says that NetEase suspends accounts used by programs ([Disclaimer.warn]).
 */
object NeteaseBridge {
    val session = WebSession("netease", listOf("music.163.com", "163.com"))

    /** The session of one account: the primary's, or an extra slot's own (see [Slots]). */
    fun session(slot: String): WebSession = session.forSlot(slot)

    /** The app's side of [NeteaseWebClient]: the WebView sign-in in [session]. */
    fun host(ctx: Context, slot: String = Slots.PRIMARY): WebHost = object : WebHost {
        private val sess = session(slot)
        private val turn = sess.turn.now
        /** The WebView's jar while it still holds the sign-in, the copy saved at sign-in otherwise. */
        override fun cookies(): String? {
            val stored = sess.cookies(ctx) ?: return null
            val live = runCatching { sess.jar().getCookie(NeteaseWebClient.SITE) }.getOrNull()
            return if (NeteaseWebClient.signedIn(live)) live!! else stored
        }
        override fun account(): String? = sess.account(ctx)
        override fun get(key: String): String? = sess.get(ctx, key)
        /** Nothing for a session signed out meanwhile. */
        override fun put(key: String, value: String?) { sess.turn.during(turn) { sess.put(ctx, key, value) } }
        override val userAgent: String get() = BridgeUa.desktop(ctx)
        override val slot: String get() = sess.slot
    }

    /** Calls the account's page with [cookies], kept nowhere: throws what is wrong with them. Blocking. */
    fun tried(ctx: Context, cookies: String): String = NeteaseWebClient(object : WebHost {
        private val kept = HashMap<String, String?>()
        override fun cookies(): String = cookies
        override fun account(): String? = null
        override fun get(key: String): String? = kept[key]
        override fun put(key: String, value: String?) { kept[key] = value }
        override val userAgent: String = BridgeUa.desktop(ctx)
        override val cacheScope: String get() = "tried"
    }).probe()

    /** A new sign-in may be another account: its number and its liked songs' playlist are asked for again. */
    fun forgetAccount(ctx: Context, slot: String) { session(slot).let { it.put(ctx, NeteaseWebClient.UID, null); it.put(ctx, NeteaseWebClient.LIKED_ID, null) } }

    /** The account's name, read once after sign-in. Blocking; never on the main thread. */
    fun accountName(ctx: Context, slot: String = Slots.PRIMARY): String? = NeteaseWebClient(ctx.applicationContext, slot).probe()
}

/** The client as the app builds it, from a Context; [slot] names an extra account. */
fun NeteaseWebClient(ctx: Context, slot: String = Slots.PRIMARY): NeteaseWebClient = NeteaseWebClient(NeteaseBridge.host(ctx, slot))
