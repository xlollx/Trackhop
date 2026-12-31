package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.MusicBrainz
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.SongCredits
import com.xlollx.songport.sync.SongFinder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Who made this song?: from Discover to a song, to a person, to the user's other songs with them; from a song's
 * menu in a playlist and back to that playlist. MusicBrainz is one on this phone, with invented songs and people.
 */
@RunWith(AndroidJUnit4::class)
class CreditsFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val asked = CopyOnWriteArrayList<String>()
    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val quiet = "4uLU6hMCjMI75M1QuietHours"

    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private val people = listOf("Ada Quill", "Ben Marlow", "Cleo Finch")
    private fun by(type: String, who: Int) = """{"type":"$type","target-type":"artist","attributes":[],"artist":{"id":"${id(900 + who)}","name":"${people[who]}"}}"""
    private fun rec(n: Int, title: String, artist: String, vararg on: String) =
        """{"id":"${id(n)}","score":100,"title":"$title","length":214000,"artist-credit":[{"name":"$artist","artist":{"id":"${id(800)}","name":"$artist"}}],"releases":[{"title":"Rivers"}],"relations":[${on.joinToString(",")}]}"""
    private fun work(title: String, vararg on: String) = """{"type":"performance","target-type":"work","work":{"id":"${id(50)}","title":"$title","relations":[${on.joinToString(",")}]}}"""

    private val songs = listOf(
        Track("quiet1", "Paper Boats", listOf("The Tall Grass"), album = "Rivers", durationMs = 214_000, isrc = "XXABC2600001"),
        Track("quiet2", "Lanterns", listOf("Mira Holt"), album = "Night Bus", durationMs = 198_000, isrc = "XXABC2600002"),
        Track("quiet3", "Hello", listOf("North Pier"), album = "Tides", durationMs = 187_000, isrc = "XXABC2600003"),
        Track("quiet4", "Kites", listOf("Odd Weather Club"), album = "Rain Check", durationMs = 214_000),
    )
    private val answers = mapOf(
        "isrc/XXABC2600001" to """{"recordings":[${rec(1, "Paper Boats", "The Tall Grass", by("producer", 1), by("mix", 2), work("Paper Boats", by("composer", 0), by("lyricist", 1)))}]}""",
        "isrc/XXABC2600002" to """{"recordings":[${rec(2, "Lanterns", "Mira Holt", by("producer", 1))}]}""",
        "isrc/XXABC2600003" to """{"recordings":[${rec(3, "Hello", "North Pier")}]}""",
        "artist/${id(901)}" to """{"id":"${id(901)}","name":"Ben Marlow","disambiguation":"producer and songwriter","relations":[{"type":"producer","target-type":"recording","recording":{"id":"${id(2)}","title":"Lanterns"}},{"type":"writer","target-type":"work","work":{"id":"${id(51)}","title":"Hello"}}]}""",
        "recording" to """{"recordings":[${rec(4, "Kites", "Odd Weather Club")},${rec(5, "Kites", "Odd Weather Club")}]}""",
        "recording/${id(4)}" to rec(4, "Kites", "Odd Weather Club", by("mixer", 2)),
    )

    @Before fun musicBrainzHere() {
        SongFinder.clear(env); PlaylistHistory.clear(env); SongCredits.dir(env).deleteRecursively()
        thread(isDaemon = true, name = "fake-musicbrainz") { while (!socket.isClosed) runCatching { socket.accept() }.getOrNull()?.let { s -> runCatching { s.use(::serve) } } }
        MusicBrainz.base = "http://127.0.0.1:${socket.localPort}"; MusicBrainz.pace = Pacer(0); MusicBrainz.reset()
    }

    @After fun musicBrainzBack() {
        shell("settings put system font_scale 1.0")
        MusicBrainz.base = "https://musicbrainz.org/ws/2"; MusicBrainz.pace = Pacer(1100); MusicBrainz.reset()
        runCatching { socket.close() }
        SongFinder.clear(env); PlaylistHistory.clear(env); SongCredits.dir(env).deleteRecursively()
    }

    private fun serve(s: Socket) {
        val lines = s.getInputStream().bufferedReader()
        val path = lines.readLine().orEmpty().split(' ').getOrElse(1) { "" }.substringBefore('?').removePrefix("/")
        while (lines.readLine().orEmpty().isNotEmpty()) Unit
        asked += path
        val body = (answers[path] ?: "{}").toByteArray()
        s.getOutputStream().run { write("HTTP/1.1 ${if (path in answers) "200 OK" else "404 Not Found"}\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
    }

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(600); snapshot(name) }

    private fun search(words: String) {
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitText(s(R.string.discover_releases_title))
        clickTile(s(R.string.credits_title))
        waitFor("the search", 30_000) { compose.onAllNodes(hasTestTag("credits_query")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("credits_query").performTextReplacement(words)
    }

    private fun known() = SongFinder.note(env, "spotify", quiet, "Quiet hours", songs, own = true)

    @Test
    fun fromDiscoverToASongToWhoMadeItToMyOtherSongs() {
        known()
        search("paper")
        waitText("Paper Boats", ms = 30_000)
        assertEquals("typing asks nobody", 0, asked.size)
        click("Paper Boats")
        waitText("Ben Marlow", ms = 30_000)
        waitText(s(R.string.credits_role_lyricist) + " · " + s(R.string.credits_role_producer))
        waitText(s(R.string.credits_how_code))
        click("Ben Marlow")
        waitText(plural(R.plurals.credits_check, 2, 2), ms = 30_000)
        waitText("Paper Boats")
    }

    /** One title in common is not yet a song of theirs: it is checked, and here it is somebody else's. */
    @Test
    fun aTitleInCommonIsCheckedFirst() {
        known()
        search("paper")
        waitText("Paper Boats", ms = 30_000)
        click("Paper Boats")
        waitText("Ben Marlow", ms = 30_000)
        click("Ben Marlow")
        waitText(plural(R.plurals.credits_check, 2, 2), ms = 30_000)
        // Android makes the activity anew: still that person, and nothing is asked twice.
        val before = asked.size
        remade()
        waitText(plural(R.plurals.credits_check, 2, 2), ms = 30_000)
        assertEquals(before, asked.size)
        tap(compose.onNodeWithTag("credits_check"), "check")
        waitGone(plural(R.plurals.credits_check, 2, 2), ms = 30_000)
        waitText("Lanterns", ms = 30_000)
        assertEquals("Hello has other credits", false, exists("Hello"))
        back()
        waitText("Ada Quill", ms = 30_000)
        back()
        waitFor("the search again", 30_000) { compose.onAllNodes(hasTestTag("credits_query")).fetchSemanticsNodes().isNotEmpty() }
    }

    /** From a row's menu in a playlist, and Back leads to that playlist. */
    @Test
    fun fromASongsMenuAndBackToItsPlaylist() {
        FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist(quiet, "Quiet hours", songs.toMutableList())
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Quiet hours", ms = 30_000)
        click("Quiet hours")
        waitText("Kites", ms = 30_000)
        clickDesc(s(R.string.more_actions), index = 3)
        click(s(R.string.credits_title))
        waitText(s(R.string.credits_unsure), ms = 30_000)
        waitText("Cleo Finch")
        waitText(s(R.string.credits_others))
        click(s(R.string.credits_this))
        waitText(s(R.string.credits_nobody), ms = 30_000)
        back()
        waitText("Kites", ms = 30_000)
        assertEquals(true, exists("Lanterns"))
    }

    /** The pictures for people to look at: light, dark and with the largest text. */
    @Test
    fun pictures() {
        known()
        for (look in listOf("light", "dark", "large")) {
            SongCredits.dir(env).deleteRecursively()
            if (look == "large") shell("settings put system font_scale 2.0")
            store.updateSettings { it.copy(themeMode = if (look == "dark") "DARK" else "LIGHT") }
            search("paper")
            waitText("Paper Boats", ms = 30_000)
            picture("credits-$look-1-search")
            click("Paper Boats")
            waitText("Ben Marlow", ms = 30_000)
            picture("credits-$look-2-song")
            click("Ben Marlow")
            waitText(plural(R.plurals.credits_check, 2, 2), ms = 30_000)
            picture("credits-$look-3-person")
            back(); waitText("Ada Quill", ms = 30_000); back()
            compose.onNodeWithTag("credits_query").performTextReplacement("kites")
            waitText("Odd Weather Club", ms = 30_000, substring = true)
            click("Odd Weather Club", substring = true)
            waitText("Cleo Finch", ms = 30_000)
            picture("credits-$look-4-not-certain")
            back()
            compose.onNodeWithTag("credits_query").performTextReplacement("hello")
            waitText("North Pier", ms = 30_000, substring = true)
            click("North Pier", substring = true)
            waitText(s(R.string.credits_nobody), ms = 30_000)
            picture("credits-$look-5-nobody")
        }
    }
}
