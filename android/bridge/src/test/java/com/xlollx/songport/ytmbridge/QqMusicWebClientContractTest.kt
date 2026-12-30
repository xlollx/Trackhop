package com.xlollx.songport.ytmbridge

import android.app.Application
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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

/**
 * QQ Music through y.qq.com's web player, against a stand-in site that keeps one account's playlists.
 * The shapes of the songs, of a playlist's page and of the suggestions follow the site's public
 * answers; those of the account and of the changes follow what is known of its web player. Made-up
 * values: no real account, cookie or song here. The signed-in calls were never tried against the
 * live service, so these tests pin what [QqMusicWebClient] sends and how it reads an answer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class QqMusicWebClientContractTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var c: QqMusicWebClient
    private val key = "Q_H_L_" + "a1B2".repeat(20)

    private class Call(val method: String, val param: JsonElement?, val comm: JsonElement?, val request: RecordedRequest)
    private class Kept(val tid: String, val dirId: Long, var name: String, val songs: MutableList<String>)
    private val seen = ArrayList<Call>()
    private val lists = ArrayList<Kept>()
    /** An answer of the test's own in place of the stand-in's. */
    private var instead: (Call) -> String? = { null }

    @Before fun setUp() {
        BridgeMock.start()
        QqMusicWebClient.gapMs = 0; QqMusicWebClient.writeGapMs = 0; QqMusicWebClient.retryWaitMs = 1
        app = RuntimeEnvironment.getApplication()
        QqMusicBridge.session.clear(app)
        QqMusicBridge.session.save(app, "uin=o0123456; qm_keyst=$key; tmeLoginType=2", "Listener")
        lists += Kept("9001", 201, "我喜欢", mutableListOf("3", "2", "1"))
        lists += Kept("9002", 5, "Mine", mutableListOf("11", "12", "13"))
        BridgeMock.fixed = { r -> site(r) }
        c = QqMusicWebClient(app)
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }; BridgeMock.stop(); QqMusicBridge.session.clear(app)
        QqMusicWebClient.gapMs = 400; QqMusicWebClient.writeGapMs = 1_500; QqMusicWebClient.retryWaitMs = 2_000
    }

    private fun site(r: RecordedRequest): MockResponse {
        val body = r.body.clone().readUtf8().takeIf { it.isNotEmpty() }?.let { parseJson(it) } ?: JsonNull
        val call = Call(body["req_0"]["method"].str ?: r.requestUrl!!.encodedPath, body["req_0"]["param"], body["comm"], r)
        synchronized(seen) { seen += call }
        return MockResponse().setBody(instead(call) ?: answer(call))
    }

    private fun ok(data: String) = """{"code":0,"req_0":{"code":0,"data":$data}}"""
    private fun refused(code: Int) = """{"code":0,"req_0":{"code":$code,"data":null}}"""

    private fun song(id: String, type: Int = 0) =
        """{"id":$id,"type":$type,"mid":"m$id","name":"歌 $id","title":"歌 $id","singer":[{"name":"Singer $id"},{"name":" "}],"album":{"name":"Album $id"},"interval":200,"time_public":"2003-07-31"}"""

    private fun answer(call: Call): String = when (call.method) {
        "GetPlaylistByUin" -> ok("""{"total":${lists.size},"bFinish":true,"v_playlist":[${lists.joinToString(",") { """{"tid":${it.tid},"dirId":${it.dirId},"dirName":"${it.name}","songNum":${it.songs.size},"dirPicUrl":"http://y.example/a.jpg"}""" }}]}""")
        "uniform_get_Dissinfo" -> {
            val l = lists.first { it.tid == call.param["disstid"].long.toString() }.songs
            val from = call.param["song_begin"].long!!.toInt()
            ok("""{"code":0,"dirinfo":{"songnum":${l.size}},"total_song_num":${l.size},"songlist":[${l.drop(from).take(30).joinToString(",") { song(it) }}]}""")
        }
        "GetLoginUserInfo" -> ok("""{"info":{"nick":"Listener"}}""")
        "AddPlaylist" -> { lists += Kept("9100", 6, call.param["dirName"].str!!, mutableListOf()); ok("""{"result":{"dirId":6}}""") }
        "DelPlaylist" -> { lists.removeAll { it.dirId == call.param["dirId"].long }; ok("{}") }
        "AddSonglist" -> { val l = lists.first { it.dirId == call.param["dirId"].long }.songs; ids(call).filter { it !in l }.let { l.addAll(0, it) }; ok("{}") }
        "DelSonglist" -> { lists.first { it.dirId == call.param["dirId"].long }.songs.removeAll(ids(call)); ok("{}") }
        "DoSearchForQQMusicDesktop" -> ok("""{"body":{"song":{"list":[${song("21")},${song("21")}]}}}""")
        "/splcloud/fcgi-bin/smartbox_new.fcg" -> """{"code":0,"data":{"song":{"itemlist":[{"id":"31","name":"x"},{"id":"32","name":"y"}]}}}"""
        "CgiGetTrackInfo" -> ok("""{"tracks":[${call.param["ids"].arr.joinToString(",") { song(it.long.toString()) }}]}""")
        else -> refused(500)
    }

    private fun ids(call: Call) = call.param["v_songInfo"].arr.map { it["songId"].long.toString() }
    private fun calls(method: String) = seen.filter { it.method == method }
    private fun failure(block: () -> Unit): String { try { block() } catch (e: Exception) { return e.message.orEmpty() }; fail("nothing thrown"); return "" }

    // ---- the call

    @Test fun aSignedInCallSaysWhoItIsAsTheSitesPageDoes() {
        assertEquals("Listener", c.probe())
        val r = seen.first()
        assertEquals("u.y.qq.com", r.request.getHeader(BridgeMock.ORIGINAL_HOST))
        assertEquals("/cgi-bin/musicu.fcg", r.request.requestUrl!!.encodedPath)
        assertNull("no signature is imitated", r.request.requestUrl!!.query)
        assertEquals("123456", r.comm["uin"].str)
        assertEquals("yqq.json", r.comm["platform"].str)
        assertEquals(key, r.comm["authst"].str)
        assertEquals(2L, r.comm["tmeLoginType"].long)
        assertEquals("123456", r.param["uin"].str)
        assertTrue(r.request.getHeader("Cookie")!!.contains("qm_keyst=$key"))
    }

    @Test fun theNumberMadeOfTheKeyIsTheSites() {
        // The same steps by hand, in 32 bits: h = h * 33 + c from 5381, without the sign.
        assertEquals(5381L, QqMusicWebClient.gtk(""))
        assertEquals(5381L * 33 + 97, QqMusicWebClient.gtk("a"))
        var h = 5381; for (ch in key) h += (h shl 5) + ch.code
        assertEquals((h and 0x7fffffff).toLong(), QqMusicWebClient.gtk(key))
    }

    // ---- reading

    @Test fun thePlaylistsLeaveTheLikedSongsOut() {
        val l = c.playlists().single()
        assertEquals("9002", l.id)
        assertEquals("Mine", l.name)
        assertEquals(3, l.count)
        assertEquals("https://y.example/a.jpg", l.image)
    }

    @Test fun aListOfPlaylistsCutShortIsAnError() {
        instead = { if (it.method == "GetPlaylistByUin") ok("""{"total":40,"bFinish":false,"v_playlist":[]}""") else null }
        assertTrue(failure { c.playlists() }.contains("all of the account's playlists"))
    }

    @Test fun aLongPlaylistIsReadAPageAtATime() {
        lists[1].songs.apply { clear(); addAll((1..75).map { "$it" }) }
        val t = c.tracks("9002")
        assertEquals((1..75).map { "$it" }, t.map { it.id })
        assertEquals(listOf(0L, 30L, 60L), calls("uniform_get_Dissinfo").map { it.param["song_begin"].long })
        assertEquals(listOf("Singer 1"), t[0].artists)
        assertEquals("歌 1", t[0].title)
        assertEquals(200_000L, t[0].durationMs)
        assertEquals(2003, t[0].year)
        assertEquals("https://y.qq.com/n/ryqq/songDetail/m1", t[0].uri)
    }

    @Test fun aPlaylistAnsweredInPartIsAnErrorNotAShorterPlaylist() {
        instead = { if (it.method == "uniform_get_Dissinfo" && it.param["song_begin"].long != 0L) ok("""{"total_song_num":400,"songlist":[]}""") else if (it.method == "uniform_get_Dissinfo") ok("""{"total_song_num":400,"songlist":[${song("1")}]}""") else null }
        assertTrue(failure { c.tracks("9002") }.contains("only 1 of the playlist's 400"))
    }

    @Test fun theLikedSongsAreFoundByTheirPlace() {
        assertEquals(listOf("3", "2", "1"), c.tracks(QqMusicWebClient.LIKED).map { it.id })
        lists.removeAt(0)
        assertTrue(failure { c.tracks(QqMusicWebClient.LIKED) }.contains("liked songs"))
    }

    @Test fun aSearchAnswersSongs() {
        assertEquals(listOf("21"), c.search("稻香 周杰伦").map { it.id })
        assertEquals("稻香 周杰伦", calls("DoSearchForQQMusicDesktop").single().param["query"].str)
        assertTrue(c.search("  ").isEmpty())
    }

    /** The site answers a search it does not serve with an empty list and no error. */
    @Test fun aSearchNotServedFallsBackToTheSearchBox() {
        instead = { if (it.method == "DoSearchForQQMusicDesktop") ok("""{"body":{"song":{"list":[]}}}""") else null }
        assertEquals(listOf("31", "32"), c.search("晴天").map { it.id })
        assertNull("the suggestions are any visitor's", seen.first { it.method.endsWith("smartbox_new.fcg") }.request.getHeader("Cookie"))
        assertNull(calls("CgiGetTrackInfo").single().request.getHeader("Cookie"))
        instead = { if (it.method == "DoSearchForQQMusicDesktop") refused(2000) else null }
        assertEquals(listOf("31", "32"), c.search("晴天").map { it.id })
    }

    // ---- writing

    @Test fun aNewPlaylistIsAnsweredWithItsPublicNumber() {
        assertEquals("9100", c.create("New").id)
        instead = { if (it.method == "AddPlaylist") refused(80081) else null }
        assertTrue(failure { c.create("New") }.contains("already has a playlist"))
    }

    @Test fun songsGoToThePlaylistsPlaceAndTheOnesThereAreSaid() {
        val a = c.add("9002", listOf("12", "21", "22"))
        assertEquals(listOf("12"), a.had)
        assertTrue(a.missing.isEmpty())
        val sent = calls("AddSonglist").single()
        assertEquals(5L, sent.param["dirId"].long)
        assertEquals(listOf("21", "22"), ids(sent))
        assertEquals(setOf("11", "12", "13", "21", "22"), lists[1].songs.toSet())
        seen.clear()
        c.add("9002", listOf("21"))
        assertTrue(calls("AddSonglist").isEmpty())
    }

    @Test fun manySongsGoInBatchesOfFifty() {
        c.add("9002", (100..219).map { "$it" })
        assertEquals(listOf(50, 50, 20), calls("AddSonglist").map { ids(it).size })
    }

    @Test fun likedSongsAreAddedAndRemoved() {
        c.add(QqMusicWebClient.LIKED, listOf("21"))
        assertTrue(c.remove(QqMusicWebClient.LIKED, listOf("2", "99")).isEmpty())
        assertEquals(listOf("21", "3", "1"), lists[0].songs)
        assertEquals(listOf(201L, 201L), seen.filter { it.method.endsWith("Songlist") }.map { it.param["dirId"].long })
    }

    @Test fun aRemovalNamesTheSongsKind() {
        instead = { if (it.method == "uniform_get_Dissinfo") ok("""{"total_song_num":1,"songlist":[${song("11", type = 13)}]}""") else null }
        assertEquals("still listed", listOf("11"), c.remove("9002", listOf("11")))
        assertEquals(13L, calls("DelSonglist").single().param["v_songInfo"].arr.single()["songType"].long)
    }

    /** QQ Music may take changes only with its page's signature, and say yes all the same: what it did not do is never called done. */
    @Test fun aChangeOnlySaidIsNotBelieved() {
        instead = { if (it.method.endsWith("Songlist") || it.method == "DelPlaylist" || it.method == "AddPlaylist") ok("{}") else null }
        assertEquals(QqMusicWebClient.NOT_TAKEN, failure { c.add("9002", listOf("21", "22")) })
        assertEquals(listOf("21"), c.add("9002", listOf("21")).missing)
        assertEquals(QqMusicWebClient.NOT_TAKEN, failure { c.remove("9002", listOf("11", "12")) })
        assertEquals(QqMusicWebClient.NOT_TAKEN, failure { c.create("New") })
        assertEquals(QqMusicWebClient.NOT_TAKEN, failure { c.delete("9002") })
    }

    @Test fun aPlaylistIsDeletedByItsPlace() {
        c.delete("9002")
        assertEquals(listOf("9001"), lists.map { it.tid })
    }

    @Test fun aWriteIsNeverSentTwiceAfterALostAnswer() {
        val songs = { r: okhttp3.Request -> okio.Buffer().also { r.body!!.writeTo(it) }.readUtf8().contains("AddSonglist") }
        BridgeMock.lost = { it.body != null && songs(it) }
        assertTrue(failure { c.add("9002", listOf("21")) }.contains("unreachable"))
        assertEquals(1, calls("AddSonglist").size)
    }

    // ---- the session

    @Test fun anEndedSessionAsksToSignInAgain() {
        for (code in listOf(1000, 80030, 2001)) {
            instead = { refused(code) }
            assertEquals(QqMusicWebClient.EXPIRED, failure { c.playlists() })
        }
        instead = { """{"code":1000}""" }
        assertEquals(QqMusicWebClient.EXPIRED, failure { c.playlists() })
    }

    @Test fun theSessionIsTakenFromWhateverWasCopied() {
        assertEquals("qm_keyst=$key; uin=123", QqMusicWebClient.sessionIn("pgv_pvid=1; uin=123; qm_keyst=$key; other=2"))
        assertEquals("qqmusic_key=$key; wxuin=77", QqMusicWebClient.sessionIn("curl 'https://y.qq.com/' -H 'Cookie: wxuin=77; qqmusic_key=$key'"))
        assertNull("a visitor", QqMusicWebClient.sessionIn("pgv_pvid=1; uin=123"))
        assertNull("signed in to QQ and not to QQ Music", QqMusicWebClient.sessionIn("p_uin=o0123; p_skey=x"))
        assertFalse(QqMusicWebClient.signedIn("uin=0; qm_keyst=$key"))
        assertEquals("123456", QqMusicWebClient.uin("uin=o0123456"))
    }

    @Test fun theConnectorsCallsAnswerThroughTheCore() {
        assertTrue(BridgeCore.call(app, "qqmusic.status", null, null).getBoolean("connected"))
        assertTrue(BridgeCore.call(app, "qqmusic.playlists", null, null).getString("json")!!.contains("\"9002\""))
        fun ids(vararg s: String) = android.os.Bundle().apply { putStringArray("ids", arrayOf(*s)) }
        val add = BridgeCore.call(app, "qqmusic.add", "9002", ids("12", "21"))
        assertNull(add.getString("error"))
        assertEquals(listOf("12"), add.getStringArray("present")!!.toList())
        assertEquals(emptyList<String>(), BridgeCore.call(app, "qqmusic.remove", "9002", ids("21")).getStringArray("kept")!!.toList())
        BridgeCore.call(app, "qqmusic.disconnect", null, null)
        assertFalse(BridgeCore.call(app, "qqmusic.status", null, null).getBoolean("connected"))
    }
}
