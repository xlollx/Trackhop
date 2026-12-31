package com.xlollx.songport.ytmbridge

import android.app.Application
import kotlinx.serialization.json.JsonElement
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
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
 * Amazon Music's web player GraphQL endpoint, against a local mock server. Unofficial and
 * undocumented: the shapes are the ones the client reads (captured from the player, per its own
 * comments), so these tests pin the client's behaviour, not Amazon's. Refusals (401/403, auth
 * error codes) make the client run the real player in a WebView, which a JVM test cannot do: those
 * paths are left to the device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class AmazonClientContractTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var amazon: AmazonClient
    private val cookies = "session-id=262-1234567-7654321; ubid-main=133-1; at-main=Atza|" + "x".repeat(40)

    @Before fun setUp() {
        BridgeMock.start()
        BridgeMock.fixed = { r ->
            if (r.getHeader(BridgeMock.ORIGINAL_HOST) == "music.amazon.it" && r.requestUrl!!.encodedPath == "/") MockResponse().setBody("""<html><script>
                window.amznMusic = window.amznMusic || {}; var x = "amznMusic.appConfig is set below";
                amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1CUSTOMER","deviceId":"13700000000000000","deviceType":"A16ZV8BU3SN1N3",
                  "csrf":{"token":"gCSRF+tok=","ts":1700000000,"rnd":"424242"},"displayName":"Ñandú {braces} \"q\""};
                </script></html>""") else null
        }
        app = RuntimeEnvironment.getApplication()
        AmazonSession.save(app, cookies, "music.amazon.it", null)
        AmazonClient.forgetConfig()
        amazon = AmazonClient(app)
    }

    @After fun tearDown() { BridgeMock.stop() }

    private fun call(i: Int): RecordedRequest = BridgeMock.calls[i]
    private fun RecordedRequest.json(): JsonElement = parseJson(body.clone().readUtf8())
    private fun answer(body: String, code: Int = 200) = BridgeMock.answer(body, code)

    private fun node(i: Int, title: String = "Song $i") = """{"__typename":"Track","id":"B0ASIN${i.toString().padStart(4, '0')}","title":${q("$title (Remastered)")},"shortTitle":${q(title)},
        "duration":${200 + i},"album":{"title":"Album (Deluxe)","shortTitle":"Album"},
        "contributingArtists":{"edges":[{"role":"FEATURED","node":{"name":"Guest"}},{"role":"PRIMARY","node":{"name":"Main $i"}}]},"parentalSettings":{"hasExplicitLanguage":${i % 2 == 0}}}"""
    private fun page(range: IntRange, next: String?) = """{"data":{"playlist":{"id":"PL1","title":"T","tracks":{"edges":[${range.joinToString(",") { """{"cursor":"$it:uuid-$it","node":${node(it)}}""" }}],
        "pageInfo":{"hasNextPage":${next != null},"endCursor":${next?.let { q(it) } ?: "null"}}}}}}"""

    @Test fun aDutchAccountOnTheComDomainSendsItsOwnTerritory() {
        BridgeMock.fixed = { r ->
            if (r.getHeader(BridgeMock.ORIGINAL_HOST) == "music.amazon.com" && r.requestUrl!!.encodedPath == "/") MockResponse().setBody("""<html><script>
                amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1CUSTOMER","deviceId":"1","deviceType":"A16ZV8BU3SN1N3",
                  "marketplaceId":"A1805IZSGTT6HS","csrf":{"token":"t","ts":1,"rnd":"2"}};
                </script></html>""") else null
        }
        AmazonSession.save(app, cookies, "music.amazon.com", null)
        AmazonClient.forgetConfig()
        answer(page(0..0, null))
        AmazonClient(app).playlistTracks("PL1")
        assertEquals("NL", call(0).getHeader("music-territory"))
    }

    @Test fun playlistReadByCursorWithThePlayersHeaders() {
        answer(page(0..99, "99:uuid-99"))
        answer(page(100..100, null))
        val ts = amazon.playlistTracks("PL1")
        assertEquals(101, ts.size)
        assertEquals("100:uuid-100", ts[100].setVideoId)
        assertEquals(listOf("Main 0", "Guest"), ts[0].artists)
        assertEquals("Song 0", ts[0].title)
        assertEquals(200_000L, ts[0].durationMs)
        assertEquals(true, ts[0].explicit)
        val r = call(0)
        assertEquals("POST", r.method)
        assertEquals("gql.music.amazon.it", r.getHeader(BridgeMock.ORIGINAL_HOST))
        assertEquals("amzn1.application.4ff5579ca2e3407aba989a1f5dbdaf69", r.getHeader("x-api-key"))
        assertEquals("gCSRF+tok=", r.getHeader("csrf-token"))
        assertEquals("1700000000", r.getHeader("csrf-ts"))
        assertEquals("424242", r.getHeader("csrf-rnd"))
        assertEquals("262-1234567-7654321", r.getHeader("x-amzn-session-id"))
        assertEquals("IT", r.getHeader("music-territory"))
        assertEquals("it-IT", r.getHeader("content-language"))
        assertEquals("https://music.amazon.it", r.getHeader("Origin"))
        assertTrue(r.getHeader("Cookie")!!.contains("at-main="))
        val b = r.json()
        assertEquals("playlistDetail", b["operationName"].str)
        assertEquals(64, b["extensions"]["persistedQuery"]["sha256Hash"].str!!.length)
        assertEquals("PL1", b["variables"]["id"].str)
        assertEquals("99:uuid-99", call(1).json()["variables"]["afterCursor"].str)
        assertEquals(2, BridgeMock.calls.size)
    }

    /** The owner's capture of 11/2026: playlistDetail's new hash first, October's when Amazon does not know it. */
    @Test fun playlistDetailAsksTheNewHashFirst() {
        answer(page(0..0, null))
        amazon.playlistTracks("PL1")
        assertEquals("c655c8354f1862435df24a91a656d6a61e017b9f553b82b0290abb09027646f5", call(0).json()["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals(1, BridgeMock.calls.size)
    }

    @Test fun playlistDetailFallsBackToTheOlderHashAndKeepsIt() {
        val notFound = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""
        answer(notFound)
        answer(page(0..1, null))
        val ts = amazon.playlistTracks("PL1")
        assertEquals(listOf("Song 0", "Song 1"), ts.map { it.title })
        assertEquals("c655c8354f1862435df24a91a656d6a61e017b9f553b82b0290abb09027646f5", call(0).json()["extensions"]["persistedQuery"]["sha256Hash"].str)
        val second = call(1).json()
        assertEquals("playlistDetail", second["operationName"].str)
        assertEquals("ed7a9eb147b6e58f9e1f97ceff215ed64fc19524b8133cf0e29f621d7901d7a5", second["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals("PL1", second["variables"]["id"].str)
        // From then on the older hash goes at once: no call wasted on the new one.
        answer(page(0..0, null))
        amazon.playlistTracks("PL2")
        assertEquals(3, BridgeMock.calls.size)
        assertEquals("ed7a9eb147b6e58f9e1f97ceff215ed64fc19524b8133cf0e29f621d7901d7a5", call(2).json()["extensions"]["persistedQuery"]["sha256Hash"].str)
        // A new session (the configuration forgotten) tries the new path again.
        AmazonClient.forgetConfig()
        assertEquals("c655c8354f1862435df24a91a656d6a61e017b9f553b82b0290abb09027646f5", AmazonClient.hashOf("playlistDetail"))
    }

    @Test fun playlistDetailUnknownByBothHashesAsksForAnUpdate() {
        val notFound = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""
        answer(notFound)
        answer(notFound)
        try { amazon.playlistTracks("PL1"); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("needs an update")) }
        assertEquals(2, BridgeMock.calls.size)
        assertEquals("ed7a9eb147b6e58f9e1f97ceff215ed64fc19524b8133cf0e29f621d7901d7a5", call(1).json()["extensions"]["persistedQuery"]["sha256Hash"].str)
        // Both refused: the next read starts from the new one again.
        assertEquals("c655c8354f1862435df24a91a656d6a61e017b9f553b82b0290abb09027646f5", AmazonClient.hashOf("playlistDetail"))
    }

    @Test fun duplicateIsNotAFailureButAnotherRefusalIs() {
        answer("""{"data":{"appendTracks":null},"errors":[{"message":"Track already in playlist","extensions":{"code":"DUPLICATE_TRACK"}}]}""", 294)
        // Not a failure, and not an addition either: the caller is told.
        assertEquals(false, amazon.addTrack("PL1", "B0ASIN0001"))
        answer("""{"data":{"appendTracks":{"id":"PL1"}}}""")
        assertEquals(true, amazon.addTrack("PL1", "B0ASIN0003"))
        answer("""{"data":{"appendTracks":null},"errors":[{"message":"Playlist is full","extensions":{"code":"PLAYLIST_LIMIT_EXCEEDED"}}]}""", 294)
        try { amazon.addTrack("PL1", "B0ASIN0002"); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("PLAYLIST_LIMIT_EXCEEDED")) }
        val v = call(0).json()["variables"]
        // The player's addTrackToPlaylist of 12/2026 (capture of 04/12).
        assertEquals("1f2b0def904f912511300532b46fca690940b31361144de8e85a2cccbc22c2c6", call(0).json()["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals("B0ASIN0001", v["trackId"].str)
        assertEquals("true", v["rejectDuplicateTracks"].toString())
    }

    @Test fun createPrivateRemoveEntryAndDelete() {
        answer(library())
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Ñandú 🎧"}}}""")
        answer("""{"data":{"removeTracks":{"id":"PLNEW"}}}""")
        answer("""{"data":{"deletePlaylist":{"isDeleted":true}}}""")
        assertEquals("PLNEW", amazon.createPlaylist("Ñandú 🎧").id)
        amazon.removeTrack("PLNEW", "3:uuid-3")
        amazon.removePlaylist("PLNEW")
        assertEquals("PRIVATE", call(1).json()["variables"]["visibility"].str)
        assertEquals("Ñandú 🎧", call(1).json()["variables"]["title"].str)
        assertEquals("3:uuid-3", call(2).json()["variables"]["cursor"].str)
        assertEquals("deletePlaylist", call(3).json()["operationName"].str)
    }

    private fun library(vararg playlists: Triple<String, String, Int>) = """{"data":{"user":{"id":"U","playlists":{"edges":[${playlists.joinToString(",") { (id, title, n) -> """{"node":{"id":"$id","title":${q(title)},"trackCount":$n}}""" }}]}}}}"""

    private fun createAnswerLost() {
        BridgeMock.lost = { "CreatePlaylist" in (okio.Buffer().also { b -> it.body?.writeTo(b) }.readUtf8()) }
    }

    /** What Amazon is asked, in order: the creation once, whatever comes of it. */
    private fun asked() = BridgeMock.calls.map { it.json()["operationName"].str }

    /** Amazon made the playlist and its answer was lost: the one it made is taken, not a second one asked for. */
    @Test fun aPlaylistWhoseAnswerIsLostIsNotMadeTwice() {
        createAnswerLost()
        answer(library(Triple("PLOLD", "Mix", 40)))
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        answer(library(Triple("PLOLD", "Mix", 40), Triple("PLNEW", "Mix", 0)))
        assertEquals("PLNEW", amazon.createPlaylist("Mix").id)
        val once = listOf("AddToPlaylistModalUserPlaylists", "CreatePlaylist", "AddToPlaylistModalUserPlaylists")
        assertEquals(once, asked())
        // Not made after all: said, and left to the next run.
        answer(library(Triple("PLOLD", "Mix", 40)))
        answer("""{"data":{"createPlaylist":{"id":"PLNEW2","title":"Other"}}}""")
        answer(library(Triple("PLOLD", "Mix", 40)))
        assertUnreachable("Other")
        assertEquals(once + once, asked())
    }

    private fun assertUnreachable(name: String) {
        try { amazon.createPlaylist(name); fail() } catch (e: BridgeException) { assertTrue(e.message, "unreachable" in e.message.orEmpty()) }
    }

    /** An empty playlist of the same name that was there before is the person's own: never taken for the one just made. */
    @Test fun anEmptyPlaylistOfTheSameNameThatWasThereBeforeIsNotTaken() {
        createAnswerLost()
        answer(library(Triple("PLOLD", "Mix", 0)))
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        answer(library(Triple("PLOLD", "Mix", 0), Triple("PLNEW", "Mix", 0)))
        assertEquals("PLNEW", amazon.createPlaylist("Mix").id)
        // Not made: the older one is not taken in its place.
        answer(library(Triple("PLOLD", "Mix", 0)))
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        answer(library(Triple("PLOLD", "Mix", 0)))
        assertUnreachable("Mix")
        // Two new ones: no telling which is ours.
        answer(library())
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        answer(library(Triple("PLA", "Mix", 0), Triple("PLB", "Mix", 0)))
        assertUnreachable("Mix")
    }

    /** What was there before could not be read: no guess after a lost answer, and a creation that answers works as ever. */
    @Test fun withoutTheListFromBeforeNoPlaylistIsGuessed() {
        answer("""{"data":{"user":{"id":"U"}}}""")
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        assertEquals("PLNEW", amazon.createPlaylist("Mix").id)
        createAnswerLost()
        answer("""{"data":{"user":{"id":"U"}}}""")
        answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        assertUnreachable("Mix")
        assertEquals(List(2) { listOf("AddToPlaylistModalUserPlaylists", "CreatePlaylist") }.flatten(), asked())
    }

    @Test fun deleteNotConfirmedIsAnError() {
        answer("""{"data":{"deletePlaylist":{"isDeleted":false}}}""")
        try { amazon.removePlaylist("X"); fail() } catch (e: BridgeException) { }
    }

    @Test fun unknownPersistedQueryAsksForAnUpdate() {
        answer("""{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}""")
        answer("""{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}""")
        try { amazon.libraryPlaylists(); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("needs an update")) }
        // The current hash, then the older one (12/2026): both refused, the connector needs an update.
        assertEquals(2, BridgeMock.calls.size)
    }

    /** Regression (11/11/2026): SpecSearchPage answered PERSISTED_QUERY_NOT_FOUND on every search. */
    @Test fun searchByHashThenWithItsTextWhenAmazonForgotIt() {
        val notFound = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""
        val found = """{"data":{"searchTracks":{"edgeCount":3,"edges":[{"node":${node(1)}},{"node":${node(1)}},{"node":${node(2, "Ñandú – Ünïcode")}}],"pageInfo":{"hasNextPage":true,"token":"t2"}}}}"""
        answer(notFound)
        answer(found)
        answer(found)
        val r = amazon.searchTracks("Metallica Metallica")
        // The same recording twice (two editions): listed once.
        assertEquals(listOf("Song 1", "Ñandú – Ünïcode"), r.map { it.title })
        assertEquals(listOf("Main 1", "Guest"), r[0].artists)
        assertEquals(201_000L, r[0].durationMs)
        val first = call(0).json()
        assertEquals("searchTracksResult", first["operationName"].str)
        assertEquals("Metallica Metallica", first["variables"]["query"].str)
        assertEquals(AmazonQueries.SEARCH_TRACKS_RESULT_HASH, first["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals(null, first["query"].str)
        val second = call(1).json()
        assertEquals(AmazonQueries.SEARCH_TRACKS_RESULT, second["query"].str)
        assertEquals(AmazonQueries.SEARCH_TRACKS_RESULT_HASH, second["extensions"]["persistedQuery"]["sha256Hash"].str)
        // From then on the text goes with the hash at once.
        amazon.searchTracks("Electric Callboy")
        assertEquals(3, BridgeMock.calls.size)
        assertEquals(AmazonQueries.SEARCH_TRACKS_RESULT, call(2).json()["query"].str)
    }

    @Test fun searchTextRefusedTooAsksForAnUpdate() {
        val notFound = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""
        answer(notFound)
        answer(notFound)
        // The other route knows neither its hash nor the older one (12/2026): the first route's error is said.
        answer(notFound)
        answer(notFound)
        try { amazon.searchTracks("x"); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("searchTracksResult is no longer known")) }
        assertEquals("SpecSearchPage", call(2).json()["operationName"].str)
        assertEquals("SpecSearchPage", call(3).json()["operationName"].str)
        assertEquals(4, BridgeMock.calls.size)
    }

    /** SpecSearchPage as the player's search page answers it: sections, each with its edges (made-up songs). */
    private fun specPage(vararg nodes: String) = """{"data":{"specificationSearch":{"id":"S1","searchText":"q","__typename":"SpecificationSearchResults",
        "result":[{"label":"dmusic_find_song_results_label","__typename":"SpecificationSearchResult",
        "edges":[${nodes.joinToString(",") { """{"playParams":{"id":"p","selections":["PLAY"]},"node":$it,"metricId":"m","__typename":"EntityEdge"}""" }}]}]}}}"""

    @Test fun whenSearchTracksResultIsNotTakenSpecSearchPageFindsTheSongs() {
        val notFound = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""
        answer(notFound)
        answer(notFound)
        answer(specPage(node(1), node(1), node(2, "Ñandú")))
        val r = amazon.searchTracks("Main 1 Song 1")
        assertEquals(listOf("B0ASIN0001", "B0ASIN0002"), r.map { it.id })
        assertEquals(listOf("Main 1", "Guest"), r[0].artists)
        assertEquals("Song 1", r[0].title)
        assertEquals("Album", r[0].album)
        assertEquals(201_000L, r[0].durationMs)
        val spec = call(2).json()
        assertEquals("SpecSearchPage", spec["operationName"].str)
        assertEquals("26734b892daac9ddc961157a1fe0c710f8663a8bd9dec3aaec5103c6c1a41950", spec["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals(null, spec["query"].str)
        val v = spec["variables"]
        assertEquals("Main 1 Song 1", v["searchText"].str)
        assertEquals("track", v["specifications"].arr[0]["types"].arr[0].str)
        assertEquals("dmusic_find_song_results_label", v["specifications"].arr[0]["label"].str)
        assertEquals("true", v["isAuthenticated"].toString())
        // The next search goes there at once.
        answer(specPage(node(3)))
        assertEquals(listOf("B0ASIN0003"), amazon.searchTracks("Main 3").map { it.id })
        assertEquals("SpecSearchPage", call(3).json()["operationName"].str)
        assertEquals(4, BridgeMock.calls.size)
    }

    @Test fun aRefusedSearchTracksResultFallsBackAndAWorkingOneNeverDoes() {
        answer("""{"data":{"searchTracks":{"edges":[{"node":${node(4)}}]}}}""")
        assertEquals(listOf("B0ASIN0004"), amazon.searchTracks("Main 4").map { it.id })
        assertEquals(1, BridgeMock.calls.size)
        // Refused with an error of its own, the session working: the other route answers.
        answer("""{"data":null,"errors":[{"message":"Validation error","extensions":{"code":"GRAPHQL_VALIDATION_FAILED"}}]}""", 400)
        answer(specPage(node(5)))
        assertEquals(listOf("B0ASIN0005"), amazon.searchTracks("Main 5").map { it.id })
        assertEquals("SpecSearchPage", call(2).json()["operationName"].str)
    }

    /** The hash Amazon is sent is the SHA-256 of the text, or Amazon refuses the pair. */
    @Test fun searchHashIsTheTextsSha256() {
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(AmazonQueries.SEARCH_TRACKS_RESULT.toByteArray())
        assertEquals(AmazonQueries.SEARCH_TRACKS_RESULT_HASH, sha.joinToString("") { "%02x".format(it) })
        assertTrue(AmazonQueries.SEARCH_TRACKS_RESULT.startsWith("query searchTracksResult(\$query: String!, \$nextPageToken: String) {\n"))
        assertTrue("@localOnly" !in AmazonQueries.SEARCH_TRACKS_RESULT)
    }

    // ---- Saved albums (11/2026): "Lo-files – Bring Me The Horizon" was proposed as the song "Lo Files"
    // by another artist, because an album was searched among songs.

    private fun album(id: String, title: String, artist: String, date: String) = """{"__typename":"Album","id":"$id","uri":"amzn:album:$id","title":${q(title)},
        "releaseDate":$date,"format":"ALBUM","parentalSettings":{"hasExplicitLanguage":false},
        "contributingArtists":{"concatenatedName":${q(artist)},"edges":[{"role":"PRIMARY","node":{"id":"A1","name":${q(artist)}}}]}}"""

    @Test fun albumsAreSearchedAmongAlbumsByHashThenWithTheText() {
        val notFound = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""
        answer(notFound)
        answer("""{"data":{"searchAlbums":{"edgeCount":4,"edges":[
            {"node":${album("B0ALB00001", "Lo-files", "Bring Me The Horizon", q("2025-05-23"))}},
            {"node":${album("B0ALB00001", "Lo-files", "Bring Me The Horizon", q("2025-05-23"))}},
            {"node":${node(9, "Lo Files")}},
            {"node":${album("B0ALB00002", "Vessels", "STARSET", "1484870400000")}}],
            "pageInfo":{"hasNextPage":false,"token":null}}}}""")
        val r = amazon.searchAlbums("Bring Me The Horizon Lo-files")
        // Albums only, each once: the song that shares the name is not one.
        assertEquals(listOf("B0ALB00001", "B0ALB00002"), r.map { it.id })
        assertEquals(listOf("album", "album"), r.map { it.kind })
        assertEquals(listOf("Bring Me The Horizon"), r[0].artists)
        assertEquals(2025, r[0].year)
        assertEquals(2017, r[1].year)
        val first = call(0).json()
        assertEquals("searchAlbumsResult", first["operationName"].str)
        assertEquals("Bring Me The Horizon Lo-files", first["variables"]["query"].str)
        assertEquals(AmazonQueries.SEARCH_ALBUMS_RESULT_HASH, first["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals(null, first["query"].str)
        assertEquals(AmazonQueries.SEARCH_ALBUMS_RESULT, call(1).json()["query"].str)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun theBridgeSearchesAlbumsForAnAlbumAndSongsOtherwise() {
        answer("""{"data":{"searchAlbums":{"edges":[{"node":${album("B0ALB00002", "Vessels", "STARSET", q("2017"))}}]}}}""")
        val albums = BridgeCore.call(app, "amazon.search", "STARSET Vessels", android.os.Bundle().apply { putString("kind", "album") })
        assertEquals(null, albums.getString("error"))
        val j = parseJson(albums.getString("json")!!)
        assertEquals("B0ALB00002", j.arr[0]["id"].str)
        assertEquals("album", j.arr[0]["kind"].str)
        assertEquals(2017L, j.arr[0]["year"].long)
        assertEquals("searchAlbumsResult", call(0).json()["operationName"].str)
        answer("""{"data":{"searchTracks":{"edges":[{"node":${node(1)}}]}}}""")
        BridgeCore.call(app, "amazon.search", "STARSET Vessels", null)
        assertEquals("searchTracksResult", call(1).json()["operationName"].str)
    }

    @Test fun releaseYearFromADateOrEpochTime() {
        fun y(s: String) = yearOf(parseJson(s))
        assertEquals(2025, y("\"2025-05-23\""))
        assertEquals(2017, y("1484870400000"))
        assertEquals(2017, y("1484870400"))
        assertEquals(2017, y("2017"))
        assertEquals(null, y("\"soon\""))
        assertEquals(null, y("null"))
    }

    /** The hash is the SHA-256 of the text; the @client fields are not in it, as Apollo does not send them. */
    @Test fun albumSearchHashIsTheTextsSha256() {
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(AmazonQueries.SEARCH_ALBUMS_RESULT.toByteArray())
        assertEquals(AmazonQueries.SEARCH_ALBUMS_RESULT_HASH, sha.joinToString("") { "%02x".format(it) })
        assertTrue(AmazonQueries.SEARCH_ALBUMS_RESULT.startsWith("query searchAlbumsResult(\$query: String!, \$nextPageToken: String) {\n"))
        listOf("@client", "downloadStatus", "isInLibrary", "likeState", "itemAlbumDownload ", "itemConverterAlbumLibraryState").forEach {
            assertTrue(it, it !in AmazonQueries.SEARCH_ALBUMS_RESULT)
        }
    }

    @Test fun serverErrorIsAClearErrorWithoutRetrying() {
        answer("<html>Internal Server Error</html>", 500)
        try { amazon.libraryPlaylists(); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.startsWith("Amazon Music 500 on AddToPlaylistModalUserPlaylists")) }
        assertEquals(1, BridgeMock.calls.size)
    }

    @Test fun libraryPlaylistsAndTheAccountName() {
        answer("""{"data":{"user":{"playlists":{"edges":[{"node":{"id":"P1","title":"Uno","trackCount":12}},{"node":{"id":"P2","title":null}},{"node":{}}]}}}}""")
        val ls = amazon.libraryPlaylists()
        assertEquals(listOf("P1" to 12, "P2" to -1), ls.map { it.id to it.count })
        assertEquals("P2", ls[1].name)
        assertEquals(500L, call(0).json()["variables"]["firstLimit"].long)
        assertEquals("Ñandú {braces} \"q\"", amazon.accountName())
    }

    // ---- The "Metal & More" report (1.2.7): two tracks added again on every run, "+2" each time,
    // the target count never growing. Amazon held them, but its listing gave them in a shape the
    // client dropped, so the sync took them for missing; Amazon answered DUPLICATE_TRACK, and that
    // was counted as added.

    /** Entries the player's listing describes only in part, or in another shape. */
    private val untitled = """{"__typename":"Track","id":"B0RCD00001","title":null,"shortTitle":null,"duration":null,"album":null,"contributingArtists":null}"""
    private val wrapped = """{"__typename":"PlaylistEntry","id":"entry-77","track":{"__typename":"Track","id":"B0RCD00002","title":"Bury a Lie",
        "contributingArtists":{"edges":[{"role":"PRIMARY","node":{"name":"Rain City Drive"}}]}}}"""
    private val asinOnly = """{"__typename":"UnavailableTrack","asin":"B0RCD00003"}"""

    private fun listing(vararg edges: Pair<String, String?>, next: String? = null, errors: String = "") =
        """{"data":{"playlist":{"id":"PL1","title":"Metal & More","tracks":{"edges":[${edges.joinToString(",") { (cursor, node) -> """{"cursor":"$cursor","node":${node ?: "null"}}""" }}],
        "pageInfo":{"hasNextPage":${next != null},"endCursor":${next?.let { q(it) } ?: "null"}}}}}$errors}"""

    @Test fun entriesWithoutTitleOrInAnotherShapeAreListedById() {
        val logs = ArrayList<String>()
        BridgeNet.logSink = { tag, m -> logs += "[$tag] $m" }
        try {
            // The library counts 6 tracks in the playlist, as the sync reads it just before the listing.
            answer("""{"data":{"user":{"playlists":{"edges":[{"node":{"id":"PL1","title":"Metal & More","trackCount":6}}]}}}}""")
            amazon.libraryPlaylists()
            answer(listing(
                "0:u0" to node(0), "1:u1" to untitled, "2:u2" to wrapped, "3:u3" to asinOnly, "4:u4" to null, "5:u5" to node(5),
                errors = ""","errors":[{"message":"Track not available","path":["playlist","tracks","edges",4,"node"],"extensions":{"code":"NOT_FOUND"}}]""",
            ))
            val ts = amazon.playlistTracks("PL1")
            assertEquals(listOf("B0ASIN0000", "B0RCD00001", "B0RCD00002", "B0RCD00003", "B0ASIN0005"), ts.map { it.id })
            // Untitled entries are there by id, with nothing a match by name could pick up.
            assertEquals("", ts[1].title)
            assertEquals("1:u1", ts[1].setVideoId)
            assertEquals("Bury a Lie", ts[2].title)
            assertEquals(listOf("Rain City Drive"), ts[2].artists)
            assertEquals("2:u2", ts[2].setVideoId)
            assertEquals("", ts[3].title)
            // What still does not add up is in the diagnostics log.
            val line = logs.single { it.startsWith("[amazon] playlist") }
            assertTrue(line, line.contains("5 entries listed, the library counts 6"))
            assertTrue(line, line.contains("2 without a title (kept by id)"))
            assertTrue(line, line.contains("1 without an id (left out)"))
            assertTrue(line, line.contains("NOT_FOUND"))
        } finally { BridgeNet.logSink = null }
    }

    // ---- The "Metal & More" report (1.3.3): "-1" on every run, the target staying at 1141. Amazon
    // answers removeTrackFromPlaylist with the playlist's id whether or not the entry went.

    private val removed = """{"data":{"removeTracks":{"id":"PL1"}}}"""

    @Test fun aRemovalIsCheckedAgainstThePlaylistAndAnEntryStillListedIsReported() {
        AmazonClient.removePauseMs = 0; AmazonClient.settleMs = listOf(0L, 0L)
        val logs = ArrayList<String>()
        BridgeNet.logSink = { tag, m -> logs += "[$tag] $m" }
        try {
            answer(removed)
            // Listed again with the same cursor, every time it is read: removing did nothing.
            repeat(3) { answer(listing("0:u0" to node(0), "1:u1" to node(1, "Stuck"))) }
            val kept = amazon.removeEntries("PL1", listOf("B0ASIN0001"), listOf("1:u1"))
            assertEquals(setOf("B0ASIN0001"), kept)
            assertEquals("1:u1", call(0).json()["variables"]["cursor"].str)
            assertEquals("playlistDetail", call(1).json()["operationName"].str)
            assertEquals(4, BridgeMock.calls.size)
            val line = logs.single { it.contains("still listed:") }
            assertTrue(line, line.contains("1 of 1 entries still listed: Main 1 – Stuck (removed with cursor index 1, now cursor index 1 at position 1)"))
            assertTrue(line, !line.contains("B0ASIN0001"))
        } finally { BridgeNet.logSink = null }
    }

    /** Log of 23/12/2026: five songs "still listed" right after they were removed, and gone ten seconds later. */
    @Test fun aListingThatIsLateIsReadAgainBeforeAnythingIsSaidToHaveStayed() {
        AmazonClient.removePauseMs = 0; AmazonClient.settleMs = listOf(0L, 0L)
        val logs = ArrayList<String>()
        BridgeNet.logSink = { tag, m -> logs += "[$tag] $m" }
        try {
            answer(removed)
            answer(listing("0:u0" to node(0), "1:u1" to node(1, "Late")))
            answer(listing("0:u0" to node(0)))
            assertTrue(amazon.removeEntries("PL1", listOf("B0ASIN0001"), listOf("1:u1")).isEmpty())
            // Removed once, read twice, and nothing said about it.
            assertEquals(3, BridgeMock.calls.size)
            assertTrue(logs.toString(), logs.none { it.contains("still listed") })
        } finally { BridgeNet.logSink = null }
    }

    @Test fun anEntryStillListedUnderAnotherCursorIsRemovedOnceMoreWithIt() {
        AmazonClient.removePauseMs = 0
        answer(removed)
        answer(listing("0:u0" to node(0), "7:fresh" to node(1, "Stuck")))
        answer(removed)
        answer(listing("0:u0" to node(0)))
        val kept = amazon.removeEntries("PL1", listOf("B0ASIN0001"), listOf("1:stale"))
        assertTrue(kept.toString(), kept.isEmpty())
        assertEquals("1:stale", call(0).json()["variables"]["cursor"].str)
        assertEquals("7:fresh", call(2).json()["variables"]["cursor"].str)
        assertEquals(4, BridgeMock.calls.size)
    }

    @Test fun aRemovalThatTookIsReadOnceAndReportsNothing() {
        AmazonClient.removePauseMs = 0
        answer(removed); answer(removed)
        answer(listing("0:u0" to node(0)))
        val kept = amazon.removeEntries("PL1", listOf("B0ASIN0002", "B0ASIN0005"), listOf("2:u2", "5:u5"))
        assertTrue(kept.isEmpty())
        // Highest index first.
        assertEquals("5:u5", call(0).json()["variables"]["cursor"].str)
        assertEquals("2:u2", call(1).json()["variables"]["cursor"].str)
        assertEquals(3, BridgeMock.calls.size)
    }

    // ---- Report of 22/12/2026: "removeTrackFromPlaylist is no longer known", every removal refused.

    private val unknown = """{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}"""

    @Test fun aRemovalAmazonNoLongerKnowsGoesWithThePlayersNewOne() {
        AmazonClient.removePauseMs = 0
        answer(unknown)                                  // the October hash
        answer(removed); answer(removed)                 // removeTracks, by hash
        answer(listing("0:u0" to node(0)))
        val kept = amazon.removeEntries("PL1", listOf("B0ASIN0002", "B0ASIN0005"), listOf("2:u2", "5:u5"))
        assertTrue(kept.toString(), kept.isEmpty())
        assertEquals("removeTrackFromPlaylist", call(0).json()["operationName"].str)
        val first = call(1).json()
        assertEquals("removeTracks", first["operationName"].str)
        assertEquals(AmazonQueries.REMOVE_TRACKS_HASH, first["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals("PL1", first["variables"]["playlistId"].str)
        // The entry's id alone, without the index; highest index first, as before.
        assertEquals(listOf("u5"), first["variables"]["entryIds"].arr.map { it.str })
        // The next entry does not ask the old one again.
        assertEquals("removeTracks", call(2).json()["operationName"].str)
        assertEquals(listOf("u2"), call(2).json()["variables"]["entryIds"].arr.map { it.str })
        assertEquals(4, BridgeMock.calls.size)
    }

    @Test fun theNewRemovalIsSentWithItsTextWhenAmazonDoesNotKnowItEither() {
        answer(unknown); answer(unknown); answer(removed)
        amazon.removeTrack("PL1", "3:u3")
        val last = call(2).json()
        assertEquals(AmazonQueries.REMOVE_TRACKS, last["query"].str)
        assertEquals(listOf("u3"), last["variables"]["entryIds"].arr.map { it.str })
    }

    @Test fun theNewRemovalsHashIsItsTexts() {
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(AmazonQueries.REMOVE_TRACKS.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(AmazonQueries.REMOVE_TRACKS_HASH, sha)
    }

    @Test fun aWellFormedListingThatMatchesTheLibraryLogsNothing() {
        val logs = ArrayList<String>()
        BridgeNet.logSink = { tag, m -> logs += "[$tag] $m" }
        try {
            answer("""{"data":{"user":{"playlists":{"edges":[{"node":{"id":"PL1","title":"T","trackCount":2}}]}}}}""")
            amazon.libraryPlaylists()
            answer(page(0..1, null))
            assertEquals(2, amazon.playlistTracks("PL1").size)
            assertTrue(logs.toString(), logs.none { it.startsWith("[amazon] playlist") })
        } finally { BridgeNet.logSink = null }
    }

    @Test fun aPageWithoutEndCursorIsFollowedFromItsLastEntry() {
        answer("""{"data":{"playlist":{"id":"PL1","tracks":{"edges":[${(0..99).joinToString(",") { """{"cursor":"$it:uuid-$it","node":${node(it)}}""" }}],
            "pageInfo":{"hasNextPage":true,"endCursor":null}}}}}""")
        answer(page(100..101, null))
        val ts = amazon.playlistTracks("PL1")
        assertEquals(102, ts.size)
        assertEquals("99:uuid-99", call(1).json()["variables"]["afterCursor"].str)
    }

    @Test fun theBridgeSaysWhichTracksAmazonAlreadyHad() {
        // The playlist holds B0RCD00001 and B0RCD00002 but lists them in a shape the client dropped:
        // the sync asks to add them again, and Amazon refuses them as duplicates.
        answer("""{"data":{"appendTracks":null},"errors":[{"message":"Track already in playlist","extensions":{"code":"DUPLICATE_TRACK"}}]}""", 294)
        answer("""{"data":{"appendTracks":{"id":"PL1"}}}""")
        answer("""{"data":{"appendTracks":null},"errors":[{"message":"Track already in playlist","extensions":{"code":"DUPLICATE_TRACK"}}]}""", 294)
        val b = BridgeCore.call(app, "amazon.add", "PL1", android.os.Bundle().apply {
            putStringArray("ids", arrayOf("B0RCD00001", "B0NEW00001", "B0RCD00002"))
            putStringArray("titles", arrayOf("Talk to a Friend", "New", "Bury a Lie"))
        })
        assertEquals(null, b.getString("error"))
        assertEquals(listOf("B0RCD00001", "B0RCD00002"), b.getStringArray("duplicates")!!.toList())
        assertEquals(3, BridgeMock.calls.size)
    }

    // ---- saved albums: LikedAlbumsPage and setAlbumLikeState, in the shapes of the player's traffic (made-up albums)

    /** A saved album as LikedAlbumsPage lists it; [state] null: no likesContext at all. */
    private fun liked(id: String, title: String, artist: String, state: String? = "LIKE") = """{"node":{"id":"$id","__typename":"Album",
        "contributingArtists":{"edges":[{"role":"PRIMARY","node":{"name":${q(artist)},"__typename":"Artist","id":"ART$id"}}],"__typename":"ArtistConnection"},
        "title":${q(title)},"shortTitle":${q(title)},"uri":"amzn:album:$id","parentalSettings":{"hasExplicitLanguage":true},
        "likesContext":${state?.let { """{"state":"$it","__typename":"LikesContext"}""" } ?: "null"}},"__typename":"UserAlbumLikeEdge"}"""

    private fun likedPage(edges: List<String>, next: Boolean, token: String? = "page-token") = """{"data":{"user":{"id":"U1","likedAlbums":{
        "edges":[${edges.joinToString(",")}],
        "pageInfo":{"hasNextPage":$next,"endCursor":null,"token":${token?.let { q(it) } ?: "null"},"hasPreviousPage":null,"startCursor":null},
        "__typename":"UserAlbumLikeConnection"},"__typename":"User"}}}"""

    private fun likeAnswer(id: String, state: String) = """{"data":{"setAlbumLikeState":{"edges":[{"node":{"id":"$id","__typename":"Album",
        "uri":"amzn:album:$id","likesContext":{"state":"$state"}}}],"__typename":"SetAlbumLikeStateResponse"}}}"""

    @Test fun savedAlbumsAreTheLikedOnesAsTheLibraryListsThem() {
        answer(likedPage(listOf(
            liked("B0ALB00011", "Unliked a moment ago", "Band", state = "NEUTRAL"),
            liked("B0ALB00012", "Lo-files", "Bring Me The Horizon"),
            """{"node":null,"__typename":"UserAlbumLikeEdge"}""",
            liked("B0ALB00013", "Vessels", "STARSET", state = null),
        ), next = false))
        val r = amazon.savedAlbums()
        assertEquals(listOf("B0ALB00012", "B0ALB00013"), r.map { it.id })
        assertEquals(listOf("album", "album"), r.map { it.kind })
        assertEquals("Lo-files", r[0].title)
        assertEquals(listOf("Bring Me The Horizon"), r[0].artists)
        assertEquals(true, r[0].explicit)
        val b = call(0).json()
        assertEquals("LikedAlbumsPage", b["operationName"].str)
        assertEquals("ac0f3868a56af3b23191e0f173701c3bf0ffa71df79001cfbc9d00dcd144cc97", b["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals(null, b["query"].str)
        val v = b["variables"]
        assertEquals("true", v["isAuthenticated"].toString())
        assertEquals(100L, v["firstLimit"].long)
        // The first page as the player asks for it: no continuation.
        assertEquals(null, v["afterCursor"])
        assertEquals(1, BridgeMock.calls.size)
    }

    @Test fun savedAlbumsPageByPageWithTheTokenAsAfterCursor() {
        answer(likedPage((1..100).map { liked("B0ALB1%04d".format(it), "Album $it", "Band") }, next = true, token = "tok-1"))
        answer(likedPage((101..120).map { liked("B0ALB1%04d".format(it), "Album $it", "Band") }, next = false, token = "tok-2"))
        val r = amazon.savedAlbums()
        assertEquals(120, r.size)
        assertEquals("B0ALB10120", r.last().id)
        assertEquals("tok-1", call(1).json()["variables"]["afterCursor"].str)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun aContinuationAmazonIgnoresStopsTheListingInsteadOfLooping() {
        val first = likedPage((1..100).map { liked("B0ALB2%04d".format(it), "Album $it", "Band") }, next = true, token = "tok-a")
        answer(first)
        answer(first.replace("tok-a", "tok-b"))
        answer(first.replace("tok-a", "tok-c"))
        val r = amazon.savedAlbums()
        assertEquals(100, r.size)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun anAlbumIsSavedAndRemovedWithItsLikeState() {
        answer(likeAnswer("B0ALB00021", "LIKE"))
        answer(likeAnswer("B0ALB00021", "NEUTRAL"))
        assertEquals(true, amazon.setAlbumSaved("B0ALB00021", saved = true))
        assertEquals(true, amazon.setAlbumSaved("B0ALB00021", saved = false))
        val save = call(0).json()
        assertEquals("setAlbumLikeState", save["operationName"].str)
        assertEquals("fa2452606c04ef941d892c890d4dc9b0025071dd0801b55026a3981b13140de6", save["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals("B0ALB00021", save["variables"]["albumId"].str)
        assertEquals("POSITIVE", save["variables"]["likeState"].str)
        assertEquals("true", save["variables"]["isAuthenticated"].toString())
        assertEquals("NEUTRAL", call(1).json()["variables"]["likeState"].str)
        // Another state in the answer: not done. No album in it: an error.
        answer(likeAnswer("B0ALB00022", "NEUTRAL"))
        assertEquals(false, amazon.setAlbumSaved("B0ALB00022", saved = true))
        answer("""{"data":{"setAlbumLikeState":null},"errors":[{"message":"Not an album","extensions":{"code":"INVALID_INPUT"}}]}""", 294)
        try { amazon.setAlbumSaved("B0TRK00001", saved = true); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("INVALID_INPUT")) }
    }

    @Test fun theBridgeListsSavesAndRemovesSavedAlbums() {
        val albums = BridgeCore.ALBUMS
        answer(likedPage(listOf(liked("B0ALB00031", "Vessels", "STARSET")), next = false))
        val listed = BridgeCore.call(app, "amazon.tracks", albums, null)
        assertEquals(null, listed.getString("error"))
        val j = parseJson(listed.getString("json")!!)
        assertEquals("B0ALB00031", j.arr[0]["id"].str)
        assertEquals("album", j.arr[0]["kind"].str)

        answer(likeAnswer("B0ALB00032", "LIKE"))
        answer(likeAnswer("B0ALB00033", "LIKE"))
        val added = BridgeCore.call(app, "amazon.add", albums, android.os.Bundle().apply {
            putStringArray("ids", arrayOf("B0ALB00032", "B0ALB00033"))
            putStringArray("titles", arrayOf("Lo-files", "Vessels"))
        })
        assertEquals(null, added.getString("error"))
        assertEquals(emptyList<String>(), added.getStringArray("duplicates")!!.toList())
        assertEquals(listOf("POSITIVE", "POSITIVE"), (1..2).map { call(it).json()["variables"]["likeState"].str })

        // One Amazon leaves liked comes back as kept: the sync counts it as not removed.
        answer(likeAnswer("B0ALB00032", "NEUTRAL"))
        answer(likeAnswer("B0ALB00033", "LIKE"))
        val removed = BridgeCore.call(app, "amazon.remove", albums, android.os.Bundle().apply {
            putStringArray("ids", arrayOf("B0ALB00032", "B0ALB00033"))
            putStringArray("entryIds", arrayOf("", ""))
        })
        assertEquals(null, removed.getString("error"))
        assertEquals(listOf("B0ALB00033"), removed.getStringArray("kept")!!.toList())
        assertEquals(listOf("NEUTRAL", "NEUTRAL"), (3..4).map { call(it).json()["variables"]["likeState"].str })

        // An album Amazon does not save fails the call: never counted as added.
        answer(likeAnswer("B0ALB00034", "NEUTRAL"))
        val refused = BridgeCore.call(app, "amazon.add", albums, android.os.Bundle().apply { putStringArray("ids", arrayOf("B0ALB00034")) })
        assertTrue(refused.getString("error")!!.contains("did not save 1 of 1"))
        assertEquals(6, BridgeMock.calls.size)
    }

    // ---- followed artists: LibraryArtistsPage, toggleFollowArtist, searchArtistsResult (made-up artists)

    /** A followed artist as LibraryArtistsPage lists it; [followed] null: no followsContext. */
    private fun followed(id: String, name: String, followed: Boolean? = true) = """{"node":{"id":"$id","__typename":"Artist","uri":"amzn:artist:$id",
        "name":${q(name)},"images":[],"playParams":{"id":"p","selections":["PLAY"]},
        "followsContext":${followed?.let { """{"isFollowed":$it,"__typename":"FollowsContext"}""" } ?: "null"}},"metricId":null,"__typename":"LikedArtistEdge"}"""

    private fun artistsPage(edges: List<String>, next: Boolean, token: String? = "page-token") = """{"data":{"user":{"id":"U1","likedArtists":{
        "edges":[${edges.joinToString(",")}],
        "pageInfo":{"hasNextPage":$next,"endCursor":null,"token":${token?.let { q(it) } ?: "null"},"hasPreviousPage":null,"startCursor":null}}}}}"""

    private fun followAnswer(id: String, isFollowed: Boolean) = """{"data":{"${if (isFollowed) "followArtist" else "unfollowArtist"}":{"artist":{"__typename":"Artist",
        "id":"$id","uri":"amzn:artist:$id","followsContext":{"isFollowed":$isFollowed}},"__typename":"FollowArtistResponse"}}}"""

    @Test fun followedArtistsAreListedPageByPage() {
        answer(artistsPage((1..100).map { followed("B0ART1%04d".format(it), "Artist $it") }, next = true, token = "tok-1"))
        answer(artistsPage(listOf(followed("B0ART20001", "Unfollowed", followed = false), followed("B0ART20002", "STARSET", followed = null)), next = false))
        val r = amazon.followedArtists()
        assertEquals(101, r.size)
        assertEquals("B0ART20002", r.last().id)
        assertEquals("STARSET", r.last().title)
        assertEquals(listOf("STARSET"), r.last().artists)
        assertEquals("artist", r.last().kind)
        val first = call(0).json()
        assertEquals("LibraryArtistsPage", first["operationName"].str)
        assertEquals("23525956998ec205f891c5949bd118f9833dd33500c9f82f2566b7b38a89b012", first["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals("true", first["variables"]["isAuthenticated"].toString())
        assertEquals(null, first["variables"]["afterCursor"])
        assertEquals("tok-1", call(1).json()["variables"]["afterCursor"].str)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun anArtistIsFollowedAndUnfollowedWithToggleFollowArtist() {
        answer(followAnswer("B0ART00001", true))
        answer(followAnswer("B0ART00001", false))
        assertEquals(true, amazon.setArtistFollowed("B0ART00001", follow = true))
        assertEquals(true, amazon.setArtistFollowed("B0ART00001", follow = false))
        val f = call(0).json()
        assertEquals("toggleFollowArtist", f["operationName"].str)
        assertEquals("9df6e7bd24fccf6f7a626ab512f43d696b8ee8b6221050f5c4374b374c20d237", f["extensions"]["persistedQuery"]["sha256Hash"].str)
        assertEquals("B0ART00001", f["variables"]["artistId"].str)
        // The state before the tap, as the player sends it.
        assertEquals("false", f["variables"]["isFollowing"].toString())
        assertEquals("true", call(1).json()["variables"]["isFollowing"].toString())
        answer(followAnswer("B0ART00002", false))
        assertEquals(false, amazon.setArtistFollowed("B0ART00002", follow = true))
        answer("""{"data":{"followArtist":null},"errors":[{"message":"Unknown artist","extensions":{"code":"NOT_FOUND"}}]}""", 294)
        try { amazon.setArtistFollowed("B0ART00003", follow = true); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("NOT_FOUND")) }
    }

    @Test fun artistsAreSearchedAmongArtistsByHashThenWithTheText() {
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(AmazonQueries.SEARCH_ARTISTS_RESULT.toByteArray())
        assertEquals(AmazonQueries.SEARCH_ARTISTS_RESULT_HASH, sha.joinToString("") { "%02x".format(it) })
        assertTrue(AmazonQueries.SEARCH_ARTISTS_RESULT.startsWith("query searchArtistsResult(\$query: String!, \$nextPageToken: String) {\n"))
        answer("""{"errors":[{"message":"PersistedQueryNotFound","extensions":{"code":"PERSISTED_QUERY_NOT_FOUND"}}]}""")
        answer("""{"data":{"searchArtists":{"edgeCount":3,"edges":[
            {"node":{"__typename":"Artist","id":"B0ART00011","name":"STARSET","uri":"amzn:artist:B0ART00011"}},
            {"node":{"__typename":"Artist","id":"B0ART00011","name":"STARSET","uri":"amzn:artist:B0ART00011"}},
            {"node":${node(9, "Starset")}}],"pageInfo":{"hasNextPage":false,"token":null}}}}""")
        val r = BridgeCore.call(app, "amazon.search", "STARSET", android.os.Bundle().apply { putString("kind", "artist") })
        assertEquals(null, r.getString("error"))
        val j = parseJson(r.getString("json")!!)
        assertEquals(1, j.arr.size)
        assertEquals("B0ART00011", j.arr[0]["id"].str)
        assertEquals("artist", j.arr[0]["kind"].str)
        assertEquals("searchArtistsResult", call(0).json()["operationName"].str)
        assertEquals("STARSET", call(0).json()["variables"]["query"].str)
        assertEquals(AmazonQueries.SEARCH_ARTISTS_RESULT, call(1).json()["query"].str)
    }

    @Test fun theBridgeListsFollowsAndUnfollowsArtists() {
        val artists = BridgeCore.ARTISTS
        answer(artistsPage(listOf(followed("B0ART00021", "STARSET")), next = false))
        val listed = BridgeCore.call(app, "amazon.tracks", artists, null)
        assertEquals(null, listed.getString("error"))
        assertEquals("B0ART00021", parseJson(listed.getString("json")!!).arr[0]["id"].str)

        answer(followAnswer("B0ART00022", true))
        val added = BridgeCore.call(app, "amazon.add", artists, android.os.Bundle().apply { putStringArray("ids", arrayOf("B0ART00022")) })
        assertEquals(null, added.getString("error"))
        assertEquals("toggleFollowArtist", call(1).json()["operationName"].str)

        answer(followAnswer("B0ART00022", false))
        answer(followAnswer("B0ART00023", true))
        val removed = BridgeCore.call(app, "amazon.remove", artists, android.os.Bundle().apply {
            putStringArray("ids", arrayOf("B0ART00022", "B0ART00023")); putStringArray("entryIds", arrayOf("", ""))
        })
        assertEquals(listOf("B0ART00023"), removed.getStringArray("kept")!!.toList())

        answer(followAnswer("B0ART00024", false))
        val refused = BridgeCore.call(app, "amazon.add", artists, android.os.Bundle().apply { putStringArray("ids", arrayOf("B0ART00024")) })
        assertTrue(refused.getString("error")!!.contains("did not follow 1 of 1 artists"))
        assertEquals(5, BridgeMock.calls.size)
    }

    // ---- the heart (23/12/2026): addTrackToPlaylist answers SERVICE_ERROR for the playlist of liked songs, and
    // LikedAlbumsPage and LibraryArtistsPage are no longer known by November's hashes.

    private val myLikes = "0a1b2c3d4e5f60718293a4b5c6d7e8f9"
    private fun heart(id: String, state: String?) = """{"data":{"setTrackLikeState":{"track":{"__typename":"Track","id":"$id","uri":"amzn:track:$id",
        "likesContext":${state?.let { """{"state":"$it","__typename":"LikesContext"}""" } ?: "null"}},"__typename":"SetTrackLikeStateResponse"}}}"""
    private fun heartRefused(code: String) = """{"data":{"setTrackLikeState":null},"errors":[{"message":"No","extensions":{"code":"$code"}}]}"""
    private fun like(vararg ids: String, partial: Boolean = true) = BridgeCore.call(app, "amazon.add", myLikes, android.os.Bundle().apply {
        putStringArray("ids", arrayOf(*ids)); putStringArray("titles", ids.map { "Song $it" }.toTypedArray()); putBoolean("partial", partial)
    })
    private fun hashOf(i: Int) = call(i).json()["extensions"]["persistedQuery"]["sha256Hash"].str

    @Before fun quickHearts() { AmazonClient.likePauseMs = 0; AmazonClient.settleMs = listOf(0L, 0L) }

    @Test fun theLikesPlaylistIsToldByItsIdAsThePlayerDoes() {
        assertTrue(AmazonClient.isMyLikes(myLikes))
        for (other in listOf("0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", "B0ASIN0001", BridgeCore.ALBUMS, "PL1", null)) assertEquals(false, AmazonClient.isMyLikes(other))
    }

    @Test fun aSongGoesIntoTheLikesPlaylistWithItsHeartOnly() {
        // Liked already or not, Amazon answers the same: both are done.
        answer(heart("B0ASIN0001", "LIKE")); answer(heart("B0ASIN0002", "LIKE"))
        val b = like("B0ASIN0001", "B0ASIN0002")
        assertEquals(null, b.getString("error"))
        for (k in listOf("duplicates", "refused", "notAdded")) assertEquals(k, 0, b.getStringArray(k)!!.size)
        assertEquals(listOf("likeTrack", "likeTrack"), (0..1).map { call(it).json()["operationName"].str })
        assertEquals(AmazonQueries.LIKE_TRACK_HASH, hashOf(0))
        val v = call(1).json()["variables"]
        assertEquals("B0ASIN0002", v["trackId"].str)
        assertEquals("LIKE", v["likeState"].str)
        assertEquals("true", v["isAuthenticated"].toString())
        assertEquals(2, BridgeMock.calls.size)
        // A playlist of the user's own is added to as ever.
        answer("""{"data":{"appendTracks":{"id":"PL1"}}}""")
        BridgeCore.call(app, "amazon.add", "PL1", android.os.Bundle().apply { putStringArray("ids", arrayOf("B0ASIN0001")) })
        assertEquals("addTrackToPlaylist", call(2).json()["operationName"].str)
    }

    @Test fun theHeartsTextGoesOnceAmazonForgetsItsHash() {
        answer(unknown); answer(heart("B0ASIN0001", "LIKE"))
        assertEquals(null, like("B0ASIN0001").getString("error"))
        assertEquals(null, call(0).json()["query"].str)
        assertEquals(AmazonQueries.LIKE_TRACK, call(1).json()["query"].str)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun aSongAmazonRefusesIsNamedAndTheOthersAreLiked() {
        answer(heart("B0ASIN0001", "LIKE")); answer(heartRefused("NOT_FOUND"), 294); answer(heart("B0ASIN0003", "LIKE"))
        val b = like("B0ASIN0001", "B0ASIN0002", "B0ASIN0003")
        assertEquals(null, b.getString("error"))
        assertEquals(listOf("B0ASIN0002"), b.getStringArray("refused")!!.toList())
        assertEquals(listOf("Amazon Music did not like \"Song B0ASIN0002\" (NOT_FOUND)"), b.getStringArray("refusedWhy")!!.toList())
        // An app older than this answer is told with an error: never counted as added.
        answer(heartRefused("NOT_FOUND"), 294)
        assertTrue(like("B0ASIN0002", partial = false).getString("error")!!.contains("NOT_FOUND"))
    }

    @Test fun refusedFromTheFirstSongOnLikingStops() {
        repeat(8) { answer(heartRefused("SERVICE_ERROR"), 294) }
        assertEquals("Amazon Music did not like \"Song B0ASIN0005\" (SERVICE_ERROR)", like(*(1..8).map { "B0ASIN000$it" }.toTypedArray()).getString("error"))
        assertEquals(5, BridgeMock.calls.size)
    }

    @Test fun aLimitStopsLikingAtOnceAndKeepsWhatWasDone() {
        for (limit in listOf("too many requests" to 429, heartRefused("TOO_MANY_REQUESTS") to 294, heartRefused("THROTTLED") to 200)) {
            BridgeMock.calls.clear()
            answer(heart("B0ASIN0001", "LIKE")); answer(limit.first, limit.second)
            val b = like("B0ASIN0001", "B0ASIN0002", "B0ASIN0003")
            assertEquals(null, b.getString("error"))
            assertEquals(listOf("B0ASIN0002", "B0ASIN0003"), b.getStringArray("notAdded")!!.toList())
            assertTrue(b.getString("notAddedWhy")!!.startsWith("Amazon Music"))
            assertEquals(2, BridgeMock.calls.size)
        }
    }

    @Test fun aHeartAnsweredWithoutAStateIsLookedForInThePlaylistWhichCanBeLate() {
        answer(heart("B0ASIN0001", null)); answer(heart("B0ASIN0002", null))
        answer(listing()); answer(listing("0:u0" to node(1))); answer(listing("0:u0" to node(1)))
        val b = like("B0ASIN0001", "B0ASIN0002")
        assertEquals(listOf("B0ASIN0002"), b.getStringArray("refused")!!.toList())
        assertTrue(b.getStringArray("refusedWhy")!!.single().contains("not confirmed"))
        assertEquals(myLikes, call(2).json()["variables"]["id"].str)
        assertEquals(5, BridgeMock.calls.size)
    }

    private fun reads() = BridgeMock.calls.indices.count { call(it).json()["operationName"].str == "playlistDetail" }

    @Test fun answersWithoutAStateReadThePlaylistForTwoBlocksOnly() {
        val logs = ArrayList<String>()
        BridgeNet.logSink = { tag, m -> logs += "[$tag] $m" }
        try {
            for (i in 1..2) { answer(heart("B0ASIN000$i", null)); answer(listing(*(1..i).map { "$it:u$it" to node(it) }.toTypedArray())) }
            for (i in 1..2) assertEquals(0, like("B0ASIN000$i").getStringArray("refused")!!.size)
            assertEquals(2, reads())
            assertTrue(logs.toString(), logs.any { it.contains("the playlist is not read again for the next ones") })
            // A long sync goes on without reading it again.
            for (i in 3..9) { answer(heart("B0ASIN000$i", null)); assertEquals(0, like("B0ASIN000$i").getStringArray("refused")!!.size) }
            assertEquals(2, reads())
        } finally { BridgeNet.logSink = null }
    }

    @Test fun likesThePlaylistNeverConfirmsStopAfterTwoBlocks() {
        repeat(2) { i ->
            answer(heart("B0ASIN000$i", null)); repeat(3) { answer(listing()) }
            assertEquals(1, like("B0ASIN000$i").getStringArray("refused")!!.size)
        }
        assertEquals(6, reads())
        answer(heart("B0ASIN0003", null))
        assertTrue(like("B0ASIN0003").getString("error")!!.contains("does not confirm"))
        assertEquals(6, reads())
    }

    @Test fun aLimitReadsNothingMore() {
        answer(heart("B0ASIN0001", null)); answer("too many requests", 429)
        assertEquals(listOf("B0ASIN0001", "B0ASIN0002"), like("B0ASIN0001", "B0ASIN0002").getStringArray("notAdded")!!.toList())
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun aRefusalsTextCarriesNoToken() {
        answer("""{"data":{"setTrackLikeState":null},"errors":[{"message":"Refused for Atna|abcDEF123456"}]}""", 294)
        val why = like("B0ASIN0001").getStringArray("refusedWhy")!!.single()
        assertTrue(why, why.contains("Refused for [token]") && !why.contains("abcDEF"))
    }

    @Test fun removingFromTheLikesPlaylistTakesTheHeartOff() {
        fun unlike(partial: Boolean) = BridgeCore.call(app, "amazon.remove", myLikes, android.os.Bundle().apply {
            putStringArray("ids", arrayOf("B0ASIN0001", "B0ASIN0002", "B0ASIN0003", "B0ASIN0004")); putStringArray("entryIds", arrayOf("0:u0", "1:u1", "2:u2", "3:u3"))
            if (partial) putBoolean("partial", true)
        })
        answer(heart("B0ASIN0001", "NEUTRAL")); answer(heart("B0ASIN0002", "LIKE")); answer("slow down", 429)
        val b = unlike(partial = true)
        // Kept: the one Amazon refused. The one it limited, and the one never asked, were not refused.
        assertEquals(null, b.getString("error"))
        assertEquals(listOf("B0ASIN0002"), b.getStringArray("kept")!!.toList())
        assertEquals(listOf("B0ASIN0003", "B0ASIN0004"), b.getStringArray("left")!!.toList())
        assertTrue(b.getString("leftWhy")!!.contains("429"))
        assertEquals("likeTrack", call(0).json()["operationName"].str)
        assertEquals("NEUTRAL", call(0).json()["variables"]["likeState"].str)
        assertEquals(3, BridgeMock.calls.size)
        // An app that does not know "left" gets an error, as from any limit: never counted as removed.
        answer(heart("B0ASIN0001", "NEUTRAL")); answer("slow down", 429)
        assertTrue(unlike(partial = false).getString("error")!!.contains("429"))
    }

    @Test fun theLikesPlaylistIsNeverRenamedNorDeleted() {
        for (m in listOf("amazon.delete", "amazon.rename", "amazon.visibility")) assertTrue(BridgeCore.call(app, m, myLikes, android.os.Bundle().apply { putString("name", "X") }).getString("error")!!.contains("cannot be renamed, deleted"))
        assertEquals(0, BridgeMock.calls.size)
    }

    @Test fun savedAlbumsAndArtistsGoOnWithThePlayersNewListsWhereNovembersAreForgotten() {
        answer(unknown)
        answer(likedPage((1..100).map { liked("B0ALB1%04d".format(it), "Album $it", "Band") }, next = true, token = "tok-1"))
        answer(likedPage(listOf(liked("B0ALB10101", "Album 101", "Band")), next = false))
        assertEquals(101, amazon.savedAlbums().size)
        // The new hash goes at once from the second page on, with the same variables and no text.
        assertEquals(listOf(AmazonQueries.LIKED_ALBUMS_HASH, AmazonQueries.LIKED_ALBUMS_HASH), (1..2).map { hashOf(it) })
        assertEquals("tok-1", call(2).json()["variables"]["afterCursor"].str)
        assertEquals(null, call(1).json()["query"].str)
        // Neither hash known: the player's text, under its own hash.
        answer(unknown); answer(unknown); answer(artistsPage(listOf(followed("B0ART00021", "STARSET")), next = false))
        assertEquals(listOf("STARSET"), amazon.followedArtists().map { it.title })
        assertEquals(AmazonQueries.FOLLOWED_ARTISTS_HASH, hashOf(5))
        assertEquals(AmazonQueries.FOLLOWED_ARTISTS, call(5).json()["query"].str)
        assertEquals(6, BridgeMock.calls.size)
    }

    @Test fun savingAnAlbumAndFollowingAnArtistSendTheirTextWhenForgotten() {
        answer(unknown); answer(likeAnswer("B0ALB00021", "LIKE"))
        assertEquals(true, amazon.setAlbumSaved("B0ALB00021", saved = true))
        assertEquals(AmazonQueries.LIKE_ALBUM, call(1).json()["query"].str)
        answer(unknown); answer(followAnswer("B0ART00001", true))
        assertEquals(true, amazon.setArtistFollowed("B0ART00001", follow = true))
        assertEquals(AmazonQueries.TOGGLE_FOLLOW, call(3).json()["query"].str)
    }

    @Test fun theHeartsAndListsHashesAreTheirTexts() {
        for ((hash, text) in mapOf(
            AmazonQueries.LIKE_TRACK_HASH to AmazonQueries.LIKE_TRACK, AmazonQueries.LIKE_ALBUM_HASH to AmazonQueries.LIKE_ALBUM,
            AmazonQueries.TOGGLE_FOLLOW_HASH to AmazonQueries.TOGGLE_FOLLOW, AmazonQueries.LIKED_ALBUMS_HASH to AmazonQueries.LIKED_ALBUMS,
            AmazonQueries.FOLLOWED_ARTISTS_HASH to AmazonQueries.FOLLOWED_ARTISTS,
            AmazonQueries.PURCHASED_HASH to AmazonQueries.PURCHASED, AmazonQueries.UPDATE_DETAILS_HASH to AmazonQueries.UPDATE_DETAILS,
        )) assertEquals(hash, java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })
    }

    @Test fun aSongNotAddedIsNamedByItsTitle() {
        answer("""{"data":{"appendTracks":null},"errors":[{"message":"Service error","extensions":{"code":"SERVICE_ERROR"}}]}""", 294)
        val b = BridgeCore.call(app, "amazon.add", "PL1", android.os.Bundle().apply { putStringArray("ids", arrayOf("B0ASIN0001")); putStringArray("titles", arrayOf("Black Magic")) })
        assertEquals("Amazon Music did not add \"Black Magic\" (SERVICE_ERROR)", b.getString("error"))
    }

    private fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()

    // ---- playlist pictures (2.3)

    private fun coverFixture(name: String) = javaClass.getResource("/covers/$name")!!.readText()

    @Test fun libraryPlaylistsCarryAPictureWhereTheAnswerHasOne() {
        answer(coverFixture("amazon-gql-playlists.json"))
        val ls = amazon.libraryPlaylists()
        assertEquals("https://m.media-amazon.com/images/I/41ExampleA._SX300_.jpg", ls[0].image)
        assertEquals("https://m.media-amazon.com/images/I/51ExampleB.jpg", ls[1].image)
        org.junit.Assert.assertNull(ls[2].image)
    }
}
