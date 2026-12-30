package com.xlollx.songport.diy

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.RETRY_TICK_MS
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.shrinkRereadMs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The log as it is written, before any export: it says "do-it-yourself service 1", never which one that is. */
class LogNamesTest {
    @Test fun noLineNamesTheService() = runBlocking {
        val env = ContractEnv(); val site = FakeSite(); val time = FakeTime(); val dst = MemoryService("mdst")
        val reread = shrinkRereadMs; val tick = RETRY_TICK_MS
        try {
            shrinkRereadMs = 0; RETRY_TICK_MS = 0
            FileStore.install(env.store)
            val services = DiyServices(File(env.dataDir, "diy"), site, env.keyValues("diy_state"), { env.log("diy", it) }, { time.now }, time.pause, FakeSite.DNS)
            DiySwitch.force = true
            Providers.diyServices = { services }
            Providers.testDoubles = listOf(dst)
            services.add(FakeSite.recipe)
            dst.catalogue += ('a'..'z').map { Track("d$it", "Song $it", listOf("Band"), durationMs = 200_000) }
            dst.lists["t"] = ArrayList()
            val job = SyncJob(id = "j", name = "Jazz", source = PlaylistRef("custom.1", "p1", "Jazz"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = true).also { env.store.upsertJob(it) }
            site.playlist("p1", "Jazz", "a", "b", "c")
            SyncEngine(env).run(job)
            site.playlists.clear(); site.playlist("p1", "Jazz", "a")
            SyncEngine(env).run(job)
            services.signOut(1)
            SyncEngine(env).run(job)
            services.remove(1)
            env.log("engine", "Musica Blu, https://api.musicablu.example/v2/users/u-4711: gone")
            assertTrue(env.logs.any { "do-it-yourself service 1" in it })
            assertEquals(emptyList<String>(), env.logs.filter { Regex("Musica.?Blu|custom\\.1|musicablu|u-4711", RegexOption.IGNORE_CASE).containsMatchIn(it) })
        } finally {
            shrinkRereadMs = reread; RETRY_TICK_MS = tick
            DiySwitch.force = null; Providers.diyServices = null; Providers.testDoubles = emptyList(); env.dataDir.deleteRecursively()
        }
    }
}
