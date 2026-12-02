package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tunefind pages: the shapes of a user's capture (apiData with songs, storeLinks, children), values invented. */
class TunefindPublicTest {
    private fun text(name: String) = javaClass.getResource("/tunefind/$name.json")!!.readText()
    private fun ref(s: String) = PlaylistLinks.parse(s)

    @Test fun anEpisodeListsItsSongsWithTheirStoreLinks() {
        val data = TunefindPublic.apiDataIn(text("episode"))
        val songs = TunefindPublic.songsOf(data)
        // The nameless entry is left out.
        assertEquals(listOf("Amber Lantern", "Velvet & Nebula", "No Id Song"), songs.map { it.title })
        val first = songs[0]
        assertEquals("1001", first.id)
        assertEquals(listOf("Cobalt Raven"), first.artists)
        assertEquals(201_000L, first.durationMs)
        assertEquals(3, first.links.size)
        assertEquals(listOf("Quartz Willow", "Mint Fox"), songs[1].artists)
        assertEquals("tf:no id song|solo act", songs[2].id)
        assertEquals("Pilot of Ember Harbor", TunefindPublic.playlistOf(data, "show/4242/season-1/77").name)
        assertEquals(3, TunefindPublic.playlistOf(data, "show/4242/season-1/77").trackCount)
    }

    @Test fun theRemixContextInThePageIsFoundWithoutTheRoutesName() {
        val html = """<html><script>window.__remixContext = {"state":{"loaderData":{"routes/movie.${'$'}id":{"apiData":{"name":"A \"Film\" {x}","songs":[{"name":"S","artists":[]}]}}}}};</script></html>"""
        val data = TunefindPublic.apiDataIn(html)
        assertEquals("A \"Film\" {x}", TunefindPublic.nameOf(data, "movie/1"))
        assertEquals(listOf("S"), TunefindPublic.songsOf(data).map { it.title })
        assertNull(TunefindPublic.apiDataIn("<html>no data</html>"))
    }

    @Test fun aShowPointsAtItsSeasonsAndOnlyItsOwn() {
        val data = TunefindPublic.apiDataIn(text("show"))
        assertTrue(TunefindPublic.songsOf(data).isEmpty())
        assertEquals(listOf("show/4242/season-1", "show/4242/season-2"), TunefindPublic.childPaths(data, "show/4242"))
        assertEquals("Ember Harbor", TunefindPublic.nameOf(data, "show/4242"))
    }

    @Test fun linksOfTunefindAreRecognised() {
        assertEquals(PlaylistLinks.Ref("tunefind", "show/4242/season-2/77"), ref("https://www.tunefind.com/show/4242/season-2/77?utm=x"))
        assertEquals(PlaylistLinks.Ref("tunefind", "movie/55-some-film"), ref("tunefind.com/movie/55-some-film"))
        assertEquals(PlaylistLinks.Ref("tunefind", "game/12"), ref("https://www.tunefind.com/game/12/"))
        assertNull(ref("https://www.tunefind.com/api-request/search?q=x"))
        assertNull(ref("https://www.tunefind.com/trending"))
        assertEquals("https://www.tunefind.com/show/4242", PlaylistLinks.webUrl("tunefind", "show/4242"))
        assertEquals("show/4242/season-2/77", TunefindPublic.pathOf("https://www.tunefind.com/show/4242/season-2/77?x=1"))
        assertNull(TunefindPublic.pathOf("https://www.tunefind.com/api-request/me"))
    }

    // ---- the store links as a match hint ----

    /** A destination that knows songs by id, as Spotify's track lookup does. */
    private class Catalogue(service: String, private val byId: Map<String, Track>) : MemoryService(service) {
        val asked = ArrayList<String>()
        override suspend fun track(ctx: Env, trackId: String): Track? { asked += trackId; return byId[trackId] }
    }

    private fun plan(dst: Catalogue, vararg songs: Track): com.xlollx.songport.model.SyncPlan = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc")
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = songs.toMutableList()
        dst.lists["t"] = mutableListOf()
        val job = SyncJob(id = "job-" + System.nanoTime(), name = "t", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef(dst.serviceId, "t", "t"))
            .also { env.store.upsertJob(it) }
        SyncEngine(env).plan(job, createTarget = false, interactive = true)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun aStoreLinkOfTheDestinationIsTheMatchWhateverTheTitleSays() {
        // Titled differently on Spotify (a live take's name): the id from the link decides.
        val theirs = Track(id = "7aBcD3eFgH1jK2lMn4oPqR", title = "Amber Lantern (Radio Edit)", artists = listOf("Cobalt Raven"), durationMs = 190_000, uri = "spotify:track:7aBcD3eFgH1jK2lMn4oPqR")
        val dst = Catalogue("spotify", mapOf(theirs.id to theirs))
        val song = Track(id = "1001", title = "Amber Lantern", artists = listOf("Cobalt Raven"), durationMs = 201_000,
            links = listOf("https://example.test/buy/1001", "https://open.spotify.com/track/7aBcD3eFgH1jK2lMn4oPqR"))
        val plan = plan(dst, song)
        assertEquals(listOf(theirs.id), plan.toAdd.map { it.id })
        assertTrue(plan.unmatched.isEmpty())
        assertEquals(listOf(theirs.id), dst.asked)
    }

    @Test fun aLinkOfAnotherServiceOrAnUnknownIdFallsBackToTheNormalSearch() {
        val found = Track(id = "d1", title = "Amber Lantern", artists = listOf("Cobalt Raven"), durationMs = 201_000)
        val dst = Catalogue("spotify", emptyMap()).also { it.catalogue += found }
        val appleOnly = Track(id = "1", title = "Amber Lantern", artists = listOf("Cobalt Raven"), durationMs = 201_000, links = listOf("https://music.apple.com/us/album/x/1?i=2"))
        assertEquals(listOf("d1"), plan(dst, appleOnly).toAdd.map { it.id })
        assertTrue(dst.asked.isEmpty())
        // A Spotify link whose id the service does not know: asked once, then the search finds it.
        val stale = appleOnly.copy(links = listOf("https://open.spotify.com/track/gone"))
        val dst2 = Catalogue("spotify", emptyMap()).also { it.catalogue += found }
        assertEquals(listOf("d1"), plan(dst2, stale).toAdd.map { it.id })
        assertEquals(listOf("gone"), dst2.asked)
        assertNotNull(stale.links)
    }
}
