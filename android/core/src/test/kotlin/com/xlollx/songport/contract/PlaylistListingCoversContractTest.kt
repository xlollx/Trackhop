package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.AudiusProvider
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picture each connector lists with a playlist (Playlist.imageUrl), read from the listing it
 * already makes, for the picker's rows: recorded answers (made-up ids, addresses and tokens) in
 * resources/covers. On the personal servers the address carries no credential; the picture loader
 * signs the request (CoverAuth), checked here on the wire.
 */
class PlaylistListingCoversContractTest : ContractTest() {
    private fun fixture(name: String) = javaClass.getResource("/covers/$name")!!.readText()

    private fun server(id: String, url: String) =
        env.tokens.set(id, Tokens(accessToken = "server-token", userId = "user-1", userName = "me", extra = mapOf("url" to url)))

    @After fun forgetSigners() = CoverAuth.clear()

    /** Reads [url] as the picture loaders do, through the shared client (to the mock server). */
    private fun load(url: String) {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(200).setBody("img"))
        Http.client.newCall(CoverAuth.request(url)).execute().close()
    }

    @Test fun youTubeListsTheFrameWithoutBarsAndNoneForAnEmptyPlaylist() = runBlocking {
        BuildDefaults.values = mapOf("GOOGLE_CLIENT_ID" to "gcid.apps.googleusercontent.com")
        env.tokens.set("youtube", Tokens("YA1", "YR1", userId = "UCme", userName = "Me"))
        json(fixture("youtube-playlists.json"))
        val ls = YouTubeProvider().playlists(env)
        assertEquals("https://i.ytimg.com/vi/exampleVid01/mqdefault.jpg", ls[0].imageUrl)
        assertNull(ls[1].imageUrl)
        assertEquals("snippet,contentDetails,status", next().query("part"))
        noMoreRequests()
    }

    @Test fun jellyfinListsThePrimaryPictureWithItsTagAndSignsItsRead() = runBlocking {
        val p = JellyfinProvider()
        server(p.id, "https://jf.example.com")
        json(fixture("jellyfin-playlists.json"))
        val ls = p.playlists(env)
        val url = ls[0].imageUrl!!
        assertEquals("https://jf.example.com/Items/a1b2c3d4e5f60718293a4b5c6d7e8f90/Images/Primary?tag=5f1e2d3c4b5a69788796a5b4c3d2e1f0&maxWidth=600&maxHeight=600&quality=90", url)
        // No picture tag: no picture, the picker's own tile.
        assertNull(ls[1].imageUrl)
        assertFalse(url.contains("server-token"))
        next()
        load(url)
        val r = next()
        assertCall(r, "GET", "jf.example.com", "/Items/a1b2c3d4e5f60718293a4b5c6d7e8f90/Images/Primary")
        assertTrue(r.getHeader("Authorization")!!.contains("Token=\"server-token\""))
        assertNull(r.query("api_key"))
    }

    @Test fun embyListsItUnderItsOwnRootWithItsOwnHeaders() = runBlocking {
        val p = EmbyProvider()
        server(p.id, "https://emby.example.com")
        json(fixture("jellyfin-playlists.json"))
        val url = p.playlists(env)[0].imageUrl!!
        assertTrue(url, url.startsWith("https://emby.example.com/emby/Items/a1b2c3d4e5f60718293a4b5c6d7e8f90/Images/Primary?"))
        next()
        load(url)
        assertEquals("server-token", next().getHeader("X-Emby-Token"))
    }

    @Test fun subsonicListsGetCoverArtAndSignsItOnlyOnTheWire() = runBlocking {
        val p = SubsonicProvider()
        server(p.id, "https://nd.example.com")
        json(fixture("subsonic-playlists.json"))
        val ls = p.playlists(env)
        val url = ls[0].imageUrl!!
        assertEquals("https://nd.example.com/rest/getCoverArt?id=pl-3f6b1c2a-0d4e-4f5a-9b8c-7d6e5f4a3b2c_665b1a2c&size=600", url)
        // A server that names no cover art for it (older Subsonic): none.
        assertNull(ls[1].imageUrl)
        next()
        load(url)
        val r = next()
        assertCall(r, "GET", "nd.example.com", "/rest/getCoverArt")
        assertEquals("pl-3f6b1c2a-0d4e-4f5a-9b8c-7d6e5f4a3b2c_665b1a2c", r.query("id"))
        assertEquals("me", r.query("u"))
        assertTrue(r.query("t")!!.matches(Regex("[0-9a-f]{32}")))
        assertTrue(r.query("s")!!.isNotEmpty())
        assertEquals("Songport", r.query("c"))
        assertNull(r.query("p"))
    }

    @Test fun subsonicWithAnApiKeySendsTheKeyAlone() = runBlocking {
        val p = SubsonicProvider()
        env.tokens.set(p.id, Tokens(accessToken = "the-key", userName = "me", extra = mapOf("url" to "https://nd.example.com", "auth" to "apikey")))
        json(fixture("subsonic-playlists.json"))
        val url = p.playlists(env)[0].imageUrl!!
        next()
        load(url)
        val r = next()
        assertEquals("the-key", r.query("apiKey"))
        assertNull(r.query("u")); assertNull(r.query("t")); assertNull(r.query("s"))
    }

    @Test fun plexListsItsPosterElseItsCollageAndSendsTheTokenAsAHeader() = runBlocking {
        val p = PlexProvider()
        env.tokens.set("plex", Tokens("OWNER", userName = "plex.lan:32400", extra = mapOf("url" to "https://plex.lan:32400", "machine" to "MACH")))
        json(fixture("plex-playlists.json"))
        val ls = p.playlists(env)
        assertEquals("https://plex.lan:32400/playlists/51234/composite/1717000000", ls[0].imageUrl)
        assertEquals("https://plex.lan:32400/library/metadata/51240/thumb/1717100000", ls[1].imageUrl)
        next()
        load(ls[0].imageUrl!!)
        val r = next()
        assertCall(r, "GET", "plex.lan", "/playlists/51234/composite/1717000000")
        assertEquals("OWNER", r.getHeader("X-Plex-Token"))
        assertNull(r.query("X-Plex-Token"))
    }

    @Test fun aPictureElsewhereIsNeverSigned() = runBlocking {
        val p = PlexProvider()
        env.tokens.set("plex", Tokens("OWNER", userName = "plex.lan:32400", extra = mapOf("url" to "https://plex.lan:32400", "machine" to "MACH")))
        json(fixture("plex-playlists.json"))
        p.playlists(env)
        next()
        // Another host that starts like the server's, another port, another service: as they are.
        for (u in listOf("https://plex.lan:32401/x.jpg", "https://plex.lan.example.com/x.jpg", "https://i.scdn.co/image/abc")) {
            load(u)
            val r = next()
            assertNull(u, r.getHeader("X-Plex-Token"))
        }
    }

    @Test fun tidalListsTheIncludedArtworkInTheSamePages() = runBlocking {
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
        json(fixture("tidal-playlists.json"))
        val ls = TidalProvider().playlists(env)
        assertEquals("https://resources.tidal.com/images/0a1b2c3d/4e5f/4a6b/8c7d/9e0f1a2b3c4d/320x320.jpg", ls[0].imageUrl)
        assertNull(ls[1].imageUrl)
        val r = next()
        assertEquals("coverArt", r.query("include"))
        assertEquals("me", r.query("filter[owners.id]"))
        noMoreRequests()
    }

    @Test fun tidalWithoutThePicturesWhenNoFilterTakesThem() = runBlocking {
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
        json("""{"errors":[{"status":"400","code":"INVALID_INCLUDE"}]}""", 400)
        json("""{"errors":[{"status":"400","code":"INVALID_INCLUDE"}]}""", 400)
        json("""{"data":[{"id":"p1","type":"playlists","attributes":{"name":"A","numberOfItems":1}}],"links":{}}""")
        assertEquals(listOf("p1"), TidalProvider().playlists(env).map { it.id })
        next(); next()
        val last = next()
        assertNull(last.query("include"))
        assertEquals("me", last.query("filter[owners.id]"))
    }

    @Test fun appleMusicFillsTheArtworkTemplate() = runBlocking {
        BuildDefaults.values = mapOf("APPLE_DEVELOPER_TOKEN" to "DEVJWT")
        env.tokens.set("apple", Tokens("MUT", userName = "Apple Music", extra = mapOf("storefront" to "it")))
        json(fixture("apple-playlists.json"))
        val ls = AppleMusicProvider().playlists(env)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Features/v4/aa/bb/cc/example/source/600x600cc.jpeg", ls[0].imageUrl)
        assertNull(ls[1].imageUrl)
    }

    @Test fun audiusListsThe480PxArtwork() = runBlocking {
        env.store.updateSettings { it.copy(clientIds = mapOf("audius" to "key123")) }
        env.tokens.set("audius", Tokens("AT1", "RT1", userId = "7eP5n", userName = "me"))
        json(fixture("audius-playlists.json"))
        val ls = AudiusProvider().playlists(env)
        assertEquals("https://creatornode.example.audius.co/content/01ExampleCid/480x480.jpg", ls[0].imageUrl)
        assertNull(ls[1].imageUrl)
    }
}
