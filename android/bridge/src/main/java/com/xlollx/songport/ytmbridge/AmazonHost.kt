package com.xlollx.songport.ytmbridge

import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * What the Amazon Music clients ([AmazonClient], [AmazonSkillClient]) need from where they run: the
 * session with what its player was seen using, and the player itself, a page nobody looks at. In the
 * app the values are kept with the Keystore ([AmazonSession]) and the page is a WebView
 * ([AmazonBridge]); on Desktop and Docker (server/build.gradle compiles this file from here) they are
 * in tokens.json and the page is the browser's. No Android in this file.
 */
interface AmazonHost : WebHost {
    /** Which sign-in this is: a sign-out and a sign-in change it. */
    val turn: SessionTurn
    /** Keeps [values] together; a null forgets its key. */
    fun keep(vararg values: Pair<String, String?>)
    override fun put(key: String, value: String?) = keep(key to value)

    /** The player's site for the account's region (music.amazon.it…). */
    fun domain(): String? = get("domain")?.takeIf { AmazonClient.isMusicDomain(it) }
    fun save(cookies: String, domain: String) = keep("cookies" to cookies, "domain" to domain)
    /** The browser's own cookies for [url] as they are now; null where there is no browser to ask. */
    fun liveCookies(url: String): String?

    /**
     * The API headers of the player, seen while it was running. They carry the session's tokens: kept
     * where the session is, never handed to anyone.
     */
    fun saveHeaders(headers: String, userAgent: String?, pageHost: String?) = keep(
        "headers" to headers, "headers_ua" to userAgent, "headers_host" to pageHost?.takeIf { AmazonClient.isMusicDomain(it) },
        "headers_at" to System.currentTimeMillis().toString(),
    )
    fun headers(): String? = get("headers")
    fun headersUserAgent(): String? = get("headers_ua")
    /** The player page the headers were seen on: the account's real regional site. */
    fun headersHost(): String? = get("headers_host")
    fun headersAt(): Long = get("headers_at")?.toLongOrNull() ?: 0
    /** Forgets the player's mirrored headers (and where they were seen), keeping the session itself. */
    fun forgetHeaders() { keep("headers" to null, "headers_ua" to null, "headers_host" to null, "headers_at" to null); forgetPlayer() }

    /**
     * The host the player sends its API calls to, when it is not `gql.<player domain>`: the "Rest of
     * Europe" accounts (Netherlands, Belgium…) use music.amazon.com with an EU-side API host.
     */
    fun saveGqlHost(host: String) {
        if (!AmazonClient.isGqlHost(host)) return
        if (get("gql_host") != host) BridgeNet.log("amazon", "the player's API host is $host")
        keep("gql_host" to host)
    }
    fun gqlHost(): String? = get("gql_host")?.takeIf { AmazonClient.isGqlHost(it) }
    /** The player was seen calling GraphQL here (its host or its headers were kept). */
    fun gqlSeen(): Boolean = get("gql_host") != null || headers() != null

    /**
     * What one of the player's skill API calls showed (issue #35): the host its library calls go to,
     * its `x-amzn-*` headers (they carry the access token: kept with the session, never logged) and its
     * userHash. A null leaves the stored value as it is.
     */
    fun saveSkill(host: String?, headers: String?, userHash: String?, userAgent: String?) {
        val seen = ArrayList<Pair<String, String?>>()
        if (host != null && AmazonSkillClient.isSkillHost(host)) seen += "skill_host" to host.lowercase()
        if (headers != null) seen += listOf("skill_headers" to headers, "skill_headers_at" to System.currentTimeMillis().toString(), "skill_ua" to userAgent)
        if (userHash != null) seen += "skill_user_hash" to userHash
        if (seen.isNotEmpty()) keep(*seen.toTypedArray())
    }
    fun skillHost(): String? = get("skill_host")?.takeIf { AmazonSkillClient.isSkillHost(it) }
    fun skillHeaders(): String? = get("skill_headers")
    fun skillHeadersAt(): Long = get("skill_headers_at")?.toLongOrNull() ?: 0
    fun skillUserHash(): String? = get("skill_user_hash")
    fun skillUserAgent(): String? = get("skill_ua")
    /** The player's skill host and credentials were seen: the skill API can be tried. */
    fun skillKnown(): Boolean = skillHost() != null && skillHeaders() != null

    /** The API this account's player uses ([AmazonRoute.SKILL] or [AmazonRoute.GQL]); null until it was seen. */
    fun api(): String? = get("api")
    /** Keeps the account's API; a change is logged once, when it happens. */
    fun setApi(api: String) {
        synchronized(turn) {
            val was = api()
            if (api != was) {
                keep("api" to api)
                if (api == AmazonRoute.SKILL) {
                    val host = skillHost() ?: "its skill host"
                    BridgeNet.log("amazon", "Amazon Music: this account uses the ${if (host.startsWith("eu.")) "European " else ""}skill API ($host)")
                } else if (was == AmazonRoute.SKILL) {
                    BridgeNet.log("amazon", "Amazon Music: this account's player uses GraphQL again")
                }
            }
        }
    }

    // ------------------------------------------------------------------ the player

    /** True while a player page is open to run calls in. */
    val pageOpen: Boolean
    /** Forgets the credentials the player last handed over. */
    fun forgetPlayer()
    /** Runs the player, which renews the session's cookies in its browser, until its credentials are seen. Blocking. */
    fun player(domain: String): AmazonPlayer
    /** Runs the player until it makes a skill API call with its credentials (or a GraphQL one); what it saw is kept. Blocking. */
    fun skillPlayer(domain: String)
    /** One GraphQL request sent from inside the running player page, as the player itself would; -1 when there was no answer. Blocking. */
    fun gqlInPage(domain: String, body: String): Pair<Int, String>
}

/** What the player uses: its API headers (preferred) or, failing that, its configuration object. */
class AmazonPlayer(
    val headers: Map<String, String>, val config: JsonObject?, val userAgent: String?, val at: Long,
    /** Calls the offscreen player made without a token: it ran, but as a signed-out visitor. */
    val anonymousCalls: Int = 0,
    /** Where its other requests went (host and path), for the error when no API call was seen. */
    val otherRequests: List<String> = emptyList(),
) {
    /** The GraphQL player authenticates with its cookies and a CSRF triple: a mirrored set carries it. */
    val signedIn: Boolean get() = headers["csrf-token"]?.isNotBlank() == true
}

/**
 * One run of the hidden player: what its page says through `AmzBridge` ([AmazonScripts.HOOK]), until
 * its credentials are there. [skill]: it waits for the older skill API's, not GraphQL's.
 */
class AmazonCapture(private val host: AmazonHost, private val skill: Boolean) {
    private val latch = CountDownLatch(1)
    // The player stays open a while: what it shows after a sign-out is not kept.
    private val turn = host.turn.now
    // Written from the page's thread, read from the caller's: atomic holders, not plain fields.
    private val headers = AtomicReference<Map<String, String>?>(null)
    private val config = AtomicReference<JsonObject?>(null)
    private val userAgent = AtomicReference<String?>(null)
    private val url = AtomicReference("")
    private val problem = AtomicReference<String?>(null)
    private val calls = AtomicInteger(0)
    private val anonymous = AtomicInteger(0)
    private val skillSeen = AtomicBoolean(false)
    private val others = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** The player's GraphQL credentials were seen. */
    val usable: Boolean get() = headers.get() != null
    /** Nobody waits for this run any more: its credentials are there, or nothing more would have come. */
    val done: Boolean get() = latch.count == 0L
    /** The page answered with Amazon's sign-in: the cookies no longer open the player. */
    val signedOut: Boolean get() = !usable && problem.get() == SIGN_IN_AGAIN
    /** The page said the player does not run in this browser. */
    val refused: Boolean get() = !usable && problem.get()?.startsWith(PAGE_SAYS) == true

    // ---- said by the page ([AmazonScripts]), under these names

    fun headers(json: String, ua: String?, pageHost: String?) {
        calls.incrementAndGet()
        val map = headersOf(json) ?: run { anonymous.incrementAndGet(); return }
        if (!host.turn.during(turn) { host.saveHeaders(json, ua, pageHost) }) return
        headers.set(map)
        userAgent.set(ua)
        latch.countDown()
    }

    /** `window.amznMusic.appConfig`, used only when no call of the player was seen. */
    fun config(json: String, ua: String?) {
        config.compareAndSet(null, parseJson(json) as? JsonObject ?: return)
        userAgent.compareAndSet(null, ua)
    }

    /** Host and path of a request that is not an API call we know. */
    fun other(where: String) { if (others.size < 40) others.add(where.take(80)) }

    fun gqlHost(name: String) { host.saveGqlHost(name); sawGql(host) }

    /**
     * One of the player's skill API calls, kept. It ends the wait only when the skill API asked for
     * this run; a GraphQL run keeps waiting for GraphQL.
     */
    fun skill(apiHost: String, method: String, headers: String, userHash: String, ua: String?, sawGql: Boolean) {
        if (rememberSkill(host, apiHost, method, headers, userHash, ua, sawGql) && AmazonSkillClient.isEvidence(method)) {
            skillSeen.set(true)
            if (skill) latch.countDown()
        }
    }

    /** The player showed a page instead of starting ("update your browser", "get the app"). */
    fun page(text: String) { problem.compareAndSet(null, PAGE_SAYS + text.take(120)) }

    fun status(op: String, code: Int) = playerStatus(op, code)

    // ---- said by whoever runs the page

    /** The page went to [address]. Sent to the sign-in page: no point waiting. */
    fun at(address: String) {
        url.set(address)
        if (address.contains("/ap/signin")) { problem.compareAndSet(null, SIGN_IN_AGAIN); latch.countDown() }
    }

    /** The page's own address failed to load: the connection ([words] for the user), and no use waiting the rest of the time. */
    fun network(words: String) { if (headers.get() == null && problem.compareAndSet(null, NETWORK + words)) latch.countDown() }

    /** Something went wrong; [over]: nothing more will come. */
    fun failed(what: String, over: Boolean = false) { problem.compareAndSet(null, what); if (over) latch.countDown() }

    /** Until the credentials are there, nothing more will come, or [seconds] passed. */
    fun await(seconds: Long): Boolean = latch.await(seconds, TimeUnit.SECONDS)

    /** What was seen; an exception that says what happened instead, when it was nothing; [advice]: what the user can do then. */
    fun player(advice: String = " Run Capture traffic for Amazon Music once and let the player load, then try again."): AmazonPlayer {
        val h = headers.get()
        val c = config.get()
        val why = problem.get()
        val nothing = h == null && c == null && !(skill && skillSeen.get())
        if (nothing && why?.startsWith(NETWORK) == true) throw BridgeException(why.removePrefix(NETWORK))
        if (h == null && why == SIGN_IN_AGAIN) throw BridgeException(
            "the Amazon session no longer opens the player (it asked to sign in again). Sign out of Amazon Music and sign in again.",
        )
        if (h == null && why?.startsWith(PAGE_SAYS) == true) throw BridgeException(
            "the Amazon Music player did not start [$why, url: ${url.get().take(80)}].",
        )
        if (nothing) throw BridgeException(
            "the Amazon Music player did not hand over its credentials in time" +
                " [url: ${url.get().take(80).ifBlank { "none" }}" +
                ", calls seen: ${calls.get()}" +
                (why?.let { ", $it" } ?: "") + "]." + advice,
        )
        val seen = synchronized(others) { others.filterNot { it.startsWith("m.media-amazon") || it.contains("/images") }.take(12) }
        return AmazonPlayer(h ?: emptyMap(), c, userAgent.get(), System.currentTimeMillis(), anonymous.get(), seen)
    }

    companion object {
        /** An access token lasts about an hour; well before that the headers are captured again. */
        private const val TTL_MS = 30 * 60_000L
        private const val SIGN_IN_AGAIN = "sign-in page"
        private const val PAGE_SAYS = "page says: "
        /** The mark of a problem that is the connection's (the rest is in the network's words). */
        private const val NETWORK = "network:"

        fun fresh(at: Long): Boolean = System.currentTimeMillis() - at < TTL_MS

        /** The headers kept with the session, while they are young enough to still carry a live token. */
        fun stored(host: AmazonHost): AmazonPlayer? {
            val at = host.headersAt()
            if (!fresh(at)) return null
            val map = headersOf(host.headers() ?: return null) ?: return null
            return AmazonPlayer(map, null, host.headersUserAgent(), at)
        }

        /** Parses a mirrored set of the player's GraphQL headers, keeping it only when it carries the CSRF token. */
        fun headersOf(json: String): Map<String, String>? {
            val j = parseJson(json) as? JsonObject ?: return null
            val map = j.mapNotNull { (k, v) -> v.str?.let { k.lowercase() to it } }.toMap()
            return if (map["csrf-token"].isNullOrBlank()) null else map
        }

        /**
         * One of the player's calls to its skill API (`<region>.web.skill.music.a2z.com/api/<method>`),
         * reported by [AmazonScripts.HOOK]: its host, its `x-amzn-*` headers (from the request body) and
         * userHash are kept, and the account's API is updated (see [AmazonRoute]). True when it carried
         * usable credentials. Only names and lengths reach the log, never a value.
         */
        fun rememberSkill(to: AmazonHost, host: String, method: String, headersJson: String, userHash: String, userAgent: String?, pageSawGql: Boolean): Boolean {
            if (!AmazonSkillClient.isSkillHost(host)) return false
            val evidence = AmazonSkillClient.isEvidence(method)
            val headers = headersJson.takeIf { it.isNotBlank() }?.let { AmazonSkillClient.headersOf(it) }
            val hash = userHash.takeIf { runCatching { parseJson(it) is JsonObject }.getOrDefault(false) }
            // showHome goes to na. even for the Dutch player, whose library calls go to eu.: the host is
            // taken from library and catalogue calls only.
            to.saveSkill(if (evidence) host else null, headers?.let { headersJson }, hash, userAgent)
            AmazonRoute.afterPlayerCall(to.api(), skill = true, method = method, pageSawGql = pageSawGql)?.let { to.setApi(it) }
            val key = "$host/$method/${headers != null}"
            val now = System.currentTimeMillis()
            if (now - (skillLogged[key] ?: 0L) > 600_000) {
                skillLogged[key] = now
                BridgeNet.log("amazon", "the player's skill call $method on $host: " +
                    (headers?.entries?.sortedBy { it.key }?.joinToString(",") { "${it.key}(${it.value.length})" }
                        ?: if (headersJson.isBlank()) "no headers" else "headers without credentials") +
                    (if (pageSawGql) "; the page also called GraphQL" else ""))
            }
            return headers != null
        }

        private val skillLogged = ConcurrentHashMap<String, Long>()

        /** A GraphQL call of the player: an account it had on the skill API is back on GraphQL. */
        fun sawGql(to: AmazonHost) {
            AmazonRoute.afterPlayerCall(to.api(), skill = false, method = "", pageSawGql = true)?.let { to.setApi(it) }
        }

        private val statusLogged = ConcurrentHashMap<String, Long>()

        /** Logs how Amazon answered one of the player's own calls: each operation and status once in ten minutes. */
        fun playerStatus(op: String, code: Int) {
            val key = "$op:$code"
            val now = System.currentTimeMillis()
            if (now - (statusLogged[key] ?: 0L) < 600_000) return
            statusLogged[key] = now
            BridgeNet.log("amazon", "the player's own ${op.ifBlank { "call" }}: $code")
        }

        /** True when a cookie jar holds an Amazon authentication token (at-main, at-acbit, sess-at-*, ...). */
        fun looksSignedIn(cookies: String?): Boolean = cookies != null && cookies.split(';').any {
            val c = it.trim()
            (c.startsWith("at-") || c.startsWith("sess-at-")) && c.substringAfter('=', "").trim().length > 20
        }
    }
}
