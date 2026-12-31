package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.RadioSource
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedProvider
import com.xlollx.songport.sync.SyncProfiles.Part
import com.xlollx.songport.sync.SyncProfiles.Why
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Options kept under a name and given to syncs (#68): a copy at that moment, removals only with a yes of their own. */
class SyncProfilesTest {
    @Before fun setUp() = Providers.install(listOf(Providers.Factory(SubsonicProvider.SERVICE) { SubsonicProvider(it) }), singletons = listOf(LocalFilesProvider))
    @After fun tearDown() = Providers.install(emptyList())

    private fun job(id: String, mirror: Boolean = false) = SyncJob(id = id, name = id, source = PlaylistRef("spotify", "s$id"), target = PlaylistRef("ytm", "t$id"), mirrorRemovals = mirror)
    private val morning = SavedSchedule("m", "Mornings", 1440, "07:30")
    private val plain = job("plain")
    private val mirror = job("mirror", mirror = true)
    private val archive = job("archive").copy(archive = true)
    private val there = job("there").copy(linkedJobId = "back")
    private val back = job("back").copy(linkedJobId = "there", twin = true)
    private val radio = job("radio").copy(radio = RadioSource("A station", "https://a.example.org"))
    private val stars = SyncJob("stars", "stars", PlaylistRef(LocalFilesProvider.id, "x"), PlaylistRef("subsonic", "y"))
    private val d = StoreData(jobs = listOf(plain, mirror, archive, there, back, radio, stars), settings = Settings(savedSchedules = listOf(morning)))
    private val all = setOf("plain", "mirror", "archive", "there", "radio", "stars")
    /** The other half of a pair takes the timing with it: "manual" written as such. */
    private val onWifi = d.jobs.map { it.copy(wifiOnly = true, everyMinutes = if (it.id == "back") 0 else it.everyMinutes) }
    private fun StoreData.j(id: String) = jobs.first { it.id == id }
    private fun plan(p: SyncProfile, ids: Set<String> = all, removals: Boolean = false, data: StoreData = d) = SyncProfiles.plan(data, ids, p, removals, weekday = 3)
    private fun SyncProfiles.Plan.row(part: Part) = rows.single { it.part == part }

    // ------------------------------------------------------------ the library

    @Test fun savedFoundRenamedAndDeletedWithoutTouchingASync() {
        val a = SyncProfile("a", "  Nightly ", everyMinutes = 1440, at = "07:30", wifiOnly = true)
        val one = SyncProfiles.save(d, a)
        assertEquals("Nightly", SyncProfiles.find(one, "a")!!.name)
        assertEquals("07:30", SyncProfiles.find(one, "a")!!.at)
        assertEquals("a", SyncProfiles.named(one, "nightly")!!.id)
        // The same name twice, no name, nothing in it: not saved.
        assertSame(one, SyncProfiles.save(one, a.copy(id = "b", name = "NIGHTLY")))
        assertSame(one, SyncProfiles.save(one, a.copy(id = "b", name = " ")))
        assertSame(one, SyncProfiles.save(one, SyncProfile("b", "Empty")))
        // Applied, then changed, then deleted: the sync keeps what it was given.
        val given = SyncProfiles.plan(one, setOf("plain"), SyncProfiles.find(one, "a")!!, false, 3).after
        val changed = SyncProfiles.save(given, a.copy(everyMinutes = 60, at = null, wifiOnly = false))
        assertEquals(1, changed.settings.syncProfiles.size)
        assertSame(given.jobs, changed.jobs)
        val gone = SyncProfiles.delete(changed, "a")
        assertTrue(gone.settings.syncProfiles.isEmpty())
        assertEquals(1440, gone.j("plain").everyMinutes)
    }

    @Test fun whatContradictsItselfIsNotKept() {
        val c = SyncProfiles.clean(SyncProfile("a", "A", changes = ProfileChanges.ARCHIVE, renews = true, keepOrder = true, strictness = 7, explicit = 0, explicitOnly = true, scheduleId = "m"))
        assertNull(c.renews); assertNull(c.keepOrder); assertEquals(1, c.strictness); assertFalse(c.explicitOnly); assertNull(c.scheduleId)
    }

    // ------------------------------------------------------------ made from a sync

    @Test fun madeFromASyncItHoldsItsOptionsAndNothingOfItsEnds() {
        val j = Schedules.link(stars.copy(name = "My sync", copyRatings = true, copyComputedRatings = true, mirrorRemovals = true, followsChanges = true, wifiOnly = true, color = "teal",
            policy = MatchPolicy(strictness = 1, explicit = -1, explicitOnly = true, studioOnly = true), blocklistMode = FilterMode.OFF, aiFilterMode = FilterMode.ON), morning)
        val p = SyncProfiles.from(j, "Mine", "p")
        assertEquals(SyncProfile("p", "Mine", everyMinutes = 1440, at = "07:30", scheduleId = "m", wifiOnly = true, changes = ProfileChanges.MIRROR, renews = true, ratings = BulkEdit.Ratings.ALL,
            keepOrder = p.keepOrder, strictness = 1, explicit = -1, explicitOnly = true, sameAlbum = false, studioOnly = true, artistsMayDiffer = false,
            blocklist = FilterMode.OFF, aiFilter = FilterMode.ON, copyCover = p.copyCover), p)
        val written = kotlinx.serialization.json.Json { encodeDefaults = true }.encodeToString(SyncProfile.serializer(), p)
        for (word in listOf("subsonic", "source", "target", "account", "My sync", "teal")) assertFalse("$word in $written", written.contains(word, ignoreCase = true))
        // Given to a new sync between the same ends, the options come out the same.
        val n = SyncProfiles.onNew(d, stars.copy(id = "new"), p, removals = true, weekday = 3)
        assertEquals(j.copy(id = "new", name = "stars", color = null), n)
        // What a sync cannot have is not in its profile: a radio's timing, a pair's removals.
        assertNull(SyncProfiles.from(radio, "R").everyMinutes)
        assertNull(SyncProfiles.from(there, "T").changes)
        assertNull(SyncProfiles.from(plain, "P").ratings)
    }

    // ------------------------------------------------------------ applied

    @Test fun onlyWhatTheProfileSpeaksOfChanges() {
        val r = plan(SyncProfile("p", "P", wifiOnly = true))
        assertEquals(all, r.changed)
        assertEquals(6, r.syncs)
        assertEquals(listOf(SyncProfiles.Row(Part.WIFI, 6, 0, 0)), r.rows)
        // The other half of the pair with it, and nothing else on any sync.
        assertEquals(onWifi, r.after.jobs)
        assertFalse(r.asks)
        // Given again there is nothing to do.
        val again = plan(SyncProfile("p", "P", wifiOnly = true), data = r.after)
        assertEquals(emptySet<String>(), again.changed); assertEquals(6, again.row(Part.WIFI).same); assertSame(r.after, again.after)
    }

    @Test fun theTimingIsTheProfilesWholeOrItsSavedSchedule() {
        val days = plan(SyncProfile("p", "P", everyMinutes = 10080, at = "21:00", days = listOf(2, 5)))
        assertEquals(Schedules.spec(10080, "21:00", listOf(2, 5)), Schedules.specOf(days.after.j("plain")))
        assertEquals("both halves of a pair", Schedules.specOf(days.after.j("there")), Schedules.specOf(days.after.j("back")))
        assertEquals(SyncProfiles.Row(Part.TIMING, 5, 0, why = mapOf(Why.RADIO to 1)), days.row(Part.TIMING))
        assertEquals("a radio runs by its window", radio, days.after.j("radio"))
        // By hand only.
        assertEquals(0, Timing.interval(plan(SyncProfile("p", "P", everyMinutes = 0), data = days.after).after.j("plain")))
        // Linked: the schedule as it is now, not as it was when the profile was saved.
        val linked = SyncProfile("p", "P", everyMinutes = 60, scheduleId = "m")
        plan(linked).after.j("plain").let { assertEquals("m", it.scheduleId); assertEquals("07:30", it.at) }
        // The schedule deleted: its last timing, as each sync's own.
        val later = Schedules.delete(Schedules.save(SyncProfiles.save(d, linked), morning.copy(at = "08:15")), "m")
        plan(SyncProfiles.find(later, "p")!!, data = later).after.j("plain").let { assertNull(it.scheduleId); assertEquals("08:15", it.at); assertEquals(1440, it.everyMinutes) }
    }

    @Test fun removalsWaitForTheirOwnYes() {
        val p = SyncProfile("p", "P", wifiOnly = true, changes = ProfileChanges.MIRROR, renews = true)
        val no = plan(p)
        assertTrue(no.asks)
        assertEquals("named whether or not the yes is there", listOf("plain", "stars"), no.startRemoving.map { it.id })
        assertEquals(listOf("plain", "mirror", "stars"), no.removeFreely.map { it.id })
        val own = mapOf(Why.RADIO to 1, Why.TWO_WAY to 1, Why.ARCHIVE to 1)
        // Without it all the rest is done, and not one sync removes more than it did.
        assertEquals(onWifi, no.after.jobs)
        assertEquals(SyncProfiles.Row(Part.CHANGES, 0, 1, waits = 2, why = own), no.row(Part.CHANGES))
        assertEquals(SyncProfiles.Row(Part.RENEWS, 0, 0, waits = 3, why = own), no.row(Part.RENEWS))
        val yes = plan(p, removals = true)
        assertEquals(no.startRemoving, yes.startRemoving); assertEquals(no.removeFreely, yes.removeFreely)
        for (id in listOf("plain", "mirror", "stars")) assertTrue(id, yes.after.j(id).let { it.mirrorRemovals && it.followsChanges })
        // A pair, an archive and a radio keep their own.
        for (id in listOf("archive", "there", "back", "radio")) assertEquals(onWifi.first { it.id == id }, yes.after.j(id))
        assertEquals(SyncProfiles.Row(Part.CHANGES, 2, 1, why = own), yes.row(Part.CHANGES))
        assertEquals(SyncProfiles.Row(Part.RENEWS, 3, 0, why = own), yes.row(Part.RENEWS))
    }

    @Test fun whatRemovesLessAsksNothing() {
        val add = plan(SyncProfile("p", "P", changes = ProfileChanges.ADD), data = d.copy(jobs = d.jobs.map { if (it.id == "mirror") it.copy(followsChanges = true) else it }))
        assertFalse(add.asks)
        assertEquals(setOf("mirror"), add.changed)
        add.after.j("mirror").let { assertFalse(it.mirrorRemovals); assertFalse(it.followsChanges) }
        assertTrue("an archive stays one", add.after.j("archive").archive)
        val keep = plan(SyncProfile("p", "P", changes = ProfileChanges.ARCHIVE))
        assertFalse(keep.asks)
        assertEquals(setOf("plain", "mirror", "stars"), keep.changed)
        assertFalse(keep.after.j("mirror").mirrorRemovals)
        assertEquals("a pair cannot be an archive", there, keep.after.j("there"))
        assertFalse("nothing to start: it mirrors already", plan(SyncProfile("p", "P", changes = ProfileChanges.MIRROR), setOf("mirror")).asks)
    }

    @Test fun starsOrderAndCoverOnlyWhereTheTargetTakesThem() {
        val r = plan(SyncProfile("p", "P", ratings = BulkEdit.Ratings.OWN, keepOrder = true, copyCover = false, blocklist = FilterMode.ON))
        assertEquals(SyncProfiles.Row(Part.RATINGS, 1, 0, why = mapOf(Why.STARS to 5)), r.row(Part.RATINGS))
        assertTrue(r.after.j("stars").copyRatings)
        // The other services are not there in this test: they take neither order nor cover.
        assertFalse(r.after.j("plain").keepOrder); assertTrue(r.after.j("plain").copyCover)
        assertEquals(6, r.row(Part.BLOCKLIST).changes)
        assertEquals(mapOf(Why.RADIO to 1, Why.ARCHIVE to 1, Why.ORDER to 3), r.row(Part.ORDER).why)
        assertEquals(mapOf(Why.COVER to 6), r.row(Part.COVER).why)
        // What would only count with mirrored removals, where there are none and none are given.
        assertEquals(mapOf(Why.RADIO to 1, Why.TWO_WAY to 1, Why.ARCHIVE to 1, Why.NO_MIRROR to 2), plan(SyncProfile("p", "P", renews = true), removals = true).row(Part.RENEWS).why)
    }

    @Test fun theFoldedPartsOfTheEditorSayHowManyAreSet() {
        val p = SyncProfile("p", "P", strictness = 0, explicit = 1, studioOnly = false, aiFilter = FilterMode.ON, copyCover = false, ratings = BulkEdit.Ratings.OFF)
        assertEquals(listOf(3, 1, 2), listOf(p.matchingSet, p.filtersSet, p.targetSet))
        assertEquals(listOf(0, 0, 0), SyncProfile("p", "P", everyMinutes = 60, keepOrder = true).let { listOf(it.matchingSet, it.filtersSet, it.targetSet) })
    }

    @Test fun matchingRulesReachBothHalvesOfAPair() {
        val r = plan(SyncProfile("p", "P", strictness = 1, explicit = 1, explicitOnly = true), setOf("there"))
        assertEquals(MatchPolicy(strictness = 1, explicit = 1, explicitOnly = true), r.after.j("back").policy)
        assertEquals(setOf("there"), r.changed)
        // "Prefer explicit" given over "Only explicit" is only a preference again.
        assertFalse(plan(SyncProfile("p", "P", explicit = 1), setOf("there"), data = r.after).after.j("there").policy.explicitOnly)
        assertTrue(plan(SyncProfile("p", "P", strictness = 0), setOf("there"), data = r.after).after.j("there").policy.explicitOnly)
    }

    @Test fun aMultiSyncTakesTheTimingAndKeepsTheRestToItsEditor() {
        val hub = PlaylistRef(SharedProvider.ID, "g1", "Mix")
        fun member(service: String) = PlaylistRef(service, "p").let { p -> listOf(SyncJob("d-$service", "Mix", hub, p, linkedJobId = "u-$service"), SyncJob("u-$service", "Mix", p, hub, linkedJobId = "d-$service", twin = true)) }
        val multi = StoreData(jobs = member("spotify") + member("tidal"), groups = listOf(SharedGroup("g1", "Mix", "k", "k", "", jobId = "d-spotify", twinId = "u-spotify", transport = Invite.LOCAL)))
        val r = plan(SyncProfile("p", "P", everyMinutes = 360, changes = ProfileChanges.MIRROR, renews = true, strictness = 1, blocklist = FilterMode.ON), setOf("d-spotify"), removals = true, data = multi)
        assertFalse(r.asks)
        for (j in r.after.jobs) assertEquals(Timing.apply(multi.j(j.id), 360, null, emptyList()), j)
        assertEquals(mapOf(Why.MULTI to 1), r.row(Part.CHANGES).why)
    }

    @Test fun aSyncOnTheServerIsNotChangedHere() {
        val served = d.copy(handedOver = mapOf("plain" to HandedOver("s", 1, true)))
        val r = plan(SyncProfile("p", "P", wifiOnly = true), setOf("plain", "mirror"), data = served)
        assertEquals(1, r.syncs); assertEquals(plain, r.after.j("plain"))
    }
}
