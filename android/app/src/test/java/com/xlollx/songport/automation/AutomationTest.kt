package com.xlollx.songport.automation

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** A sync named by an automation app: by its id, or its name whatever the case. */
class AutomationTest {
    private fun job(id: String, name: String) = SyncJob(id = id, name = name, source = PlaylistRef("a", "p", "p"), target = PlaylistRef("b", "t", "t"))
    private val jobs = listOf(job("1", "Metal & More"), job("2", "Rap"), job("Rap", "Other"))

    @Test fun byIdFirstThenByName() {
        assertEquals("1", Automation.find(jobs, "1")?.id)
        assertEquals("1", Automation.find(jobs, " metal & more ")?.id)
        // An id wins over another sync's name.
        assertEquals("Rap", Automation.find(jobs, "Rap")?.id)
        assertNull(Automation.find(jobs, "Jazz"))
    }

    @Test fun aGroupByTagOrLabelTurnedOnOnly() {
        val data = com.xlollx.songport.data.StoreData(
            jobs = listOf(
                job("1", "A").copy(tags = mapOf("Genre" to "Metal")),
                job("2", "B").copy(tags = mapOf("genre" to "metal"), enabled = false),
                job("3", "C").copy(tags = mapOf("gym" to ""), label = "teal", color = "teal"),
            ),
            settings = com.xlollx.songport.data.Settings(labels = listOf(com.xlollx.songport.model.Label("teal", "teal", "Gym"))),
        )
        assertEquals(listOf("1"), Automation.group(data, "genre=metal", null).map { it.id })
        assertEquals(listOf("3"), Automation.group(data, "gym", null).map { it.id })
        assertEquals(listOf("3"), Automation.group(data, null, "gym").map { it.id })
        assertEquals(emptyList<String>(), Automation.group(data, "genre", "gym").map { it.id })
        // A tag without a key starts nothing, rather than everything.
        assertEquals(emptyList<String>(), Automation.group(data, "=metal", null).map { it.id })
    }

    // ---- multi syncs
    private fun hub(g: String) = PlaylistRef(com.xlollx.songport.shared.SharedProvider.ID, g, g)
    private fun down(id: String, g: String, up: String? = null, enabled: Boolean = true) =
        SyncJob(id, id, hub(g), PlaylistRef("tidal", "m$id", id), linkedJobId = up, enabled = enabled)
    private fun up(id: String, g: String, down: String) = SyncJob(id, id, PlaylistRef("tidal", "m$down", down), hub(g), linkedJobId = down, twin = true)
    private fun group(id: String, name: String, transport: String = com.xlollx.songport.shared.Invite.LOCAL) =
        com.xlollx.songport.shared.SharedGroup(id, name, "k", "k", "", transport = transport)
    private val multi = com.xlollx.songport.data.StoreData(
        jobs = listOf(job("a", "Classic"), down("d1", "g", up = "u1"), up("u1", "g", "d1"), down("d2", "g"), down("d3", "g", enabled = false), down("f1", "friends")),
        groups = listOf(group("g", "Road Trip"), group("friends", "Friends", com.xlollx.songport.shared.Invite.FOLDER), group("empty", "Empty")),
    )

    @Test fun aMultiSyncByNameOrIdButNotAFriendsGroup() {
        assertEquals("g", Automation.findGroup(multi, " road trip ")?.id)
        assertEquals("g", Automation.findGroup(multi, "g")?.id)
        assertNull(Automation.findGroup(multi, "Friends"))
        assertNull(Automation.findGroup(multi, "Nope"))
        assertNull(Automation.findGroup(multi, "  "))
    }

    @Test fun aMultiSyncRunsItsSyncsThatAreOnInTheGroupsOrder() {
        assertEquals(listOf("u1", "d1", "d2"), Automation.groupJobIds(multi, Automation.findGroup(multi, "Road Trip")!!))
        // A group with no sync turned on starts nothing.
        assertEquals(emptyList<String>(), Automation.groupJobIds(multi, Automation.findGroup(multi, "Empty")!!))
    }

    @Test fun theGroupEventSumsWhatRanAndLeavesOutWhatWasSkipped() {
        val b = com.xlollx.songport.sync.SyncState.Batch(
            "b", "g", listOf("u1", "d1", "d2", "d3"),
            outcomes = mapOf(
                "u1" to com.xlollx.songport.sync.SyncState.JobResult(added = 2, removed = 1, notFound = 3),
                "d1" to com.xlollx.songport.sync.SyncState.JobResult(ok = false, error = "x", added = 4),
                "d2" to com.xlollx.songport.sync.SyncState.JobResult(added = 5),
                "d3" to com.xlollx.songport.sync.SyncState.JobResult(skipped = "off", added = 100),
            ),
        )
        val r = Automation.groupResult("g", "Road Trip", b)
        assertEquals(Automation.GroupResult("g", "Road Trip", ran = 3, failed = 1, added = 11, removed = 1, notFound = 3), r)
        assertEquals(false, r.ok)
        assertEquals(true, Automation.groupResult("g", "R", b.copy(outcomes = mapOf("u1" to com.xlollx.songport.sync.SyncState.JobResult()))).ok)
        // Nothing ran: not a success.
        assertEquals(false, Automation.groupResult("g", "R", b.copy(outcomes = emptyMap())).ok)
    }

    // ---- runs sent to MainActivity (launcher shortcuts, or any other app)
    @Test fun onlyOurShortcutsOrAutomationOnRunWithoutAsking() {
        val mine = "6f1c2a9e-0000-4000-8000-123456789abc"
        assertTrue("our dynamic shortcut", Automation.runsWithoutAsking(mine, mine, automationOn = false))
        assertFalse("another app, automation off", Automation.runsWithoutAsking(null, mine, automationOn = false))
        assertFalse("a wrong token", Automation.runsWithoutAsking("guess", mine, automationOn = false))
        assertFalse("an empty token never matches", Automation.runsWithoutAsking("", "", automationOn = false))
        // Tasker, Routines, the static "Sync all" shortcut: as the broadcast commands, with automation on.
        assertTrue(Automation.runsWithoutAsking(null, mine, automationOn = true))
    }

    @Test fun aRunIsNamedAndCheckedBeforeAnythingIsAsked() {
        assertEquals(Automation.Command.ALL, Automation.Command.of(all = true, sync = "x", group = null))
        assertEquals("sync:1", Automation.Command.of(all = false, sync = "1", group = null))
        assertEquals("group:g", Automation.Command.of(all = false, sync = "1", group = "g"))
        assertNull(Automation.Command.of(all = false, sync = " ", group = null))
        val data = com.xlollx.songport.data.StoreData(jobs = jobs)
        assertTrue(Automation.Command.exists(data, "all"))
        assertTrue(Automation.Command.exists(data, "sync:2"))
        assertFalse("a shortcut that outlived its sync asks nothing", Automation.Command.exists(data, "sync:gone"))
        assertFalse(Automation.Command.exists(data, "group:none"))
        assertFalse(Automation.Command.exists(data, "rm -rf"))
    }

    /** Any app on the phone can read the event: the error says what went wrong, not where the user's server is nor who they are. */
    @Test fun theErrorOfTheEventNamesNoServerAndNoAccount() {
        val known = com.xlollx.songport.data.PrivateData(listOf("https://music.example-home.org:4533"), listOf("s3cretToken99"), listOf("marta.rossi"))
        val sent = Automation.errorText("Navidrome: could not reach https://music.example-home.org:4533/rest/ping as marta.rossi (s3cretToken99): timed out", known)
        listOf("example-home", "marta.rossi", "s3cretToken99").forEach { assertFalse(it, it in sent) }
        // Scripts look for words in it: those stay.
        assertTrue(sent, "Navidrome: could not reach" in sent && "timed out" in sent)
        // An address across the 300th character does not come out in half.
        val long = Automation.errorText("x".repeat(280) + " https://music.example-home.org:4533/rest", known)
        assertFalse(long, "music.ex" in long)
        assertTrue(long.length <= 300)
    }
}
