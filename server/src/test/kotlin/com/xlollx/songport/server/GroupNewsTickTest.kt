package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The minute loop looks for new songs of a shared playlist once an hour, and runs only the sync that brings them in. */
class GroupNewsTickTest {
    @get:Rule val tmp = TemporaryFolder()
    /** An ntfy server as far as a group needs: messages kept, and read back since a time. */
    private val ntfy = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            private val kept = ArrayList<Pair<Long, String>>()
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(kept) {
                val t = System.currentTimeMillis() / 1000
                if (request.method == "POST") { kept += t to request.body.readUtf8(); return MockResponse().setBody("""{"time":$t}""") }
                val from = request.requestUrl?.queryParameter("since")?.toLongOrNull() ?: 0
                MockResponse().setBody(kept.filter { it.first >= from }.withIndex().joinToString("") { (i, m) -> """{"id":"m$i","time":${m.first},"event":"message","message":${JsonPrimitive(m.second)}}""" + "\n" })
            }
        }
        start()
    }
    private lateinit var here: ServerEnv
    private lateinit var runner: Runner
    private val began = LinkedBlockingQueue<String>()

    @Before fun start() { Log.reset(); here = env("here"); runner = Runner(here) }
    @After fun stop() { runner.stop(); ntfy.shutdown() }

    private fun env(name: String) = ServerEnv(tmp.newFolder(name), Strings(emptyMap()), "https://songport.example.org")
    private fun song(n: Int) = Track("t$n", "Song $n", listOf("Band"), "Album", 200_000, isrc = "QZABC2600$n")
    private fun tick(at: Long) = runBlocking { runner.tick(at, begin = { j: SyncJob -> began += j.id }) }

    @Test fun aSongAnotherMemberAddedStartsTheSyncThatBringsItIn() {
        val friend = env("friend")
        val g = SharedGroups.create(friend, "Road trip", ntfy.url("/").toString(), "ntfy", "Ana", "TIDAL", PlaylistRef("local", "a", "a"), transport = Invite.NTFY)
        SharedGroups.add(friend, g, listOf(song(1), song(2)))
        val mine = SharedGroups.join(here, Invite.parse(SharedTransports.invite(friend, g).link())!!, "", "", "Ben", "Files", PlaylistRef("local", "b", "b")).first
        Thread.sleep(5)
        val now = System.currentTimeMillis()
        here.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(lastRunEpoch = now) }) }
        tick(now)
        assertNull("nothing new, nothing due", began.poll(1, TimeUnit.SECONDS))
        Thread.sleep(5)
        SharedGroups.add(friend, g, listOf(song(3)))
        tick(now + 60_000)
        assertNull("looked at a minute ago", began.poll(1, TimeUnit.SECONDS))
        tick(now + 3_600_000)
        assertEquals("within the hour, not at the sixth", mine.jobId, began.poll(10, TimeUnit.SECONDS))
        assertNull("the other half keeps its own time", began.poll(500, TimeUnit.MILLISECONDS))
    }
}
