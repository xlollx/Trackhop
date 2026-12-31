package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Multi syncs saved by the released 2.4.6 (src/test/resources/invisible/multi-2.4.6.json: its store, its
 * groups' lists with their throw-away keys, its `.trackhop` file and what its services held, all
 * written by its own code): this version finds them at work and leaves them at work, as they were.
 *
 *  - Equal: rla and rlb equal, rlk equal too although it never removes (it still has song 3), rlx an exact copy, rly keeps its song 20;
 *  - Copies: rlb an exact copy of rla's, rly keeps its song 21; - Theirs: from a playlist of someone else's; - Liked: from the Liked songs.
 */
class NwayReleasedTest {
    private class S(id: String, private val removes: Boolean = true) : MemoryService(id) {
        val followed = HashSet<String>()
        var writes = 0
        override val canRemoveTracks get() = removes
        override val requiresAuth = true
        override val supportsLikedTarget = true
        override val likesComeWhole = true
        override val supportsLikedSongs = true
        override suspend fun playlists(ctx: Env) = super.playlists(ctx).filter { !MusicProvider.isLibrary(it.id) }.map { it.copy(ownedByMe = it.id !in followed) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++; super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++; super.removeTracks(ctx, playlistId, tracks) }
    }

    private lateinit var services: Map<String, S>
    private lateinit var saved: JsonObject

    @Before fun setUp() { Features.build = true }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    /** Its files as of [daysAgo] more days ago: updated on the day, and by someone who had not opened the app for two months. */
    private fun files(daysAgo: Int) {
        SigCache.clear()
        val text = File("src/test/resources/invisible/multi-2.4.6.json").readText()
        saved = json.parseToJsonElement(if (daysAgo == 0) text else Regex("(?<=[:, \\[\"])1[78]\\d{11}(?=[,}\\] \"\\\\])").replace(text) { (it.value.toLong() - daysAgo * 86_400_000L).toString() }).jsonObject
        services = listOf(S("rla"), S("rlb"), S("rlk", removes = false), S("rlx"), S("rly")).associateBy { it.serviceId }
        for (s in services.values) {
            s.catalogue += (1..30).map { Track("${s.id.last()}$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = "QZABC27" + "$it".padStart(5, '0')) }
            for ((id, songs) in saved.getValue("lists").jsonObject.getValue(s.id).jsonObject) s.lists[id] = songs.jsonObject.keys.map { k -> s.catalogue.first { it.id == k } }.toMutableList()
        }
        s("rla").followed += "theirs"
        Providers.testDoubles = services.values.toList()
    }

    private fun s(id: String) = services.getValue(id)
    private fun songs(id: String, list: String) = s(id).lists.getValue(list).map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun everything() = services.values.associate { it.id to it.lists.mapValues { (list, _) -> songs(it.id, list) } }

    /** The device it was on, updated: its store, its lists, its keys. */
    private fun updated(): ContractEnv = ContractEnv().apply {
        store.update { json.decodeFromString(StoreData.serializer(), saved.getValue("store").toString()) }
        File(dataDir, "shared").mkdirs()
        for ((name, v) in saved.getValue("hubs").jsonObject) File(dataDir, "shared/$name").writeText(v.toString())
        for ((name, v) in saved.getValue("keys").jsonObject) tokens.set(name, json.decodeFromJsonElement(Tokens.serializer(), v))
    }

    private fun group(env: Env, name: String) = env.store.data.groups.single { it.name == name }
    private fun runAll(env: ContractEnv) = SyncEngine(env).let { engine -> runBlocking { env.store.data.groups.flatMap { Nway.run(env, engine, it) } } }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
    /** The syncs as the user set them, without what each run notes. */
    private fun set(d: StoreData) = d.jobs.map { it.copy(lastRunEpoch = 0, lastReportId = null, sourceVersion = null, targetVersion = null, versionsKey = 0, fullRunEpoch = 0, sourceCover = null) }

    private fun each(block: () -> Unit) { for (days in listOf(0, 60)) { files(days); block() } }

    @Test fun nothingChangesByItself() = each {
        val env = updated()
        val before = env.store.data
        assertEquals(listOf("Equal", "Copies", "Theirs", "Liked"), before.groups.map { it.name })
        assertTrue(before.groups.none { it.copyOnly })
        val held = everything()
        val links = before.pairStates.mapValues { it.value.links }
        repeat(3) {
            val reports = runAll(env)
            assertEquals(0, reports.sumOf { it.added + it.removed + it.heldBack })
            assertTrue("no one starts anew: " + reports.flatMap { it.notes }, reports.flatMap { it.notes }.none { "started" in it || "multi" in it })
        }
        assertEquals(held, everything()); assertEquals(0, services.values.sumOf { it.writes })
        assertEquals(before.groups, env.store.data.groups)
        assertEquals(set(before), set(env.store.data))
        assertEquals(links, env.store.data.pairStates.mapValues { it.value.links })
        assertTrue(env.store.data.pairStates.values.all { it.held.isEmpty() })
    }

    @Test fun theyGoOnAsTheyDid() = each {
        val env = updated()
        // Song 5 leaves, 10 comes on one of the equal ones, 25 on the one that never removes.
        s("rla").lists["equal"]!!.removeAll { it.id == "a5" }
        s("rlb").lists["equal"]!! += s("rlb").catalogue[9]
        s("rlk").lists["equal"]!! += s("rlk").catalogue[24]
        // The source of a group with no two-way target gets what is only in the group's list, as it did.
        SharedGroups.add(env, group(env, "Copies"), listOf(s("rlb").catalogue[25]))
        repeat(2) { runAll(env) }
        val now = listOf(1, 2, 4, 6, 7, 8, 9, 10, 25)
        for (id in listOf("rla", "rlb", "rlx")) assertEquals(id, now, songs(id, "equal"))
        assertEquals((now + 20).sorted(), songs("rly", "equal"))
        assertEquals((now + 3 + 5).sorted(), songs("rlk", "equal"))
        assertEquals(listOf(12, 13, 14, 15, 26), songs("rla", "from"))
        assertEquals(listOf(12, 13, 14, 15, 21, 26), songs("rly", "copy"))
        assertEquals(listOf(16, 17, 18), songs("rla", "theirs"))
        assertTrue(env.store.data.groups.none { it.copyOnly })
    }

    @Test fun eachIsSavedAgainWhateverTheRuleSaysNow() = each {
        val env = updated()
        for (g in env.store.data.groups) {
            fun was() = NwayEdit.draftOf(group(env, g.name), Nway.members(env, g))
            val start = env.store.data
            assertSame("${g.name}: untouched, the very same", start, NwayEdit.applied(start, g.id, was()))
            val c = NwayEdit.Item("rlx", "new", "new")
            s("rlx").lists["new"] = ArrayList()
            runBlocking {
                val first = was()
                for (next in listOf(first.copy(name = "${g.name} 2"), first.copy(targets = first.targets + c), first.copy(targets = first.targets.map { it.copy(mode = if (it.mode == NwayEdit.Mode.EXACT) NwayEdit.Mode.KEEP else it.mode) }))) {
                    val ready = NwayEdit.checked(env, next, first)
                    val d = NwayEdit.applied(env.store.data, g.id, ready)
                    assertEquals("still written to: ${g.name}", false, d.groups.single { it.id == g.id }.copyOnly)
                    assertTrue(d.pairStates.keys.containsAll(start.pairStates.filterKeys { k -> Nway.jobsOf(start, g.id).any { it.linkedJobId != null && it.id in k } }.keys))
                }
            }
        }
        // Its page can say which one would not be equal today; nothing else happens to it.
        val g = group(env, "Equal")
        assertEquals(listOf("rlk" to Why.CANNOT_REMOVE), NwayEdit.misfits(env, NwayEdit.draftOf(g, Nway.members(env, g))).map { it.item.provider to it.why })
    }

    @Test fun itsFileIsBroughtInElsewhereAndSong3StaysAway() = each {
        val env = ContractEnv()
        val s = ConfigBackup.import(env, ConfigBackup.read((saved.getValue("backup") as JsonPrimitive).content), replacesOther = true)
        assertEquals(4, env.store.data.groups.size); assertTrue(s.syncs > 0)
        val held = everything()
        repeat(3) { runAll(env); assertEquals(held, everything()) }
        assertFalse(3 in songs("rla", "equal"))
    }

    /** What this version writes: the fields it added say nothing for a group of before, and are all that 2.4.6 does not know (it reads past them). */
    @Test fun whatIsSavedNowIsWhat246SavedAndAFewFieldsMore() {
        files(0)
        val env = updated()
        runAll(env)
        fun keys(e: kotlinx.serialization.json.JsonElement) = (e as kotlinx.serialization.json.JsonArray).flatMap { it.jsonObject.keys }.toSet()
        val now = json.encodeToJsonElement(StoreData.serializer(), env.store.data).jsonObject
        val then = saved.getValue("store").jsonObject
        assertEquals(setOf("copyOnly", "cloudFile", "follow"), keys(now.getValue("groups")) - keys(then.getValue("groups")))
        assertEquals(setOf("held", "unseen", "hidden", "lost"), now.getValue("pairStates").jsonObject.values.flatMap { it.jsonObject.keys }.toSet() - then.getValue("pairStates").jsonObject.values.flatMap { it.jsonObject.keys }.toSet())
        // "timedFrom": since when a new sync's time of day counts; these have all run.
        // "ownFiles": the option of 2.6.0, off for every sync of before.
        assertEquals(setOf("unconfirmedExact", "timedFrom", "ownFiles"), keys(now.getValue("jobs")) - keys(then.getValue("jobs")))
        assertTrue("asked long ago", env.store.data.jobs.none { it.unconfirmedExact })
        assertTrue("never turned on by an update", env.store.data.jobs.none { com.xlollx.songport.sync.OwnFiles.on(env.store, it) })
        assertTrue("run before", env.store.data.jobs.none { it.timedFrom != 0L && it.lastRunEpoch > 0 })
        assertEquals(setOf("listingGaps", "dailyResume", "ownFiles", "ownFilesTold", "targetSongs", "twoSongs", "undoPauses"), now.keys - then.keys)
    }
}
