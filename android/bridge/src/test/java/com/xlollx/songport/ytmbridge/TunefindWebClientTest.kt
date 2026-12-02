package com.xlollx.songport.ytmbridge

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Tunefind's signed-in extras against a local mock server. The shapes (me, media-details with
 * songs and children, personalized with songFavorites) are those of a user's capture, names
 * only: every name and value here is invented, and the answers that carry the followed titles
 * are a guess the client is tolerant about (see [TunefindWebClient.TITLE_LISTS]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class TunefindWebClientTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var c: TunefindWebClient

    @Before fun setUp() {
        BridgeMock.start()
        TunefindWebClient.gapMs = 0
        app = RuntimeEnvironment.getApplication()
        TunefindBridge.keep(app, "sid=abc123; theme=dark")
        c = TunefindWebClient(app)
    }

    @After fun tearDown() { BridgeMock.stop(); TunefindBridge.session.clear(app) }

    private val me = """{"authenticated":true,"userName":"tester","followedTitles":[{"slug":"ember-harbor","name":"Ember Harbor"},{"title":{"slug":"night-ferry","name":"Night Ferry"}},{"name":"no slug"}]}"""
    private fun song(id: Int, name: String) = """{"id":$id,"name":"$name","artists":[{"name":"Artist $id"}],"durationMs":${id * 1000},"storeLinks":[{"store":"spotify","url":"https://open.spotify.com/track/x$id"}]}"""

    @Test fun theSessionIsCheckedAndNamed() {
        BridgeMock.answer(me)
        assertEquals("tester", c.probe())
        val r = BridgeMock.calls[0]
        assertEquals("/api-request/me", r.requestUrl!!.encodedPath)
        assertEquals("sid=abc123; theme=dark", r.getHeader("Cookie"))
    }

    @Test fun aVisitorIsNotSignedIn() {
        BridgeMock.answer("""{"authenticated":false}""")
        try { c.probe(); fail() } catch (e: BridgeException) { assertEquals(TunefindWebClient.EXPIRED, e.message) }
    }

    @Test fun favouritesAreCollectedFromEachFollowedTitleOnceEach() {
        BridgeMock.answer(me)
        BridgeMock.answer("""{"titleFollow":true,"songFavorites":[${song(1, "One")},{"song":${song(2, "Two")}}],"songVotes":[]}""")
        BridgeMock.answer("""{"titleFollow":true,"songFavorites":[${song(2, "Two")},${song(3, "Three")}]}""")
        val t = c.favourites()
        assertEquals(listOf("1", "2", "3"), t.map { it.id })
        assertEquals(listOf("https://open.spotify.com/track/x1"), t[0].links)
        assertEquals("/api-request/media-details/personalized", BridgeMock.calls[1].requestUrl!!.encodedPath)
        assertEquals("ember-harbor", BridgeMock.calls[1].requestUrl!!.queryParameter("slug"))
        assertEquals("night-ferry", BridgeMock.calls[2].requestUrl!!.queryParameter("slug"))
    }

    @Test fun newSongsAreThoseOfTheLatestEpisodes() {
        BridgeMock.answer("""{"authenticated":true,"follows":[{"slug":"ember-harbor"},{"slug":"a-film"}]}""")
        BridgeMock.answer("""{"apiData":{"songs":[],"children":[{"slug":"ember-harbor/s1/1"},{"slug":"ember-harbor/s1/2"},{"slug":"ember-harbor/s1/3"}]}}""")
        BridgeMock.answer("""{"apiData":{"songs":[${song(12, "Old")}]}}""")
        BridgeMock.answer("""{"apiData":{"songs":[${song(13, "New")}]}}""")
        BridgeMock.answer("""{"apiData":{"songs":[${song(20, "Film song")}]}}""")
        val t = c.newSongs()
        assertEquals(listOf("12", "13", "20"), t.map { it.id })
        // The two latest episodes of the show, then the film's own songs.
        assertEquals(listOf("ember-harbor/s1/2", "ember-harbor/s1/3", "a-film"), BridgeMock.calls.drop(2).map { it.requestUrl!!.queryParameter("slug") })
    }

    @Test fun noFollowedTitlesIsSaidNotGuessed() {
        BridgeMock.answer("""{"authenticated":true}""")
        try { c.favourites(); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("no followed titles")) }
    }

    @Test fun anExpiredSessionAsksToSignInAgain() {
        BridgeMock.answer("{}", 401)
        try { c.favourites(); fail() } catch (e: BridgeException) { assertEquals(TunefindWebClient.EXPIRED, e.message) }
    }
}
