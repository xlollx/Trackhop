package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.json
import com.xlollx.songport.plugins.PluginRegistry
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.providers.Providers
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
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * Desktop, Docker and the Microsoft Store's package after the update, as whoever has Trackhop today
 * finds them: the same services in the same order, the state written by 2.4.6 untouched, and not a
 * word about plugins while they are switched off (PluginsSwitch). The app's side: InvisibleUpdateTest.
 */
class InvisiblePluginsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val saved = File("../android/core/src/test/resources/invisible/store-2.4.6.json").readText()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        showPlugins(false)
        installServerConnectors()
        val data = tmp.newFolder("data")
        File(data, "store.json").writeText(saved)
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() {
        server.stop(0)
        showPlugins(null)
        installServerConnectors()
        Providers.configure(emptyMap(), emptyMap(), emptyList())
    }

    private fun get(path: String, auth: String = basic) =
        client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private val official = listOf(
        "spotify", "youtube", "tidal", "ibroadcast", "deezer", "jamendo", "audius", "subsonic", "koel", "funkwhale", "synology", "jellyfin",
        "emby", "plex", "lyrion", "mopidy", "kodi", "maloja", "lastfm", "librefm", "listenbrainz", "albums1001", "osu", "beatsaber", "clonehero",
        "kkbox", "radio", "csv", "charts", "shazam", "playlisturl",
    )
    private val all = listOf(
        "spotify", "spotify_bridge", "apple_bridge", "youtube", "ytm", "tidal", "ibroadcast", "deezer", "deezer_bridge", "jamendo", "audius", "liveone_web",
        "anghami_web", "qobuz_web", "gaana_web", "audiomack_web", "amazon", "soundcloud", "tunefind_web",
    ) + official.dropWhile { it != "subsonic" }.flatMap { if (it == "radio") listOf(it, "yandex_music") else listOf(it) } + listOf("netease", "anghami", "qqmusic", "jiosaavn", "gaana", "tunefind")

    @Test fun everyPackageOffersTheSameServicesAsBefore() {
        assertEquals("Desktop and Docker", all, Providers.services().map { it.serviceId })
        installServerConnectors(officialOnly = true)
        assertEquals("Microsoft Store", official, Providers.services().map { it.serviceId })
    }

    @Test fun theSavedStateIsReadAndWrittenAsItWas() {
        val before = json.decodeFromString<StoreData>(saved)
        assertNull(env.store.damagedCopy)
        assertNull(env.store.readLenientlyCopy)
        assertEquals(before.jobs, env.store.data.jobs)
        assertEquals(before.settings, env.store.data.settings)
        assertEquals(before.matchCache, env.store.data.matchCache)
        assertEquals(before.settings.connectors.filter { it.substringBefore('@') in all }, Providers.connectors().map { it.id })
        assertEquals(200, get("/settings").statusCode())
        env.store.flush()
        val after = json.decodeFromString<StoreData>(File(env.dataDir, "store.json").readText())
        assertEquals(before.jobs, after.jobs)
        assertEquals(before.settings, after.settings)
        assertFalse("nothing made for plugins", File(env.dataDir, "plugins").exists() || File(env.dataDir, "plugin-registry").exists())
    }

    /** The registry's key is in this build: pages, API and scheduler still turn to no list, with a plugin file left there too. */
    @Test fun theListIsNeverAskedFor() {
        assertTrue(PluginRegistry.keys().isNotEmpty())
        assertFalse(PluginsSwitch.shown)
        val installed = File(env.dataDir, "plugins/installed.json").also { it.parentFile.mkdirs() }
        val text = """{"plugins":[{"id":"org.trackhop.community","enabled":true}]}"""
        installed.writeText(text)
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val before = Http.onRequest
        Http.onRequest = { asked += it; throw java.io.IOException("no network in this test") }
        try {
            for (path in listOf("/", "/settings", "/settings/plugins", "/log", "/syncs/new")) get(path)
            get("/api/v1/plugins", "Bearer ${Api.newToken(env)}")
            kotlinx.coroutines.runBlocking { Runner(env).tick(System.currentTimeMillis(), {}, {}) }
            Thread.sleep(1_000)
        } finally { Http.onRequest = before }
        assertEquals(emptyList<String>(), asked.filter { it.endsWith("github.io") || it.contains("trackhop") || it.contains("supabase") })
        assertEquals(text, installed.readText())
        assertFalse(File(env.dataDir, "plugin-registry").exists())
    }

    /** A token that may only read gets the same "not found" as anywhere else, not a refusal that says there is something. */
    @Test fun aReadOnlyTokenIsNotToldThatReportsExist() {
        val token = Api.newToken(env, setOf(Scopes.READ))
        for (path in listOf("community", "community/K7QM2XFD", "community/draft", "plugins", "plugins/org.example.home")) {
            val other = path.replaceBefore('/', "nothing-here", "nothing-here")
            val (none, it) = get("/api/v1/$other", "Bearer $token") to get("/api/v1/$path", "Bearer $token")
            assertEquals(path, 404, it.statusCode())
            assertEquals(path, none.body().replace("nothing-here", path.substringBefore('/')), it.body())
        }
    }

    @Test fun nothingSaysThereArePlugins() {
        val token = Api.newToken(env)
        assertFalse(get("/settings").body().contains("plugin", ignoreCase = true))
        assertFalse("nor the set-up's file", get("/tools/config?download=1").body().contains("plugin", ignoreCase = true))
        assertFalse(get("/syncs/new").body().contains("plugin", ignoreCase = true))
        val unknown = get("/settings/nothing-here")
        assertEquals(unknown.statusCode(), get("/settings/plugins").statusCode())
        assertEquals(unknown.body(), get("/settings/plugins").body())
        val api = get("/api/v1/plugins", "Bearer $token")
        val none = get("/api/v1/nothing-here", "Bearer $token")
        assertEquals(none.statusCode(), api.statusCode())
        assertEquals(none.body().replace("nothing-here", "plugins"), api.body())
        assertTrue(ApiDocs.CALLS.none { it.path.startsWith("/plugins") || it.path.startsWith("/community") })
        assertTrue(Cli.COMMANDS.none { it.name == "plugins" || it.name == "community" } && "--no-log" !in Cli.OPTIONS)
        // Trackhop Community, built in: not a word of it either.
        for (page in listOf("/settings", "/log", "/")) assertFalse(page, get(page).body().contains("community", ignoreCase = true))
        // Its addresses answer word for word as any that does not exist.
        for (page in listOf("community", "community/what", "community/sent", "community/remove")) {
            val other = get("/settings/plugins/" + page.replace("community", "nothing-here"))
            assertEquals(other.statusCode(), get("/settings/plugins/$page").statusCode())
            assertEquals(other.body().replace("nothing-here", "community"), get("/settings/plugins/$page").body())
        }
        assertEquals(none.body().replace("nothing-here", "community"), get("/api/v1/community", "Bearer $token").body())
        val err = ByteArrayOutputStream()
        assertEquals(2, Cli.run(listOf("--url", base, "--token", token, "plugins"), emptyMap(), PrintStream(ByteArrayOutputStream()), PrintStream(err)) { tmp.root })
        assertTrue(err.toString(), err.toString().contains("unknown command \"plugins\""))
    }

    /** The day plugins are on: the page opens without its list too, and says why it is empty. The Microsoft Store's package has it too, with the stores' list. */
    @Test fun withPluginsOnAndNoConnectionThePageSaysSo() {
        showPlugins(true)
        val before = Http.onRequest
        Http.onRequest = { throw java.io.IOException("no network in this test") }
        try {
            val page = get("/settings/plugins")
            assertEquals(200, page.statusCode())
            assertTrue(page.body(), page.body().contains("The plugin list could not be reached."))
        } finally { Http.onRequest = before }
        showPlugins(null)
        installServerConnectors(officialOnly = true)
        assertTrue(PluginsSwitch.storeBuild)
        assertEquals(PluginsSwitch.ON, PluginsSwitch.shown)
        installServerConnectors()
        assertFalse(PluginsSwitch.storeBuild)
    }
}
