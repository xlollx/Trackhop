package com.xlollx.songport.plugins

import com.xlollx.songport.community.ReportText
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A web plugin somebody added by its address says who they are: its id, its name and its address are in no report,
 * whatever line of the log carries them. Only the person's own automations are told.
 */
class AddedPluginsTest {
    private val env = ContractEnv()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request.requestUrl!!.encodedPath)
        }
        start()
    }
    private var answer: (String) -> MockResponse = { MockResponse().setResponseCode(500) }
    private val store = PluginStore(File(env.dataDir, "plugins"), env.tokens)
    private val policy = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.4.0")
    private var clock = 1_800_000_000_000L
    private val sources = PluginSources(store, WebPlugins(store, policy, PluginNet.forTests(), { env.log("Plugins", it) }) { clock }, policy)
    private val mario = "com.mariorossi.lists"

    init {
        PluginsSwitch.force = true
        Providers.pluginSources = { sources }
    }

    @After fun tearDown() {
        server.shutdown()
        PluginsSwitch.force = null
        Providers.pluginSources = null
        Providers.testDoubles = emptyList()
        env.dataDir.deleteRecursively()
    }

    private fun manifest(id: String, name: String, base: String = "https://plugin.mariorossi.it/v1", self: Boolean = false) =
        WebManifests.of(id = id, web = if (self) """{"selfHosted": true, "path": "/v1"}""" else """{"base": "$base"}""").toJson().replace("\"Music\"", kotlinx.serialization.json.JsonPrimitive(name).toString())
            .let { (PluginManifests.parse(it) as PluginManifests.Parsed.Ok).manifest }

    private fun add(id: String = mario, name: String = "Mario's lists", base: String = "https://plugin.mariorossi.it/v1", listed: Boolean = false, self: Boolean = false) =
        store.install(PluginInstaller.Candidate(manifest(id, name, base.takeIf { it.startsWith("https") && !self } ?: "https://plugin.mariorossi.it/v1", self), base, listed), setOf(Capability.PLAYLISTS, Capability.LINKS))

    /** Every report there is, from the same [lines] ("[tag] what it says"): Trackhop Community's, with the names and without, and what the app and a server put on GitHub. */
    private fun reports(lines: List<String>): Map<String, String> {
        val log = lines.map { "2026-12-22 09:00:00 $it" }
        val now = System.currentTimeMillis()
        fun community(hide: Boolean) = ReportText.build(env, ReportText.Source("2.6.0", "Trackhop 2.6.0", "full", "Android 15", { log }), ReportText.Choice(hideNames = hide), now).text
        return mapOf("community" to community(true), "community, names shown" to community(false), "diagnostics" to PrivateData.of(env).clean(log.joinToString("\n")))
    }

    private fun assertUnnamed(lines: List<String>, vararg words: String = arrayOf("mario", "rossi")) = reports(lines).forEach { (which, text) ->
        val leaks = text.lines().filter { l -> words.any { l.contains(it, ignoreCase = true) } }
        assertEquals("$which:\n" + leaks.joinToString("\n"), 0, leaks.size)
    }

    /**
     * Every line the plugins' code writes to the log, as it is in the sources, and what it says of a made-up plugin. A line that is
     * not here makes the next test fail: it is added here, and so looked at.
     */
    private val written = mapOf(
        "\"plugin \$id \$name ok \${clock() - started} ms\"" to listOf("[Plugins] plugin $mario playlist ok 120 ms"),
        "\"plugin \$id \$name HTTP \${e.status} \${clock() - started} ms\"" to listOf("[Plugins] plugin $mario resolve HTTP 404 9 ms"),
        "\"plugin \$id \$name failed (\$what) \${clock() - started} ms\"" to listOf("[Plugins] plugin $mario playlists failed (UNREACHABLE) 31 ms"),
        "\"\$it: changed by the plugin list\"" to listOf("[Plugins] $mario: changed by the plugin list"),
        "\"the plugin list could not be read: \${it.message}\"" to listOf("[Plugins] the plugin list could not be read: failed to connect to plugin.mariorossi.it/93.41.12.7 (port 443)"),
        // An error of a call, as PluginSources.asked words it, whatever the reason.
        "\"web plugin: \${e.message}\"" to said().map { "[link] web plugin: $it" },
    )

    private fun said() = listOf(
        "Mario's lists: no answer within 30 s",
        "Mario's lists: https only",
        "Mario's lists: HTTP 500",
        "Mario's lists: HTTP 500: Mario's lists is closed, ask at https://www.mariorossi.it/lists?from=trackhop",
        "Mario's lists: HTTP 404: No such playlist at plugin.mariorossi.it",
        "Mario's lists: plugin.mariorossi.it: Name or service not known",
        "Mario's lists: Unable to resolve host \"plugin.mariorossi.it\": No address associated with hostname",
        "Mario's lists: not on the internet: plugin.mariorossi.it resolves to a private or local address",
        "Mario's lists: Failed to connect to plugin.mariorossi.it/93.41.12.7:443",
        "Mario's lists: Hostname plugin.mariorossi.it not verified:\n    certificate: sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\n    DN: CN=mariorossi.it\n    subjectAltNames: [mariorossi.it, www.mariorossi.it]".replace('\n', ' '),
        "Mario's lists: redirected (HTTP 301): plugins answer at their own address",
        "MARIO'S LISTS is off",
        "“Mario’s lists” (com.mariorossi.lists)",
        "Unknown service: plugin.$mario",
        "Unknown service: plugin.$mario.",
        "source=plugin.$mario/jazz",
        "https://plugin.mariorossi.it/v1/playlist/jazz.json",
        "PLUGIN.MARIOROSSI.IT:443",
    )

    @Test fun noLineOfThePluginsCodeNamesAnAddedPlugin() {
        add()
        // The engine's lines about a source: its name, in every place they have it.
        val engine = listOf("Jazz: Mario's lists gave 3 of the 5 tracks it counts: reading it again", "Mario's lists: Liked songs not counted (x)", "Jazz: 2 tracks gone from Mario's lists's Liked songs",
            "Jazz: stopped, Mario's lists gave 1 of the 5 tracks it counts and 4 would be removed").map { "[engine] $it" }
        val all = written.values.flatten() + said().map { "[engine] Jazz: error: $it" } + engine
        assertUnnamed(all)
        // One at a time too, and cut anywhere, as a long error is.
        all.forEach { assertUnnamed(listOf(it)) }
        for (n in 9..40) assertUnnamed(listOf("[engine] " + "Jazz: error: plugin.mariorossi.it Mario's lists".take(n), "[engine] " + "Jazz: error: Mario's lists".take(n), "[engine] " + "Jazz: x $mario".take(n)), "mario")
        // The lines themselves are there: a report without them would prove nothing.
        assertEquals(all.size, reports(all).getValue("community").substringAfter("\nLog:\n").lines().size)
        assertTrue(reports(all).getValue("community").contains("plugin [a plugin] playlist ok 120 ms"))
        // The person's own automations are told which plugin it was.
        val own = PrivateData.of(env, own = true).clean(all.joinToString("\n"))
        assertTrue(own, "plugin $mario playlist ok 120 ms" in own && "Mario's lists gave 3 of the 5 tracks" in own)
    }

    @Test fun everyLineOfThePluginsCodeIsInTheTestAbove() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "android/core").isDirectory }
        val app = File(root, "android/app/src/main/java/com/xlollx/songport")
        val files = File(root, "android/core/src/main/kotlin/com/xlollx/songport/plugins").listFiles { f -> f.extension == "kt" }!!.toList() +
            File(app, "plugins").listFiles { f -> f.extension == "kt" }!! + File(app, "sync/LinkResolver.kt") + File(root, "server/src/main/kotlin/com/xlollx/songport/server/PluginsWeb.kt")
        val call = Regex("""\blog\((?:ctx, )?(?:"([\w-]+)", )?("(?:[^"\\]|\\.)*"|it)\)""")
        val found = files.filter { it.isFile }.flatMap { f ->
            val text = f.readText()
            // LinkResolver's other lines are about links nobody gave to a plugin.
            val part = if (f.name == "LinkResolver.kt") text.substringAfter("fun byPlugin").substringBefore("private suspend fun own") else text
            call.findAll(part).map { it.groupValues[2] }.filter { it != "it" }.toList().also { calls ->
                assertEquals("a log line of ${f.name} this test cannot read", Regex("""(?<!fun )(?<!PluginReports\.)\blog\((?!\))""").findAll(part).count(), calls.size + Regex("""\blog\("Plugins", it\)""").findAll(part).count())
            }
        }.toSet()
        assertEquals(written.keys, found)
    }

    @Test fun realCallsAndRealRuns() = runBlocking {
        add(base = server.url("/v1").toString())
        val dst = MemoryService("mdst").apply { lists["t"] = mutableListOf() }
        Providers.testDoubles = listOf(dst)
        val job = SyncJob(id = "j", name = "Jazz", source = PlaylistRef("plugin.$mario", "jazz", "Jazz"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = true)
        env.store.upsertJob(job)
        val source = Providers.byId("plugin.$mario")!!
        val answers = listOf(
            MockResponse().setBody("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [{"id": "1", "title": "A", "artists": ["B"]}]}"""),
            MockResponse().setResponseCode(404).setBody("""{"error": {"message": "Mario's lists has no such playlist"}}"""),
            MockResponse().setBody("not json"),
            MockResponse().setResponseCode(302).setHeader("Location", "https://www.mariorossi.it/"),
        ) + List(5) { MockResponse().setResponseCode(503) }
        fun run() = runBlocking { runCatching { SyncEngine(env).run(job) }.getOrNull()?.error?.let { env.log("engine", "Jazz: $it") } }
        for (a in answers) { answer = { a.clone() }; run() }
        store.setGranted(mario, setOf(Capability.LINKS)); run()
        store.setEnabled(mario, false); run()
        try { source.playlists(env) } catch (e: ProviderException) { env.log("link", "web plugin: ${e.message}") }
        PluginsSwitch.force = false; run(); PluginsSwitch.force = true
        assertTrue(env.logs.joinToString("\n"), env.logs.count { "Mario's lists" in it } > 5 && env.logs.count { mario in it } > 5)
        val logs = env.logs.toList()
        assertUnnamed(logs)
        // Removed since, which is when somebody reports it: the log still has its lines.
        store.remove(mario); run()
        assertUnnamed(logs + env.logs)
        // Another one in its place, of the same id.
        add(name = "Lists of the Rossi family", base = "https://rossi-family.example.net/v1")
        assertUnnamed(logs + "[engine] Lists of the Rossi family: HTTP 500")
        PluginStore(File(env.dataDir, "plugins"), env.tokens).remove(mario)
        assertUnnamed(logs + "[engine] Lists of the Rossi family: HTTP 500 at rossi-family.example.net")
    }

    @Test fun aPluginOfTheListIsNamed() {
        add("org.example.songs", "Songs by year", "https://songs.example.org/v1", listed = true)
        reports(listOf("[Plugins] plugin org.example.songs playlist ok 9 ms", "[engine] Songs by year: HTTP 500")).forEach { (which, t) ->
            assertTrue("$which\n$t", "plugin org.example.songs playlist ok" in t && "Songs by year: HTTP 500" in t)
        }
        // It is in the log of one called by the same word, too.
        env.store.upsertJob(SyncJob(id = "s", name = "Songs", source = PlaylistRef("plugin.org.example.songs", "2024", "Songs of 2024"), target = PlaylistRef("mdst", "t", "t")))
        reports(listOf("[Plugins] org.example.songs: changed by the plugin list")).forEach { (which, t) -> assertTrue("$which\n$t", "org.example.songs: changed" in t) }
        // One a backup says is of the list is not, until the list says so.
        store.restore(listOf(SavedPlugin(mario, manifest(mario, "Mario's lists").toJson(), "https://plugin.mariorossi.it/v1", listed = true, setOf("playlists"), enabled = true)), policy)
        assertUnnamed(said().map { "[engine] Jazz: $it" })
    }

    /** A plugin on the person's own server: its address is one of theirs, for their automations too. */
    @Test fun theirOwnServerIsHiddenEverywhere() {
        add("org.example.shelf", "Shelf", "https://dischi.casa-rossi.net/v1", listed = true, self = true)
        val lines = listOf("[engine] Jazz: Shelf: Failed to connect to dischi.casa-rossi.net/93.41.12.7:443", "[engine] Jazz: Shelf: dischi.casa-rossi.net")
        assertUnnamed(lines)
        val own = PrivateData.of(env, own = true).clean(lines.joinToString("\n"))
        assertFalse(own, "rossi" in own)
    }

    /** A sync of a backup whose plugin never came here, and a plugin called by a word of the log. */
    @Test fun namesThatAreNotInstalledOrAreWords() {
        env.store.upsertJob(SyncJob(id = "j", name = "Jazz", source = PlaylistRef("plugin.$mario", "jazz", "Jazz"), target = PlaylistRef("mdst", "t", "t")))
        assertUnnamed(listOf("[engine] Unknown service: plugin.$mario", "[engine] plugins24_call_off($mario)", "[tokens] plugin:$mario"))
        add("it.verdi.radio", "Radio", "https://verdi.example.net/v1")
        val t = reports(listOf("[engine] Radio: HTTP 500", "[radio] radio: 3 songs added")).getValue("diagnostics")
        assertTrue(t, "[engine] [a plugin]: HTTP 500" in t && "[radio] radio: 3 songs added" in t)
    }

    /** A word of very many pieces, as a broken answer may have: it neither ends the stack nor keeps the report waiting. */
    @Test(timeout = 60_000) fun aVeryLongIdIsGoneThroughToo() {
        val long = "a" + ".b".repeat(200_000)
        for (of in listOf(AddedPlugins(), AddedPlugins(added = listOf(AddedPlugins.Named(mario, "Mario's lists", "https://plugin.mariorossi.it/v1")))))
            for (lead in listOf("plugin.", "plugin:", "plugin ")) assertTrue(lead, of.hide("$lead$long: HTTP 500").endsWith(": HTTP 500"))
    }

    @Test fun withoutPluginsNothingChanges() {
        val lines = listOf("[engine] Jazz: 3 songs added", "[sync] plugin 2.4.0 (240)", "[engine] web plugin", "[engine] plugin.yml", "[engine] Apple Music: HTTP 500")
        assertEquals(lines.map { "2026-12-22 09:00:00 $it" }, reports(lines).getValue("diagnostics").lines())
    }
}
