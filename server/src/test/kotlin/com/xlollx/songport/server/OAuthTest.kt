package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** The AI assistants' sign-in (OAuth.kt, OAuthWeb.kt): the whole flow against a real server, its refusals, scopes, Desktop and a shared server. */
class OAuthTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var web: Web
    private lateinit var base: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("me:sekret".toByteArray())
    private val redirect = "https://claude.ai/api/mcp/auth_callback"

    private fun startServer(permissions: Set<String>? = null, password: String? = "sekret") {
        data = tmp.newFolder()
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), PUBLIC, permissions)
        web = Web(env, Runner(env), Auth(env), password, "test")
        server = web.start(0)
        base = "http://127.0.0.1:${server.address.port}"
        LocalKey.write(data, server.address.port)
        File(data, "csv").mkdirs()
        File(data, "csv/Road trip.csv").writeText("title,artist\nSong One,Band A\nSong Two,Band B\n")
        env.store.upsertJob(SyncJob("j1", "Road trip", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, null, "Road trip copy")))
    }

    @Before fun start() = startServer()

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
    }

    // ------------------------------------------------------------------ helpers

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
    private fun form(m: Map<String, String>) = m.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content

    private fun http(method: String, path: String, body: String? = null, vararg headers: String, url: String = base): HttpResponse<String> =
        client.send(HttpRequest.newBuilder(URI("$url$path")).apply { if (headers.isNotEmpty()) headers(*headers) }
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())

    private fun register(name: String = "Claude", redirects: List<String> = listOf(redirect), url: String = base): String {
        val r = http("POST", "/oauth/register", """{"client_name":${Json.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), kotlinx.serialization.json.JsonPrimitive(name))},"redirect_uris":[${redirects.joinToString(",") { "\"$it\"" }}],"token_endpoint_auth_method":"none"}""",
            "Content-Type", "application/json", url = url)
        assertEquals(r.body(), 201, r.statusCode())
        return json(r.body()).s("client_id")!!
    }

    private fun pkce(): Pair<String, String> {
        val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        return verifier to challenge
    }

    private fun authorizePath(clientId: String, challenge: String, extra: Map<String, String> = emptyMap()) = "/oauth/authorize?" + form(mapOf(
        "response_type" to "code", "client_id" to clientId, "redirect_uri" to redirect, "code_challenge" to challenge,
        "code_challenge_method" to "S256", "state" to "st4te", "resource" to "$PUBLIC/mcp",
    ) + extra)

    private fun hidden(page: String, name: String) = Regex("name=\"$name\" value=\"([^\"]+)\"").find(page)!!.groupValues[1]

    /** The consent page answered: the Location the browser is sent to. */
    private fun consent(clientId: String, challenge: String, preset: String = "all", extra: Map<String, String> = emptyMap(), allow: Boolean = true, auth: String = basic): String {
        val page = http("GET", authorizePath(clientId, challenge, extra), null, "Authorization", auth)
        assertEquals(page.body(), 200, page.statusCode())
        val answer = http("POST", "/oauth/authorize", form(mapOf("req" to hidden(page.body(), "req"), "csrf" to hidden(page.body(), "csrf"), "preset" to preset, "action" to if (allow) "allow" else "deny")),
            "Authorization", auth, "Content-Type", "application/x-www-form-urlencoded")
        assertEquals(answer.body(), 302, answer.statusCode())
        return answer.headers().firstValue("Location").get()
    }

    private fun param(location: String, name: String) = location.substringAfter('?').split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.let { URLDecoder.decode(it, Charsets.UTF_8) }

    private fun token(params: Map<String, String>, url: String = base) = http("POST", "/oauth/token", form(params), "Content-Type", "application/x-www-form-urlencoded", url = url)

    private fun exchange(clientId: String, code: String, verifier: String, url: String = base): JsonObject {
        val r = token(mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier, "client_id" to clientId, "redirect_uri" to redirect, "resource" to "$PUBLIC/mcp"), url)
        assertEquals(r.body(), 200, r.statusCode())
        return json(r.body())
    }

    private fun signIn(clientId: String, preset: String = "all", extra: Map<String, String> = emptyMap()): JsonObject {
        val (verifier, challenge) = pkce()
        val to = consent(clientId, challenge, preset, extra)
        assertTrue(to, to.startsWith("$redirect?code="))
        assertEquals("st4te", param(to, "state"))
        return exchange(clientId, param(to, "code")!!, verifier)
    }

    private fun mcp(auth: String?, body: String, url: String = base) = http("POST", "/mcp", body, *(listOf("Content-Type", "application/json") + (auth?.let { listOf("Authorization", it) } ?: emptyList())).toTypedArray(), url = url)
    private fun call(id: Int, tool: String, args: String = "{}") = """{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":{"name":"$tool","arguments":$args}}"""
    private fun toolNames(access: String) = json(mcp("Bearer $access", """{"jsonrpc":"2.0","id":1,"method":"tools/list"}""").body())["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject.s("name")!! }
    private fun JsonObject.text() = this["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject.s("text")!!
    private fun JsonObject.failed() = this["result"]!!.jsonObject["isError"]!!.jsonPrimitive.boolean

    // ------------------------------------------------------------------ tests

    @Test fun theMetadataSaysWhereToSignIn() {
        // The API off: no sign-in offered, as before.
        val off = mcp(null, call(1, "list_syncs"))
        assertEquals(403, off.statusCode())
        assertFalse(off.headers().firstValue("WWW-Authenticate").isPresent)
        Api.newToken(env)
        val challenge = mcp(null, call(1, "list_syncs"))
        assertEquals(401, challenge.statusCode())
        assertTrue(challenge.headers().firstValue("WWW-Authenticate").get().contains("resource_metadata=\"$PUBLIC/.well-known/oauth-protected-resource/mcp\""))
        for (path in listOf("/.well-known/oauth-protected-resource/mcp", "/.well-known/oauth-protected-resource")) {
            val r = http("GET", path)
            assertEquals(200, r.statusCode())
            assertEquals("*", r.headers().firstValue("Access-Control-Allow-Origin").get())
            assertFalse(r.headers().firstValue("Access-Control-Allow-Credentials").isPresent)
            assertEquals("$PUBLIC/mcp", json(r.body()).s("resource"))
        }
        for (path in listOf("/.well-known/oauth-authorization-server", "/.well-known/openid-configuration")) {
            val m = json(http("GET", path).body())
            assertEquals(PUBLIC, m.s("issuer"))
            assertEquals("$PUBLIC/oauth/token", m.s("token_endpoint"))
            assertEquals(listOf("S256"), m["code_challenge_methods_supported"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(Scopes.NAMES, m["scopes_supported"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertNull(m["trackhop_warning"])
        }
        assertEquals(204, http("OPTIONS", "/oauth/token", null, "Origin", "https://claude.ai", "Access-Control-Request-Method", "POST").statusCode())
    }

    @Test fun theWholeFlowRefreshRotationAndRevoke() {
        val apiToken = Api.newToken(env)
        val clientId = register("Claude <b>evil</b>")
        val (verifier, challenge) = pkce()
        // The consent page comes after the page's own password.
        assertEquals(401, http("GET", authorizePath(clientId, challenge)).statusCode())
        val page = http("GET", authorizePath(clientId, challenge), null, "Authorization", basic).body()
        assertTrue(page.contains("Claude &lt;b&gt;evil&lt;/b&gt;"))
        assertFalse(page.contains("<b>evil</b>"))
        assertTrue(page.contains("claude.ai"))
        // A form without the page's token is refused.
        val forged = http("POST", "/oauth/authorize", form(mapOf("req" to hidden(page, "req"), "csrf" to "nope", "action" to "allow")), "Authorization", basic, "Content-Type", "application/x-www-form-urlencoded")
        assertEquals(400, forged.statusCode())
        val to = consent(clientId, challenge)
        val code = param(to, "code")!!
        val first = exchange(clientId, code, verifier)
        assertEquals("Bearer", first.s("token_type"))
        assertEquals(Scopes.format(Scopes.EVERYTHING), first.s("scope"))
        val access = first.s("access_token")!!
        val refresh = first.s("refresh_token")!!
        // Only hashes are kept.
        val stored = File(data, "kv/oauth.json").readText()
        assertFalse(stored.contains(access) || stored.contains(refresh))
        assertTrue(stored.contains(OAuth.hash(access)))

        // The assistant uses Trackhop.
        val init = mcp("Bearer $access", """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
        assertEquals(200, init.statusCode())
        val listed = json(mcp("Bearer $access", call(2, "list_syncs")).body())
        assertTrue(listed.text(), listed.text().contains("Road trip"))
        // Its internal key, never the API token, reaches the API: the API token was not handed out.
        assertFalse(listed.toString().contains(apiToken))
        // The API token still works on /mcp exactly as before.
        assertTrue(json(mcp("Bearer $apiToken", call(3, "list_syncs")).body()).text().contains("Road trip"))
        // The access token itself is no API token.
        assertEquals(401, http("GET", "/api/v1/status", null, "Authorization", "Bearer $access").statusCode())
        // A code works once: sent again, the grant it made ends.
        assertEquals("invalid_grant", json(token(mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier, "client_id" to clientId)).body()).s("error"))
        assertEquals(401, mcp("Bearer $access", call(4, "list_syncs")).statusCode())

        // Again, then refresh: new tokens, the old access token stops.
        val second = signIn(clientId)
        val grants = json(http("GET", "/api/v1/oauth/grants", null, "Authorization", "Bearer $apiToken").body())["grants"]!!.jsonArray
        assertEquals(1, grants.size)
        assertEquals("you", grants[0].jsonObject.s("user"))
        val refreshed = token(mapOf("grant_type" to "refresh_token", "refresh_token" to second.s("refresh_token")!!, "client_id" to clientId))
        assertEquals(refreshed.body(), 200, refreshed.statusCode())
        val third = json(refreshed.body())
        assertEquals(401, mcp("Bearer ${second.s("access_token")}", call(5, "list_syncs")).statusCode())
        assertEquals(200, mcp("Bearer ${third.s("access_token")}", call(6, "list_syncs")).statusCode())
        // The old refresh token sent again at once (the answer was lost): it renews once more, nothing ends.
        val retried = token(mapOf("grant_type" to "refresh_token", "refresh_token" to second.s("refresh_token")!!))
        assertEquals(retried.body(), 200, retried.statusCode())
        assertEquals(200, mcp("Bearer ${json(retried.body()).s("access_token")}", call(7, "list_syncs")).statusCode())

        // Revoked through the API: its token stops at once.
        val fourth = signIn(clientId)
        val id = json(http("GET", "/api/v1/oauth/grants", null, "Authorization", "Bearer $apiToken").body())["grants"]!!.jsonArray[0].jsonObject.s("id")!!
        assertEquals(200, http("DELETE", "/api/v1/oauth/grants/$id", null, "Authorization", "Bearer $apiToken").statusCode())
        assertEquals(401, mcp("Bearer ${fourth.s("access_token")}", call(8, "list_syncs")).statusCode())
        // RFC 7009 too, and turning the API off ends every grant.
        val fifth = signIn(clientId)
        assertEquals(200, http("POST", "/oauth/revoke", form(mapOf("token" to fifth.s("refresh_token")!!)), "Content-Type", "application/x-www-form-urlencoded").statusCode())
        assertEquals(401, mcp("Bearer ${fifth.s("access_token")}", call(9, "list_syncs")).statusCode())
        signIn(clientId)
        http("POST", "/tools/api", form(mapOf("action" to "revoke")), "Authorization", basic, "Content-Type", "application/x-www-form-urlencoded")
        assertTrue(OAuth(env, false, data).list().isEmpty())
    }

    @Test fun badRequestsAreRefused() {
        Api.newToken(env)
        val clientId = register()
        val (verifier, challenge) = pkce()
        // An unknown client or a redirect it did not register: a page of ours, never a redirect.
        assertEquals(400, http("GET", authorizePath("thclient1.forged.sig", challenge), null, "Authorization", basic).statusCode())
        val wrongRedirect = http("GET", authorizePath(clientId, challenge).replace(enc(redirect), enc("https://evil.example/cb")), null, "Authorization", basic)
        assertEquals(400, wrongRedirect.statusCode())
        assertFalse(wrongRedirect.headers().firstValue("Location").isPresent)
        // Plain PKCE, none at all, another resource: back to the client with the error.
        // Said on a page of ours, with the way back to press: a link here never leads straight to an address someone registered.
        fun back(extra: Map<String, String>, drop: String? = null): String {
            val path = authorizePath(clientId, challenge, extra).let { p -> drop?.let { d -> p.replace(Regex("&$d=[^&]*"), "") } ?: p }
            val r = http("GET", path, null, "Authorization", basic)
            assertEquals(r.body(), 400, r.statusCode())
            assertFalse(r.headers().firstValue("Location").isPresent)
            assertTrue(r.body(), r.body().contains("Back to claude.ai"))
            return Regex("href=\"([^\"]+)\" rel=\"noreferrer\"").find(r.body())!!.groupValues[1].replace("&amp;", "&")
        }
        assertEquals("invalid_request", param(back(mapOf("code_challenge_method" to "plain")), "error"))
        assertEquals("invalid_request", param(back(emptyMap(), drop = "code_challenge"), "error"))
        assertEquals("invalid_target", param(back(mapOf("resource" to "https://other.example/mcp")), "error"))
        assertEquals("st4te", param(back(mapOf("resource" to "https://other.example/mcp")), "state"))
        // The same resource written a little differently is fine.
        assertTrue(consent(clientId, challenge, extra = mapOf("resource" to "HTTPS://Trackhop.Example/mcp/")).contains("code="))
        // Cancel: access_denied.
        assertEquals("access_denied", param(consent(clientId, challenge, allow = false), "error"))
        // The wrong verifier, the wrong redirect at the token endpoint.
        val code = param(consent(clientId, challenge), "code")!!
        val (otherVerifier, _) = pkce()
        assertEquals("invalid_grant", json(token(mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to otherVerifier, "client_id" to clientId)).body()).s("error"))
        val code2 = param(consent(clientId, challenge), "code")!!
        assertEquals("invalid_grant", json(token(mapOf("grant_type" to "authorization_code", "code" to code2, "code_verifier" to verifier, "redirect_uri" to "https://claude.ai/other")).body()).s("error"))
        val code3 = param(consent(clientId, challenge), "code")!!
        assertEquals("invalid_target", json(token(mapOf("grant_type" to "authorization_code", "code" to code3, "code_verifier" to verifier, "resource" to "https://other.example/mcp")).body()).s("error"))
        assertEquals("unsupported_grant_type", json(token(mapOf("grant_type" to "password")).body()).s("error"))
        // Registrations: https only (or http to this computer).
        assertEquals(400, http("POST", "/oauth/register", """{"redirect_uris":["http://evil.example/cb"]}""", "Content-Type", "application/json").statusCode())
        assertEquals(400, http("POST", "/oauth/register", """{"redirect_uris":["javascript:alert(1)"]}""", "Content-Type", "application/json").statusCode())
        assertEquals(201, http("POST", "/oauth/register", """{"redirect_uris":["http://127.0.0.1:33418/callback"]}""", "Content-Type", "application/json").statusCode())
    }

    /** Cursor registers three addresses to go back to, one a link of its own that opens the app: refusing that one refused Cursor whole. */
    @Test fun cursorRegistersWithItsOwnLink() {
        Api.newToken(env)
        val own = "cursor://anysphere.cursor-mcp/oauth/callback"
        val clientId = register("Cursor", listOf(own, "https://www.cursor.com/agents/mcp/oauth/callback", "http://localhost:8787/callback"))
        val (verifier, challenge) = pkce()
        val page = http("GET", authorizePath(clientId, challenge, mapOf("redirect_uri" to own)), null, "Authorization", basic)
        assertEquals(page.body(), 200, page.statusCode())
        assertTrue(page.body(), page.body().contains("cursor://anysphere.cursor-mcp") && page.body().contains("opens the Cursor app"))
        val to = consent(clientId, challenge, extra = mapOf("redirect_uri" to own))
        assertTrue(to, to.startsWith("$own?code="))
        assertEquals("st4te", param(to, "state"))
        val got = token(mapOf("grant_type" to "authorization_code", "code" to param(to, "code")!!, "code_verifier" to verifier, "client_id" to clientId, "redirect_uri" to own, "resource" to "$PUBLIC/mcp"))
        assertEquals(got.body(), 200, got.statusCode())
        assertTrue(toolNames(json(got.body()).s("access_token")!!).isNotEmpty())
        // A web address says nothing of an app.
        assertFalse(http("GET", authorizePath(register(), challenge), null, "Authorization", basic).body().contains("opens the Cursor app"))
        // Only Cursor's own part of those links, and no other app's.
        for (bad in listOf("cursor://evil.example/cb", "cursor://someone.extension/oauth", "cursor:anysphere.cursor-mcp", "cursor://anysphere.cursor-mcp:80/cb", "cursor://anysphere.cursor-mcp/cb#x",
            "cursor://user@anysphere.cursor-mcp/cb", "vscode://anysphere.cursor-mcp/cb", "ms-msdt://anysphere.x/cb", "file://anysphere.x/etc/passwd", "intent://anysphere.x/#Intent;end"))
            assertEquals(bad, 400, http("POST", "/oauth/register", """{"redirect_uris":["$bad"]}""", "Content-Type", "application/json").statusCode())
    }

    @Test fun aRefreshTokenSentAgainRenewsForAMinuteAndThenEndsTheGrant() {
        Api.newToken(env)
        var now = 1_000_000_000L
        val o = OAuth(env, false, data) { now }
        val c = o.register(json("""{"client_name":"Grok","redirect_uris":["$redirect"]}""")).s("client_id")!!
        fun signedIn(): String {
            val (verifier, challenge) = pkce()
            val ok = o.check(mapOf("client_id" to c, "redirect_uri" to redirect, "response_type" to "code", "code_challenge" to challenge, "code_challenge_method" to "S256")) as OAuth.Check.Ok
            val p = o.hold(ok, "me", "203.0.113.1")
            val code = param(o.answer(p.id, p.csrf, true, Scopes.EVERYTHING)!!, "code")!!
            return o.token(mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier)).s("refresh_token")!!
        }
        fun renew(refresh: String) = o.token(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh))
        fun refused(refresh: String) = try { renew(refresh); false } catch (e: OAuth.Refused) { true }
        val first = signedIn()
        val second = renew(first)
        // Asked again twice within the minute, and by the conversation that got the first answer: all go on.
        now += 20_000
        val third = renew(first)
        now += 20_000
        val fourth = renew(first)
        renew(second.s("refresh_token")!!)
        assertEquals(1, o.list().size)
        assertTrue(o.grantFor("Bearer ${fourth.s("access_token")}") == null)
        // After its minute it is a copy: the grant ends, whoever holds the newest token too.
        now += 21_000
        assertTrue(refused(first))
        assertTrue(o.list().isEmpty())
        assertTrue(refused(third.s("refresh_token")!!))
        // The minute runs from each token's own change, never from the last renewal.
        val a = signedIn()
        val b = renew(a).s("refresh_token")!!
        now += 50_000
        renew(b)
        now += 11_000
        assertTrue(refused(a))
        assertTrue(o.list().isEmpty())
    }

    /** One address asking without end pushes out its own requests, not the one of the person who is signing in. */
    @Test fun manyRequestsFromOneAddressLeaveTheOthersWaiting() {
        val o = web.oauth
        val ok = OAuth.Check.Ok(OAuth.Client("c", "Claude", listOf(redirect)), redirect, "x".repeat(43), null, Scopes.EVERYTHING)
        val mine = o.hold(ok, "me", "198.51.100.7")
        val first = o.hold(ok, "me", "203.0.113.1")
        repeat(500) { o.hold(ok, "me", "203.0.113.1") }
        assertNotNull(o.pending(mine.id))
        assertNull(o.pending(first.id))
        assertEquals(mine.id, o.waitingFor(mine.shortCode)?.id)
    }

    @Test fun aCodeExpiresAfterAMinute() {
        Api.newToken(env)
        var now = 1_000_000L
        val o = OAuth(env, false, data) { now }
        val c = o.register(json("""{"client_name":"Grok","redirect_uris":["$redirect"]}""")).s("client_id")!!
        val (verifier, challenge) = pkce()
        val ok = o.check(mapOf("response_type" to "code", "client_id" to c, "redirect_uri" to redirect, "code_challenge" to challenge, "code_challenge_method" to "S256")) as OAuth.Check.Ok
        val p = o.hold(ok, "you", "203.0.113.1")
        val code = param(o.answer(p.id, p.csrf, true, Scopes.EVERYTHING)!!, "code")!!
        now += OAuth.CODE_MS + 1
        val e = runCatching { o.token(mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier)) }.exceptionOrNull() as OAuth.Refused
        assertEquals("invalid_grant", e.error)
        // An access token lasts an hour.
        val p2 = o.hold(ok, "you", "203.0.113.1")
        val code2 = param(o.answer(p2.id, p2.csrf, true, Scopes.EVERYTHING)!!, "code")!!
        val t = o.token(mapOf("grant_type" to "authorization_code", "code" to code2, "code_verifier" to verifier))
        assertNotNull(o.grantFor("Bearer ${t.s("access_token")}"))
        now += OAuth.ACCESS_MS + 1
        assertNull(o.grantFor("Bearer ${t.s("access_token")}"))
    }

    @Test fun someoneWithoutTheApiOrWithoutAPasswordCannotAllow() {
        server.stop(0); LocalKey.reset()
        startServer(permissions = setOf(Permissions.RADIO))
        Api.newToken(env)
        val clientId = register()
        val page = http("GET", authorizePath(clientId, pkce().second), null, "Authorization", basic)
        assertEquals(403, page.statusCode())
        assertTrue(page.body().contains("not turned on for you"))
        server.stop(0); LocalKey.reset()
        startServer(password = null)
        Api.newToken(env)
        val open = http("GET", authorizePath(register(), pkce().second))
        assertEquals(403, open.statusCode())
        assertTrue(open.body().contains("SONGPORT_PASSWORD"))
    }

    @Test fun scopesLimitAnAssistantAndATokenAtTheApi() {
        val apiToken = Api.newToken(env)
        val clientId = register()
        val read = signIn(clientId, preset = "read")
        assertEquals("read", read.s("scope"))
        val tools = toolNames(read.s("access_token")!!)
        assertTrue(tools.containsAll(listOf("list_syncs", "get_sync", "preview_sync")))
        assertFalse(tools.any { it in setOf("run_sync", "create_sync", "add_tracks", "change_setting", "delete_sync") })
        val refused = json(mcp("Bearer ${read.s("access_token")}", call(1, "run_sync", """{"sync":"Road trip"}""")).body())
        assertTrue(refused.failed())
        assertTrue(refused.text(), refused.text().contains("syncs.run"))
        assertTrue(json(mcp("Bearer ${read.s("access_token")}", call(2, "get_sync", """{"sync":"Road trip"}""")).body()).text().contains("Road trip"))
        // Widened by the person, without signing in again.
        val id = json(http("GET", "/api/v1/oauth/grants", null, "Authorization", "Bearer $apiToken").body())["grants"]!!.jsonArray[0].jsonObject.s("id")!!
        val widened = http("PATCH", "/api/v1/oauth/grants/$id", """{"scopes":["read","syncs.run"]}""", "Authorization", "Bearer $apiToken", "Content-Type", "application/json")
        assertEquals(widened.body(), 200, widened.statusCode())
        assertTrue(toolNames(read.s("access_token")!!).contains("run_sync"))
        assertFalse(toolNames(read.s("access_token")!!).contains("create_sync"))
        // What it asked for is the most the person can give.
        val asked = signIn(clientId, preset = "all", extra = mapOf("scope" to "read syncs.run"))
        assertEquals("read syncs.run", asked.s("scope"))
        // An API token limited to reading.
        val limited = Api.newToken(env, setOf(Scopes.READ))
        assertEquals(200, http("GET", "/api/v1/syncs", null, "Authorization", "Bearer $limited").statusCode())
        val run = http("POST", "/api/v1/syncs/j1/run", "{}", "Authorization", "Bearer $limited", "Content-Type", "application/json")
        assertEquals(403, run.statusCode())
        assertTrue(run.body().contains("syncs.run"))
        assertEquals(listOf("read"), json(http("GET", "/api/v1/scopes", null, "Authorization", "Bearer $limited").body())["granted"]!!.jsonArray.map { it.jsonPrimitive.content })
        // It cannot widen itself; the command line's own key can.
        assertEquals(403, http("PATCH", "/api/v1/token", """{"scopes":"all"}""", "Authorization", "Bearer $limited", "Content-Type", "application/json").statusCode())
        val key = LocalKey.read(data)!!.second
        assertEquals(200, http("PATCH", "/api/v1/token", """{"scopes":"all"}""", "Authorization", "Bearer $key", "Content-Type", "application/json").statusCode())
        assertEquals(Scopes.EVERYTHING, Api.scopes(env))
        // A token made before scopes existed may do everything.
        env.keyValues("api")["scopes"] = ""
        assertEquals(Scopes.EVERYTHING, Api.scopes(env))
    }

    @Test fun everyToolAndEveryCallHasItsScope() {
        val before = Features.v2
        try {
            for (v2 in listOf(false, true)) {
                Features.v2 = v2
                for (t in Mcp.toolNames) assertTrue("tool $t has no scope", t in Scopes.TOOLS)
                for (c in ApiDocs.CALLS.filter { it.method != "GET" }) {
                    val key = c.method + " " + c.path.replace(Regex("\\{\\w+}"), "{}")
                    assertTrue("call $key has no scope", key in Scopes.ROUTES)
                }
            }
        } finally { Features.v2 = before }
        assertEquals(Scopes.READ, Scopes.forRoute("GET", listOf("syncs")))
        assertEquals(Scopes.SYNCS_RUN, Scopes.forRoute("POST", listOf("syncs", "abc", "run")))
        assertEquals(Scopes.READ, Scopes.forRoute("POST", listOf("syncs", "spread")))
        assertEquals(Scopes.SYNCS_MANAGE, Scopes.forRoute("POST", listOf("syncs", "spread"), mapOf("apply" to "true")))
        assertEquals(Scopes.READ, Scopes.forRoute("GET", listOf("services", "a", "playlists", "b", "link")))
        assertEquals("the key of a playlist that can be followed", Scopes.FULL, Scopes.forRoute("GET", listOf("services", "a", "playlists", "b", "link"), mapOf("follow" to "1")))
        assertEquals(Scopes.FULL, Scopes.forRoute("POST", listOf("something", "new")))
        assertNotNull(Scopes.refusal(setOf(Scopes.READ, Scopes.SYNCS_RUN), "POST", listOf("something", "new")))
        assertNull(Scopes.refusal(Scopes.EVERYTHING, "POST", listOf("something", "new")))
    }

    // ------------------------------------------------------------------ Desktop

    /** A raw request with its own Host (HttpClient does not let one set it). */
    private fun raw(port: Int, method: String, path: String, host: String, vararg headers: String, body: String = ""): Pair<Int, String> {
        Socket("127.0.0.1", port).use { s ->
            val extra = headers.toList().chunked(2).joinToString("") { "${it[0]}: ${it[1]}\r\n" }
            s.getOutputStream().write("$method $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\nContent-Length: ${body.toByteArray().size}\r\n$extra\r\n$body".toByteArray())
            val text = s.getInputStream().readBytes().toString(Charsets.UTF_8)
            return text.substringAfter(' ').substringBefore(' ').toInt() to text
        }
    }

    @Test fun desktopAnswersItsPublicAddressForTheSignInOnly() {
        server.stop(0); LocalKey.reset()
        data = tmp.newFolder()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1:0")
        web = Web(env, Runner(env), Auth(env), null, "test", Html.Edition.DESKTOP)
        server = web.start(0, loopbackOnly = true)
        val port = server.address.port
        val apiToken = Api.newToken(env)
        val pages = listOf("/", "/tools/api", "/settings", "/log", "/syncs/new", "/connectors/spotify")
        // Without a public address nothing leads here from outside: any browser of this computer opens them.
        for (p in pages) assertEquals(p, 200, raw(port, "GET", p, "127.0.0.1:$port").first)
        assertNull(web.oauth.setPublicUrl("https://pc.tail1234.ts.net/"))
        val pub = "pc.tail1234.ts.net"
        // Pages: not at the public address, not through a tunnel that names 127.0.0.1.
        assertEquals(403, raw(port, "GET", "/", pub).first)
        assertEquals(403, raw(port, "GET", "/tools/api", "127.0.0.1:$port", "X-Forwarded-For", "203.0.113.9").first)
        // Nor through a proxy that names 127.0.0.1 and adds nothing (nginx with proxy_pass alone): only where Trackhop opened them.
        for (p in pages) assertEquals(p, 403, raw(port, "GET", p, "127.0.0.1:$port").first)
        assertEquals(403, raw(port, "POST", "/syncs/stop-all", "127.0.0.1:$port", "Origin", "http://127.0.0.1:$port").first)
        assertEquals(403, raw(port, "GET", "/", "127.0.0.1:$port", "Cookie", "${LocalOwner.COOKIE}=made-up").first)
        // Back from another site (a service's sign-in, a link) the browser leaves the cookie out (SameSite=Strict): the page leads on to the same address by itself, once.
        val asked = raw(port, "GET", "/syncs/new?url=a%26b", "127.0.0.1:$port", "Accept", "text/html", "Sec-Fetch-Site", "cross-site").second
        assertTrue(asked, "href=\"/syncs/new?url=a%26b\"" in asked && Regex("(?im)^Refresh: 0; url=/syncs/new\\?url=a%26b\r?$").containsMatchIn(asked))
        assertFalse("Refresh:" in raw(port, "GET", "/syncs/new?url=a%26b", "127.0.0.1:$port", "Accept", "text/html", "Sec-Fetch-Site", "same-origin").second)
        // What carries its own proof, or says nothing private, needs no window: a sign-in that comes back, the command line and its token, Trackhop started again.
        assertEquals(303, raw(port, "GET", "/callback?error=access_denied", "127.0.0.1:$port").first)
        assertEquals(200, raw(port, "GET", "/api/v1/status", "127.0.0.1:$port", "Authorization", "Bearer $apiToken").first)
        assertEquals(401, raw(port, "GET", "/api/v1/status", "127.0.0.1:$port").first)
        for (p in listOf("/health", "/manifest.webmanifest", "/style.css")) assertEquals(p, 200, raw(port, "GET", p, "127.0.0.1:$port").first)
        val meta = raw(port, "GET", "/.well-known/oauth-authorization-server", pub)
        assertEquals(200, meta.first)
        assertTrue(meta.second.contains("\"issuer\":\"https://$pub\""))
        // The consent asked at the public address waits for the window.
        val c = json(raw(port, "POST", "/oauth/register", pub, "Content-Type", "application/json", body = """{"client_name":"Muse","redirect_uris":["$redirect"]}""").second.substringAfter("\r\n\r\n")).s("client_id")!!
        val (verifier, challenge) = pkce()
        val path = "/oauth/authorize?" + form(mapOf("response_type" to "code", "client_id" to c, "redirect_uri" to redirect, "code_challenge" to challenge, "code_challenge_method" to "S256", "state" to "s", "resource" to "https://$pub/mcp"))
        val waiting = raw(port, "GET", path, pub)
        assertEquals(200, waiting.first)
        assertTrue(waiting.second.contains("Trackhop on your computer"))
        val req = Regex("/oauth/wait\\?req=([A-Za-z0-9_-]+)").find(waiting.second)!!.groupValues[1]
        // Allowing it from the public address is refused; Trackhop's own window does it.
        val pending = web.oauth.pending(req)!!
        assertTrue(waiting.second.contains(pending.shortCode))
        assertEquals(403, raw(port, "POST", "/oauth/authorize", pub, "Content-Type", "application/x-www-form-urlencoded", body = form(mapOf("req" to req, "csrf" to pending.csrf, "action" to "allow"))).first)
        val unlock = raw(port, "GET", LocalOwner.openUrl(""), "127.0.0.1:$port")
        val cookie = Regex("(?i)Set-Cookie: ([^;]+)").find(unlock.second)!!.groupValues[1]
        fun window(path: String) = raw(port, "GET", path, "127.0.0.1:$port", "Cookie", cookie).second
        for (p in pages) assertEquals(p, 200, raw(port, "GET", p, "127.0.0.1:$port", "Cookie", cookie).first)
        fun answer(vararg fields: Pair<String, String>) = raw(port, "POST", "/tools/api", "127.0.0.1:$port", "Cookie", cookie, "Origin", "http://127.0.0.1:$port", "Content-Type", "application/x-www-form-urlencoded",
            body = form(mapOf("action" to "oauth-window", "answer" to "allow", "preset" to "run", *fields))).also { assertEquals(303, it.first) }
        // The window names a request only once its code is typed, in any way; another request with the same name has another code.
        assertEquals(200, raw(port, "GET", path, pub).first)
        assertFalse(window("/tools/api").contains("<b>Muse</b>"))
        assertFalse(window("/tools/api?code=AAA-AAA").contains("<b>Muse</b>"))
        val shown = window("/tools/api?code=" + pending.shortCode.lowercase().replace("-", "+"))
        assertTrue(shown.contains("<b>Muse</b>"))
        assertEquals(1, Regex("name=\"code\" value=\"${pending.shortCode}\"").findAll(shown).count())
        // Without the code nothing is answered.
        answer("req" to req); answer("code" to ""); answer("code" to "AAA-AAA", "req" to req)
        assertNull(pending.answer)
        answer("code" to pending.shortCode)
        val back = raw(port, "GET", "/oauth/wait?req=$req", pub)
        assertEquals(302, back.first)
        val location = Regex("(?i)Location: (\\S+)").find(back.second)!!.groupValues[1]
        val t = json(raw(port, "POST", "/oauth/token", pub, "Content-Type", "application/x-www-form-urlencoded",
            body = form(mapOf("grant_type" to "authorization_code", "code" to param(location, "code")!!, "code_verifier" to verifier, "redirect_uri" to redirect))).second.substringAfter("\r\n\r\n"))
        assertEquals("read syncs.run", t.s("scope"))
        val listed = raw(port, "POST", "/mcp", pub, "Authorization", "Bearer ${t.s("access_token")}", "Content-Type", "application/json", body = call(1, "status"))
        assertEquals(200, listed.first)
    }

    // ------------------------------------------------------------------ several people

    @Test fun onASharedServerEachPersonAllowsTheirOwnAssistants() {
        server.stop(0); LocalKey.reset()
        val root = tmp.newFolder("shared")
        val settings = mapOf("SONGPORT_DATA" to root.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true", "SONGPORT_URL" to PUBLIC)
        val hub = MultiUser.serve(Config(settings), settings)
        try {
            val url = "http://127.0.0.1:${hub.server!!.address.port}"
            fun post(path: String, pairs: List<Pair<String, String>>, cookie: String? = null) = http("POST", path, pairs.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" },
                *(listOf("Content-Type", "application/x-www-form-urlencoded", "Origin", PUBLIC) + (cookie?.let { listOf("Cookie", it) } ?: emptyList())).toTypedArray(), url = url)
            fun signInAs(user: String, password: String) = post("/login", listOf("user" to user, "password" to password, "next" to "/")).headers().firstValue("Set-Cookie").get().substringBefore(';')
            val admin = signInAs("admin", "admin-secret")
            post("/users", listOf("action" to "add", "name" to "anna", "password" to "anna-password") + Permissions.DEFAULT.map { "perm" to it }, admin)
            val anna = signInAs("anna", "anna-password")
            assertTrue(post("/tools/api", listOf("action" to "token", "preset" to "all"), anna).body().contains("th_"))
            val clientId = register(url = url)
            val (verifier, challenge) = pkce()
            // Not signed in: the sign-in page first, then back here.
            val first = http("GET", authorizePath(clientId, challenge), url = url)
            assertEquals(303, first.statusCode())
            assertTrue(first.headers().firstValue("Location").get().startsWith("/login?next="))
            val page = http("GET", authorizePath(clientId, challenge), null, "Cookie", anna, url = url)
            assertEquals(page.body(), 200, page.statusCode())
            assertTrue(page.body().contains("as <b>anna</b>"))
            val answer = post("/oauth/authorize", listOf("req" to hidden(page.body(), "req"), "csrf" to hidden(page.body(), "csrf"), "preset" to "all", "action" to "allow"), anna)
            assertEquals(answer.body(), 302, answer.statusCode())
            val t = exchange(clientId, param(answer.headers().firstValue("Location").get(), "code")!!, verifier, url)
            // Anna's Trackhop answers her assistant: her syncs, not the admin's.
            val status = mcp("Bearer ${t.s("access_token")}", call(1, "list_syncs"), url)
            assertEquals(status.body(), 200, status.statusCode())
            assertFalse(json(status.body()).failed())
            val refreshed = token(mapOf("grant_type" to "refresh_token", "refresh_token" to t.s("refresh_token")!!), url)
            assertEquals(refreshed.body(), 200, refreshed.statusCode())
            assertTrue(File(root, "users/anna/kv/oauth.json").readText().contains("anna"))
            assertFalse(File(root, "kv/oauth.json").exists() && File(root, "kv/oauth.json").readText().contains("anna"))
        } finally {
            hub.stop()
            LocalKey.reset()
        }
    }

    companion object {
        const val PUBLIC = "https://trackhop.example"
    }
}
