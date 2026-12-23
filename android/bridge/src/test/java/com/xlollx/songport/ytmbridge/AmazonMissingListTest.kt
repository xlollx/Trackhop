package com.xlollx.songport.ytmbridge

import android.app.Application
import okhttp3.mockwebserver.MockResponse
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
 * An answer of Amazon without the list asked for is an error, never an empty list: a sync would take
 * every album, artist or song it held for removed. A list that is there and empty stays empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class AmazonMissingListTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var amazon: AmazonClient

    @Before fun setUp() {
        BridgeMock.start()
        BridgeMock.fixed = { r ->
            if (r.getHeader(BridgeMock.ORIGINAL_HOST) == "music.amazon.it" && r.requestUrl!!.encodedPath == "/") MockResponse().setBody("""<html><script>
                amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1CUSTOMER","deviceId":"1","deviceType":"A16ZV8BU3SN1N3","csrf":{"token":"t","ts":1,"rnd":"2"}};
                </script></html>""") else null
        }
        app = RuntimeEnvironment.getApplication()
        AmazonSession.save(app, "session-id=262-1234567-7654321; at-main=Atza|" + "x".repeat(40), "music.amazon.it", null)
        AmazonClient.forgetConfig()
        amazon = AmazonClient(app)
    }

    @After fun tearDown() { BridgeMock.stop(); AmazonSession.clear(app) }

    private class Listing(val name: String, val read: (AmazonClient) -> Int, val answer: (String) -> String)

    private val listings = listOf(
        Listing("playlists", { it.libraryPlaylists().size }) { """{"data":{"user":{"id":"U1","playlists":$it}}}""" },
        Listing("tracks", { it.playlistTracks("PL1").size }) { """{"data":{"playlist":{"id":"PL1","title":"T","tracks":$it}}}""" },
        Listing("saved albums", { it.savedAlbums().size }) { """{"data":{"user":{"id":"U1","likedAlbums":$it}}}""" },
        Listing("followed artists", { it.followedArtists().size }) { """{"data":{"user":{"id":"U1","likedArtists":$it}}}""" },
        Listing("purchased music", { it.purchasedTracks().size }) { """{"data":{"user":{"id":"U1","purchased":$it}}}""" },
    )

    private fun refused(l: Listing, body: String) {
        BridgeMock.answer(body)
        try {
            val n = l.read(amazon)
            fail("${l.name}: read as $n entries: $body")
        } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("no ") && e.message!!.contains("in the answer")) }
    }

    @Test fun anAnswerWithoutTheListIsAnError() = listings.forEach { l ->
        refused(l, l.answer("null"))
        refused(l, l.answer("""{"pageInfo":{"hasNextPage":false}}"""))
        refused(l, """{"data":{"user":{"id":"U1"},"playlist":{"id":"PL1","title":"T"}}}""")
    }

    @Test fun whatAmazonSaysOfItIsInTheError() {
        BridgeMock.answer("""{"data":{"user":{"id":"U1","likedArtists":null}},"errors":[{"message":"Downstream failed","extensions":{"code":"SERVICE_ERROR"}}]}""")
        try { amazon.followedArtists(); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("SERVICE_ERROR")) }
    }

    @Test fun aListThatIsEmptyStaysEmpty() = listings.forEach { l ->
        BridgeMock.answer(l.answer("""{"edges":[],"pageInfo":{"hasNextPage":false}}"""))
        assertEquals(l.name, 0, l.read(amazon))
    }

    /** The second page fails: half a list would take the other half for removed. */
    @Test fun aLaterPageWithoutTheListIsAnErrorToo() {
        BridgeMock.answer("""{"data":{"user":{"id":"U1","likedArtists":{"edges":[{"node":{"id":"A1","name":"One","__typename":"Artist"}}],"pageInfo":{"hasNextPage":true,"token":"t2"}}}}}""")
        BridgeMock.answer("""{"data":{"user":{"id":"U1","likedArtists":null}}}""")
        try { fail("read ${amazon.followedArtists().size}") } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("followed artists")) }
    }

    @Test fun theOlderSkillPlayerToo() {
        fun refusedPage(json: String) = try { AmazonSkillClient.listed(parseJson(json), "playlist"); fail(json) } catch (e: BridgeException) { /* as it should */ }
        refusedPage("""{"methods":[]}""")
        refusedPage("""{"methods":[{"interface":"TemplateListInterface.v1_0.CreateAndBindTemplateMethod","template":{"interface":"MessageTemplateInterface.v1_0.MessageTemplate","header":"We're Sorry","message":"Something went wrong"}}]}""")
        AmazonSkillClient.listed(parseJson("""{"methods":[{"interface":"TemplateListInterface.v1_0.BindTemplateMethod","template":{"widgets":[{"items":[]}]}}]}"""), "playlist")
        AmazonSkillClient.listed(parseJson("""{"methods":[{"interface":"TemplateListInterface.v1_0.BindTemplateMethod","template":{"widgets":[]}}]}"""), "playlist")
    }
}
