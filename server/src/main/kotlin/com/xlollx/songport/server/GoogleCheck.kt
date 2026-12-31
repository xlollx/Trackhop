package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.ytmbridge.YtmClient
import java.util.concurrent.ConcurrentHashMap

/**
 * Google's own page when it blocks this address on YouTube Music, shown to the person, as Android's VerifyActivity:
 * what it says is theirs to read, and a check it may carry is theirs to pass. Nothing here answers it. Null [open]
 * (Docker and Desktop): the block is only waited out.
 */
internal object GoogleCheck {
    /** Shows Google's page (null: YouTube Music's own) in the account's browser; true once Google let the person on. */
    @Volatile var open: ((profile: String, page: String?) -> Boolean)? = null
    private val shown = ConcurrentHashMap.newKeySet<String>()

    fun offered(env: ServerEnv, p: CookieConnector): Boolean =
        open != null && p is YtmServerProvider && YtmClient.Verification.pending(YtmServerProvider.verification(env))

    fun show(env: ServerEnv, p: CookieConnector) {
        val profile = BrowserEngine.profile(env.dataDir, p.id)
        if (!offered(env, p) || !shown.add(profile)) return
        val store = YtmServerProvider.verification(env)
        Thread {
            try { if (open?.invoke(profile, YtmClient.Verification.html(store)) == true) { YtmClient.Verification.passed(store); env.log("ytm", "Google's page let the person on: the block is over") } }
            catch (e: Exception) { env.log("ytm", "Google's page could not be shown (${e.message ?: e.javaClass.simpleName})") }
            finally { shown.remove(profile) }
        }.start()
    }
}

internal fun Web.googleCheckCard(p: CookieConnector): String = if (!GoogleCheck.offered(env, p)) "" else
    """<div class="card"><p>${h(env.text("ios_verify_hint"))}</p>${Html.postButton("/connectors/${q(p.id)}/google-check", env.text("ios_verify_google"), "secondary")}</div>"""
