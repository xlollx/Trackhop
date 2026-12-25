package com.xlollx.songport.chat

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.shrinkRereadMs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The song diary: what is new in a playlist, written in the user's chat by their own bot (a stand-in here). */
class ChatDiaryTest {
    private val token = "1".repeat(9) + ":" + "Fake" + "x".repeat(31)
    private lateinit var mock: MockWebServer
    private lateinit var telegram: FakeTelegram
    private lateinit var env: ContractEnv
    private lateinit var svc: MemoryService
    private lateinit var chat: MusicChat
    private val pause = shrinkRereadMs
    private val hour = 3_600_000L
    private var clock = 1_800_000_000_000L

    @Before fun setUp() {
        shrinkRereadMs = 0
        ChatDiary.paceMs = 0
        telegram = FakeTelegram(token)
        mock = MockWebServer()
        mock.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = telegram.answer(request) }
        mock.start()
        val base = mock.url("/")
        Http.rewrite = { req -> req.newBuilder().url(req.url.newBuilder().scheme("http").host(base.host).port(base.port).build()).build() }
        env = ContractEnv()
        FileStore.install(env.store)
        svc = MemoryService("spotify")
        Providers.testDoubles = listOf(svc)
        svc.lists["p"] = (1..5).map { song(it) }.toMutableList()
        svc.names["p"] = "Road & trip"
        val c = Notify.Channel(Notify.newId(), Notify.Kind.TELEGRAM, "Archive", true, emptySet(), mapOf("token" to token, "chat" to "-100777"))
        Notify.put(env, c)
        chat = MusicChats.save(env, MusicChat(c.id, listen = false, diary = listOf(PlaylistRef("spotify", "p", "Road & trip"))))
    }

    @After fun tearDown() {
        Http.rewrite = null
        Providers.testDoubles = emptyList()
        shrinkRereadMs = pause
        ChatDiary.paceMs = 1_100
        mock.shutdown()
    }

    private fun song(n: Int, id: String = "s$n") = Track(id = id, title = "Song Number $n", artists = listOf("Band <$n>"), durationMs = 200_000)
    /** An hour later. */
    private fun look(): Int = runBlocking { clock += hour + 1; ChatDiary.run(env, clock) }

    @Test fun whatIsThereAtFirstIsNoNewsAndEachNewSongIsWrittenOnce() {
        assertEquals(0, look())
        assertTrue(telegram.sent.isEmpty())
        svc.lists["p"]!! += song(6)
        assertEquals(1, look())
        val text = telegram.texts().single()
        assertTrue(text, text.startsWith("🎵 <b>chat_diary_title(Road &amp; trip,1)</b>"))
        assertTrue(text, text.contains("""Band &lt;6&gt; – Song Number 6
<a href="https://open.spotify.com/track/s6">"""))
        assertEquals("a card with its cover, for one song", "false", telegram.sent.single()["link_preview_options"]!!.jsonObject["is_disabled"]!!.jsonPrimitive.content)
        assertEquals(0, look())
        // Gone and back, and the same song under a new id: no news.
        svc.lists["p"]!!.removeAt(5); look()
        svc.lists["p"]!! += song(6, "other6")
        assertEquals(0, look())
        svc.lists["p"]!! += listOf(song(7), song(8))
        assertEquals(2, look())
        assertEquals("one message a look", 2, telegram.sent.size)
        assertEquals("true", telegram.sent.last()["link_preview_options"]!!.jsonObject["is_disabled"]!!.jsonPrimitive.content)
    }

    @Test fun onceAnHourOrSoonAfterASyncTouchedIt() = runBlocking {
        look()
        svc.lists["p"]!! += song(6)
        assertEquals(0, ChatDiary.run(env, clock + 60_000))
        val job = SyncJob(id = "j", name = "J", source = PlaylistRef("x", "y", "y"), target = PlaylistRef("spotify", "p", "p"))
        MusicChats.afterRun(env, job, SyncReport("r", "j", "J", 0, 1))
        assertEquals(1, ChatDiary.run(env, clock + 60_000))
    }

    /** Telegram's limits: 4096 characters and a hundred links a message; what does not go today goes at the next look. */
    @Test fun manySongsGoInMessagesThatFitAndNoneIsLost() {
        look()
        svc.lists["p"]!! += (100..900).map { song(it) }
        var n = 0
        repeat(12) { n += look() }
        assertEquals(801, n)
        val texts = telegram.texts()
        assertTrue(texts.all { it.replace(Regex("<[^>]*>"), "").replace("&lt;", "<").replace("&gt;", ">").length <= 4096 && Regex("<a ").findAll(it).count() <= 100 })
        assertEquals("each once", (100..900).toList(), texts.flatMap { t -> Regex("""track/s(\d+)""").findAll(t).map { it.groupValues[1].toInt() }.toList() }.sorted())
        assertTrue("a few messages a look", texts.size > 4)
    }

    @Test fun whatTelegramDidNotTakeIsWrittenLater() {
        look()
        svc.lists["p"]!! += song(6)
        telegram.instead = { m, _ -> if (m == "sendMessage") telegram.refuse(429, "Too Many Requests: retry after 40", ""","parameters":{"retry_after":40}""") else null }
        assertEquals(0, look())
        telegram.instead = { _, _ -> null }
        assertEquals("soon, not in an hour", 1, runBlocking { ChatDiary.run(env, clock + 60_000) })
    }

    /** A listing in part would make news of the rest the next time. */
    @Test fun aListingInPartIsNotLookedAt() {
        look()
        svc.shortReads += listOf(2, 3)
        assertEquals(0, look())
        assertEquals(0, look())
        svc.failure = com.xlollx.songport.model.ProviderException("spotify is down")
        assertEquals(0, look())
        assertEquals("spotify is down", ChatDiary.error(env, chat, chat.diary.single()))
        svc.failure = null
        look()
        assertNull(ChatDiary.error(env, chat, chat.diary.single()))
        assertTrue(telegram.sent.isEmpty())
    }

    /** A song that came from this chat is there already: the bot does not say it again. */
    @Test fun aSongOfThisChatIsNotSaidBack() {
        MusicChats.save(env, chat.copy(listen = true))
        env.store.upsertJob(SyncJob(id = "j", name = "J", source = PlaylistRef(ChatProvider.SERVICE, chat.channel, "Chat"), target = PlaylistRef("spotify", "p", "p")))
        look()
        svc.catalogue += Track(id = "s6", title = "Song Number 6", artists = listOf("Band 6"), durationMs = 200_000)
        telegram.says(-100777, "Band 6 - Song Number 6")
        runBlocking {
            MusicChats.poll(env)
            MusicChats.takeRuns(env) { false }.forEach { j -> com.xlollx.songport.sync.SyncEngine(env).run(j).also { MusicChats.afterRun(env, j, it) } }
            MusicChats.answer(env)
        }
        assertEquals("s6", svc.lists["p"]!!.last().id)
        svc.lists["p"]!! += song(7)
        assertEquals(1, look())
        assertTrue(telegram.texts().single().contains("Song Number 7"))
        // What the bot wrote does not come back as songs of the chat.
        assertEquals(1, MusicChats.songs(env, chat.channel).size)
    }

    @Test fun theOtherServicesTheUserHasAreLinkedWithoutAskingThem() {
        val links = ChatDiary.links(env, svc, song(1))
        assertEquals("https://open.spotify.com/track/s1", links.first().second)
        assertEquals(links.size, links.map { it.first }.distinct().size)
    }

    @Test fun aPlaylistTakenOffTheDiaryIsForgotten() {
        look()
        assertEquals(1, java.io.File(env.dataDir, "chats").list().orEmpty().count { it.startsWith("diary-") })
        MusicChats.save(env, chat.copy(diary = emptyList()))
        assertEquals(0, java.io.File(env.dataDir, "chats").list().orEmpty().count { it.startsWith("diary-") })
        assertFalse(MusicChats.active(env))
        assertTrue(runCatching { MusicChats.save(env, chat.copy(diary = listOf(PlaylistRef(ChatProvider.SERVICE, chat.channel, "x")))) }.isFailure)
    }
}
