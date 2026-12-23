package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Two servers of one kind (jellyfin and jellyfin@2, two Plex) each keep their own matches, ignored
 * tracks and review choices; the accounts of a streaming service still share them. And the step
 * from the keys they shared until 2.4.5: the first server keeps all, a further one is never handed
 * an id saved for the other, what was ignored stays ignored on both, and the only server in use,
 * when it is a further one, keeps everything.
 */
class ServerKeysTest {
    private fun t(id: String, title: String, artist: String = "Band") = Track(id = id, title = title, artists = listOf(artist), album = "Album", durationMs = 200_000)
    private class Second(service: String) : MemoryService(service) { override val slot: String = "2" }
    private fun job(id: String, target: String, list: String = "q") = SyncJob(id, id, PlaylistRef("msrc", "p", "P"), PlaylistRef(target, list, "Q"))
    private fun key(id: String, target: String) = FileStore.cacheKey("msrc", id, target)

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun aServerOfOnesOwnHasItsFamilyAndAStreamingAccountSharesIts() {
        assertEquals("plex", FileStore.family("plex"))
        assertEquals("plex@2", FileStore.family("plex@2"))
        assertEquals("jellyfin@3#album", FileStore.family("jellyfin@3#album"))
        assertEquals("spotify:x>plex@2", FileStore.cacheKey("spotify_bridge@2", "x", "plex@2"))
        assertEquals("plex@2:7>youtube", FileStore.cacheKey("plex@2", "7", "ytm@3"))
        assertEquals("spotify:x>deezer", FileStore.cacheKey("spotify@2", "x", "deezer_bridge@3"))
        assertEquals("spotify:x>plex", FileStore.sharedKey("spotify@2", "x", "plex@2"))
        assertEquals("plex#album", FileStore.service("plex@2#album"))
        assertFalse(FileStore.presentKey("plex", "9", "4711") == FileStore.presentKey("plex@2", "9", "4711"))
    }

    /** T3 of the 04/12 review: one source synced to two servers, each numbering its songs its own way. */
    @Test fun eachServerGetsItsOwnMatchAndLosingOnesIdsLeavesTheOtherAlone() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc"); val home = MemoryService("jellyfin"); val friend = Second("jellyfin")
        Providers.testDoubles = listOf(src, home, friend)
        src.lists["p"] = mutableListOf(t("a", "One"), t("b", "Two"))
        home.catalogue += listOf(t("h1", "One"), t("h2", "Two")); home.lists["q"] = mutableListOf()
        friend.catalogue += listOf(t("f1", "One"), t("f2", "Two")); friend.lists["q"] = mutableListOf()
        val engine = SyncEngine(env)
        val first = job("j1", "jellyfin").also { env.store.upsertJob(it) }
        val second = job("j2", "jellyfin@2").also { env.store.upsertJob(it) }
        engine.run(first)
        engine.run(second)
        assertEquals(listOf("h1", "h2"), home.lists["q"]!!.map { it.id })
        assertEquals("never the first server's ids", listOf("f1", "f2"), friend.lists["q"]!!.map { it.id })
        assertEquals("h1", env.store.cachedMatch("msrc", "a", "jellyfin"))
        assertEquals("f1", env.store.cachedMatch("msrc", "a", "jellyfin@2"))
        // Ignored on one, chosen by hand on one: the other knows nothing of it.
        env.store.putIgnored("msrc", "z", "jellyfin@2")
        assertFalse(env.store.isIgnored("msrc", "z", "jellyfin"))
        env.store.recordDecisions(mapOf(key("a", "jellyfin") to ReviewDecision(DecisionKind.KEEP, "h1", 1L)))
        assertFalse(env.store.hasDecision("msrc", "a", "jellyfin@2"))
        assertEquals(emptyList<String>(), env.store.sourcesMatchedTo("msrc", "jellyfin@2", "h1"))
        // The friend's library is imported anew: only the matches to it go, the choice made for home stays.
        assertEquals(2, env.store.forgetMatchesTo("jellyfin@2", null))
        assertEquals("h1", env.store.cachedMatch("msrc", "a", "jellyfin"))
        assertTrue(env.store.hasDecision("msrc", "a", "jellyfin"))
        assertNull(env.store.cachedMatch("msrc", "a", "jellyfin@2"))
    }

    /** Plex numbers its songs: 4711 is a song on both servers, and not the same one. */
    @Test fun theSameNumberOnTwoPlexServersIsNeverTakenForTheSameSong() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc"); val home = MemoryService("plex"); val friend = Second("plex")
        Providers.testDoubles = listOf(src, home, friend)
        src.lists["p"] = mutableListOf(t("a", "One"))
        home.catalogue += listOf(t("4711", "One"), t("4712", "Two")); home.lists["q"] = mutableListOf()
        friend.catalogue += listOf(t("4711", "Something else"), t("9001", "One")); friend.lists["q"] = mutableListOf()
        val engine = SyncEngine(env)
        engine.run(job("j1", "plex").also { env.store.upsertJob(it) })
        engine.run(job("j2", "plex@2").also { env.store.upsertJob(it) })
        assertEquals(listOf("4711"), home.lists["q"]!!.map { it.id })
        assertEquals(listOf("9001"), friend.lists["q"]!!.map { it.id })
    }

    private fun old(connectors: List<String>, extra: Map<String, List<String>>, jobs: List<SyncJob> = emptyList()) = StoreData(
        jobs = jobs,
        settings = Settings(connectors = connectors, extraAccounts = extra, connectorsInit = true),
        matchCache = mapOf("spotify:x>plex" to "4711", "spotify:y>plex#album" to "55", "plex:4711>spotify" to "sp1", "spotify:x>deezer" to "d1"),
        autoMatches = mapOf("spotify:x>plex" to "3|4711"),
        matchUsed = mapOf("spotify:x>plex" to 20_000),
        missCache = mapOf("spotify:m>plex" to 5L),
        ignoredTracks = setOf("spotify:i>plex", "spotify:k>plex#album", "plex:12>spotify", "spotify:i>deezer"),
        reviewDecisions = mapOf(
            "spotify:i>plex" to ReviewDecision(DecisionKind.IGNORE, null, 7L),
            "spotify:x>plex" to ReviewDecision(DecisionKind.MATCH, "4711", 8L, Named("One", "Band"), Named("One", "Band")),
        ),
    )

    @Test fun withTwoServersTheFirstKeepsEveryKeyAndTheSecondOnlyWhatWasIgnored() {
        val before = old(listOf("spotify", "plex", "plex@2"), mapOf("plex" to listOf("2")))
        val d = ServerKeys.normalized(before)
        assertEquals(ServerKeys.REVISION, d.serverKeys)
        // Nothing of the first server moved or went.
        assertEquals(before.matchCache, d.matchCache)
        assertEquals(before.autoMatches, d.autoMatches)
        assertEquals(before.missCache, d.missCache)
        assertTrue(d.ignoredTracks.containsAll(before.ignoredTracks))
        assertTrue(d.reviewDecisions.entries.containsAll(before.reviewDecisions.entries))
        // The second: no id of the first, and what was ignored still ignored (a library target too).
        assertTrue(d.matchCache.keys.none { "plex@2" in it })
        assertEquals(setOf("spotify:i>plex@2", "spotify:k>plex@2#album"), d.ignoredTracks - before.ignoredTracks)
        assertEquals(mapOf("spotify:i>plex@2" to ReviewDecision(DecisionKind.IGNORE, null, 7L)), d.reviewDecisions - before.reviewDecisions.keys)
        // Once: an ignore taken back on the second server later does not come back at the next start.
        val later = d.copy(ignoredTracks = d.ignoredTracks - "spotify:i>plex@2")
        assertTrue(ServerKeys.normalized(later) === later)
    }

    @Test fun theOnlyServerInUseKeepsEverythingWhenItIsAFurtherOne() {
        // The first Plex was removed; no sync names it.
        val before = old(listOf("spotify", "plex@2"), mapOf("plex" to listOf("2")), listOf(SyncJob("j", "j", PlaylistRef("spotify", "p"), PlaylistRef("plex@2", "q"))))
        val d = ServerKeys.normalized(before)
        assertEquals(mapOf("spotify:x>deezer" to "d1", "spotify:x>plex@2" to "4711", "spotify:y>plex@2#album" to "55", "plex@2:4711>spotify" to "sp1"), d.matchCache)
        assertEquals(mapOf("spotify:x>plex@2" to "3|4711"), d.autoMatches)
        assertEquals(mapOf("spotify:x>plex@2" to 20_000), d.matchUsed)
        assertEquals(mapOf("spotify:m>plex@2" to 5L), d.missCache)
        assertEquals(setOf("spotify:i>plex@2", "spotify:k>plex@2#album", "plex@2:12>spotify", "spotify:i>deezer"), d.ignoredTracks)
        assertEquals(setOf("spotify:i>plex@2", "spotify:x>plex@2"), d.reviewDecisions.keys)
        // A sync that still names the first server: it is in use, nothing moves.
        val both = before.copy(jobs = before.jobs + SyncJob("k", "k", PlaylistRef("spotify", "p"), PlaylistRef("plex", "q")))
        assertEquals(before.matchCache, ServerKeys.normalized(both).matchCache)
    }

    @Test fun aStateWithOneServerOrNoneIsLeftAsItIs() {
        val before = old(listOf("spotify", "plex", "spotify@2"), mapOf("spotify" to listOf("2")))
        val d = ServerKeys.normalized(before)
        assertEquals(before.copy(serverKeys = ServerKeys.REVISION), d)
    }

    /** store.json as 2.4.5 wrote it (no mark), read at a start. */
    @Test fun anOlderStateIsBroughtOverWhenItIsRead() {
        val dir = Files.createTempDirectory("serverkeys").toFile()
        File(dir, "store.json").writeText(
            """{"settings":{"connectors":["spotify","jellyfin","jellyfin@2"],"extraAccounts":{"jellyfin":["2"]},"connectorsInit":true},
               "matchCache":{"spotify:x>jellyfin":"h1"},"ignoredTracks":["spotify:i>jellyfin"]}""",
        )
        val store = FileStore(dir)
        assertEquals(ServerKeys.REVISION, store.data.serverKeys)
        assertEquals("h1", store.cachedMatch("spotify", "x", "jellyfin"))
        assertNull(store.cachedMatch("spotify", "x", "jellyfin@2"))
        assertTrue(store.isIgnored("spotify", "i", "jellyfin"))
        assertTrue(store.isIgnored("spotify", "i", "jellyfin@2"))
        // A state started by this version has nothing to bring over, and says so.
        assertEquals(ServerKeys.REVISION, FileStore(Files.createTempDirectory("serverkeys").toFile()).data.serverKeys)
    }

    /** A configuration file (or an encrypted backup's) written by 2.4.5, brought into this version. */
    @Test fun anOlderConfigurationFileIsBroughtOverByWhatItNames() {
        val env = ContractEnv()
        val file = ConfigBackup.Snapshot(
            settings = Settings(connectors = listOf("spotify", "jellyfin", "jellyfin@2"), extraAccounts = mapOf("jellyfin" to listOf("2")), connectorsInit = true),
            matchCache = mapOf("spotify:x>jellyfin" to "h1"), ignoredTracks = setOf("spotify:i>jellyfin"),
        )
        ConfigBackup.import(env, ConfigBackup.read(kotlinx.serialization.json.Json.encodeToString(ConfigBackup.Snapshot.serializer(), file).replace(Regex(",?\"serverKeys\":\\d+"), "")))
        assertEquals("h1", env.store.cachedMatch("spotify", "x", "jellyfin"))
        assertNull(env.store.cachedMatch("spotify", "x", "jellyfin@2"))
        assertTrue(env.store.isIgnored("spotify", "i", "jellyfin@2"))
        // A file of this version says its keys are per server already: nothing is copied.
        val other = ContractEnv()
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(env, "test")))
        other.store.update { it.copy(ignoredTracks = it.ignoredTracks - "spotify:i>jellyfin@2") }
        ConfigBackup.import(other, ConfigBackup.read(ConfigBackup.export(other, "test")))
        assertFalse(other.store.isIgnored("spotify", "i", "jellyfin@2"))
        assertTrue(other.store.isIgnored("spotify", "i", "jellyfin"))
    }

    /**
     * A song chosen by hand for the second server, saved by 2.4.5 under the key both shared. The
     * search alone finds another song ("One (Live)"): without the choice it would be added, and a
     * Mirror would take the chosen one off. The choice is found again by the names kept with it.
     */
    @Test fun aChoiceMadeForTheSecondServerIsFoundAgainByItsNames() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc"); val home = MemoryService("plex"); val friend = Second("plex")
        Providers.testDoubles = listOf(src, home, friend)
        val a = t("a", "One (Live)")
        val chosen = t("9001", "Uno dal vivo")
        src.lists["p"] = mutableListOf(a)
        friend.catalogue += listOf(t("9000", "One (Live)"), chosen)
        friend.lists["q"] = mutableListOf(chosen)
        val shared = FileStore.sharedKey("msrc", "a", "plex@2")
        env.store.update { d ->
            d.copy(matchCache = mapOf(shared to "9001"), reviewDecisions = mapOf(shared to ReviewDecision(DecisionKind.MATCH, "9001", 5L, Named.of(a), Named.of(chosen))))
        }
        val j = job("j2", "plex@2").copy(mirrorRemovals = true).also { env.store.upsertJob(it) }
        val r = SyncEngine(env).run(j)
        assertEquals(r.notes.toString(), 0, r.added + r.removed)
        assertEquals(listOf("9001"), friend.lists["q"]!!.map { it.id })
        assertEquals("9001", env.store.cachedMatch("msrc", "a", "plex@2"))
        assertEquals(DecisionKind.MATCH, env.store.data.reviewDecisions.getValue(key("a", "plex@2")).kind)
        assertTrue(r.reviewTracks.isEmpty())
    }

    /** The same number on this server is another song: the first server's choice is not taken. */
    @Test fun aChoiceMadeForTheFirstServerIsNotTakenForASongWithItsNumber() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc"); val home = MemoryService("plex"); val friend = Second("plex")
        Providers.testDoubles = listOf(src, home, friend)
        val a = t("a", "One")
        src.lists["p"] = mutableListOf(a)
        friend.catalogue += listOf(t("4711", "Something else"), t("9001", "One"))
        friend.lists["q"] = mutableListOf(t("4711", "Something else"))
        val shared = FileStore.sharedKey("msrc", "a", "plex@2")
        env.store.update { d ->
            d.copy(matchCache = mapOf(shared to "4711"), reviewDecisions = mapOf(shared to ReviewDecision(DecisionKind.MATCH, "4711", 5L, Named.of(a), Named("One (Home recording)", "Band"))))
        }
        val r = SyncEngine(env).run(job("j2", "plex@2").also { env.store.upsertJob(it) })
        assertEquals(1, r.added)
        assertEquals(listOf("4711", "9001"), friend.lists["q"]!!.map { it.id })
        assertEquals("9001", env.store.cachedMatch("msrc", "a", "plex@2"))
    }
}
