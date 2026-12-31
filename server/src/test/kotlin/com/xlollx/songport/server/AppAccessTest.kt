package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.sync.ServerCode
import com.xlollx.songport.sync.ServerLocks
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Settings › Connect the app: the code, the access it gives and what that opens, the page, the API and the command line. */
class AppAccessTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var web: Web
    private lateinit var server: HttpServer
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        begin("http://127.0.0.1:8080")
    }

    private fun begin(url: String, password: String? = "sekret", edition: Html.Edition = Html.Edition.SERVER) {
        env = ServerEnv(data, Strings(emptyMap()), url)
        web = Web(env, Runner(env), Auth(env), password, "test", edition)
        server = web.start(0)
        LocalKey.write(data, server.address.port)
    }

    @After fun stop() { server.stop(0); LocalKey.reset() }

    private val base get() = "http://127.0.0.1:${server.address.port}"

    private fun call(method: String, path: String, auth: String?, body: String? = null, vararg headers: String): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("$base$path")).apply { auth?.let { header("Authorization", it) }; if (headers.isNotEmpty()) headers(*headers) }
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, token: String?, body: String? = null) = call(method, "/api/v1/$path", token?.let { "Bearer $it" }, body)
    private fun post(form: Map<String, String>, origin: String? = base) = call("POST", "/settings/app", basic, form.entries.joinToString("&") { it.key + "=" + URLEncoder.encode(it.value, "UTF-8") },
        "Content-Type", "application/x-www-form-urlencoded", *(origin?.let { arrayOf("Origin", it) } ?: emptyArray()))
    private fun page() = call("GET", "/settings/app", basic)
    private fun HttpResponse<String>.o() = Json.parseToJsonElement(body()).jsonObject
    private fun HttpResponse<String>.s(k: String) = o()[k]!!.jsonPrimitive.content

    /** An app connected through the API's call, as the phone does it. */
    private fun connect(name: String = "Pixel 8"): Pair<ServerCode, HttpResponse<String>> {
        val code = web.apps.newCode("http://192.168.1.10:8080").code
        return code to call("POST", "/api/v1/apps/link", "Link ${code.secret}", """{"name":"$name"}""")
    }

    // ------------------------------------------------------------------ the code

    private var now = 1_800_000_000_000L
    private fun access() = AppAccess(env) { now }

    @Test fun aCodeIsGoodOnceAndForFiveMinutes() {
        val a = access()
        val p = a.newCode("http://nas")
        assertTrue("random, at least 128 bits", p.code.secret.removePrefix("thc_").length * 6 >= 128)
        now += AppAccess.CODE_MS - 1
        assertTrue(a.redeem(p.code.secret, "A", "c") is AppAccess.Given.Access)
        val late = a.newCode("http://nas")
        now += AppAccess.CODE_MS
        assertNull(a.waiting())
        assertEquals(AppAccess.Given.No, a.redeem(late.code.secret, "A", "c"))
        assertEquals(1, a.list().size)
    }

    @Test fun aNewCodeEndsTheOneBefore() {
        val a = access()
        val first = a.newCode("http://nas"); val second = a.newCode("http://nas")
        assertNotEquals(first.code.secret, second.code.secret)
        assertEquals(AppAccess.Given.No, a.redeem(first.code.secret, "A", "c"))
        assertTrue(a.cancel()); assertFalse(a.cancel())
        assertEquals(AppAccess.Given.No, a.redeem(second.code.secret, "A", "c"))
    }

    @Test fun aCodeSentTwiceTakesTheAccessBack() {
        val a = access()
        val p = a.newCode("http://nas")
        val thief = a.redeem(p.code.secret, "A", "thief") as AppAccess.Given.Access
        assertNotNull(a.of("Bearer ${thief.token}"))
        assertEquals(AppAccess.Given.No, a.redeem(p.code.secret, "Pixel 8", "owner"))
        assertNull(a.of("Bearer ${thief.token}"))
        assertTrue(a.outcome() is AppAccess.Last.Twice)
        // Only while the code would have been good: later it is an unknown one, and the phone stays connected.
        val q = a.newCode("http://nas")
        val mine = a.redeem(q.code.secret, "Pixel 8", "owner") as AppAccess.Given.Access
        now += AppAccess.CODE_MS
        assertEquals(AppAccess.Given.No, a.redeem(q.code.secret, "A", "thief"))
        assertNotNull(a.of("Bearer ${mine.token}"))
    }

    @Test fun whoGuessesWaitsAndTheRightCodeDoesNot() {
        val a = access()
        val p = a.newCode("http://nas")
        repeat(LoginLimit.FREE) { assertEquals(AppAccess.Given.No, a.redeem("thc_wrong$it", "A", "10.0.0.7")) }
        assertTrue(a.redeem("thc_wrong", "A", "10.0.0.7") is AppAccess.Given.Wait)
        assertEquals("another address is not kept waiting", AppAccess.Given.No, a.redeem("thc_wrong", "A", "10.0.0.8"))
        assertTrue("behind one address for all, a guesser never keeps the owner out", a.redeem(p.code.secret, "Pixel 8", "10.0.0.7") is AppAccess.Given.Access)
    }

    @Test fun nothingThatOpensTheServerIsWrittenDown() {
        val (code, r) = connect()
        val token = r.s("token")
        data.walkTopDown().filter { it.isFile }.forEach { f -> val t = f.readText(Charsets.ISO_8859_1); assertFalse(f.name, t.contains(token) || t.contains(code.secret)) }
        assertFalse(env.keyValues("apps")["apps"].orEmpty().contains(token))
    }

    @Test fun aNameIsPlainShortTextAndTheListHasAnEnd() {
        val a = access()
        val p = a.newCode("http://nas")
        a.redeem(p.code.secret, "  Pix\u202Eel\n<b>8</b>  " + "x".repeat(500), "c")
        assertTrue(a.list().single().name.let { it.startsWith("Pixel<b>8</b>") || it.startsWith("Pixel <b>8</b>") })
        assertEquals(60, a.list().single().name.length)
        repeat(30) { now += 1000; a.redeem(a.newCode("http://nas").code.secret, "P$it", "c") }
        assertEquals(20, a.list().size)
        assertEquals("P29", a.list().first().name)
        assertNull("the one unused for longest went", a.find("P0"))
    }

    // ------------------------------------------------------------------ the access

    @Test fun thePhonesOwnCallsWorkWithoutTheApiTokenAndNothingElseDoes() = runBlocking {
        assertFalse(Api.enabled(env))
        val code = web.apps.newCode("http://192.168.1.10:8080").code
        // The app's own client against this server.
        val got = ServerCode.redeem(ServerCode(base, code.secret), "Pixel 8") as ServerCode.Answer.Linked
        assertEquals(ServerLocks.Check.Ok, ServerLocks(base, got.token, "Pixel 8", {}).check())
        for (ok in listOf("status", "services", "settings", "syncs")) assertEquals(ok, 200, api("GET", ok, got.token).statusCode())
        for (no in listOf("config", "log", "diagnostics", "oauth/grants", "apps", "scopes", "device-logs", "wanted", "stats", "files", "groups")) assertEquals(no, 403, api("GET", no, got.token).statusCode())
        for ((m, p) in listOf("POST" to "apps/code", "DELETE" to "apps", "DELETE" to "apps/${got.id}", "PATCH" to "token", "POST" to "config", "POST" to "reset", "POST" to "services/csv/signin", "DELETE" to "services/csv", "PUT" to "webhook", "POST" to "syncs/run-all", "PATCH" to "syncs/x"))
            assertEquals("$m $p", 403, api(m, p, got.token, "{}").statusCode())
        // Of the settings only the three it changes.
        assertEquals(403, api("PATCH", "settings", got.token, """{"wantedFolderPerSync":true,"isrcLookup":false}""").statusCode())
        assertEquals(200, api("PATCH", "settings", got.token, """{"wantedFolderPerSync":true}""").statusCode())
        assertTrue(env.store.data.settings.wantedFolderPerSync)
        // Neither the assistants' door nor the pages.
        assertEquals(401, call("POST", "/mcp", "Bearer ${got.token}", "{}").statusCode().let { if (it == 403) 401 else it })
        assertEquals(401, call("GET", "/settings", "Bearer ${got.token}").statusCode())
        // The phone lets go of it.
        assertTrue(ServerCode.giveBack(ServerLocks.Config(base, got.token)))
        assertNotEquals(200, api("GET", "status", got.token).statusCode())
        assertTrue(web.apps.list().isEmpty())
    }

    @Test fun everyCallOfTheAppIsKnownToTheApi() {
        val known = ApiDocs.CALLS.map { it.method + " " + it.path.replace(Regex("\\{\\w+}"), "{}") }.toSet()
        AppAccess.CALLS.forEach { assertTrue(it, it in known) }
    }

    @Test fun theCallSaysTheSameOfEveryCodeThatIsNotGood() {
        val (code, first) = connect()
        assertEquals(200, first.statusCode())
        val used = call("POST", "/api/v1/apps/link", "Link ${code.secret}", "{}")
        val never = call("POST", "/api/v1/apps/link", "Link thc_" + "z".repeat(32), "{}")
        assertEquals(410, used.statusCode()); assertEquals(410, never.statusCode())
        assertEquals(used.body(), never.body())
        assertEquals(401, call("POST", "/api/v1/apps/link", null, "{}").statusCode())
        assertEquals("the access went with the second use", 403, api("GET", "status", first.s("token")).statusCode())
        var last = never
        repeat(6) { last = call("POST", "/api/v1/apps/link", "Link thc_wrong$it", "{}") }
        assertEquals(429, last.statusCode())
        assertTrue(last.headers().firstValue("Retry-After").isPresent)
        // No other site's page can make the call from a browser.
        assertTrue(call("POST", "/api/v1/apps/link", "Link x", "{}", "Origin", "https://evil.example").headers().firstValue("Access-Control-Allow-Origin").isEmpty)
    }

    @Test fun turningTheApiOffDisconnectsTheApps() {
        Api.newToken(env)
        val token = connect().second.s("token")
        assertTrue(call("GET", "/tools/api", basic).body().contains("connected with a code"))
        call("POST", "/tools/api", basic, "action=revoke", "Content-Type", "application/x-www-form-urlencoded", "Origin", base)
        assertNull(web.apps.of("Bearer $token"))
    }

    // ------------------------------------------------------------------ the page

    @Test fun thePageShowsTheCodeThenWhoCame() {
        assertTrue(call("GET", "/settings", basic).body().contains("href=\"/settings/app\""))
        assertEquals(401, call("GET", "/settings/app", null).statusCode())
        assertEquals("another site cannot make one", 403, post(mapOf("action" to "code", "address" to "http://nas:8080"), "https://evil.example").statusCode())
        assertNull(web.apps.waiting())
        post(mapOf("action" to "code", "address" to "http://192.168.1.10:8080/"))
        val shown = page().body()
        val code = web.apps.waiting()!!.code
        assertEquals("http://192.168.1.10:8080", code.address)
        assertTrue(shown.contains(Html.h(code.link())) && shown.contains("<svg xmlns") && shown.contains("not encrypted"))
        assertEquals("no-store", page().headers().firstValue("Cache-Control").get())
        call("POST", "/api/v1/apps/link", "Link ${code.secret}", """{"name":"<i>Pixel</i> 8"}""")
        val after = page().body()
        assertFalse(after.contains(code.secret))
        assertTrue(after.contains("&lt;i&gt;Pixel&lt;/i&gt; 8 is connected") && !after.contains("<i>Pixel"))
        call("POST", "/api/v1/apps/link", "Link ${code.secret}", "{}")
        assertTrue(page().body().contains("used twice"))
        connect()
        post(mapOf("action" to "disconnect", "app" to web.apps.list().single().id))
        assertTrue(web.apps.list().isEmpty())
    }

    @Test fun anAddressThePhoneCannotUseIsRefusedInWords() {
        for ((typed, said) in listOf("" to "not a server", "http://trackhop.example.org" to "only for a home network", "http://localhost:8080" to "itself")) {
            val to = post(mapOf("action" to "code", "address" to typed)).headers().firstValue("Location").get()
            assertTrue(to, java.net.URLDecoder.decode(to, "UTF-8").contains(said))
        }
        assertNull(web.apps.waiting())
    }

    /** The form's address for a request with [headers] (java.net.http does not send a Host of ours, a plain socket does). */
    private fun proposed(vararg headers: String): String = java.net.Socket("127.0.0.1", server.address.port).use { s ->
        s.getOutputStream().write(("GET /settings/app HTTP/1.1\r\nAuthorization: $basic\r\nConnection: close\r\n" + headers.joinToString("") { "$it\r\n" } + "\r\n").toByteArray())
        Regex("""name="address" value="([^"]*)"""").find(String(s.getInputStream().readAllBytes()))!!.groupValues[1]
    }

    @Test fun theAddressIsTheOneTheBrowserHasOpen() {
        assertEquals("localhost is no address for a phone", "", proposed("Host: localhost:8080"))
        assertEquals("http://192.168.1.10:8080", proposed("Host: 192.168.1.10:8080"))
        assertEquals("https://trackhop.example.org", proposed("Host: trackhop.example.org", "X-Forwarded-Proto: https"))
        server.stop(0)
        begin("https://host.example.org/trackhop")
        assertEquals("SONGPORT_URL, its path too", "https://host.example.org/trackhop", proposed("Host: 192.168.1.10:8080"))
        post(mapOf("action" to "code", "address" to "https://host.example.org/trackhop"))
        val code = web.apps.waiting()!!.code
        assertEquals(200, call("POST", "/trackhop/api/v1/apps/link", "Link ${code.secret}", "{}").statusCode())
    }

    @Test fun aServerWithoutAPasswordSaysSo() {
        assertFalse(page().body().contains("SONGPORT_PASSWORD"))
        server.stop(0); begin("http://127.0.0.1:8080", password = null)
        assertTrue(page().body().contains("Set SONGPORT_PASSWORD first"))
    }

    @Test fun desktopHasNoSuchPage() {
        server.stop(0); begin("http://127.0.0.1:8080", edition = Html.Edition.DESKTOP)
        assertEquals(404, page().statusCode())
        assertFalse(call("GET", "/settings", basic).body().contains("/settings/app"))
        val r = cli("apps", "connect", "http://192.168.1.10:8080")
        assertTrue(r.second, r.first != 0 && r.second.contains("its own computer only"))
    }

    // ------------------------------------------------------------------ API and command line

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val p = PrintStream(out, true, "UTF-8")
        val code = Cli.run(args.toList(), emptyMap(), p, p) { data }
        return code to out.toString("UTF-8")
    }

    @Test fun theApiMakesTheCodeListsAndDisconnects() {
        val all = Api.newToken(env)
        assertEquals("only localhost is known here", 400, api("POST", "apps/code", all).statusCode())
        assertEquals(400, api("POST", "apps/code", all, """{"address":"http://trackhop.example.org"}""").statusCode())
        val made = api("POST", "apps/code", all, """{"address":"192.168.1.10:8080"}""")
        assertEquals("http://192.168.1.10:8080" to "false", made.s("address") to made.s("encrypted"))
        val code = ServerCode.parse(made.s("link"))!!
        assertFalse("the list says that a code waits, never which", api("GET", "apps", all).body().contains(code.secret))
        call("POST", "/api/v1/apps/link", "Link ${code.secret}", """{"name":"Pixel 8"}""")
        val list = api("GET", "apps", all).o()
        assertEquals(JsonNull, list["codeUntil"])
        assertEquals("Pixel 8", list["apps"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        assertFalse(list.toString().contains("token"))
        // A token that may only read sees the list and changes nothing.
        val reads = Api.newToken(env, setOf(Scopes.READ, Scopes.SETTINGS))
        assertEquals(200, api("GET", "apps", reads).statusCode())
        for ((m, p) in listOf("POST" to "apps/code", "DELETE" to "apps/code", "DELETE" to "apps", "DELETE" to "apps/Pixel%208")) assertEquals("$m $p", 403, api(m, p, reads, "{}").statusCode())
        val again = Api.newToken(env)
        assertEquals(404, api("DELETE", "apps/nobody", again).statusCode())
        assertEquals("Pixel 8", api("DELETE", "apps/Pixel%208", again).s("name"))
        assertEquals("0", api("DELETE", "apps", again).s("disconnected"))
    }

    @Test fun theCommandLineDoesTheSame() {
        assertTrue(cli("apps").second.contains("No app connected"))
        assertTrue(cli("apps", "connect").first != 0)
        val (ok, shown) = cli("apps", "connect", "http://192.168.1.10:8080")
        assertEquals(shown, 0, ok)
        val code = web.apps.waiting()!!.code
        assertTrue(shown, shown.contains(code.link()) && shown.contains("▀") && shown.contains("no encryption"))
        assertTrue(cli("apps", "cancel").second.contains("no longer works"))
        connect()
        assertTrue(cli("apps").second.contains("Pixel 8"))
        assertTrue(cli("apps", "disconnect", "Pixel", "8").second.contains("Pixel 8 is disconnected"))
        assertEquals(2, cli("apps", "nonsense").first)
    }

    // ------------------------------------------------------------------ several people

    @Test fun onASharedServerTheCodeOpensItsOwnPersonsTrackhop() {
        val dir = tmp.newFolder("shared")
        val vars = mapOf("SONGPORT_DATA" to dir.path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true")
        val hub = MultiUser.serve(Config(vars), vars)
        try {
            val at = "http://127.0.0.1:${hub.server!!.address.port}"
            fun send(method: String, path: String, auth: String? = null, body: String = "", cookie: String? = null, json: Boolean = false) = client.send(
                HttpRequest.newBuilder(URI(at + path)).header("Content-Type", if (json) "application/json" else "application/x-www-form-urlencoded").header("Origin", at)
                    .apply { auth?.let { header("Authorization", it) }; cookie?.let { header("Cookie", it) } }.method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
            fun signIn(user: String, password: String) = send("POST", "/login", body = "user=$user&password=$password&next=/").headers().firstValue("Set-Cookie").get().substringBefore(';')
            val admin = signIn("admin", "admin-secret")
            val made = send("POST", "/users", body = "action=add&name=ana&how=invite&perm=" + Permissions.API, cookie = admin).body()
            val invite = Regex("""/invite/[\w-]+""").find(made)?.value ?: error(made)
            send("POST", invite, body = "password=ana-password-1&repeat=ana-password-1")
            val ana = signIn("ana", "ana-password-1")
            fun codeOf(cookie: String): ServerCode {
                send("POST", "/settings/app", body = "action=code&address=" + URLEncoder.encode("http://192.168.1.10:8080", "UTF-8"), cookie = cookie)
                val shown = send("GET", "/settings/app", cookie = cookie).body()
                return ServerCode.parse(Regex("""value="(https://trackhop\.org/connect[^"]*)"""").find(shown)!!.groupValues[1].replace("&amp;", "&"))!!
            }
            val anas = codeOf(ana); val admins = codeOf(admin)
            fun link(c: ServerCode, name: String) = send("POST", "/api/v1/apps/link", "Link ${c.secret}", """{"name":"$name"}""", json = true)
            val a = link(anas, "Phone of ana"); val b = link(admins, "Phone of admin")
            assertEquals(200, a.statusCode()); assertEquals(200, b.statusCode())
            assertEquals(200, send("GET", "/api/v1/syncs", "Bearer ${a.s("token")}").statusCode())
            // Each one's page lists that person's phone alone.
            send("GET", "/settings/app", cookie = ana).body().let { assertTrue(it.contains("Phone of ana") && !it.contains("Phone of admin")) }
            send("GET", "/settings/app", cookie = admin).body().let { assertTrue(it.contains("Phone of admin") && !it.contains("Phone of ana")) }
            // A code used twice ends that person's access and nobody else's.
            assertEquals(410, link(anas, "x").statusCode())
            assertNotEquals(200, send("GET", "/api/v1/syncs", "Bearer ${a.s("token")}").statusCode())
            assertEquals(200, send("GET", "/api/v1/syncs", "Bearer ${b.s("token")}").statusCode())
        } finally { hub.stop() }
    }
}
