package com.xlollx.songport.flows

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.ui.DRIVE_AS_A_FOLDER
import com.xlollx.songport.ui.SharedUi
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * A new shared playlist: "Automatic" comes chosen, the other ways are closed until asked for; the group's
 * page, its word when the ntfy server takes no more today, and the Telegram chat that feeds it. The ntfy server
 * is on this phone. Each screen is kept as a picture (ui-out/failures/preview-shared-*.png).
 */
@RunWith(AndroidJUnit4::class)
class SharedCreateFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val kept = ArrayList<Triple<Long, String, String>>()
    @Volatile private var full = false

    @Before fun standIn() {
        thread(isDaemon = true, name = "fake-ntfy") { while (!socket.isClosed) runCatching { socket.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { runCatching { s.use(::serve) } } } }
        Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw IOException("UI test: network is closed ($host)") } }
        clear()
    }

    @After fun putBack() { shell("settings put system font_scale 1.0"); clear(); SharedUi.request.value = null; socket.close() }

    private fun clear() {
        store.data.groups.toList().forEach { g -> runCatching { SharedGroups.forgetDeleted(env, g) } }
        store.update { d -> d.copy(jobs = emptyList(), groups = emptyList()) }
        File(env.dataDir, "shared/ntfy/limits.json").delete()
    }

    private fun serve(s: Socket) {
        val input = s.getInputStream().buffered()
        fun line(): String = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val (method, target) = line().split(' ')
        var length = 0
        while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", ignoreCase = true)) length = h.substringAfter(':').trim().toInt() }
        val body = ByteArray(length).also { b -> var at = 0; while (at < length) { val n = input.read(b, at, length - at); if (n < 0) break; at += n } }.toString(Charsets.UTF_8)
        val topic = target.substringBefore('?').trim('/').substringBefore('/')
        val t = System.currentTimeMillis() / 1000
        val (code, out) = synchronized(kept) {
            when {
                method == "POST" && full -> "429 Too Many Requests" to """{"code":42908,"http":429,"error":"limit reached: daily message quota reached"}"""
                method == "POST" -> { kept += Triple(t, topic, body); "200 OK" to """{"time":$t}""" }
                else -> {
                    val from = Regex("since=(\\d+)").find(target)?.groupValues?.get(1)?.toLong() ?: 0
                    "200 OK" to kept.withIndex().filter { (_, m) -> m.first >= from && m.second == topic }.joinToString("") { (i, m) -> """{"id":"m$i","time":${m.first},"event":"message","message":${JsonPrimitive(m.third)}}""" + "\n" }
                }
            }
        }
        val bytes = out.toByteArray()
        s.getOutputStream().run { write("HTTP/1.1 $code\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
    }

    private fun shot(name: String) { compose.waitForIdle(); Thread.sleep(500); snapshot("shared-$name") }
    private fun mode(theme: String) = store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
    /** One of the ways to meet, by its title. */
    private fun way(title: Int) = compose.onNode(isSelectable() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(s(title)))
    private fun write(label: Int, text: String) = compose.onNode(hasSetTextAction() and hasText(s(label))).also { scrollTo(it) }.performTextReplacement(text)
    private fun openForm() {
        launch()
        SharedUi.request.value = SharedUi.Request.Create(PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening"), "Friday dinners")
        waitText(s(R.string.shared_via))
    }

    @Test
    fun nothingToSetUpIsChosenAndTheOthersAreATapAway() {
        for (theme in listOf("LIGHT", "DARK")) {
            mode(theme); openForm()
            way(R.string.shared_via_auto).assertIsSelected()
            assertFalse("the other ways are closed", exists(s(R.string.shared_via_cloud)))
            assertFalse("the server's address is asked of nobody", exists(s(R.string.shared_ntfy_server)))
            write(R.string.shared_your_name, "Ana")
            scrollTo(way(R.string.shared_via_auto))
            shot("1-create-${theme.lowercase()}")
            tap(scrollTo(compose.onNodeWithTag("other_ways")), "the other ways")
            for (w in listOf(R.string.shared_via_cloud, R.string.shared_via_dav, R.string.shared_folder)) way(w).assertIsNotSelected()
            scrollTo(way(R.string.shared_folder))
            shot("6-ways-${theme.lowercase()}")
            tap(scrollTo(way(R.string.shared_via_cloud)), "the cloud's file")
            waitText(s(R.string.shared_cloud_make))
            scrollTo(compose.onNodeWithTag("cloud_make"))
            shot("7-cloud-${theme.lowercase()}")
            tap(scrollTo(way(R.string.shared_via_dav)), "the folder's link")
            waitText(s(R.string.shared_dav_link))
            shot("8-dav-${theme.lowercase()}")
            tap(scrollTo(way(R.string.shared_folder)), "the folder")
            waitText(s(R.string.shared_folder_pick))
            way(R.string.shared_via_auto).assertIsNotSelected()
            assertEquals("Drive is named as the switch says", DRIVE_AS_A_FOLDER, screenTexts().any { "Google Drive" in it })
            scrollTo(way(R.string.shared_folder))
            shot("2-folder-${theme.lowercase()}")
            SharedUi.request.value = null
        }
    }

    @Test
    fun theFormAtTwiceTheSizeOfText() {
        shell("settings put system font_scale 2.0")
        mode("LIGHT"); openForm()
        scrollTo(way(R.string.shared_via_auto))
        shot("1-create-200")
        tap(scrollTo(compose.onNodeWithTag("other_ways")), "the other ways")
        shot("6-ways-200")
        tap(scrollTo(way(R.string.shared_via_cloud)), "the cloud's file")
        waitText(s(R.string.shared_cloud_make))
        shot("7-cloud-200")
        tap(scrollTo(way(R.string.shared_folder)), "the folder")
        waitText(s(R.string.shared_folder_pick))
        shot("2-folder-200")
    }

    @Test
    fun aGroupIsMadeItsPageSaysWhatWaitsAndAChatCanFeedIt() {
        mode("LIGHT"); openForm()
        write(R.string.shared_your_name, "Ana")
        // The channel on this phone in place of ntfy.sh, as for whoever has a server of their own.
        val other = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasText(s(R.string.shared_ntfy_other)))
        tap(scrollTo(other), "another server")
        waitText(s(R.string.shared_ntfy_server))
        write(R.string.shared_ntfy_server, "http://127.0.0.1:${socket.localPort}")
        val create = compose.onAllNodes(hasText(s(R.string.shared_create)) and androidx.compose.ui.test.hasClickAction()).onLast()
        create.assertIsEnabled()
        tap(create, "create")
        waitFor("the group") { store.data.groups.size == 1 }
        val g = store.data.groups.single()
        assertEquals(Invite.NTFY, g.transport)
        waitText(s(R.string.shared_invite), ms = 30_000)
        waitFor("its songs on the channel", 60_000) { synchronized(kept) { kept.isNotEmpty() } }
        shot("3-group-light")

        // The server takes no more for today: the page says it, and the song is still in the group here.
        full = true
        SharedGroups.add(env, g, listOf(Track("new", "Slow Tram", listOf("The Paper Lanterns"))))
        remade()
        waitFor("the notice") { screenTexts().any { t -> t.startsWith(s(R.string.shared_waits_until, g.folderName, "|").substringBefore('|').take(25)) } }
        shot("4-waits-light")
        assertTrue(SharedGroups.localTracks(env, g).any { it.title == "Slow Tram" })
        full = false

        val row = compose.onNode(hasText(s(R.string.chat_group_row)) and androidx.compose.ui.test.hasClickAction())
        tap(scrollTo(row), "the chat")
        waitText(s(R.string.chat_group_about, g.name))
        shot("5-chat-light")
        mode("DARK")
        shot("5-chat-dark")
        back()
        waitText(s(R.string.shared_invite))
        shot("3-group-dark")
    }
}
