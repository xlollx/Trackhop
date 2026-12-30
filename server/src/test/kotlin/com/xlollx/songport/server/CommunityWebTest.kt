package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.community.Community
import com.xlollx.songport.community.CommunityServer
import com.xlollx.songport.community.ReportText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** The database's REST door on this computer, with the shapes CommunityDatabaseTest records from the real schema. */
internal class FakeCommunity : AutoCloseable {
    class Call(val function: String, val body: JsonObject, val headers: Map<String, List<String>>)

    val calls = CopyOnWriteArrayList<Call>()
    /** What the next answers are, by function; null: as the schema would. */
    val answers = HashMap<String, Pair<Int, String>>()
    @Volatile var open = true
    private val kept = HashMap<String, String>()
    private var n = 0
    private val shas = HashMap<String, String>()
    /** Does what is asked, and answers nothing that can be read. */
    @Volatile var lost = false
    /** As the schema: with an empty code the key alone says which. */
    private fun named(o: JsonObject) = s(o, "code").ifEmpty { kept.entries.firstOrNull { it.value == ReportText.sha256(s(o, "delete_key")) }?.key.orEmpty() }
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val name = ex.requestURI.path.substringAfterLast('/')
            val sent = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val (code, body) = if (name == "status.json") 200 to """{"v":1,"report":$open,"at":"${Instant.now()}"}""" else {
                val o = Json.parseToJsonElement(sent).jsonObject
                calls += Call(name, o, ex.requestHeaders.toMap())
                if (lost) 200 to answer(name, o).take(3) else answers[name] ?: (200 to answer(name, o))
            }
            val bytes = body.toByteArray()
            ex.responseHeaders.set("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }

    private fun s(o: JsonObject, k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()

    @Synchronized private fun answer(name: String, o: JsonObject): String = when (name) {
        "community_report_submit" -> {
            val code = "K7QM2XF" + "DEFGH"[n++]
            kept[code] = s(o, "delete_hash")
            shas[code] = ReportText.sha256(s(o, "report"))
            """{"ok":true,"code":"$code","expires":"${java.time.LocalDate.now().plusDays(29)}","sha256":"${shas[code]}"}"""
        }
        "community_report_delete" -> """{"deleted":${if (kept[named(o)] == ReportText.sha256(s(o, "delete_key"))) kept.remove(named(o)) != null else false}}"""
        else -> if (kept[named(o)] == ReportText.sha256(s(o, "delete_key"))) """{"found":true,"state":"received"${if (s(o, "code").isEmpty()) ""","code":"${named(o)}","sha256":"${shas[named(o)]}","expires":"${java.time.LocalDate.now().plusDays(29)}"""" else ""}}""" else """{"found":false}"""
    }

    /** Points Trackhop here, as only a test can: by reflection. */
    init {
        val base = "http://127.0.0.1:${http.address.port}"
        point(target(base, "sb_publishable_test", "$base/status.json", true))
    }

    private fun target(vararg of: Any) = CommunityServer.Target::class.java.declaredConstructors.first { it.parameterCount == 4 }.apply { isAccessible = true }.newInstance(*of)

    /** As a build without a project, until [close]. */
    fun none() = point(target("https://PROJECT-REFERENCE.supabase.co", "sb_publishable_PLACEHOLDER", "", false))

    private fun point(t: Any?) = CommunityServer::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, t)

    override fun close() { point(null); http.stop(0) }
}

/** "Report a problem" on Desktop and Docker: the page, the API and the command line, to a database on this computer. */
class CommunityWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var db: FakeCommunity
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val page = "/settings/plugins/community"

    @Before fun start() {
        showPlugins(true)
        noPluginList()
        db = FakeCommunity()
        installServerConnectors()
        Log.reset()
        env = ServerEnv(tmp.newFolder("data"), Strings.english, "https://songport.example.org")
        Log.add("engine", "Road <b>Trip</b>: the service answered 401 & closed")
        Log.add("secretarea", "a line of an area nobody listed")
        server = Web(env, Runner(env), Auth(env), "sekret", "2.4.7").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() {
        server.stop(0)
        db.close()
        ServerCommunity.clear()
        ServerPlugins.storeRules = false
        ServerPlugins.testCatalog = null
        CliCommunity.terminal = { null }
        showPlugins(null)
        com.xlollx.songport.providers.Providers.configure(emptyMap(), emptyMap(), emptyList())
    }

    private fun get(path: String): HttpResponse<String> =
        client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, vararg form: Pair<String, String>): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun HttpResponse<String>.to(): String = headers().firstValue("Location").orElse("")

    private fun api(method: String, path: String, body: String? = null, with: String = token): Pair<Int, JsonObject> {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $with").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return res.statusCode() to Json.parseToJsonElement(res.body()).jsonObject
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.contentOrNull

    private fun add() {
        val consent = post("/settings/plugins", "action" to "find", "address" to Community.ID).to()
        assertEquals(303, post("/settings/plugins", "action" to "allow", "token" to consent.substringAfter("consent="), "cap" to "report").statusCode())
        assertTrue(ServerCommunity.of(env).active)
    }

    private fun unescape(s: String) = s.replace(Regex("</?mark[^>]*>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
    /** The text the page shows, as a person reads it. */
    private fun shown(html: String) = unescape(html.substringAfter("<pre id=\"text\">").substringBefore("</pre>"))
    private fun held(html: String) = Regex("name=\"token\" value=\"([0-9a-f]+)\"").find(html)!!.groupValues[1]
    private fun text(name: String, vararg args: Any) = env.text("community_$name", *args)
    private fun has(html: String, words: String) = assertTrue("$words\nnot in\n$html", unescape(html).contains(words))

    @Test fun thePathOfAReportOnThePage() {
        // The card on the plugins page, and the consent: nothing is asked of the database, nothing is sent.
        val plugins = get("/settings/plugins").body()
        has(plugins, "Trackhop Community")
        has(plugins, text("desc"))
        assertFalse("no button before it is added", get("/log").body().contains(page))
        assertEquals(200, get("$page/what").statusCode())
        assertTrue("the page itself is not there yet", get(page).to().endsWith("/settings/plugins"))
        val consent = post("/settings/plugins", "action" to "find", "address" to Community.ID).to()
        val sheet = get(consent.removePrefix(base)).body()
        for (n in listOf("sheet_title", "can_1", "can_2", "cannot_1", "cannot_2", "cannot_3", "sheet_where")) has(sheet, text(n))
        add()
        assertTrue(get("/log").body().contains("href=\"$page\""))

        val html = get(page).body()
        val read = shown(html)
        assertTrue(read, read.startsWith("Trackhop server 2.4.7 · docker\n"))
        assertTrue(read, read.contains("Road <b>Trip</b>: the service answered 401 & closed"))
        assertFalse("shown as text, never as a page", html.contains("<b>Trip</b>"))
        assertFalse(read.contains("nobody listed"))
        has(html, text("warning"))
        assertTrue("nothing left yet", db.calls.isEmpty())

        val to = post(page, "action" to "send", "token" to held(html), "note" to "It stops\r\nat 9", "report" to "another text", "text" to "another text").to()
        val sent = db.calls.single()
        assertEquals("community_report_submit", sent.function)
        assertEquals("what was read is what is sent", read, sent.body.s("report"))
        assertEquals("Note: It stops\nat 9", sent.body.s("note"))
        assertTrue("the label is seen before it leaves", html.contains("Note: "))
        assertEquals("docker", sent.body.s("build"))
        assertEquals(setOf("report", "delete_hash", "app", "build", "note"), sent.body.keys)

        val done = get(to).body()
        for (w in listOf(text("sent_title"), "K7QM-2XFD", text("identical"), text("delete_mine"))) has(done, w)
        has(get("$page/what").body(), "K7QM-2XFD")

        db.answers["community_report_status"] = 200 to """{"found":true,"state":"need_info","question":1,"answered_on":"2026-12-22","text":"<a href='https://evil.example'>tap</a>"}"""
        // Opening a page asks nobody anything: any site can make a browser open one (F-11).
        val unread = get("$page/sent?code=K7QM2XFD").body()
        assertEquals(1, db.calls.size)
        has(unread, text("answer_check"))
        assertFalse(unread.contains(text("state_need_info")))
        val answer = post("$page/sent", "action" to "check", "code" to "K7QM2XFD").body()
        assertEquals("community_report_status", db.calls.last().function)
        has(get("$page/sent?code=K7QM2XFD").body(), text("state_need_info"))
        assertEquals("kept", 2, db.calls.size)
        for (w in listOf(text("answer_title"), text("answer_safety"), text("state_need_info"), text("question_1"), text("answer_reply"))) has(answer, w)
        assertFalse(answer.contains("evil.example"))
        // Answering is a new report that names the old one; nothing else goes with it.
        assertTrue(shown(get("$page?about=K7QM2XFD").body()).contains("About report: K7QM-2XFD"))

        val gone = post("$page/sent", "code" to "K7QM2XFD").to()
        assertTrue(gone, gone.endsWith("$page/what?done=deleted"))
        has(get(gone).body(), text("deleted"))
        assertTrue(ServerCommunity.of(env).sent().isEmpty())
    }

    @Test fun aTokenSendsItsOwnTextOnce() {
        add()
        val held = held(get(page).body())
        post(page, "action" to "send", "token" to held)
        assertEquals(1, db.calls.size)
        val again = post(page, "action" to "send", "token" to held, "note" to "kept")
        has(again.body(), text("text_expired"))
        has(again.body(), "kept")
        assertEquals("nothing more was sent", 1, db.calls.size)
        // The choices make another text, shown before it can go.
        val open = post(page, "note" to "kept")
        assertFalse(shown(open.body()).contains("Log:"))
        has(open.body(), "kept")
        assertEquals(1, db.calls.size)
    }

    @Test fun noLinkFillsInThePageOrChangesWhatItShows() {
        add()
        val html = get("$page?note=evil-words&hide=0&log=0&text=evil-words&about=evilword&job=evil-words&token=evil-words").body()
        assertFalse(html.contains("evil"))
        assertTrue(html.contains("name=\"hide\" value=\"1\" checked") && html.contains("name=\"log\" value=\"1\" checked"))
        assertTrue(get("$page?action=send&token=${held(html)}").body().contains("id=\"text\""))
        assertTrue(db.calls.isEmpty())
        // From another site's page: refused before anything is read.
        val cross = client.send(HttpRequest.newBuilder(URI("$base$page")).header("Authorization", basic).header("Origin", "https://evil.example").header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("action=send&token=${held(html)}")).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(403, cross.statusCode())
        assertTrue(db.calls.isEmpty())
    }

    /** What these pages say of a report is never what a link says (F-1). */
    @Test fun noLinkPutsWordsOnThesePages() {
        add()
        post(page, "action" to "send", "token" to held(get(page).body()))
        val calls = db.calls.size
        for (p in listOf("$page/what", "$page/sent", "$page/remove", page)) for (k in listOf("ok", "err", "done", "left", "n")) {
            val html = get("$p?code=K7QM2XFD&new=1&$k=evil-words&fix=google-test-users&project=123").body()
            assertFalse("$p $k", html.contains("evil-words") || html.contains("console.cloud.google"))
        }
        // One of its own words says what this server knows, not what a link claims: a number is counted here.
        has(get("$page/what?done=partial&left=99").body(), text("remove_partial", 1))
        assertFalse(unescape(get("$page/what?done=partial&left=99").body()).contains(text("remove_partial", 99)))
        assertEquals(calls, db.calls.size)
        // The page of all the plugins, where its card is: what happened is said once it did, by a number no link knows (N-3).
        for (k in listOf("ok", "err", "done", "said", "consent", "address")) {
            val html = get("/settings/plugins?$k=evil-words&fix=google-test-users&project=123").body()
            assertFalse("plugins $k", html.contains("evil-words") || html.contains("console.cloud.google"))
        }
        val refused = post("/settings/plugins", "action" to "find", "address" to "nothing-like-that").to()
        assertFalse(refused, refused.contains("err=") || refused.contains("Not"))
        has(get(refused).body(), "Not a plugin address")
        assertFalse(get("/settings/plugins").body().contains("Not a plugin address"))
    }

    @Test fun everyOutcomeHasItsWords() {
        add()
        fun send() = post(page, "action" to "send", "token" to held(get(page).body())).body()
        db.answers["community_report_submit"] = 200 to """{"ok":false,"why":"busy"}"""
        send().let { has(it, text("busy")); assertTrue("the text is still there", it.contains("id=\"text\"")) }
        db.answers["community_report_submit"] = 200 to """{"ok":false,"why":"invalid"}"""
        send().let { has(it, text("refused")); has(it, env.text("report_issue")) }
        db.answers["community_report_submit"] = 200 to """{"ok":false,"why":"closed"}"""
        has(send(), text("unavailable_desc"))
        assertTrue(ServerCommunity.of(env).sent().isEmpty())
        // A folder that takes no file: nothing leaves without its key kept.
        val calls = db.calls.size
        val list = File(env.dataDir, "plugins/${Community.ID}/reports.json").apply { delete(); mkdirs(); File(this, "x").writeText("x") }
        send().let { has(it, text("not_kept")); assertTrue(it.contains("id=\"text\"")) }
        assertEquals(calls, db.calls.size)
        list.deleteRecursively()
    }

    /** Five a day from this server, however they are sent; and it is said before anybody writes. */
    @Test fun fiveADayWhicheverWayTheyAreSent() {
        add()
        fun byPage() = post(page, "action" to "send", "token" to held(get(page).body())).to()
        fun byApi() = api("POST", "community/draft", "{}").second.let { d -> api("POST", "community/send", """{"token": "${d.s("token")}", "sha256": "${d.s("sha256")}"}""").first }
        byPage(); byPage()
        assertEquals(201, byApi()); assertEquals(201, byApi())
        // Two texts were made before the fifth: the second of them cannot go.
        val waiting = held(get(page).body())
        val draft = api("POST", "community/draft", "{}").second
        CliCommunity.terminal = { { q -> if ("yes" in q) "yes" else "" } }
        assertEquals(0, cli("community", "report").first)
        assertEquals(5, db.calls.size)
        assertEquals(1, api("DELETE", "community/K7QM-2XFD").let { if (it.first == 200) 1 else 0 })
        val left = db.calls.size
        for (html in listOf(get(page).body(), post(page, "action" to "send", "token" to waiting, "note" to "mine").body())) {
            for (w in listOf(text("unavailable"), text("day_full"), env.text("report_issue"), env.text("diag_export"))) has(html, w)
            assertFalse(html.contains("id=\"text\""))
        }
        assertEquals(429, api("POST", "community/draft", "{}").first)
        assertEquals(429, api("POST", "community/send", """{"token": "${draft.s("token")}", "sha256": "${draft.s("sha256")}"}""").first)
        val cli = cli("community", "report")
        assertTrue(cli.toString(), cli.first != 0 && cli.third.contains(text("day_full").removeSuffix(":")))
        assertEquals("nothing more left", left, db.calls.size)
        // What was sent is still read and deleted.
        assertEquals(200, api("GET", "community/K7QM-2XFE").first)
        assertEquals(200, api("DELETE", "community/K7QM-2XFE").first)
    }

    /** F-16: the report arrived, its answer did not. */
    @Test fun oneWhoseAnswerWasLostIsFoundOrWithdrawnFromThePage() {
        add()
        fun lose(): String { db.lost = true; return post(page, "action" to "send", "token" to held(get(page).body())).to().also { db.lost = false } }
        val to = lose()
        val html = get(to).body()
        for (w in listOf(text("pending"), text("unknown_outcome"), text("look"), text("delete_mine"))) has(html, w)
        assertEquals("opening it asks nobody", 1, db.calls.size)
        val local = ServerCommunity.of(env).sent().single().code
        has(get("$page/what").body(), text("pending"))
        // It is not a report another one can be about.
        assertFalse(shown(get("$page?about=$local").body()).contains("About report"))
        assertEquals(404, api("POST", "community/draft", """{"about": "$local"}""").first)
        fun look() = post("$page/sent", "action" to "check", "code" to local).body()
        db.answers["community_report_status"] = 200 to """{"found":false}"""
        has(look(), text("not_there_yet"))
        db.answers["community_report_status"] = 503 to "{}"
        has(look(), text("not_looked"))
        db.answers.clear()
        look().let { has(it, "K7QM-2XFD"); has(it, text("state_received")) }
        assertEquals("K7QM2XFD", ServerCommunity.of(env).sent().single().code)
        lose()
        val second = ServerCommunity.of(env).sent().first().code
        db.answers["community_report_delete"] = 200 to """{"deleted":false}"""
        db.answers["community_report_status"] = 200 to """{"found":false}"""
        post("$page/sent", "code" to second).to().let { assertTrue(it, it.endsWith("done=not_yet")); has(get(it).body(), text("not_there_yet")) }
        db.answers.clear()
        assertTrue(post("$page/sent", "code" to second).to().endsWith("done=deleted"))
        assertEquals(1, ServerCommunity.of(env).sent().size)
    }

    @Test fun oneWhoseAnswerWasLostIsFoundOrWithdrawnFromAScript() {
        add()
        fun lose(): String {
            val d = api("POST", "community/draft", "{}").second
            db.lost = true
            val (code, answer) = api("POST", "community/send", """{"token": "${d.s("token")}", "sha256": "${d.s("sha256")}"}""")
            db.lost = false
            assertEquals(502, code)
            val name = api("GET", "community").second["sent"]!!.jsonArray.map { it.jsonObject }.first { it.s("pending") == "true" }.s("code")!!
            assertTrue(answer.toString(), unescape(answer.toString()).let { it.contains(text("unknown_outcome")) && it.contains(name) })
            return name
        }
        val name = lose()
        assertTrue(cli("community").second.contains(text("pending")))
        db.answers["community_report_status"] = 200 to """{"found":false}"""
        api("GET", "community/$name").second.let { assertTrue(it.toString(), it.s("pending") == "true" && it.s("message") == text("not_there_yet")) }
        assertTrue(cli("community", "show", name).second.contains(text("not_there_yet")))
        db.answers["community_report_delete"] = 200 to """{"deleted":false}"""
        assertEquals(409, api("DELETE", "community/$name").first)
        db.answers.clear()
        api("GET", "community/$name").second.let { assertTrue(it.toString(), it.s("code") == "K7QM-2XFD" && it.s("pending") == "false" && it.s("identical") == "true") }
        assertEquals(404, api("GET", "community/$name").first)
        assertTrue(cli("community", "delete", lose()).second.contains(text("deleted")))
        assertEquals(1, ServerCommunity.of(env).sent().size)
    }

    @Test fun eachDesktopPackageSaysWhichItIs() {
        assertEquals(listOf("flatpak", "snap", "desktop"), listOf(mapOf("FLATPAK_ID" to "x"), mapOf("SNAP_NAME" to "x"), emptyMap()).map(ServerCommunity::desktopBuild))
        assertTrue(ReportText.BUILDS.containsAll(listOf("flatpak", "snap", "desktop", "msstore", "docker")))
    }

    @Test fun closedItLeavesTodaysTwoButtons() {
        db.open = false
        add()
        val html = get(page).body()
        for (w in listOf(text("unavailable"), text("unavailable_desc"), env.text("report_issue"), env.text("diag_export"))) has(html, w)
        assertFalse(html.contains("id=\"text\""))
        assertEquals(503, api("POST", "community/draft", "{}").first)
        assertTrue(db.calls.isEmpty())
    }

    @Test fun theApiSendsOnlyTheTextThatWasRead() {
        assertEquals(409, api("POST", "community/draft", "{}").first)
        add()
        val draft = api("POST", "community/draft", """{"log": false}""").second
        assertFalse(draft.s("text")!!.contains("Log:"))
        assertEquals(ReportText.sha256(draft.s("text")!!), draft.s("sha256"))
        assertEquals(409, api("POST", "community/send", """{"token": "${draft.s("token")}"}""").first)
        assertEquals("used up", 404, api("POST", "community/send", """{"token": "${draft.s("token")}", "sha256": "${draft.s("sha256")}"}""").first)
        assertTrue(db.calls.isEmpty())
        val next = api("POST", "community/draft", "{}").second
        val (made, sent) = api("POST", "community/send", """{"token": "${next.s("token")}", "sha256": "${next.s("sha256")}"}""")
        assertEquals(201, made)
        assertEquals("K7QM-2XFD", sent.s("code"))
        assertEquals(next.s("text"), db.calls.single().body.s("report"))
        assertEquals(1, api("GET", "community").second["sent"]!!.jsonArray.size)
        // Reading an answer asks the database: not for a key that may only read.
        assertTrue(Scopes.refusal(Scopes.EVERYTHING - Scopes.SETTINGS, "GET", listOf("community", "K7QM2XFD")) != null && Scopes.refusal(setOf(Scopes.READ), "GET", listOf("community")) == null)
        assertEquals("received", api("GET", "community/k7qm-2xfd").second["answer"]!!.jsonObject.s("state"))
        // Its key stays on this computer.
        val all = api("GET", "community").second.toString() + api("GET", "community/K7QM2XFD").second + get("$page/what").body() + get("$page/sent?code=K7QM2XFD").body() + Log.recent().joinToString("\n")
        assertFalse(all.contains(db.calls.last().body.s("delete_key")!!))
        assertFalse("nor its code in the log", Log.recent().any { it.contains("K7QM") })
        assertEquals(200, api("DELETE", "community/K7QM-2XFD").first)
        assertEquals(404, api("DELETE", "community/K7QM-2XFD").first)
    }

    @Test fun assistantsCannotReportNorDelete() {
        for ((m, p) in listOf("POST" to listOf("community", "draft"), "POST" to listOf("community", "send"), "DELETE" to listOf("community", "K7QM2XFD")))
            assertTrue("$m $p", Scopes.refusal(Scopes.EVERYTHING - Scopes.SETTINGS, m, p) != null && Scopes.forRoute(m, p) == Scopes.FULL)
        val sources = File("src/main/kotlin/com/xlollx/songport/server").listFiles { f -> f.name.startsWith("Mcp") }!!
        assertTrue(sources.size >= 4)
        for (f in sources) assertFalse(f.name, f.readText().contains("community", ignoreCase = true))
    }

    private fun cli(vararg args: String): Triple<Int, String, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(listOf("--url", base, "--token", token) + args, emptyMap(), PrintStream(out), PrintStream(err)) { tmp.root }
        return Triple(code, out.toString(), err.toString())
    }

    @Test fun theCommandLineAsksOnATerminal() {
        CliCommunity.terminal = { null }
        assertTrue(cli("community").second.contains("plugins add ${Community.ID}"))
        add()
        assertEquals("a script cannot approve", 2, cli("community", "report").first)
        assertEquals(2, cli("--json", "community", "report").first)
        assertTrue(db.calls.isEmpty())

        val asked = ArrayList<String>()
        var words = ArrayDeque(listOf("", "y"))
        CliCommunity.terminal = { { q -> asked += q; words.removeFirst() } }
        val no = cli("community", "report")
        assertEquals(1, no.first)
        assertTrue(no.second, no.second.contains("Nothing was sent."))
        assertTrue(db.calls.isEmpty())

        words = ArrayDeque(listOf("Every morning", "yes"))
        val (code, out, err) = cli("community", "report", "--no-log")
        assertEquals(err, 0, code)
        val sent = db.calls.single().body
        assertEquals("Note: Every morning", sent.s("note"))
        assertTrue("seen as it leaves, before the yes", out.contains("\nNote: Every morning\n"))
        assertEquals("printed whole", sent.s("report"), out.substringAfter("all of it ---\n").substringBefore("\n--- end"))
        assertFalse(sent.s("report")!!.contains("Log:"))
        assertTrue(out, out.contains("K7QM-2XFD"))
        assertTrue(cli("community", "show", "K7QM-2XFD").second.contains(text("state_received")))
        assertTrue(cli("community", "delete", "K7QM-2XFD").second.contains(text("deleted")))
    }

    @Test fun removingAsksWhatToDoWithTheReports() {
        add()
        post(page, "action" to "send", "token" to held(get(page).body()))
        assertTrue(post("/settings/plugins", "action" to "remove", "id" to Community.ID).to().endsWith("$page/remove"))
        assertEquals(409, api("DELETE", "plugins/${Community.ID}").first)
        has(get("$page/remove").body(), text("remove_sent", 1))
        // One that cannot be deleted now keeps the plugin, and says so.
        db.answers["community_report_delete"] = 500 to "{}"
        has(get(post("$page/remove", "reports" to "1").to()).body(), text("remove_partial", 1))
        assertTrue(ServerCommunity.of(env).active)
        db.answers.clear()
        post("$page/remove", "reports" to "1")
        assertEquals("community_report_delete", db.calls.last().function)
        assertNull(ServerPlugins.store(env).get(Community.ID))
        assertFalse(File(env.dataDir, "plugins/${Community.ID}").exists())
        assertTrue(get(page).to().endsWith("/settings/plugins"))
    }

    /** Several people on this server: the log is about all of them, so nothing leaves; what was sent before stays its sender's (F-2). */
    @Test fun onAServerOfSeveralPeopleNothingIsSentAndWhatWasSentCanBeDeleted() {
        add()
        post(page, "action" to "send", "token" to held(get(page).body()))
        val waiting = held(get(page).body())
        val draft = api("POST", "community/draft", "{}").second
        val calls = db.calls.size
        try {
            MultiUser.others = env.dataDir to { true }
            val html = get(page).body()
            for (w in listOf(text("shared"), env.text("report_issue"), env.text("diag_export"))) has(html, w)
            assertFalse(html.contains("id=\"text\""))
            assertTrue(post(page, "action" to "send", "token" to waiting).body().contains(env.text("report_issue")))
            assertFalse("today's ways only", get("/log").body().contains(page))
            val reason = text("shared").removeSuffix(":")
            for ((p, b) in listOf("community/draft" to "{}", "community/send" to """{"token": "${draft.s("token")}", "sha256": "${draft.s("sha256")}"}""")) {
                val (code, answer) = api("POST", p, b)
                assertEquals(p, 403, code)
                assertTrue(answer.toString(), unescape(answer.toString()).contains(reason))
            }
            CliCommunity.terminal = { { "yes" } }
            cli("community", "report").let { (code, _, err) -> assertTrue(err, code != 0 && err.contains(reason)) }
            assertTrue(cli("community").second.contains(reason))
            assertEquals("nothing left", calls, db.calls.size)
            has(get("/settings/plugins").body(), reason)
            // What was sent is still read and deleted.
            has(get("$page/what").body(), "K7QM-2XFD")
            assertTrue(post("$page/sent", "action" to "check", "code" to "K7QM2XFD").body().contains(text("state_received")))
            assertTrue(post("$page/sent", "code" to "K7QM2XFD").to().endsWith("done=deleted"))
            // Not there to add either.
            ServerPlugins.store(env).remove(Community.ID)
            assertFalse(get("/settings/plugins").body().contains("Trackhop Community"))
            val find = post("/settings/plugins", "action" to "find", "address" to Community.ID).to()
            assertFalse(find, find.contains("consent="))
            assertEquals("refused", api("POST", "plugins/find", """{"address": "${Community.ID}"}""").second.s("found"))
        } finally { MultiUser.others = null }
        // The last of the others has just gone: the log of today still has them.
        assertFalse(ServerCommunity.alone(env))
        assertTrue(ServerCommunity.alone(env, System.currentTimeMillis() + ReportText.SINCE_MS + 1000))
        assertTrue("and from then on", ServerCommunity.alone(env, System.currentTimeMillis() + 2 * ReportText.SINCE_MS))
    }

    @Test fun aPersonOfASharedServerIsNeverAlone() {
        assertTrue(ServerCommunity.alone(env))
        assertFalse(ServerCommunity.alone(ServerEnv(tmp.newFolder("anna"), Strings.english, "https://songport.example.org", setOf(Permissions.ADMIN))))
        // Started for one person with the people of before still in the folder: the log of today may be theirs.
        val old = ServerEnv(tmp.newFolder("before"), Strings.english, "https://songport.example.org")
        File(old.dataDir, "users.json").writeText("""{"anna": {}}""")
        assertFalse(ServerCommunity.alone(old))
        assertTrue(ServerCommunity.alone(old, System.currentTimeMillis() + ReportText.SINCE_MS + 1000))
    }

    @Test fun withoutItsDatabaseItIsNotOffered() {
        db.close()
        db.none()
        assertFalse("an address that is none", Community.offered)
        assertFalse(get("/settings/plugins").body().contains("Trackhop Community"))
        for (p in listOf(page, "$page/what", "$page/sent", "$page/remove")) assertEquals(p, 404, get(p).statusCode())
        assertEquals(404, api("GET", "community").first)
        assertTrue(ApiDocs.CALLS.none { it.path.startsWith("/community") })
        assertTrue(Cli.COMMANDS.none { it.name == "community" } && "--no-log" !in Cli.OPTIONS)
        assertEquals(2, cli("community").first)
    }

    @Test fun theStorePackageHasItToo() {
        ServerPlugins.storeRules = true
        add()
        assertTrue(shown(get(page).body()).startsWith("Trackhop server 2.4.7 · msstore"))
    }
}
