package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A playlist file exported from a service and brought back to it: the very same songs, whatever the search would say. */
class ExactIdsTest {
    private val env = ContractEnv()
    private val dst = MemoryService("mdst")
    /** Two recordings with one name: the search gives the first, the file says the second. */
    private val twins = listOf(Track("d1", "Song", listOf("Band"), durationMs = 200_000), Track("d2", "Song", listOf("Band"), durationMs = 200_000))

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun back(file: String): List<String> = runBlocking {
        Providers.testDoubles = listOf(LocalFilesProvider, dst)
        dst.catalogue += twins
        dst.lists["t"] = mutableListOf()
        val id = LocalFilesProvider.importTracks(env, "Mine", CsvCodec.parse(file))
        val job = SyncJob("j", "j", PlaylistRef(LocalFilesProvider.serviceId, id, id), PlaylistRef("mdst", "t", "t")).also { env.store.upsertJob(it) }
        assertNull(SyncEngine(env).run(job).error)
        dst.lists["t"]!!.map { it.id }
    }

    @Test fun `the file's own id is the song`() = assertEquals(listOf("d2"), back(CsvCodec.encode(listOf(twins[1]), from = "mdst")))

    @Test fun `an id of another service is searched as before`() = assertEquals(listOf("d1"), back(CsvCodec.encode(listOf(twins[1]), from = "other")))
}
