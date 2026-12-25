package com.xlollx.songport.ytmbridge

import android.content.Context

/**
 * Tunefind's signed-in extras ([TunefindWebClient]): the person signs in on tunefind.com's own
 * page inside a WebView (Google or e-mail); the site's session is its cookies, which the sign-in
 * screen keeps encrypted in [session] once the site says the page is signed in (`/api-request/me`
 * says `authenticated`). One account.
 */
object TunefindBridge {
    val session = WebSession("tunefind", listOf("tunefind.com", "www.tunefind.com"))

    fun session(slot: String): WebSession = session.forSlot(slot)

    /** The cookies of tunefind.com in [jar], kept as the session of [slot]; the account's name once known. */
    fun keep(ctx: Context, jar: String, slot: String = Slots.PRIMARY, account: String? = null) {
        session(slot).save(ctx, jar, account)
    }

    fun host(ctx: Context, slot: String = Slots.PRIMARY): WebHost = object : WebHost {
        private val sess = session(slot)
        private val turn = sess.turn.now
        override fun cookies(): String? = sess.cookies(ctx)
        override fun account(): String? = sess.account(ctx)
        override fun get(key: String): String? = sess.get(ctx, key)
        /** Nothing for a session signed out meanwhile. */
        override fun put(key: String, value: String?) { sess.turn.during(turn) { sess.put(ctx, key, value) } }
        override val userAgent: String get() = BridgeUa.desktop(ctx)
        override val slot: String get() = sess.slot
    }
}

/** The client as the app builds it, from a Context. */
fun TunefindWebClient(ctx: Context, slot: String = Slots.PRIMARY): TunefindWebClient = TunefindWebClient(TunefindBridge.host(ctx, slot))
