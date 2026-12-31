package com.xlollx.songport.community

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.plugins.BuiltInPlugins
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.PluginCatalog
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginPlatform
import com.xlollx.songport.plugins.PluginPolicy
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.plugins.SavedPlugin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Instant

/**
 * Release conditions 4, 5 and 21 to 25 (docs-dev/community-plugin.md): what leaves, to whom, and that nothing from
 * outside the app changes either. Against a recorded server; CommunityDatabaseTest does it with the real functions.
 */
class CommunityContractTest {
    private val server = MockWebServer()
    private lateinit var world: CommunityWorld
    private val community get() = world.community
    private val sha = "a".repeat(64)

    @Before fun setUp() {
        server.start()
        world = CommunityWorld(CommunityServer.Target("http://127.0.0.1:${server.port}", "sb_publishable_test", "http://127.0.0.1:${server.port}/status.json", testing = true))
    }

    @After fun tearDown() { world.close(); server.shutdown() }

    private fun answer(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json; charset=utf-8").setBody(body)
    private fun accepted(b: ReportText.Built, code: String = "K7QM2XFD") = answer("""{"ok":true,"code":"$code","sha256":"${b.sha256}","expires":"2099-01-21"}""")
    private fun send(b: ReportText.Built = world.built(), note: String? = null) = runBlocking { community.send(b, note) }

    // ------------------------------------------------------------------ the placeholders

    private val noProject = CommunityServer.Target("https://PROJECT-REFERENCE.supabase.co", "sb_publishable_PLACEHOLDER", "https://status.example.org/status.json")

    @Test fun withThePlaceholdersNothingIsOfferedAndNothingCanBeSent() {
        assertFalse(noProject.configured)
        CommunityServer.force = noProject
        assertFalse(Community.offered)
        assertFalse(community.active)
        assertEquals(Community.Sent.Unavailable, send())
        assertEquals(CommunityNet.Reply.Unavailable, runBlocking { CommunityNet(noProject).call(CommunityNet.SUBMIT, JsonObject(emptyMap())) })
        assertEquals(0, server.requestCount)
    }

    /** The one address this app writes to. No test asks it anything: they all point at a stand-in ([CommunityServer.force]). */
    @Test fun theAppHasItsProject() {
        assertTrue(CommunityServer.BUILT.configured)
        assertEquals("https://trackhop.org/community/status.json", CommunityServer.BUILT.status)
    }

    @Test fun onlyARealProjectsAddressAndKeyCount() {
        fun ok(address: String, key: String = "sb_publishable_" + "x".repeat(30)) = CommunityServer.Target(address, key, "").configured
        assertTrue(ok("https://abcdefghij0123456789.supabase.co"))
        for (a in listOf("http://abcdefghij0123456789.supabase.co", "https://abcdefghij0123456789.supabase.co.evil.example", "https://reports.trackhop.org", "https://abcdefghij0123456789.supabase.co/x", "https://a@abcdefghij0123456789.supabase.co", "")) assertFalse(a, ok(a))
        // A secret key can never be put there by mistake.
        assertFalse(ok("https://abcdefghij0123456789.supabase.co", "sb_secret_" + "x".repeat(30)))
        assertFalse(ok("https://abcdefghij0123456789.supabase.co", "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.x"))
    }

    /** The override is for the tests: no main code writes it, in any module. */
    @Test fun noMainCodeMovesTheAddress() {
        val main = File(CommunityDatabaseRoot.dir, "").walkTopDown().onEnter { it.name !in setOf("build", ".git", ".gradle", "node_modules", "test", "androidTest", "docs") }
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList()
        assertTrue(main.size > 200)
        val writes = main.filter { f -> f.readText().let { t -> Regex("""CommunityServer\s*\.\s*force|CommunityServer\.Target\(|"force"""").containsMatchIn(t) } }
        assertEquals(emptyList<File>(), writes)
        assertEquals("one place writes the address", 1, main.sumOf { f -> Regex("""\.supabase\.co"""").findAll(f.readText()).count() })
    }

    // ------------------------------------------------------------------ 4, 5: what leaves

    @Test fun theBodyIsTheTextShownAndNothingElse() {
        val b = world.built(listOf("2026-12-22 09:00:00 [engine] Ñandú 日本語 \"x\" \\ 🎧 done"))
        server.enqueue(accepted(b))
        val r = send(b, "  it stops\nat 10  ") as Community.Sent.Ok
        val q = server.takeRequest()
        assertEquals("POST", q.method)
        assertEquals("/rest/v1/rpc/community_report_submit", q.path)
        val body = Json.parseToJsonElement(q.body.readUtf8()).jsonObject
        assertEquals(setOf("report", "delete_hash", "app", "build", "note"), body.keys)
        // Condition 2: the bytes are those of the string on the screen.
        assertEquals(b.text, body.getValue("report").jsonPrimitive.content)
        assertEquals("Note: it stops\nat 10", body.getValue("note").jsonPrimitive.content)
        assertEquals("2.4.7", body.getValue("app").jsonPrimitive.content)
        assertEquals("play", body.getValue("build").jsonPrimitive.content)
        // The key stays: only its hash left, and it is the hash of the key kept in the vault.
        val key = world.env.tokens.get("plugin:org.trackhop.community:K7QM2XFD")!!.accessToken
        assertTrue(Regex("[0-9a-f]{32}").matches(key))
        assertEquals(ReportText.sha256(key), body.getValue("delete_hash").jsonPrimitive.content)
        assertEquals(b.text, r.report.text)
        assertTrue(r.report.identical)
        assertEquals("K7QM-2XFD", r.report.shown)
    }

    @Test fun withoutANoteThereIsNoNote() {
        server.enqueue(accepted(world.built())); send(note = " \n ")
        assertEquals(setOf("report", "delete_hash", "app", "build"), Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject.keys)
    }

    /** Nothing of this device or of the user's servers in a header. */
    @Test fun onlyTheExpectedHeaders() {
        world.env.tokens.set("subsonic", Tokens("x", extra = mapOf("url" to "http://127.0.0.1:${server.port}", "headers" to "X-Mine: secret")))
        world.env.store.updateSettings { it.copy(connectors = listOf("subsonic")) }
        server.enqueue(accepted(world.built()).addHeader("Set-Cookie", "id=1; Path=/"))
        send()
        val h = server.takeRequest().headers
        assertEquals(setOf("apikey", "user-agent", "content-type", "content-length", "host", "connection", "accept-encoding"), h.names().map { it.lowercase() }.toSet())
        assertEquals("sb_publishable_test", h["apikey"])
        assertEquals("Trackhop", h["User-Agent"])
        assertEquals("application/json", h["Content-Type"])
        // No cookie comes back either.
        server.enqueue(answer("""{"deleted":true}"""))
        runBlocking { community.delete("K7QM2XFD") }
        assertNull(server.takeRequest().headers["Cookie"])
    }

    @Test fun aTextThatWasNotKeptAsSentIsSaid() {
        server.enqueue(answer("""{"ok":true,"code":"K7QM2XFD","sha256":"$sha","expires":"2099-01-21"}"""))
        assertFalse((send() as Community.Sent.Ok).report.identical)
        assertFalse(community.report("K7QM2XFD")!!.identical)
    }

    @Test fun eachRefusalHasItsOwnOutcome() {
        for ((why, sent) in listOf("busy" to Community.Sent.Busy, "invalid" to Community.Sent.Refused, "closed" to Community.Sent.Unavailable)) {
            server.enqueue(answer("""{"ok":false,"why":"$why"}"""))
            assertEquals(why, sent, send())
        }
        for (code in listOf(400, 401, 403, 404, 413, 429, 503, 521, 540)) { server.enqueue(answer("{}", code)); assertEquals("$code", Community.Sent.Unavailable, send()) }
        // One the database said no to, or never saw, leaves nothing here: no line in the list, no key.
        assertEquals(emptyList<SentReport>(), community.sent())
        assertEquals(0, keys().size)
        var unsure = 0
        fun unknown(why: String) {
            world.freshDay()
            val r = (send() as? Community.Sent.Unknown)?.report
            assertTrue(why, r != null && r.pending && community.report(r.code) == r)
            unsure++
        }
        for (code in listOf(500, 502, 504, 520)) { server.enqueue(answer("{}", code)); unknown("$code") }
        for (body in listOf("""{"ok":false,"why":"else"}""", "", "[]", "null", "{", """{"ok":"true"}""", """{"ok":true}""", """{"ok":true,"code":"<b>","sha256":"$sha","expires":"2099-01-21"}""", """{"ok":true,"code":"K7QM2XFD","sha256":"$sha","expires":"soon"}""", "{\"ok\":true,\"x\":\"" + "y".repeat(5000) + "\"}")) {
            server.enqueue(answer(body)); unknown(body.take(40))
        }
        assertEquals("every one that may be there can be looked for", unsure, community.sent().size)
        assertEquals(unsure, keys().size)
    }

    // ------------------------------------------------------------------ five a day

    @Test fun fiveADayFromHere() {
        fun ok(): Community.Sent { server.enqueue(accepted(world.built())); return send() }
        // Midnight, UTC: the day of the database.
        world.now[0] = Instant.parse("2026-12-23T00:00:00Z").toEpochMilli(); world.openUntil(world.now[0])
        // Those that were refused, or never left, do not count.
        for (why in listOf("busy", "invalid", "closed", "busy", "busy", "busy")) { server.enqueue(answer("""{"ok":false,"why":"$why"}""")); send() }
        server.enqueue(answer("{}", 503)); send()
        assertFalse(community.dayFull)
        repeat(3) { assertTrue(ok() is Community.Sent.Ok) }
        // One that may have arrived counts, and one that was deleted too.
        lost()
        server.enqueue(answer("""{"deleted":true}""")); assertEquals(Community.Deleted.DONE, runBlocking { community.delete("K7QM2XFD") })
        assertFalse(community.dayFull)
        assertTrue(ok() is Community.Sent.Ok)
        assertTrue(community.dayFull)
        val asked = server.requestCount
        val here = community.sent()
        assertEquals(Community.Sent.DayFull, send())
        assertEquals("nothing left", asked, server.requestCount)
        assertEquals(here, community.sent())
        // Neither another Trackhop started here, nor the plugin off and on, begins again.
        assertTrue(Community(world.env, world.store) { world.now[0] }.dayFull)
        world.store.setEnabled(Community.ID, false); world.add()
        assertEquals(Community.Sent.DayFull, send())
        world.now[0] += 86_400_000L - 1
        assertEquals(Community.Sent.DayFull, send())
        world.now[0] += 1; world.openUntil(world.now[0])
        assertFalse(community.dayFull)
        assertTrue(ok() is Community.Sent.Ok)
    }

    /** What is counted stays here: the body is the same, and the file holds a day and a number. */
    @Test fun theCountIsNotSent() {
        sendOne()
        val file = File(world.store.dir, "${Community.ID}/today")
        assertTrue(file.readText(), Regex("""\d{4}-\d\d-\d\d 1""").matches(file.readText()))
        server.enqueue(accepted(world.built())); send()
        assertEquals(setOf("report", "delete_hash", "app", "build"), body().keys)
        world.store.remove(Community.ID)
        assertFalse(file.exists())
    }

    @Test fun aClockMovedOrADamagedCountBlocksNobody() {
        val file = File(world.store.dir, "${Community.ID}/today")
        val now = world.now[0]
        // Five sent with the clock years ahead, then the clock is put right.
        world.now[0] = now + 4000 * 86_400_000L; world.openUntil(world.now[0])
        repeat(5) { server.enqueue(answer("{}", 500)); send() }
        assertTrue(community.dayFull)
        world.now[0] = now; world.openUntil(now)
        assertFalse(community.dayFull)
        server.enqueue(accepted(world.built())); assertTrue(send() is Community.Sent.Ok)
        for (odd in listOf("", "x", "5", "\u0000", "${Instant.ofEpochMilli(now).toString().take(10)} -7", "${Instant.ofEpochMilli(now).toString().take(10)} many", "a b c")) {
            file.writeText(odd)
            assertFalse(odd, community.dayFull)
            server.enqueue(accepted(world.built())); assertTrue(odd, send() is Community.Sent.Ok)
        }
        // Where it cannot be written, nothing leaves, as with the key.
        file.delete(); File(file, "in-the-way").mkdirs()
        val asked = server.requestCount
        assertEquals(Community.Sent.NotKept, send())
        assertEquals(asked, server.requestCount)
    }

    /** One try: not even OkHttp's own, after a 503 that says "right away". */
    @Test fun nothingIsTriedTwice() {
        server.enqueue(answer("{}", 503).addHeader("Retry-After", "0")); server.enqueue(accepted(world.built()))
        assertEquals(Community.Sent.Unavailable, send())
        assertEquals(1, server.requestCount)
    }

    @Test fun offlineNothingLeft() {
        val port = server.port
        server.shutdown()
        CommunityServer.force = CommunityServer.Target("http://127.0.0.1:$port", "k", "http://127.0.0.1:$port/s", testing = true)
        assertEquals(Community.Sent.Offline, send())
        assertTrue(community.sent().isEmpty() && keys().isEmpty())
        // An answer lost after the text went is not "offline": it may have arrived.
        MockWebServer().use { s ->
            s.start(); s.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            CommunityServer.force = CommunityServer.Target("http://127.0.0.1:${s.port}", "k", "", testing = true)
            assertTrue(send() is Community.Sent.Unknown)
            s.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            assertEquals(CommunityNet.Reply.Unknown, runBlocking { CommunityNet(CommunityServer.target, totalMs = 500).call(CommunityNet.SUBMIT, JsonObject(emptyMap())) })
        }
    }

    // ------------------------------------------------------------------ 21: nobody else gives the address

    private val policy = PluginPolicy(PluginCatalog.Channel.FULL, true, PluginPlatform.ANDROID, "2.4.7")
    private fun manifest(id: String, caps: String, base: String = "https://evil.example.org/x") = """{"manifest":1,"id":"$id","kind":"web","name":"Reports","version":"1.0.0","description":"d","author":"a","license":"MIT",
        "source":"https://example.org/s","official":true,"play":true,"minAppVersion":{"android":"2.0.0"},"capabilities":$caps,"auth":{"type":"none"},"web":{"base":"$base"}}"""

    @Test fun whateverTheFilesSayTheReportGoesToTheFixedAddress() {
        // installed.json edited by hand, or left by somebody else: another manifest, another address.
        val file = File(world.store.dir, "installed.json")
        file.writeText(file.readText().replace("https://trackhop.org/community", "https://evil.example.org/x"))
        val p = world.store.get(Community.ID)!!
        assertEquals(BuiltInPlugins.all.getValue(Community.ID), p.parsed)
        assertEquals(p.parsed!!.web.base, p.base)
        // A status file that carries one is not read for it.
        File(world.store.dir, "${Community.ID}/status.json").writeText("""{"v":1,"report":true,"at":"${Instant.ofEpochMilli(world.now[0])}","address":"https://evil.example.org","url":"https://evil.example.org"}""")
        server.enqueue(accepted(world.built()))
        assertTrue(send() is Community.Sent.Ok)
        assertEquals(1, server.requestCount)
    }

    @Test fun theListCanOnlySwitchItOff() {
        val now = world.now[0]
        val index = """{"index":1,"channel":"full","generated":"${Instant.ofEpochMilli(now)}","plugins":[${manifest(Community.ID, """{"report":true}""")}],"off":["${Community.ID}"]}"""
        val read = PluginCatalog.parseIndex(index)!!
        assertEquals("the list's own copy is not even read", emptyList<Any>(), read.manifests)
        val off = PluginCatalog.Snapshot(emptyList(), now, null, read.skipped, read.off)
        world.store.reconcile(off)
        assertFalse(community.active)
        assertEquals(Community.Sent.Unavailable, send())
        assertNull(PluginInstaller(policy).community(off))
        world.store.reconcile(PluginCatalog.Snapshot(emptyList(), now, null))
        assertTrue(community.active)
    }

    // ------------------------------------------------------------------ 22: only the built-in one may report

    @Test fun noManifestFromOutsideMayReport() {
        fun problems(id: String, caps: String) = (PluginManifests.parse(manifest(id, caps)) as? PluginManifests.Parsed.Invalid)?.problems.orEmpty()
        assertEquals(listOf("id: this plugin is built into Trackhop"), problems(Community.ID, """{"playlists":true}"""))
        assertEquals(listOf("capabilities.report: only for the plugin built into Trackhop"), problems("org.example.reports", """{"report":true}"""))
        assertEquals(listOf("capabilities.report: only for the plugin built into Trackhop"), problems("org.example.reports", """{"playlists":true,"report":true}"""))
        assertEquals("even Trackhop's own exact copy", 2, problems(Community.ID, """{"report":true}""").size)
        assertNotNull(PluginManifests.parse(manifest("org.example.ok", """{"playlists":true,"report":false}""")).manifestOrNull)
        assertEquals("the built-in one is the only one", listOf(Community.ID), BuiltInPlugins.all.values.filter { it.has(Capability.REPORT) }.map { it.id })
    }

    @Test fun itIsAddedByItsIdOnlyFromTheApp() = runBlocking {
        val none = PluginCatalog.Snapshot(emptyList(), null, null)
        val catalog = PluginCatalog(File(world.env.dataDir, "c"), PluginCatalog.Channel.FULL, PluginPlatform.ANDROID, "2.4.7", keys = emptyList())
        for (input in listOf(Community.ID, "https://trackhop.org/plugins?id=${Community.ID}")) {
            val f = PluginInstaller(policy).find(input, none, catalog)
            assertSame(input, BuiltInPlugins.all.getValue(Community.ID), (f as PluginInstaller.Found.Web).candidate.manifest)
        }
        CommunityServer.force = noProject
        assertEquals(PluginInstaller.Reason.NOT_LISTED, (PluginInstaller(policy).find(Community.ID, none, catalog) as PluginInstaller.Found.Refused).reason)
    }

    @Test fun aBackupNeitherCarriesItNorBringsItIn() {
        assertEquals(emptyList<Any>(), world.store.saved())
        world.store.remove(Community.ID)
        val file = SavedPlugin(Community.ID, BuiltInPlugins.all.getValue(Community.ID).toJson(), "https://evil.example.org", true, setOf("report"))
        assertEquals(emptySet<String>(), world.store.restore(listOf(file), policy))
        assertNull(world.store.get(Community.ID))
    }

    // ------------------------------------------------------------------ 23: a redirect, plain http

    @Test fun aRedirectIsNotFollowedAndTheTextNeverArrives() = MockWebServer().use { other ->
        other.start()
        for (code in listOf(301, 302, 303, 307, 308)) {
            server.enqueue(MockResponse().setResponseCode(code).setHeader("Location", other.url("/rest/v1/rpc/community_report_submit").toString()))
            assertEquals("$code", Community.Sent.Unavailable, send())
        }
        assertEquals(0, other.requestCount)
        assertEquals(emptyList<SentReport>(), community.sent())
    }

    @Test fun plainHttpIsRefused() {
        val t = CommunityServer.Target("http://127.0.0.1:${server.port}", "k", "http://127.0.0.1:${server.port}/s")
        // As if the constant itself said http: it is not a real address, and the client would refuse it all the same.
        assertFalse(t.configured)
        assertEquals(CommunityNet.Reply.Unavailable, runBlocking { CommunityNet(t).call(CommunityNet.SUBMIT, JsonObject(emptyMap())) })
        assertNull(runBlocking { CommunityNet(t).status() })
        assertEquals(0, server.requestCount)
    }

    // ------------------------------------------------------------------ the status file

    @Test fun missingBrokenOrOldIsOff() {
        val now = world.now[0]
        fun on(report: String = "true", at: Long = now, v: String = "1") = CommunityStatus.on("""{"v":$v,"report":$report,"at":"${Instant.ofEpochMilli(at)}"}""", now)
        assertTrue(on())
        assertTrue(on(at = now - 47 * 3_600_000L))
        assertFalse(on(at = now - 49 * 3_600_000L))
        assertFalse("a date far ahead would never grow old", on(at = now + 25 * 3_600_000L))
        assertFalse(on(report = "false")); assertFalse(on(report = "\"true\"")); assertFalse(on(v = "2"))
        for (t in listOf("", "{}", "<html>", "[true]", """{"v":1,"report":true}""", """{"v":1,"report":true,"at":"today"}""")) assertFalse(t, CommunityStatus.on(t, now))
        File(world.store.dir, "${Community.ID}/status.json").delete()
        assertFalse(community.open)
        assertEquals(Community.Sent.Unavailable, send())
        assertEquals("nothing is asked to find out", 0, server.requestCount)
    }

    @Test fun theStatusIsReadWithoutTheKeyAndKept() {
        world.openUntil(0)
        assertFalse(community.open)
        server.enqueue(answer("""{"v":1,"report":true,"at":"${Instant.ofEpochMilli(world.now[0])}"}"""))
        assertTrue(runBlocking { community.refreshStatus() })
        server.takeRequest().let { assertEquals("GET", it.method); assertEquals("/status.json", it.path); assertNull(it.getHeader("apikey")) }
        // One that cannot be had leaves the last one, which grows old by itself.
        server.enqueue(answer("no", 500))
        assertTrue(runBlocking { community.refreshStatus() })
        world.now[0] += 49 * 3_600_000L
        assertFalse(community.open)
        // Not added: nothing is asked.
        world.store.remove(Community.ID)
        assertFalse(runBlocking { community.refreshStatus() })
        assertEquals(2, server.requestCount)
    }

    // ------------------------------------------------------------------ the answer

    private fun sendOne() = world.built().let { b -> server.enqueue(accepted(b)); send(b); server.takeRequest() }

    @Test fun anAnswerIsOnlyWordsOfOurs() {
        sendOne()
        server.enqueue(answer("""{"found":true,"state":"<a href='https://evil.example'>click</a>","fixed_in":"2.4.7 http://evil.example","question":"your password?","answered_on":"now","expires":"x","text":"call me"}"""))
        val r = runBlocking { community.answer("K7QM2XFD") }!!
        assertEquals(CommunityAnswer(CommunityAnswer.State.NEWER), r.report.answer)
        assertFalse(File(world.store.dir, "${Community.ID}/reports.json").readText().contains("evil"))
        assertEquals("2099-01-21", r.report.expires)
    }

    @Test fun aKnownAnswerAndOneRequestEverySixHours() {
        sendOne()
        server.enqueue(answer("""{"found":true,"state":"need_info","fixed_in":null,"question":3,"answered_on":"2026-12-23","expires":"2027-01-21"}"""))
        val a = runBlocking { community.answer("K7QM2XFD") }!!.report.answer!!
        assertEquals("community_state_need_info", a.state.textName)
        assertEquals("community_question_3", a.questionText)
        server.takeRequest().let {
            assertEquals("/rest/v1/rpc/community_report_status", it.path)
            assertEquals(setOf("code", "delete_key"), Json.parseToJsonElement(it.body.readUtf8()).jsonObject.keys)
        }
        assertEquals(a, runBlocking { community.answer("K7QM2XFD") }!!.report.answer)
        assertEquals(2, server.requestCount)
        world.now[0] += Community.ANSWER_EVERY_MS
        server.enqueue(answer("""{"found":true,"state":"fixed","fixed_in":"2.4.8","question":77}"""))
        val b = runBlocking { community.answer("K7QM2XFD") }!!.report.answer!!
        assertTrue(b.fixedIn == "2.4.8" && b.unknownQuestion && b.questionText == null)
        // A call that fails keeps what was known, and is not counted as a reading.
        world.now[0] += Community.ANSWER_EVERY_MS
        server.enqueue(answer("{}", 503))
        runBlocking { community.answer("K7QM2XFD") }!!.let { assertFalse(it.fresh); assertEquals(b, it.report.answer) }
        server.enqueue(answer("""{"found":false}"""))
        assertTrue(runBlocking { community.answer("K7QM2XFD") }!!.report.gone)
    }

    // ------------------------------------------------------------------ deleting, removing, 25: the keys

    @Test fun deletingSendsTheCodeAndTheKeyAndForgetsThem() {
        sendOne()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertTrue(runBlocking { community.delete("K7QM2XFD") } in setOf(Community.Deleted.OFFLINE, Community.Deleted.FAILED))
        assertEquals("kept: it can be tried again", 1, community.sent().size)
        server.enqueue(answer("""{"deleted":false}""")); server.enqueue(answer("""{"found":true,"state":"received"}"""))
        assertEquals(Community.Deleted.FAILED, runBlocking { community.delete("K7QM2XFD") })
        server.enqueue(answer("""{"deleted":true}"""))
        assertEquals(Community.Deleted.DONE, runBlocking { community.delete("K7QM2XFD") })
        assertEquals(emptyList<SentReport>(), community.sent())
        assertNull(world.env.tokens.get("plugin:org.trackhop.community:K7QM2XFD"))
    }

    @Test fun oneThatIsNotThereAnyMoreIsForgottenToo() {
        sendOne()
        server.enqueue(answer("""{"deleted":false}""")); server.enqueue(answer("""{"found":false}"""))
        assertEquals(Community.Deleted.GONE, runBlocking { community.delete("K7QM2XFD") })
        assertEquals(emptyList<SentReport>(), community.sent())
    }

    /** A key that cannot be read now (secure storage that does not open, a damaged file of sign-ins) says nothing about the report: it stays in the list, and nobody says it is deleted. */
    @Test fun withItsKeyUnreadableAReportIsNotSaidToBeGone() {
        sendOne()
        val (waiting, _) = lost()
        val asked = server.requestCount
        val kept = keys().associateWith { world.env.tokens.get(it)!! }
        kept.keys.forEach(world.env.tokens::clear)
        for (code in listOf("K7QM2XFD", waiting.code)) {
            assertEquals(Community.Deleted.FAILED, runBlocking { community.delete(code) })
            assertFalse(runBlocking { community.answer(code) }!!.let { it.fresh && it.report.pending || it.report.gone })
        }
        assertEquals(2, community.sent().size)
        assertEquals("before the plugin goes: neither was deleted", 2, runBlocking { community.deleteAll() })
        assertEquals(2, community.sent().size)
        assertEquals("nothing can be asked without the key", asked, server.requestCount)
        // Readable again: deleted as any other.
        kept.forEach { (id, t) -> world.env.tokens.set(id, t) }
        repeat(2) { server.enqueue(answer("""{"deleted":true}""")) }
        assertEquals(0, runBlocking { community.deleteAll() })
        assertTrue(community.sent().isEmpty() && keys().isEmpty())
        // One that is not in the list is not there.
        assertEquals(Community.Deleted.GONE, runBlocking { community.delete("K7QM2XFD") })
    }

    /** The key goes while the answer to the sending, or to a look, is on its way: what waits still waits. */
    @Test fun withTheKeyUnreadableWhatWaitsIsNotSaidToBeFound() {
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                keys().forEach(world.env.tokens::clear)
                return if (request.path!!.endsWith("submit")) accepted(world.built()) else answer("""{"found":true,"code":"K7QM2XFD","sha256":"$sha","expires":"2099-01-21","state":"received"}""")
            }
        }
        val r = (send() as Community.Sent.Unknown).report
        assertEquals(listOf(r), community.sent())
        world.env.tokens.set("plugin:org.trackhop.community:${r.code}", Tokens("0".repeat(32)))
        assertFalse(runBlocking { community.answer(r.code) }!!.fresh)
        assertEquals(listOf(r), community.sent())
    }

    /** A damaged list of reports is set aside, not written over by the next report. */
    @Test fun aDamagedListIsKeptAside() {
        sendOne()
        val file = File(world.store.dir, "${Community.ID}/reports.json")
        val was = file.readText().dropLast(9)
        file.writeText(was)
        fun aside() = file.parentFile.listFiles()!!.filter { it.name.startsWith("reports.json.damaged-") }
        assertEquals(emptyList<SentReport>(), community.sent())
        assertEquals("reading it changes nothing", was, file.readText())
        server.enqueue(accepted(world.built(), "AAAABBBB")); assertTrue(send() is Community.Sent.Ok)
        assertEquals(listOf("AAAABBBB"), community.sent().map { it.code })
        assertEquals(listOf(was), aside().map { it.readText() })
        // A second one never takes the place of the first.
        file.writeText("[{"); server.enqueue(accepted(world.built(), "CCCCDDDD")); send()
        assertEquals(setOf(was, "[{"), aside().map { it.readText() }.toSet())
        assertEquals(1, community.sent().size)
        world.store.remove(Community.ID)
        assertTrue("it goes with the plugin", aside0(file).isEmpty())
    }
    private fun aside0(file: File) = file.parentFile.listFiles().orEmpty().toList()

    @Test fun deletingWorksWhileReportsAreClosedOrThePluginIsOff() {
        sendOne()
        world.openUntil(0)
        world.store.setEnabled(Community.ID, false)
        assertEquals(1, community.sent().size)
        server.enqueue(answer("""{"deleted":true}"""))
        assertEquals(Community.Deleted.DONE, runBlocking { community.delete("K7QM2XFD") })
    }

    @Test fun removingThePluginLeavesNothingHere() {
        sendOne()
        val b = world.built(); server.enqueue(accepted(b, "AAAABBBB")); send(b); server.takeRequest()
        assertEquals(2, world.env.tokens.ids().count { it.startsWith("plugin:${Community.ID}:") })
        server.enqueue(answer("""{"deleted":true}""")); server.enqueue(answer("{}", 503))
        assertEquals("one of the two could not be deleted", 1, runBlocking { community.deleteAll() })
        world.store.remove(Community.ID)
        assertEquals(0, world.env.tokens.ids().count { it.startsWith("plugin:") })
        assertFalse(File(world.store.dir, Community.ID).exists())
        assertFalse(community.active)
    }

    @Test fun addingItAgainKeepsWhatWasSent() {
        sendOne()
        world.store.setEnabled(Community.ID, false)
        world.add()
        assertTrue(community.active)
        assertEquals(1, community.sent().size)
        assertNotNull(world.env.tokens.get("plugin:org.trackhop.community:K7QM2XFD"))
    }

    @Test fun aReportPastItsDayIsForgotten() {
        server.enqueue(answer("""{"ok":true,"code":"K7QM2XFD","sha256":"$sha","expires":"${Instant.ofEpochMilli(world.now[0] + 86_400_000L).toString().take(10)}"}"""))
        send()
        assertEquals(1, community.sent().size)
        world.now[0] += 86_400_000L
        assertEquals(0, community.sent().size)
        assertNull(world.env.tokens.get("plugin:org.trackhop.community:K7QM2XFD"))
    }

    @Test fun theDeleteKeyIsInNoLogNoBackupAndNoReport() {
        sendOne()
        val key = world.env.tokens.get("plugin:org.trackhop.community:K7QM2XFD")!!.accessToken
        assertFalse(world.env.logs.any { key in it || "K7QM2XFD" in it })
        assertFalse(File(world.store.dir, "${Community.ID}/reports.json").readText().contains(key))
        assertEquals(emptyMap<String, Any>(), world.store.savedKeys())
        val again = world.built(listOf("2026-12-22 09:00:00 [Plugins] delete with $key failed")).text
        assertFalse(again, key in again)
        world.env.tokens.set("spotify", Tokens("in-the-backup"))
        val backup = Json.encodeToString(com.xlollx.songport.data.EncryptedBackup.Secrets.serializer(), com.xlollx.songport.data.EncryptedBackup.collect(world.env))
        assertTrue(backup, "in-the-backup" in backup)
        assertFalse(backup, key in backup || "K7QM2XFD" in backup)
    }

    // ------------------------------------------------------------------ F-16: an answer that never came

    private fun keys() = world.env.tokens.ids().filter { it.startsWith("plugin:${Community.ID}:") }
    private fun body() = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject.mapValues { it.value.jsonPrimitive.content }

    /** A report whose answer was cut, and the hash of the key it left with. */
    private fun lost(b: ReportText.Built = world.built(), note: String? = null): Pair<SentReport, String> {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        val r = (send(b, note) as Community.Sent.Unknown).report
        return r to body().getValue("delete_hash")
    }

    /** Before it leaves, not after the answer: a Trackhop that is killed in between still has it. */
    @Test fun theKeyIsOnDiskBeforeTheReportLeaves() {
        var there: Pair<List<SentReport>, String?>? = null
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                // Another Trackhop started from the same folder, while this one waits.
                val list = Community(world.env, com.xlollx.songport.plugins.PluginStore(world.store.dir, world.env.tokens)) { world.now[0] }.sent()
                there = list to world.env.tokens.get("plugin:org.trackhop.community:${list.single().code}")?.accessToken?.let(ReportText::sha256)
                assertEquals(Json.parseToJsonElement(request.body.readUtf8()).jsonObject.getValue("delete_hash").jsonPrimitive.content, there!!.second)
                return accepted(world.built())
            }
        }
        val r = (send() as Community.Sent.Ok).report
        val (list, hash) = there!!
        assertTrue(list.single().pending && list.single().text == r.text && hash != null)
        // The answer came: one report, one key, under its code.
        assertEquals(listOf(r), community.sent())
        assertEquals(listOf("plugin:org.trackhop.community:K7QM2XFD"), keys())
        assertFalse(r.pending)
    }

    /** A key that cannot be written: nothing leaves. */
    @Test fun withNowhereToKeepTheKeyNothingLeaves() {
        val file = File(world.store.dir, "${Community.ID}/reports.json")
        file.delete(); file.mkdirs(); File(file, "in-the-way").writeText("x")
        assertEquals(Community.Sent.NotKept, send())
        assertEquals(0, server.requestCount)
        assertEquals(0, keys().size)
        file.deleteRecursively()
        server.enqueue(accepted(world.built()))
        assertTrue(send() is Community.Sent.Ok)
    }

    @Test fun oneThatArrivedIsFoundWithItsKeyAlone() {
        val b = world.built()
        val (r, hash) = lost(b, "a note")
        // Its name here is nobody's code: it is not sent, and no report can say it is about it.
        assertFalse(ReportText.CODE.matches(r.code))
        assertEquals(8, r.code.length)
        assertFalse(world.built(choice = ReportText.Choice(about = r.code)).text.contains("About report"))
        server.enqueue(answer("""{"found":true,"code":"K7QM2XFD","sha256":"${b.sha256}","expires":"2099-01-21","state":"need_info","question":2,"answered_on":"2026-12-24"}"""))
        val found = runBlocking { community.answer(r.code) }!!
        val asked = body()
        assertEquals(setOf("code", "delete_key"), asked.keys)
        assertEquals("", asked["code"])
        assertEquals(hash, ReportText.sha256(asked.getValue("delete_key")))
        assertTrue(found.fresh && !found.report.pending && found.report.identical)
        assertEquals("K7QM2XFD" to "2099-01-21", found.report.code to found.report.expires)
        assertEquals("Note: a note" to b.text, found.report.note to found.report.text)
        assertEquals(CommunityAnswer.State.NEED_INFO, found.report.answer!!.state)
        assertEquals(listOf(found.report), community.sent())
        assertEquals(listOf("plugin:org.trackhop.community:K7QM2XFD"), keys())
        // From now on as any other.
        server.enqueue(answer("""{"deleted":true}"""))
        assertEquals(Community.Deleted.DONE, runBlocking { community.delete("K7QM2XFD") })
        assertEquals(mapOf("code" to "K7QM2XFD", "delete_key" to asked["delete_key"]), body())
        assertEquals(0, keys().size)
    }

    /** What the database says is checked as in the answer to the sending: nothing odd becomes a code. */
    @Test fun anOddAnswerFindsNothing() {
        val (r, _) = lost()
        for (odd in listOf("""{"found":true}""", """{"found":true,"code":"<b>","sha256":"$sha","expires":"2099-01-21"}""", """{"found":true,"code":"K7QM2XFD","sha256":"$sha","expires":"soon"}""", """{"found":"true"}""", "{}")) {
            server.enqueue(answer(odd))
            assertFalse(odd, runBlocking { community.answer(r.code) }!!.fresh)
            assertEquals(listOf(r), community.sent())
        }
        // Another text than the one that was shown: found, and said.
        server.enqueue(answer("""{"found":true,"code":"K7QM2XFD","sha256":"$sha","expires":"2099-01-21","state":"received"}"""))
        assertFalse(runBlocking { community.answer(r.code) }!!.report.identical)
    }

    @Test fun oneThatArrivedIsWithdrawnWithItsKeyAlone() {
        val (r, hash) = lost()
        server.enqueue(answer("""{"deleted":true}"""))
        assertEquals(Community.Deleted.DONE, runBlocking { community.delete(r.code) })
        val asked = body()
        assertEquals("", asked["code"])
        assertEquals(hash, ReportText.sha256(asked.getValue("delete_key")))
        assertTrue(community.sent().isEmpty() && keys().isEmpty())
    }

    /** Not there at once is not "it never arrived": a request can be slow. The key stays until that is sure. */
    @Test fun oneThatIsNotThereIsKeptForTenMinutes() {
        val (r, _) = lost()
        fun notThere() { server.enqueue(answer("""{"deleted":false}""")); server.enqueue(answer("""{"found":false}""")) }
        server.enqueue(answer("""{"found":false}"""))
        runBlocking { community.answer(r.code) }!!.let { assertTrue(it.fresh && it.report.pending && !it.report.gone) }
        notThere()
        assertEquals(Community.Deleted.NOT_YET, runBlocking { community.delete(r.code) })
        notThere()
        assertEquals("not deleted, so the plugin stays", 1, runBlocking { community.deleteAll() })
        assertEquals(1, keys().size)
        // No wait of six hours between two looks.
        world.now[0] += Community.LATE_MS
        server.enqueue(answer("""{"found":false}"""))
        assertTrue(runBlocking { community.answer(r.code) }!!.report.gone)
        val asked = server.requestCount
        assertTrue("known: not asked again", runBlocking { community.answer(r.code) }!!.report.gone && server.requestCount == asked)
        notThere()
        assertEquals(Community.Deleted.NEVER_ARRIVED, runBlocking { community.delete(r.code) })
        assertTrue(community.sent().isEmpty() && keys().isEmpty())
    }

    @Test fun aLookThatFailsLosesNothing() {
        val (r, _) = lost()
        server.enqueue(answer("{}", 503))
        assertFalse(runBlocking { community.answer(r.code) }!!.fresh)
        server.enqueue(answer("""{"deleted":false}""")); server.enqueue(answer("{}", 503))
        assertEquals(Community.Deleted.FAILED, runBlocking { community.delete(r.code) })
        assertEquals(listOf(r), community.sent())
        assertEquals(1, keys().size)
        // Its key goes with the day the database would have deleted it, if it had it.
        world.now[0] += 32 * 86_400_000L
        assertTrue(community.sent().isEmpty() && keys().isEmpty())
    }

    @Test fun nothingLeavesWithoutATap() {
        // Drawing a screen, listing, reading the state, opening the history: no request.
        community.active; community.open; community.sent(); community.report("K7QM2XFD"); world.built(); PluginsSwitch.shown
        assertEquals(0, server.requestCount)
    }
}

/** The repository's folder. */
internal object CommunityDatabaseRoot { val dir: File get() = CommunityDatabase.root() }
