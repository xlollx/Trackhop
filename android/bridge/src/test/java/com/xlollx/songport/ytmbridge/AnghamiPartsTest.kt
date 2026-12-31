package com.xlollx.songport.ytmbridge

import android.app.Application
import android.os.Bundle
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.random.Random

/**
 * An Anghami that names every song of a list (`songorder`) and sends the details of a part of them, another
 * part at each reading. The list is read until it is whole, or said to be short, never handed on as if it
 * were all. Everything here is made up, in the shapes the client reads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class AnghamiPartsTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private val logs = ArrayList<String>()
    private val sid = "i7:" + "abcdefgh" + ":" + "Q".repeat(126)

    // The service: its list, how many songs an answer holds, and what it says of one song.
    private var ids = (1..200).map { "${1000 + it}" }
    private var count: Int? = null
    private var part: (List<String>) -> List<String> = { it }
    private var refusedAfter = Int.MAX_VALUE
    /** The list's songs packed, in place of [part]. */
    private var packed: String? = null
    private var song: (String) -> String? = { """{"status":"ok",${fields(it)}}""" }

    private fun fields(id: String) = """"id":"$id","title":"Song $id","artist":"Band","album":"Album","duration":"200.0""""

    @Before fun setUp() {
        BridgeMock.start()
        AnghamiWebClient.forgetSongs()
        app = RuntimeEnvironment.getApplication()
        BridgeCore.forgetCached("anghami", "")
        BridgeNet.logSink = { tag, m -> logs += "[$tag] $m" }
        assertNull(AnghamiBridge.keep(app, sid, "6efce375-48b6-412e-b449-6cdd93178190"))
        BridgeMock.fixed = ::gateway
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }
        BridgeNet.logSink = null
        BridgeMock.stop()
        BridgeCore.forgetCached("anghami", "")
        AnghamiWebClient.forgetSongs()
    }

    private fun gateway(r: RecordedRequest): MockResponse? {
        val u = r.requestUrl!!
        return when (u.queryParameter("type")) {
            "GETplaylists" -> MockResponse().setBody("""{"status":"ok","sections":[{"type":"playlist","data":[
                {"id":25,"name":"${'$'}1234567890DISLIKED#","count":3},{"id":26,"name":"${'$'}1234567890LIKED#","count":${ids.size}},
                {"id":"77","name":"Road trip","count":${ids.size}},{"id":"78"}]},{"type":"genericitem","data":[{"id":"9"}]}]}""")
            "GETplaylistdata" -> {
                if (u.queryParameter("playlistid") !in setOf("26", "77")) MockResponse().setBody("""{"status":"ok","PlaylistCount":0}""")
                else if (asked("GETplaylistdata") > refusedAfter) MockResponse().setResponseCode(503)
                else if ((u.queryParameter("page")?.toInt() ?: 0) > 0) MockResponse().setBody("""{"status":"ok","sections":[]}""")
                else if (packed != null) MockResponse().setBody("""{"status":"ok","PlaylistCount":${ids.size},"songorder":"${ids.joinToString(",")}","songbuffers":["$packed"]}""")
                else MockResponse().setBody("""{"status":"ok","PlaylistCount":${count ?: ids.size},"songorder":"${ids.joinToString(",")}","sections":[{"type":"song","data":[
                    ${part(ids).joinToString(",") { "{${fields(it)}}" }}]}]}""")
            }
            "GETsongdata" -> song(u.queryParameter("songid")!!)?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(500)
            else -> null
        }
    }

    private fun asked(type: String) = BridgeMock.all.count { it.requestUrl!!.queryParameter("type") == type }
    private fun liked() = AnghamiWebClient(app).likedCounted()

    /** Another part at each reading, of any size. */
    private fun inParts() {
        val chance = Random(7)
        part = { it.shuffled(chance).take(chance.nextInt(20, 90)) }
    }

    // ---- the parser

    private fun field(n: Int, b: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(n shl 3 or 2)
        var size = b.size
        while (size > 127) { write(size and 127 or 128); size = size shr 7 }
        write(size); write(b)
    }.toByteArray()
    private fun text(n: Int, s: String) = field(n, s.toByteArray())

    /** A buffer is a map from a song's id to the song: with several in it, all of them are the list's. */
    @Test fun everySongOfABufferIsRead() {
        val songs = listOf("1" to "One", "2" to "Two", "3" to "Three")
        val buffer = Base64.getEncoder().encodeToString(songs.map { (id, title) -> field(2, text(1, id) + field(2, text(1, id) + text(2, title) + text(5, "Band"))) }.reduce { a, b -> a + b })
        val page = parseJson("""{"songorder":"3,1,2","songbuffers":["$buffer"]}""")
        assertEquals(listOf("Three", "One", "Two"), AnghamiWebClient.parseSongs(page).map { it.title })
    }

    /** Some songs say an id the list does not name. Found by the one they are kept under, they are in their place and not missing. */
    @Test fun aSongUnderAnotherIdKeepsItsPlace() {
        ids = listOf("1", "2", "3", "4")
        fun entry(under: String, own: String) = field(2, text(1, under) + field(2, text(1, own) + text(2, "Song $own") + text(5, "Band")))
        packed = Base64.getEncoder().encodeToString(entry("1", "1") + entry("2", "902") + entry("3", "3") + entry("4", "904") + entry("7", "7"))
        val l = liked()
        assertEquals(listOf("904", "3", "902", "1", "7"), l.tracks.map { it.id })
        assertEquals(0, l.missing)
        assertTrue(logs.last(), "; 2 named by another id, 1 without a place;" in logs.last())
        // A playlist of one's own keeps the order it has.
        assertEquals(listOf("1", "902", "3", "904", "7"), AnghamiWebClient(app).tracks("77").map { it.id })
    }

    /** Whether an answer says when a song was liked: the names of such fields reach the log, never a song's name or a value. */
    @Test fun theLogNamesTheFieldsThatMayBeADate() {
        fun varint(n: Int, v: Long) = ByteArrayOutputStream().apply {
            write(n shl 3)
            var x = v
            while (x > 127) { write((x and 127 or 128).toInt()); x = x shr 7 }
            write(x.toInt())
        }.toByteArray()
        val packed = Base64.getEncoder().encodeToString(field(2, text(1, "3") + field(2, text(1, "3") + text(2, "Three") + varint(14, 1_767_355_200) + varint(15, 7))))
        val page = parseJson("""{"sections":[{"type":"song","data":[
            {"id":"1767355200","title":"2026-01-02","duration":"200.0","likedAt":"5","stamp":"1767355200","plays":"12","video_id":"1767355200","empty_date":""}]}],"songbuffers":["$packed"]}""")
        assertEquals(setOf("likedAt", "number 14", "stamp"), AnghamiWebClient.dateFields(page))
        liked()
        assertTrue(logs.last(), logs.last().endsWith("; fields of a song that may be a date: none)"))
    }

    // ---- the listing

    @Test fun aListSentInPartsIsReadWhole() {
        inParts()
        val l = liked()
        assertEquals("the last liked first: Anghami names the oldest first", ids.asReversed(), l.tracks.map { it.id })
        assertEquals(200, l.total)
        assertTrue(l.skipped.isEmpty())
        assertEquals(0, l.missing)
        // What is known of a song is kept: the next reading asks for the list alone.
        BridgeMock.all.clear()
        assertEquals(ids.asReversed(), liked().tracks.map { it.id })
        assertEquals(0, asked("GETsongdata"))
        assertEquals(1, asked("GETplaylistdata"))
    }

    /** A refusal while asking for more costs what it would have brought, not the songs in hand. */
    @Test fun aListAskedForAgainInVainIsStillTheListRead() {
        part = { it.take(100) }
        song = { null }
        refusedAfter = 2
        val l = liked()
        assertEquals(100, l.tracks.size)
        assertEquals(100, l.missing)
        assertTrue(logs.last(), "asked again: Anghami HTTP 503" in logs.last())
    }

    /** Kept details never bring back a song that left the list. */
    @Test fun aSongNoLongerNamedIsNotListed() {
        liked()
        ids = ids.drop(1)
        assertEquals(ids.asReversed(), liked().tracks.map { it.id })
    }

    /** The same part every time: the songs left are asked for one by one. */
    @Test fun theSongsNotSentAreAskedForById() {
        part = { it.take(150) }
        assertEquals(ids.asReversed(), liked().tracks.map { it.id })
        assertEquals(50, asked("GETsongdata"))
    }

    /** Songs that cannot be read by id either: the list is short of them and says so. None of them is called gone: a mirror would take it off the target. */
    @Test fun aListThatStaysShortSaysByHowMany() {
        part = { it.take(100) }
        for (refusal in listOf<(String) -> String?>({ null }, { """{"error":{"message":"unknown type"}}""" }, { """{"status":"ok"}""" }, { "<html>" })) {
            AnghamiWebClient.forgetSongs()
            BridgeMock.all.clear()
            song = refusal
            val l = liked()
            assertEquals(100, l.tracks.size)
            assertEquals(200, l.total)
            assertTrue(l.skipped.isEmpty())
            assertEquals(100, l.missing)
            assertTrue("not asked for each when none is answered", asked("GETsongdata") <= 5)
        }
    }

    /** An answer about one song that speaks of the session does not end the session, nor the reading. */
    @Test fun aSongRefusedForTheSessionLeavesTheListAndTheSession() {
        part = { it.take(100) }
        song = { """{"error":{"_attributes":{"code":"111","message":"Please login again","logoff":"true"}}}""" }
        assertEquals(100, liked().missing)
        assertEquals(1, asked("GETsongdata"))
        assertTrue(AnghamiBridge.session.isConnected(app))
    }

    /** Asked for by id like others that were answered, and not there: Anghami has it no more. Liked all the same, as before. */
    @Test fun aSongAnghamiHasNoMoreIsSkippedNotMissing() {
        part = { it.take(190) }
        song = { if (it == ids.last()) """{"status":"ok"}""" else """{"status":"ok","sections":[{"type":"song","data":[{${fields(it)}}]}]}""" }
        val l = liked()
        assertEquals(199, l.tracks.size)
        assertEquals(listOf(ids.last()), l.skipped.map { it.id })
        assertEquals(0, l.missing)
    }

    /** The service counts more than it names: read once more, and short where the difference is more than a couple of songs. */
    @Test fun aCountAboveTheSongsNamed() {
        count = 226
        assertEquals(26, liked().missing)
        assertEquals("the page, the one after it, and once more", 3, asked("GETplaylistdata"))
        count = 202
        assertEquals(0, liked().missing)
    }

    /** A list that holds a song twice is not short of it. */
    @Test fun aSongTwiceInTheListIsNotMissing() {
        ids = ids + ids.first()
        val l = liked()
        assertEquals(200, l.tracks.size)
        assertEquals(0, l.missing)
        assertEquals(1, asked("GETplaylistdata"))
    }

    // ---- what the log and Trackhop are told

    @Test fun theLogSaysWhatEachAnswerHeldAndNoSong() {
        part = { it.take(100) }
        song = { null }
        val c = AnghamiWebClient(app)
        c.playlists(); c.likedCounted()
        val lists = logs.single { "playlists:" in it }
        assertTrue(lists, "playlist 4, genericitem 1" in lists && "2 of the player's own" in lists && "1 the account's" in lists && "1 without an id or a name" in lists)
        val line = logs.single { "liked songs:" in it }
        assertTrue(line, "100 of 200" in line && "count 200" in line && "200 named" in line && "100 left out" in line && "page 0: 200 ids, 100 songs" in line)
        assertFalse(line, "Song " in line || "Band" in line || sid in line || ids.first() in line)
    }

    private fun page(id: String, offset: Int = 0): Bundle = BridgeCore.call(app, "anghami.tracks", id, Bundle().apply { putInt("offset", offset) })

    /** `missing` in the first page, for the liked songs and a playlist; the older keys as an older Trackhop reads them. */
    @Test fun trackhopIsToldHowManySongsAreMissing() {
        ids = (1..500).map { "${1000 + it}" }
        part = { it.take(450) }
        song = { null }
        val first = page("__liked__")
        assertEquals(50, first.getInt("missing"))
        assertEquals(500, first.getInt("likedTotal"))
        assertFalse("an older Trackhop takes the skipped ones for whole", first.containsKey("likedSkipped"))
        assertEquals(450, first.getInt("total"))
        assertFalse(page("__liked__", first.getInt("next")).containsKey("missing"))
        val list = page("77")
        assertEquals(50, list.getInt("missing"))
        assertFalse(list.containsKey("likedTotal"))
        song = { """{${fields(it)}}""" }
        BridgeCore.forgetCached("anghami", "")
        val whole = page("77")
        assertTrue("told even when none is", whole.containsKey("missing"))
        assertEquals(0, whole.getInt("missing"))
    }
}
