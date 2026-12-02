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
 * Tunefind's signed-in extras against a local mock server. The shapes (api-request/me, user/me
 * with tabs.user-follows and tabs.songs-user-favorites, media-details with songs and children)
 * are those of a user's capture, names only: every name and value here is invented.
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

    private val me = """{"authenticated":true,"userName":"tester"}"""
    private fun follows(vararg slugs: String) = """{"user":{"username":"tester"},"tabs":{"user-follows":{"media":[${slugs.joinToString(",") { """{"id":1,"type":"media","slug":"$it","title":"T $it","imageUrl":"x","rank":1}""" }}],"sections":[]}}}"""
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

    @Test fun favouritesAreReadFromTheUserPageInOneCall() {
        BridgeMock.answer("""{"user":{"username":"tester"},"tabs":{"songs-user-favorites":[${song(1, "One")},{"song":${song(2, "Two")}},${song(2, "Two")}]}}""")
        val t = c.favourites()
        assertEquals(listOf("1", "2"), t.map { it.id })
        assertEquals(listOf("https://open.spotify.com/track/x1"), t[0].links)
        assertEquals(1, BridgeMock.calls.size)
        val u = BridgeMock.calls[0].requestUrl!!
        assertEquals("/user/me", u.encodedPath)
        assertEquals("routes/user.me", u.queryParameter("_data"))
    }

    @Test fun noFavouritesIsSaid() {
        BridgeMock.answer("""{"user":{"username":"tester"},"tabs":{"songs-user-favorites":[]}}""")
        try { c.favourites(); fail() } catch (e: BridgeException) { assertEquals(TunefindWebClient.NO_FAVOURITES, e.message) }
    }

    @Test fun newSongsAreThoseOfTheLatestEpisodes() {
        BridgeMock.answer(follows("show/ember-harbor", "/movie/a-film"))
        BridgeMock.answer("""{"apiData":{"songs":[],"children":[{"slug":"show/ember-harbor/season-1/1"},{"slug":"show/ember-harbor/season-1/2"},{"slug":"show/ember-harbor/season-1/3"}]}}""")
        BridgeMock.answer("""{"apiData":{"songs":[${song(12, "Old")}]}}""")
        BridgeMock.answer("""{"apiData":{"songs":[${song(13, "New")}]}}""")
        BridgeMock.answer("""{"apiData":{"songs":[${song(20, "Film song")}]}}""")
        val t = c.newSongs()
        assertEquals(listOf("12", "13", "20"), t.map { it.id })
        // The two latest episodes of the show, then the film's own songs.
        assertEquals(listOf("show/ember-harbor/season-1/2", "show/ember-harbor/season-1/3", "movie/a-film"), BridgeMock.calls.drop(2).map { it.requestUrl!!.queryParameter("slug") })
    }

    @Test fun noFollowedTitlesIsSaidNotGuessed() {
        BridgeMock.answer("""{"user":{"username":"tester"},"tabs":{"user-follows":{"media":[],"sections":[]}}}""")
        try { c.newSongs(); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("no followed titles")) }
    }

    @Test fun anExpiredSessionAsksToSignInAgain() {
        BridgeMock.answer("{}", 401)
        try { c.favourites(); fail() } catch (e: BridgeException) { assertEquals(TunefindWebClient.EXPIRED, e.message) }
    }
}
