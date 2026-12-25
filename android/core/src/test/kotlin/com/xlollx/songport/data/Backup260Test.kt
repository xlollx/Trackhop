package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.UsageStats
import com.xlollx.songport.sync.Wanted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The small things a new phone or server had to be told again by hand until 2.6.0. */
class Backup260Test {
    private fun export(e: ContractEnv, history: Boolean = false) = ConfigBackup.read(ConfigBackup.export(e, "Trackhop 2.6.0 (Android)", history = history, language = "it"))
    private val job = SyncJob("j", "A sync", PlaylistRef("youtube", "a", "a"), PlaylistRef("subsonic", "b", "b"))
    private fun run(id: String, at: Long, added: Int = 0, vararg missing: Track) = SyncReport(id, "j", "A sync", at, 1, sourceCount = 9, added = added, unmatched = missing.map { it.toString() }, unmatchedTracks = missing.toList())
    private val song = Track(id = "1", title = "Midnight City", artists = listOf("M83"))
    private val other = Track(id = "2", title = "Teardrop", artists = listOf("Massive Attack"))

    @Test fun aSongTickedGotItStaysTicked() {
        val from = ContractEnv().apply { store.update { it.copy(jobs = listOf(job), reports = listOf(run("r", 5, 0, song, other))) } }
        Wanted.refresh(from.store, 10)
        val id = Wanted.list(from.store.data).single { it.title == song.title }.id
        assertEquals(1, Wanted.mark(from.store, listOf(id), true))
        val s = export(from)
        assertEquals("only the ticked ones", setOf(id), s.got.keys)

        val here = ContractEnv()
        ConfigBackup.import(here, s)
        // Looked at before the sync has run here, then after.
        val now = System.currentTimeMillis()
        Wanted.refresh(here.store, now); Wanted.refresh(here.store, now + 1)
        here.store.update { it.copy(reports = listOf(run("r2", now, 0, song, other))) }
        Wanted.refresh(here.store, now + 2)
        assertEquals(listOf(other.title), Wanted.list(here.store.data).filterNot { it.got }.map { it.title })
        // Found since: forgotten, as any other.
        here.store.update { it.copy(reports = listOf(run("r3", now + 3, 0, other))) }
        Wanted.refresh(here.store, now + 4)
        assertFalse(id in here.store.data.wanted)
        // Listed here already, and not ticked: ticked on either is ticked.
        val listed = ContractEnv().apply { store.update { it.copy(jobs = listOf(job), reports = listOf(run("r", 5, 0, song, other))) } }
        Wanted.refresh(listed.store, now)
        ConfigBackup.import(listed, s)
        assertEquals(listOf(song.title), Wanted.list(listed.store.data, filter = Wanted.Filter(withGot = true)).filter { it.got }.map { it.title })
        // One whose sync never runs here does not wait for ever.
        val idle = ContractEnv().also { ConfigBackup.import(it, s) }
        Wanted.refresh(idle.store, now); assertEquals(1, idle.store.data.wanted.size)
        Wanted.refresh(idle.store, now + 91 * 86_400_000L); assertEquals(0, idle.store.data.wanted.size)
    }

    @Test fun theTotalOfAddedSongsGoesOnAndIsNeverCountedTwice() {
        val from = ContractEnv().apply { store.update { it.copy(jobs = listOf(job), reports = listOf(run("r1", 5, 30), run("r2", 6, 12).copy(partial = true)), droppedAdded = 100) } }
        for (history in listOf(false, true)) {
            val s = export(from, history)
            assertEquals(130, s.added)
            val here = ContractEnv()
            repeat(2) { ConfigBackup.import(here, s); assertEquals("history $history, time $it", 130, UsageStats.added(here.store.data)) }
            // On the device that wrote it, which has added more since: nothing changes.
            val later = ContractEnv().apply { store.update { from.store.data.copy(reports = from.store.data.reports + run("r3", 9, 5)) } }
            ConfigBackup.import(later, s)
            assertEquals(135, UsageStats.added(later.store.data))
        }
    }

    @Test fun aSentenceTakenAwayIsNotPutBack() {
        val from = ContractEnv().apply { store.putSigned("spotify", "p", 7); store.putSigned("spotify", "failed", -7) }
        val here = ContractEnv().apply { store.putSigned("spotify", "mine", 3); store.putSigned("spotify", "p", -9) }
        ConfigBackup.import(here, export(from))
        assertEquals(listOf(7L, 3L, 0L), listOf("p", "mine", "failed").map { here.store.signedState("spotify", it) })
    }

    @Test fun theLanguageAndTheLookOfAServersPagesTravel() {
        val server = ContractEnv().apply { keyValues("ui").let { it["style"] = "walnut"; it["concertsCountry"] = "IT"; it["crowdSeen"] = "x" }; keyValues("api").let { it["webhook"] = "https://hooks.example.org/a-secret"; it["token"] = "a-hash" } }
        val text = ConfigBackup.export(server, "Trackhop server 2.6.0")
        assertFalse("which there were, not what they are", "a-secret" in text || "a-hash" in text)
        val s = ConfigBackup.read(text)
        assertEquals(mapOf("style" to "walnut", "concertsCountry" to "IT"), s.pages)
        // Through a phone, which has no use for them, to another server.
        val phone = ContractEnv().also { ConfigBackup.import(it, s) }
        val back = export(phone)
        assertEquals(s.pages, back.pages)
        assertEquals("it", back.language)
        val other = ContractEnv().apply { keyValues("ui")["theme"] = "dark" }
        assertEquals("it", ConfigBackup.import(other, back.copy(pages = back.pages + ("crowdSeen" to "y"))).again.language)
        assertEquals(listOf("walnut", "dark", null), listOf("style", "theme", "crowdSeen").map { other.keyValues("ui")[it] })
        assertEquals(listOf("webhook", "token"), ConfigBackup.import(ContractEnv(), s).again.server)
    }
}
