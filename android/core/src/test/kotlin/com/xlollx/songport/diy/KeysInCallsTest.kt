package com.xlollx.songport.diy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A key a site puts in the address or the body of its calls is never written down: there the guide stops. */
class KeysInCallsTest {
    private val api = "https://api.musicablu.example"
    private val home = "https://www.musicablu.example/library"
    private val key = "Zx81kQ07mPa93LsD20vb"
    private fun rows() = (1..6).joinToString(",") { """{"id":"pl77$it","name":"List number $it","trackCount":${10 + it}}""" }
    private fun found(url: String, body: String? = null): Finding = ListFinder().let { f ->
        f.add(GuideStep.PLAYLISTS, Captured(if (body == null) "GET" else "POST", url, emptySet(), body, 200, "application/json", """{"items":[${rows()}],"total":6}""", home))
        f.playlists()
    }

    @Test fun theGuideStopsAtAKey() {
        for (q in listOf("access_token=short-one-1", "token=$key", "auth_key=$key", "k=$key", "key=abcdefghijkl", "sid=0123456789", "x=3f2b9c1e-77aa-4d0e-9b1c-aa00bb11cc22", "state=%7B%22t%22%3A%22$key%22%7D"))
            assertEquals(q, "KEY", (found("$api/v2/playlists?limit=50&offset=0&$q") as? Finding.None)?.why?.name)
        assertEquals("KEY", (found("$api/v2/$key/playlists?limit=50") as? Finding.None)?.why?.name)
        assertEquals("KEY", (found("$api/graphql", """{"query":"query Mine { playlists { id } }","variables":{"session":"$key"}}""") as? Finding.None)?.why?.name)
        assertFalse(found("$api/v2/playlists?limit=50&offset=0") is Finding.None)
    }

    /** The user's number is told apart (me.1); an app's own number, a long word and a query's fingerprint are nobody's. */
    @Test fun whatIsNoKeyStays() {
        for (q in listOf("client_id=$key", "fields=playlistNameAndPictureAndTracks2", "sort=recently_updated", "app_version=3.120.0-beta", "country=IT")) {
            val f = found("$api/v2/playlists?limit=50&offset=0&$q")
            assertTrue("$q $f", f is Finding.Sure || f is Finding.Ask)
        }
        val f = found("$api/graphql", """{"operationName":"MyPlaylists","variables":{"userId":"28Zx81kQ07mPa93LsD20vb"},"extensions":{"persistedQuery":{"version":1,"sha256Hash":"9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0"}}}""")
        val l = (f as? Finding.Sure)?.list ?: (f as Finding.Ask).lists[0]
        assertEquals(mapOf("me.1" to "28Zx81kQ07mPa93LsD20vb"), l.local)
    }

    /** Nor does one in the page's own address come with the recipe. */
    @Test fun thePagesAddressCarriesNone() {
        val r = FakeSite.recipe
        fun list(c: ReadCall, local: Map<String, String> = emptyMap()) = FoundList(c, 1.0, emptyList(), 3, 3, emptySet(), null, FoundIn.ANSWER, local, emptyList(), "api.musicablu.example", c.map.fields, c.map.list, emptySet(), emptyList())
        fun start(page: String) = DiyGuide.recipe("Musica Blu", page, list(r.playlists, r.local), list(r.tracks), false)!!.site.start
        assertEquals("https://www.musicablu.example/user/anna/library", start("https://www.musicablu.example/user/anna/library?t=$key"))
        for (page in listOf("https://www.musicablu.example/s/$key/library", "https://www.musicablu.example/library#/$key")) assertFalse(page, key in start(page))
    }
}
