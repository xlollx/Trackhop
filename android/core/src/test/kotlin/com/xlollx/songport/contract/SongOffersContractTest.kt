package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What each service says of songs by their ids (MusicProvider.offers): only a plain word counts as playing. Shapes per the references. */
class SongOffersContractTest : ContractTest() {
    @Before fun signIn() {
        TidalProvider.clearCaches()
        BuildDefaults.values = mapOf("TIDAL_CLIENT_ID" to "tcid", "SPOTIFY_CLIENT_ID" to "cid", "GOOGLE_CLIENT_ID" to "gcid.apps.googleusercontent.com", "APPLE_DEVELOPER_TOKEN" to "DEVJWT")
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
        env.tokens.set("spotify", Tokens("AT1", "RT1", userId = "me_user", userName = "Me"))
        env.tokens.set("youtube", Tokens("YA1", "YR1", userId = "UCme", userName = "Me"))
        env.tokens.set("apple", Tokens("MUT", userName = "Apple Music", extra = mapOf("storefront" to "it")))
    }

    @Test fun tidalTwentyARequestAndSilenceIsNotAYes() = runBlocking {
        fun track(id: String, availability: String?) = """{"id":"$id","type":"tracks","attributes":{"title":"Song","duration":"PT3M0S"${availability?.let { ",\"availability\":$it" } ?: ""}}}"""
        json("""{"data":[${track("1", """["STREAM"]""")},${track("2", """["DJ"]""")},${track("3", null)}]}""")
        json("""{"data":[${track("21", """["STREAM"]""")}]}""")
        val words = TidalProvider().offers(env, (1..21).map { "$it" })
        assertEquals(listOf(Offer.PLAYABLE, Offer.UNAVAILABLE, Offer.UNKNOWN, Offer.UNAVAILABLE, Offer.PLAYABLE), listOf("1", "2", "3", "4", "21").map { words[it] })
        val r = next()
        assertCall(r, "GET", "openapi.tidal.com", "/v2/tracks")
        assertEquals((1..20).joinToString(","), r.query("filter[id]"))
        assertEquals("IT", r.query("countryCode"))
        assertEquals("21", next().query("filter[id]"))
        noMoreRequests()
        json("""{"errors":[{"status":"404","detail":"none"}]}""", 404)
        assertEquals(mapOf("9" to Offer.UNAVAILABLE), TidalProvider().offers(env, listOf("9")))
        json("""{"errors":[{"status":"500","detail":"boom"}]}""", 400)
        assertTrue(runCatching { TidalProvider().offers(env, listOf("9")) }.exceptionOrNull() is ProviderException)
    }

    /** Spotify may play another edition in place of the one asked for: that says nothing of the one the playlist lists as unplayable. */
    @Test fun spotifySaysItOfTheVeryTrackOnly() = runBlocking {
        json("""{"id":"a","name":"A","is_playable":true}""")
        json("""{"id":"other","name":"B","is_playable":true,"linked_from":{"id":"b"}}""")
        json("""{"id":"c","name":"C","is_playable":false,"restrictions":{"reason":"market"}}""")
        json("""{"id":"d","name":"D"}""")
        json("""{"error":{"status":404,"message":"Resource not found"}}""", 404)
        val words = SpotifyProvider().offers(env, listOf("a", "b", "c", "d", "e"))
        assertEquals(mapOf("a" to Offer.PLAYABLE, "b" to Offer.UNKNOWN, "c" to Offer.UNAVAILABLE, "d" to Offer.UNKNOWN, "e" to Offer.UNAVAILABLE), words)
        val r = next()
        assertCall(r, "GET", "api.spotify.com", "/v1/tracks/a")
        assertEquals("from_token", r.query("market"))
    }

    @Test fun appleTheCatalogueAndTheLibraryApartAndPlayableByItsPlayParams() = runBlocking {
        json("""{"data":[{"id":"1","type":"songs","attributes":{"name":"A","playParams":{"id":"1","kind":"song"}}},{"id":"2","type":"songs","attributes":{"name":"B"}}]}""")
        json("""{"data":[{"id":"i.x","type":"library-songs","attributes":{"name":"X"}}]}""")
        val words = AppleMusicProvider().offers(env, listOf("1", "2", "3", "i.x"))
        assertEquals(mapOf("1" to Offer.PLAYABLE, "2" to Offer.UNAVAILABLE, "3" to Offer.UNAVAILABLE, "i.x" to Offer.UNAVAILABLE), words)
        val r = next()
        assertCall(r, "GET", "api.music.apple.com", "/v1/catalog/it/songs")
        assertEquals("1,2,3", r.query("ids"))
        assertCall(next(), "GET", "api.music.apple.com", "/v1/me/library/songs")
        json("""{"errors":[{"status":"404","title":"Resource Not Found"}]}""", 404)
        assertEquals(mapOf("7" to Offer.UNAVAILABLE), AppleMusicProvider().offers(env, listOf("7")))
        json("""{"errors":[{"status":"403","title":"Forbidden"}]}""", 403)
        assertTrue(runCatching { AppleMusicProvider().offers(env, listOf("7")) }.isFailure)
    }

    @Test fun youTubeFiftyForOneUnitAndNotSaidWhereACountryIsLeftOut() = runBlocking {
        fun v(id: String, privacy: String = "public", upload: String = "processed", region: String = "") =
            """{"id":"$id","status":{"uploadStatus":"$upload","privacyStatus":"$privacy"},"contentDetails":{"duration":"PT3M"$region}}"""
        json("""{"items":[${v("a")},${v("b", privacy = "private")},${v("c", upload = "rejected")},${v("d", region = ""","regionRestriction":{"blocked":["DE"]}""")}]}""")
        val words = YouTubeProvider().offers(env, listOf("a", "b", "c", "d", "e"))
        assertEquals(mapOf("a" to Offer.PLAYABLE, "b" to Offer.UNAVAILABLE, "c" to Offer.UNKNOWN, "d" to Offer.UNKNOWN, "e" to Offer.UNAVAILABLE), words)
        val r = next()
        assertCall(r, "GET", "www.googleapis.com", "/youtube/v3/videos")
        assertEquals("status,contentDetails", r.query("part"))
        noMoreRequests()
    }
}
