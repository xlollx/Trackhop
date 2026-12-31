package com.xlollx.songport.flows

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.sync.UniversalLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A playlist's link with the same playlist on other services (#268): what goes in, one that nobody else can
 * open left out until its own button is tapped, and the old link; and letting others follow the playlist from it. Pictures: ui-out/failures/preview-{twins,follow}-*.png.
 */
@RunWith(AndroidJUnit4::class)
class SendPlaylistFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    /** Road Trip on Spotify (public) and, through a sync that has run, on Deezer (private) and YouTube Music (not known). */
    private fun open(theme: String) {
        FakeWorld.visible[FakeWorld.SPOTIFY_ROAD] = true
        FakeWorld.visible[FakeWorld.DEEZER_WORKOUT] = false
        val road = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip")
        store.update {
            it.copy(
                settings = it.settings.copy(themeMode = theme),
                jobs = listOf(
                    SyncJob("tw-1", "Road Trip", road, PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), lastRunEpoch = 1),
                    SyncJob("tw-2", "Road Trip", road, PlaylistRef("ytm", FakeWorld.YT_MIX, "Metal Mix"), lastRunEpoch = 1),
                ),
            )
        }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.send_title))
        click(s(R.string.send_title))
        waitText(s(R.string.discover_link_ready, 8), ms = 30_000)
        waitText(s(R.string.link_twins_switch))
    }

    private fun row(service: String) = compose.onAllNodes(isToggleable() and hasText(service)).onFirst()

    /** The services in the link that Copy gives. */
    private fun copied(): List<String> = UniversalLink.parse(copiedText())!!.twins.map { it.service }

    private fun copiedText(): String {
        val copy = compose.onAllNodes(hasClickAction() and hasText(s(R.string.discover_link_copy))).onFirst()
        tap(scrollTo(copy), "copy the link")
        compose.waitForIdle()
        var text = ""
        instr.runOnMainSync { text = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
        return text
    }

    @Test
    fun theLinkCarriesThePlaylistsOthersCanOpen() {
        open("LIGHT")
        snapshot("twins-1-sheet-light")
        row("Spotify").assertIsOn()
        row("Deezer").assertIsOff().assertIsNotEnabled()
        waitText(s(R.string.link_twins_private))
        assertEquals(listOf("spotify", "ytm"), copied())
        assertEquals("nothing is opened by looking", false, FakeWorld.visible[FakeWorld.DEEZER_WORKOUT])

        // One taken out by hand.
        tap(scrollTo(row("YouTube Music")), "leave YouTube Music out")
        compose.waitForIdle()
        assertEquals(listOf("spotify"), copied())

        // The private one, on its own button only.
        tap(scrollTo(compose.onNodeWithTag("link_twins_open_deezer")), "make it public")
        waitFor("public on Deezer") { FakeWorld.visible[FakeWorld.DEEZER_WORKOUT] == true }
        waitGone(s(R.string.link_twins_private))
        assertEquals(listOf("spotify", "deezer"), copied())
        snapshot("twins-2-opened-light")

        // The link as it always was.
        tap(scrollTo(row(s(R.string.link_twins_switch))), "without them")
        waitGone(s(R.string.link_twins_everyone))
        assertEquals(emptyList<String>(), copied())
        snapshot("twins-3-without-light")
    }

    @Test fun inTheDark() { open("DARK"); snapshot("twins-1-sheet-dark") }

    @Test
    fun withTextTwiceAsLarge() {
        try {
            shell("settings put system font_scale 2.0")
            waitFor("text twice as large", 15_000) { app.resources.configuration.fontScale > 1.9f }
            open("LIGHT")
            snapshot("twins-4-large-1")
            scrollTo(compose.onNodeWithTag("link_twins_open_deezer"))
            compose.waitForIdle()
            snapshot("twins-4-large-2")
            assertEquals(listOf("spotify", "ytm"), copied())
        } finally { shell("settings put system font_scale 1.0") }
    }

    /** An ntfy server on this phone: keeps what is sent and gives it back. Nothing of these tests leaves it. */
    private class Relay : AutoCloseable {
        private val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        private val sent = java.util.Collections.synchronizedList(ArrayList<String>())
        val url = "http://127.0.0.1:${socket.localPort}"
        val count get() = sent.size
        private val thread = kotlin.concurrent.thread(isDaemon = true) {
            while (!socket.isClosed) runCatching { socket.accept().use(::answer) }
        }

        private fun answer(c: java.net.Socket) {
            val input = c.getInputStream().buffered()
            fun line() = buildString { while (true) { val b = input.read(); if (b < 0 || b == 10) break; if (b != 13) append(b.toChar()) } }
            val (method, path) = line().split(' ')
            var length = 0
            while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toInt() }
            val body = ByteArray(length).also { java.io.DataInputStream(input).readFully(it) }.toString(Charsets.UTF_8)
            val answer = if (method == "GET") synchronized(sent) { sent.joinToString("") } else {
                val m = org.json.JSONObject().put("id", "m${sent.size}").put("time", System.currentTimeMillis() / 1000).put("event", "message").put("topic", path.trim('/')).put("message", body).toString() + "\n"
                sent += m; m
            }
            val bytes = answer.toByteArray()
            c.getOutputStream().run { write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
        }

        override fun close() { socket.close(); thread.interrupt() }
    }

    private fun field(label: Int) = compose.onAllNodes(hasSetTextAction() and hasText(s(label))).onFirst()

    @Test
    fun othersFollowItAfterItIsSaidWhatThatMeans() = Relay().use { relay ->
        // Nothing leaves the phone but to the relay above, which is on it.
        com.xlollx.songport.net.Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw java.io.IOException("UI test: network is closed ($host)") } }
        open("LIGHT")
        row(s(R.string.follow_switch)).assertIsOff()
        assertEquals("no key in a link nobody asked it for", "", UniversalLink.parse(copiedText())!!.follow)
        tap(scrollTo(row(s(R.string.follow_switch))), "let others follow it")
        waitText(s(R.string.follow_know_read))
        snapshot("follow-1-start-light")
        assertEquals("nothing is sent before the yes", 0, store.data.groups.size)
        // The server's address is asked only of who wants another one.
        assertFalse(exists(s(R.string.shared_ntfy_server)))
        tap(scrollTo(row(s(R.string.shared_ntfy_other))), "another ntfy server")
        waitText(s(R.string.shared_ntfy_server))
        // Touched first, as a person does: the sheet still settles after the scroll, and a field without the focus takes no text.
        tap(scrollTo(field(R.string.shared_ntfy_server)), "the ntfy server's field")
        compose.waitForIdle()
        field(R.string.shared_ntfy_server).performTextReplacement(relay.url)
        compose.waitForIdle()
        snapshot("follow-1-start-light-below")
        // The keyboard comes up in its own time and moves the button: pressed by its action, not by its place.
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.follow_start))).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitText(s(R.string.follow_key_note), ms = 30_000)
        val g = store.data.groups.single { it.follow }
        val link = copiedText()
        assertEquals(g.id, Invite.parse(link)!!.groupId)
        scrollTo(compose.onNodeWithTag("follow_stop"))
        snapshot("follow-2-on-light")
        waitFor("the songs are sent", 60_000) { (store.job(g.twinId)?.lastRunEpoch ?: 0) > 0 && relay.count > 1 }

        // Its page: the link, its code, and who gave a name.
        click(s(R.string.ai_done_close))
        com.xlollx.songport.ui.SharedUi.request.value = com.xlollx.songport.ui.SharedUi.Request.Open(g.id)
        waitText(s(R.string.follow_who_none), ms = 30_000)
        snapshot("follow-3-page-light")
        assertFalse(exists(s(R.string.shared_change_server)))

        // Whoever got the link, with nothing of all that on their phone: their service, no name, and the songs come.
        store.update { it.copy(groups = emptyList(), jobs = emptyList()) }
        // Handed to the screen that is open, as Android does: launch() would start a second one, and the first would take the request.
        app.startActivity(shareIntent("Road Trip: $link").setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        waitText(s(R.string.follow_join_hint), ms = 30_000)
        snapshot("follow-4-join-light")
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.follow_join_title))).onFirst(), "follow")
        waitFor("following", 30_000) { store.data.groups.any { it.follow && !it.createdHere } }
        val mine = store.data.groups.single()
        assertEquals("", mine.myName)
        waitFor("the songs are here", 60_000) {
            val at = store.job(mine.jobId)!!.target
            FakeWorld.playlists[at.provider]?.firstOrNull { it.id == at.playlistId }?.tracks?.size == 8
        }
        waitText(s(R.string.follow_pill_other), ms = 30_000)
        assertFalse(exists(s(R.string.shared_members)))
        snapshot("follow-5-following-light")
    }

    @Test
    fun followingInTheDarkAndWithTextTwiceAsLarge() {
        open("DARK")
        tap(scrollTo(row(s(R.string.follow_switch))), "let others follow it")
        waitText(s(R.string.follow_know_read))
        snapshot("follow-1-start-dark")
        try {
            shell("settings put system font_scale 2.0")
            waitFor("text twice as large", 15_000) { app.resources.configuration.fontScale > 1.9f }
            launch(shareIntent("https://trackhop.org/join#v=1&p=0123456789abcdef&k=11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo&t=ntfy&n=Road%20trip&s=https%3A%2F%2Fntfy.example&x=" + "A".repeat(43)))
            waitText(s(R.string.follow_join_hint), ms = 30_000)
            snapshot("follow-6-join-large")
        } finally { shell("settings put system font_scale 1.0") }
    }
}
