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

    @Test fun withThePlaceholdersNothingIsOfferedAndNothingCanBeSent() {
        assertFalse(CommunityServer.BUILT.configured)
        CommunityServer.force = null
        assertFalse(Community.offered)
        assertFalse(community.active)
        assertEquals(Community.Sent.Unavailable, send())
        assertEquals(CommunityNet.Reply.Unavailable, runBlocking { CommunityNet(CommunityServer.BUILT).call(CommunityNet.SUBMIT, JsonObject(emptyMap())) })
        assertEquals(0, server.requestCount)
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
        for ((why, sent) in listOf("busy" to Community.Sent.Busy, "invalid" to Community.Sent.Refused, "closed" to Community.Sent.Unavailable, "else" to Community.Sent.Unknown)) {
            server.enqueue(answer("""{"ok":false,"why":"$why"}"""))
            assertEquals(why, sent, send())
        }
        for (code in listOf(400, 401, 403, 404, 413, 429, 503, 521, 540)) { server.enqueue(answer("{}", code)); assertEquals("$code", Community.Sent.Unavailable, send()) }
        for (code in listOf(500, 502, 504, 520)) { server.enqueue(answer("{}", code)); assertEquals("$code", Community.Sent.Unknown, send()) }
        for (body in listOf("", "[]", "null", "{", """{"ok":"true"}""", """{"ok":true}""", """{"ok":true,"code":"<b>","sha256":"$sha","expires":"2099-01-21"}""", """{"ok":true,"code":"K7QM2XFD","sha256":"$sha","expires":"soon"}""", "{\"ok\":true,\"x\":\"" + "y".repeat(5000) + "\"}")) {
            server.enqueue(answer(body)); assertEquals(body.take(40), Community.Sent.Unknown, send())
        }
        assertEquals(emptyList<SentReport>(), community.sent())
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
        // An answer lost after the text went is not "offline": it may have arrived.
        MockWebServer().use { s ->
            s.start(); s.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            CommunityServer.force = CommunityServer.Target("http://127.0.0.1:${s.port}", "k", "", testing = true)
            assertEquals(Community.Sent.Unknown, send())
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
        CommunityServer.force = null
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

    @Test fun nothingLeavesWithoutATap() {
        // Drawing a screen, listing, reading the state, opening the history: no request.
        community.active; community.open; community.sent(); community.report("K7QM2XFD"); world.built(); PluginsSwitch.shown
        assertEquals(0, server.requestCount)
    }
}

/** The repository's folder. */
internal object CommunityDatabaseRoot { val dir: File get() = CommunityDatabase.root() }
