package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** How the page "Missing on my server" lays the list out ([Wanted.sections]), and what it knows of the last send ([WantedToServer.last]). */
class WantedPageTest {
    private val day = 86_400_000L
    private val t0 = LocalDate.of(2026, 12, 1).toEpochDay() * day + 9 * 3_600_000L

    private fun job(id: String, on: Boolean = true) = SyncJob(id, "Sync $id", PlaylistRef("spotify", "p$id", "p"), PlaylistRef("jellyfin", "t$id", "t"), enabled = on)
    private fun track(title: String, artist: String, album: String = "") = Track("$artist$title", title, listOf(artist), album = album)
    private fun run(job: String, at: Long, vararg missing: Track) =
        SyncReport("r$job", job, "Sync $job", at, 1000, sourceCount = 10, unmatched = missing.map { it.toString() }, unmatchedTracks = missing.toList())

    private val shared = track("Numb", "Sleep Theory", "Afterglow")
    private val data = StoreData(
        jobs = listOf(job("b"), job("a")),
        reports = listOf(
            run("b", t0, track("Yen", "Slipknot", "The End, So Far"), shared, track("Ditch", "Lamb of God")),
            run("a", t0 + day, shared, track("Finale", "Slipknot", "The End, So Far")),
        ),
    )

    private fun lay(byAlbum: Boolean = false, only: String? = null, list: List<Wanted.Want> = Wanted.list(data, filter = Wanted.Filter(sync = only, withGot = true))) =
        Wanted.sections(list, data, byAlbum, only, ZoneOffset.UTC)

    @Test fun eachSongIsOnceUnderTheFirstSyncThatMissesItAndNamesTheOthers() {
        val s = lay()
        assertEquals(listOf("Sync b", "Sync a"), s.map { it.sync?.syncName })
        assertEquals(listOf("Ditch", "Numb", "Yen"), s[0].rows.map { it.want.title })
        assertEquals(listOf("Finale"), s[1].rows.map { it.want.title })
        assertEquals(listOf(emptyList(), listOf("Sync a"), emptyList()), s[0].rows.map { r -> r.syncs.map { it.syncName } })
    }

    @Test fun sinceIsTheGroupsAndARowsOnlyWhereItDiffers() {
        val list = Wanted.list(data).map { if (it.title == "Yen") it.copy(firstSeen = t0 - 3 * day) else it }
        val s = lay(list = list)[0]
        assertEquals(LocalDate.of(2026, 12, 1), s.since)
        assertEquals(listOf(null, null, LocalDate.of(2026, 11, 28)), s.rows.map { it.since })
        // As many of one day as of the other: the earlier one.
        assertEquals(LocalDate.of(2026, 11, 28), lay(list = list.filter { it.title != "Numb" })[0].since)
    }

    @Test fun openedFromASyncEverySongIsUnderThatOne() {
        val s = lay(only = "a")
        assertEquals(listOf("Sync a"), s.map { it.sync?.syncName })
        assertEquals(listOf("Numb", "Finale"), s[0].rows.map { it.want.title })
        assertEquals(listOf("Sync b"), s[0].rows[0].syncs.map { it.syncName })
        // By its name, as an address may say it.
        assertEquals(listOf("Sync a"), lay(only = "sync A").map { it.sync?.syncName })
    }

    @Test fun byAlbumARowNamesItsSyncsOnlyWhereThereAreSeveral() {
        val s = lay(byAlbum = true)
        assertEquals(listOf("Lamb of God" to "", "Sleep Theory" to "Afterglow", "Slipknot" to "The End, So Far"), s.map { it.album!!.artist to it.album!!.album })
        assertEquals(listOf("Finale", "Yen"), s[2].rows.map { it.want.title })
        assertEquals(listOf(listOf("Sync a"), listOf("Sync b")), s[2].rows.map { r -> r.syncs.map { it.syncName } })
        val one = Wanted.list(data.copy(jobs = listOf(job("b"))))
        assertEquals(emptyList<Wanted.From>(), Wanted.sections(one, data.copy(jobs = listOf(job("b"))), true, null, ZoneOffset.UTC).flatMap { it.rows }.flatMap { it.syncs })
    }

    @Test fun whatADeviceSentIsUnderItsOwnNameAfterTheSyncs() {
        val env = ContractEnv()
        env.store.update { data }
        Wanted.importFrom(env.store, "app:x", listOf(track("Elsewhere", "Nobody"), shared), t0)
        val s = Wanted.sections(Wanted.list(env.store.data), env.store.data, false, null, ZoneOffset.UTC)
        assertEquals(listOf("Sync b", "Sync a", "Trackhop app"), s.map { it.sync?.syncName })
        assertEquals(listOf("Elsewhere"), s[2].rows.map { it.want.title })
    }

    @Test fun keysAreNeverTheSameTwice() {
        val many = data.copy(reports = listOf(
            run("b", t0, *(1..500).map { track("Song ${it % 60}", "Artist ${it % 7}", "Album ${it % 3}") }.toTypedArray()),
            run("a", t0, *(1..500).map { track("Song ${it % 50}", "Artist ${it % 5}", "") }.toTypedArray()),
        ))
        for (byAlbum in listOf(false, true)) {
            val s = Wanted.sections(Wanted.list(many), many, byAlbum, null, ZoneOffset.UTC)
            assertEquals(s.size, s.map { it.key }.toSet().size)
            val rows = s.flatMap { it.rows }.map { it.want.id }
            assertEquals(rows.size, rows.toSet().size)
        }
    }

    /** The list of a sync that is off, opened from it, is ticked as any other. */
    @Test fun aSongOfASyncThatIsOffIsTickedToo() {
        val env = ContractEnv()
        env.store.update { data.copy(jobs = listOf(job("b", on = false))) }
        Wanted.refresh(env.store, t0)
        val ids = Wanted.list(env.store.data, filter = Wanted.Filter(sync = "b")).map { it.id }
        assertEquals(3, ids.size)
        assertEquals(3, Wanted.mark(env.store, ids, true))
        assertEquals(emptyList<Wanted.Want>(), Wanted.list(env.store.data, filter = Wanted.Filter(sync = "b")))
    }

    @Test fun theLastSendIsRememberedAndAFailureKeepsWhenItLastWentWell() {
        val env = ContractEnv()
        assertNull(WantedToServer.last(env))
        WantedToServer.remember(env, WantedToServer.Result.Sent(4, folder = false), 1_000)
        assertEquals(WantedToServer.Last(1_000, null, false), WantedToServer.last(env))
        val refused = WantedToServer.Result.Failed("answered 500", WantedToServer.Kind.OTHER)
        WantedToServer.remember(env, refused, 2_000)
        assertEquals(WantedToServer.Last(1_000, refused, false), WantedToServer.last(env))
        // An older server does not say whether it has a folder.
        WantedToServer.remember(env, WantedToServer.Result.Sent(4), 3_000)
        assertEquals(WantedToServer.Last(3_000, null, null), WantedToServer.last(env))
    }
}
