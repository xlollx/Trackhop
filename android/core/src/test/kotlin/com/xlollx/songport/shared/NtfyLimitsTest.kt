package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.v250.NtfyTransport as NtfyTransport250
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The encrypted channel within what a server takes: few messages, a large list in parts, a refusal
 * that loses nothing; and members still on 2.5.0 ([NtfyTransport250], frozen) in the same group.
 */
class NtfyLimitsTest {
    private var now = 1_800_000_000_000L / 86_400_000 * 86_400_000 + 3_600_000
    private val ntfy = FakeNtfy({ now })
    private val server = MockWebServer().apply { dispatcher = ntfy; start() }
    private val address = server.url("/").toString()
    private val waits = ArrayList<Long>()

    private inner class Member(val name: String, val old: Boolean = false) {
        val env = ContractEnv()
        lateinit var groupId: String
        val group: SharedGroup get() = SharedGroups.group(env, groupId)!!
        fun refresh() = SharedGroups.refresh(env, group)
        val state: GroupState get() = SharedGroups.load(env, groupId)
        val songs: Set<String> get() = GroupLog(groupId, group.creator).live(state.events).mapTo(HashSet()) { it.title.removePrefix("Song ") }
        fun add(vararg n: Int) = SharedGroups.add(env, group, n.map { song(it) })
        val local = PlaylistRef("mtidal", name.lowercase(), name)
        val channel: NtfyState get() = NtfyTransport.load(env, groupId)
    }

    /** Songs as different from each other as real ones: names that repeat would compress to nothing. */
    private val words = java.util.Random(7)
    private val names = HashMap<Int, Track>()
    private fun word() = String(CharArray(4 + words.nextInt(6)) { 'a' + words.nextInt(26) })
    private fun song(n: Int) = names.getOrPut(n) {
        Track("t$n", "Song $n", listOf(word() + " " + word()), word() + " " + word(), 150_000L + words.nextInt(200_000), isrc = "QZABC26" + "$n".padStart(5, '0'))
    }

    private val ana = Member("Ana")
    private val ben = Member("Ben")
    private val cleo = Member("Cleo")
    private val oldie = Member("Olga", old = true)
    private val olds = HashSet<String>()

    @Before fun setUp() {
        SigCache.clear()
        SharedGroups.clock = { now }
        NtfyServer.pause = { waits += it; now += it }
        SharedTransports.opening = { env, g ->
            if (env.dataDir.path in olds && g.transport == Invite.NTFY) NtfyTransport250(env, g.id, g.folder, SharedTransports.groupKey(env, g)!!, null) else null
        }
        olds += oldie.env.dataDir.path
    }

    @After fun tearDown() {
        SharedGroups.clock = { System.currentTimeMillis() }
        NtfyServer.pause = { Thread.sleep(it) }
        NtfyLimits.metered = { it == "ntfy.sh" }
        SharedTransports.opening = { _, _ -> null }
        Providers.testDoubles = emptyList()
        Features.build = false
        server.shutdown()
    }

    private fun hours(h: Int) { now += h * 3_600_000L }

    private fun create(m: Member, songs: IntRange): Invite {
        val g = SharedGroups.create(m.env, "Road trip", address, "ntfy", m.name, "TIDAL", m.local, transport = Invite.NTFY)
        m.groupId = g.id
        if (!songs.isEmpty()) SharedGroups.add(m.env, g, songs.map { song(it) })
        return Invite.parse(SharedTransports.invite(m.env, g).link())!!
    }

    private fun join(m: Member, invite: Invite) { m.groupId = SharedGroups.join(m.env, invite, "", "", m.name, "Spotify", m.local).first.id }
    private fun all(r: IntRange) = r.mapTo(HashSet()) { "$it" }

    /** All in one second, as the server counts: which copy came last is told by the server's order, not by chance. */
    @Test fun whatWentOutInTheSameSecondIsNotSentAgain() {
        repeat(12) { round ->
            val m = Member("Round $round")
            val invite = create(m, 1..60)
            val sent = ntfy.published
            m.refresh(); m.refresh()
            assertEquals("round $round", sent, ntfy.published)
            val b = Member("Guest $round")
            join(b, invite)
            assertEquals(all(1..60), b.songs)
            m.refresh()
            assertTrue("round $round: ${ntfy.published - sent}", ntfy.published - sent <= 3)
        }
    }

    // ---- a list too large for one packet

    @Test fun aLargeListGoesInPartsAndNothingIsLeftOut() {
        val invite = create(ana, 1..1500)
        assertTrue("every message within ntfy's 4096", ntfy.messages.all { it.text.length <= 4096 })
        join(ben, invite)
        assertEquals(all(1..1500), ben.songs)
        // Ben knows the topic has it all: he adds only himself, and nobody sends the list again.
        val sent = ntfy.published
        ben.refresh(); ana.refresh()
        assertEquals(sent, ntfy.published)
        assertEquals(ana.channel.fullSnap, ben.channel.fullSnap)
        // The next song is one message.
        now += 60_000
        ana.add(1501)
        assertEquals(sent + 1, ntfy.published)
        ben.refresh()
        assertEquals(all(1..1501), ben.songs)
    }

    @Test fun aMemberOf250ReadsTheParts() {
        val invite = create(ana, 1..1500)
        join(oldie, invite)
        assertEquals(all(1..1500), oldie.songs)
        SharedGroups.setCurator(ana.env, ana.group, oldie.group.me, true)
        oldie.refresh()
        val sent = ntfy.published
        now += 60_000
        oldie.add(1501)
        assertTrue("the older version does not send the whole list again: ${ntfy.published - sent}", ntfy.published - sent <= 2)
        ana.refresh()
        assertEquals(all(1..1501), ana.songs)
    }

    @Test fun oldAndNewMembersUnderstandEachOtherForDays() {
        // Made by the older version, joined by the new one, then a third of the older version again.
        val invite = create(oldie, 1..20)
        join(ana, invite)
        assertEquals(all(1..20), ana.songs)
        SharedGroups.setCurator(oldie.env, oldie.group, ana.group.me, true)
        val old2 = Member("Otto", old = true).also { olds += it.env.dataDir.path }
        for (step in 1..12) {
            hours(6)
            oldie.refresh(); ana.refresh()
            if (step == 3) ana.add(21)
            if (step == 4) SharedGroups.remove(oldie.env, oldie.group, listOf(song(1)))
            if (step == 8) join(old2, invite)
            if (step > 8) old2.refresh()
        }
        val expected = all(2..21)
        listOf(oldie, ana, old2).forEach { assertEquals(it.name, expected, it.songs) }
        join(ben, invite)
        assertEquals(expected, ben.songs)
    }

    // ---- refused

    @Test fun aRefusalForTheDayLosesNothingAndIsNotAskedAgainAndAgain() {
        val invite = create(ana, 1..3)
        join(ben, invite)
        ana.refresh(); ben.refresh()
        ntfy.perDay = 0
        now += 60_000
        // The song is added without an error: it waits here, and the group's page can say until when.
        ana.add(4)
        val until = NtfyTransport.waitsUntil(ana.env, ana.group)
        assertNotNull(until)
        assertTrue("the server's next day", until!! > now && until <= now + 24 * 3_600_000L + 120_000)
        assertEquals(all(1..4), ana.songs)
        // Left alone meanwhile: more changes and syncs ask nothing of it but a read.
        val refused = ntfy.refusals
        ana.add(5); ana.refresh()
        assertEquals(refused, ntfy.refusals)
        ben.refresh()
        assertEquals(all(1..3), ben.songs)
        // The new day: the next sync sends what waited, once.
        ntfy.perDay = 250
        now = until + 1000
        val sent = ntfy.published
        ana.refresh()
        assertTrue("sent ${ntfy.published - sent}", ntfy.published - sent in 1..2)
        assertNull(NtfyTransport.waitsUntil(ana.env, ana.group))
        ben.refresh()
        assertEquals(all(1..5), ben.songs)
    }

    @Test fun theHourlyLookSendsWhatWaited() {
        create(ana, 1..3)
        ana.env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(lastRunEpoch = now) }) }
        ntfy.perDay = 0
        ana.add(4)
        assertFalse(NtfyTransport.wantsOut(ana.env, ana.group))
        val until = NtfyTransport.waitsUntil(ana.env, ana.group)!!
        ntfy.perDay = null
        now = until + 1000
        assertTrue(NtfyTransport.wantsOut(ana.env, ana.group))
        assertEquals(emptyList<String>(), GroupNews.due(ana.env).map { it.id })
        assertNull(NtfyTransport.waitsUntil(ana.env, ana.group))
    }

    @Test fun howLongTheServerAsksToWaitIsKept() {
        create(ana, 1..3)
        ntfy.perDay = 0; ntfy.retryAfter = 7200
        ana.add(4)
        assertEquals(now + 7_200_000, NtfyTransport.waitsUntil(ana.env, ana.group))
    }

    @Test fun tooManyAtOnceIsWaitedForAndSentInTheSameRun() {
        create(ana, 1..3)
        ntfy.tooFast = 3; ntfy.retryAfter = 5
        ana.add(4)
        assertEquals(listOf(5000L, 5000L, 5000L), waits)
        assertNull(NtfyTransport.waitsUntil(ana.env, ana.group))
        // Not for ever: a run goes on, the change waits for the next.
        ntfy.tooFast = 1000
        ana.add(5)
        assertTrue("${waits.sum()} ms", waits.sum() <= 15_000 + NtfyServer.PATIENCE_S * 1000)
        assertNotNull(NtfyTransport.waitsUntil(ana.env, ana.group))
        ntfy.tooFast = 0
        now = NtfyTransport.waitsUntil(ana.env, ana.group)!! + 1000
        ana.refresh()
        join(ben, Invite.parse(SharedTransports.invite(ana.env, ana.group).link())!!)
        assertEquals(all(1..5), ben.songs)
    }

    @Test fun aRefusedReadSaysTheLimitNotAServerOutOfReach() {
        create(ana, 1..3)
        ntfy.tooFast = 1000
        val e = runCatching { ana.refresh() }.exceptionOrNull()
        assertTrue("${e?.message}", e?.message.orEmpty().startsWith("shared_error_ntfy_limit"))
    }

    @Test fun aLargeListGoesOnFromWhereTheDayEnded() {
        ntfy.perDay = 40
        val invite = create(ana, 1..1500)
        assertNotNull("it did not all fit in the day", NtfyTransport.waitsUntil(ana.env, ana.group))
        val first = ntfy.published
        assertEquals(40, first)
        // Half way, whoever joins sees the newest songs already.
        ntfy.perDay = 1000
        join(ben, invite)
        assertTrue("${ben.songs.size}", ben.songs.size in 500..1499)
        ntfy.perDay = 250
        now = NtfyTransport.waitsUntil(ana.env, ana.group)!! + 1000
        ana.refresh()
        ben.refresh()
        assertEquals(all(1..1500), ben.songs)
        // The first packets had gone from the server by then (it keeps 12 hours). Ana sends what had not gone out, no more: she
        // was let 40 that day. Ben, never refused, sends one whole copy: whoever joins now has it all.
        val again = ntfy.published - first
        assertTrue("sent $again after the first $first", again <= 100)
        join(cleo, invite)
        assertEquals(all(1..1500), cleo.songs)
        // One bad day is not remembered for ever: after a week Ana sends a whole copy in one go again.
        hours(8 * 24)
        ana.refresh()
        val dora = Member("Dora")
        join(dora, invite)
        assertEquals(all(1..1500), dora.songs)
    }

    @Test fun aListLargerThanADaysAllowanceArrivesInSomeDays() {
        ntfy.perDay = 40
        val invite = create(ana, 1..1500)
        join(ben, invite.also { ntfy.perDay = 41 })
        ntfy.perDay = 40
        var days = 1
        while (ben.songs.size < 1500 && days < 8) {
            for (h in 1..4) { hours(6); ana.refresh(); ben.refresh() }
            days++
        }
        assertEquals("after $days days", all(1..1500), ben.songs)
        assertTrue("$days days", days <= 4)
        // Renewing it, day after day, leaves room for a song added late in the day.
        repeat(3) { repeat(4) { hours(6); ana.refresh() } }
        hours(20)
        ana.refresh(); ana.add(1501)
        assertNull(NtfyTransport.waitsUntil(ana.env, ana.group))
        ben.refresh()
        assertTrue("1501" in ben.songs)
    }

    @Test fun theWordOfAMoveWaitsForTheOldServersLimit() {
        val ntfy2 = FakeNtfy({ now })
        val server2 = MockWebServer().apply { dispatcher = ntfy2; start() }
        try {
            val invite = create(ana, 1..3)
            join(ben, invite)
            ana.refresh()
            ntfy.perDay = 0
            hours(1)
            // The day's messages used up is a reason to move to a server of one's own: the others still hear of it.
            val address2 = "http://localhost:${server2.port}/"
            SharedGroups.moveNtfy(ana.env, ana.group, address2, null)
            NtfyLimits.refused(ana.env, address, NtfyServer.LimitReached(false, null, "x"))
            ben.refresh()
            assertEquals(address, ben.group.folder)
            ntfy.perDay = 250
            hours(24)
            ana.refresh()
            ben.refresh()
            assertEquals(address2, ben.group.folder)
            assertNull(ana.channel.word)
        } finally { server2.shutdown() }
    }

    // ---- fewer messages

    @Test fun aQuietGroupIsRenewedBeforeTheServerForgetsAndNotMoreOften() {
        val invite = create(ana, 1..200)
        ana.env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(lastRunEpoch = now) }) }
        var copies = 0
        var most = 0
        fun <T> counted(f: () -> T) {
            val before = ntfy.published
            f()
            val sent = ntfy.published - before
            if (sent > 1) copies++
            most = maxOf(most, sent)
        }
        // Four days: a sync every 6 hours, a look every hour. The topic never stands without a whole copy.
        for (h in 1..96) {
            hours(1)
            counted { if (h % 6 == 0) ana.refresh() else GroupNews.due(ana.env) }
            val m = Member("Joiner $h").also { it.groupId = ana.groupId }
            if (h % 7 == 0) { counted { join(m, invite) }; assertEquals("hour $h", all(1..200), m.songs) }
        }
        // One every 9 hours, where every run or whoever joined after 5 hours made one.
        assertTrue("$copies copies", copies in 8..11)
        assertTrue("a copy is $most messages", most <= 10)
    }

    @Test fun threeQuietGroupsUseAThirdOfWhatNtfyTakesInADay() {
        NtfyLimits.metered = { true }
        ntfy.perDay = 250
        val groups = listOf(ana, ben, cleo).map { m -> create(m, 1..200); m }
        // All three kept by one person: the days' messages are those of one connection.
        for (m in groups) m.env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(lastRunEpoch = now) }) }
        hours(24)
        groups.forEach { it.refresh() }
        val days = (1..4).map {
            val before = ntfy.published
            for (h in 1..24) { hours(1); groups.forEach { if (h % 6 == 0) it.refresh() else GroupNews.due(it.env) } }
            ntfy.published - before
        }
        println("three quiet groups of 200 songs: $days messages a day")
        assertTrue("a day: $days", days.all { it <= 84 })
        assertEquals(0, ntfy.refusals)
    }

    @Test fun renewalsLeaveRoomForChangesOnAServerWithADaysAllowance() {
        NtfyLimits.metered = { true }
        create(ana, 1..200)
        NtfyLimits.sent(ana.env, address, NtfyLimits.RENEWALS)
        hours(10)
        val sent = ntfy.published
        ana.refresh()
        assertEquals("the renewal waits for the new day", sent, ntfy.published)
        ana.add(201)
        assertEquals("a change does not", sent + 1, ntfy.published)
        hours(14)
        ana.refresh()
        assertTrue(ntfy.published > sent + 1)
    }

    @Test fun aCollectionOfThirtyPlaylistsIsMadeWithinADay() {
        Features.build = true
        val gs = MemoryService("ngs")
        Providers.testDoubles = listOf(gs)
        val songs = (1..30 * 40).map { song(it) }
        gs.catalogue += songs
        songs.chunked(40).forEachIndexed { i, l -> gs.lists["List $i"] = l.toMutableList() }
        ntfy.perDay = 250
        val env = ana.env
        val (c, made) = runBlocking { Collections.create(env, "Ana's playlists", "Ana", "ngs", gs.lists.map { Playlist(it.key, it.key, it.value.size) }, address, "ntfy", Invite.NTFY) }
        assertTrue(made.failed.toString(), made.complete)
        // The list and its thirty entries: not a message for each playlist.
        assertTrue("to make it: ${ntfy.published}", ntfy.published <= 5)
        runBlocking { for (j in Collections.order(env, Collections.get(env, c.id)!!)) SyncEngine(env).run(env.store.job(j)!!).let { assertTrue("${it.jobName}: ${it.error}", it.ok) } }
        println("collection of 30 x 40: ${ntfy.published} messages to make and fill; by topic: ${ntfy.messages.groupingBy { it.topic }.eachCount().values.sorted()}; by packet: ${ntfy.messages.groupingBy { it.text.split('.')[1] }.eachCount().values.sorted()}")
        // Half of ntfy.sh's 250 for the day: a song is a signature and a name, which no packing makes smaller.
        assertTrue("made and filled: ${ntfy.published}", ntfy.published <= 100)
        assertEquals(0, ntfy.refusals)
        val leo = Member("Leo")
        val joined = Collections.join(leo.env, Invite.parse(Collections.invite(env, c).link())!!, "", "", "Leo")
        assertEquals(30, Collections.entries(leo.env, joined).size)
    }
}
