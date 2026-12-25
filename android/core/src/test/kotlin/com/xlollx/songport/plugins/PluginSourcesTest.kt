package com.xlollx.songport.plugins

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A web plugin as what a sync reads from: whole or not at all, never a target, never in the way of Trackhop's own services. */
class PluginSourcesTest {
    private val env = ContractEnv()
    private val answers = HashMap<String, String>()
    private val asked = mutableListOf<String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath.removePrefix("/v1/")
                asked += path
                return answers[path]?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404).setBody("""{"error": {"message": "No such playlist"}}""")
            }
        }
        start()
    }
    private val base = server.url("/v1").toString()
    private val store = PluginStore(java.io.File(env.dataDir, "plugins"), env.tokens)
    private val policy = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.4.0")
    private val id = "plugin.org.example.music"

    init {
        PluginsSwitch.force = true
        val web = WebPlugins(store, policy, PluginNet.forTests())
        val sources = PluginSources(store, web, policy)
        Providers.pluginSources = { sources }
        store.install(PluginInstaller.Candidate(WebManifests.of(patterns = """["https://music.example.org/p/*", "https://open.spotify.com/*"]"""), base, listed = true), setOf(Capability.PLAYLISTS, Capability.LINKS))
    }

    @After fun tearDown() {
        server.shutdown()
        PluginsSwitch.force = null
        Providers.pluginSources = null
        Providers.testDoubles = emptyList()
        env.dataDir.deleteRecursively()
    }

    private fun track(n: Int) = """{"id": "t$n", "title": "Song $n", "artists": ["Band"], "durationMs": 200000}"""
    private fun page(vararg tracks: String, next: String? = null) =
        """{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [${tracks.joinToString(",")}]${next?.let { ""","next": "$it"""" } ?: ""}}"""

    private suspend fun failure(block: suspend () -> Unit): String {
        try { block() } catch (e: ProviderException) { return e.message!! }
        fail("expected a failure"); return ""
    }

    @Test fun aSyncReadsAPluginAndNeverRemovesOnAHalfReadPlaylist() = runBlocking {
        val dst = MemoryService("mdst")
        dst.lists["t"] = mutableListOf()
        dst.catalogue += (1..3).map { Track(id = "d$it", title = "Song $it", artists = listOf("Band"), durationMs = 200_000) }
        Providers.testDoubles = listOf(dst)
        answers["playlist/jazz.json"] = page(track(1), track(2), next = "playlist/jazz-2.json")
        answers["playlist/jazz-2.json"] = page(track(3))
        val job = SyncJob(id = "j", name = "Jazz", source = PlaylistRef(id, "jazz", "Jazz"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = true)
        env.store.upsertJob(job)
        SyncEngine(env).run(job)
        assertEquals(listOf("d1", "d2", "d3"), dst.lists.getValue("t").map { it.id })
        // The second page cannot be read, in part or at all; the plugin is off; plugins are switched off: nothing is taken for removed.
        val whole = answers.getValue("playlist/jazz-2.json")
        val breaks = listOf<Pair<() -> Unit, () -> Unit>>(
            { answers["playlist/jazz-2.json"] = page("""{"id": "t3"}""") } to { answers["playlist/jazz-2.json"] = whole },
            { answers.remove("playlist/jazz-2.json"); Unit } to { answers["playlist/jazz-2.json"] = whole },
            { store.setEnabled("org.example.music", false) } to { store.setEnabled("org.example.music", true) },
            { PluginsSwitch.force = false } to { PluginsSwitch.force = true },
        )
        for ((breakIt, mend) in breaks) {
            breakIt()
            val report = SyncEngine(env).run(job)
            assertNotNull(report.toString(), report.error)
            assertEquals(3, dst.lists.getValue("t").size)
            mend()
        }
        answers["playlist/jazz-2.json"] = page()
        SyncEngine(env).run(job)
        assertEquals("a song really gone", listOf("d1", "d2"), dst.lists.getValue("t").map { it.id })
        assertFalse("no service was added for it", id in env.store.data.settings.connectors)
    }

    @Test fun trackhopsOwnServicesAlwaysWinALink() = runBlocking {
        answers["resolve"] = page(track(1))
        val sources = Providers.plugins()!!
        assertEquals(PlaylistLinks.Ref(id, "jazz"), sources.resolve(env, "Listen: https://music.example.org/p/jazz?utm=1"))
        // The plugin says it reads Spotify's links: a Spotify playlist is never sent to it...
        asked.clear()
        assertNull(sources.resolve(env, "https://open.spotify.com/playlist/37i9dQZF1DX0XUsuxWHRQd"))
        assertNull(sources.resolve(env, "https://elsewhere.example.org/p/jazz"))
        assertTrue(asked.toString(), asked.isEmpty())
        // ...unless the user picked the plugin and pasted it there.
        assertNotNull(sources.resolve(env, "https://open.spotify.com/playlist/37i9dQZF1DX0XUsuxWHRQd", only = id))
        // Links not allowed: not sent.
        store.setGranted("org.example.music", setOf(Capability.PLAYLISTS))
        assertNull(sources.resolve(env, "https://music.example.org/p/jazz"))
    }

    @Test fun offeredAsASourceOnlyWhileItCanBeRead() = runBlocking {
        val p = Providers.pluginSourcesOffered().single()
        assertEquals(id, p.id)
        assertEquals("Music", p.label(env))
        assertFalse(p.canWrite || p.requiresAuth || p.canCreatePlaylists)
        assertTrue("not a service", Providers.services().none { it.id == id } && Providers.connectors().none { it.id == id } && Providers.all().none { it.id == id })
        answers["playlists.json"] = """{"playlists": [{"id": "jazz", "name": "Jazz", "owned": true}]}"""
        assertFalse(p.playlists(env).single().ownedByMe)
        assertEquals("Music: HTTP 404: No such playlist", failure { p.tracks(env, "nothing") })
        store.setGranted("org.example.music", setOf(Capability.SEARCH))
        assertTrue(Providers.pluginSourcesOffered().isEmpty())
        assertEquals("plugins24_call_not_allowed(Music)", failure { p.tracks(env, "jazz") })
        store.remove("org.example.music")
        assertNotNull("its syncs keep a source that says why it stopped", Providers.byId(id))
        assertEquals("plugins24_call_off(org.example.music)", failure { p.tracks(env, "jazz") })
        PluginsSwitch.force = false
        assertNull(Providers.byId(id))
        assertTrue(Providers.pluginSourcesOffered().isEmpty())
    }
}
