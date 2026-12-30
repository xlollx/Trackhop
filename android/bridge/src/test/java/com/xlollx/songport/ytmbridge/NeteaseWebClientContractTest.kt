package com.xlollx.songport.ytmbridge

import android.app.Application
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.URLDecoder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * NetEase Cloud Music through music.163.com's web player, against a stand-in site that keeps one
 * account's playlists. The shapes follow the site's public answers and NeteaseCloudMusicApi's
 * documentation, with made-up values: no real account, cookie or song here. The signed-in calls were
 * never tried against the live service, so these tests pin what [NeteaseWebClient] sends and how it
 * reads an answer, not what NetEase accepts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NeteaseWebClientContractTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var c: NeteaseWebClient
    private val key = "abcdefghijklmnop"
    private val session = "sess" + "a1B2".repeat(30)

    private class Call(val path: String, val sent: JsonObject, val request: RecordedRequest)
    private val seen = ArrayList<Call>()
    /** The stand-in's playlists: the songs of each, newest first, as the site puts them. */
    private val lists = LinkedHashMap<String, MutableList<String>>()
    /** An answer of the test's own in place of the stand-in's. */
    private var instead: (Call) -> String? = { null }

    @Before fun setUp() {
        BridgeMock.start()
        NeteaseWebClient.gapMs = 0; NeteaseWebClient.writeGapMs = 0; NeteaseWebClient.retryWaitMs = 1
        NeteaseWebClient.release()
        NeteaseWebClient.Envelope.newKey = { key }
        app = RuntimeEnvironment.getApplication()
        NeteaseBridge.session.clear(app)
        NeteaseBridge.session.save(app, "MUSIC_U=$session; __csrf=c5rf", "Listener")
        lists["500"] = mutableListOf("3", "2", "1")
        lists["501"] = mutableListOf("11", "12", "13")
        BridgeMock.fixed = { r -> site(r) }
        c = NeteaseWebClient(app)
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }; BridgeMock.stop(); NeteaseBridge.session.clear(app)
        NeteaseWebClient.gapMs = 600; NeteaseWebClient.writeGapMs = 4_000; NeteaseWebClient.retryWaitMs = 2_000
        NeteaseWebClient.release()
        NeteaseWebClient.Envelope.newKey = NeteaseWebClient.Envelope::random
    }

    private fun form(r: RecordedRequest) = r.body.clone().readUtf8().split('&').filter { it.contains('=') }
        .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    private fun unwrap(text: String, k: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(k.toByteArray(), "AES"), IvParameterSpec("0102030405060708".toByteArray()))
        return String(cipher.doFinal(Base64.getDecoder().decode(text)), Charsets.UTF_8)
    }

    private fun site(r: RecordedRequest): MockResponse {
        val path = r.requestUrl!!.encodedPath
        val sent = form(r)["params"]?.let { parseJson(unwrap(unwrap(it, key), "0CoJUm6Qyw8W8jud")) as JsonObject } ?: JsonObject(emptyMap())
        val call = Call(path.removePrefix("/weapi/"), sent, r)
        synchronized(seen) { seen += call }
        return MockResponse().setBody(instead(call) ?: answer(call))
    }

    private fun ids(json: String?) = Regex("\\d+").findAll(json.orEmpty()).map { it.value }.toList()

    private fun songJson(id: String, extra: String = "") =
        """{"id":$id,"name":"歌 $id","ar":[{"id":9,"name":"Singer $id"},{"id":8,"name":" "}],"al":{"id":7,"name":"Album $id"},"dt":200000,"publishTime":1623000000000,"mark":1048576$extra}"""

    private fun answer(call: Call): String = when (call.path) {
        "nuser/account/get" -> """{"code":200,"account":{"id":42},"profile":{"userId":42,"nickname":"Listener"}}"""
        "user/playlist" -> """{"code":200,"more":false,"playlist":[
            {"id":500,"name":"Listener喜欢的音乐","specialType":5,"trackCount":3,"creator":{"userId":42}},
            {"id":501,"name":"Mine","specialType":0,"trackCount":3,"description":"d","coverImgUrl":"http://p1.example/a.jpg","creator":{"userId":42}},
            {"id":502,"name":"Followed","specialType":0,"trackCount":9,"description":null,"creator":{"userId":7}}]}"""
        "v6/playlist/detail" -> lists[call.sent["id"].str]?.let { l ->
            """{"code":200,"playlist":{"id":${call.sent["id"].str},"trackCount":${l.size},"tracks":[],"trackIds":[${l.joinToString(",") { """{"id":$it,"at":1700000000000}""" }}]}}"""
        } ?: """{"code":404}"""
        "v3/song/detail" -> """{"code":200,"songs":[${ids(call.sent["c"].str).joinToString(",") { songJson(it) }}]}"""
        "playlist/create" -> { lists["600"] = mutableListOf(); """{"code":200,"id":600,"playlist":{"id":600,"name":"${call.sent["name"].str}"}}""" }
        "playlist/manipulate/tracks" -> manipulate(call)
        else -> """{"code":200}"""
    }

    /** As the site does it: new songs on top, the whole batch refused where one is there already, a song named twice taken once. */
    private fun manipulate(call: Call): String {
        val list = lists.getValue(call.sent["pid"].str!!)
        val named = ids(call.sent["trackIds"].str).distinct()
        when (call.sent["op"].str) {
            "add" -> { if (named.any { it in list }) return """{"code":502,"message":"歌单内歌曲重复"}"""; list.addAll(0, named) }
            "del" -> list.removeAll(named)
            "update" -> { assertEquals(list.toSet(), named.toSet()); list.clear(); list.addAll(named) }
        }
        return """{"code":200}"""
    }

    private fun calls(path: String) = seen.filter { it.path == path }
    private fun failure(block: () -> Unit): Throwable { try { block() } catch (e: Throwable) { return e }; fail("nothing thrown"); throw IllegalStateException() }

    // ---- the envelope

    @Test fun theEnvelopeIsTheSitesOwn() {
        val s = NeteaseWebClient.Envelope.seal("""{"a":"é"}""", key)
        assertEquals("+5vuDRjmbvogxEQhrGVesbpQlQE7buNNWwJdnxJ+KfI=", s.params)
        assertEquals(
            "d15a1683c992095d0c234c19966605c5c5964911268bbeda8cb8d08d834913e59d53b32358903a121b5fca784c1f5ae44951fd02524df58ecc98e52cc7cf8689b42c2e93ddf05b0592512d87f5960467e2f086c018849d76014d323500e30f13ef4cafbb0cf5a66731a3f1776c75ca35d0062dac70a3e33245afabcf47938487",
            s.key,
        )
    }

    @Test fun everyCallHasItsOwnKey() {
        val a = NeteaseWebClient.Envelope.random()
        assertEquals(16, a.length)
        assertFalse(a == NeteaseWebClient.Envelope.random())
    }

    @Test fun aSignedInCallCarriesTheSessionAndItsToken() {
        assertEquals("Listener", c.probe())
        val r = seen.single().request
        assertEquals("music.163.com", r.getHeader(BridgeMock.ORIGINAL_HOST))
        assertEquals("/weapi/nuser/account/get", r.requestUrl!!.encodedPath)
        assertEquals("c5rf", r.requestUrl!!.queryParameter("csrf_token"))
        assertEquals("c5rf", seen.single().sent["csrf_token"].str)
        assertTrue(r.getHeader("Cookie")!!.contains("MUSIC_U=$session"))
    }

    // ---- reading

    @Test fun thePlaylistsLeaveTheLikedSongsOutAndSayWhoseTheyAre() {
        val l = c.playlists()
        assertEquals(listOf("501", "502"), l.map { it.id })
        assertEquals(listOf(true, false), l.map { it.owned })
        assertEquals("https://p1.example/a.jpg", l[0].image)
        assertEquals("d", l[0].description)
    }

    @Test fun theSongsComeInThePlaylistsOrderWithTheirData() {
        val t = c.tracks("501")
        assertEquals(listOf("11", "12", "13"), t.map { it.id })
        assertEquals("歌 11", t[0].title)
        assertEquals(listOf("Singer 11"), t[0].artists)
        assertEquals(200_000L, t[0].durationMs)
        assertEquals(1_700_000_000_000L, t[0].addedAt)
        assertEquals(2021, t[0].year)
        assertEquals(true, t[0].explicit)
        assertNull(t[0].available)
    }

    @Test fun theLikedSongsAreTheAccountsOwnPlaylist() {
        assertEquals(listOf("3", "2", "1"), c.liked().map { it.id })
        assertEquals("500", calls("v6/playlist/detail").single().sent["id"].str)
    }

    @Test fun aLongPlaylistIsReadInParts() {
        lists["501"] = (1..1100).map { "$it" }.toMutableList()
        assertEquals((1..1100).map { "$it" }, c.tracks("501").map { it.id })
        assertEquals(3, calls("v3/song/detail").size)
    }

    @Test fun aPlaylistAnsweredInPartIsAnErrorNotAShorterPlaylist() {
        instead = { if (it.path == "v6/playlist/detail") """{"code":200,"playlist":{"trackCount":400,"trackIds":[{"id":1}]}}""" else null }
        assertTrue(failure { c.tracks("501") }.message!!.contains("only 1 of the playlist's 400"))
    }

    @Test fun aSongNoLongerLicensedIsListedAsNotPlayable() {
        instead = { if (it.path == "v3/song/detail") """{"code":200,"songs":[${songJson("11", ""","noCopyrightRcmd":{"type":1}""")},${songJson("12")},${songJson("13")}]}""" else null }
        assertEquals(listOf(false, null, null), c.tracks("501").map { it.available })
    }

    @Test fun theSavedAlbumsAndTheFollowedArtistsAreReadWhole() {
        instead = { call ->
            when (call.path) {
                "album/sublist" -> if (call.sent["offset"].long == 0L) """{"code":200,"count":2,"hasMore":true,"data":[{"id":70,"name":"One","artists":[{"name":"A"}],"subTime":1700000000000}]}"""
                else """{"code":200,"count":2,"hasMore":false,"data":[{"id":71,"name":"Two","artist":{"name":"B"}}]}"""
                "artist/sublist" -> """{"code":200,"count":1,"hasMore":false,"data":[{"id":80,"name":"C"}]}"""
                else -> null
            }
        }
        val albums = c.library(artists = false)
        assertEquals(listOf("70" to listOf("A"), "71" to listOf("B")), albums.map { it.id to it.artists })
        assertEquals("album", albums[0].kind)
        assertEquals(listOf("80" to "artist"), c.library(artists = true).map { it.id to it.kind })
    }

    @Test fun aSearchGoesWithoutTheAccount() {
        BridgeMock.fixed = { r ->
            synchronized(seen) { seen += Call(r.requestUrl!!.encodedPath, JsonObject(emptyMap()), r) }
            MockResponse().setBody("""{"code":200,"result":{"songs":[${songJson("21")},${songJson("21")}],"albums":[{"id":70,"name":"One","artist":{"name":"A"}}]}}""")
        }
        assertEquals(listOf("21"), c.search("稻香 周杰伦").map { it.id })
        val r = seen.single()
        assertEquals("/api/cloudsearch/pc", r.path)
        assertNull(r.request.getHeader("Cookie"))
        assertEquals("稻香 周杰伦", form(r.request)["s"])
        assertEquals("1", form(r.request)["type"])
        assertEquals(listOf("70"), c.search("One", "album").map { it.id })
        assertEquals("10", form(seen.last().request)["type"])
        assertTrue(c.search(" ").isEmpty())
    }

    // ---- writing

    @Test fun aNewPlaylistIsPrivateAndKeepsItsDescription() {
        val p = c.create("New", "About it")
        assertEquals("600", p.id)
        assertEquals("10", calls("playlist/create").single().sent["privacy"].str)
        assertEquals("About it", calls("playlist/desc/update").single().sent["desc"].str)
    }

    @Test fun aDescriptionRefusedDoesNotLoseTheNewPlaylist() {
        instead = { if (it.path == "playlist/desc/update") """{"code":400}""" else null }
        assertEquals("600", c.create("New", "About it").id)
    }

    @Test fun newSongsEndUpAtTheEndInTheirOrder() {
        val a = c.add("501", listOf("21", "22"))
        assertEquals(listOf("11", "12", "13", "21", "22"), lists["501"])
        assertTrue(a.had.isEmpty() && a.missing.isEmpty())
        assertEquals(listOf("add", "update"), calls("playlist/manipulate/tracks").map { it.sent["op"].str })
        assertEquals("""["21","22"]""", calls("playlist/manipulate/tracks")[0].sent["trackIds"].str)
    }

    @Test fun songsAlreadyThereAreSaidAndNotSent() {
        assertEquals(listOf("12"), c.add("501", listOf("12", "21")).had)
        assertEquals("""["21"]""", calls("playlist/manipulate/tracks")[0].sent["trackIds"].str)
        seen.clear()
        assertEquals(listOf("21"), c.add("501", listOf("21")).had)
        assertTrue(calls("playlist/manipulate/tracks").isEmpty())
    }

    /** NetEase may see as the same song one with another number: one of those must not cost the rest of its batch. */
    @Test fun aBatchRefusedForOneSongIsHalvedUntilThatOneIsAlone() {
        instead = { if (it.sent["op"].str == "add" && "23" in ids(it.sent["trackIds"].str)) """{"code":502}""" else null }
        val a = c.add("501", listOf("21", "22", "23", "24"))
        assertEquals(listOf("23"), a.had.toList())
        assertEquals(setOf("11", "12", "13", "21", "22", "24"), lists["501"]!!.toSet())
    }

    @Test fun aSongAcceptedAndNotListedIsSaid() {
        instead = { if (it.sent["op"].str == "add") """{"code":200}""" else null }
        assertEquals(listOf("21"), c.add("501", listOf("21")).missing)
    }

    @Test fun aLikedSongIsAddedToTheLikedPlaylistAndStaysOnTop() {
        c.add(NeteaseWebClient.LIKED, listOf("21"))
        assertEquals(listOf("21", "3", "2", "1"), lists["500"])
        assertEquals(listOf("add"), calls("playlist/manipulate/tracks").map { it.sent["op"].str })
        c.remove(NeteaseWebClient.LIKED, listOf("2"))
        assertEquals(listOf("21", "3", "1"), lists["500"])
    }

    @Test fun manySongsGoInBatchesOfFifty() {
        c.add("501", (100..219).map { "$it" })
        assertEquals(listOf(50, 50, 20), calls("playlist/manipulate/tracks").filter { it.sent["op"].str == "add" }.map { ids(it.sent["trackIds"].str).size })
        assertEquals(listOf("11", "12", "13") + (100..219).map { "$it" }, lists["501"])
    }

    @Test fun theOddRefusalIsSentOnceMoreWithTheSongsNamedTwice() {
        var first = true
        instead = { if (it.sent["op"].str == "add" && first) { first = false; """{"code":512}""" } else null }
        c.add("501", listOf("21"))
        assertEquals("""["21","21"]""", calls("playlist/manipulate/tracks")[1].sent["trackIds"].str)
        assertEquals(listOf("11", "12", "13", "21"), lists["501"])
    }

    @Test fun anotherOrderKeepsWhatItDoesNotName() {
        c.reorder("501", listOf("13", "11", "99"))
        assertEquals(listOf("13", "12", "11"), lists["501"])
        seen.clear()
        c.reorder("501", listOf("13", "12", "11"))
        assertTrue(calls("playlist/manipulate/tracks").isEmpty())
    }

    @Test fun albumsArtistsNamesAndDeletionsGoToTheirOwnCalls() {
        c.keep(listOf("70", "71"), artists = false, on = true)
        c.keep(listOf("80"), artists = true, on = false)
        c.rename("501", "Other")
        c.delete("501")
        assertEquals(listOf("album/sub", "album/sub", "artist/unsub", "playlist/update/name", "playlist/remove"), seen.map { it.path })
        assertEquals("Other", seen[3].sent["name"].str)
        assertEquals("[501]", seen[4].sent["ids"].str)
    }

    /** A write whose answer is lost may have arrived: sent again, it could do its work twice. */
    @Test fun aWriteIsNeverSentTwiceAfterALostAnswer() {
        BridgeMock.lost = { it.url.encodedPath.endsWith("playlist/create") }
        assertTrue(failure { c.create("New") }.message!!.contains("unreachable"))
        assertEquals(1, calls("playlist/create").size)
    }

    // ---- refusals

    @Test fun riskControlStopsEveryCallOfTheAccount() {
        instead = { if (it.path == "playlist/manipulate/tracks") """{"code":-462,"message":"绑定手机"}""" else null }
        assertTrue(failure { c.add("501", listOf("21")) }.message!!.contains("slow down"))
        val before = seen.size
        assertTrue(failure { c.playlists() }.message!!.contains("slow down"))
        assertTrue(failure { NeteaseWebClient(app).tracks("501") }.message!!.contains("slow down"))
        assertEquals("no call goes out during the pause", before, seen.size)
    }

    @Test fun anEndedSessionAsksToSignInAgain() {
        instead = { """{"code":301}""" }
        assertEquals(NeteaseWebClient.EXPIRED, failure { c.playlists() }.message)
        instead = { """{"code":200,"account":null,"profile":null}""" }
        assertEquals(NeteaseWebClient.EXPIRED, failure { c.probe() }.message)
    }

    @Test fun aRefusalSaysWhatNetEaseSaid() {
        instead = { """{"code":400,"message":"参数错误"}""" }
        assertTrue(failure { c.rename("501", "x") }.message!!.let { "400" in it && "参数错误" in it })
        instead = { """{"code":404}""" }
        assertTrue(failure { c.tracks("501") }.message!!.contains("no longer has it"))
    }

    // ---- the session

    @Test fun theSessionIsTakenFromWhateverWasCopied() {
        val whole = "MUSIC_U=$session; __csrf=c5rf"
        assertEquals(whole, NeteaseWebClient.sessionIn("_ntes=1; MUSIC_U=$session; __csrf=c5rf; x=y"))
        assertEquals(whole, NeteaseWebClient.sessionIn("curl 'https://music.163.com/' -H 'Cookie: __csrf=c5rf; MUSIC_U=$session'"))
        assertEquals("MUSIC_U=$session", NeteaseWebClient.sessionIn(" $session "))
        assertNull(NeteaseWebClient.sessionIn("MUSIC_A=visitor"))
        assertNull(NeteaseWebClient.sessionIn("hello"))
        assertFalse(NeteaseWebClient.signedIn("__csrf=c5rf; MUSIC_A=visitor"))
    }

    @Test fun theConnectorsCallsAnswerThroughTheCore() {
        val b = BridgeCore.call(app, "netease.status", null, null)
        assertTrue(b.getBoolean("connected"))
        assertTrue(BridgeCore.call(app, "netease.playlists", null, null).getString("json")!!.contains("\"501\""))
        val add = BridgeCore.call(app, "netease.add", "501", android.os.Bundle().apply { putStringArray("ids", arrayOf("12", "21")) })
        assertNull(add.getString("error"))
        assertEquals(listOf("12"), add.getStringArray("present")!!.toList())
        assertEquals(emptyList<String>(), add.getStringArray("missing")!!.toList())
        BridgeCore.call(app, "netease.disconnect", null, null)
        assertFalse(BridgeCore.call(app, "netease.status", null, null).getBoolean("connected"))
    }
}
