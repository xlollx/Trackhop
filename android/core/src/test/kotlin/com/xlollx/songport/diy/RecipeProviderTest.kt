package com.xlollx.songport.diy

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.diy.FakeSite.Companion.json
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.RETRY_TICK_MS
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.shrinkRereadMs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A do-it-yourself service as a source: what the other read-only sources promise, and removals that always wait for the user. */
class RecipeProviderTest {
    private val env = ContractEnv()
    private val site = FakeSite()
    private val time = FakeTime()
    private val services = DiyServices(java.io.File(env.dataDir, "diy"), site, env.keyValues("diy_state"), { env.log("diy", it) }, { time.now }, time.pause, FakeSite.DNS)
    private val dst = MemoryService("mdst")
    private val p: MusicProvider

    private val reread = shrinkRereadMs
    private val tick = RETRY_TICK_MS

    init {
        shrinkRereadMs = 0
        RETRY_TICK_MS = 0
        FileStore.install(env.store)
        DiySwitch.force = true
        Providers.diyServices = { services }
        Providers.testDoubles = listOf(dst)
        services.add(FakeSite.recipe)
        p = Providers.byId("custom.1")!!
    }

    @After fun tearDown() {
        shrinkRereadMs = reread
        RETRY_TICK_MS = tick
        DiySwitch.force = null
        Providers.diyServices = null
        Providers.testDoubles = emptyList()
        env.dataDir.deleteRecursively()
    }

    private suspend fun failure(block: suspend () -> Unit): ProviderException {
        try { block() } catch (e: ProviderException) { return e }
        fail("expected a failure"); throw AssertionError()
    }

    // ------------------------------------------------------------------ what every read-only source promises

    @Test fun listsPlaylistsAndSongs() = runBlocking {
        site.playlist("p1", "Jazz \uD83C\uDFB7", "a", "b")
        site.playlists[0].songs += FakeSite.Song("c", "Ñandú – 日本語の歌", "Drake & Future", 215_000, "it-abc-24-00001")
        val lists = p.playlists(env)
        assertEquals(listOf("p1", "Jazz \uD83C\uDFB7", "3", "false"), lists.single().let { listOf(it.id, it.name, "${it.trackCount}", "${it.ownedByMe}") })
        val t = p.tracks(env, "p1")
        assertEquals(listOf("a", "b", "c"), t.map { it.id })
        assertEquals("ITABC2400001", t[2].isrc)
        assertEquals("e2", t[2].itemId)
        assertEquals(215_000L, t[2].durationMs)
        assertEquals("Album", t[2].album)
        assertEquals("Ñandú – 日本語の歌", t[2].title)
        assertEquals("Drake & Future", t[2].artistCredit)
        assertEquals(0, p.leftOut("p1"))
        assertEquals("Jazz \uD83C\uDFB7", p.playlistInfo(env, "p1").name)
    }

    @Test fun lengthsAsSitesWriteThem() = runBlocking {
        for ((field, value, ms) in listOf(Triple("durationSec", "215", 215_000L), Triple("durationSec", "\"179.50\"", 179_500L), Triple("durationText", "\"3:45\"", 225_000L), Triple("durationText", "\"1:02:03\"", 3_723_000L),
            Triple("durationText", "\"PT3M45S\"", 225_000L), Triple("durationText", "\"soon\"", 0L), Triple("durationMs", "\"215000\"", 215_000L), Triple("durationMs", "-5", 0L), Triple("durationMs", "99999999999", 0L), Triple("durationMs", "{}", 0L))) {
            services.replace(1, RecipeFormat.read(FakeSite.RECIPE.replace("durationMs", field)))
            site.playlists.clear(); site.playlist("p1", "Jazz")
            site.answers = { u, c -> if (u.encodedPath == "/graphql") json(c, """{"data": {"playlist": {"tracks": {"totalCount": 1, "pageInfo": {"hasNextPage": false}, "edges": [{"cursor": "1", "node": {"id": 7, "title": "T", "artists": [{"name": "A"}], "duration": $value}}]}}}}""") else null }
            assertEquals("$field $value", ms, Providers.byId("custom.1")!!.tracks(env, "p1").single().durationMs)
        }
    }

    @Test fun neverATargetAndNeverWritten() = runBlocking {
        assertFalse(p.canWrite || p.canCreatePlaylists || p.canRemoveTracks || p.canRenamePlaylists || p.canDeletePlaylists || p.supportsLibrary(MusicProvider.LIKED_ID, asTarget = true))
        assertNotNull(roleOf(p, "p1", env).noReceive)
        assertNull(roleOf(p, "p1", env).noGive)
        assertTrue(p.search(env, Track("x", "Song")).isEmpty())
        for (write in listOf<suspend () -> Unit>({ p.addTracks(env, "p1", listOf(Track("x", "X"))) }, { p.removeTracks(env, "p1", listOf(Track("x", "X"))) }, { p.createPlaylist(env, "n", "") }, { p.renamePlaylist(env, "p1", "n") }, { p.deletePlaylist(env, "p1") })) failure(write)
        assertEquals("nothing was asked of the site", 0, site.calls.size)
        assertFalse("it is no connector", "custom.1" in env.store.data.settings.connectors || Providers.all().any { it.id == "custom.1" } || Providers.connectors().any { it.id == "custom.1" })
        assertEquals(listOf("custom.1"), Providers.diySourcesOffered().map { it.id })
    }

    @Test fun likedSongsWhereTheSiteListsThem() = runBlocking {
        assertFalse(p.supportsLibrary(MusicProvider.LIKED_ID, asTarget = false))
        services.replace(1, FakeSite.recipe.let { r -> r.copy(liked = r.playlists.copy(map = r.playlists.map.copy(fields = mapOf(RowField.ID to JsonPath.parse("id")!!, RowField.TITLE to JsonPath.parse("title")!!, RowField.ARTISTS to JsonPath.parse("by")!!)))) })
        site.answers = { _, c -> json(c, """{"items": [{"id": 1, "title": "One", "by": "Band"}], "total": 1}""") }
        val now = Providers.byId("custom.1")!!
        assertTrue(now.supportsLibrary(MusicProvider.LIKED_ID, asTarget = false))
        assertEquals(listOf("One"), now.tracks(env, MusicProvider.LIKED_ID).map { it.title })
    }

    @Test fun everyFailureIsSaidInTheUsersWords() = runBlocking {
        site.playlist("p1", "Jazz", "a")
        for ((text, code, said) in listOf(Triple("{}", 401, "diy_sign_in(Musica Blu)"), Triple("{}", 200, "diy_changed(Musica Blu)"), Triple("<title>Just a moment", 403, "diy_check(Musica Blu)"), Triple("{}", 500, "diy_paused(Musica Blu)"))) {
            services.mended(1)
            site.answers = { _, c -> json(c, text, code) }
            assertEquals(said, failure { p.tracks(env, "p1") }.message)
        }
        services.mended(1)
        site.answers = { _, _ -> null }
        assertEquals("diy_playlist_gone(Musica Blu)", failure { p.tracks(env, "gone") }.message)
        services.signOut(1)
        assertFalse(p.isConnected(env))
        services.remove(1)
        assertEquals("diy_gone(Musica Blu)", failure { Providers.byId("custom.1")!!.playlists(env) }.message)
        assertNull("a number never given", Providers.byId("custom.2"))
    }

    // ------------------------------------------------------------------ in a sync

    private fun target(vararg ids: String) { dst.lists["t"] = ids.map { Track("d$it", "Song $it", listOf("Band"), durationMs = 200_000) }.toMutableList() }
    private fun job(mirror: Boolean = true, changes: Boolean = false): SyncJob {
        dst.catalogue += ('a'..'z').map { Track("d$it", "Song $it", listOf("Band"), durationMs = 200_000) }
        return SyncJob(id = "j", name = "Jazz", source = PlaylistRef("custom.1", "p1", "Jazz"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = mirror, followsChanges = changes).also { env.store.upsertJob(it) }
    }
    private fun onTarget() = dst.lists.getValue("t").map { it.id }
    private fun plays(vararg ids: String) { site.playlists.clear(); site.playlist("p1", "Jazz", *ids) }

    @Test fun oneRemovalWaitsForTheUserInAMirrorToo() = runBlocking {
        plays("a", "b", "c", "d"); target()
        val job = job()
        SyncEngine(env).run(job)
        assertEquals(listOf("da", "db", "dc", "dd"), onTarget())
        plays("a", "b", "c", "e")
        for (unattended in listOf(true, false, true)) {
            val r = SyncEngine(env).run(job, unattended = unattended)
            assertNull(r.error)
            assertEquals("the additions go on, the removal waits", listOf("da", "db", "dc", "dd", "de"), onTarget())
            assertEquals(1, r.heldBack)
            assertEquals(listOf("note_removals_wait_custom(1,Musica Blu)"), r.heldWhy)
        }
        // Seen in the preview and confirmed: that one, once.
        val plan = SyncEngine(env).plan(job, createTarget = false, interactive = true)
        assertTrue(plan.removalsNeedConfirmation)
        assertEquals(listOf("dd"), plan.toRemove.map { it.id })
        env.store.confirmRemovals("j", listOf("dd"))
        SyncEngine(env).run(job)
        assertEquals(listOf("da", "db", "dc", "de"), onTarget())
        plays("a", "b", "c")
        SyncEngine(env).run(job)
        assertEquals("a yes is for what was shown", listOf("da", "db", "dc", "de"), onTarget())
    }

    @Test fun aSyncThatFollowsChangesWaitsToo() = runBlocking {
        plays("a", "b", "c"); target()
        val job = job(changes = true)
        SyncEngine(env).run(job)
        plays("a", "b")
        assertEquals(1, SyncEngine(env).run(job).heldBack)
        assertEquals(3, onTarget().size)
    }

    @Test fun aConfirmationDoesNotCoverASongThatWentMeanwhile() = runBlocking {
        plays("a", "b", "c"); target()
        val job = job()
        SyncEngine(env).run(job)
        plays("a", "b")
        env.store.confirmRemovals("j", listOf("dc"))
        plays("a")
        SyncEngine(env).run(job)
        assertEquals(listOf("da", "db", "dc"), onTarget())
    }

    @Test fun whateverGoesWrongNothingIsRemoved() = runBlocking {
        site.pageSize = 2
        plays("a", "b", "c", "d"); target()
        val job = job()
        SyncEngine(env).run(job)
        fun second(text: String, code: Int = 200): () -> Unit = { site.answers = { _, c -> if (c.body?.contains("c2") == true) json(c, text, code) else null } }
        val breaks = listOf(
            second("{}"), second("""{"data": {"playlist": {"tracks": {"totalCount": 4, "pageInfo": {"hasNextPage": false}, "edges": null}}}}"""), second("<html>", 200), second("{}", 500), second("{}", 401), second("<p>captcha", 403),
            { site.answers = { u, c -> if (u.encodedPath == "/graphql") json(c, """{"data": {"playlist": {"tracks": {"totalCount": 0, "pageInfo": {"hasNextPage": false}, "edges": []}}}}""") else null } },
            { site.answers = { u, c -> if (u.encodedPath == "/v2/playlists") json(c, """{"items": [], "total": 0}""") else null } },
            { site.answers = { _, _ -> throw java.net.ConnectException("Failed to connect") } },
            { site.answers = { _, _ -> null }; services.signOut(1) },
        )
        for ((i, breakIt) in breaks.withIndex()) {
            services.mended(1); site.signedIn += "custom.1"; time.now += 60 * 60_000
            breakIt()
            val r = SyncEngine(env).run(job)
            assertEquals("$i: $r", 4, onTarget().size)
            assertEquals("$i: $r", 0, r.removed)
        }
        // And one of the pages missing, with the site's own word that there are more.
        services.mended(1); site.signedIn += "custom.1"
        second("""{"data": {"playlist": {"tracks": {"totalCount": 4, "pageInfo": {"hasNextPage": false}, "edges": []}}}}""")()
        assertNull(SyncEngine(env).run(job).error)
        assertEquals(4, onTarget().size)
        assertTrue(Providers.byId("custom.1")!!.leftOut("p1") >= 0)
    }

    /** A song that came as a code alone is told in every sync; the count and the removals wait for it as they do for any the site did not give. */
    @Test fun aSongThatIsOnlyACodeIsTold() = runBlocking {
        plays("a", "b", "c"); target()
        val bare = mutableSetOf<String>()
        services.replace(1, FakeSite.recipe.let { r -> r.copy(tracks = r.tracks.copy(
            map = r.tracks.map.copy(fields = mapOf(RowField.ID to JsonPath.parse("node.id")!!)),
            details = Details(JsonPath.parse("$.songs")!!, listOf(RowField.ID to "id", RowField.TITLE to "title", RowField.ARTISTS to "artists[*].name", RowField.DURATION_MS to "duration").associate { it.first to JsonPath.parse(it.second)!! },
                CallTemplate(CallTemplate.Method.GET, "https://api.musicablu.example/songs?ids={ids}"), batch = 2))) })
        site.answers = { u, c -> if (u.encodedPath != "/songs") null else json(c, """{"songs": [${u.queryParameter("ids")!!.split(',').filter { it !in bare }.reversed().joinToString(",") { site.node(FakeSite.Song(it)) }}]}""") }
        for (mirror in listOf(true, false)) {
            bare.clear()
            plays("a", "b", "c")
            val job = job(mirror = mirror)
            SyncEngine(env).run(job).let { assertNull(it.error); assertTrue("${it.notes}", it.notes.none { n -> "left_out" in n }) }
            assertEquals(listOf("da", "db", "dc"), onTarget().take(3))
            bare += "b"
            plays("a", "b", "c", if (mirror) "e" else "f")
            val r = SyncEngine(env).run(job)
            assertNull(r.error)
            assertTrue("${r.notes}", "note_custom_left_out(1,Musica Blu)" in r.notes)
            assertTrue("the rest goes on, and what it holds is not removed: ${onTarget()}", onTarget().containsAll(listOf("da", "db", "dc", if (mirror) "de" else "df")))
        }
    }

    /** In a multi sync the playlist the others copy from: its removals wait before the shared list, so they reach no other. */
    @Test fun inAMultiSyncItsRemovalsReachNobodyWithoutTheUser() = runBlocking {
        Features.build = true
        try {
            SigCache.clear()
            val other = MemoryService("mdst2")
            Providers.testDoubles = listOf(dst, other)
            for (s in listOf(dst, other)) {
                s.catalogue += ('a'..'z').map { Track("${s.id}$it", "Song $it", listOf("Band"), durationMs = 200_000) }
                s.lists["t"] = ArrayList()
            }
            plays("a", "b", "c", "d")
            Nway.create(env, "Mix", listOf(PlaylistRef("custom.1", "p1", "Jazz") to true, PlaylistRef("mdst", "t", "t") to false, PlaylistRef("mdst2", "t", "t") to false))
            suspend fun run() = Nway.run(env, SyncEngine(env), env.store.data.groups.single()).onEach { assertNull("${it.jobName}: ${it.error}", it.error) }
            fun songs() = listOf(dst, other).map { s -> s.lists.getValue("t").map { it.title.last() }.sorted().joinToString("") }
            run()
            assertEquals(listOf("abcd", "abcd"), songs())
            plays("a", "b", "c", "e")
            val held = List(3) { run().sumOf { it.heldBack } }
            assertEquals("the new song goes everywhere, the one gone nowhere", listOf("abcde", "abcde"), songs())
            assertTrue("said at every run: $held", held.all { it > 0 })
        } finally { Features.build = false }
    }

    @Test fun aSecondCopyOnTheTargetIsLeftAlone() = runBlocking {
        val twice = object : MemoryService("mdst") { override val removesSingleEntry = true }
        Providers.testDoubles = listOf(twice)
        plays("a", "b")
        twice.catalogue += listOf("a", "b").map { Track("d$it", "Song $it", listOf("Band"), durationMs = 200_000) }
        twice.lists["t"] = listOf("a" to "1", "b" to "2", "a" to "3").map { (s, n) -> Track("d$s", "Song $s", listOf("Band"), durationMs = 200_000, itemId = n) }.toMutableList()
        SyncEngine(env).run(job())
        assertEquals("the source may hold it twice and show it once", 3, twice.lists.getValue("t").size)
    }

    @Test fun switchedOffThereIsNothing() = runBlocking {
        DiySwitch.force = false
        assertNull(Providers.diy())
        assertNull(Providers.byId("custom.1"))
        assertTrue(Providers.diySourcesOffered().isEmpty())
        plays("a", "b"); target("a", "b", "c")
        val r = SyncEngine(env).run(job())
        assertNotNull(r.error)
        assertEquals(3, onTarget().size)
        assertEquals(0, site.calls.size)
        DiySwitch.force = null
        assertFalse("the switch is off in every build", DiySwitch.shown)
    }

    @Test fun theLogNeverNamesIt() = runBlocking {
        plays("a", "b", "c"); target()
        val job = job()
        SyncEngine(env).run(job)
        plays("a")
        SyncEngine(env).run(job)
        val raw = env.logs.joinToString("\n")
        assertTrue(raw, "[diy] service 1: a playlist, page 1: 200, 3 rows" in raw)
        for (own in listOf(true, false)) {
            val said = com.xlollx.songport.data.PrivateData.of(env, own).clean(raw)
            assertFalse(said, Regex("Musica.?Blu|custom\\.1|u-4711", RegexOption.IGNORE_CASE).containsMatchIn(said))
            assertTrue(said, "do-it-yourself service 1" in said)
        }
    }
}
