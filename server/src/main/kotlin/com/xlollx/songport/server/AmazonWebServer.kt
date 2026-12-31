package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.NetError
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.AmazonAccountProvider
import com.xlollx.songport.providers.ConnectorLog.logged
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.ytmbridge.AmazonCalls
import com.xlollx.songport.ytmbridge.AmazonCapture
import com.xlollx.songport.ytmbridge.AmazonClient
import com.xlollx.songport.ytmbridge.AmazonHost
import com.xlollx.songport.ytmbridge.AmazonPlayer
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.SessionTurn
import com.xlollx.songport.ytmbridge.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Amazon Music through its web player, on Desktop and Docker: the app's own code for the connector
 * ([AmazonAccountProvider]) and the calls ([AmazonCalls]), compiled from :bridge. Its session lives in
 * the browser that signed in: the player's page is opened there, out of sight, whenever its
 * credentials are needed ([AmazonPage]), so there is nothing to paste and no way without a browser.
 *
 * On Linux (Docker included) Amazon's player does not start: Trackhop shows it a Windows computer
 * there, as the app does on a phone, only after the user has read what that means ([AmazonNotice]).
 * What Amazon refuses is not tried again: the connector stops until a new sign-in.
 */
class AmazonWebServerProvider(slot: String = "") : AmazonAccountProvider(slot), CookieConnector {
    override val displayName = "Amazon Music (web)"
    override val cookieSite = "music.amazon.com"
    override val cookieExample = ""
    override val pastes = false
    override val knowsLibrary = true

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** The page of the sign-in to [store] (one of [AmazonClient.DOMAINS]); the last one used, else [languages]'s country, when none is chosen. */
    internal fun site(ctx: Env, store: String?): WebSite = WebSites.forTests[SERVICE] ?: WebSites.amazon(store?.takeIf { it in AmazonClient.DOMAINS } ?: "music.amazon.com")
    /** The store the sign-in's list starts on. */
    internal fun firstStore(ctx: Env, languages: String?): String =
        AmazonClient.firstSite(null, region(ctx)["last"], null, languages?.substringBefore(',')?.substringBefore(';')?.trim()?.substringAfterLast('-'))
    private fun region(ctx: Env): KeyValues = ctx.keyValues("amazon_region")

    /** Checked before saving, all of it: the player starts with the session, on the account's own store, and its library answers. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val found = runCatching { Json.parseToJsonElement(pasted) as? JsonObject }.getOrNull()
        val domain = found?.text("domain")?.takeIf { AmazonClient.isMusicDomain(it) }
        val cookies = found?.text("cookies")?.takeIf { AmazonCapture.looksSignedIn(it) }
        if (domain == null || cookies == null || browser == null) throw ProviderException(ctx.text("browser_error_only", displayName))
        val kept = ConcurrentHashMap(mapOf("cookies" to cookies, "domain" to domain))
        AmazonClient.forgetConfig()
        val host = Host(ctx, kept, browser)
        val profile = BrowserEngine.profile(ctx.dataDir, id)
        val name = try {
            withContext(Dispatchers.IO) {
                try {
                    host.player(domain)
                    val c = AmazonClient(host).config()
                    AmazonClient.regionalDomain(host.headersHost() ?: domain, host.gqlHost(), (c.raw["marketplaceId"] as? JsonPrimitive)?.contentOrNull, c.musicTerritory)?.let { home ->
                        region(ctx)["last"] = home
                        throw ProviderException(ctx.text("amazon_other_store", home.removePrefix("music.")))
                    }
                    AmazonCalls(host).playlists()
                    c.customerName
                } catch (e: BridgeException) { throw ProviderException(named(e.message.orEmpty()), e) }
            }
        } finally { AmazonPage.close(profile); AmazonClient.forgetConfig() }
        turn(ctx).next {
            ctx.tokens.set(id, Tokens(accessToken = host.get("cookies") ?: cookies, userName = name?.takeIf { it.isNotBlank() } ?: displayName,
                extra = browser.extra() + kept.filterKeys { it != "cookies" }.mapKeys { KEPT + it.key }))
        }
        region(ctx)["last"] = domain
    }

    override fun disconnect(ctx: Env) {
        turn(ctx).next { ctx.tokens.clear(id) }
        AmazonClient.forgetConfig()
        PAUSED.remove(ServerWebHost.scope(ctx, id))
        BrowserEngine.forget(ctx.dataDir, id)
    }

    /** Why Amazon was left alone since the last sign-in, in the user's words; null while it answers. */
    internal fun stopped(ctx: Env): String? = Host(ctx).get(STOPPED)?.let { ctx.text("amazon_stopped_$it") }

    /** The twice-daily keep-alive and "Reconnect": the playlists, for which the player opens when its credentials are old. */
    override suspend fun keepAlive(ctx: Env): KeepAlive = when {
        !isConnected(ctx) -> KeepAlive.NOT_SIGNED_IN
        stopped(ctx) != null -> KeepAlive.EXPIRED
        else -> KeepAlive.probe(ctx, this) { playlists(ctx) }.let { if (stopped(ctx) != null) KeepAlive.EXPIRED else it }
    }

    override fun site(ctx: Env): String = Host(ctx).domain() ?: "music.amazon.com"
    override fun listed(ctx: Env): List<Playlist> = calls(ctx) { it.playlists() }.map { Playlist(it.id, it.name, it.count, imageUrl = it.image) }.logged(ctx, this, "playlists")
    override fun entries(ctx: Env, playlistId: String): List<Track> = calls(ctx) { it.tracks(playlistId) }.map(::toTrack)
    override fun find(ctx: Env, query: String, kind: String?): List<Track> = calls(ctx) { it.search(query, kind) }.map(::toTrack)
    override fun purchasedCount(ctx: Env): Int? = calls(ctx) { it.purchasedCount() }
    override fun create(ctx: Env, name: String): String? = calls(ctx) { it.create(name) }.id
    override fun rename(ctx: Env, playlistId: String, name: String) = calls(ctx) { it.rename(playlistId, name) }
    override fun delete(ctx: Env, playlistId: String) = calls(ctx) { it.delete(playlistId) }
    override fun setPublic(ctx: Env, playlistId: String, public: Boolean) = calls(ctx) { it.setPublic(playlistId, public) }
    override fun add(ctx: Env, playlistId: String, tracks: List<Track>): Added =
        calls(ctx) { it.add(playlistId, tracks.map { t -> t.id }, tracks.map { t -> t.title }) }.let { Added(it.present, it.refused, it.left, it.why) }
    override fun remove(ctx: Env, playlistId: String, tracks: List<Track>): Removed =
        calls(ctx) { it.remove(playlistId, tracks.map { t -> t.id }, tracks.map { t -> t.itemId.orEmpty() }) }.let { Removed(it.refused.keys, it.left.toSet(), it.why) }

    private fun toTrack(t: TrackDto) = Track(
        id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, itemId = t.setVideoId,
        kind = when (t.kind) { "album" -> Track.KIND_ALBUM; "artist" -> Track.KIND_ARTIST; else -> "" }, year = t.year ?: 0,
    )

    private fun <T> calls(ctx: Env, block: (AmazonCalls) -> T): T {
        if (!isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        val host = Host(ctx)
        host.ready()
        return try { block(AmazonCalls(host)) } catch (e: BridgeException) {
            // Refused with what the player itself had just used: Amazon's no, final until a new sign-in.
            if (host.ran && KeepAlive.sessionGone(e.message)) host.stop("signed_out")
            // Its page could not be opened or showed nothing: that is the reason, not the refusal that came before.
            throw ProviderException(named(stopped(ctx) ?: host.failed?.message ?: e.message.orEmpty()), host.failed ?: e)
        }
    }

    private fun turn(ctx: Env): SessionTurn = TURNS.getOrPut(ServerWebHost.scope(ctx, id)) { SessionTurn() }

    /**
     * The session in tokens.json, with what its player was seen using, and the player in the browser.
     * [trial]: a sign-in still being checked, kept in memory until it is good; [browser] is who made it.
     */
    private inner class Host(private val ctx: Env, private val trial: ConcurrentHashMap<String, String>? = null, private val browser: BrowserIdentity? = null) : AmazonHost {
        private val profile = BrowserEngine.profile(ctx.dataDir, this@AmazonWebServerProvider.id)
        private val tokens: Tokens? get() = ctx.tokens.get(this@AmazonWebServerProvider.id)
        override val turn: SessionTurn get() = turn(ctx)
        override val cacheScope: String get() = ServerWebHost.scope(ctx, this@AmazonWebServerProvider.id)

        override fun cookies(): String? = get("cookies")
        override fun account(): String? = if (trial != null) trial["account"] else tokens?.userName
        override fun get(key: String): String? = (if (trial != null) trial[key] else if (key == "cookies") tokens?.accessToken else tokens?.extra?.get(KEPT + key))?.takeIf { it.isNotEmpty() }
        override fun keep(vararg values: Pair<String, String?>) {
            if (trial != null) return values.forEach { (k, v) -> if (v == null) trial.remove(k) else trial[k] = v }
            synchronized(turn) {
                val was = tokens ?: return
                var now = was
                for ((k, v) in values) now = if (k == "cookies") now.copy(accessToken = v ?: now.accessToken) else now.copy(extra = if (v == null) now.extra - (KEPT + k) else now.extra + (KEPT + k to v))
                if (now != was) ctx.tokens.set(this@AmazonWebServerProvider.id, now)
            }
        }

        /** Trackhop's calls say what the page they come after said: this browser, and on Linux with Windows as its platform. */
        override val identity: Map<String, String> get() = (browser ?: BrowserIdentity.from(tokens?.extra))?.let { if (AmazonNotice.asWindows()) it.asWindows() else it }?.let { BrowserIdentity.headers(it.extra()) }.orEmpty()
        override val userAgent: String get() = identity["User-Agent"] ?: ServerWebHost.USER_AGENT

        override fun liveCookies(url: String): String? = AmazonPage.of(profile)?.cookies(url)
        override val pageOpen: Boolean get() = AmazonPage.of(profile) != null
        /** Nothing is kept in memory here: what the player last said is with the session. */
        override fun forgetPlayer() {}

        /** Throws, in the user's words, when Amazon Music may not be used here now. */
        fun ready() {
            if (!BrowserEngine.on(ctx)) throw ProviderException(BrowserEngine.needed(ctx, displayName))
            if (AmazonNotice.asks(ctx, this@AmazonWebServerProvider)) throw ProviderException(ctx.text("amazon_linux_ask", displayName))
            if (trial == null) stopped(ctx)?.let { throw ProviderException(named(it)) }
        }
        fun stop(why: String) { if (get(STOPPED) == null) keep(STOPPED to why); AmazonPage.close(profile) }
        /** The player gave its credentials during this call; or why it did not. */
        @Volatile var ran = false
        @Volatile var failed: BridgeException? = null

        override fun player(domain: String): AmazonPlayer = capture(domain, skill = false)
        override fun skillPlayer(domain: String) { capture(domain, skill = true) }
        override fun gqlInPage(domain: String, body: String): Pair<Int, String> {
            if (AmazonPage.of(profile) == null) player(domain)
            return AmazonPage.of(profile)?.call(body) ?: (-1 to "the player's page is closed")
        }

        /**
         * The player's page opened, and what it showed. One at a time; one that opened less than a minute
         * ago has nothing new to say, and one that showed nothing is not opened again for ten minutes.
         */
        private fun capture(domain: String, skill: Boolean): AmazonPlayer =
            try { opened(domain, skill).also { ran = true; failed = null } } catch (e: BridgeException) { failed = e; throw e }

        private fun opened(domain: String, skill: Boolean): AmazonPlayer = synchronized(RUNS.getOrPut(profile) { Any() }) {
            ready()
            val now = System.currentTimeMillis()
            LAST[profile]?.takeIf { now - it.first < MINUTE_MS && AmazonPage.of(profile) != null && (it.second.signedIn || skill) }?.let { return it.second }
            if (trial == null) PAUSED[cacheScope]?.let { (at, why) -> if (now - at < 10 * MINUTE_MS) throw BridgeException(why) else PAUSED.remove(cacheScope) }
            LAST.remove(profile)
            AmazonPage.close(profile)
            val place = BrowserEngine.place ?: throw BridgeException("no browser")
            val seen = AmazonCapture(this, skill)
            val t = turn.now
            val page = AmazonPage(place, profile, address(headersHost() ?: domain), AmazonPage.Start(
                asWindows = AmazonNotice.asWindows(), stored = cookies(), signedIn = browser ?: BrowserIdentity.from(tokens?.extra),
                who = { b -> if (trial == null) turn.during(t) { tokens?.let { ctx.tokens.set(this@AmazonWebServerProvider.id, BrowserIdentity.into(it, b)) } } },
                left = { c -> turn.during(t) { keep("cookies" to c) } },
            ), seen).start()
            AmazonPage.put(profile, page)
            seen.await(CAPTURE_S)
            try {
                val player = seen.player(advice = "")
                LAST[profile] = System.currentTimeMillis() to player
                AmazonPage.of(profile)?.cookies("https://${headersHost() ?: domain}/")?.takeIf { AmazonCapture.looksSignedIn(it) }?.let { c -> turn.during(t) { keep("cookies" to c) } }
                return player
            } catch (e: BridgeException) {
                AmazonPage.close(profile)
                page.problem?.let { throw BridgeException(ctx.text(it.text, displayName)) }
                val why = when { page.asksPerson -> "person"; seen.signedOut -> "signed_out"; seen.refused -> "refused"; else -> null }
                if (why != null) { stop(why); throw BridgeException(ctx.text("amazon_stopped_$why")) }
                if (trial == null && !NetError.isNetwork(e)) PAUSED[cacheScope] = System.currentTimeMillis() to e.message.orEmpty()
                throw e
            }
        }
    }

    companion object {
        const val SERVICE = AmazonAccountProvider.SERVICE
        /** Before the keys of [AmazonHost] in Tokens.extra. */
        private const val KEPT = "amazon."
        private const val STOPPED = "stopped"
        private const val MINUTE_MS = 60_000L
        /** From the start of the browser: on a small server that alone takes a while. */
        internal var CAPTURE_S = 75L
        /** The player's address on a store; tests answer it themselves. */
        internal var address: (String) -> String = { "https://$it/" }
        private val TURNS = ConcurrentHashMap<String, SessionTurn>()
        private val RUNS = ConcurrentHashMap<String, Any>()
        private val LAST = ConcurrentHashMap<String, Pair<Long, AmazonPlayer>>()
        private val PAUSED = ConcurrentHashMap<String, Pair<Long, String>>()

        /** For [connect], from the closed profile: the signed-in store ([chosen] first) and what its player would be sent. */
        internal fun sessionIn(all: List<BrowserCookie>, chosen: String): String? = (listOf(chosen) + AmazonClient.DOMAINS.keys).distinct().firstNotNullOfOrNull { domain ->
            WebCookieJar.sentTo(domain, all)?.takeIf { AmazonCapture.looksSignedIn(it) }?.let { jsonOf("domain" to domain, "cookies" to it).toString() }
        }
    }
}

/**
 * Amazon's player does not run on Linux, so there (Docker included) Trackhop shows it a Windows
 * computer. The user is told what that may cost before the first sign-in, and says yes or no. The
 * answer stays on this server: its day and the text it was given to, in no report and no backup.
 */
internal object AmazonNotice {
    /** The text's version: a new one is asked again. */
    const val VERSION = "1"
    private fun kept(env: Env): KeyValues = env.keyValues("amazon_notice")

    fun needed(): Boolean = asWindows() || BrowserEngine.place?.phone == true
    /** Only where the player does not start as it is; an iPhone asks for the desktop site by iOS's own setting, and is read the same notice first. */
    fun asWindows(): Boolean = BrowserEngine.place?.linux == true
    /** The day it was accepted ("2026-12-24"); null when it was not, or was to another text. */
    fun accepted(env: Env): String? = kept(env).let { k -> k["day"]?.takeIf { it.isNotEmpty() && k["version"] == VERSION } }
    fun asks(env: Env, p: MusicProvider): Boolean = p is AmazonWebServerProvider && needed() && accepted(env) == null
    fun accept(env: Env) { kept(env).let { it["version"] = VERSION; it["day"] = java.time.LocalDate.now().toString() } }
    fun withdraw(env: Env) = kept(env).clear()
}
