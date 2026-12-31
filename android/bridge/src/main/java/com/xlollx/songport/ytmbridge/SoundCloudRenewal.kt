package com.xlollx.songport.ytmbridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * Renews the SoundCloud session without the person: the token the sign-in kept is the mobile site's
 * `oauth_token`, which lasts about an hour, like the site's own access tokens. The site renews it
 * by itself when it is opened, so it is opened here ([SoundCloudHost.openSite]): in the app SoundCloud's mobile site in a hidden WebView,
 * with the WebView's cookie jar (the one the sign-in left), and takes the new token the way the
 * sign-in does ([SoundCloudBridge.pick]), from the Authorization header of the page's own API
 * requests or from the `oauth_token` cookie.
 *
 * The page runs as the sign-in ran (see [WebLoginActivity.identity]): the WebView's own user agent,
 * without the app header, no script injected, every request only observed and left as the page
 * made it. Like [AmazonBridge]'s hidden player: a WebView made on the main thread, a latch, a timeout.
 *
 * When a renewal fails (no new token in time, DataDome's puzzle or block, a page that would not
 * load) the caller keeps the "sign in again" error; the log says why. Tokens are never logged.
 *
 * A page that loads and renews nothing, for a token surely over, may mean the site's own session
 * is gone (a few idle days are enough). Once is not enough to tell (a slow page, a bad moment): the
 * page is not reopened for 15 minutes, and a second such page an hour or more after the first
 * marks the session expired ([expiredAt]): no hidden page is opened again until the next sign-in. Trackhop renews the session in the background twice a day ([keepAlive])
 * so that, in use or not, the site's session never lapses.
 */
object SoundCloudRenewal {
    /** What a hidden page gave: a token other than the old one and the jar as it was then, or why not. */
    class Page(val found: SoundCloudBridge.Found?, val cookies: String?, val problem: String?)

    /** A token older than this is renewed before the next call, where its age is known. */
    const val RENEW_AFTER_MS = 50 * 60_000L
    /** One ahead-of-time attempt per this long: a page that renews nothing is not reopened on every call. */
    private const val PROACTIVE_EVERY_MS = 15 * 60_000L
    /** A token older than this is surely over: a page that renews nothing then means the site's session is gone. */
    private const val TOKEN_LIFE_MS = 65 * 60_000L

    /** What a page that loaded without renewing anything says: the site's own session is gone. */
    const val RENEWED_NOTHING = "the page loaded but renewed nothing"
    private const val EXPIRED_AT = "expiredAt"
    /** The pages that renewed nothing since the last renewal, and when the first and the last were. */
    private const val STRIKES = "renewedNothing"
    private const val FIRST_STRIKE_AT = "renewedNothingFirstAt"
    private const val LAST_STRIKE_AT = "renewedNothingLastAt"
    /** A second page that renews nothing at least this long after the first ends the session. */
    const val SECOND_STRIKE_AFTER_MS = 60 * 60_000L
    /** After a page that renewed nothing, how long no hidden page is opened again. */
    const val STRIKE_PAUSE_MS = 15 * 60_000L
    /** What a page with DataDome's check (and no renewal after it) says: not a proof the session is gone. */
    const val DATADOME_CHECKED = "the bot protection (DataDome) checked the hidden page, which then renewed nothing"

    /** What is remembered of one account while the program runs: several people may share a server. */
    private class Lately {
        val proactive = AtomicLong(0)
        /** The tokens refused lately: a page that gives one of them back has renewed nothing. */
        val refused = ConcurrentLinkedDeque<String>()
        @Volatile var lostConnection: String? = null
    }

    private val lately = ConcurrentHashMap<String, Lately>()
    private fun lately(host: SoundCloudHost) = lately.getOrPut(host.cacheScope) { Lately() }

    /**
     * Why the last [renew] failed when it was the connection (a page that did not load, its requests
     * unanswered), in the network's words; null otherwise. A refused call then says that, not that
     * the session has expired.
     */
    fun lostConnection(host: SoundCloudHost): String? = lately(host).lostConnection

    fun forget() { lately.clear() }

    /**
     * When the session was found gone for good (epoch ms, as text), or null while it can still be
     * renewed. Kept with the session: a sign-in ([SoundCloudBridge.rememberToken]) or a sign-out clears it.
     */
    fun expiredAt(host: SoundCloudHost): String? = host.get(EXPIRED_AT)

    /** The session is gone: said once, and no hidden page is opened for it again until the person signs in. */
    fun markExpired(host: SoundCloudHost, why: String) {
        if (expiredAt(host) != null) return
        host.put(EXPIRED_AT, System.currentTimeMillis().toString())
        BridgeNet.log("soundcloud", "the session has expired ($why): no more renewals until the next sign-in")
    }

    /** Forgets the pages that renewed nothing: a renewal or a sign-in. */
    fun clearStrikes(host: SoundCloudHost) {
        if (host.get(STRIKES) == null) return
        host.put(STRIKES, null); host.put(FIRST_STRIKE_AT, null); host.put(LAST_STRIKE_AT, null)
    }

    /**
     * A page renewed nothing for a token surely over: the first one is counted, and a later one an
     * hour or more after the first marks the session expired. [now] is passed in by tests.
     */
    internal fun strike(host: SoundCloudHost, now: Long = System.currentTimeMillis()) {
        val first = host.get(FIRST_STRIKE_AT)?.toLongOrNull()
        val count = (host.get(STRIKES)?.toIntOrNull() ?: 0) + 1
        host.put(STRIKES, count.toString())
        host.put(LAST_STRIKE_AT, now.toString())
        if (first == null) { host.put(FIRST_STRIKE_AT, now.toString()); return }
        if (now - first >= SECOND_STRIKE_AFTER_MS) markExpired(host, "$RENEWED_NOTHING, $count times over ${(now - first) / 60_000} minutes")
    }

    /** Whether a page renewed nothing less than 15 minutes ago: not reopened yet. */
    private fun pausedAfterStrike(host: SoundCloudHost, now: Long = System.currentTimeMillis()): Boolean =
        host.get(LAST_STRIKE_AT)?.toLongOrNull()?.let { now - it in 0 until STRIKE_PAUSE_MS } ?: false

    /**
     * The background renewal (Trackhop's keep-alive, twice a day): one hidden page, whatever the
     * token's age, so the site's session and its cookies stay alive between uses. Nothing when not
     * signed in or already expired. One log line. True when the session was renewed.
     */
    fun keepAlive(host: SoundCloudHost): Boolean {
        if (host.cookies() == null || expiredAt(host) != null) return false
        // A token renewed less than ~50 minutes ago: the session is alive, nothing to do.
        SoundCloudBridge.tokenAt(host)?.let { if (System.currentTimeMillis() - it < RENEW_AFTER_MS) return false }
        lately(host).proactive.set(System.currentTimeMillis())
        return renew(host, SoundCloudBridge.token(host), "keep-alive", quiet = true, ahead = true)
    }

    /** Whether the kept token has surely run out; a token of unknown age (an older session) is not taken as over. */
    private fun tokenOver(host: SoundCloudHost): Boolean =
        SoundCloudBridge.tokenAt(host)?.let { System.currentTimeMillis() - it > TOKEN_LIFE_MS } ?: false

    /**
     * Before a call: when the token is older than about 50 minutes ([SoundCloudBridge.tokenAt]),
     * renewed ahead of time, at most once every 15 minutes. A failure here is only logged: the call
     * goes on with the token there is, and a refusal renews again.
     */
    fun renewIfOld(host: SoundCloudHost) {
        if (expiredAt(host) != null) return
        val at = SoundCloudBridge.tokenAt(host) ?: return
        val now = System.currentTimeMillis()
        val age = now - at
        if (age < RENEW_AFTER_MS) return
        val last = lately(host).proactive.get()
        if (now - last < PROACTIVE_EVERY_MS || !lately(host).proactive.compareAndSet(last, now)) return
        renew(host, SoundCloudBridge.token(host), "the token is ${age / 60_000} minutes old", ahead = true)
    }

    /**
     * Opens the hidden page and keeps the new token it gives. [refused] is the token a call was just
     * refused with: when the kept one is already another (renewed a moment ago by another call), that
     * one is used without opening anything. True when there is a new token to retry with.
     * A session already expired ([expiredAt]) opens nothing. [quiet]: one log line, the outcome.
     * [ahead]: before any refusal, so a page that renews a token still valid for a few minutes
     * proves nothing; only a token surely over, or refused, ends the session when nothing is renewed.
     */
    fun renew(host: SoundCloudHost, refused: String?, why: String, quiet: Boolean = false, ahead: Boolean = false): Boolean = synchronized(lately(host)) { renewing(host, refused, why, quiet, ahead) }

    private fun renewing(host: SoundCloudHost, refused: String?, why: String, quiet: Boolean, ahead: Boolean): Boolean {
        val own = lately(host)
        val turn = host.turn.now
        val current = SoundCloudBridge.token(host)
        own.lostConnection = null
        if (current != null && current != refused) return true
        if (expiredAt(host) != null) return false
        // A page renewed nothing a moment ago: not reopened on every call (the owner's log had six in two minutes).
        if (pausedAfterStrike(host)) return false
        val started = System.currentTimeMillis()
        if (!quiet) BridgeNet.log("soundcloud", "renewing the session in a hidden page ($why)")
        if (!ahead) rememberRefused(host, refused)
        val page = runCatching { host.openSite(current) }.getOrElse { Page(null, null, it.message ?: it.javaClass.simpleName) }
        // A token refused a moment ago, given back by the page, is no renewal.
        val found = page.found?.takeIf { !own.refused.contains(it.token) }
        if (found == null || found.token == current) {
            val problem = page.problem ?: if (page.found != null) RENEWED_NOTHING else "the page gave no new token"
            BridgeNet.log("soundcloud", "the session could not be renewed${if (quiet) " ($why)" else ""}: $problem")
            if (problem == RENEWED_NOTHING && (!ahead || tokenOver(host))) strike(host)
            if (NetWords.readable(problem)) own.lostConnection = problem
            return false
        }
        // Signed out (or in again) while the page was open: what it gave is that session's no more.
        val kept = host.turn.during(turn) {
            clearStrikes(host)
            SoundCloudBridge.rememberRenewedToken(host, found)
            page.cookies?.takeIf { it.isNotBlank() }?.let { host.saveCookies(it) }
        }
        if (!kept) return false
        BridgeNet.log("soundcloud", "session renewed in a hidden page${if (quiet) " ($why)" else ""}: new token from ${found.source} in ${(System.currentTimeMillis() - started) / 1000} s")
        return true
    }

    /**
     * The token a renewal found: the page's Authorization header first, then the cookie of any
     * SoundCloud host, as at sign-in, and only one other than [old] (the page may send the old one
     * before it renews). A cookie counts only when the page changed it: [before] is each site's
     * `oauth_token` when the page was opened, and a token already in the jar then is an older one
     * left there (the owner's log, 25/11: a stale cookie taken "in 1 s", refused at once, twice).
     */
    fun newToken(header: SoundCloudBridge.Found?, cookies: Map<String, String?>, old: String?, before: Map<String, String?> = emptyMap()): SoundCloudBridge.Found? {
        val fresh = header?.takeIf { it.token != old }
        val jars = cookies.mapValues { (site, jar) ->
            jar?.takeIf { SoundCloudBridge.oauthToken(it).let { t -> t != old && t != before[site] } }
        }
        return SoundCloudBridge.pick(fresh, jars, null)
    }

    private fun rememberRefused(host: SoundCloudHost, token: String?) {
        val refused = lately(host).refused
        if (token == null || refused.contains(token)) return
        refused.addFirst(token)
        while (refused.size > 4) refused.pollLast()
    }

    /**
     * Why a page that loaded renewed nothing: DataDome's check, the page's own requests that got no
     * answer ([netFailed], the connection: not counted against the session, see [strike]), or the
     * site's session gone ([RENEWED_NOTHING]).
     */
    internal fun settled(checked: Boolean, netFailed: String?): String = when {
        checked -> DATADOME_CHECKED
        netFailed != null -> "the page loaded but renewed nothing: $netFailed"
        else -> RENEWED_NOTHING
    }

    /** Why a DataDome page ends a renewal: there is nobody to solve or wait out anything in a hidden page. */
    fun dataDomeProblem(kind: DataDome.Kind): String? = when (kind) {
        DataDome.Kind.CAPTCHA -> "the bot protection (DataDome) showed a puzzle in the hidden page, which only a person can solve"
        DataDome.Kind.BLOCKED -> "the bot protection (DataDome) blocked the hidden page"
        DataDome.Kind.CHECK -> null
    }
}
