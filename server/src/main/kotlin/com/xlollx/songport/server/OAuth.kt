package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Sign-in for AI assistants that run in their makers' clouds (claude.ai, ChatGPT, Grok, Muse…): a
 * small OAuth 2.1 authorization server for `/mcp`, as the MCP authorization spec asks (2025-06-18
 * and 2025-11-25). The assistant registers itself (RFC 7591, a public client), sends the user here
 * to allow it (authorization code with PKCE S256 only), and gets an access token for an hour and a
 * refresh token for 30 days, which changes at each use (a used one sent again after [REUSE_MS] ends the whole grant).
 *
 * What a grant may do is what the API's token may do for the person who allowed it, within the
 * scopes they gave it ([Scopes]): its MCP calls reach this server's API on the loopback address with
 * a key of its own ([internalKey]), random, kept in memory only, never the API's token. Every token
 * is stored as its SHA-256 only, in `kv/oauth.json` beside the API's own (`kv/api.json`), which no
 * export or backup carries.
 *
 * Registrations keep nothing on the server: the client's id is its name and redirect addresses
 * signed with a key of this server, so a flood of registrations fills no disk, and one never used
 * leaves nothing behind. On a server for several people that key is shared (the data volume's root),
 * so each person's Trackhop knows the same assistants.
 */
internal class OAuth(
    private val env: ServerEnv,
    /** Trackhop Desktop: its own address is 127.0.0.1, so a public one is set on Tools › API ([publicUrl]). */
    val desktop: Boolean,
    /** Where the key that signs the client ids lives: the data volume's root. */
    private val keyDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** False when SONGPORT_OAUTH=false turns it off for the whole server. */
    @Volatile var allowed: Boolean = true

    private val kv get() = env.keyValues(KV)
    private val random = SecureRandom()

    /** Per client: registrations an hour, sign-in pages and token calls a minute. */
    val registerLimit = RateLimit(20, 3_600_000L, clock)
    val authorizeLimit = RateLimit(30, 60_000L, clock)
    val tokenLimit = RateLimit(120, 60_000L, clock)

    // ------------------------------------------------------------------ settings and addresses

    /** The person's own switch (Tools › API): on unless turned off. */
    fun switchedOn(): Boolean = kv["on"] != "false"
    fun setSwitchedOn(on: Boolean) { kv["on"] = if (on) "true" else "false" }

    /** Signing in through OAuth works now: allowed on this server, switched on, the API on and allowed for this person. */
    fun enabled(): Boolean = allowed && switchedOn() && env.may(Permissions.API) && Api.enabled(env)

    /** Desktop: the https address a tunnel or Tailscale gives this computer's Trackhop, or null. */
    fun publicUrl(): String? = kv["publicUrl"]?.takeIf { it.isNotBlank() }

    /** Saves [url] as the public address (empty: none); the problem with it, or null when saved. */
    fun setPublicUrl(url: String): String? {
        val u = url.trim().trimEnd('/')
        if (u.isEmpty()) { kv["publicUrl"] = ""; return null }
        val uri = runCatching { URI(u) }.getOrNull()
        if (uri == null || uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank() || uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) {
            return "The public address starts with https:// and is only the address, such as https://trackhop.example.org."
        }
        if (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/") return "Use the address alone, without a path: Trackhop Desktop answers at the root of it."
        kv["publicUrl"] = "https://" + uri.rawAuthority.lowercase()
        return null
    }

    /** The host (with its port, if any) of [publicUrl], lowercase, or null. */
    fun publicHost(): String? = publicUrl()?.let { runCatching { URI(it).rawAuthority?.lowercase() }.getOrNull() }

    /** The issuer, and the start of every address this sign-in gives out: SONGPORT_URL, or on Desktop the public address. */
    fun base(): String = ((if (desktop) publicUrl() else null) ?: env.baseUrl).trimEnd('/')

    /** The MCP endpoint, the only resource tokens are given for (RFC 8707). */
    fun resource(): String = base() + "/mcp"

    /** Why assistants in the cloud may not reach this address, or null when they can (https; plain http only on this computer). */
    fun addressProblem(): String? {
        val b = base()
        if (b.startsWith("https://")) return null
        if (loopback(runCatching { URI(b).host }.getOrNull())) {
            return if (desktop) "Assistants in the cloud cannot reach $b: it is this computer's own address. Put an https address in front of Trackhop (a tunnel, or Tailscale) and write it below."
            else "Assistants in the cloud cannot reach $b: it is this machine's own address. Set SONGPORT_URL to the https address assistants reach this server at, and restart it."
        }
        return "This server's address, $b, is plain http: assistants in the cloud refuse it, unless one joins your own network (Tailscale). Set SONGPORT_URL to an https address (a reverse proxy, a tunnel, or tailscale serve) and restart Trackhop."
    }

    /**
     * Under a sub-path (https://host/trackhop), the two addresses at the root of the host where an assistant that
     * follows RFC 8414 and RFC 9728 to the letter looks for this sign-in: the proxy has to hand them to Trackhop
     * too, which answers them ([oauthOpenPath]). Empty without a sub-path.
     */
    fun rootPaths(): List<String> {
        val path = runCatching { URI(base()).rawPath }.getOrNull().orEmpty().trimEnd('/')
        return if (path.isEmpty()) emptyList() else listOf("/.well-known/oauth-authorization-server$path", "/.well-known/oauth-protected-resource$path/mcp")
    }

    // ------------------------------------------------------------------ metadata

    /** RFC 9728: what the MCP endpoint is and who gives its tokens. */
    fun resourceMetadata(): JsonObject = buildJsonObject {
        put("resource", resource())
        putJsonArray("authorization_servers") { add(base()) }
        putJsonArray("bearer_methods_supported") { add("header") }
        putJsonArray("scopes_supported") { Scopes.NAMES.forEach { add(it) } }
        put("resource_name", "Trackhop")
        put("resource_documentation", GUIDE)
        addressProblem()?.let { put("trackhop_warning", it) }
    }

    /** RFC 8414 (and the same for a client that looks for OpenID's). */
    fun serverMetadata(): JsonObject = buildJsonObject {
        val b = base()
        put("issuer", b)
        put("authorization_endpoint", "$b/oauth/authorize")
        put("token_endpoint", "$b/oauth/token")
        put("registration_endpoint", "$b/oauth/register")
        put("revocation_endpoint", "$b/oauth/revoke")
        putJsonArray("response_types_supported") { add("code") }
        putJsonArray("response_modes_supported") { add("query") }
        putJsonArray("grant_types_supported") { add("authorization_code"); add("refresh_token") }
        putJsonArray("code_challenge_methods_supported") { add("S256") }
        putJsonArray("token_endpoint_auth_methods_supported") { add("none") }
        putJsonArray("revocation_endpoint_auth_methods_supported") { add("none") }
        putJsonArray("scopes_supported") { Scopes.NAMES.forEach { add(it) } }
        put("service_documentation", GUIDE)
        addressProblem()?.let { put("trackhop_warning", it) }
    }

    // ------------------------------------------------------------------ clients (RFC 7591)

    class Client(val id: String, val name: String, val redirects: List<String>)

    /** A refusal of the token or registration endpoint: its RFC 6749 error code and why. */
    class Refused(val error: String, val description: String) : Exception(description)

    /** A new registration from [body]: the answer to send back with 201. */
    fun register(body: JsonObject): JsonObject {
        fun strings(k: String): List<String>? = (body[k] as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull ?: throw Refused("invalid_client_metadata", "$k holds strings only.") }
        val redirects = strings("redirect_uris")?.map { it.trim() }?.distinct().orEmpty()
        if (redirects.isEmpty()) throw Refused("invalid_redirect_uri", "Send redirect_uris: at least one address.")
        if (redirects.size > MAX_REDIRECTS) throw Refused("invalid_redirect_uri", "At most $MAX_REDIRECTS redirect_uris.")
        redirects.forEach { r -> redirectProblem(r)?.let { throw Refused("invalid_redirect_uri", it) } }
        strings("grant_types")?.let { g -> if (g.any { it !in setOf("authorization_code", "refresh_token") }) throw Refused("invalid_client_metadata", "Only the grant types authorization_code and refresh_token.") }
        strings("response_types")?.let { t -> if (t.any { it != "code" }) throw Refused("invalid_client_metadata", "Only the response type code.") }
        val name = cleanName((body["client_name"] as? JsonPrimitive)?.contentOrNull)
        val issued = clock() / 1000
        val payload = buildJsonObject { put("n", name); putJsonArray("r") { redirects.forEach { add(it) } }; put("t", issued) }.toString()
        val enc = b64(payload.toByteArray(Charsets.UTF_8))
        val id = "$CLIENT_PREFIX$enc.${b64(mac("client\n$enc"))}"
        return buildJsonObject {
            put("client_id", id)
            put("client_id_issued_at", issued)
            put("client_name", name)
            putJsonArray("redirect_uris") { redirects.forEach { add(it) } }
            putJsonArray("grant_types") { add("authorization_code"); add("refresh_token") }
            putJsonArray("response_types") { add("code") }
            // A public client whatever it asked for: no secret to keep, PKCE stands in for it.
            put("token_endpoint_auth_method", "none")
            put("scope", Scopes.format(Scopes.EVERYTHING))
        }
    }

    /** The client [id] names when this server signed it; null otherwise. */
    fun client(id: String?): Client? {
        if (id == null || !id.startsWith(CLIENT_PREFIX) || id.length > 4000) return null
        val rest = id.removePrefix(CLIENT_PREFIX)
        val enc = rest.substringBefore('.')
        val sig = rest.substringAfter('.', "")
        if (!MessageDigest.isEqual(sig.toByteArray(), b64(mac("client\n$enc")).toByteArray())) return null
        return runCatching {
            val o = Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(enc), Charsets.UTF_8)).jsonObject
            Client(id, o["n"]!!.jsonPrimitive.content, o["r"]!!.jsonArray.map { it.jsonPrimitive.content })
        }.getOrNull()
    }

    // ------------------------------------------------------------------ authorizing

    /** A sign-in waiting for the person's answer: on the consent page, or on Desktop in Trackhop's own window. */
    class Pending(
        val id: String, val csrf: String, val client: Client, val redirect: String, val challenge: String, val state: String?,
        /** What the assistant asked for (all of them when it named none): the person may give less, never more. */
        val requested: Set<String>,
        val user: String, val at: Long,
        /** Desktop: shown on the assistant's page, and typed by the person in the window to answer this one ([waitingFor]). */
        val shortCode: String,
        /** The address it was asked from. */
        val from: String,
    ) {
        /** Desktop: where the waiting page goes once answered in the window. */
        @Volatile var answer: String? = null
    }

    private val pending = ConcurrentHashMap<String, Pending>()

    /**
     * The request's parameters checked, in the order that keeps a bad one from sending the browser
     * anywhere: client and redirect first (refused on a page of ours), the rest with the client's address
     * to go back to, on a page of ours too: anyone can register a client, and a link here must not lead
     * straight to an address they chose.
     */
    sealed class Check {
        class Page(val message: String) : Check()
        class Back(val url: String, val message: String) : Check()
        class Ok(val client: Client, val redirect: String, val challenge: String, val state: String?, val requested: Set<String>) : Check()
    }

    fun check(q: Map<String, String>): Check {
        val client = client(q["client_id"]) ?: return Check.Page("This assistant is not registered here (an unknown client_id). Remove the connector in the assistant and add it again.")
        val asked = q["redirect_uri"]
        val redirect = when {
            asked == null && client.redirects.size == 1 -> client.redirects[0]
            asked != null && asked in client.redirects -> asked
            else -> return Check.Page("The address to go back to (redirect_uri) is not the one this assistant registered.")
        }
        val state = q["state"]
        fun back(error: String, description: String) = Check.Back(withQuery(redirect, listOfNotNull("error" to error, "error_description" to description, state?.let { "state" to it })), description)
        if (q["response_type"] != "code") return back("unsupported_response_type", "Only response_type=code.")
        val challenge = q["code_challenge"]
        if (challenge.isNullOrEmpty()) return back("invalid_request", "PKCE is required: send code_challenge with code_challenge_method=S256.")
        if (q["code_challenge_method"] != "S256") return back("invalid_request", "Only code_challenge_method=S256 (plain is refused).")
        if (!Regex("^[A-Za-z0-9_-]{43,128}$").matches(challenge)) return back("invalid_request", "code_challenge is not an S256 challenge.")
        q["resource"]?.let { if (!sameResource(it)) return back("invalid_target", "This server gives tokens for ${resource()} only.") }
        return Check.Ok(client, redirect, challenge, state, requested(q["scope"]))
    }

    /** The scopes a request names; none of ours named ("openid", nothing at all): every one, for the person to narrow. */
    private fun requested(scope: String?): Set<String> {
        val words = scope.orEmpty().split(' ').map { it.trim() }.filter { it.isNotEmpty() }
        return if (words.none { it in Scopes.NAMES || it == "all" }) Scopes.EVERYTHING else Scopes.parse(scope)
    }

    /** Remembers an accepted check, asked [from] an address, for [user]'s answer. */
    fun hold(ok: Check.Ok, user: String, from: String): Pending {
        val now = clock()
        pending.entries.removeIf { now - it.value.at > PENDING_MS }
        // Full: the oldest of the address that asked the most goes, never someone else's.
        if (pending.size >= MAX_PENDING) pending.values.groupBy { it.from }.values.maxByOrNull { it.size }?.minByOrNull { it.at }?.let { pending.remove(it.id) }
        val p = Pending(token(""), token(""), ok.client, ok.redirect, ok.challenge, ok.state, ok.requested, user, now, shortCode(), from)
        pending[p.id] = p
        return p
    }

    fun pending(id: String?): Pending? {
        val p = id?.let { pending[it] } ?: return null
        if (clock() - p.at > PENDING_MS) { pending.remove(p.id); return null }
        return p
    }

    /** Desktop: the sign-in waiting for the window whose page shows [code], typed in any way ("abc 123"); null when none does. */
    fun waitingFor(code: String?): Pending? {
        fun plain(s: String) = s.filter { it.isLetterOrDigit() }.uppercase()
        val typed = plain(code.orEmpty())
        return pending.values.firstOrNull { clock() - it.at <= PENDING_MS && it.answer == null && plain(it.shortCode) == typed }
    }

    /**
     * The person's answer to [id] with the page's [csrf], giving [scopes] (within what was asked):
     * the address to send the browser to (the client's, with a code or access_denied), or null when
     * there is no such sign-in (any more) or the page's token is wrong.
     */
    fun answer(id: String?, csrf: String?, allow: Boolean, scopes: Set<String>): String? {
        val p = pending(id) ?: return null
        if (csrf == null || !MessageDigest.isEqual(csrf.toByteArray(), p.csrf.toByteArray())) return null
        pending.remove(p.id)
        return decide(p, allow, scopes)
    }

    /** Desktop: the sign-in with [code] answered in Trackhop's own window (its form has the window's own check); the waiting page then goes on. */
    fun answerInWindow(code: String?, allow: Boolean, scopes: Set<String>): Boolean {
        val p = waitingFor(code) ?: return false
        p.answer = decide(p, allow, scopes)
        return true
    }

    private fun decide(p: Pending, allow: Boolean, scopes: Set<String>): String {
        if (!allow) return withQuery(p.redirect, listOfNotNull("error" to "access_denied", "error_description" to "The user did not allow it.", p.state?.let { "state" to it }))
        // Never more than asked; reading always.
        val given = (scopes.filter { it in p.requested }.toSet() + Scopes.READ)
        val code = token(CODE_PREFIX)
        val now = clock()
        codes.entries.removeIf { now > it.value.until }
        if (codes.size >= MAX_CODES) codes.entries.minByOrNull { it.value.until }?.let { codes.remove(it.key) }
        codes[hash(code)] = Code(p.client.id, p.client.name, p.redirect, p.challenge, p.user, given, now + CODE_MS)
        return withQuery(p.redirect, listOfNotNull("code" to code, p.state?.let { "state" to it }))
    }

    /** Desktop's waiting page: where to go once the window answered (the sign-in then ends), or null while it waits. */
    fun takeAnswer(id: String?): String? {
        val p = pending(id) ?: return null
        val to = p.answer ?: return null
        pending.remove(p.id)
        return to
    }

    // ------------------------------------------------------------------ tokens

    private class Code(val clientId: String, val clientName: String, val redirect: String, val challenge: String, val user: String, val scopes: Set<String>, val until: Long)

    private val codes = ConcurrentHashMap<String, Code>()
    /** Codes already exchanged, and the grant each made: sent again, that grant ends (RFC 9700). */
    private val usedCodes = ConcurrentHashMap<String, Pair<String, Long>>()

    /** A grant: one assistant allowed by one person, as kept in `kv/oauth.json` (hashes only). */
    class Grant(
        val id: String, val user: String, val clientId: String, val clientName: String, val redirectHost: String,
        val scopes: Set<String>,
        val created: Long, val lastUsed: Long,
        val access: String, val accessUntil: Long,
        val refresh: String, val refreshUntil: Long,
        /** The refresh tokens it had before: one of them sent again ends the grant. */
        val old: List<String>,
        /** The ones replaced in the last [REUSE_MS], and when: sent again (the answer was lost, two at once), they still renew. */
        val recent: Map<String, Long> = emptyMap(),
    ) {
        fun copy(
            scopes: Set<String> = this.scopes, lastUsed: Long = this.lastUsed, access: String = this.access, accessUntil: Long = this.accessUntil,
            refresh: String = this.refresh, refreshUntil: Long = this.refreshUntil, old: List<String> = this.old,
            recent: Map<String, Long> = this.recent,
        ) = Grant(id, user, clientId, clientName, redirectHost, scopes, created, lastUsed, access, accessUntil, refresh, refreshUntil, old, recent)
    }

    private val lock = Any()
    /** Last use in memory, written with the next change or every few minutes: not a file write per call. */
    private val used = ConcurrentHashMap<String, Long>()
    /** Per grant, the key its MCP calls reach the API with (memory only: a restart makes new ones). */
    private val internalKeys = ConcurrentHashMap<String, String>()

    /** The answer of the token endpoint to [form]: the JSON to send with 200. */
    fun token(form: Map<String, String>): JsonObject {
        val now = clock()
        return when (form["grant_type"]) {
            "authorization_code" -> {
                val code = form["code"] ?: throw Refused("invalid_request", "Send the code.")
                val h = hash(code)
                val c = codes.remove(h)
                if (c == null) {
                    // Sent a second time: whatever it gave is taken back.
                    usedCodes.remove(h)?.let { (grant, _) -> revoke(grant) }
                    throw Refused("invalid_grant", "This code is unknown, used or expired.")
                }
                if (now > c.until) throw Refused("invalid_grant", "This code expired: sign in again.")
                if (form["client_id"] != null && form["client_id"] != c.clientId) throw Refused("invalid_grant", "This code was given to another client.")
                if (form["redirect_uri"] != null && form["redirect_uri"] != c.redirect) throw Refused("invalid_grant", "redirect_uri is not the one of the sign-in.")
                val verifier = form["code_verifier"] ?: throw Refused("invalid_request", "PKCE: send the code_verifier.")
                if (!Regex("^[A-Za-z0-9._~-]{43,128}$").matches(verifier) || !MessageDigest.isEqual(Auth.challenge(verifier).toByteArray(), c.challenge.toByteArray())) {
                    throw Refused("invalid_grant", "The code_verifier does not match the code_challenge.")
                }
                form["resource"]?.let { if (!sameResource(it)) throw Refused("invalid_target", "This server gives tokens for ${resource()} only.") }
                if (!enabled()) throw Refused("access_denied", "Signing in with OAuth is off on this Trackhop.")
                val access = token(ACCESS_PREFIX)
                val refresh = token(REFRESH_PREFIX)
                val grant = Grant(token("").take(16), c.user, c.clientId, c.clientName, hostOf(c.redirect), c.scopes, now, now, hash(access), now + ACCESS_MS, hash(refresh), now + REFRESH_MS, emptyList())
                synchronized(lock) {
                    val kept = grants().filter { it.refreshUntil > now }.sortedByDescending { maxOf(it.lastUsed, used[it.id] ?: 0) }.take(MAX_GRANTS - 1)
                    save(kept + grant)
                }
                usedCodes.entries.removeIf { now - it.value.second > USED_CODE_MS }
                usedCodes[h] = grant.id to now
                env.log("oauth", "${grant.clientName} (${grant.redirectHost}) was allowed by ${grant.user}: ${Scopes.format(grant.scopes)}")
                answer(access, refresh, grant.scopes)
            }
            "refresh_token" -> {
                val refresh = form["refresh_token"] ?: throw Refused("invalid_request", "Send the refresh_token.")
                val h = hash(refresh)
                if (!enabled()) throw Refused("invalid_grant", "Signing in with OAuth is off on this Trackhop.")
                val next = token(REFRESH_PREFIX)
                val access = token(ACCESS_PREFIX)
                val scopes = synchronized(lock) {
                    val all = grants()
                    val g = all.firstOrNull { MessageDigest.isEqual(it.refresh.toByteArray(), h.toByteArray()) }
                        // Replaced moments ago: the assistant never got the answer and asks again, or two of its conversations asked together.
                        ?: all.firstOrNull { gr -> gr.recent.any { (old, at) -> MessageDigest.isEqual(old.toByteArray(), h.toByteArray()) && now - at <= REUSE_MS } }
                    if (g == null) {
                        // An old one sent again: someone else has a copy. The grant ends.
                        all.firstOrNull { gr -> gr.old.any { MessageDigest.isEqual(it.toByteArray(), h.toByteArray()) } }?.let {
                            env.log("oauth", "${it.clientName}: an old refresh token was sent again, access taken back")
                            revoke(it.id)
                        }
                        throw Refused("invalid_grant", "This refresh token is unknown, used or expired: sign in again.")
                    }
                    if (now > g.refreshUntil) { revoke(g.id); throw Refused("invalid_grant", "This refresh token expired: sign in again.") }
                    if (form["client_id"] != null && form["client_id"] != g.clientId) throw Refused("invalid_grant", "This refresh token was given to another client.")
                    form["resource"]?.let { if (!sameResource(it)) throw Refused("invalid_target", "This server gives tokens for ${resource()} only.") }
                    val updated = g.copy(lastUsed = maxOf(g.lastUsed, used[g.id] ?: 0), access = hash(access), accessUntil = now + ACCESS_MS, refresh = hash(next), refreshUntil = now + REFRESH_MS, old = (g.old + g.refresh).takeLast(MAX_OLD),
                        recent = g.recent.filterValues { now - it <= REUSE_MS } + (g.refresh to now))
                    save(all.map { if (it.id == g.id) updated else it })
                    g.scopes
                }
                answer(access, next, scopes)
            }
            null -> throw Refused("invalid_request", "Send grant_type.")
            else -> throw Refused("unsupported_grant_type", "Only authorization_code and refresh_token.")
        }
    }

    private fun answer(access: String, refresh: String, scopes: Set<String>) = buildJsonObject {
        put("access_token", access)
        put("token_type", "Bearer")
        put("expires_in", ACCESS_MS / 1000)
        put("refresh_token", refresh)
        put("scope", Scopes.format(scopes))
    }

    /** The grant [header] ("Bearer <access token>") belongs to, while the token is good; null otherwise. */
    fun grantFor(header: String?): Grant? {
        val given = bearer(header)?.takeIf { it.startsWith(ACCESS_PREFIX) } ?: return null
        if (!enabled()) return null
        val h = hash(given)
        val now = clock()
        val g = grants().firstOrNull { MessageDigest.isEqual(it.access.toByteArray(), h.toByteArray()) } ?: return null
        if (now > g.accessUntil) return null
        touch(g, now)
        return g
    }

    /** The key [grant]'s MCP calls reach the API with: made on first use, kept in memory only. */
    fun internalKey(grant: Grant): String = internalKeys.computeIfAbsent(grant.id) { token(INTERNAL_PREFIX) }

    /** The grant whose internal key [header] carries ("Bearer thi_…"), while it stands; null otherwise. */
    fun internalGrant(header: String?): Grant? {
        val given = bearer(header)?.takeIf { it.startsWith(INTERNAL_PREFIX) } ?: return null
        if (!enabled()) return null
        val id = internalKeys.entries.firstOrNull { MessageDigest.isEqual(it.value.toByteArray(), given.toByteArray()) }?.key ?: return null
        return grants().firstOrNull { it.id == id }
    }

    /** True when [header]'s token ("<word> <token>") is one this person's Trackhop gave and still knows: for a shared server's routing. */
    fun knows(header: String?): Boolean {
        val given = header?.substringAfter(' ', "")?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val h = hash(given)
        return when {
            given.startsWith(CODE_PREFIX) -> codes.containsKey(h) || usedCodes.containsKey(h)
            given.startsWith(REFRESH_PREFIX) -> grants().any { it.refresh == h || h in it.old }
            given.startsWith(ACCESS_PREFIX) -> grants().any { it.access == h }
            given.startsWith(INTERNAL_PREFIX) -> internalKeys.values.any { MessageDigest.isEqual(it.toByteArray(), given.toByteArray()) }
            else -> false
        }
    }

    /** RFC 7009: the grant [token] (access or refresh) belongs to ends; nothing is said either way. */
    fun revokeToken(token: String?) {
        val h = hash(token ?: return)
        grants().firstOrNull { it.access == h || it.refresh == h }?.let { revoke(it.id) }
    }

    private fun touch(g: Grant, now: Long) {
        used[g.id] = now
        if (now - g.lastUsed > TOUCH_MS) synchronized(lock) { save(grants()) }
    }

    // ------------------------------------------------------------------ grants

    /** The grants that still stand, newest first, with their last use. */
    fun list(): List<Grant> {
        val now = clock()
        return grants().filter { it.refreshUntil > now }.map { g -> used[g.id]?.let { u -> g.copy(lastUsed = maxOf(g.lastUsed, u)) } ?: g }.sortedByDescending { it.created }
    }

    /** The grant [id], or the only one whose assistant's name is [id] (any case); null otherwise. */
    fun find(id: String): Grant? = list().let { all -> all.firstOrNull { it.id == id } ?: all.filter { it.clientName.equals(id.trim(), ignoreCase = true) }.singleOrNull() }

    /** Ends grant [id] (its tokens and its key stop working at once); false when there is none. */
    fun revoke(id: String): Boolean = synchronized(lock) {
        val all = grants()
        val g = all.firstOrNull { it.id == id } ?: return false
        save(all.filter { it.id != id })
        internalKeys.remove(id)
        used.remove(id)
        env.log("oauth", "access of ${g.clientName} (${g.redirectHost}) taken back")
        true
    }

    /** Ends every grant: the API turned off, or the person asked. How many ended. */
    fun revokeAll(): Int = synchronized(lock) {
        val n = grants().size
        if (n > 0) save(emptyList())
        internalKeys.clear()
        used.clear()
        n
    }

    /** Gives grant [id] these [scopes] (narrower or wider: the person decides here, not the assistant); the grant, or null. */
    fun setScopes(id: String, scopes: Set<String>): Grant? = synchronized(lock) {
        val all = grants()
        val g = all.firstOrNull { it.id == id } ?: return null
        val updated = g.copy(scopes = scopes.filter { it in Scopes.NAMES }.toSet() + Scopes.READ)
        save(all.map { if (it.id == id) updated else it })
        env.log("oauth", "${g.clientName} may now: ${Scopes.format(updated.scopes)}")
        updated
    }

    private fun grants(): List<Grant> = runCatching {
        val text = kv["grants"].orEmpty().ifEmpty { return emptyList() }
        Json.parseToJsonElement(text).jsonArray.map { e ->
            val o = e.jsonObject
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            fun l(k: String) = o[k]?.jsonPrimitive?.long ?: 0L
            Grant(s("id"), s("user"), s("client"), s("name"), s("host"), o["scopes"]?.let { Scopes.parse(it.jsonPrimitive.contentOrNull) } ?: Scopes.EVERYTHING,
                l("created"), l("lastUsed"), s("access"), l("accessUntil"), s("refresh"), l("refreshUntil"),
                (o["old"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                (o["recent"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.let { k to it } }.orEmpty().toMap())
        }
    }.getOrDefault(emptyList())

    private fun save(list: List<Grant>) {
        kv["grants"] = buildJsonArray {
            list.forEach { g ->
                add(buildJsonObject {
                    put("id", g.id); put("user", g.user); put("client", g.clientId); put("name", g.clientName); put("host", g.redirectHost)
                    put("scopes", Scopes.format(g.scopes))
                    put("created", g.created); put("lastUsed", maxOf(g.lastUsed, used[g.id] ?: 0))
                    put("access", g.access); put("accessUntil", g.accessUntil); put("refresh", g.refresh); put("refreshUntil", g.refreshUntil)
                    putJsonArray("old") { g.old.forEach { add(it) } }
                    put("recent", buildJsonObject { g.recent.forEach { (k, at) -> put(k, at) } })
                })
            }
        }.toString()
    }

    // ------------------------------------------------------------------ helpers

    /** [given] names this server's MCP endpoint: the same scheme, host and path, case and a final slash aside. */
    fun sameResource(given: String): Boolean = normal(given) == normal(resource())

    private fun normal(u: String): String = runCatching {
        val uri = URI(u.trim())
        "${uri.scheme!!.lowercase()}://${uri.rawAuthority.lowercase()}${uri.rawPath.orEmpty().trimEnd('/')}"
    }.getOrDefault(u.trim())

    private fun bearer(header: String?): String? = header?.takeIf { it.startsWith("Bearer ") }?.substring(7)?.trim()

    private fun token(prefix: String): String = prefix + b64(ByteArray(32).also { random.nextBytes(it) })

    private fun shortCode(): String {
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { letters[random.nextInt(letters.length)] }.joinToString("").let { it.take(3) + "-" + it.drop(3) }
    }

    private val clientKey: ByteArray by lazy { loadKey(File(File(keyDir, "kv"), KEY_FILE)) }

    private fun mac(text: String): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(clientKey, "HmacSHA256"))
        doFinal(text.toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val KV = "oauth"
        const val GUIDE = "https://trackhop.org/guide/ai-agents"
        const val CLIENT_PREFIX = "thclient1."
        const val CODE_PREFIX = "thc_"
        const val ACCESS_PREFIX = "tha_"
        const val REFRESH_PREFIX = "thr_"
        const val INTERNAL_PREFIX = "thi_"
        private const val KEY_FILE = "oauth_clients.key"
        const val ACCESS_MS = 3_600_000L
        const val REFRESH_MS = 30 * 86_400_000L
        const val CODE_MS = 60_000L
        /** A refresh token just replaced still renews for this long. */
        const val REUSE_MS = 60_000L
        const val PENDING_MS = 10 * 60_000L
        private const val USED_CODE_MS = 10 * 60_000L
        private const val TOUCH_MS = 5 * 60_000L
        private const val MAX_PENDING = 200
        private const val MAX_CODES = 200
        private const val MAX_GRANTS = 25
        private const val MAX_OLD = 10
        private const val MAX_REDIRECTS = 5
        private const val MAX_NAME = 80

        fun hash(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        fun loopback(host: String?): Boolean = host?.lowercase()?.removePrefix("[")?.removeSuffix("]") in setOf("127.0.0.1", "localhost", "::1")

        /**
         * Cursor's own link: Cursor registers three addresses to go back to, and one is not a web address but a link
         * the computer opens in the app (cursor://anysphere.cursor-mcp/oauth/callback). Refusing it refuses Cursor
         * whole. Only its own part of those links ("anysphere" is Cursor's maker): any other is an extension's.
         */
        fun cursorLink(u: URI): Boolean = u.scheme?.lowercase() == "cursor" && u.host?.lowercase()?.startsWith("anysphere.") == true && u.port == -1

        /** Why [uri] cannot be an assistant's redirect: https anywhere, plain http only to this computer, and Cursor's own link; null when fine. */
        fun redirectProblem(uri: String): String? {
            if (uri.length > 500) return "A redirect address is at most 500 characters."
            val u = runCatching { URI(uri) }.getOrNull() ?: return "Not an address: $uri"
            if (u.rawFragment != null) return "A redirect address has no #fragment."
            if (u.rawUserInfo != null) return "A redirect address has no user name in it."
            if (u.host.isNullOrBlank()) return "A redirect address needs a host: $uri"
            return when (u.scheme?.lowercase()) {
                "https" -> null
                "http" -> if (loopback(u.host)) null else "Plain http only for 127.0.0.1 or localhost: use https."
                "cursor" -> if (cursorLink(u)) null else "Of the cursor:// links, only Cursor's own (cursor://anysphere…)."
                else -> "Only https addresses (or http to 127.0.0.1)."
            }
        }

        /** A client's own name, as it may be shown: no control or invisible characters, not too long. */
        fun cleanName(name: String?): String {
            val n = name.orEmpty().filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() }.trim().replace(Regex("\\s+"), " ")
            return (if (n.length > MAX_NAME) n.take(MAX_NAME - 1) + "…" else n).ifEmpty { "An unnamed assistant" }
        }

        /** Where [uri] leads, for the person: its host, or "cursor://…" for [cursorLink], which is no website. */
        fun hostOf(uri: String): String = runCatching { URI(uri).let { u -> if (cursorLink(u)) "cursor://" + u.host!!.lowercase() else u.host?.lowercase() } }.getOrNull().orEmpty()

        /** A link that opens an app on the computer where the browser is, not a page. */
        fun opensAnApp(uri: String): Boolean = runCatching { cursorLink(URI(uri)) }.getOrDefault(false)

        fun withQuery(base: String, params: List<Pair<String, String>>): String {
            val q = params.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
            return base + (if ('?' in base) "&" else "?") + q
        }

        private fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

        private val KEY_LOCK: Any = "trackhop-oauth-client-key".intern()

        /**
         * The key in [file], made the first time. The engines of a shared server live in class loaders
         * of their own: the lock is a string the whole JVM shares, so two never make two keys.
         */
        fun loadKey(file: File): ByteArray = synchronized(KEY_LOCK) {
            runCatching { Base64.getDecoder().decode(file.readText().trim()) }.getOrNull()?.takeIf { it.size >= 32 }?.let { return it }
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            writePrivate(file, Base64.getEncoder().encodeToString(key))
            key
        }
    }
}

/**
 * How many tries each client gets in a window at the sign-in's open doors: registering, asking to
 * sign in, the token endpoint. Past it a client waits for the window to pass (429).
 */
internal class RateLimit(private val max: Int, private val windowMs: Long, private val clock: () -> Long = System::currentTimeMillis) {
    private val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()

    /** True when [client] may go ahead now (and counts it). */
    fun take(client: String): Boolean {
        val now = clock()
        if (hits.size > 5_000) hits.entries.removeIf { e -> synchronized(e.value) { e.value.lastOrNull()?.let { now - it > windowMs } ?: true } }
        val q = hits.computeIfAbsent(client) { ArrayDeque() }
        synchronized(q) {
            while (q.isNotEmpty() && now - q.first() > windowMs) q.removeFirst()
            if (q.size >= max) return false
            q.addLast(now)
            return true
        }
    }
}
