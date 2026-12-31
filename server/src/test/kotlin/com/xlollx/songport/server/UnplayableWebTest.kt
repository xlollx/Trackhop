package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.RemovalsLimited
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PlaylistNotices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Tools › Unplayable tracks on Desktop and Docker: nothing is removed that the person did not choose, nor before they confirmed the counts. */
class UnplayableWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val waitMs = unplayableWaitMs
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Mem : MusicProvider {
        val songs = ArrayList<Track>()
        val catalogue = ArrayList<Track>()
        override val serviceId = "mem"
        override val displayName = "Mem"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val detectsUnplayable = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist("road", "Road trip", songs.size))
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = songs.toList()
        /** What the service plays by itself in place of a dead entry, by its id (Spotify's relinking). */
        val instead = HashMap<String, Track>()
        override suspend fun unplayable(ctx: Env, playlistId: String) = super.unplayable(ctx, playlistId).map { it.copy(relinked = instead[it.track.id]) }
        override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = throw IllegalStateException()
        /** How many more it takes before it asks for a pause; whether it lets any go; what an add waits for. */
        var room = Int.MAX_VALUE
        var removes = true
        @Volatile var gate: CountDownLatch? = null
        /** How the playlist lists what was put in. */
        var takenAs: (Track) -> Track = { it }
        /** Whether songs can be moved: then the playlist is read again after a fix. */
        override var canReorder = false
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { songs.clear(); songs += ordered }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            gate?.await(20, TimeUnit.SECONDS)
            if (room < tracks.size) throw AddsLimited(tracks.map { it.id }.toSet(), "too many requests")
            room -= tracks.size; songs += tracks.map(takenAs)
        }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            if (!removes) throw RemovalsLimited(tracks.map { it.id }.toSet(), "too many requests")
            songs.removeAll { s -> tracks.any { it.id == s.id } }
        }
    }

    private val mem = Mem()
    private fun song(id: String, title: String, plays: Boolean = true) = Track(id, title, listOf("Band"), "Album", 200_000, isrc = "QZABC26" + "${title.hashCode() and 0xffff}".padStart(5, '0'), available = plays)

    @Before fun start() {
        // A connector as any other: the tool lists only the ones of Services.
        Providers.install(Providers.engineFactories() + Providers.Factory("mem") { mem })
        val strings = Strings(mapOf("unplayable_confirm_title" to "Apply the changes?", "unplayable_confirm_log" to "The originals stay.", "unplayable_to_do" to "Still to do: %1\$d. %2\$s",
            "unplayable_undoing" to "Putting them back…", "unplayable_step_held" to "Waiting its turn", "unplayable_put_in" to "Trackhop put this one in", "unplayable_still" to "%1\$s does not play %2\$d either", "unplayable_fine" to "Left alone: %1\$d", "unplayable_fine_again" to "Ask again"),
            plurals = mapOf("unplayable_confirm_replace" to mapOf("one" to "%1\$d track gets a playable version.", "other" to "%1\$d tracks get a playable version."),
                "unplayable_confirm_remove" to mapOf("one" to "%1\$d entry is removed.", "other" to "%1\$d entries are removed.")))
        env = ServerEnv(tmp.newFolder("data"), strings, "https://songport.example.org")
        env.store.updateSettings { it.copy(connectors = listOf("mem")) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        mem.songs += listOf(song("a", "Fine"), song("old", "Swapped", false), song("gone", "Vanished", false))
        mem.catalogue += song("new", "Swapped")
    }

    @After fun stop() { server.stop(0); installServerConnectors(); unplayableWaitMs = waitMs }

    private fun send(r: HttpRequest.Builder) = client.send(r.header("Authorization", auth).build(), HttpResponse.BodyHandlers.ofString())
    private fun get(path: String) = send(HttpRequest.newBuilder(URI("$base$path"))).body()
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
    private fun post(fields: Map<String, String>) = send(
        HttpRequest.newBuilder(URI("$base/tools/unplayable")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString(fields.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" })))

    private fun scan(): String {
        val task = post(mapOf("service" to "mem", "action" to "scan")).headers().firstValue("Location").orElse("")
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) { get(task).let { if (!it.contains("<progress")) return it }; Thread.sleep(50) }
        throw AssertionError("the scan never finished")
    }

    /** What a browser sends for the form that applies: its hidden fields and what is chosen as the page comes. */
    private fun form(page: String): Map<String, String> {
        val form = Regex("""<form[^>]*>(?:(?!</form>).)*name="action" value="apply"(?:(?!</form>).)*</form>""", RegexOption.DOT_MATCHES_ALL).find(page)?.value ?: throw AssertionError("no form to apply in $page")
        return Regex("<input[^>]*>").findAll(form).map { it.value }.filter { "type=\"hidden\"" in it || " checked" in it }.associate {
            Regex("name=\"([^\"]*)\"").find(it)!!.groupValues[1] to Regex("value=\"([^\"]*)\"").find(it)!!.groupValues[1]
        }
    }

    private fun ids() = mem.songs.map { it.id }

    @Test fun aSongWithoutASureReplacementIsLeftAsItIsUnlessThePersonChooses() {
        val fields = form(scan())
        assertEquals("replace", fields["e_1:old"])
        assertEquals("keep", fields["e_2:gone"])
    }

    /** The service's own substitute is chosen beforehand only when it is the same recording; another version waits for the person. */
    @Test fun anotherVersionTheServicePlaysInsteadIsOfferedNotChosen() {
        mem.instead["old"] = song("same", "Swapped"); mem.instead["gone"] = song("live", "Vanished (Live)")
        val page = scan()
        assertTrue(page, "Vanished (Live)" in page)
        val fields = form(page)
        assertEquals("replace", fields["e_1:old"])
        assertEquals("keep", fields["e_2:gone"])
        post(form(post(fields).body()))
        assertEquals(setOf("a", "same", "gone"), ids().toSet())
        // Chosen by the person, it goes in.
        post(form(post(form(scan()) + ("e_1:gone" to "replace")).body()))
        assertEquals(setOf("a", "same", "live"), ids().toSet())
    }

    @Test fun oneClickAppliesNothingItSaysHowManyFirst() {
        val asked = post(form(scan()) + ("e_2:gone" to "remove"))
        assertEquals("nothing changes before the yes", listOf("a", "old", "gone"), ids())
        assertEquals(200, asked.statusCode())
        assertTrue(asked.body(), "1 track gets a playable version. 1 entry is removed. The originals stay." in asked.body())
        assertTrue("which goes is named", "Vanished" in asked.body())
        assertEquals(303, post(form(asked.body())).statusCode())
        assertEquals(setOf("a", "new"), ids().toSet())
    }

    @Test fun theHurriedWayRemovesNoSong() {
        val asked = post(form(scan()))
        assertTrue(asked.body(), "1 track gets a playable version. The originals stay." in asked.body())
        post(form(asked.body()))
        assertEquals(setOf("a", "new", "gone"), ids().toSet())
    }

    /** Export: "playlist" in the address downloads at once, so the one chosen comes back under another name. */
    @Test fun aPlaylistChosenToExportIsNotDownloadedYet() {
        val rows = get("/tools/export?choose=playlist&svc=mem&format=json").substringAfter("data-list>").substringBefore("</form>")
        assertTrue(rows, "name=\"chosen\" value=\"road\"" in rows && "name=\"format\" value=\"json\"" in rows && "Road trip" in rows)
        val back = get("/tools/export?service=mem&chosen=road&format=json")
        assertTrue(back, "<html" in back && "name=\"playlist\" value=\"road\"" in back && "value=\"json\" checked" in back)
        assertFalse("<html" in get("/tools/export?service=mem&playlist=road&format=json"))
    }

    @Test fun withNothingChosenNothingIsAsked() {
        val r = post(form(scan()) + ("e_1:old" to "keep"))
        assertEquals(303, r.statusCode())
        assertEquals(listOf("a", "old", "gone"), ids())
        assertFalse(get("/tools/unplayable?service=mem").contains("Last fixes"))
    }

    private fun where(r: HttpResponse<String>) = java.net.URLDecoder.decode(r.headers().firstValue("Location").orElse(""), Charsets.UTF_8)

    /** The button pressed twice, or the page still open sent again: nothing goes in twice, and the ones left as they were can still be chosen there. */
    @Test fun aFormSentAgainAddsNothingTwice() {
        val page = scan()
        val confirm = form(post(form(page)).body())
        post(confirm)
        assertEquals(listOf("a", "gone", "new"), ids())
        val again = post(confirm)
        assertTrue(where(again), "done already" in where(again))
        assertEquals(listOf("a", "gone", "new"), ids())
        val rest = post(form(page) + ("e_2:gone" to "remove"))
        assertTrue(rest.body(), "<p>1 entry is removed. The originals stay." in rest.body())
        post(form(rest.body()))
        assertEquals(listOf("a", "new"), ids())
    }

    @Test fun theSameFormWhileTheFirstIsAtWork() {
        val confirm = form(post(form(scan())).body())
        val gate = CountDownLatch(1)
        mem.gate = gate
        val first = CompletableFuture.supplyAsync { post(confirm) }
        val second = CompletableFuture.supplyAsync { post(confirm) }
        // One of the two is told so at once, the other waits for the service.
        val told = CompletableFuture.anyOf(first, second).get(15, TimeUnit.SECONDS) as HttpResponse<*>
        assertTrue("done already" in java.net.URLDecoder.decode(told.headers().firstValue("Location").orElse(""), Charsets.UTF_8))
        gate.countDown()
        first.get(15, TimeUnit.SECONDS); second.get(15, TimeUnit.SECONDS)
        assertEquals(listOf("a", "gone", "new"), ids())
    }

    /** The service stops after the first: what went in is said and can be undone, the rest is asked again there and then. */
    @Test fun aLimitPartWaySaysWhatIsLeftAndGoesOnFromThere() {
        mem.songs += song("old2", "Swapped too", false)
        mem.catalogue += song("new2", "Swapped too")
        mem.room = 1
        val page = post(form(post(form(scan())).body()))
        assertEquals(200, page.statusCode())
        assertTrue(page.body(), "Road trip: 1 replaced, 0 removed." in page.body() && "Still to do: 1." in page.body() && "too many requests" in page.body())
        assertEquals(setOf("a", "new", "gone", "old2"), ids().toSet())
        assertTrue("to undo", "Last fixes" in get("/tools/unplayable?service=mem"))
        val left = form(page.body())
        assertEquals("only what is left", setOf("e_3:old2"), left.keys.filter { it.startsWith("e_") }.toSet())
        mem.room = Int.MAX_VALUE
        post(form(post(left).body()))
        assertEquals(setOf("a", "new", "gone", "new2"), ids().toSet())
    }

    /** The new version is in, the old entry could not go: it is asked, not chosen for the person, and nothing is added again. */
    @Test fun anOldEntryThatStaysIsNamedAndNotChosenForThePerson() {
        mem.removes = false
        val page = post(form(post(form(scan())).body()))
        assertTrue(page.body(), "the old entry is still there" in page.body())
        assertEquals("keep", form(page.body())["e_1:old"])
        assertFalse("not offered again", "value=\"replace\"" in page.body())
        mem.removes = true
        post(form(post(form(page.body()) + ("e_1:old" to "remove")).body()))
        assertEquals(listOf("a", "gone", "new"), ids())
    }

    @Test fun withNothingDoneTheSameFormCanBeSentAgain() {
        mem.room = 0
        val confirm = form(post(form(scan())).body())
        val r = post(confirm)
        assertTrue(where(r), "too many requests" in where(r))
        assertEquals(listOf("a", "old", "gone"), ids())
        mem.room = Int.MAX_VALUE
        post(confirm)
        assertEquals(listOf("a", "gone", "new"), ids())
    }

    private val undo = mapOf("service" to "mem", "action" to "undo", "playlist" to "road")
    private fun news() = PlaylistNotices.entries(env).filter { it.kind == PlaylistNotices.Kind.GONE }.flatMap { it.went }.map { it.id }
    private fun until(what: String, ok: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!ok()) { if (System.currentTimeMillis() > deadline) throw AssertionError(what); Thread.sleep(30) }
    }

    @Test fun whatIsReplacedLeavesTheNews() {
        PlaylistNotices.put(env, PlaylistNotices.Kind.GONE, "mem", "road", "Road trip", went = mem.songs.filter { it.available == false })
        assertEquals(setOf("old", "gone"), news().toSet())
        post(form(post(form(scan())).body()))
        assertEquals(listOf("gone"), news())
        post(undo)
        assertEquals(setOf("old", "gone"), news().toSet())
    }

    /** Two presses at once, or two pages open: the old entries go back once. */
    @Test fun theSameUndoTwiceAtOncePutsNothingBackTwice() {
        post(form(post(form(scan())).body()))
        val gate = CountDownLatch(1)
        mem.gate = gate
        val both = List(2) { CompletableFuture.supplyAsync { post(undo) } }
        Thread.sleep(300); gate.countDown()
        both.forEach { assertEquals(303, it.get(20, TimeUnit.SECONDS).statusCode()) }
        until("an undo never ended") { Tasks.all(env.owner).all { it.done } }
        assertEquals(listOf("a", "gone", "old"), ids().sorted())
    }

    /** A long one: its page says what it is doing, the tool's page offers nothing to press meanwhile, and what was read before it is not gone by. */
    @Test fun anUndoAtWorkIsSaidAndNothingElseIsOffered() {
        val old = scan()
        post(form(post(form(old)).body()))
        val other = scan()
        val gate = CountDownLatch(1)
        mem.gate = gate
        unplayableWaitMs = 200
        val task = where(post(undo))
        assertTrue(task, task.startsWith("/tools/task/"))
        until("not said") { "Putting them back…" in get(task) }
        val page = get("/tools/unplayable?service=mem")
        assertTrue(page, "Putting them back…" in page && task in page)
        assertFalse(page, "value=\"scan\"" in page || "value=\"undo\"" in page)
        gate.countDown()
        until("the undo never ended") { "<progress" !in get(task) }
        assertEquals(listOf("a", "gone", "old"), ids().sorted())
        assertTrue("value=\"scan\"" in get("/tools/unplayable?service=mem"))
        for (stale in listOf(old, other)) assertTrue("no longer kept" in where(post(form(stale) + ("e_2:gone" to "remove"))))
        assertEquals(listOf("a", "gone", "old"), ids().sorted())
    }

    @Test fun whatIsFineLikeThisIsLeftOutUntilAskedAgain() {
        val r = post(form(scan()) + mapOf("e_1:old" to "keep", "e_2:gone" to "fine"))
        assertEquals(303, r.statusCode())
        assertTrue(where(r), "Left alone: 1" in where(r))
        val page = scan()
        assertEquals(setOf("e_1:old"), form(page).keys.filter { it.startsWith("e_") }.toSet())
        assertTrue(page, "Left alone: 1" in page)
        val id = Regex("""name="scan" value="([^"]*)"""").find(page)!!.groupValues[1]
        val task = where(post(mapOf("service" to "mem", "action" to "again", "scan" to id)))
        until("the scan never finished") { "<progress" !in get(task) }
        assertEquals(setOf("e_1:old", "e_2:gone"), form(get(task)).keys.filter { it.startsWith("e_") }.toSet())
    }

    /** What went in does not play either: said, and asked about there and then, with nothing chosen for the person. */
    @Test fun aNewVersionThatDoesNotPlayIsSaidAndNotPutInAgain() {
        mem.catalogue[0] = song("new", "Swapped").copy(available = null)
        mem.canReorder = true
        mem.takenAs = { it.copy(available = it.available ?: false) }
        val page = post(form(post(form(scan())).body())).body()
        assertTrue(page, "Mem does not play 1 either" in page && "Trackhop put this one in" in page)
        assertEquals(setOf("keep"), form(page).filterKeys { it.startsWith("e_") }.values.toSet())
        assertFalse("not offered again", "value=\"replace\"" in page)
        assertFalse(form(scan()).filterKeys { it.startsWith("e_") }.values.contains("replace"))
    }
}
