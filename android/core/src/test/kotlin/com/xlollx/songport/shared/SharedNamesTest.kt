package com.xlollx.songport.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedNamesTest {
    private fun group(id: String, name: String) = SharedGroup(id = id, name = name, creator = "c", me = "m", folder = "f", jobId = "j-$id", twinId = "t-$id")
    private val metal = group("1", "Metal & More")
    private val road = group("2", "Road trip")

    @Test fun oneGroupNamesItself() {
        assertEquals("Metal & More", SharedNames.of(listOf(metal), "isrc:X", fallback = "Several"))
        assertEquals("Metal & More", SharedNames.of(listOf(metal), fallback = "Several"))
    }

    @Test fun severalGroupsAreToldByWhichHoldsTheTrack() {
        val holds = { g: SharedGroup, k: String -> g.id == "2" && k == "isrc:X" }
        assertEquals("Road trip", SharedNames.of(listOf(metal, road), "isrc:X", holds, "Several"))
        assertEquals("Several", SharedNames.of(listOf(metal, road), "isrc:Y", holds, "Several"))
        assertEquals("Several", SharedNames.of(listOf(metal, road), null, holds, "Several"))
    }

    @Test fun noGroupAtAllNeverShowsTheInternalId() {
        assertEquals("Several", SharedNames.of(emptyList(), "k", fallback = "Several"))
    }

    @Test fun aSyncOfThePairFindsItsGroup() {
        assertEquals("Road trip", SharedNames.ofJob(listOf(metal, road), "t-2", "Several"))
        assertEquals("Metal & More", SharedNames.ofJob(listOf(metal, road), "j-1", "Several"))
        assertEquals("Several", SharedNames.ofJob(listOf(metal, road), "other", "Several"))
    }

    /** A multi-sync's rows are named at once from the copy on this device: no network, no refresh. */
    @Test fun theGroupsSongsAreReadFromThisDevicesCopyAndNameTheRows() {
        val env = com.xlollx.songport.contract.ContractEnv()
        val state = GroupState(events = listOf(
            SharedEvent(by = "c", seq = 1, at = 10, op = SharedEvent.ADD, key = "isrc:AA1", title = "Paper Comet", artists = listOf("Iron Finch")),
            SharedEvent(by = "c", seq = 2, at = 11, op = SharedEvent.ADD, key = "isrc:BB2", title = "Gone Song", artists = listOf("Nobody")),
            SharedEvent(by = "c", seq = 3, at = 12, op = SharedEvent.REMOVE, key = "isrc:BB2"),
        ))
        java.io.File(env.dataDir, "shared").mkdirs()
        java.io.File(java.io.File(env.dataDir, "shared"), "1.json").writeText(kotlinx.serialization.json.Json.encodeToString(GroupState.serializer(), state))
        env.store.update { it.copy(groups = listOf(metal)) }
        val tracks = SharedGroups.localTracks(env, metal)
        assertEquals(listOf("isrc:AA1"), tracks.map { it.id })
        assertEquals("Paper Comet", tracks.single().title)
        val name = SharedNames.resolver(env, "Several")
        assertEquals("Metal & More", name("shared", "isrc:AA1"))
        assertEquals("Metal & More", name("shared#x", null))
        assertEquals(null, name("spotify", "isrc:AA1"))
    }
}
