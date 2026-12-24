package com.xlollx.songport.community

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The whole path against the real functions of community/schema.sql on a local PostgreSQL ([CommunityDatabase]). */
class CommunityDatabaseTest {
    private lateinit var db: CommunityDatabase
    private lateinit var world: CommunityWorld
    private val community get() = world.community

    @Before fun setUp() { db = CommunityDatabase(); world = CommunityWorld(db.target) }
    @After fun tearDown() { if (::world.isInitialized) world.close(); if (::db.isInitialized) db.close() }

    /** The database's own limits are looked at here: the five a day of this device are not in the way. */
    private fun send(b: ReportText.Built = world.built(), note: String? = null) = world.freshDay().let { runBlocking { community.send(b, note) } }

    @Test fun sentReadAnsweredDeleted() = runBlocking<Unit> {
        val b = world.built(listOf("2026-12-22 09:00:00 [engine] Ñandú 日本語 'x' \\ 🎧 \u202E" + "Z" + "\u0351".repeat(9)))
        val r = (send(b, "si ferma 'sempre'\nalle 10") as Community.Sent.Ok).report
        assertTrue("the database kept the bytes that were shown", r.identical)
        assertEquals(b.text, db.owner("select report from community.reports where code = '${r.code}'"))
        assertEquals("Note: si ferma 'sempre'\nalle 10", db.owner("select note from community.reports where code = '${r.code}'"))
        assertEquals("2.4.7|play", db.owner("select app, build from community.reports"))
        assertEquals(CommunityAnswer.State.RECEIVED, community.answer(r.code)!!.report.answer!!.state)
        db.owner("select public.community_report_answer('${r.shown}', 'fixed', '2.4.8', 2)")
        world.now[0] += Community.ANSWER_EVERY_MS
        val a = community.answer(r.code)!!.report.answer!!
        assertEquals(CommunityAnswer.State.FIXED, a.state); assertEquals("2.4.8", a.fixedIn); assertEquals("community_question_2", a.questionText)
        assertEquals(Community.Deleted.DONE, community.delete(r.code))
        assertEquals("0", db.owner("select count(*) from community.reports"))
    }

    /** The real functions, behind a line that is cut as soon as they have answered the sending (F-16). */
    private fun losingTheAnswer(what: () -> Unit) = okhttp3.mockwebserver.MockWebServer().use { line ->
        val client = okhttp3.OkHttpClient()
        line.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                val headers = okhttp3.Headers.Builder().add("apikey", request.getHeader("apikey")!!).add("Content-Type", "application/json").build()
                client.newCall(okhttp3.Request.Builder().url(db.target.address + request.path).headers(headers).post(okhttp3.RequestBody.create(null, request.body.readByteArray())).build()).execute().use { assertEquals(200, it.code) }
                return okhttp3.mockwebserver.MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST)
            }
        }
        line.start()
        CommunityServer.force = CommunityServer.Target("http://127.0.0.1:${line.port}", db.target.key, db.target.status, testing = true)
        try { what() } finally { CommunityServer.force = db.target }
    }

    @Test fun aReportWhoseAnswerWasLostIsFoundOrWithdrawn() {
        val lost = ArrayList<SentReport>()
        losingTheAnswer { repeat(2) { lost += (send(note = "n. $it") as Community.Sent.Unknown).report } }
        assertEquals("both are there", "2", db.owner("select count(*) from community.reports"))
        val r = runBlocking { community.answer(lost[0].code) }!!.report
        assertEquals("n. 0", db.owner("select substr(note, 7) from community.reports where code = '${r.code}'"))
        assertTrue(r.identical && !r.pending && r.answer!!.state == CommunityAnswer.State.RECEIVED)
        assertEquals(db.owner("select expires from (select (created_on + 30)::text as expires from community.reports where code = '${r.code}') x"), r.expires)
        assertEquals(Community.Deleted.DONE, runBlocking { community.delete(lost[1].code) })
        assertEquals(r.code, db.owner("select string_agg(code, ',') from community.reports"))
        assertEquals(Community.Deleted.DONE, runBlocking { community.delete(r.code) })
        // One that never arrived.
        lost.clear()
        losingTheAnswer { lost += (send() as Community.Sent.Unknown).report }
        db.owner("delete from community.reports")
        assertTrue(runBlocking { community.answer(lost[0].code) }!!.report.let { it.pending && !it.gone })
        assertEquals(Community.Deleted.NOT_YET, runBlocking { community.delete(lost[0].code) })
        world.now[0] += Community.LATE_MS
        assertEquals(Community.Deleted.NEVER_ARRIVED, runBlocking { community.delete(lost[0].code) })
        assertTrue(community.sent().isEmpty())
    }

    /** What a report may hold at most is taken: limits here and there agree. */
    @Test fun theLongestReportIsTaken() {
        for (unit in listOf("x", "日本語の歌", "🎧", "Z\u0351\u0346\u034c\u0351\u0346")) {
            val b = world.built(List(300) { "2026-12-22 09:00:00 [engine] " + unit.repeat(400 / unit.length) })
            assertTrue(unit, (send(b, "è".repeat(1000)) as? Community.Sent.Ok)?.report?.identical == true)
        }
    }

    /** A note written as a list, or that looks like a formula, is taken: what is stored starts with the label. */
    @Test fun aNoteWithDashesIsTaken() {
        for (n in listOf("- one\n- two", "=HYPERLINK(\"https://x.example\")", "+1", "@me")) {
            val r = (send(note = n) as Community.Sent.Ok).report
            assertEquals("Note: $n", r.note)
            assertEquals(r.note, db.owner("select note from community.reports where code = '${r.code}'"))
        }
    }

    /** Character by character: what the app writes out is what the database refuses, alone and five in a row. */
    @Test fun theTwoListsOfCharactersAreTheSame() {
        val all = (1..0x323AF).filter { it !in 0xD800..0xDFFF } + (0xDFFF0..0xE0FFF)
        val chars = "(select generate_series(1, ${0x323AF}) as c union all select generate_series(${0xDFFF0}, ${0xE0FFF})) x where c not between 55296 and 57343"
        fun refused(repeat: Int) = db.owner("select string_agg(c::text, ',' order by c) from $chars and not community._clean(repeat(chr(c), $repeat))").split(',').map { it.toInt() }
        fun ours(repeat: Int) = all.filter { c -> String(Character.toChars(c)).repeat(repeat).let { ReportText.visible(it) != it } }
        for (n in listOf(1, 5)) {
            val there = refused(n).toSet(); val here = ours(n).toSet()
            assertEquals("$n: refused there and not written out here", emptyList<String>(), (there - here).map { "%04X".format(it) })
            assertEquals("$n: written out here and taken there", emptyList<String>(), (here - there).map { "%04X".format(it) })
        }
    }

    @Test fun everyVersionAndChannelOfOursIsTaken() {
        db.owner("update community.limits set value = 1000 where name = 'report_per_hour'")
        for (build in ReportText.BUILDS) for (v in listOf("2.4.7", "2.4.7-preview", "1.20"))
            assertTrue("$v $build", send(ReportText.build(world.env, world.source(version = v, build = build), now = world.now[0])) is Community.Sent.Ok)
    }

    @Test fun closedBusyAndAWrongDoor() {
        db.owner("update community.limits set value = 0 where name = 'report_open'")
        assertEquals(Community.Sent.Unavailable, send())
        db.owner("update community.limits set value = 1 where name in ('report_open', 'report_per_day')")
        assertTrue(send() is Community.Sent.Ok)
        assertEquals(Community.Sent.Busy, send())
        db.owner("update community.limits set value = 100 where name = 'report_per_day'; grant select on community.reports to anon;")
        assertEquals("a wrong grant closes it", Community.Sent.Unavailable, send())
    }

    @Test fun aReportAlreadyGone() = runBlocking {
        val r = (send() as Community.Sent.Ok).report
        db.owner("delete from community.reports")
        assertTrue(community.answer(r.code)!!.report.gone)
        assertEquals(Community.Deleted.GONE, community.delete(r.code))
        assertFalse(community.sent().any())
    }
}
