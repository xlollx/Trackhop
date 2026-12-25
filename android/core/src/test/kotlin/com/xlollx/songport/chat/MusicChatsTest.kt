package com.xlollx.songport.chat

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.contract.ContractTest.Companion.ORIGINAL_HOST
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.shrinkRereadMs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Music in the user's own Telegram chat, against a stand-in for the Bot API: nothing here reaches the real one. */
class MusicChatsTest {
    /** Made up, and put together at run time so that no scanner takes it for a real one. */
    private val token = "1".repeat(9) + ":" + "Fake" + "x".repeat(31)
    private val group = -100_777L
    private lateinit var mock: MockWebServer
    private lateinit var telegram: FakeTelegram
    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private lateinit var dst: Shop
    /** What the other services' public pages answer, by a piece of the address. */
    private val web = HashMap<String, String>()
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    private val pause = shrinkRereadMs

    private open class Shop(id: String) : MemoryService(id) {
        var searches = 0
        override suspend fun search(ctx: Env, track: Track): List<Track> { searches++; return super.search(ctx, track) }
    }

    @Before fun setUp() {
        shrinkRereadMs = 0
        ChatDiary.paceMs = 0
        telegram = FakeTelegram(token)
        mock = MockWebServer()
        mock.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader(ORIGINAL_HOST) == "api.telegram.org") return telegram.answer(request)
                val url = request.getHeader(ORIGINAL_HOST) + request.path
                asked += url
                return web.entries.firstOrNull { it.key in url }?.let { MockResponse().setBody(it.value) } ?: MockResponse().setResponseCode(404)
            }
        }
        mock.start()
        val base = mock.url("/")
        Http.rewrite = { req -> req.newBuilder().url(req.url.newBuilder().scheme("http").host(base.host).port(base.port).build()).header(ORIGINAL_HOST, req.url.host).build() }
        Http.pause = {}
        env = ContractEnv()
        FileStore.install(env.store)
        engine = SyncEngine(env)
        dst = Shop("dst")
        Providers.testDoubles = listOf(dst)
        (1..60).forEach { dst.catalogue += song(it) }
        dst.lists["t"] = mutableListOf()
    }

    @After fun tearDown() {
        Http.rewrite = null
        Http.pause = { kotlinx.coroutines.delay(it) }
        Providers.testDoubles = emptyList()
        shrinkRereadMs = pause
        ChatDiary.paceMs = 1_100
        mock.shutdown()
    }

    private fun song(n: Int, id: String = "d$n") = Track(id = id, title = "Song Number $n", artists = listOf("Band $n"), durationMs = 200_000L + n * 5_000)
    private fun line(n: Int) = "Band $n - Song Number $n"

    /** The user's group with the bot, used for music. */
    private fun chat(id: Long = group, name: String = "Secret group", topic: String = "", change: (MusicChat) -> MusicChat = { it }): MusicChat {
        val c = Notify.Channel(Notify.newId(), Notify.Kind.TELEGRAM, name, true, emptySet(), mapOf("token" to token, "chat" to "$id") + if (topic.isEmpty()) emptyMap() else mapOf("topic" to topic))
        Notify.put(env, c)
        return MusicChats.save(env, change(MusicChat(c.id)))
    }

    private fun job(chat: MusicChat, id: String = "j", target: String = "t", service: String = "dst") =
        SyncJob(id = id, name = "Sync $id", source = PlaylistRef(ChatProvider.SERVICE, chat.channel, "Chat"), target = PlaylistRef(service, target, target)).also { env.store.upsertJob(it) }

    /** What the server and the app do: ask the bot, run what is to run, answer. The reports of the runs. */
    private fun round(): List<SyncReport> = runBlocking {
        MusicChats.poll(env)
        val reports = MusicChats.takeRuns(env) { false }.map { j -> engine.run(j).also { env.store.addReport(it); MusicChats.afterRun(env, j, it) } }
        MusicChats.answer(env)
        reports
    }

    private fun target(id: String = "t") = dst.lists[id]!!.map { it.id }
    private fun titles(chat: MusicChat) = MusicChats.songs(env, chat.channel).map { it.track.title }

    // ------------------------------------------------------------------ chat -> playlist

    @Test fun aSongWrittenInTheChatGoesToThePlaylistAndGetsAReaction() {
        val c = chat()
        job(c)
        val m = telegram.says(group, line(3))
        assertEquals(1, round().single().added)
        assertEquals(listOf("d3"), target())
        assertEquals(listOf(m to "👍"), telegram.reactions)
        assertTrue("nothing is said when it went well", telegram.sent.isEmpty())
        // Said again: it is there already, and nothing runs.
        val again = telegram.says(group, line(3))
        assertTrue(round().isEmpty())
        assertEquals(again to "👍", telegram.reactions.last())
        assertEquals(listOf("d3"), target())
        assertTrue("read messages are not kept at Telegram's", runBlocking { MusicChats.poll(env); telegram.updates.isEmpty() })
    }

    @Test fun talkIsNotMusicAndGetsNoAnswer() {
        val c = chat()
        job(c)
        listOf("Hi, how are you?", "I'll be there at 8 - maybe later", "https://example.com/a", "ok", "👍").forEach { telegram.says(group, it) }
        assertTrue(round().isEmpty())
        assertTrue(titles(c).isEmpty())
        assertTrue(telegram.sent.isEmpty() && telegram.reactions.isEmpty())
    }

    /** Alone there with the bot, a line in small letters is for it: taken when the catalogue knows the song, else the bot says so. */
    @Test fun aloneWithTheBotSmallLettersAreASongToo() {
        val c = chat()
        job(c)
        runBlocking { MusicChats.look(env, MusicChats.channel(env, c)!!) }
        web["api.deezer.com"] = """{"data":[{"id":4,"title":"Song Number 4","duration":220,"artist":{"id":1,"name":"Band 4"},"album":{"id":1,"title":"Album"}}],"release_date":"1990-01-01"}"""
        telegram.says(group, "band 4 - song number 4")
        assertEquals(1, round().single().added)
        assertEquals(listOf("d4"), target())
        assertTrue(telegram.sent.isEmpty())
        web.clear()
        telegram.says(group, "band 5 - song number 5")
        assertTrue(round().isEmpty())
        assertTrue(telegram.texts().single(), telegram.texts().single().startsWith("chat_say_unsure("))
    }

    /** A channel hands back what the bot posted there, and nothing says that it was the bot: with the notices on, no post is taken for a song. */
    @Test fun theBotsOwnNoticesInAChannelAreNoSongs() {
        val c = chat()
        job(c)
        telegram.says(group, line(8), kind = "channel_post")
        assertEquals(1, round().single().added)
        MusicChats.channel(env, c)!!.let { Notify.put(env, it.copy(events = setOf(Notify.Event.CHANGES))) }
        telegram.says(group, line(9), kind = "channel_post")
        assertTrue(round().isEmpty())
        telegram.says(group, line(10))
        assertEquals("a group's messages say who wrote", 1, round().single().added)
    }

    /** The tags of the file, never the file. A forwarded message is a message like the others. */
    @Test fun anAudioFileIsTakenByItsTagsAndNeverDownloaded() {
        val c = chat()
        job(c)
        telegram.says(group) { putJsonObject("audio") { put("file_id", "F1"); put("performer", "Band 4"); put("title", "Song Number 4"); put("duration", 220) } }
        telegram.says(group) { putJsonObject("document") { put("file_id", "F2"); put("mime_type", "audio/flac"); put("file_name", "Band 5 - Song Number 5.flac") } }
        telegram.says(group, line(6)) { putJsonObject("forward_origin") { put("type", "user"); putJsonObject("sender_user") { put("first_name", "Otherperson") } } }
        val bare = telegram.says(group) { putJsonObject("audio") { put("file_id", "F3"); put("duration", 10) } }
        telegram.says(group) { putJsonObject("document") { put("file_id", "F4"); put("mime_type", "application/pdf"); put("file_name", "Band 7 - Song Number 7.pdf") } }
        assertEquals(3, round().single().added)
        assertEquals(listOf("d4", "d5", "d6"), target())
        assertEquals(220_000L, MusicChats.songs(env, c.channel).first().track.durationMs)
        assertFalse("getFile" in telegram.calls)
        assertEquals("one line, for the file with no name", listOf("chat_say_no_name"), telegram.texts())
        assertEquals("$bare", telegram.sent.single()["reply_parameters"]!!.jsonObject["message_id"]!!.jsonPrimitive.content)
        assertFalse(java.io.File(env.dataDir, "chats").walk().filter { it.isFile }.any { "person" in it.readText() || "Secret" in it.readText() })
    }

    /** A link of the target's own service is that very song: no search. The words over a link count as the link. */
    @Test fun aLinkIsTheVerySong() {
        val spotify = Shop("spotify")
        Providers.testDoubles = listOf(dst, spotify)
        spotify.lists["s"] = mutableListOf()
        web["track%2F4uLU6hMCjMI75M1A2tKUQC"] = """{"title":"Song Number 8","iframe_url":"x","author_name":"Band 8"}"""
        web["open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"] = """<html><head><meta property="og:title" content="Song Number 8"><meta property="og:description" content="Band 8 · Album · Song · 2001"></head></html>"""
        val c = chat()
        job(c); job(c, "k", "s", "spotify")
        val m = telegram.says(group, "listen to this") {
            putJsonArray("entities") { addJsonObject { put("type", "text_link"); put("offset", 10); put("length", 4); put("url", "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc") } }
        }
        assertEquals(2, round().size)
        assertEquals("Song Number 8", titles(c).single())
        assertEquals(listOf("4uLU6hMCjMI75M1A2tKUQC"), spotify.lists["s"]!!.map { it.id })
        assertEquals(0, spotify.searches)
        assertEquals(listOf("d8"), target())
        assertEquals("one reaction for both", listOf(m to "👍"), telegram.reactions)
    }

    @Test fun whatIsNotFoundIsSaidInOneLine() {
        val c = chat()
        job(c)
        val m = telegram.says(group, "Band 99 - Song Number 99")
        round()
        assertEquals(listOf("chat_say_missing(dst,Band 99 – Song Number 99)"), telegram.texts())
        assertEquals("$m", telegram.sent.single()["reply_parameters"]!!.jsonObject["message_id"]!!.jsonPrimitive.content)
        assertTrue(telegram.reactions.isEmpty())
        round()
        assertEquals("said once", 1, telegram.sent.size)
        // Many at once: one line for all of them.
        (80..90).forEach { telegram.says(group, "Band $it - Song Number $it") }
        telegram.says(group, line(1))
        round()
        assertEquals(2, telegram.sent.size)
        assertTrue(telegram.texts().last(), telegram.texts().last().contains("nf_and_more(6)"))
        assertEquals(1, telegram.reactions.size)
    }

    /** A playlist's link is no song, and two words around a dash may be anything. */
    @Test fun whenItIsNotSureItSaysSo() {
        val c = chat()
        telegram.says(group, "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        telegram.says(group, "tomorrow evening at - the usual place")
        round()
        assertEquals("chat_say_no_song_link", telegram.texts().first())
        assertTrue(titles(c).isEmpty())
        assertTrue(telegram.reactions.isEmpty())
    }

    @Test fun withNoSyncYetTheSongIsKept() {
        val c = chat()
        val m = telegram.says(group, line(2))
        assertTrue(round().isEmpty())
        assertEquals(listOf(m to "👍"), telegram.reactions)
        job(c)
        assertEquals(1, round().single().added)
        assertEquals(listOf("d2"), target())
        assertEquals(1, telegram.reactions.size)
    }

    @Test fun aCorrectedMessageCorrectsTheList() {
        val c = chat()
        val m = telegram.says(group, line(98).replace("98", "99"))
        round()
        telegram.says(group, line(9), kind = "edited_message", id = m)
        round()
        assertEquals(listOf("Song Number 9"), titles(c))
        // Written and corrected before it was read.
        val n = telegram.says(group, "Band 77 - Song Number 77")
        telegram.says(group, line(10), kind = "edited_message", id = n)
        round()
        assertEquals(listOf("Song Number 9", "Song Number 10"), titles(c))
    }

    /** The process may stop between reading and writing: Telegram is told a message was read only once it is written down. */
    @Test fun aRunCutShortReadsTheMessagesAgain() {
        val c = chat()
        telegram.says(group, line(1))
        runBlocking { MusicChats.poll(env) }
        // Told only by the next question.
        assertEquals(1, telegram.updates.size)
        // The next offset lost (an older copy of the data put back): the same message comes again, and is one song.
        env.keyValues("chat_bots").let { kv -> telegram.updates.size.let { kv.clear() } }
        runBlocking { MusicChats.poll(env) }
        assertEquals(listOf("Song Number 1"), titles(c))
    }

    @Test fun topicsAreChatsOfTheirOwn() {
        val rock = chat(topic = "12", name = "Rock")
        val all = chat(name = "All")
        telegram.says(group, line(1)) { put("is_topic_message", true); put("message_thread_id", 12) }
        telegram.says(group, line(2)) { put("is_topic_message", true); put("message_thread_id", 13) }
        telegram.says(group, line(3))
        round()
        assertEquals(listOf("Song Number 1"), titles(rock))
        assertEquals(listOf("Song Number 2", "Song Number 3"), titles(all))
        assertEquals("one bot is asked once", 1, telegram.calls.count { it == "getUpdates" })
    }

    // ------------------------------------------------------------------ whose chat, and what stays private

    @Test fun anUnknownChatGetsNoAnswerAndIsOnlyOfferedWhenLookedFor() {
        val c = chat()
        telegram.says(-5, line(1), title = "Strangers"); telegram.says(99, "/sync Everything"); telegram.says(99, "/help")
        round()
        assertTrue(titles(c).isEmpty())
        assertTrue(telegram.sent.isEmpty() && telegram.reactions.isEmpty())
        // Read, they are gone from Telegram; "Find my chat" still lists them.
        runBlocking { MusicChats.poll(env) }
        assertTrue(telegram.updates.isEmpty())
        val found = runBlocking { MusicChats.find(env, token) }.getOrThrow()
        assertEquals(setOf("99", "-5"), found.map { it.id }.toSet())
        assertEquals("Strangers", found.first { it.id == "-5" }.name)
        assertFalse(env.logs.joinToString().contains("Strangers"))
    }

    @Test fun tokenChatAndNamesStayOutOfReportsLogsAndBackups() {
        chat()
        telegram.instead = { m, _ -> if (m == "getUpdates") telegram.refuse(400, "bad request for bot$token in Secret group") else null }
        round()
        telegram.instead = { _, _ -> null }
        telegram.says(-5, "hello", title = "Strangers")
        round()
        val logs = env.logs.joinToString("\n")
        for (s in listOf(token, "$group", "Secret group", "Strangers")) assertFalse(s, logs.contains(s))
        val clean = PrivateData.of(env).clean("bot$token wrote to $group (Secret group), -5 (Strangers), @my_songs_bot")
        for (s in listOf(token, "$group", "Secret group", "Strangers", "my_songs_bot")) assertFalse("$s in $clean", clean.contains(s))
        assertFalse(java.io.File(env.dataDir, "chats").walk().filter { it.isFile }.any { token in it.readText() || "$group" in it.readText() })
    }

    // ------------------------------------------------------------------ commands

    @Test fun onlyTheCommandsOfTheListAndOnlyWhereTheyAreOn() {
        val c = chat { it.copy(commands = true) }
        env.store.upsertJob(SyncJob(id = "a", name = "Road trip", source = PlaylistRef("dst", "t", "t"), target = PlaylistRef("dst", "u", "u")))
        env.store.upsertJob(SyncJob(id = "b", name = "Road works", source = PlaylistRef("dst", "t", "t"), target = PlaylistRef("dst", "v", "v")))
        dst.lists["u"] = mutableListOf(); dst.lists["v"] = mutableListOf()
        dst.lists["t"] = mutableListOf(song(1))
        listOf("/delete Road trip", "/stop", "/sync@another_bot Road trip", "/token").forEach { telegram.says(group, it) }
        assertTrue(round().isEmpty())
        assertTrue("not of the list, not for this bot: silence", telegram.sent.isEmpty() && telegram.reactions.isEmpty())

        val m = telegram.says(group, "/sync@my_songs_bot road TRIP")
        assertEquals(1, round().single().added)
        assertEquals(listOf(m to "👀"), telegram.reactions)
        assertEquals("<b>Road trip</b> · +1 −0", telegram.texts().single())
        assertTrue("asked once, run once", round().isEmpty())

        telegram.says(group, "/sync road"); telegram.says(group, "/sync"); telegram.says(group, "/sync nothing"); telegram.says(group, "/last"); telegram.says(group, "/help")
        assertTrue(round().isEmpty())
        val said = telegram.texts().drop(1)
        assertEquals("chat_say_several(road)\n• Road trip\n• Road works", said[0])
        assertTrue(said[1].startsWith("chat_say_which") && said[2].startsWith("chat_say_none_called(nothing)"))
        assertTrue(said[3], said[3].startsWith("<b>Road trip</b> · +1 −0 · "))
        assertTrue(said[4], said[4].contains("/sync &lt;chat_help_name&gt;") && said[4].contains("/last"))

        MusicChats.save(env, c.copy(commands = false))
        telegram.says(group, "/sync Road trip"); telegram.says(group, "/last"); telegram.says(group, "/help")
        assertTrue(round().isEmpty())
        assertEquals(listOf("chat_say_commands_off", "chat_say_commands_off"), telegram.texts().takeLast(3).take(2))
        assertFalse(telegram.texts().last().contains("/sync"))
    }

    /** A name is only text in what the bot writes. */
    @Test fun namesAreNeverMarkup() {
        chat { it.copy(commands = true) }
        env.store.upsertJob(SyncJob(id = "a", name = "<b>R&B</b>", source = PlaylistRef("dst", "t", "t"), target = PlaylistRef("dst", "u", "u")))
        telegram.says(group, "/sync")
        round()
        assertTrue(telegram.texts().single().endsWith("• &lt;b&gt;R&amp;B&lt;/b&gt;"))
    }

    // ------------------------------------------------------------------ what can be wrong with a bot

    private fun problem(c: MusicChat) = MusicChats.state(env, c).problem

    @Test fun aSecondReaderIsSaidAndLeftAlone() {
        val c = chat()
        telegram.instead = { m, _ -> if (m == "getUpdates") telegram.refuse(409, "Conflict: terminated by other getUpdates request; make sure that only one bot instance is running") else null }
        round()
        assertEquals(MusicChats.Problem.OTHER_READER, problem(c))
        val asked = telegram.calls.size
        round()
        assertEquals("not fought over", asked, telegram.calls.size)
        assertTrue(env.logs.none { it.contains(token) })
        telegram.instead = { m, _ -> if (m == "getUpdates") telegram.refuse(409, "Conflict: can't use getUpdates method while webhook is active; use deleteWebhook to delete the webhook first") else null }
        runBlocking { MusicChats.poll(env, force = true) }
        assertEquals(MusicChats.Problem.WEBHOOK, problem(c))
        telegram.instead = { _, _ -> null }
        round()
        assertNull(problem(c))
    }

    @Test fun aRunGoesOnWithWhatItHasAndSaysWhatIsWrong() {
        val c = chat()
        job(c)
        telegram.says(group, line(1))
        runBlocking { MusicChats.poll(env) }
        telegram.instead = { _, _ -> telegram.refuse(401, "Unauthorized") }
        val r = runBlocking { engine.run(env.store.job("j")!!) }
        assertEquals(1 to null, r.added to r.error)
        assertTrue(r.notes.toString(), "chat_problem_token" in r.notes)
        assertEquals(MusicChats.Problem.TOKEN, problem(c))
    }

    @Test fun privacyModeIsFoundOutAndGoesOnceAMessageComes() {
        val c = chat()
        val channel = MusicChats.channel(env, c)!!
        telegram.readsAll = false
        assertEquals(MusicChats.Problem.PRIVACY, runBlocking { MusicChats.look(env, channel) }.problem)
        assertEquals(MusicChats.Problem.PRIVACY, problem(c))
        telegram.status = "administrator"
        runBlocking { MusicChats.look(env, channel) }.let { assertNull(it.problem); assertEquals(2, it.members); assertTrue(it.group) }
        telegram.status = "member"
        runBlocking { MusicChats.look(env, channel) }
        telegram.says(group, "/help")
        round()
        assertEquals("a command comes through privacy mode too", MusicChats.Problem.PRIVACY, problem(c))
        assertTrue(telegram.texts().single().contains("chat_problem_privacy"))
        telegram.says(group, line(1))
        round()
        assertNull(problem(c))
        telegram.instead = { m, _ -> if (m == "getChat") telegram.refuse(400, "Bad Request: chat not found") else null }
        assertEquals(MusicChats.Problem.CHAT, runBlocking { MusicChats.look(env, channel) }.problem)
    }

    @Test fun anAnswerWaitsWhenTelegramAsksToSlowDown() {
        chat()
        val m = telegram.says(group, line(1))
        telegram.instead = { k, _ -> if (k == "setMessageReaction") telegram.refuse(429, "Too Many Requests: retry after 30", ""","parameters":{"retry_after":30}""") else null }
        round()
        assertTrue(telegram.reactions.isEmpty())
        telegram.instead = { _, _ -> null }
        round()
        assertEquals(listOf(m to "👍"), telegram.reactions)
        // Reactions not allowed in this group: not tried for ever.
        telegram.says(group, line(2))
        telegram.instead = { k, _ -> if (k == "setMessageReaction") telegram.refuse(400, "Bad Request: REACTION_INVALID") else null }
        round()
        val calls = telegram.calls.count { it == "setMessageReaction" }
        round()
        assertEquals(calls, telegram.calls.count { it == "setMessageReaction" })
    }

    @Test fun aGroupThatBecameASupergroupIsFollowed() {
        val c = chat(id = -42)
        telegram.says(-42) { put("migrate_to_chat_id", group) }
        round()
        assertEquals("$group", MusicChats.channel(env, c)!!.value("chat"))
        telegram.says(group, line(1))
        round()
        assertEquals(listOf("Song Number 1"), titles(c))
    }

    // ------------------------------------------------------------------ settings

    @Test fun aChatASyncReadsIsNotRemovedAndTheFileCarriesNoToken() {
        val c = chat()
        job(c)
        assertTrue(runCatching { MusicChats.remove(env, c.channel) }.exceptionOrNull()?.message.orEmpty().startsWith("rules_error_used(Sync j"))
        val file = ConfigBackup.export(env, "1")
        assertFalse(file.contains(token))
        val other = ContractEnv()
        ConfigBackup.import(other, ConfigBackup.read(file))
        assertEquals(listOf(c.channel), MusicChats.all(other).map { it.channel })
        assertFalse("off until its token is given", MusicChats.active(other))
        env.store.deleteJob("j")
        assertTrue(MusicChats.remove(env, c.channel))
        assertNull("made for this only", Notify.channel(env, c.channel))
        assertTrue(java.io.File(env.dataDir, "chats").list().orEmpty().isEmpty())
    }
}
