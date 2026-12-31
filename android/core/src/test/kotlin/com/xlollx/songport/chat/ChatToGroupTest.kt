package com.xlollx.songport.chat

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.contract.ContractTest.Companion.ORIGINAL_HOST
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.FakeNtfy
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.shrinkRereadMs
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The whole way of a song written in a Telegram chat to everybody's service: the chat, Ana's playlist, the
 * group's encrypted channel, Ben's playlist on another service. Telegram, ntfy and both services are stand-ins.
 */
class ChatToGroupTest {
    private val token = "1".repeat(9) + ":" + "Fake" + "x".repeat(31)
    private val chatId = -100_777L
    private val telegram = FakeTelegram(token)
    private val api = MockWebServer()
    private val ntfy = FakeNtfy({ System.currentTimeMillis() })
    private val channel = MockWebServer().apply { dispatcher = ntfy; start() }
    private val ana = ContractEnv()
    private val ben = ContractEnv()
    private val here = MemoryService("here")
    private val there = MemoryService("there")
    private val pause = shrinkRereadMs
    private lateinit var a: SharedGroup
    private lateinit var b: SharedGroup
    private lateinit var chat: MusicChat

    private fun song(n: Int, p: String) = Track("$p$n", "Song Number $n", listOf("Band $n"), "Album", 200_000L + n * 5_000, isrc = "QZABC26" + "$n".padStart(5, '0'))
    private fun line(n: Int) = "Band $n - Song Number $n"

    @Before fun setUp() {
        shrinkRereadMs = 0
        ChatDiary.paceMs = 0
        SigCache.clear()
        api.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.getHeader(ORIGINAL_HOST) == "api.telegram.org") telegram.answer(request) else MockResponse().setResponseCode(404)
        }
        api.start()
        val base = api.url("/")
        // Only Telegram is stood in for this way: the ntfy server has an address of its own.
        Http.rewrite = { req ->
            if (req.url.host == channel.hostName) req
            else req.newBuilder().url(req.url.newBuilder().scheme("http").host(base.host).port(base.port).build()).header(ORIGINAL_HOST, req.url.host).build()
        }
        Http.pause = {}
        here.catalogue += (1..40).map { song(it, "h") }
        there.catalogue += (1..40).map { song(it, "t") }
        here.lists["mine"] = mutableListOf(song(1, "h"), song(2, "h"))
        there.lists["his"] = mutableListOf()
        Providers.testDoubles = listOf(here, there)
        a = SharedGroups.create(ana, "Road trip", channel.url("/").toString(), "ntfy", "Ana", "Here", PlaylistRef("here", "mine", "mine"), transport = Invite.NTFY)
        b = SharedGroups.join(ben, Invite.parse(SharedTransports.invite(ana, a).link())!!, "", "", "Ben", "There", PlaylistRef("there", "his", "his")).first
        val c = Notify.Channel(Notify.newId(), Notify.Kind.TELEGRAM, "Friends", true, emptySet(), mapOf("token" to token, "chat" to "$chatId"))
        Notify.put(ana, c)
        chat = MusicChats.save(ana, MusicChat(c.id))
        syncAna(); syncBen()
    }

    @After fun tearDown() {
        Http.rewrite = null
        Http.pause = { kotlinx.coroutines.delay(it) }
        Providers.testDoubles = emptyList()
        shrinkRereadMs = pause
        ChatDiary.paceMs = 1_100
        api.shutdown(); channel.shutdown()
    }

    private fun run(env: ContractEnv, id: String) = runBlocking {
        val job = env.store.job(id)!!
        SyncEngine(env).run(job).also { assertTrue("${job.name}: ${it.error}", it.ok); env.store.addReport(it); MusicChats.afterRun(env, job, it) }
    }
    private fun syncAna() { run(ana, a.twinId); run(ana, a.jobId) }
    private fun syncBen() { run(ben, b.jobId); run(ben, b.twinId) }

    /** What the server and the app do with a chat: read it, run what it asks for, then what follows from that. */
    private fun round() = runBlocking {
        MusicChats.poll(ana)
        MusicChats.takeRuns(ana) { false }.forEach { j -> val r = run(ana, j.id); ChatToGroup.onward(ana, j, r).forEach { run(ana, it.id) } }
        MusicChats.answer(ana)
    }
    private fun titles(s: MemoryService, list: String) = s.lists[list]!!.map { it.title.removePrefix("Song Number ").toInt() }.sorted()

    @Test fun aSongWrittenInTheChatReachesEverybodysService() {
        assertTrue(ChatToGroup.can(ana, a))
        val job = ChatToGroup.link(ana, chat.channel, a)
        assertEquals("asked twice, one sync", job.id, ChatToGroup.link(ana, chat.channel, a).id)
        assertEquals(listOf(chat.channel), ChatToGroup.chats(ana, a).map { it.channel })
        assertFalse("nothing is ever removed from the chat's side", job.mirrorRemovals)
        val m = telegram.says(chatId, line(7))
        round()
        assertEquals(listOf(1, 2, 7), titles(here, "mine"))
        assertEquals(listOf(m to "👍"), telegram.reactions)
        // In the group already, without waiting for Ana's usual sync: Ben's next one has it.
        syncBen()
        assertEquals(listOf(1, 2, 7), titles(there, "his"))
        assertEquals("Ana", SharedGroups.members(b, SharedGroups.load(ben, b.id)).first { m2 -> m2.id == SharedGroups.history(SharedGroups.load(ben, b.id)).first().by }.name)
    }

    @Test fun aSongTakenOutOfTheGroupDoesNotComeBackWithTheNextOne() {
        ChatToGroup.link(ana, chat.channel, a)
        telegram.says(chatId, line(7))
        round(); syncBen()
        // Ana takes it out of her playlist: it goes for everybody, though it is still written in the chat.
        here.lists["mine"]!!.removeAll { it.id == "h7" }
        syncAna(); syncBen()
        assertEquals(listOf(1, 2), titles(there, "his"))
        telegram.says(chatId, line(8))
        round(); syncAna(); syncBen()
        assertEquals(listOf(1, 2, 8), titles(here, "mine"))
        assertEquals(listOf(1, 2, 8), titles(there, "his"))
    }

    @Test fun theGroupsSyncBeforeTheChatsSongHasLeftDoesNotTakeItOut() {
        val job = ChatToGroup.link(ana, chat.channel, a)
        telegram.says(chatId, line(9))
        runBlocking { MusicChats.poll(ana) }
        run(ana, job.id)
        // The other half first: the song is new in Ana's playlist, not one the group removed.
        run(ana, a.jobId); run(ana, a.twinId); syncBen()
        assertEquals(listOf(1, 2, 9), titles(here, "mine"))
        assertEquals(listOf(1, 2, 9), titles(there, "his"))
    }

    @Test fun whoFollowsCannotFeedTheGroupFromAChat() {
        assertFalse(ChatToGroup.can(ben, b))
        val c = Notify.Channel(Notify.newId(), Notify.Kind.TELEGRAM, "Others", true, emptySet(), mapOf("token" to token, "chat" to "-5"))
        Notify.put(ben, c)
        MusicChats.save(ben, MusicChat(c.id))
        assertTrue(runCatching { ChatToGroup.link(ben, c.id, b) }.exceptionOrNull()?.message.orEmpty().startsWith("chat_group_only_curator"))
        SharedGroups.setCurator(ana, a, b.me, true)
        SharedGroups.refresh(ben, b)
        assertTrue(ChatToGroup.can(ben, b))
    }

    @Test fun onlyAChatsSyncGoesOnToTheGroupAtOnce() {
        val r = run(ana, a.twinId)
        assertTrue(ChatToGroup.onward(ana, ana.store.job(a.twinId)!!, r.copy(added = 3)).isEmpty())
        val job = ChatToGroup.link(ana, chat.channel, a)
        assertTrue("nothing added, nothing to pass on", ChatToGroup.onward(ana, job, r.copy(added = 0)).isEmpty())
        assertEquals(listOf(a.twinId), ChatToGroup.onward(ana, job, r.copy(added = 1)).map { it.id })
    }
}
