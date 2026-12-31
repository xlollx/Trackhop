package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ReportNames
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.sync.PlaylistNotices.Counts
import com.xlollx.songport.sync.PlaylistNotices.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** The one list of what happened to the user's playlists: joining, the notice, its limits, what never leaves it. */
class PlaylistNoticesTest {
    private val env = ContractEnv()
    private val day = 24 * 60 * 60_000L
    private val now = System.currentTimeMillis()

    private fun t(n: Int) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"), album = "Album $n", durationMs = 200_000L + n)
    private fun swap(n: Int, to: Int = n + 1000) = PlaylistNotices.Pair(t(n), t(to), index = n, why = "isrc")
    private fun watched(vararg came: Int, went: List<Int> = emptyList(), at: Long = now, list: String = "p", name: String = "Marta's Indie") =
        PlaylistNotices.put(env, Kind.WATCHED, "svc", list, name, came = came.map { t(it) }, went = went.map { t(it) }, now = at)
    private fun gone(vararg went: Int, at: Long = now, list: String = "p", name: String = "Gym") =
        PlaylistNotices.put(env, Kind.GONE, "svc", list, name, went = went.map { t(it) }, now = at)
    private fun all() = PlaylistNotices.entries(env)
    private fun ids(l: List<Track>) = l.map { it.id }
    private fun weekly(on: Boolean) = env.store.updateSettings { it.copy(unplayableCheck = on) }

    @After fun tearDown() { PlaylistNotices.onPut = null }

    @Test fun whatIsPutForTheSamePlaylistIsOneEntryUntilItIsSeen() {
        watched(1, 2)
        watched(3, went = listOf(9))
        val e = all().single()
        assertEquals(listOf("s3", "s1", "s2"), ids(e.came))
        assertEquals(listOf("s9"), ids(e.went))
        assertEquals(Counts(came = 3, went = 1), e.fresh)
        // The song comes back whole: its page shows the length and the album, "put mine back" needs the id.
        assertEquals(t(3), e.came[0])
        PlaylistNotices.markSeen(env)
        watched(4, at = now + 1)
        assertEquals("what comes after is an entry of its own", listOf(listOf("s4"), listOf("s3", "s1", "s2")), all().map { ids(it.came) })
        assertEquals(listOf(false, true), all().map { it.seen })
    }

    @Test fun aSongThatCameAndWentAgainIsNoNews() {
        watched(1, 2)
        watched(went = listOf(1, 5))
        assertEquals(listOf("s2"), ids(all().single().came))
        assertEquals(listOf("s5"), ids(all().single().went))
        assertEquals(Counts(came = 1, went = 1), all().single().fresh)
        watched(5, went = listOf(2))
        assertEquals("nothing is left to tell", emptyList<PlaylistNotices.Entry>(), all())
    }

    @Test fun aSongAlreadyToldIsNotToldAgainWeekAfterWeek() {
        weekly(true)
        gone(1, 2)
        val n = PlaylistNotices.notice(env)!!
        assertEquals(1, n.ids.size)
        PlaylistNotices.markTold(env, n.ids)
        assertFalse("told, and not seen yet", all().single().seen)
        gone(1, 2, at = now + 7 * day)
        assertNull(PlaylistNotices.notice(env))
        assertEquals("the date of the news stays", now, all().single().at)
        gone(1, 2, 3, at = now + 14 * day)
        assertEquals("one entry, with one new song", Counts(went = 1), all().single().fresh)
        assertEquals(3, all().single().went.size)
        // Seen is the same: what holds still is not new.
        PlaylistNotices.markSeen(env)
        gone(1, 2, 3, at = now + 21 * day)
        assertTrue(all().single().let { it.seen && it.told })
        gone(4, at = now + 22 * day)
        assertFalse(all().single().let { it.seen || it.told })
    }

    @Test fun aSwappedSongIsKnownByBothItsVersions() {
        val put = { p: PlaylistNotices.Pair -> PlaylistNotices.put(env, Kind.SWAPPED, "svc", "p", "Road trip", pairs = listOf(p), now = now) }
        put(swap(1)); put(swap(1))
        assertEquals(1, all().single().pairs.size)
        assertEquals(PlaylistNotices.Pair(t(1), t(1001), 1, "isrc"), all().single().pairs[0])
        put(swap(1, to = 77))
        assertEquals("swapped again for another", 2, all().single().pairs.size)
    }

    @Test fun aSwapNobodyIsSureOfIsShownAndNeverTold() {
        weekly(true)
        fun put(vararg p: PlaylistNotices.Pair, at: Long) = PlaylistNotices.put(env, Kind.SWAPPED, "svc", "p", "Road trip", pairs = p.toList(), now = at)
        put(swap(1).copy(why = PlaylistNotices.UNSURE), at = now)
        assertEquals(1, all().single().pairs.size)
        assertNull(PlaylistNotices.notice(env))
        PlaylistNotices.markSeen(env)
        put(swap(2).copy(why = PlaylistNotices.UNSURE), at = now + 1)
        assertTrue("it does not make the entry new", all().single().let { it.seen && it.at == now && it.pairs.size == 2 })
        put(swap(3), swap(4).copy(why = PlaylistNotices.UNSURE), at = now + 2)
        assertEquals("notices_swapped(1)", PlaylistNotices.notice(env)!!.text)
        PlaylistNotices.drop(env, Kind.SWAPPED, "svc", "p", "s3")
        assertNull("only unsure ones are left", PlaylistNotices.notice(env))
    }

    @Test fun oneSongDoneWithLeavesAndAnEmptyEntryGoes() {
        gone(1, 2)
        PlaylistNotices.put(env, Kind.SWAPPED, "svc", "p", "Gym", pairs = listOf(swap(1)), now = now)
        PlaylistNotices.drop(env, Kind.GONE, "svc", "p", "s1")
        val e = all().first { it.kind == Kind.GONE }
        assertEquals(listOf("s2"), ids(e.went))
        assertEquals(Counts(went = 1), e.fresh)
        assertEquals("the other kind is not touched", 1, all().first { it.kind == Kind.SWAPPED }.pairs.size)
        PlaylistNotices.drop(env, Kind.GONE, "svc", "p", "s2")
        PlaylistNotices.drop(env, Kind.SWAPPED, "svc", "p", "s1")
        assertEquals(0, all().size)
    }

    @Test fun oneNoticeForAllOfThem() {
        weekly(true)
        watched(1, 2, 3, went = listOf(4))
        // A test's texts are "name(args)".
        PlaylistNotices.notice(env)!!.let { n ->
            assertEquals("Marta's Indie", n.title)
            assertEquals("notices_new(3), notices_went(1)", n.text)
        }
        gone(5, list = "gym")
        PlaylistNotices.put(env, Kind.SWAPPED, "svc", "road", "Road trip", pairs = listOf(swap(6), swap(7)), now = now + 1)
        val n = PlaylistNotices.notice(env)!!
        assertEquals("notices_title", n.title)
        assertEquals(setOf("notices_line(Marta's Indie,notices_new(3), notices_went(1))", "notices_line(Gym,notices_gone(1))", "notices_line(Road trip,notices_swapped(2))"), n.lines.toSet())
        PlaylistNotices.markTold(env, n.ids)
        assertNull(PlaylistNotices.notice(env))
        repeat(12) { watched(it, list = "l$it", name = "List $it", at = now + 2) }
        assertEquals(PlaylistNotices.MAX_LINES + 1, PlaylistNotices.notice(env)!!.lines.size)
        assertEquals("notices_more(4)", PlaylistNotices.notice(env)!!.lines.last())
    }

    @Test fun theWeeklyLookIsToldToWhoHadItOnAndNobodyElse() {
        gone(1)
        assertNull("off, as it was", PlaylistNotices.notice(env))
        assertEquals("the page shows it all the same", 1, all().size)
        weekly(true)
        assertEquals("Gym", PlaylistNotices.notice(env)!!.title)
        env.store.updateSettings { it.copy(watchNotices = false) }
        watched(1, list = "w")
        assertEquals("Gym", PlaylistNotices.notice(env)!!.title)
    }

    @Test fun aLongListKeepsTheFirstSongsAndTheNumberOfAll() {
        weekly(true)
        gone(*(1..300).toList().toIntArray())
        val e = all().single()
        assertEquals(PlaylistNotices.MAX_SONGS, e.went.size)
        assertEquals(250, e.more('w'))
        assertEquals(300, e.counts.went)
        assertEquals("notices_gone(300)", PlaylistNotices.notice(env)!!.text)
        PlaylistNotices.markTold(env, listOf(e.id))
        gone(*(1..300).toList().toIntArray(), at = now + 7 * day)
        assertTrue("those not kept in full are not news either", all().single().told)
        PlaylistNotices.drop(env, Kind.GONE, "svc", "p", "s300")
        assertEquals(299, all().single().counts.went)
    }

    @Test fun theListIsBounded() {
        gone(1, at = now - 61 * day, list = "old")
        assertEquals(0, all().size)
        gone(1, at = now - 59 * day, list = "old")
        assertEquals(1, all().size)
        // What still holds stays, however long ago it began.
        gone(1, at = now - 1 * day, list = "old")
        assertEquals(1, PlaylistNotices.entries(env, now + 50 * day).size)
        repeat(210) { watched(it, list = "l$it", at = now + it) }
        assertEquals(PlaylistNotices.MAX, all().size)
        assertEquals("the newest stay", "l209", all().first().playlistId)
        repeat(210) { i -> PlaylistNotices.put(env, Kind.WATCHED, "svc", "l$i", "L", came = (1..100).map { t(i * 1000 + it) }, now = now + 1000 + i) }
        assertTrue(File(env.dataDir, PlaylistNotices.FILE).length() < 2_000_000)
    }

    @Test fun onePersonsListIsNotAnothers() {
        val other = ContractEnv()
        watched(1)
        assertEquals(0, PlaylistNotices.entries(other).size)
        assertNotEquals(env.dataDir, other.dataDir)
    }

    @Test fun namesStayOutOfTheLogAndOfAReport() {
        weekly(true)
        watched(1); gone(2, name = "Songs for Giulia")
        PlaylistNotices.notice(env)
        // A folder where the file should be: it cannot be saved, and the log says so without names.
        val broken = ContractEnv().also { File(it.dataDir, PlaylistNotices.FILE + "/x").mkdirs() }
        PlaylistNotices.put(broken, Kind.GONE, "svc", "p", "Songs for Giulia", went = listOf(t(1)))
        assertTrue(broken.logs.isNotEmpty())
        assertFalse((env.logs + broken.logs).any { l -> listOf("Giulia", "Marta", "Song number", "Band").any { it in l } })
        val hidden = ReportNames(env).hide("reading Songs for Giulia: Song number 2 by Band 2; Marta's Indie: not found")
        assertFalse(hidden, listOf("Giulia", "number 2", "Band 2", "Marta").any { it in hidden })
    }

    @Test fun aDamagedFileOrAnEntryOfANewerVersionLosesOnlyItself() {
        watched(1); gone(2)
        val f = File(env.dataDir, PlaylistNotices.FILE)
        f.writeText(f.readText().replace("\"GONE\"", "\"SOMETHING_NEW\""))
        assertEquals(listOf(Kind.WATCHED), all().map { it.kind })
        f.writeText("{\"entr")
        assertEquals(0, all().size)
        gone(2)
        assertEquals(1, all().size)
    }

    @Test fun whoPutsWakesTheDailyLook() {
        var woken = 0
        PlaylistNotices.onPut = { woken++ }
        watched(1)
        PlaylistNotices.put(env, Kind.GONE, "svc", "p", "Gym")
        assertEquals(1, woken)
    }

    @Test fun nobodyIsToldAtNight() {
        val z = ZoneId.of("Europe/Rome")
        fun at(h: Int, m: Int = 0, d: Int = 10) = LocalDateTime.of(2026, 12, d, h, m).atZone(z).toInstant().toEpochMilli()
        assertEquals(listOf(true, true, false, false, true), listOf(3, 7, 8, 21, 22).map { PlaylistNotices.night(at(it), z) })
        assertEquals(at(10), PlaylistNotices.nextTelling(at(3), z))
        assertEquals(at(10, d = 11), PlaylistNotices.nextTelling(at(10), z))
        assertEquals(at(10, d = 11), PlaylistNotices.nextTelling(at(23, 30), z))
    }

    @Test fun theChannelsThatToldOfUnplayableSongsKeepTellingThem() {
        env.keyValues("notify")["channels"] = """[{"id":"a","kind":"gotify","name":"A","enabled":true,"events":["review"],"settings":{"server":"https://a.example","token":"x"}},
            {"id":"b","kind":"gotify","name":"B","enabled":true,"events":["failed"],"settings":{"server":"https://b.example","token":"x"}}]"""
        val (a, b) = Notify.channels(env)
        assertEquals(setOf(Notify.Event.REVIEW, Notify.Event.PLAYLISTS, Notify.Event.HOPBACK), a.events)
        assertEquals(setOf(Notify.Event.FAILED, Notify.Event.HOPBACK), b.events)
        // Turned off since: it stays off.
        Notify.put(env, a.copy(events = setOf(Notify.Event.REVIEW)))
        assertEquals(setOf(Notify.Event.REVIEW), Notify.channel(env, "a")!!.events)
        assertFalse("v" in Notify.shown(a))
    }

    @Test fun itsNoticeLeadsToItsPage() {
        assertEquals(NotifTarget.PlaylistNews, NotifTarget.parse(NotifTarget.PlaylistNews.encode()))
    }
}
