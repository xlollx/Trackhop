package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The target's description that goes on following the source's ([DescriptionFollow]): only where Trackhop wrote it, never over a person's words. */
class DescriptionFollowTest {
    private lateinit var env: ContractEnv
    private lateinit var src: DescribedService
    private lateinit var dst: DescribedService
    private lateinit var engine: SyncEngine
    private val signature = "\n\n" + Signature.SENTENCE

    @Before fun setUp() {
        env = ContractEnv()
        src = DescribedService("msrc")
        dst = DescribedService("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        src.lists["p"] = mutableListOf(Track("s", "Alpha", listOf("Band"), "Album", 200_000))
        dst.catalogue += Track("d", "Alpha", listOf("Band"), "Album", 200_000)
        src.descriptions["p"] = "Songs for March"
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun save(follow: Boolean = true, target: String? = "t", id: String = "j") {
        if (target != null) dst.lists.getOrPut(target) { mutableListOf() }
        env.store.upsertJob(SyncJob(id, id, PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", target, "t"), followDescription = follow))
    }
    private fun run(id: String = "j"): SyncReport = runBlocking { engine.run(env.store.job(id)!!) }.also { assertNull(it.error) }
    private fun there(id: String = "j") = dst.descriptions[env.store.job(id)!!.target.playlistId!!].orEmpty()
    private fun said(r: SyncReport) = r.notes.count { "description" in it.lowercase() || "note_description_yours" in it }

    @Test fun aPlaylistItMakesFollowsTheSource() {
        save(target = null); run()
        assertEquals("Songs for March$signature", there())
        run()
        assertEquals("nothing new, nothing written", 0, dst.writes.size)
        src.descriptions["p"] = "Songs for April"; run()
        assertEquals("Songs for April$signature", there())
        src.descriptions["p"] = "Songs for May"; run()
        assertEquals("Songs for May$signature", there())
        assertEquals(2, dst.writes.size)
    }

    @Test fun offItStaysAsItIsToday() {
        save(follow = false, target = null); run()
        src.descriptions["p"] = "Songs for April"; run()
        assertEquals("Songs for March$signature", there())
        assertTrue(env.store.data.descriptions.isEmpty())
    }

    @Test fun whatAPersonWroteStaysAndIsSaidOnce() {
        save(target = null); run()
        val list = env.store.job("j")!!.target.playlistId!!
        dst.descriptions[list] = "My own words"
        src.descriptions["p"] = "Songs for April"
        assertEquals(1, said(run()))
        src.descriptions["p"] = "Songs for May"
        assertEquals("said once", 0, said(run()))
        assertEquals("My own words", there().removeSuffix(signature))
        // Off, emptied, on: it starts anew.
        env.store.changeJob("j") { it.copy(followDescription = false) }
        assertTrue(env.store.data.descriptions.isEmpty())
        dst.descriptions[list] = ""
        env.store.changeJob("j") { it.copy(followDescription = true) }
        run()
        assertEquals("Songs for May", there())
    }

    @Test fun wordsAddedToOursAreAPersonsToo() {
        save(target = null); run()
        val list = env.store.job("j")!!.target.playlistId!!
        dst.descriptions[list] = "Songs for March, and some of mine$signature"
        src.descriptions["p"] = "Songs for April"; run()
        assertEquals("Songs for March, and some of mine$signature", there())
        // Emptied by hand is a choice as well.
        setUp(); save(target = null); run()
        val other = env.store.job("j")!!.target.playlistId!!
        dst.descriptions[other] = ""
        src.descriptions["p"] = "Songs for April"; run()
        assertEquals("", there())
    }

    @Test fun aPlaylistThatWasThereIsTakenOverOnlyEmptyOrWithTheSourcesWords() {
        save(); dst.descriptions["t"] = "Written years ago"
        assertEquals(1, said(run()))
        assertEquals("Written years ago$signature", there())
        setUp(); save(); run()
        assertEquals("Songs for March$signature", there())
        setUp(); save(); dst.descriptions["t"] = "Songs for March"; run()
        src.descriptions["p"] = "Songs for April"; run()
        assertEquals("Songs for April$signature", there())
    }

    @Test fun theSentenceTakenOffByHandDoesNotComeBack() {
        save(target = null); run()
        val list = env.store.job("j")!!.target.playlistId!!
        dst.descriptions[list] = "Songs for March"
        src.descriptions["p"] = "Songs for April"; run()
        assertEquals("Songs for April", there())
        // The source's own sentence is not carried over either.
        src.descriptions["p"] = "Songs for May$signature"; run()
        assertEquals("Songs for May", there())
    }

    @Test fun aSourceWithNothingToSayNeverEmptiesTheTarget() {
        save(target = null); run()
        src.descriptions["p"] = ""; run()
        assertEquals("Songs for March$signature", there())
    }

    @Test fun aRefusalWaitsAndNeverFailsTheSync() {
        save(target = null); run()
        src.descriptions["p"] = "Songs for April"
        dst.writeFailure = ProviderException("not now")
        assertEquals(0, said(run()))
        dst.writeFailure = null
        val reads = dst.reads.size
        run()
        assertEquals("not asked again the same day", reads, dst.reads.size)
        val state = env.store.data.descriptions.getValue("j")
        assertTrue(state.waitUntil > System.currentTimeMillis())
        env.store.update { it.copy(descriptions = mapOf("j" to state.copy(waitUntil = 1))) }
        run()
        assertEquals("Songs for April$signature", there())
    }

    /** As if a day had passed for the tries that wait. */
    private fun tomorrow() = env.store.update { d -> d.copy(descriptions = d.descriptions.mapValues { it.value.copy(waitUntil = 0) }) }

    @Test fun aWriteWhoseAnswerWasLostIsStillOurs() {
        for (moved in listOf(false, true)) {
            setUp(); save(target = null); run()
            src.descriptions["p"] = "Songs for April"; dst.lostAnswer = ProviderException("timeout"); run()
            assertEquals("Songs for April$signature", there())
            dst.lostAnswer = null; tomorrow()
            // The source may have changed again before the next try.
            if (moved) src.descriptions["p"] = "Songs for May"
            assertEquals(0, said(run()))
            src.descriptions["p"] = "Songs for June"
            assertEquals(0, said(run()))
            assertEquals("Songs for June$signature", there())
        }
    }

    @Test fun theSourcesTextWrittenByAnotherDeviceIsNotAPersons() {
        save(target = null); run()
        src.descriptions["p"] = "Songs for April"
        dst.descriptions[env.store.job("j")!!.target.playlistId!!] = "Songs for April$signature"
        assertEquals(0, said(run()))
        src.descriptions["p"] = "Songs for May"; run()
        assertEquals("Songs for May$signature", there())
    }

    @Test fun aServiceThatStillShowsTheTextBeforeTheLastIsNotAPerson() {
        save(target = null); run()
        val list = env.store.job("j")!!.target.playlistId!!
        src.descriptions["p"] = "Songs for April"; run()
        src.descriptions["p"] = "Songs for May"; run()
        dst.descriptions[list] = "Songs for April$signature"
        src.descriptions["p"] = "Songs for June"
        assertEquals(0, said(run()))
        assertEquals("Songs for June$signature", there())
        // Older than that, somebody put it back.
        dst.descriptions[list] = "Songs for March$signature"
        src.descriptions["p"] = "Songs for July"
        assertEquals(1, said(run()))
        assertEquals("Songs for March$signature", there())
    }

    @Test fun itWritesAsMuchAsTheServiceTakes() {
        for (limit in listOf(1000, 100)) {
            setUp(); dst = DescribedService("mdst", limit).also { it.catalogue += dst.catalogue }; Providers.testDoubles = listOf(src, dst)
            src.descriptions["p"] = "Songs for March. " + "x".repeat(600)
            save(target = null); run()
            src.descriptions["p"] = "Songs for April. " + "y".repeat(600)
            assertEquals("limit $limit", 0, said(run()))
            assertEquals(if (limit == 1000) "Songs for April. " + "y".repeat(600) + signature else ("Songs for April. " + "y".repeat(600)).take(100), there())
        }
    }

    /** One write that turns the choice off, changes a setting and leaves a sync paused: each of the store's rules has its say. */
    @Test fun theStoreForgetsWhatIsNoLongerFollowedWhateverElseChanges() {
        save(target = null); run()
        assertEquals(setOf("j"), env.store.data.descriptions.keys)
        env.store.update { d ->
            d.copy(jobs = d.jobs.map { it.copy(followDescription = false, enabled = false) }, settings = d.settings.copy(edition = "original"),
                undoPauses = listOf(AfterPutBack.Paused(setOf("j"), "t", 1)))
        }
        assertTrue(env.store.data.descriptions.isEmpty())
        assertEquals("original", env.store.data.settings.edition)
        assertEquals(1, env.store.data.undoPauses.size)
        env.store.changeJob("j") { it.copy(enabled = true) }
        assertTrue("on again, no longer paused", env.store.data.undoPauses.isEmpty())
    }

    @Test fun aDescriptionThatCannotBeReadIsNotWritten() {
        save(target = null); run()
        src.descriptions["p"] = "Songs for April"; dst.unreadable = true; run()
        assertEquals("Songs for March$signature", there())
        dst.unreadable = false; run()
        assertEquals("Songs for April$signature", there())
    }

    @Test fun ofTwoSyncsToOnePlaylistTheFirstLeads() {
        save(); run()
        src.lists["p2"] = mutableListOf(Track("s2", "Alpha", listOf("Band"), "Album", 200_000)); src.descriptions["p2"] = "Another list"
        env.store.upsertJob(SyncJob("k", "k", PlaylistRef("msrc", "p2", "p2"), PlaylistRef("mdst", "t", "t"), followDescription = true))
        repeat(2) { run("k"); run("j") }
        assertEquals("Songs for March$signature", there())
    }

    @Test fun inATwoWayPairTheFirstHalfLeads() {
        save(); src.catalogue += src.lists["p"]!!
        env.store.changeJob("j") { it.copy(linkedJobId = "b") }
        env.store.upsertJob(SyncJob("b", "j ↔", PlaylistRef("mdst", "t", "t"), PlaylistRef("msrc", "p", "p"), linkedJobId = "j", twin = true, followDescription = true))
        run("j"); run("b")
        dst.descriptions["t"] = "Changed there"
        run("b"); run("j")
        assertEquals("Songs for March", src.descriptions["p"]!!.removeSuffix(signature))
        assertFalse(DescriptionFollow.offered(env.store.job("b")!!))
    }

    @Test fun aBackupCarriesWhatWasWritten() {
        save(target = null); run()
        val text = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        assertTrue("\"descriptions\"" in text)
        save(follow = false)
        assertFalse("\"descriptions\"" in com.xlollx.songport.data.ConfigBackup.export(env, "test"))
    }

    /** Brought to a new device, the sync goes on; from a file older than the last text it wrote, or without any, it says so and leaves the text. */
    @Test fun afterARestoreItGoesOnOrStopsNeverOverAnotherText() {
        fun restored(text: String) {
            env = ContractEnv(); engine = SyncEngine(env)
            com.xlollx.songport.data.ConfigBackup.import(env, com.xlollx.songport.data.ConfigBackup.read(text))
        }
        save(target = null); run()
        val march = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        restored(march)
        src.descriptions["p"] = "Songs for April"
        assertEquals(0, said(run()))
        assertEquals("Songs for April$signature", there())
        restored(march)
        src.descriptions["p"] = "Songs for May"
        assertEquals("the file says March, the playlist April", 1, said(run()))
        assertEquals("Songs for April$signature", there())
        // As 2.5.0 would write the file: nothing of what was written.
        dst.descriptions[env.store.job("j")!!.target.playlistId!!] = "Songs for March$signature"
        restored(march.replace("\"descriptions\"", "\"unknownToIt\""))
        assertEquals(1, said(run()))
        assertEquals("Songs for March$signature", there())
    }
}
