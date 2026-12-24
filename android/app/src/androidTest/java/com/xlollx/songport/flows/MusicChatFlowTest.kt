package com.xlollx.songport.flows

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.net.Http
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.ChatProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Tools › Telegram chat: the user's own bot set up in two steps, a song written in the chat that reaches a
 * playlist, a playlist whose new songs are written there. The Telegram here is on this phone and answers
 * for one bot of the test's. Each screen is kept as a picture (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class MusicChatFlowTest : FlowTest() {
    // What the bot brings comes from another thread.
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val bot = "1".repeat(9) + ":" + "Fake" + "x".repeat(31)
    private val group = -100777L
    private val updates = ArrayList<Pair<Long, String>>()
    private val said = CopyOnWriteArrayList<Pair<String, String>>()
    private var last = 100L
    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))

    @Before fun standIn() {
        thread(isDaemon = true, name = "fake-telegram") { while (!socket.isClosed) runCatching { socket.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { runCatching { s.use(::serve) } } } }
        Notify.telegramApi = "http://127.0.0.1:${socket.localPort}"
        // The network is closed in these tests, but for the stand-in on this phone.
        Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw IOException("UI test: network is closed ($host)") } }
        clear()
    }

    @After fun putBack() { clear(); Notify.telegramApi = "https://api.telegram.org"; socket.close() }

    private fun clear() {
        store.data.jobs.filter { it.source.provider == ChatProvider.SERVICE }.forEach { store.deleteJob(it.id) }
        MusicChats.all(env).forEach { runCatching { MusicChats.remove(env, it.channel) } }
        Notify.channels(env).filter { it.kind == Notify.Kind.TELEGRAM }.forEach { Notify.remove(env, it.id) }
    }

    private fun says(text: String) = synchronized(updates) {
        last++
        updates += last to """{"update_id":$last,"message":{"message_id":$last,"date":${System.currentTimeMillis() / 1000},"from":{"id":7,"first_name":"Me"},"chat":{"id":$group,"type":"supergroup","title":"My songs"},"text":"$text"}}"""
    }

    private fun serve(s: Socket) {
        val input = s.getInputStream().buffered()
        fun line(): String = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val target = line().split(' ').getOrElse(1) { "" }
        var length = 0
        while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", ignoreCase = true)) length = h.substringAfter(':').trim().toInt() }
        val body = ByteArray(length).also { b -> var at = 0; while (at < length) { val n = input.read(b, at, length - at); if (n < 0) break; at += n } }.toString(Charsets.UTF_8)
        val method = target.substringBefore('?').substringAfterLast('/')
        val result = if (bot !in target) null else when (method) {
            "getMe" -> """{"id":555,"username":"my_songs_bot","can_read_all_group_messages":true}"""
            "getUpdates" -> synchronized(updates) {
                val from = Regex(""""offset":(\d+)""").find(body)?.groupValues?.get(1)?.toLong() ?: 0
                if (from > 0) updates.removeAll { it.first < from }
                updates.joinToString(",", "[", "]") { it.second }
            }
            "getChat" -> """{"id":$group,"type":"supergroup"}"""
            "getChatMemberCount" -> "2"
            "getChatMember" -> """{"status":"member"}"""
            "sendMessage", "setMessageReaction" -> { said += method to body; if (method == "sendMessage") """{"message_id":${9000 + said.size}}""" else "true" }
            else -> null
        }
        val out = if (result == null) """{"ok":false,"error_code":401,"description":"Unauthorized"}""" else """{"ok":true,"result":$result}"""
        val bytes = out.toByteArray()
        s.getOutputStream().run { write("HTTP/1.1 ${if (result == null) "401 Unauthorized" else "200 OK"}\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
    }

    private fun openTool(theme: String = "LIGHT") {
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.chat_label))
        waitText(s(R.string.chat_new))
    }

    /** The bot's token, then the chat it was written in; both on one page. */
    private fun setUp(theme: String = "LIGHT") {
        openTool(theme)
        snapshot("chat-1-empty-${theme.lowercase()}")
        click(s(R.string.chat_new))
        waitText(s(R.string.notify_field_telegram_token))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.notify_field_telegram_token))).performTextReplacement(bot)
        says("hello")
        click(s(R.string.chat_find))
        waitText("My songs", ms = 30_000)
        scrollTo(compose.onNodeWithText("My songs"))
        compose.waitForIdle()
        snapshot("chat-2-setup-${theme.lowercase()}")
        click("My songs")
        waitText(s(R.string.chat_from), ms = 30_000)
    }

    @Test
    fun aSongWrittenInTheChatReachesThePlaylist() {
        setUp()
        val c = MusicChats.all(env).single()
        assertTrue("alone with the bot, the commands start on", c.commands)
        waitText(s(R.string.chat_no_sync))
        store.upsertJob(SyncJob(id = "chat-job", name = "Chat songs", source = PlaylistRef(ChatProvider.SERVICE, c.channel, "My songs"), target = PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening")))
        waitText("Chill Evening")
        // By name only: a link would be read on its service's own page, which a test never opens.
        for (n in 1..2) FakeWorld.song("spotify", n).let { says("${it.artists.first()} - ${it.title}") }
        waitFor("both songs in the playlist", 60_000) { FakeWorld.playlist("spotify", "Chill Evening")!!.tracks.map { it.id }.let { l -> FakeWorld.trackId("spotify", 1) in l && FakeWorld.trackId("spotify", 2) in l } }
        waitFor("the bot's reactions", 60_000) { said.count { it.first == "setMessageReaction" } >= 2 }
        waitText(s(R.string.time_machine_songs, 2), ms = 30_000)
        scrollTo(compose.onNodeWithText(s(R.string.chat_from)))
        compose.waitForIdle()
        snapshot("chat-3-from-light")
        remade()
        waitText(s(R.string.chat_diary))
        assertFalse("the token is not on the screen", screenTexts().any { bot in it })
    }

    @Test
    fun theNewSongsOfAPlaylistAreWrittenInTheChat() {
        setUp("DARK")
        click(s(R.string.tools_make_add_playlist))
        waitText("Road Trip", ms = 30_000)
        click("Road Trip")
        waitFor("the playlist in the diary") { MusicChats.all(env).single().diary.map { it.playlistName } == listOf("Road Trip") }
        scrollTo(compose.onNodeWithText("Road Trip"))
        compose.waitForIdle()
        snapshot("chat-4-diary-dark")
        kotlinx.coroutines.runBlocking { com.xlollx.songport.chat.ChatDiary.run(env) }
        assertTrue("what is there already is no news", said.none { it.first == "sendMessage" })
        FakeWorld.playlist("spotify", "Road Trip")!!.tracks += FakeWorld.song("spotify", 12)
        val written = kotlinx.coroutines.runBlocking { com.xlollx.songport.chat.ChatDiary.run(env, System.currentTimeMillis() + 2 * 3_600_000L) }
        assertEquals(1, written)
        assertTrue(said.last().toString(), FakeWorld.song("spotify", 12).title in said.last().second)
        click(s(R.string.chat_stop))
        waitText(s(R.string.chat_stop_ask))
        clickInDialog(s(R.string.chat_stop))
        waitFor("the chat gone") { MusicChats.all(env).isEmpty() }
        assertTrue("its bot too, as it was only for this", Notify.channels(env).none { it.kind == Notify.Kind.TELEGRAM })
    }
}
