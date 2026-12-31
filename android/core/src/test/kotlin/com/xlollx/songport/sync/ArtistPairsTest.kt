package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ArtistPairs.Added
import com.xlollx.songport.sync.ArtistPairs.Entry
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "This artist is the same as that one", by hand: another name of the artist for the matching, and nothing more. */
class ArtistPairsTest {
    private fun t(title: String, artist: String, dur: Long = 200_000, id: String = "$title/$artist") = Track(id = id, title = title, artists = listOf(artist), durationMs = dur)
    private val said = Settings(artistPairs = listOf(Entry("Velvet Harbour", "Ostrakon")))

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun theTwoNamesAreOneAndTheRestIsComparedAsEver() {
        val a = t("Paper Boats", "Velvet Harbour"); val b = t("Paper Boats", "Ostrakon")
        val before = Matcher.score(a, b)
        assertTrue("two artists: $before", before < MatchPolicy().acceptThreshold)
        ArtistPairs.with(said) {
            assertTrue(Matcher.score(a, b) >= MatchPolicy().acceptThreshold)
            assertTrue("either way round", Matcher.score(b, a) >= MatchPolicy().acceptThreshold)
            // Another title, another length, another take: as with one name.
            for (other in listOf(t("Stone Bridges", "Ostrakon"), t("Paper Boats", "Ostrakon", 420_000), t("Paper Boats (Live)", "Ostrakon"), t("Paper Boats (Karaoke Version)", "Ostrakon")))
                assertTrue(other.title, Matcher.score(a, other) <= Matcher.score(a, other.copy(artists = a.artists)))
            // Nobody else gets nearer.
            for (who in listOf("Someone Else", "Velvet Underpass", "Ostrakon Tribute Band"))
                assertEquals(who, ArtistPairs.with(Settings()) { Matcher.score(a, t("Paper Boats", who)) }, Matcher.score(a, t("Paper Boats", who)), 0.0)
        }
        assertEquals("only inside", before, Matcher.score(a, b), 0.0)
    }

    @Test fun twoUsersOfAServerHaveTheirOwn() = runBlocking {
        val a = t("Paper Boats", "Velvet Harbour"); val b = t("Paper Boats", "Ostrakon")
        val one = async { ArtistPairs.during(said) { (1..50).map { kotlinx.coroutines.yield(); Matcher.score(a, b) }.toSet() } }
        val two = async { ArtistPairs.during(Settings(artistPairs = listOf(Entry("X", "Y")))) { (1..50).map { kotlinx.coroutines.yield(); Matcher.score(a, b) }.toSet() } }
        val yes = one.await().single(); val no = two.await().single()
        assertTrue("$yes $no", yes > no)
    }

    @Test fun addedListedAndTakenOff() {
        val store = ContractEnv().store
        assertEquals(Added.EMPTY, ArtistPairs.add(store, " ", "B"))
        assertEquals("the same name already", Added.ALIKE, ArtistPairs.add(store, "Beyoncé", "BEYONCE"))
        assertEquals(Added.DONE, ArtistPairs.add(store, " Velvet Harbour ", "Ostrakon"))
        assertEquals("either way round", Added.KNOWN, ArtistPairs.add(store, "ostrakon", "velvet harbour"))
        assertEquals(Added.DONE, ArtistPairs.add(store, "Ostrakon", "Third Name"))
        val list = store.data.settings.artistPairs
        assertEquals("three names of one artist", 3, ArtistPairs.names(list).getValue(ArtistAliases.key("Third Name")).size)
        assertEquals(list[1], ArtistPairs.find(list, "2")); assertEquals(list[0], ArtistPairs.find(list, "Ostrakon = Velvet Harbour"))
        assertTrue(ArtistPairs.remove(store, list[0])); assertFalse(ArtistPairs.remove(store, list[0]))
        assertEquals(listOf("Ostrakon = Third Name"), store.data.settings.artistPairs.map { it.toString() })
        store.updateSettings { s -> s.copy(artistPairs = (1..ArtistPairs.MAX).map { Entry("a$it", "b$it") }) }
        assertEquals(Added.FULL, ArtistPairs.add(store, "One more", "Another one"))
    }

    /** A service that only finds a song by the name it knows its artist by. */
    private class Shop(id: String) : MemoryService(id) {
        val asked = ArrayList<String>()
        override suspend fun search(ctx: com.xlollx.songport.platform.Env, track: Track): List<Track> {
            val by = track.artists.firstOrNull().orEmpty(); asked += by
            return catalogue.filter { c -> c.artists.first().equals(by, true) }
        }
    }

    @Test fun aSongNotFoundIsLookedForAgainByTheOtherNameOnTheNextRun() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("psrc"); val dst = Shop("pdst")
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = mutableListOf(t("Paper Boats", "Velvet Harbour", id = "s1")); dst.lists["q"] = ArrayList()
        dst.catalogue += t("Paper Boats", "Ostrakon", id = "d1")
        env.store.upsertJob(SyncJob(id = "j", name = "J", source = PlaylistRef("psrc", "p", "p"), target = PlaylistRef("pdst", "q", "q")))
        val first = SyncEngine(env).run(env.store.job("j")!!)
        assertTrue(first.error, first.ok)
        assertEquals(listOf("s1"), first.unmatchedTracks.map { it.id })
        assertFalse("Ostrakon" in dst.asked)
        assertEquals(Added.DONE, ArtistPairs.add(env.store, "Velvet Harbour", "Ostrakon"))
        val r = SyncEngine(env).run(env.store.job("j")!!)
        assertTrue(r.error, r.ok)
        assertEquals(listOf("d1"), dst.lists.getValue("q").map { it.id })
    }
}
