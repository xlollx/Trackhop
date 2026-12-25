package com.xlollx.songport.ytmbridge

import android.content.Context

/**
 * Qobuz through play.qobuz.com's web player ([QobuzWebClient]): the user signs in once on Qobuz's
 * own page inside a WebView (email, Google, Apple, Facebook); the player then sends its session
 * (`X-User-Auth-Token`) and its app id (`X-App-Id`) as headers of every API request, which the
 * sign-in screen reads as the requests go by and keeps encrypted in [session]. Where the in-app
 * sign-in cannot finish, a request copied from a desktop browser's developer tools (or the token
 * alone) can be pasted.
 */
object QobuzBridge {
    val session = WebSession("qobuz", listOf("play.qobuz.com", "qobuz.com", "www.qobuz.com"))
    /** What the session's "cookies" hold: the session lives in the token, not in cookies. */
    private const val MARK = "qobuz=1"

    /** The session of one account: the primary's, or an extra slot's own (see [Slots]). */
    fun session(slot: String): WebSession = session.forSlot(slot)

    /** The token and app id of a player request to [url] with [headers], when it carries a signed-in session. */
    fun fromRequest(url: String, headers: Map<String, String>?): Pair<String, String?>? = QobuzWebClient.sessionOf(url, headers)

    /**
     * Keeps the token in [pasted] (with the player's app id, when known); what is wrong, or null.
     * [fromPage]: read from the player in the sign-in's page, whose cookies are its site session
     * and stay (a refused token is renewed from them, see [QobuzRenewal]); a pasted session clears
     * them, so a renewal never picks up another account the page was signed in with.
     */
    fun keep(ctx: Context, pasted: String, appId: String? = null, account: String? = null, slot: String = Slots.PRIMARY, fromPage: Boolean = false): String? {
        val (token, seenApp) = QobuzWebClient.sessionIn(pasted) ?: return "no Qobuz session in it"
        val sess = session(slot)
        if (fromPage) sess.forgetStored(ctx) else sess.makeRoom(ctx)
        QobuzRenewal.forget(sess.slot)
        sess.put(ctx, QobuzWebClient.TOKEN, token)
        (appId ?: seenApp)?.let { sess.put(ctx, QobuzWebClient.APP_ID, it) }
        sess.save(ctx, MARK, account ?: "Qobuz")
        return null
    }

    /** Names the account once the session has been tried. */
    fun name(ctx: Context, account: String, slot: String = Slots.PRIMARY) { val sess = session(slot); sess.name(ctx, sess.turn.now, account) }

    /** The app's side of [QobuzWebClient]: the session kept at sign-in. */
    /** [renews]: a refused session is renewed in a hidden page; not while the sign-in tries the one it just read. */
    fun host(ctx: Context, slot: String = Slots.PRIMARY, renews: Boolean = true): WebHost = object : WebHost {
        private val sess = session(slot)
        private val turn = sess.turn.now
        override fun cookies(): String? = sess.cookies(ctx)
        override fun account(): String? = sess.account(ctx)
        override fun get(key: String): String? = sess.get(ctx, key)
        /** Nothing for a session signed out meanwhile. */
        override fun put(key: String, value: String?) { sess.turn.during(turn) { sess.put(ctx, key, value) } }
        override val userAgent: String get() = BridgeUa.desktop(ctx)
        override val slot: String get() = sess.slot
        override fun renewSession(refused: String?): Boolean = renews && QobuzRenewal.renew(ctx, sess.slot, refused)
    }
}

/** The client as the app builds it, from a Context; [slot] names an extra account. */
fun QobuzWebClient(ctx: Context, slot: String = Slots.PRIMARY, renews: Boolean = true): QobuzWebClient = QobuzWebClient(QobuzBridge.host(ctx, slot, renews))
