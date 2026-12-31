package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlaylistLimits
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedProvider
import com.xlollx.songport.sync.HandOver
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.ServerSyncs
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * Multi syncs on the server (MultiWeb.kt, ApiMulti.kt, Runner.startGroup): made from the form and
 * the API as the app makes them, one card on the home page, the group's page and its changes, run
 * in the group's order as one batch (by hand and by the schedule), and handed over from a phone.
 */
class MultiSyncWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** A music service in memory: its catalogue, its playlists, and the order its playlists were written in. */
    private class Fake(override val serviceId: String, private val log: MutableList<String>, override var canRemoveTracks: Boolean = true) : MusicProvider {
        /** Someone else's playlists that the user follows. */
        val followed = HashSet<String>()
        val catalogue = ArrayList<Track>()
        val lists = LinkedHashMap<String, MutableList<Track>>()
        override val displayName = serviceId.uppercase()
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth get() = followed.isNotEmpty()
        override val searchParallelism = 1
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, id, t.size, ownedByMe = id !in followed) } }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, playlistId)
        /** A playlist listed only once its latch is open: a slow service. */
        val gate = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CountDownLatch>()
        /** The playlists somebody is reading, held by their latch. */
        val held: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            gate[playlistId]?.let { held += playlistId; it.await(20, java.util.concurrent.TimeUnit.SECONDS) }
            return synchronized(lists) { lists[playlistId]?.filter { it.id !in hidden } } ?: throw IllegalStateException("no playlist $playlistId")
        }
        /** Songs it counts and does not list. */
        val hidden: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { Matcher.normalizeTitle(it.title) == Matcher.normalizeTitle(track.title) }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks }; synchronized(log) { log += "$serviceId+${tracks.size}" } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } }; synchronized(log) { log += "$serviceId-${tracks.size}" } }
        /** Lists it can't read back as the user changed them (likes it doesn't count). */
        val uncounted = HashSet<String>()
        override fun limits(ctx: Env, playlistId: String?) = if (playlistId in uncounted) PlaylistLimits(readBack = Why.LIKES_NOT_COUNTED) else PlaylistLimits.NONE
        fun song(n: Int) = catalogue.first { it.title == "Song $n" }
        fun titles(id: String) = synchronized(lists) { lists[id].orEmpty().map { it.title.removePrefix("Song ").toInt() }.sorted() }
    }

    private val writes = ArrayList<String>()
    private val fa = Fake("fa", writes)
    private val fb = Fake("fb", writes)
    private val fc = Fake("fc", writes)
    private val fd = Fake("fd", writes)
    private val fs = Fake("synology", writes)

    @Before fun start() {
        Features.v2 = true
        installServerConnectors()
        for ((s, p) in listOf(fa to "a", fb to "b", fc to "c", fd to "d")) s.catalogue += (1..12).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000) }
        fa.lists["mix"] = (1..10).map { fa.song(it) }.toMutableList()
        fc.lists["cmix"] = mutableListOf(fc.song(11))
        fd.lists["dmix"] = ArrayList()
        Providers.testDoubles = listOf(fa, fb, fc, fd, fs)
        env = ServerEnv(tmp.newFolder("data"), Strings.english, "http://127.0.0.1")
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() {
        server.stop(0)
        runner.stop()
        // What it runs is in SyncState, which the next test reads too.
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(10_000) { runner.ended() } }
        Providers.testDoubles = emptyList()
        Features.v2 = Features.START
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, body: String, origin: String = base) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", origin)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun api(method: String, path: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun HttpResponse<String>.location() = URLDecoder.decode(headers().firstValue("Location").orElse(""), Charsets.UTF_8)
    private fun HttpResponse<String>.obj() = Json.parseToJsonElement(body()).jsonObject
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun group(): SharedGroup = env.store.data.groups.single { Nway.isGroup(it) }
    private fun members() = Nway.members(env.store.data.jobs, group().id)

    private fun waitRun(id: String) {
        val until = System.currentTimeMillis() + 30_000
        Thread.sleep(100)
        while (runner.isGroupRunning(id) && System.currentTimeMillis() < until) Thread.sleep(50)
        assertFalse("still running", runner.isGroupRunning(id))
    }

    /** "Mix" from fa's mix: fb as an exact copy on a new playlist, fc two-way on its cmix; made from the form, which runs it once. */
    private fun createFromForm(): SharedGroup {
        val form = "src=fa&srcPlaylist=mix&name=Mix&target=fb&pl.fb=&way.fb=exact&target=fc&pl.fc=cmix&way.fc=two_way&every=1440&at=09%3A00"
        val res = post("/multi", form)
        assertEquals(res.body(), 303, res.statusCode())
        val g = group()
        assertTrue(res.location(), res.location().startsWith("/multi/${g.id}?ok="))
        waitRun(g.id)
        return g
    }

    /** What makes a group the same as another, whatever their ids: each sync's sides, ways and link. */
    private fun shape(jobs: List<SyncJob>, groupId: String) = jobs.filter { SharedGroups.sharedSide(it) == groupId }.map { j ->
        fun side(r: PlaylistRef) = if (r.provider == SharedProvider.ID) "hub" else "${r.provider}:${r.playlistId}"
        listOf(side(j.source), side(j.target), j.twoWayRemovals, j.mirrorRemovals, j.linkedJobId != null, j.twin, Timing.interval(j), j.at).joinToString("|")
    }.sorted()

    @Test fun theFormMakesTheGroupAsTheAppDoesAndRunsIt() {
        val g = createFromForm()
        assertEquals("Mix", g.name)
        // A new playlist on fb, named after the multi sync, made when it was created.
        assertTrue(fb.lists.containsKey("Mix"))
        // The same group the engine's own editor makes from the same draft (NwayEdit.create, as the app saves one).
        val other = ServerEnv(tmp.newFolder("other"), Strings.english, "http://127.0.0.1")
        val draft = NwayEdit.Draft("Mix", NwayEdit.Item("fa", "mix", "mix"), listOf(
            NwayEdit.Item("fb", "Mix", "Mix", mode = NwayEdit.Mode.EXACT, asked = true), NwayEdit.Item("fc", "cmix", "cmix", mode = NwayEdit.Mode.TWO_WAY)))
        val twin = NwayEdit.create(other, draft, { Timing.apply(it, 1440, "09:00", emptyList()) })
        assertEquals(shape(other.store.data.jobs, twin.id), shape(env.store.data.jobs, g.id))
        assertEquals(5, env.store.data.jobs.size)
        // The group's own list: its key in the vault and its state file, as the app keeps them.
        assertNotNull(env.tokens.get(SharedGroups.tokenKey(g.id)))
        assertTrue(File(env.dataDir, "shared/${g.id}.json").isFile)
        // The first run reached every playlist: the source's ten songs everywhere, fc's own song back to the source.
        assertEquals((1..11).toList(), fa.titles("mix"))
        assertEquals((1..11).toList(), fb.titles("Mix"))
        assertEquals((1..11).toList(), fc.titles("cmix"))
    }

    @Test fun theApiMakesTheSameGroupAndRefusesWhatCannotBe() {
        val body = """{"name": "Mix", "source": {"service": "fa", "playlist": "mix"}, "targets": [{"service": "fb", "way": "exact"}, {"service": "fc", "playlist": "cmix", "way": "two_way"}], "every": 1440, "at": "09:00"}"""
        val made = api("POST", "multi", body)
        assertEquals(made.body(), 201, made.statusCode())
        val o = made.obj()
        val g = group()
        assertEquals(g.id, o["id"]!!.jsonPrimitive.content)
        assertEquals(listOf("exact", "two_way"), o["targets"]!!.jsonArray.map { it.jsonObject["way"]!!.jsonPrimitive.content })
        val other = ServerEnv(tmp.newFolder("other"), Strings.english, "http://127.0.0.1")
        val twin = NwayEdit.create(other, NwayEdit.Draft("Mix", NwayEdit.Item("fa", "mix", "mix"), listOf(
            NwayEdit.Item("fb", "Mix", "Mix", mode = NwayEdit.Mode.EXACT, asked = true), NwayEdit.Item("fc", "cmix", "cmix", mode = NwayEdit.Mode.TWO_WAY))), { Timing.apply(it, 1440, "09:00", emptyList()) })
        assertEquals(shape(other.store.data.jobs, twin.id), shape(env.store.data.jobs, g.id))
        // Not run by the call unless asked.
        assertTrue(env.store.data.reports.isEmpty())
        assertEquals(1, api("GET", "multi").let { Json.parseToJsonElement(it.body()).jsonArray.size })
        // The same playlist twice, a way that is not one, no targets: refused, nothing made.
        assertEquals(400, api("POST", "multi", """{"source": {"service": "fa", "playlist": "mix"}, "targets": [{"service": "fa", "playlist": "mix"}]}""").statusCode())
        assertEquals(400, api("POST", "multi", """{"source": {"service": "fa", "playlist": "mix"}, "targets": [{"service": "fb", "way": "sideways"}]}""").statusCode())
        assertEquals(400, api("POST", "multi", """{"source": {"service": "fa", "playlist": "mix"}, "targets": []}""").statusCode())
        assertEquals(1, env.store.data.groups.size)
        assertEquals(404, api("GET", "multi/0123456789abcdef").statusCode())
    }

    /** The reason as the pages and the API say it, of the service fe. */
    private fun reason(why: String) = com.xlollx.songport.providers.Why.valueOf(why.uppercase()).text(env, "FE")

    /** 2.5.0: only playlists that can be kept equal are (NwayEdit, the app's rule too): refused with the reason, before anything is made. */
    @Test fun whatAPlaylistCannotDoIsRefusedWithTheReason() {
        val adds = Fake("fe", writes, canRemoveTracks = false)
        adds.catalogue += fa.catalogue; adds.lists["emix"] = ArrayList()
        fd.lists["theirs"] = mutableListOf(fd.song(3)); fd.followed += "theirs"
        Providers.testDoubles = listOf(fa, fb, fc, fd, fs, adds)
        fun multi(source: String, vararg targets: String) = api("POST", "multi", """{"name": "New", "source": $source, "targets": [${targets.joinToString()}]}""")
        val mix = """{"service": "fa", "playlist": "mix"}"""; val theirs = """{"service": "fd", "playlist": "theirs"}"""
        fun refused(res: HttpResponse<String>, why: String) { assertEquals(res.body(), 400, res.statusCode()); assertTrue(res.body(), res.body().contains(reason(why))) }
        refused(multi(mix, """{"service": "fe", "way": "two_way"}"""), "cannot_remove")
        assertFalse("nothing made for a multi sync that is not", adds.lists.containsKey("New"))
        refused(multi("""{"service": "fe", "playlist": "emix"}""", """{"service": "fb", "way": "two_way"}"""), "cannot_remove")
        refused(multi(theirs, """{"service": "fb", "way": "two_way"}"""), "not_yours")
        assertTrue(env.store.data.groups.isEmpty() && !fb.lists.containsKey("New"))
        // What works today goes on: a target that only receives, a copy from someone else's playlist, an exact copy that cannot remove.
        assertEquals(201, multi(mix, """{"service": "fe"}""", """{"service": "fc", "playlist": "cmix", "way": "two_way"}""").statusCode())
        assertEquals(201, multi(theirs, """{"service": "fb"}""").statusCode())
        assertEquals(201, multi(mix, """{"service": "fe", "playlist": "emix", "way": "exact"}""").statusCode())
        // The ways changed later, from the API, the page and the sync itself.
        val g = env.store.data.groups.first()
        val e = Nway.members(env.store.data.jobs, g.id).first { it.playlist.provider == "fe" }.down.id
        val before = env.store.data
        refused(api("PATCH", "multi/${g.id}/targets/$e", """{"way": "two_way"}"""), "cannot_remove")
        refused(api("PATCH", "multi/${g.id}/targets/$e", """{"source": true}"""), "cannot_remove")
        refused(api("PATCH", "syncs/$e", """{"twoWay": true}"""), "cannot_remove")
        assertTrue(post("/multi/${g.id}/way", "member=${enc(e)}&way=two_way").location().contains("err=FE: " + reason("cannot_remove")))
        assertTrue(post("/multi/${g.id}/add", "service=fe&playlist=emix&way=two_way").location().contains("err=FE: " + reason("cannot_remove")))
        assertEquals(before.jobs, env.store.data.jobs)
        // Every playlist main: the ones that can, and the one that cannot is named with the reason.
        val all = post("/multi/${g.id}/allmain", "").location()
        assertTrue(all, all.contains("ok=Saved: Update each other. FE: " + reason("cannot_remove")))
        // The forms offer only what a playlist can do.
        val page = get("/multi/${g.id}").body()
        val row = page.substringAfter("id=\"target-$e\"").substringBefore("class=\"nway-row\"")
        fun off(text: String, way: String) = Regex("value=\"$way\" disabled").containsMatchIn(text)
        assertTrue(row, !off(row, "keep") && off(row, "two_way") && row.contains(Html.h(reason("cannot_remove"))))
        assertTrue(get("/multi/${g.id}/add?service=fe").body().let { !off(it, "keep") && off(it, "two_way") })
        assertFalse("said beside its question only, as nothing is wrong", page.contains("<p class=\"warn\">"))
        // "Add a playlist": it receives, and why it is not among those that can be equal.
        assertTrue(get("/multi/${g.id}/add").body().let { it.contains("Only receive") && it.contains(Html.h(reason("cannot_remove"))) })
    }

    /** "Copy from one" can start from what is only read, a friend's playlist; it can't then be one of the equals, and the page says so before saving. */
    @Test fun aFriendsPlaylistStartsACopyAndIsNeverOneOfTheEquals() {
        fd.lists["theirs"] = mutableListOf(fd.song(3), fd.song(4)); fd.followed += "theirs"
        assertTrue(get("/multi/new?src=fd").body().contains("value=\"theirs\""))
        assertFalse("nothing is written to it", get("/multi/new?kind=equal").body().contains("value=\"theirs\""))
        val made = post("/multi", "src=fd&srcPlaylist=theirs&target=fb&pl.fb=&way.fb=keep&every=1440&at=09%3A00")
        assertTrue(made.location(), made.location().contains("?ok="))
        val g = env.store.data.groups.single(); waitRun(g.id)
        assertEquals(listOf(3, 4), fb.titles("theirs"))
        assertTrue(get("/multi/${g.id}/choice?to=equal").location().contains(reason("not_yours")))
        assertTrue(post("/multi/${g.id}/choice", "to=equal").location().contains("err="))
        // Started from another instead: it can't receive, so it leaves the sync, and that is said.
        val b = Nway.members(env.store.data.jobs, g.id).first { it.playlist.provider == "fb" }.down.id
        assertFalse(get("/multi/${g.id}/start").body().contains("then receives"))
        post("/multi/${g.id}/add", "service=fc&playlist=cmix&way=keep")
        assertTrue(get("/multi/${g.id}/start?member=${enc(b)}").body().contains(env.text("nway_change_removed")))
        assertTrue(post("/multi/${g.id}/start", "member=${enc(b)}").location().contains("?ok="))
        assertEquals(listOf("fb", "fc"), Nway.members(env.store.data.jobs, g.id).map { it.playlist.provider }.sorted())
    }

    /** A multi sync saved by 2.4.6 with a playlist the rule would refuse: the same after the update, and said on its page. */
    @Test fun aMultiSyncSavedBeforeTheRuleStaysAsItIs() {
        // As 2.4.6 took it: nobody asked then.
        val adds = Fake("fe", writes)
        adds.catalogue += fa.catalogue; adds.lists["emix"] = mutableListOf(fa.song(5))
        Providers.testDoubles = listOf(fa, fb, fc, fd, fs, adds)
        val g = createFromForm()
        env.store.update { Nway.withMember(it, g, PlaylistRef("fe", "emix", "emix"), main = true, downId = "e-down", upId = "e-up") }
        adds.canRemoveTracks = false
        val page = get("/multi/${g.id}").body()
        assertTrue(page, page.contains("FE: " + Html.h(reason("cannot_remove"))))
        // Its name, another target's way, its own way saved as it is: nothing is refused.
        val fb = members().first { it.playlist.provider == "fb" }.down.id
        assertEquals(200, api("PATCH", "multi/${g.id}/targets/$fb", """{"way": "keep"}""").statusCode())
        assertEquals(200, api("PATCH", "multi/${g.id}/targets/e-down", """{"way": "two_way"}""").statusCode())
        assertFalse(post("/multi/${g.id}/schedule", "name=Other&every=360&at=07%3A00").location().contains("err="))
        assertEquals(NwayEdit.Mode.TWO_WAY, NwayEdit.modeOf(members().first { it.down.id == "e-down" }))
        assertEquals("e-up", env.store.job("e-down")!!.linkedJobId)
    }

    @Test fun theHomePageShowsOneCardWithTheTargetsFiguresOnly() {
        env.store.upsertJob(SyncJob("classic", "Classic", PlaylistRef("fa", "mix", "mix"), PlaylistRef("fd", "dmix", "dmix")))
        val g = createFromForm()
        val home = get("/").body()
        assertEquals(home, 1, Regex("id=\"multi-${g.id}\"").findAll(home).count())
        // None of its syncs as cards of their own; the classic sync is there.
        for (m in members()) assertFalse(home.contains("id=\"sync-${m.down.id}\""))
        assertTrue(home.contains("id=\"sync-classic\""))
        assertTrue(home, home.contains("2 syncs"))
        assertTrue(home.contains("Mix</b> <span class=\"muted\">· multi sync</span>"))
        assertTrue(home, home.contains("2 equal playlists, 1 that receives") && home.contains("⇄") && home.contains("→"))
        // Added on the playlists only: fb got 11, fc 10, fa fc's one song back = 22; the 11 into the group's own list are not counted.
        assertTrue(home, home.contains(">+11 songs added on 3 services<") && home.contains(">0 removed<") && home.contains(">0 not found<") && home.contains(">11 songs<"))
        assertTrue(home.contains("href=\"/multi/${g.id}/added\"") && home.contains("action=\"/multi/${g.id}/run\"") && home.contains(">Sync now<") && home.contains(">Open<"))
        // A member's own page leads to the group's.
        assertEquals("/multi/${g.id}", get("/syncs/${members()[1].down.id}").location())
    }

    @Test fun theGroupPageSaysWhatHappensToEachPlaylistAndChangesIt() {
        val g = createFromForm()
        val page = get("/multi/${g.id}").body()
        assertTrue(page, page.contains("<h3>Update each other <span class=\"badge\">2</span> <span class=\"muted\">· 11 songs</span></h3>") && page.contains("<h3>Only receive"))
        assertTrue(page, page.contains("<b>FB</b> <span class=\"muted\">· exact copy</span><br><span class=\"nway-state\">") && page.contains("· 11 songs</span>") && page.contains("<b>FC</b><br><span class=\"muted\">cmix</span>"))
        assertTrue(page.contains("If you change something in this playlist?") && page.contains("It reaches all the others") && page.contains("It stays only here") && page.contains("It goes back like the others"))
        assertTrue(page.contains(">+ Add a playlist<") && page.contains(">Change playlist<") && page.contains(">Remove from this sync<"))
        assertFalse("no word of the classic sync", Regex("(?i)\\b(source|targets?)\\b").containsMatchIn(page.substringAfter("<main").substringBefore("</main>").replace(Regex("<[^>]*>"), "")))
        assertTrue(page.contains("action=\"/multi/${g.id}/schedule\""))
        val fbDown = members().first { it.playlist.provider == "fb" }.down.id
        // fb from an exact copy to keeping its additions.
        val way = post("/multi/${g.id}/way", "member=${enc(fbDown)}&way=keep")
        assertEquals("/multi/${g.id}?ok=Saved: keeps your additions.", way.location())
        assertEquals(NwayEdit.Mode.KEEP, NwayEdit.modeOf(members().first { it.down.id == fbDown }))
        // The same through the API, back to an exact copy.
        assertEquals(200, api("PATCH", "multi/${g.id}/targets/$fbDown", """{"way": "exact"}""").statusCode())
        assertEquals(NwayEdit.Mode.EXACT, NwayEdit.modeOf(members().first { it.down.id == fbDown }))
        // The schedule: every sync of the group on the same timing, paused together.
        post("/multi/${g.id}/schedule", "name=Road+trip&every=360&at=07%3A00&paused=on")
        assertEquals("Road trip", group().name)
        assertTrue(Nway.jobsOf(env.store.data, g.id).all { Timing.interval(it) == 360 && !it.enabled })
    }

    private fun ways() = members().associate { it.playlist.provider to if (it.main) "gives" else if (it.keepMine) "keep" else "exact" }

    @Test fun theChoiceAtTheTopSaysWhatItBringsBeforeItIsSaved() {
        val g = createFromForm()
        val page = get("/multi/${g.id}").body()
        assertTrue(page, page.contains("Keep them equal</b>") && page.contains("href=\"/multi/${g.id}/choice?to=one\""))
        // To "Copy from one": said first, and nothing is changed by looking.
        val before = env.store.data.jobs
        val ask = get("/multi/${g.id}/choice?to=one").body()
        assertTrue(ask, ask.contains("updates all the others → keeps your additions") && ask.contains("no longer reaches the others") && ask.contains(">Save<"))
        assertEquals(before, env.store.data.jobs)
        assertEquals("/multi/${g.id}?ok=Saved.", post("/multi/${g.id}/choice", "to=one").location())
        // The exact copy goes on as it was.
        assertEquals(mapOf("fa" to "gives", "fb" to "exact", "fc" to "keep"), ways())
        assertTrue(get("/multi/${g.id}").body().let { it.contains("<h3>Starts here") && it.contains("<h3>Receive") && it.contains("From FA to 2 playlists") })
        // Where it starts: one of its own, trading places with the old one (the app's "Already in this sync").
        val start = get("/multi/${g.id}/start").body()
        assertTrue(start, start.contains("Already in this sync") && start.contains("<b>cmix</b>") && start.contains("FA then receives, and keeps your additions."))
        val fc = members().first { it.playlist.provider == "fc" }.down.id
        assertTrue(get("/multi/${g.id}/start?member=${enc(fc)}").body().contains("The sync starts here"))
        post("/multi/${g.id}/start", "member=${enc(fc)}")
        assertEquals(mapOf("fc" to "gives", "fb" to "exact", "fa" to "keep"), ways())
        // Back to "Keep them equal", all of them: their songs are merged, and that is said.
        assertTrue(get("/multi/${g.id}/choice?to=equal").body().contains("a song you removed in the past can come back"))
        post("/multi/${g.id}/choice", "to=equal")
        assertEquals(setOf("gives"), ways().values.toSet())
        assertTrue(get("/").body().contains("3 playlists always equal"))
    }

    /** Likes a service doesn't count are offered apart, to receive only, with the rule's reason, and never made equal. */
    @Test fun likesNotCountedAreNotOfferedAmongTheEquals() {
        val g = createFromForm()
        fd.lists["likes"] = ArrayList(); fd.uncounted += "likes"
        val why = "these Liked songs can give or receive, not be kept equal"
        val both = get("/multi/${g.id}/add?service=fd").body()
        // A phone's list has them, with why; the question about them then has only the answers they can take.
        val phone = both.substringAfter("class=\"pl-list\"").substringBefore("</form>")
        assertTrue(phone, phone.substringAfter("name=\"playlist\" value=\"likes\"").substringBefore("</button>").contains(why))
        val asked = get("/multi/${g.id}/add?service=fd&playlist=likes").body()
        assertTrue(asked, Regex("value=\"two_way\"[^>]* disabled").containsMatchIn(asked) && asked.contains("value=\"keep\" checked"))
        val page = both.substringAfter("<form method=\"post\"")
        assertTrue(page, page.substringAfter("<optgroup label=\"Only receive\">").substringBefore("</optgroup>").contains("value=\"likes\""))
        assertFalse(page, page.substringBefore("<optgroup").contains("value=\"likes\"")); assertTrue(page, page.contains(why))
        val refused = post("/multi/${g.id}/add", "service=fd&playlist=likes&way=two_way").location()
        assertTrue(refused, refused.contains("err=") && java.net.URLDecoder.decode(refused, "UTF-8").contains(why))
        assertEquals(3, members().size)
        assertTrue(post("/multi/${g.id}/add", "service=fd&playlist=likes&way=keep").location().contains("ok="))
    }

    /** Preview, as in the app's editor: what the first sync does on each playlist, counted from what is there; nothing is made until Create and sync. */
    @Test fun aNewMultiSyncIsPreviewedFirst() {
        fa.lists["mix"] = (1..4).map { fa.song(it) }.toMutableList(); fb.lists["bmix"] = (3..5).map { fb.song(it) }.toMutableList()
        fun preview(form: String): String {
            val at = post("/multi", "$form&see=1").location()
            assertTrue(at, at.startsWith("/tools/task/"))
            repeat(100) { get(at).body().let { if ("What happens at the first sync" in it && "nway-block" in it) return it }; Thread.sleep(50) }
            throw AssertionError(get(at).body())
        }
        assertTrue("name=\"see\" value=\"1\"" in get("/multi/new?src=fa").body())
        val one = preview("src=fa&srcPlaylist=mix&name=Mix&target=fb&pl.fb=bmix&way.fb=exact&target=fd&pl.fd=&way.fd=keep&every=1440&at=09%3A00")
        assertTrue(one, "stays as it is: the others get its 4 tracks" in one && "becomes an exact copy: 4 tracks, 1 of its own removed" in one && "new playlist with 4 tracks" in one)
        assertTrue(env.store.data.groups.isEmpty() && env.store.data.jobs.isEmpty())
        for (field in listOf("name=\"target\" value=\"fb\"", "name=\"way.fb\" value=\"exact\"", "name=\"at\" value=\"09:00\"")) assertTrue(field, field in one)
        assertTrue("the button itself is not sent on", "name=\"see\"" !in one)
        val equal = preview("kind=equal&name=Mix&target=fa&pl.fa=mix&way.fa=two_way&target=fb&pl.fb=bmix&way.fb=two_way&every=1440&at=09%3A00")
        assertTrue(equal, "Their songs are merged: +1 on" in equal && "+2 on" in equal)
        // What cannot be made says why in the form, as the save does.
        assertTrue("err=" in post("/multi", "src=fa&srcPlaylist=mix&name=Mix&see=1").location())
    }

    /** An exact copy of a playlist that exists is asked first on every way to it, as in the app; a new one loses nothing. */
    @Test fun anExactCopyOfAPlaylistWithSongsIsAskedFirst() {
        fb.lists["bmix"] = (1..5).map { fb.song(it) }.toMutableList(); fd.lists["dmix"] = mutableListOf(fd.song(3)); fd.lists["other"] = mutableListOf(fd.song(4))
        val lost = "the songs that are only in this playlist are removed from it"
        fun asked(res: HttpResponse<String>) { assertEquals(res.body(), 200, res.statusCode()); assertTrue(res.body(), res.body().contains(lost) && res.body().contains("name=\"exactOk\" value=\"yes\"") && res.body().contains("class=\"danger\"")) }
        // Made with one: nothing exists before the answer, and the form comes back whole.
        val form = "src=fa&srcPlaylist=mix&name=Mix&target=fb&pl.fb=bmix&way.fb=exact&target=fc&pl.fc=cmix&way.fc=keep&every=1440&at=09%3A00"
        val ask = post("/multi", form); asked(ask)
        assertTrue(env.store.data.groups.isEmpty() && env.store.data.jobs.isEmpty())
        for (field in listOf("name=\"target\" value=\"fb\"", "name=\"target\" value=\"fc\"", "name=\"pl.fc\" value=\"cmix\"", "name=\"way.fb\" value=\"exact\"", "name=\"at\" value=\"09:00\"")) assertTrue(field, ask.body().contains(field))
        assertEquals(303, post("/multi", "$form&exactOk=yes").statusCode())
        val g = group(); waitRun(g.id)
        assertEquals(mapOf("fa" to "gives", "fb" to "exact", "fc" to "keep"), ways())
        // One more, and another playlist in the place of one that is exact.
        asked(post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=exact")); assertEquals(3, members().size)
        assertTrue(post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=exact&exactOk=yes").location().contains("ok="))
        val fdDown = members().first { it.playlist.provider == "fd" }.down.id
        asked(post("/multi/${g.id}/change", "member=${enc(fdDown)}&service=fd&playlist=other"))
        assertTrue(members().any { it.playlist.playlistId == "dmix" })
        assertTrue(post("/multi/${g.id}/change", "member=${enc(fdDown)}&service=fd&playlist=other&exactOk=yes").location().contains("ok="))
        assertTrue(members().any { it.playlist.playlistId == "other" })
        // Asked and agreed each time: none of them waits for anything more.
        assertTrue(members().none { it.down.unconfirmedExact })
        // One that keeps the user's additions is not asked, nor a new one, which has nothing to lose.
        assertEquals(303, post("/multi/${g.id}/remove", "member=${enc(members().first { it.playlist.provider == "fd" }.down.id)}").statusCode())
        assertEquals(303, post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=keep").statusCode())
        assertEquals(303, post("/multi/${g.id}/remove", "member=${enc(members().first { it.playlist.provider == "fd" }.down.id)}").statusCode())
        assertEquals(303, post("/multi/${g.id}/add", "service=fd&playlist=&way=exact").statusCode())
        assertFalse(get("/multi/${g.id}").body().contains("To confirm"))
    }

    /** Songs that a playlist counts no more in full may be hidden or taken out: the card and the page lead to them until that is settled, not only until the next run. */
    @Test fun songsInDoubtKeepTheirWayToTheList() {
        val g = createFromForm()
        val up = members().single { it.playlist.provider == "fa" }.up!!.id
        val to = "/syncs/$up/removals"
        fun pages() = listOf(get("/").body(), get("/multi/${g.id}").body())
        fun run() { post("/multi/${g.id}/run", ""); waitRun(g.id) }
        for (page in pages()) assertFalse(page.contains(to))
        // One video made private, one song taken out: which is which cannot be told.
        fa.hidden += "a2"; synchronized(fa.lists) { fa.lists["mix"]!!.removeAll { it.id == "a3" } }
        run()
        for (page in pages()) assertTrue(page, page.contains(to) && page.contains("so these may be songs that it hides"))
        repeat(2) {
            run()
            assertEquals("nothing is held on its count any more", 0, env.store.report(env.store.job(up)!!.lastReportId!!)!!.heldBack)
            for (page in pages()) assertTrue("run $it: $page", page.contains("href=\"$to\"") && page.contains(">To confirm<") && page.contains("so these may be songs that it hides"))
        }
        assertEquals("still everywhere", (1..11).toList(), fc.titles("cmix"))
        val list = get(to).body()
        assertTrue(list, list.contains("Song 2<") && list.contains("Song 3<") && list.contains("Remove these 2 tracks"))
        // Settled: this is how the playlist is, and nobody is asked for ever.
        val open = env.store.data.pairStates
        env.store.update { d -> d.copy(pairStates = d.pairStates.mapValues { (_, s) -> s.copy(hidden = s.hidden.copy(songs = s.hidden.songs.mapValues { it.value.copy(why = com.xlollx.songport.sync.HiddenSongs.Why.SETTLED) })) }) }
        for (page in pages()) assertFalse(page, page.contains(to))
        env.store.update { it.copy(pairStates = open) }
        // The yes on the list lets them go, and the way there goes too.
        post(to, Regex("name=\"id\" value=\"([^\"]+)\"").findAll(list).joinToString("&") { "id=" + enc(it.groupValues[1]) } + "&confirm=on")
        waitUntil("the songs let go", { env.store.data.pairStates.toString() }) { env.store.data.pairStates.values.none { "a2" in it.links || "a3" in it.links } && !runner.isRunning(up) }
        for (page in pages()) assertFalse("at once: $page", page.contains(to))
        run()
        assertEquals((1..11).toList() - setOf(2, 3), fc.titles("cmix"))
        for (page in pages()) assertFalse(page, page.contains(to))
    }

    /** A form that comes without the page's question was not asked: the copy is taken, and its own songs wait, seen on the card, until a yes. */
    @Test fun anExactCopyThePageDidNotAskAboutWaitsAndTheCardSaysIt() {
        assertEquals(303, post("/multi", "src=fa&srcPlaylist=mix&name=Mix&target=fc&pl.fc=cmix&way.fc=keep&target=fd&pl.fd=dmix&way.fd=keep&every=1440&at=09%3A00").statusCode())
        val g = group(); waitRun(g.id)
        assertTrue("its own song", 11 in fc.titles("cmix") && 11 !in fa.titles("mix"))
        val down = members().single { it.playlist.provider == "fc" }.down.id
        fun unconfirmed() = api("GET", "multi/${g.id}").obj()["targets"]!!.jsonArray.map { it.jsonObject }.single { it["service"]!!.jsonPrimitive.content == "fc" }["unconfirmed"]!!.jsonPrimitive.content == "true"
        fun way(to: String) = assertTrue(post("/multi/${g.id}/way", "member=${enc(down)}&way=$to").location().contains("ok="))
        way("exact"); assertTrue("not asked", unconfirmed())
        // There and back, twice: still nobody has said yes.
        way("keep"); assertFalse(unconfirmed())
        way("exact"); assertTrue(unconfirmed())
        way("exact"); assertTrue(unconfirmed())
        val to = "/syncs/$down/removals"
        for (page in listOf(get("/").body(), get("/multi/${g.id}").body())) assertTrue(page, page.contains("href=\"$to\"") && page.contains(">To confirm<") && page.contains("stay here until you say they may go"))
        assertEquals(to, get("/multi/${g.id}/way?member=${enc(down)}&way=exact").location())
        // A run holds them, and the card gives its reason, with the way to the songs.
        post("/multi/${g.id}/run", ""); waitRun(g.id)
        assertEquals((1..11).toList(), fc.titles("cmix"))
        val card = get("/").body()
        assertTrue(card, card.contains("To confirm") && card.contains("This playlist is now an exact copy, so they would go") && card.contains(to))
        val list = get(to).body()
        assertTrue(list, list.contains("Song 11") && list.contains("Remove these 1 tracks"))
        val ids = Regex("name=\"id\" value=\"([^\"]+)\"").findAll(list).joinToString("&") { "id=" + enc(it.groupValues[1]) }
        post(to, "$ids&confirm=on")
        waitUntil("confirmed", { fc.titles("cmix").toString() }) { fc.titles("cmix") == (1..10).toList() && !unconfirmed() }
        waitRun(g.id) // the run that removed them has more to do after that, and a sync at work is not changed
        assertFalse(get("/").body().contains("To confirm"))
        // Not asked again, but nothing is only there any more: the page that lists the songs says so calmly.
        way("keep"); way("exact"); assertTrue(unconfirmed())
        get(to).body().let { assertTrue(it, it.contains("Nothing to confirm here now.") && !it.contains("name=\"exactOk\"")) }
        // A playlist that always counts more than it lists may have songs of its own for ever: no run confirms it, so that page asks too.
        synchronized(fc.lists) { fc.lists["cmix"]!! += Track("file", "A file of the computer", listOf("Band"), "", 200_000) }; fc.hidden += "file"
        repeat(2) { post("/multi/${g.id}/run", ""); waitRun(g.id) }
        assertTrue(unconfirmed())
        val asks = get(to).body()
        assertTrue(asks, !asks.contains("Nothing to confirm here now.") && asks.contains("FC counts 11 songs and lists 10, so Trackhop can") && asks.contains("the songs that are only in this playlist are removed from it") && asks.contains("action=\"/multi/${g.id}/way\"") && asks.contains("name=\"exactOk\" value=\"yes\""))
        assertTrue(post("/multi/${g.id}/way", "member=${enc(down)}&way=exact&exactOk=yes").location().contains("ok="))
        assertFalse(unconfirmed())
        for (page in listOf("/", "/multi/${g.id}")) assertFalse(get(page).body().contains("To confirm"))
        way("keep"); way("exact"); assertTrue(unconfirmed())
        // Asked by the page, with its yes: nothing waits.
        way("keep")
        val ask = get("/multi/${g.id}/way?member=${enc(down)}&way=exact").body()
        assertTrue(ask, ask.contains("name=\"exactOk\" value=\"yes\""))
        assertTrue(post("/multi/${g.id}/way", "member=${enc(down)}&way=exact&exactOk=yes").location().contains("ok="))
        assertFalse(unconfirmed())
    }

    @Test fun anAnswerSaysWhatItBringsAndEqualsLeftWithOneAreCopiedFromIt() {
        val g = createFromForm()
        val fc = members().first { it.playlist.provider == "fc" }.down.id
        val fa = members().first { it.playlist.provider == "fa" }.down.id
        val ask = get("/multi/${g.id}/way?member=${enc(fc)}&way=exact").body()
        assertTrue(ask, ask.contains("updates all the others → exact copy") && ask.contains("the songs that are only in this playlist are removed from it"))
        assertEquals("gives", ways()["fc"])
        // Any of the equals can stop giving, the first one too.
        post("/multi/${g.id}/way", "member=${enc(fa)}&way=keep")
        assertEquals(mapOf("fc" to "gives", "fb" to "exact", "fa" to "keep"), ways())
        // The last one that gives stays: without it nothing would change any more.
        assertTrue(post("/multi/${g.id}/remove", "member=${enc(fc)}").location().contains("err="))
        assertEquals(3, members().size)
    }

    @Test fun aPlaylistIsChangedForAnotherThatDoesTheSame() {
        val g = createFromForm()
        val fb = members().first { it.playlist.provider == "fb" }.down.id
        assertTrue(get("/multi/${g.id}/change?member=${enc(fb)}").body().contains("service=fd"))
        assertTrue(get("/multi/${g.id}/change?member=${enc(fb)}&service=fd").body().contains("<option value=\"dmix\">"))
        // It takes the place of an exact copy: what only it has goes, so the page asks first.
        val ask = post("/multi/${g.id}/change", "member=${enc(fb)}&service=fd&playlist=dmix").body()
        assertTrue(ask, ask.contains("dmix") && ask.contains("name=\"exactOk\" value=\"yes\"") && "fd" !in ways())
        assertTrue(post("/multi/${g.id}/change", "member=${enc(fb)}&service=fd&playlist=dmix&exactOk=yes").location().contains("?ok="))
        assertEquals(mapOf("fa" to "gives", "fc" to "gives", "fd" to "exact"), ways())
        assertEquals("dmix", members().first { it.playlist.provider == "fd" }.playlist.playlistId)
    }

    @Test fun keptEqualFromTheForm() {
        val page = get("/multi/new?kind=equal").body()
        assertTrue(page, page.contains("Update each other") && page.contains("songs are merged") && !page.contains("name=\"src\""))
        // One alone is nothing to keep equal, and two new ones have nothing to give.
        assertTrue(post("/multi", "kind=equal&target=fa&pl.fa=mix&way.fa=two_way").location().contains("At least two playlists must update each other"))
        assertTrue(post("/multi", "kind=equal&target=fa&pl.fa=&way.fa=two_way&target=fb&pl.fb=&way.fb=two_way").location().contains("A new playlist is empty"))
        assertTrue(env.store.data.groups.isEmpty())
        val made = post("/multi", "kind=equal&target=fb&pl.fb=&way.fb=two_way&target=fc&pl.fc=cmix&way.fc=two_way&target=fd&pl.fd=dmix&way.fd=keep&every=1440&at=09%3A00")
        assertTrue(made.location(), made.location().startsWith("/multi/${group().id}?ok="))
        waitRun(group().id)
        assertEquals("cmix", group().name)
        assertEquals(mapOf("fc" to "gives", "fb" to "gives", "fd" to "keep"), ways())
        assertEquals(listOf(11), fb.titles("cmix"))
    }

    @Test fun theOldFormsAllMainStillWorks() {
        val g = createFromForm()
        val res = post("/multi/${g.id}/allmain", "")
        assertTrue(res.location(), res.location().contains("ok="))
        assertTrue(members().drop(1).all { NwayEdit.modeOf(it) == NwayEdit.Mode.TWO_WAY })
    }

    @Test fun synologyAsATargetNeedsTheAcknowledgment() {
        val g = createFromForm()
        fs.lists["pl"] = ArrayList()
        assertTrue(get("/multi/${g.id}/add?service=synology").body().contains("name=\"synologyAck\" required"))
        assertTrue(get("/multi/${g.id}/add?service=fd").body().let { !it.contains("synologyAck") })
        assertTrue(get("/multi/new?src=fa").body().contains("name=\"synologyAck\""))
        val no = post("/multi/${g.id}/add", "service=synology&playlist=pl&way=keep")
        assertTrue(no.location(), no.location().contains("err="))
        assertFalse(members().any { it.playlist.provider == "synology" })
        val yes = post("/multi/${g.id}/add", "service=synology&playlist=pl&way=keep&synologyAck=on")
        assertTrue(yes.location(), yes.location().contains("ok="))
        assertTrue(members().any { it.playlist.provider == "synology" })
        val before = env.store.data.groups.size
        val form = "src=fa&srcPlaylist=mix&name=Two&target=synology&pl.synology=pl&way.synology=keep&every=1440&at=09%3A00"
        assertTrue(post("/multi", form).location().contains("err="))
        assertEquals(before, env.store.data.groups.size)
    }

    @Test fun aTargetIsAddedAndRemovedWithAConfirmation() {
        val g = createFromForm()
        val services = get("/multi/${g.id}/add").body()
        assertTrue(services, services.contains("Can be kept equal") && services.contains("/add?service=fd\"") && services.contains("Can’t be used here") && services.contains("A friend’s playlist"))
        val form = get("/multi/${g.id}/add?service=fd").body()
        assertTrue(form, form.contains("New playlist: Mix") && form.contains("<option value=\"dmix\">"))
        val add = post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=keep")
        assertTrue(add.location(), add.location().startsWith("/multi/${g.id}?ok="))
        val fdM = members().first { it.playlist.provider == "fd" }
        assertEquals(NwayEdit.Mode.KEEP, NwayEdit.modeOf(fdM))
        // It runs with the group: its timing is the group's.
        assertEquals(Timing.interval(members()[0].down), Timing.interval(fdM.down))
        // The same playlist again: refused.
        assertTrue(post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=keep").location().contains("err=This playlist is already in the multi sync."))
        // Removing asks first, on a page of its own, then removes it; the playlist stays.
        val ask = get("/multi/${g.id}/remove?member=${enc(fdM.down.id)}").body()
        assertTrue(ask, ask.contains("Remove FD from Mix?") && ask.contains(">Remove from this sync<") && ask.contains("method=\"post\""))
        assertTrue(members().any { it.playlist.provider == "fd" })
        post("/multi/${g.id}/remove", "member=${enc(fdM.down.id)}")
        assertFalse(members().any { it.playlist.provider == "fd" })
        assertTrue(fd.lists.containsKey("dmix"))
        // Through the API: a new playlist on fd, then removed.
        val added = api("POST", "multi/${g.id}/targets", """{"service": "fd", "way": "exact"}""")
        assertEquals(added.body(), 201, added.statusCode())
        assertTrue(fd.lists.containsKey("Mix"))
        val id = members().first { it.playlist.provider == "fd" }.down.id
        assertEquals(200, api("DELETE", "multi/${g.id}/targets/$id").statusCode())
        assertEquals(5, env.store.data.jobs.size)
    }

    @Test fun syncNowRunsTheGroupInItsOrderAsOneBatch() {
        val g = createFromForm()
        val order = Nway.order(env, g, manual = true).map { it.id }
        val before = env.store.data.reports.map { it.id }.toSet()
        assertEquals(303, post("/multi/${g.id}/run", "").statusCode())
        waitRun(g.id)
        // The reports, newest first: read backwards, the order they ended in.
        val ran = env.store.data.reports.filter { it.id !in before }.reversed().map { it.jobId }
        assertEquals(order.sorted(), ran.sorted())
        // Every two-way playlist's sync into the group's list first, in their order, then the list into every playlist (side by side).
        val ups = members().mapNotNull { it.up?.id }
        assertEquals(ups, ran.take(ups.size))
        // Through the API too.
        assertEquals(202, api("POST", "multi/${g.id}/run").statusCode())
        waitRun(g.id)
    }

    private fun waitUntil(what: String, seen: () -> String = { "" }, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!cond()) { assertTrue("waited for: $what ${seen()}", System.currentTimeMillis() < until); Thread.sleep(20) }
    }

    /** Several targets at work at once: the pages and the API say all of them, another sync finds its place, and Stop reaches each. */
    @Test fun targetsRunSideBySideAndEverythingSaysSo() {
        val g = createFromForm()
        fd.lists["dmix"] = ArrayList(); fc.lists["alone"] = ArrayList()
        post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=exact&exactOk=yes")
        val down = members().associate { it.playlist.provider to it.down.id }
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            // fb and fd answer when told to; the source and fc at once.
            fb.gate["Mix"] = gate; fd.gate["dmix"] = gate
            assertEquals(303, post("/multi/${g.id}/run", "").statusCode())
            waitUntil("only the two slow ones left, at work together") { runner.groupBatch(g.id)?.left?.toSet() == setOf(down["fb"], down["fd"]) && down["fd"]!! in SyncState.running.value }
            val page = get("/multi/${g.id}").body()
            assertEquals(page, 2, Regex("data-phase=\"now\"").findAll(page).count())
            assertTrue(page, page.contains("Syncing FB, FD · 3 of 4"))
            assertEquals(listOf("now", "done", "now"), api("GET", "multi/${g.id}").obj()["targets"]!!.jsonArray.map { it.jsonObject["phase"]!!.jsonPrimitive.content })
            // A sync by itself (to a service that answers: the copy made before it reads the whole of it) has its place at once: the group holds one, whatever it runs.
            env.store.upsertJob(SyncJob("classic", "Classic", PlaylistRef("fa", "mix", "mix"), PlaylistRef("fc", "alone", "alone")))
            runner.start(env.store.job("classic")!!)
            waitUntil("the classic sync through", { "${fc.titles("alone")}, ${env.store.data.reports.firstOrNull { it.jobId == "classic" }}" }) { fc.titles("alone") == (1..11).toList() }
            assertTrue(runner.isGroupRunning(g.id))
            assertEquals(303, post("/multi/${g.id}/stop", "").statusCode())
            assertEquals("the stop reaches both", setOf(down["fb"], down["fd"]), SyncState.stopping.value)
        } finally { gate.countDown() }
        waitRun(g.id)
    }

    /** Stop on a multi sync: the targets at work stop, the ones that wait never start, nobody is told of a failure of theirs, and the next run is whole. */
    @Test fun stopEndsTheWholeRunAndTheNextOneGoesOnAsUsual() {
        val g = createFromForm()
        val down = members().associate { it.playlist.provider to it.down.id }
        env.store.update { d -> NwayEdit.scheduled(d, g.id, null, com.xlollx.songport.sync.Schedules.spec(60, null, emptyList())) }
        synchronized(fa.lists) { fa.lists["mix"]!! += fa.song(12) }
        val before = env.store.data.reports.map { it.id }.toSet()
        fun fresh() = env.store.data.reports.filter { it.id !in before }
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            // The first thing the run does is to read the two-way target's changes: the others wait for it.
            fc.gate["cmix"] = gate
            assertEquals(303, post("/multi/${g.id}/run", "").statusCode())
            waitUntil("the first at work, held by its service") { "cmix" in fc.held }
            assertEquals(303, post("/multi/${g.id}/stop", "").statusCode())
            assertEquals(303, post("/multi/${g.id}/stop", "").statusCode())
            // Its schedule fires while the stop is under way.
            kotlinx.coroutines.runBlocking { runner.tick(System.currentTimeMillis()) }
        } finally { gate.countDown() }
        waitRun(g.id)
        kotlinx.coroutines.runBlocking { runner.tick(System.currentTimeMillis()) }
        Thread.sleep(300)
        assertFalse("not started again by its schedule", runner.isGroupRunning(g.id))
        assertEquals("fb was never written", (1..11).toList(), fb.titles("Mix"))
        val never = fresh().filter { it.jobId == down["fb"] }
        assertEquals("one line in its history", 1, never.size)
        assertTrue(never.single().stopped && never.single().ok)
        val run = api("GET", "syncs/${down["fb"]}/runs").obj()["runs"]!!.jsonArray.first().jsonObject
        assertEquals("true true", run["stopped"]!!.jsonPrimitive.content + " " + run["ok"]!!.jsonPrimitive.content)
        // By the first at work, or by its own words when the stop came between that one's end and the next one's start.
        assertTrue("its page says the run was stopped", get("/multi/${g.id}").body().substringAfter("Last runs").contains(Strings.english.text("sync_stopped")))
        assertTrue(env.store.data.jobs.all { it.enabled })
        fc.gate.clear()
        // Later, by its schedule: as usual.
        kotlinx.coroutines.runBlocking { runner.tick(System.currentTimeMillis() + 61 * 60_000L) }
        waitRun(g.id)
        assertEquals((1..12).toList(), fb.titles("Mix"))
    }

    /** Pause on a multi sync: the playlist at work waits, the next ones start paused, and Resume lets the whole go on. */
    @Test fun pauseHoldsTheWholeRunUntilItIsResumed() {
        val g = createFromForm()
        synchronized(fa.lists) { fa.lists["mix"]!! += fa.song(12) }
        assertEquals("nothing runs", 409, api("POST", "multi/${g.id}/pause").statusCode())
        assertEquals(404, api("POST", "multi/nope/pause").statusCode())
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            fc.gate["cmix"] = gate
            assertEquals(303, post("/multi/${g.id}/run", "").statusCode())
            waitUntil("the first at work, held by its service") { "cmix" in fc.held }
            assertEquals(false, api("GET", "multi/${g.id}").obj()["paused"]!!.jsonPrimitive.content.toBoolean())
            get("/multi/${g.id}").body().let { assertTrue(it, "/multi/${g.id}/pause\"" in it && "/multi/${g.id}/resume\"" !in it) }
            assertEquals("a link pauses nothing", 303, get("/multi/${g.id}/pause").statusCode())
            assertFalse(runner.isGroupPaused(g.id))
            assertEquals(303, post("/multi/${g.id}/pause", "").statusCode())
            get("/multi/${g.id}").body().let { assertTrue(it, "/multi/${g.id}/resume\"" in it && "/multi/${g.id}/pause\"" !in it && "Resume goes on from here" in it) }
            get("/").body().let { assertTrue(it, "Paused · " in it && "Syncing FC" !in it) }
        } finally { gate.countDown() }
        waitUntil("held by the pause") { SyncState.parked.value.isNotEmpty() }
        Thread.sleep(300)
        assertTrue(runner.isGroupRunning(g.id))
        assertEquals("nothing is written meanwhile", (1..11).toList(), fb.titles("Mix"))
        assertEquals("true", api("GET", "multi/${g.id}").obj()["paused"]!!.jsonPrimitive.content)
        cli("multi", "resume", "Mix").let { (code, out, err) -> assertTrue(out + err, code == 0 && "Running again" in out) }
        waitRun(g.id)
        assertEquals((1..12).toList(), fb.titles("Mix"))
        cli("multi", "pause", "Mix").let { (code, out, err) -> assertTrue(out + err, code != 0 && "Mix is not running." in err) }
    }

    /** The API and the command line: the whole multi sync, or, asked for one sync by its id, that one only. */
    @Test fun theApiStopsTheWholeOrOneSync() {
        val g = createFromForm()
        fd.lists["dmix"] = ArrayList()
        post("/multi/${g.id}/add", "service=fd&playlist=dmix&way=exact&exactOk=yes")
        waitRun(g.id)
        val down = members().associate { it.playlist.provider to it.down.id }
        assertEquals("nothing runs", 409, api("POST", "multi/${g.id}/stop").statusCode())
        assertEquals(404, api("POST", "multi/nope/stop").statusCode())
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            fb.gate["Mix"] = gate; fd.gate["dmix"] = gate
            assertEquals(202, api("POST", "multi/${g.id}/run").statusCode())
            // Held by their services, not only started: one stopped before that ends at once, and is no longer "stopping".
            waitUntil("two at work") { "Mix" in fb.held && "dmix" in fd.held }
            assertEquals(200, api("POST", "syncs/${down["fb"]}/stop").statusCode())
            assertEquals("that one only", setOf(down["fb"]), SyncState.stopping.value)
            assertFalse(runner.groupBatch(g.id)!!.stopped)
            val res = api("POST", "multi/${g.id}/stop")
            assertEquals(res.body(), 200, res.statusCode())
            // The command line, by its name: asked again while it stops, nothing more happens.
            val before = env.store.data.reports
            assertEquals(0, cli("multi", "stop", "Mix").first)
            assertEquals(before, env.store.data.reports)
            assertTrue(SyncState.stopping.value.containsAll(listOf(down["fb"], down["fd"])))
        } finally { gate.countDown() }
        waitRun(g.id)
        cli("multi", "stop", "Mix").let { (code, out, err) -> assertTrue(out + err, code != 0 && "Mix is not running." in err) }
    }

    /** Two multi syncs asked at once, on the same services: both end, whole. */
    @Test fun twoGroupsAtOnceBothEnd() {
        val g = createFromForm()
        fd.lists["dmix"] = ArrayList(); fb.lists["b2"] = ArrayList(); fc.lists["c2"] = ArrayList(); fa.lists["a2"] = mutableListOf(fa.song(12))
        val other = NwayEdit.create(env, NwayEdit.Draft("Other", NwayEdit.Item("fa", "a2", "a2"), listOf(
            NwayEdit.Item("fb", "b2", "b2", mode = NwayEdit.Mode.EXACT, asked = true), NwayEdit.Item("fc", "c2", "c2", mode = NwayEdit.Mode.TWO_WAY), NwayEdit.Item("fd", "dmix", "dmix", mode = NwayEdit.Mode.KEEP))))
        synchronized(fa.lists) { fa.lists["mix"]!! += fa.song(12) }
        assertTrue(runner.startGroup(g))
        assertTrue(runner.startGroup(other))
        waitRun(g.id); waitRun(other.id)
        assertEquals((1..12).toList(), fb.titles("Mix"))
        for ((s, l) in listOf(fb to "b2", fc to "c2", fd to "dmix")) assertEquals(l, listOf(12), s.titles(l))
    }

    @Test fun theAddedAndRemovedListsAreOneRowPerSong() {
        val g = createFromForm()
        synchronized(fa.lists) { fa.lists["mix"]!!.removeAll { it.title == "Song 2" } }
        post("/multi/${g.id}/run", "")
        waitRun(g.id)
        assertEquals((1..11).filter { it != 2 }, fb.titles("Mix"))
        assertEquals((1..11).filter { it != 2 }, fc.titles("cmix"))
        val removed = get("/multi/${g.id}/removed").body()
        assertEquals(removed, 1, Regex("Band — Song 2</b>").findAll(removed).count())
        assertTrue(removed, removed.contains("removed from all 2"))
        assertTrue(removed.contains("<li>FB: Band — Song 2</li>") && removed.contains("<li>FC: Band — Song 2</li>"))
        // The card's tile counts the targets' playlists: one song from each, not the group's own list.
        assertTrue(get("/").body().contains(">−1 song removed from 2 services<"))
        // Its page: the last run on top, what it did on each service, and the songs behind it.
        val page = get("/multi/${g.id}").body()
        assertTrue(page, page.contains("· −1 song removed from 2 services</a>") && !page.contains("Needs you"))
        val fcDown = members().first { it.playlist.provider == "fc" }.down.id
        val last = "/multi/${g.id}/last?member=${enc(fcDown)}"
        assertTrue(page, page.contains("href=\"$last\" title=\"What the last sync did here\">−1 song removed</a>") && page.contains(">Up to date</a>"))
        val here = get(last).body()
        assertTrue(here, here.substringBefore("The runs before it").let { it.contains("<li>Band – Song 2</li>") && !it.contains("Song 3") })
        assertTrue("the first run opens the same way", here.substringAfter("The runs before it").let { it.contains("+10 songs added</summary>") && it.contains("<li>Band – Song 3</li>") })
        val runs = Regex("href=\"(/multi/${g.id}/runs/[^\"]+)\"").findAll(page.substringAfter("Last runs")).map { it.groupValues[1] }.toList()
        assertEquals(2, runs.size)
        assertTrue(get(runs[0]).body().let { it.contains("Song 2</b>") && it.contains("removed from all 2") })
        assertTrue(get(runs[1]).body().contains("+11 songs added on 3 services"))
        assertEquals(404, get("/multi/${g.id}/runs/none").statusCode())
        // The API says the same, and leads to the songs.
        val o = api("GET", "multi/${g.id}").obj()
        val whole = o["lastResult"]!!.jsonObject
        assertEquals("2 1 2 0", listOf("removed", "songsRemoved", "servicesRemoved", "songsAdded").joinToString(" ") { whole[it]!!.jsonPrimitive.content })
        val mine = o["targets"]!!.jsonArray.map { it.jsonObject }.single { it["syncId"]!!.jsonPrimitive.content == fcDown }["lastResult"]!!.jsonObject
        assertEquals("0 1 true", listOf("added", "removed", "ok").joinToString(" ") { mine[it]!!.jsonPrimitive.content })
        assertEquals("Song 2", api("GET", "runs/${mine["runId"]!!.jsonPrimitive.content}").obj()["removedTracks"]!!.jsonArray.single().jsonObject["title"]!!.jsonPrimitive.content)
        assertTrue(get("/multi/${g.id}/added").body().contains("Nothing added at the last run."))
    }

    /** The songs an earlier choice keeps out are listed by name, twenty at first, each with the way back. */
    @Test fun theSongsKeptOutAreListedAndLetInAgain() {
        val g = createFromForm()
        val down = members().first { it.playlist.provider == "fb" }.down
        synchronized(fb.lists) { fb.lists["Mix"]!!.removeAll { it.title == "Song 2" } }
        val song = env.store.report(env.store.job(members().first { it.playlist.provider == "fa" }.up!!.id)!!.lastReportId!!)!!.addedTracks.first { it.title == "Song 2" }
        env.store.putIgnored(SharedProvider.ID, song.id, "fb")
        env.store.update { d -> d.copy(matchCache = d.matchCache.filterKeys { SharedProvider.ID + ":" + song.id + ">fb" != it }) }
        post("/multi/${g.id}/run", ""); waitRun(g.id)
        val last = "/multi/${g.id}/last?member=${enc(down.id)}"
        val page = get(last).body()
        val list = page.substringAfter("id=\"kept-out\">")
        assertTrue(page, list.startsWith("1 song kept out by an earlier choice</h3>") && list.contains("Band – Song 2<br><span class=\"muted\">Ignored</span>") && list.contains(">Let in again<"))
        val run = env.store.job(down.id)!!.lastReportId!!
        assertEquals("Song 2", api("GET", "runs/$run").obj()["keptOutTracks"]!!.jsonArray.single().jsonObject["track"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("a link lets nothing in", 303, get("/multi/${g.id}/let-in?member=${enc(down.id)}&song=${enc(song.id)}").statusCode())
        assertTrue(env.store.isIgnored(SharedProvider.ID, song.id, "fb"))
        assertTrue(post("/multi/${g.id}/let-in", "member=${enc(down.id)}&song=${enc(song.id)}").location().endsWith("#kept-out"))
        assertFalse(env.store.isIgnored(SharedProvider.ID, song.id, "fb"))
        assertTrue(get(last).body().let { it.contains("the next sync looks for it</span>") && !it.contains(">Let in again<") })
        post("/multi/${g.id}/run", ""); waitRun(g.id)
        assertTrue(2 in fb.titles("Mix"))
        // A long list: twenty, then the rest.
        env.store.putIgnored(SharedProvider.ID, (1..42).map { "k$it" }, "fb")
        env.store.updateReport(env.store.job(down.id)!!.lastReportId!!) { r -> r.copy(ignored = 42, keptOut = (1..42).map { com.xlollx.songport.model.KeptOutSong(Track("k$it", "Kept $it", listOf("Band")), "fc") }) }
        val long = get(last).body().substringAfter("id=\"kept-out\">")
        assertTrue(long, long.contains("Show all 42</summary>") && "Kept 20<" in long.substringBefore("<details>") && "Kept 21<" !in long.substringBefore("<details>") && "Kept 42<" in long)
        assertTrue(long, long.contains("Ignored in the sync from FC"))
    }

    /** What a run left for the person is above the playlists, each with its button, whatever the run's reason is. */
    @Test fun whatNeedsThePersonIsOnTopOfThePage() {
        val g = createFromForm()
        fun last(service: String, up: Boolean = false, change: (com.xlollx.songport.model.SyncReport) -> com.xlollx.songport.model.SyncReport): String {
            val j = members().first { it.playlist.provider == service }.let { if (up) it.up!! else it.down }
            env.store.updateReport(j.lastReportId!!, change)
            return j.id
        }
        val fa = last("fa", up = true) { it.copy(heldWhy = listOf("Not removed: 2. A reason made up here.")) }
        val fb = last("fb") { it.copy(unmatched = listOf("Band – Song 9"), unmatchedTracks = listOf(fb.song(9))) }
        last("fc") { it.copy(error = "FC is on fire", ignored = 3) }
        val page = get("/multi/${g.id}").body()
        val needs = page.substringAfter("Needs you</h3>").substringBefore("</section>")
        assertTrue(needs, needs.contains("Not removed: 2. A reason made up here.") && needs.contains("href=\"/syncs/$fa/removals\">Preview<"))
        assertTrue(needs, needs.contains("1 song not found") && needs.contains("href=\"/syncs/$fb/review/") && needs.contains(">Review<"))
        assertTrue(needs, needs.contains("FC is on fire") && needs.contains("3 songs kept out by an earlier choice"))
        assertTrue("above the playlists", page.indexOf("Needs you") < page.indexOf("Update each other"))
    }

    @Test fun theSchedulerRunsAGroupAsOneBatchNeverItsSyncsAlone() = kotlinx.coroutines.runBlocking<Unit> {
        val g = createFromForm()
        env.store.upsertJob(Timing.apply(SyncJob("classic", "Classic", PlaylistRef("fa", "mix", "mix"), PlaylistRef("fd", "dmix", "dmix")), 60, null, emptyList()))
        env.store.update { d -> NwayEdit.scheduled(d, g.id, null, com.xlollx.songport.sync.Schedules.spec(60, null, emptyList())) }
        val later = System.currentTimeMillis() + 3 * 86_400_000L
        val alone = ArrayList<String>()
        val groups = ArrayList<String>()
        runner.tick(later, begin = { alone += it.id }, beginGroup = { groups += it.id })
        assertEquals(listOf("classic"), alone)
        assertEquals(listOf(g.id), groups)
        // Paused: not run by its schedule.
        env.store.update { d -> d.copy(jobs = d.jobs.map { if (SharedGroups.sharedSide(it) == g.id) it.copy(enabled = false) else it }) }
        groups.clear()
        runner.tick(later, begin = {}, beginGroup = { groups += it.id })
        assertTrue(groups.isEmpty())
        // The real start: its syncs that are on.
        env.store.update { d -> d.copy(jobs = d.jobs.map { if (SharedGroups.sharedSide(it) == g.id) it.copy(enabled = true) else it }) }
        val before = env.store.data.reports.size
        assertTrue(runner.startGroup(g, scheduled = true))
        assertFalse(runner.startGroup(g, scheduled = true))
        waitRun(g.id)
        assertEquals(5, env.store.data.reports.size - before)
    }

    @Test fun aMultiSyncHandedOverFromAPhoneIsMadeHereWholeAndGoesBack() {
        // The phone's multi sync, made by the engine as the app makes it.
        val phone = ServerEnv(tmp.newFolder("phone"), Strings.english, "http://127.0.0.1")
        val pg = NwayEdit.create(phone, NwayEdit.Draft("Mix", NwayEdit.Item("fa", "mix", "mix"), listOf(
            NwayEdit.Item("fb", "bmix", "bmix", mode = NwayEdit.Mode.EXACT, asked = true), NwayEdit.Item("fc", "cmix", "cmix", mode = NwayEdit.Mode.TWO_WAY))),
            { Timing.apply(it, 360, "08:00", emptyList()) })
        fb.lists["bmix"] = ArrayList()
        val jobs = phone.store.data.jobs
        val services = listOf("fa", "fb", "fc").map { ServerSyncs.Service(it, it, it, true) }
        // Any of its syncs plans the whole multi sync, no longer "stays on the phone".
        for (j in jobs) assertEquals(HandOver.Plan.Group(mapOf("fa" to "fa", "fb" to "fb", "fc" to "fc")), HandOver.plan(j, services, jobs, phone.store.data.groups))
        val plan = HandOver.plan(jobs[0], services, jobs, phone.store.data.groups) as HandOver.Plan.Group
        val pm = Nway.members(jobs, pg.id)
        val body = HandOver.groupBody(pg, pm, plan).toString()
        val made = api("POST", "multi", body)
        assertEquals(made.body(), 201, made.statusCode())
        val g = group()
        assertEquals(pg.id, g.id)
        assertEquals(shape(jobs, pg.id), shape(env.store.data.jobs, g.id))
        // Asked again (an answer lost on the way): the same one, not a second.
        val again = api("POST", "multi", body)
        assertEquals(200, again.statusCode())
        assertEquals(1, env.store.data.groups.size)
        // Every sync of the phone's has its counterpart here.
        val ids = HandOver.groupIds(pm, ServerSyncs.parseMulti(Json.parseToJsonElement(again.body())))
        assertEquals(jobs.map { it.id }.toSet(), ids.keys)
        assertTrue(ids.values.all { env.store.job(it) != null })
        // Run here: the server's own list is filled from the source and the two-way target.
        post("/multi/${g.id}/run", "")
        waitRun(g.id)
        assertEquals((1..11).toList(), fb.titles("bmix"))
        // Brought back: deleted here, the playlists stay.
        assertEquals(200, api("DELETE", "multi/${g.id}").statusCode())
        assertTrue(env.store.data.groups.isEmpty() && env.store.data.jobs.isEmpty())
        assertEquals(404, api("DELETE", "multi/${g.id}").statusCode())
        assertEquals((1..11).toList(), fb.titles("bmix"))
    }

    /** "Copy from one" over the API: someone else's playlist gives, nothing is ever written to it, and it is not made equal to the others. */
    @Test fun aPlaylistThatIsNotMineGivesAndIsNeverWritten() {
        fa.followed += "mix"
        fb.lists["bmix"] = ArrayList()
        val made = api("POST", "multi", """{"source": {"service": "fa", "playlist": "mix"}, "every": 0, "targets": [{"service": "fb", "playlist": "bmix", "way": "exact"}, {"service": "fc", "playlist": "cmix"}]}""")
        assertEquals(made.body(), 201, made.statusCode())
        assertTrue(made.body(), made.body().contains("\"copyOnly\":true"))
        val g = group()
        repeat(2) { post("/multi/${g.id}/run", ""); waitRun(g.id) }
        assertEquals((1..10).toList(), fb.titles("bmix")); assertEquals((1..11).toList(), fc.titles("cmix"))
        assertTrue(writes.toString(), writes.none { it.startsWith("fa") })
        assertTrue(env.store.data.reports.all { it.ok })
        val fbDown = members().first { it.playlist.provider == "fb" }.down.id
        val no = api("PATCH", "multi/${g.id}/targets/$fbDown", """{"way": "two_way"}""")
        assertEquals(400, no.statusCode()); assertTrue(no.body(), no.body().contains("isn't yours"))
        // A run of when it was written took a song out of it: the undo writes nothing there, and says why.
        val down = members().first { it.playlist.provider == "fa" }.down
        env.store.addReport(com.xlollx.songport.model.SyncReport("old", down.id, down.name, 1, 1, removed = 1, removedTracks = listOf(fa.song(12)), targetId = "mix"))
        val undo = api("POST", "runs/old/review", """{"action": "restore"}""")
        assertEquals(400, undo.statusCode()); assertTrue(undo.body(), undo.body().contains("be put back: this multi sync only copies from"))
        assertTrue(post("/syncs/${down.id}/review/old/restore", "").location().let { it.contains("err=") && java.net.URLDecoder.decode(it, "UTF-8").contains("be put back: this multi sync only copies from") })
        assertTrue(get("/syncs/${down.id}/review/old").body().let { it.contains("be put back: this multi sync only copies from") && !it.contains("Put them back") })
        assertTrue(writes.toString(), writes.none { it.startsWith("fa") })
        // Another one gives: it has no place among those that receive.
        val to = api("PATCH", "multi/${g.id}/targets/$fbDown", """{"source": true, "copyOnly": true}""")
        assertEquals(to.body(), 200, to.statusCode())
        assertEquals(listOf("fb", "fc"), members().map { it.playlist.provider })
        assertTrue(group().copyOnly)
    }

    /** What the phone knows as removed comes along: a service that never removes does not give it back to all the others here. */
    @Test fun aSongRemovedOnThePhoneDoesNotComeBackFromTheServer() {
        val adds = Fake("fe", writes)
        adds.catalogue += fa.catalogue.map { it.copy(id = "e" + it.id.drop(1)) }
        adds.lists["emix"] = (9..11).map { adds.song(it) }.toMutableList()
        Providers.testDoubles = listOf(fa, fb, fc, fd, fs, adds)
        fun body(id: String, more: String = "") = """{"id": "$id", "name": "Mix", "source": {"service": "fa", "playlist": "mix"}, "enabled": false,
            "targets": [{"service": "fe", "playlist": "emix", "way": "two_way"}]$more}"""
        // Something else under that name, or songs with no title: read as nothing.
        for ((i, odd) in listOf("7", "[1, null, {}, {\"title\": \"\"}]", "{}").withIndex()) {
            assertEquals(201, api("POST", "multi", body("00000000000000a$i", ", \"removed\": $odd")).statusCode())
            assertTrue(SharedGroups.load(env, "00000000000000a$i").events.isEmpty())
            assertEquals(200, api("DELETE", "multi/00000000000000a$i").statusCode())
        }
        val made = api("POST", "multi", body("00000000000000aa", """, "removed": [{"title": "Song 11", "artists": ["Band"]}]"""))
        assertEquals(made.body(), 201, made.statusCode())
        // Found out later that it does not remove for this account.
        adds.canRemoveTracks = false
        repeat(2) { post("/multi/00000000000000aa/run", ""); waitRun("00000000000000aa") }
        assertEquals((1..10).toList(), fa.titles("mix"))
        assertEquals((1..11).toList(), adds.titles("emix"))
    }

    private fun cli(vararg args: String): Triple<Int, String, String> {
        val out = java.io.ByteArrayOutputStream()
        val err = java.io.ByteArrayOutputStream()
        val code = Cli.run(args.toList() + listOf("--url", base, "--token", token), emptyMap(), java.io.PrintStream(out, true, "UTF-8"), java.io.PrintStream(err, true, "UTF-8"))
        return Triple(code, out.toString("UTF-8"), err.toString("UTF-8"))
    }

    /** An exact copy asked for by a script on a playlist with songs of its own: the call is taken, and nothing is removed before somebody confirms. */
    @Test fun anExactCopyAskedForByAScriptWaitsForAConfirmation() {
        fun target() = api("GET", "multi/${group().id}").obj()["targets"]!!.jsonArray.map { it.jsonObject }.single { it["service"]!!.jsonPrimitive.content == "fc" }
        fun unconfirmed() = target()["unconfirmed"]!!.jsonPrimitive.content == "true"
        fun sync() { post("/multi/${group().id}/run", ""); waitRun(group().id) }
        fun make(more: String = "") = api("POST", "multi", """{"name": "Mix", "source": {"service": "fa", "playlist": "mix"}, "every": 0$more, "targets": [{"service": "fc", "playlist": "cmix", "way": "exact"}, {"service": "fb", "way": "exact"}]}""").let { assertEquals(it.body(), 201, it.statusCode()) }
        make()
        assertTrue(unconfirmed())
        assertFalse("a new playlist has nothing to lose", members().single { it.playlist.provider == "fb" }.down.unconfirmedExact)
        repeat(2) { sync() }
        assertEquals((1..11).toList(), fc.titles("cmix"))
        val down = members().single { it.playlist.provider == "fc" }.down.id
        assertEquals("1", api("GET", "syncs/$down").obj()["lastResult"]!!.jsonObject["heldRemovals"]!!.jsonPrimitive.content)
        // The same call again changes nothing; with "confirm" the song may go.
        assertEquals(200, api("PATCH", "multi/${group().id}/targets/$down", """{"way": "exact"}""").statusCode())
        assertTrue(unconfirmed())
        assertEquals(200, api("PATCH", "multi/${group().id}/targets/$down", """{"way": "exact", "confirm": true}""").statusCode())
        assertFalse(unconfirmed())
        sync()
        assertEquals((1..10).toList(), fc.titles("cmix"))
        // Said in the call that makes it.
        assertEquals(200, api("DELETE", "multi/${group().id}").statusCode())
        fc.lists["cmix"]!! += fc.song(11)
        make(""", "confirm": true""")
        sync()
        assertEquals((1..10).toList(), fc.titles("cmix"))
        // A target added, and one sync of it changed by itself, wait as well.
        fd.lists["dmix"]!! += fd.song(12)
        assertEquals(201, api("POST", "multi/${group().id}/targets", """{"service": "fd", "playlist": "dmix", "way": "exact"}""").statusCode())
        fc.lists["cmix"]!! += fc.song(12)
        val fcDown = members().single { it.playlist.provider == "fc" }.down.id
        assertEquals(200, api("PATCH", "syncs/$fcDown", """{"changes": "add"}""").statusCode())
        assertEquals(200, api("PATCH", "syncs/$fcDown", """{"changes": "mirror"}""").statusCode())
        sync()
        assertEquals((1..10).toList() + 12, fd.titles("dmix"))
        assertEquals((1..10).toList() + 12, fc.titles("cmix"))
        // Let go by a run of that sync that says so, as any removal held back.
        assertTrue(api("POST", "syncs/$fcDown/run", """{"confirmRemovals": true}""").statusCode() in 200..299)
        waitUntil("confirmed", { fc.titles("cmix").toString() }) { fc.titles("cmix") == (1..10).toList() && !unconfirmed() }
    }

    /** The page's own yes ends the wait of the playlist it names, and of no other. */
    @Test fun thePageConfirmsTheExactCopyAScriptAskedFor() {
        fd.lists["dmix"]!! += fd.song(12)
        assertEquals(201, api("POST", "multi", """{"name": "Mix", "source": {"service": "fa", "playlist": "mix"}, "every": 0, "targets": [{"service": "fc", "playlist": "cmix", "way": "exact"}, {"service": "fd", "playlist": "dmix", "way": "exact"}, {"service": "fb"}]}""").statusCode())
        val g = group()
        fun job(s: String) = members().single { it.playlist.provider == s }.down
        assertTrue(job("fc").unconfirmedExact && job("fd").unconfirmedExact)
        val ask = get("/multi/${g.id}/way?member=${enc(job("fc").id)}&way=exact")
        assertEquals(200, ask.statusCode())
        assertTrue(ask.body(), ask.body().contains("the songs that are only in this playlist are removed from it") && ask.body().contains("cmix") && !ask.body().contains("dmix"))
        assertTrue("only asked so far", job("fc").unconfirmedExact)
        // Another change of the page says nothing about the two: they go on waiting.
        post("/multi/${g.id}/way", "member=${enc(job("fb").id)}&way=two_way")
        assertEquals("gives", ways()["fb"])
        assertTrue(job("fc").unconfirmedExact && job("fd").unconfirmedExact)
        assertTrue(post("/multi/${g.id}/way", "member=${enc(job("fc").id)}&way=exact&exactOk=yes").location().contains("ok="))
        assertFalse(job("fc").unconfirmedExact); assertTrue(job("fd").unconfirmedExact)
        // Confirmed: the same answer has nothing left to ask.
        assertEquals(303, get("/multi/${g.id}/way?member=${enc(job("fc").id)}&way=exact").statusCode())
    }

    @Test fun theCommandLineSaysWhatAnExactCopyWaitsFor() {
        assertEquals(201, api("POST", "multi", """{"name": "Mix", "source": {"service": "fa", "playlist": "mix"}, "every": 0, "targets": [{"service": "fc", "playlist": "cmix"}]}""").statusCode())
        val id = members().single { it.playlist.provider == "fc" }.down.id
        val (code, out, err) = cli("multi", "way", "Mix", "fc", "exact")
        assertEquals(err, 0, code)
        assertTrue(out, out.contains("trackhop multi way \"Mix\" $id exact --yes"))
        assertTrue(cli("multi", "show", "Mix").second.contains("[exact, to confirm"))
        assertTrue(env.store.job(id)!!.unconfirmedExact)
        assertFalse(cli("multi", "way", "Mix", id, "exact", "--yes").second.contains("--yes"))
        assertFalse(env.store.job(id)!!.unconfirmedExact)
        fd.lists["dmix"]!! += fd.song(12)
        assertTrue(cli("multi", "add-target", "Mix", "fd", "dmix", "--way", "exact").second.contains("exact --yes"))
        assertTrue(members().single { it.playlist.provider == "fd" }.down.unconfirmedExact)
        // A new playlist, or another way: nothing to confirm.
        assertFalse(cli("multi", "add-target", "Mix", "fb", "--way", "exact").second.contains("--yes"))
    }

    @Test fun aSyncOfAMultiSyncIsNotDeletedOrSplitByItself() {
        val g = createFromForm()
        val before = env.store.data.jobs
        val (source, exact, twoWay) = members()
        for (id in listOf(source.down.id, source.up!!.id, exact.down.id, twoWay.down.id)) {
            val no = api("DELETE", "syncs/$id")
            assertEquals(no.body(), 409, no.statusCode())
            assertTrue(no.body(), no.body().contains("multi sync \\\"Mix\\\"") && no.body().contains("/api/v1/multi/${g.id}") && no.body().contains("trackhop multi delete"))
        }
        for (id in listOf(source.down.id, twoWay.down.id)) assertEquals(409, api("PATCH", "syncs/$id", """{"twoWay": false}""").statusCode())
        // The web's own forms, by themselves or with others.
        val to = post("/syncs/${source.down.id}/delete", "").location()
        assertTrue(to, to.startsWith("/multi/${g.id}?err=") && to.contains("multi sync Mix"))
        assertTrue(post("/syncs/bulk", "action=delete-confirmed&job=${enc(exact.down.id)}").location().startsWith("/multi/${g.id}?err="))
        // The command line says it too.
        val (code, _, err) = cli("delete", source.down.id)
        assertEquals(1, code)
        assertTrue(err, err.contains("part of the multi sync \"Mix\""))
        assertEquals(before, env.store.data.jobs)
        assertEquals(200, api("GET", "multi/${g.id}").statusCode())
    }

    @Test fun aSyncOfAMultiSyncStillTakesTheChangesThatDoNotSplitIt() {
        createFromForm()
        val kept = members()[1].down.id
        assertEquals(200, api("PATCH", "multi/${group().id}/targets/$kept", """{"way": "keep"}""").statusCode())
        val shape = shape(env.store.data.jobs, group().id)
        // Turned off and on, renamed, and what a GET gave sent back as it was: its links stay the group's.
        for (m in members()) for (j in listOfNotNull(m.down, m.up)) {
            val now = api("GET", "syncs/${j.id}").obj()
            assertEquals(group().id, now["multi"]!!.jsonObject["id"]!!.jsonPrimitive.content)
            assertEquals("Mix", now["multi"]!!.jsonObject["name"]!!.jsonPrimitive.content)
            val back = """{"enabled": false, "twoWay": ${now["twoWay"]}, "twoWayRemovals": ${now["twoWayRemovals"]}, "mirrorRemovals": ${now["mirrorRemovals"]}, "archive": ${now["archive"]}}"""
            val res = api("PATCH", "syncs/${j.id}", back)
            assertEquals(res.body(), 200, res.statusCode())
            assertFalse(env.store.job(j.id)!!.enabled)
            assertEquals(200, api("PATCH", "syncs/${j.id}", """{"enabled": true}""").statusCode())
        }
        assertEquals(shape, shape(env.store.data.jobs, group().id))
        env.store.upsertJob(SyncJob("classic", "Classic", PlaylistRef("fa", "mix", "mix"), PlaylistRef("fd", "dmix", "dmix")))
        assertEquals("null", api("GET", "syncs/classic").obj()["multi"].toString())
        assertEquals(200, api("DELETE", "syncs/classic").statusCode())
    }

    /** What 2.4.5 took for one sync of a multi sync, other than deleting or splitting it, is still taken. */
    @Test fun howASyncOfAMultiSyncFollowsIsStillChangedByItself() {
        createFromForm()
        val (source, exact, twoWay) = members()
        fun patch(id: String, change: String) = api("PATCH", "syncs/$id", change).let { assertEquals(change + it.body(), 200, it.statusCode()); env.store.job(id)!! }
        assertFalse(patch(twoWay.down.id, """{"twoWayRemovals": false}""").twoWayRemovals)
        assertTrue(patch(twoWay.down.id, """{"twoWayRemovals": true}""").twoWayRemovals)
        assertFalse(patch(exact.down.id, """{"changes": "add"}""").mirrorRemovals)
        assertTrue(patch(exact.down.id, """{"changes": "archive"}""").archive)
        // A target that keeps its additions made an exact copy.
        assertEquals(200, api("PATCH", "multi/${group().id}/targets/${exact.down.id}", """{"way": "keep"}""").statusCode())
        val copy = patch(exact.down.id, """{"changes": "mirror"}""")
        assertTrue(copy.toString(), copy.mirrorRemovals && !copy.twoWayRemovals)
        // The web's form for one sync.
        val form = "name=Renamed&schedule=DAILY&changes=add&twoWayRemovals=on"
        assertFalse(post("/syncs/${source.down.id}/schedule", form).location().contains("err="))
        assertEquals("Renamed", env.store.job(source.down.id)!!.name)
        assertEquals(source.up!!.id, env.store.job(source.down.id)!!.linkedJobId)
        assertEquals(3, members().size)
        assertTrue(patch(exact.down.id, """{"twoWay": true}""").linkedJobId != null)
    }

    @Test fun theFormOfASyncOfAMultiSyncIsSavedWithoutSplittingIt() {
        val g = createFromForm()
        val id = members()[0].down.id
        val to = post("/syncs/$id/schedule", "name=Renamed&schedule=DAILY&changes=add&pair=1").location()
        assertTrue(to, to.startsWith("/multi/${g.id}?err=Saved") && to.contains("part of the multi sync Mix"))
        assertEquals("Renamed", env.store.job(id)!!.name)
        assertTrue(members()[0].main)
    }

    @Test fun aMultiSyncLeftWithoutItsSourceHasACardAndCanBeMendedOrDeleted() {
        val g = createFromForm()
        assertFalse(get("/").body().contains("with no playlist to start from"))
        // As an earlier version left it: the source's two syncs and the two-way target's way back gone.
        val (source, exact, twoWay) = members()
        listOf(source.down.id, source.up!!.id).forEach { env.store.deleteJob(it) }
        // Still a main member (fc): it takes the source's place by itself.
        assertFalse(get("/").body().contains("with no playlist to start from"))
        env.store.deleteJob(twoWay.up!!.id)
        env.store.upsertJob(env.store.job(twoWay.down.id)!!.copy(linkedJobId = null))
        val home = get("/").body()
        assertTrue(home, home.contains("id=\"multi-${g.id}\"") && home.contains("with no playlist to start from") && home.contains("href=\"/multi/${g.id}/delete\"") && home.contains("FB, FC"))
        assertFalse(home, home.contains("No sync matches"))
        val shown = api("GET", "multi/${g.id}").obj()
        assertNull(shown["source"])
        assertEquals(2, shown["targets"]!!.jsonArray.size)
        assertTrue(cli("multi").second.contains("no source left"))
        val page = get("/multi/${g.id}").body()
        assertTrue(page, page.contains("with no playlist to start from") && page.contains(">Starts here<") && page.contains("<b>Mix</b>") && page.contains(">cmix</span>"))
        assertFalse(page, page.contains(">+ Add a playlist<") || page.contains(">Remove from this sync<"))
        // Mended from its page.
        assertTrue(post("/multi/${g.id}/source", "member=${enc(twoWay.down.id)}").location().contains("?ok="))
        assertFalse(get("/").body().contains("with no playlist to start from"))
        assertEquals(twoWay.down.id, api("GET", "multi/${g.id}").obj()["source"]!!.jsonObject["syncId"]!!.jsonPrimitive.content)
        // Without its source again, deleted from its card.
        members().first { it.main }.let { m -> listOfNotNull(m.down.id, m.up?.id).forEach { env.store.deleteJob(it) } }
        assertEquals(listOf(exact.down.id), members().map { it.down.id })
        assertTrue(get("/").body().contains("with no playlist to start from"))
        assertTrue(post("/multi/${g.id}/delete", "").location().startsWith("/?ok="))
        assertTrue(env.store.data.groups.isEmpty() && env.store.data.jobs.isEmpty())
    }

    @Test fun theCommandLineAndAnAssistantDeleteAMultiSync() {
        val g = createFromForm()
        // Not by a part of its name.
        val (code, _, err) = cli("multi", "delete", "Mi")
        assertEquals(2, code)
        assertTrue(err, err.contains(g.id))
        assertEquals(1, env.store.data.groups.size)
        assertEquals(0, cli("multi", "delete", "mix").first)
        assertTrue(env.store.data.groups.isEmpty() && env.store.data.jobs.isEmpty())
        assertTrue(fb.lists.containsKey("Mix"))
        val again = createFromForm()
        val ask = Json.parseToJsonElement("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"delete_multi_sync","arguments":{"multi":"${again.id}"}}}""")
        val answer = Mcp.handle(ask, "test") { Cli.Client(base, token) }!!
        assertEquals(answer.toString(), "false", answer["result"]!!.jsonObject["isError"].toString())
        assertTrue(env.store.data.groups.isEmpty())
    }

    @Test fun aConfigurationFileCarriesTheMultiSync() {
        val g = createFromForm()
        val text = ConfigBackup.export(env, "test")
        val other = ServerEnv(tmp.newFolder("other"), Strings.english, "http://127.0.0.1")
        ConfigBackup.import(other, ConfigBackup.read(text))
        val og = other.store.data.groups.single()
        assertEquals(g.id, og.id)
        assertTrue(Nway.isGroup(og))
        assertEquals(shape(env.store.data.jobs, g.id), shape(other.store.data.jobs, g.id))
        assertNotNull(other.tokens.get(SharedGroups.tokenKey(g.id)))
    }

    @Test fun aPostFromAnotherSiteIsRefused() {
        val g = createFromForm()
        assertEquals(403, post("/multi/${g.id}/delete", "", origin = "http://evil.example").statusCode())
        assertEquals(403, post("/multi/${g.id}/run", "", origin = "null").statusCode())
        assertEquals(403, post("/multi", "src=fa&srcPlaylist=mix&target=fd", origin = "http://evil.example").statusCode())
        assertEquals(1, env.store.data.groups.size)
        // The confirmation is a page; only its POST deletes.
        assertTrue(get("/multi/${g.id}/delete").body().contains("Delete Mix?"))
        assertEquals(1, env.store.data.groups.size)
        assertEquals("/?ok=Mix deleted. Its playlists stay as they are.", post("/multi/${g.id}/delete", "").location())
        assertNull(env.store.data.groups.firstOrNull())
    }

    // ---- the two kinds of a new sync: one form, both ways (2.6.0)

    /** A form as a browser shows it: its fields with what they hold, to fill in, and its buttons to press. */
    private inner class Shown(val html: String) {
        private val form = Regex("<form method=\"(?:post|get)\" action=\"/(?:multi|syncs|syncs/new)\">.*?</form>", RegexOption.DOT_MATCHES_ALL).find(html)?.value ?: throw AssertionError("no form: $html")
        private fun attr(tag: String, name: String) = Regex(" $name=\"([^\"]*)\"").find(tag)?.groupValues?.get(1)?.replace("&amp;", "&")?.replace("&quot;", "\"")?.replace("&#39;", "'")
        val fields: MutableList<Pair<String, String>> = Regex("<input[^>]*>|<select.*?</select>", RegexOption.DOT_MATCHES_ALL).findAll(form).mapNotNull { m ->
            val tag = m.value; val name = attr(tag.substringBefore('>') + ">", "name") ?: return@mapNotNull null
            if (tag.startsWith("<select")) {
                val options = Regex("<option[^>]*>").findAll(tag).map { it.value }.toList()
                return@mapNotNull (options.firstOrNull { " selected" in it } ?: options.firstOrNull())?.let { name to attr(it, "value").orEmpty() }
            }
            val ticks = Regex(" type=\"(checkbox|radio)\"").containsMatchIn(tag)
            if (ticks && " checked" !in tag) null else name to (attr(tag, "value") ?: if (ticks) "on" else "")
        }.toMutableList()
        operator fun get(name: String) = fields.firstOrNull { it.first == name }?.second
        fun all(name: String) = fields.filter { it.first == name }.map { it.second }
        fun set(name: String, value: String): Shown { val i = fields.indexOfFirst { it.first == name }; if (i < 0) fields += name to value else fields[i] = name to value; return this }
        fun tick(service: String): Shown { fields += "target" to service; return this }
        private fun body(more: List<Pair<String, String>> = emptyList()) = (fields + more).joinToString("&") { enc(it.first) + "=" + enc(it.second) }
        /** The switch's button called [text]: the page it leads to. */
        fun to(text: String): Shown = Shown(press(text))
        fun press(text: String): String {
            val b = Regex("<button formaction=\"([^\"]*)\" formmethod=\"get\" formnovalidate name=\"from\" value=\"([^\"]*)\">(?:<span[^>]*>.</span> )?$text</button>").find(form) ?: throw AssertionError("no button $text: $form")
            return this@MultiSyncWebTest.get(b.groupValues[1] + "?" + body(listOf("from" to b.groupValues[2]))).also { assertEquals(it.body(), 200, it.statusCode()) }.body()
        }
        fun send(to: String) = post(to, body())
    }
    private val classic = "Classic sync"; private val multi = "Multi sync"; private val one = "Copy from one"; private val equal = "Keep them equal"

    @Test fun whatWasTypedGoesFromClassicToMultiAndBack() {
        fa.lists["other"] = mutableListOf(fa.song(2))
        val start = Shown(get("/syncs/new?src=fa&dst=fc").body())
        // Enter in a field creates, as before: the form's first button is not the switch.
        assertTrue(start.html, Regex("<form method=\"post\" action=\"/syncs\"><button class=\"sr\"").containsMatchIn(start.html))
        start.set("srcPlaylist", "other").set("dstPlaylist", "cmix").set("name", "Trip \"&\" back").set("every", "360").set("changes", "mirror")
        val m = start.to(multi)
        assertTrue(m.html, m.html.contains("<b class=\"on\" aria-current=\"true\">Multi sync</b>") && m.html.contains("Copy from one</b>"))
        assertEquals(listOf("fa", "other", "Trip \"&\" back", "360"), listOf(m["src"], m["srcPlaylist"], m["name"], m["every"]))
        assertEquals(listOf("fc"), m.all("target"))
        assertEquals("cmix", m["pl.fc"])

        // One more that receives, then back: the first is the destination, the rest waits, and so does what only classic has.
        val c = m.tick("fd").set("pl.fd", "dmix").to(classic)
        assertEquals(listOf("fa", "other", "fc", "cmix", "Trip \"&\" back", "360", "mirror"), listOf("src", "srcPlaylist", "dst", "dstPlaylist", "name", "every", "changes").map { c[it] })
        // Another destination: it takes the first one's place, and the other is still ticked.
        val again = c.set("dst", "fb").set("dstPlaylist", "").to(multi)
        assertEquals(listOf("fb", "fd"), again.all("target"))
        assertEquals("dmix", again["pl.fd"])

        // Among equals the source is one of them, first; and back it is the source again.
        val e = again.to(equal)
        assertEquals("equal", e["kind"])
        assertEquals(listOf("fa", "fb", "fd"), e.all("target"))
        assertEquals("other", e["pl.fa"])
        assertEquals("two_way", e["way.fb"])
        val back = e.to(classic)
        assertEquals(listOf("fa", "other", "fb"), listOf(back["src"], back["srcPlaylist"], back["dst"]))
        // The switch goes back to the kind of multi sync it was.
        assertEquals(listOf("fa", "fb", "fd"), back.to(multi).all("target"))
        val o = back.to(multi).to(one)
        assertEquals("fa" to listOf("fb", "fd"), o["src"] to o.all("target"))
        assertEquals("keep", o["way.fb"])

        // Made from there, with nothing chosen twice.
        val made = o.send("/multi").location()
        assertTrue(made, made.contains("?ok="))
        waitRun(group().id)
        assertEquals("Trip \"&\" back", group().name)
        assertEquals(setOf("fa", "fb", "fd"), ways().keys)
        assertEquals(360, Timing.interval(members().first().down))
    }

    @Test fun aClassicSyncIsMadeAfterGoingThereAndBack() {
        val c = Shown(get("/syncs/new?src=fa&dst=fc").body()).set("srcPlaylist", "mix").set("dstPlaylist", "cmix").to(multi).tick("fd").to(classic)
        assertTrue(c.send("/syncs").location().contains("ok="))
        val j = env.store.data.jobs.single()
        assertEquals("fa:mix>fc:cmix", "${j.source.provider}:${j.source.playlistId}>${j.target.provider}:${j.target.playlistId}")
        assertTrue(env.store.data.groups.isEmpty())
    }

    @Test fun servicesNobodyChoseAreNotTakenForAChoice() {
        // The first step only shows the first of each list: the multi sync still asks where it starts.
        val first = Shown(get("/syncs/new").body())
        val page = first.set("src", "fd").set("dst", "fb").press(multi)
        // (A phone has the whole form under it, with no start in it.)
        assertTrue(page, page.contains("class=\"nway-pick\"") && !page.substringBefore("<div class=\"ph\"><form").contains("<form method=\"post\" action=\"/multi\""))
        assertNull(Shown(page.substringAfter("<div class=\"ph\"><form").let { "<form$it" })["srcPlaylist"])
        // Straight back: as it was.
        fun link(html: String, text: String) = Regex("<a href=\"([^\"]*)\">(?:<span[^>]*>.</span> )?$text</a>").find(html)!!.groupValues[1].replace("&amp;", "&")
        val back = Shown(get(link(page, classic)).body())
        assertEquals("fd" to "fb", back["src"] to back["dst"])
        assertTrue("still the first step", back.html.contains("<button>Next</button>"))
        // A start chosen there is the source; the destination is asked for.
        val pick = Regex("class=\"nway-pick\" href=\"([^\"]*src=fa)\"").find(page)!!.groupValues[1].replace("&amp;", "&")
        val m = Shown(get(pick).body())
        assertEquals(emptyList<String>(), m.all("target"))
        assertTrue(m.to(classic).let { it["src"] == "fa" && it.html.contains("<button>Next</button>") })
        assertTrue(m.tick("fc").to(classic).let { it["src"] == "fa" && it["dst"] == "fc" && it.html.contains("<button>Create</button>") })
        // From that list to the other choice, too.
        assertTrue(get(link(page, equal)).body().contains("Update each other"))
    }

    @Test fun aRefusedMultiSyncComesBackAsItWasSent() {
        val f = Shown(get("/multi/new?src=fa").body()).set("name", "Mine").set("srcPlaylist", "mix")
        val res = f.send("/multi").location()
        assertTrue(res, res.contains("err=Choose at least one playlist") || res.contains("err="))
        val again = Shown(get(f.send("/multi").headers().firstValue("Location").get()).body())
        assertEquals(listOf("fa", "mix", "Mine"), listOf(again["src"], again["srcPlaylist"], again["name"]))
    }

    /** The places of the two ends, without a page: a destination that is no multi sync's, a start nobody writes to, a pasted link. */
    @Test fun whatHasNoPlaceOnTheOtherSideComesBack() {
        val writable = setOf("fa", "fb", "fc")
        fun form(vararg f: Pair<String, String>) = NewSyncForm(f.toList())
        fun NewSyncForm.goes(from: String, vararg more: Pair<String, String>) = NewSyncForm(fields.filter { f -> more.none { it.first == f.first } } + more + ("from" to from))
        val kinds = NewSyncForm.Kind.entries
        // File as the destination: nothing is ticked for it, and it is there again.
        val file = form("src" to "fa", "srcPlaylist" to "mix", "dst" to "csv", "dstPlaylist" to "x").goes("classic").arrived(kinds[1], writable)
        assertEquals(emptyList<String>(), file.targets)
        assertEquals("csv" to "x", file.goes("one").arrived(kinds[0], writable).let { it["dst"] to it["dstPlaylist"] })
        assertEquals("fb", file.goes("one", "target" to "fb").arrived(kinds[0], writable)["dst"])
        // Someone else's start stays the start among equals, and is not one of them.
        val chart = form("src" to "chart", "srcPlaylist" to "top", "target" to "fb", "pl.fb" to "l").goes("one-equal").arrived(kinds[2], writable)
        assertEquals(listOf("fb"), chart.targets)
        assertEquals("chart" to "fb", chart.goes("equal").arrived(kinds[0], writable).let { it["src"] to it["dst"] })
        // A link belongs to its source: gone only if another one was chosen meanwhile.
        val link = form("src" to "chart", "srcLink" to "https://music.invalid/1", "dst" to "fb").goes("classic").arrived(kinds[1], writable)
        assertEquals("https://music.invalid/1", link.goes("one").arrived(kinds[0], writable)["srcLink"])
        assertEquals("", link.goes("one", "src" to "fa").arrived(kinds[0], writable)["srcLink"])
    }
}
