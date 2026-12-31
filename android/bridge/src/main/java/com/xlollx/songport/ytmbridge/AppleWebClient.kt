package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The two tokens of Apple Music's web player, wherever Trackhop runs (no Android in this file: the
 * server build compiles it too).
 *
 * The player at music.apple.com ships Apple's own developer token inside its JavaScript, and after the
 * sign-in it keeps the music user token in the `media-user-token` cookie. [host] holds that cookie and
 * what is learnt; [player] is the last way to the developer token, the player's own page run where
 * there is a browser engine (null: none, or nothing found).
 */
class AppleWebClient(private val host: WebHost, private val player: () -> String? = { null }) {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(BrowserHeaders { host.identity }).withHook().build()

    /** The music user token of the session; null when not signed in. */
    fun userToken(): String? = userToken(host.cookies())

    /**
     * Apple's web developer token. The player itself (the `Authorization` header of its API calls, or
     * MusicKit's instance) is the reliable source, kept with [remember]; scraping the player's
     * JavaScript is the way without a page. A token past its expiry is still handed over when nothing
     * better is found: the player's own lasts months, and a stale one fails with a clear 401 rather
     * than with "no token".
     */
    fun developerToken(): String = synchronized(LOCKS.getOrPut(host.cacheScope) { Any() }) {
        val stored = host.get(DEV_TOKEN)
        if (stored != null) {
            val exp = host.get(DEV_TOKEN_EXP)?.toLongOrNull() ?: 0
            if (exp - 3_600_000 > System.currentTimeMillis()) return stored
        }
        // The scrape is quick when it works; when it failed last time (within a week) the off-screen
        // player goes first, since the bundles probably still hide the token.
        val scrapeFailedAt = host.get(SCRAPE_FAILED)?.toLongOrNull() ?: 0
        val webFirst = scrapeFailedAt > System.currentTimeMillis() - 7L * 24 * 3_600_000
        if (webFirst) player()?.let { return keep(it) }
        val scraped = runCatching { scrape() }
        scraped.getOrNull()?.let { host.put(SCRAPE_FAILED, null); return it }
        // The connection, not the player's scripts: nothing learnt about where the token is, no
        // "sign in again" (the session is fine), and no off-screen player that could not load either.
        val lost = scraped.exceptionOrNull()?.let { NetWords.transport(it) != null || NetWords.readable(it.message) } == true
        if (lost) return stored ?: throw BridgeException("Apple Music: the developer token could not be fetched (${NetWords.of(scraped.exceptionOrNull()!!)})", scraped.exceptionOrNull())
        host.put(SCRAPE_FAILED, System.currentTimeMillis().toString())
        // The player's own API calls carry the token: load it off screen and take it from there.
        if (!webFirst) player()?.let { return keep(it) }
        return stored ?: throw BridgeException("${scraped.exceptionOrNull()?.message ?: "Apple Music: developer token not found"}. Disconnect Apple Music and sign in again: the sign-in screen takes the token from the player itself")
    }

    /** Keeps a developer token seen in the player; false when it is not one. */
    fun remember(jwt: String?): Boolean {
        val tok = jwt?.trim()?.removePrefix("Bearer ")?.trim() ?: return false
        if (!isJwt(tok)) return false
        if (host.get(DEV_TOKEN) == tok) return true
        put(tok, 30)
        return true
    }

    private fun put(jwt: String, daysUnsaid: Int) {
        val exp = jwtExpiry(jwt) ?: (System.currentTimeMillis() + daysUnsaid * 24L * 3_600_000)
        host.put(DEV_TOKEN, jwt)
        host.put(DEV_TOKEN_EXP, exp.toString())
    }

    private fun keep(jwt: String): String = jwt.also { put(it, 7) }

    private fun scrape(): String = runCatching { scrapePage(HOME) }
        .recoverCatching { scrapePage("$ORIGIN/us/browse") }
        .getOrThrow()

    private fun scrapePage(page: String): String {
        val html = get(page)
        // The token has been in the main bundle (/assets/index-*.js); take any same-origin script in
        // page order, main bundle first, and the page itself in case it moves inline.
        findJwt(html)?.let { return keep(it) }
        val scripts = Regex("""(?:src|href)="((?:https://music\.apple\.com)?/assets/[^"]+\.js)"""").findAll(html)
            .map { it.groupValues[1].removePrefix(ORIGIN) }.distinct().toList()
            .sortedBy { if (it.contains("/index")) 0 else 1 }
        if (scripts.isEmpty()) throw BridgeException("Apple Music: player script not found")
        for (path in scripts) {
            val js = runCatching { get("$ORIGIN$path") }.getOrNull() ?: continue
            findJwt(js)?.let { return keep(it) }
        }
        throw BridgeException("Apple Music: developer token not found in the player script")
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", host.userAgent).header("Accept", "*/*").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw BridgeException("Apple Music ${resp.code} for $url")
            return resp.body?.string() ?: ""
        }
    }

    /** What the account's own storefront call answered: Apple's status, and the storefront (it, de, us…) when it named one. */
    class Me(val code: Int, val storefront: String?)

    /** One signed-in call, the lightest there is. */
    fun me(user: String): Me {
        val req = Request.Builder().url("$AMP/v1/me/storefront")
            .header("Authorization", "Bearer ${developerToken()}")
            .header("Music-User-Token", user)
            .header("media-user-token", user)
            .header("Origin", ORIGIN)
            .header("Referer", HOME)
            .header("User-Agent", host.userAgent)
            .build()
        return http.newCall(req).execute().use { r ->
            val body = r.body?.string() ?: ""
            Me(r.code, runCatching { parseJson(body) }.getOrNull()["data"][0]["id"].str)
        }
    }

    /**
     * Trackhop's keep-alive: one signed-in call with the stored user token; refused (401), the token
     * is renewed ([WebHost.renewSession]) and the call made again. Throws [EXPIRED] when Apple refuses
     * the session and no renewal works.
     */
    fun keepAlive() {
        repeat(2) { attempt ->
            val user = userToken() ?: throw BridgeException("not connected")
            val code = me(user).code
            if (code in 200..299) return
            // 403 is an account without a subscription, not a session gone.
            if (code != 401) throw BridgeException("Apple Music: HTTP $code")
            if (attempt > 0 || !host.renewSession(user)) throw BridgeException(EXPIRED)
        }
    }

    /** Storefront of the signed-in account (it, de, us...), fetched once. */
    fun storefront(): String? {
        host.get(STOREFRONT)?.let { return it }
        return me(userToken() ?: return null).storefront?.also { host.put(STOREFRONT, it) }
    }

    companion object {
        const val ORIGIN = "https://music.apple.com"
        const val HOME = "$ORIGIN/"
        /** The player's own backend: the only one that takes the player's token. */
        const val AMP = "https://amp-api.music.apple.com"
        const val USER_COOKIE = "media-user-token"
        const val EXPIRED = "the Apple Music web session has expired: sign in again"
        private const val DEV_TOKEN = "devToken"
        private const val DEV_TOKEN_EXP = "devTokenExp"
        private const val SCRAPE_FAILED = "scrapeFailedAt"
        private const val STOREFRONT = "storefront"
        private val LOCKS = ConcurrentHashMap<String, Any>()

        /** The music user token, URL-decoded when the cookie stores it encoded. */
        fun userToken(cookies: String?): String? {
            val raw = WebHost.cookieValue(cookies, USER_COOKIE) ?: return null
            return if (raw.contains('%')) runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw) else raw
        }

        /** The developer token in [raw] ("Bearer eyJ…", or MusicKit's answer in quotes); null when it is not one, or is past its end. */
        fun developerTokenIn(raw: String?): String? = raw?.trim()?.removePrefix("Bearer ")?.trim('"', ' ')?.takeIf { isJwt(it) }

        /**
         * Any JWT, whatever the order of the header's fields: Apple's token used to start with
         * `eyJhbGci` ({"alg" first) and now starts with `eyJ0eXAi` ({"typ" first). A match is taken only
         * when its header decodes to JSON naming an algorithm, which rules out other base64 strings.
         */
        private val JWT = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")

        /** A JWT with an algorithm in its header and, when it says so, an expiry still ahead. */
        private fun isJwt(tok: String): Boolean = JWT.matches(tok) && runCatching {
            parseJson(part(tok, 0))["alg"].str != null && (jwtExpiry(tok)?.let { it > System.currentTimeMillis() } ?: true)
        }.getOrDefault(false)

        private fun findJwt(text: String): String? = JWT.findAll(text).map { it.value }.firstOrNull { isJwt(it) }

        private fun part(jwt: String, n: Int): String = String(Base64.getUrlDecoder().decode(jwt.split('.')[n]))

        private fun jwtExpiry(jwt: String): Long? = runCatching { parseJson(part(jwt, 1))["exp"].long?.times(1000) }.getOrNull()
    }
}
