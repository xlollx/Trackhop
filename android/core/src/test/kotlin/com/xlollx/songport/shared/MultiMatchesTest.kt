package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.MatchView.State
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "See matches" of a multi sync: every song of the group by name, on each playlist it is brought to. */
class MultiMatchesTest {
    private lateinit var env: ContractEnv
    private val s = MemoryService("ecs")
    private val t = MemoryService("ect")
    private val u = MemoryService("ecu")

    private fun song(p: String, n: Int) = Track("$p$n", "Tune number $n", listOf("The Lanterns"), "Album", 200_000)

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        s.catalogue += (1..4).map { song("s", it) }
        t.catalogue += (1..3).map { song("t", it) }
        u.catalogue += (1..4).map { song("u", it) }
        s.lists["mix"] = s.catalogue.toMutableList()
        t.lists["mix"] = ArrayList()
        u.lists["mix"] = mutableListOf(song("u", 1))
        Providers.testDoubles = listOf(s, t, u)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun group(vararg members: Pair<String, Boolean>) = Nway.create(env, "Mix", members.map { (p, main) -> PlaylistRef(p, "mix", "mix") to main })

    private fun runAll(g: SharedGroup) = runBlocking { Nway.run(env, SyncEngine(env), g) }.forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    private fun rows(g: SharedGroup, provider: String): Map<String, MatchView.Row> {
        val m = Nway.members(env, g).first { it.playlist.provider == provider }
        val songs = MultiMatches.songs(env, g)!!
        val known = MultiMatches.known(env, m)
        val d = env.store.data
        return MatchView.rows(d, m.down, SavedMatches.names(d) + MultiMatches.names(songs), songs.map { it.id }, there = known.there, out = known.out).associateBy { it.source.title }
    }

    @Test fun everySongOfTheGroupOnThePlaylistItGoesTo() {
        val g = group("ecs" to true, "ect" to false)
        runAll(g)
        val rows = rows(g, "ect")
        assertEquals((1..4).map { "Tune number $it" }.toSet(), rows.keys)
        assertEquals(State.NOT_FOUND, rows.getValue("Tune number 4").state)
        assertEquals(State.MATCHED, rows.getValue("Tune number 2").state)
        assertEquals("t2", rows.getValue("Tune number 2").target?.id)
    }

    @Test fun thePlaylistTheOthersCopyFromIsNotOneOfThem() {
        val g = group("ecs" to true, "ect" to false)
        assertEquals(listOf("ect"), MultiMatches.members(env, SharedGroups.group(env, g.id)!!).map { it.playlist.provider })
        val equal = group("ecs" to true, "ecu" to true)
        assertEquals(listOf("ecs", "ecu"), MultiMatches.members(env, SharedGroups.group(env, equal.id)!!).map { it.playlist.provider })
    }

    @Test fun aSongThePlaylistGaveItselfIsNotOneNeverSearched() {
        val g = group("ecs" to true, "ecu" to true)
        runAll(g)
        val rows = rows(g, "ecs")
        assertEquals(setOf(State.MATCHED), rows.values.map { it.state }.toSet())
        assertEquals("s3", rows.getValue("Tune number 3").target?.id)
        assertTrue("nothing remembered to change or forget", rows.values.filter { it.there }.all { it.entry.keys.isEmpty() })
    }

    @Test fun aSongAnEarlierChoiceKeepsOutIsSaidIgnored() {
        env.store.putIgnored("ecs", "s2", "ect")
        val g = group("ecs" to true, "ect" to false)
        runAll(g)
        assertEquals(State.IGNORED, rows(g, "ect").getValue("Tune number 2").state)
        assertEquals(State.MATCHED, rows(g, "ect").getValue("Tune number 1").state)
    }

    @Test fun onlyASyncThatBringsSongsOfAMultiSync() {
        val g = group("ecs" to true, "ect" to false)
        val m = Nway.members(env, g)
        assertEquals(g.id, MultiMatches.groupOf(env.store.data, m[1].down)?.id)
        assertNull(MultiMatches.groupOf(env.store.data, m[0].up!!))
    }
}
