package com.xlollx.songport.sync

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections

/**
 * The metadata of every sync (29/11, the empty Lidarr list of a YouTube Music sync to a personal
 * server): source tracks without an ISRC get the catalogue's, kept for the whole run, against a
 * stand-in for Deezer's and MusicBrainz's public APIs. Nothing here reaches the real services.
 */
class MetadataEnrichmentTest {
    private val hits: MutableList<String> = Collections.synchronizedList(ArrayList())
    /** Deezer's answers: status and body by path ("/search", "/track/1"). */
    private var deezer: (String, String) -> Pair<Int, String> = { path, _ ->
        when (path) {
            "/search" -> 200 to """{"data":[{"id":1,"title":"Midnight City","duration":244,"artist":{"name":"M83"},"album":{"title":"Hurry Up, We're Dreaming"}}]}"""
            "/track/1" -> 200 to """{"id":1,"isrc":"FRZ121100001"}"""
            else -> 404 to """{"error":{"code":800,"message":"no data"}}"""
        }
    }
    /** MusicBrainz's answers by path and query. */
    private var musicBrainz: (String, String) -> Pair<Int, String> = { path, _ ->
        if (path == "/ws/2/isrc/FRZ121100001") 200 to """{"recordings":[{"id":"$rec","title":"Midnight City","artist-credit":[{"artist":{"id":"$m83"}}]}]}"""
        else 404 to """{"error":"x"}"""
    }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val path = ex.requestURI.path
            val query = URLDecoder.decode(ex.requestURI.rawQuery.orEmpty(), "UTF-8")
            hits += path
            val (code, body) = if (path.startsWith("/deezer")) deezer(path.removePrefix("/deezer"), query) else musicBrainz(path, query)
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val env = ContractEnv()
    private val rec = "5fb524f1-8cc8-4c04-a921-e34c0a911ea7"
    private val m83 = "11111111-2222-3333-4444-555555555555"

    @Before fun setUp() {
        val base = "http://127.0.0.1:${server.address.port}"
        IsrcOracle.base = "$base/deezer"
        IsrcOracle.pace = Pacer(0)
        IsrcOracle.enabled = true
        IsrcOracle.reset()
        MusicBrainz.base = "$base/ws/2"
        MusicBrainz.pace = Pacer(0)
        MusicBrainz.reset()
    }

    @After fun tearDown() {
        server.stop(0)
        IsrcOracle.base = "https://api.deezer.com"
        IsrcOracle.pace = Pacer(120)
        IsrcOracle.enabled = false
        IsrcOracle.reset()
        MusicBrainz.base = "https://musicbrainz.org/ws/2"
        MusicBrainz.pace = Pacer(1100)
        MusicBrainz.reset()
        Providers.testDoubles = emptyList()
    }

    private val song = Track(id = "s1", title = "Midnight City", artists = listOf("M83"), durationMs = 244_000)

    private fun sync(src: MemoryService, dst: MemoryService): SyncReport = runBlocking {
        Providers.testDoubles = listOf(src, dst)
        dst.lists.getOrPut("t") { ArrayList() }
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef(src.id, "p", "p"), target = PlaylistRef(dst.id, "t", "t")).also { env.store.upsertJob(it) }
        SyncEngine(env).run(job)
    }

    /** A personal server in memory whose files carry MusicBrainz tags: a search answers with the tagged file. */
    private class TaggedServer : MemoryService("subsonic") {
        override val matchesByMbid = true
        override suspend fun search(ctx: Env, track: Track): List<Track> =
            catalogue.filter { c -> c.mbids.any { it in track.mbids } }.ifEmpty { super.search(ctx, track) }
    }

    /** Two targets of one multi sync at work together have the same songs to look up: each is asked once, and each run's limit counts its own questions. */
    @Test fun theSameSongAskedByTwoSyncsAtOnceIsOneQuestion() = runBlocking {
        val songs = (1..20).map { Track(id = "s$it", title = "Midnight City $it", artists = listOf("M83"), durationMs = 244_000) }
        listOf(1, 2, 3).map { async(kotlinx.coroutines.Dispatchers.IO) { IsrcOracle.enrichAll(env, songs) } }.awaitAll()
        assertEquals(20, hits.count { it == "/deezer/search" })
        hits.clear()
        listOf(1, 2, 3).map { async(kotlinx.coroutines.Dispatchers.IO) { MusicBrainz.recordings(env, "FRZ121100001") } }.awaitAll()
        assertEquals(1, hits.size)
    }

    // ------------------------------------------------------------------ towards a personal server

    @Test fun aSyncToAPersonalServerKeepsTheCatalogueMetadataAndLidarrGetsTheArtist() {
        val src = MemoryService("ytm")
        src.lists["p"] = mutableListOf(song.copy(durationMs = 0))
        val r = sync(src, MemoryService("subsonic"))
        val missed = r.unmatchedTracks.single()
        assertEquals("FRZ121100001", missed.isrc)
        assertTrue(missed.isrcDerived)
        assertEquals("Hurry Up, We're Dreaming", missed.album)
        assertEquals(244_000L, missed.durationMs)
        // The list of what is missing, and Lidarr's, read what the run looked up.
        val wants = Wanted.list(env.store.data, { MusicBrainz.known(env, it) })
        assertEquals(listOf(m83), wants.single().artistMbids)
        assertTrue(wants.single().isrcDerived)
        val lidarr = runBlocking { Wanted.Format.LIDARR.export(env, wants) }
        assertEquals(0, lidarr.leftOut)
        assertTrue(lidarr.text, lidarr.text.contains(m83))
        // Saved on the device: the next run asks neither catalogue again.
        val asked = hits.size
        IsrcOracle.reset(); MusicBrainz.reset()
        sync(src, MemoryService("subsonic"))
        assertEquals(asked, hits.size)
    }

    @Test fun aDerivedIsrcFindsTheFileTaggedWithItsRecording() {
        val src = MemoryService("ytm")
        src.lists["p"] = mutableListOf(song)
        val dst = TaggedServer()
        // The library names it otherwise; the tag says it is the same recording.
        dst.catalogue += Track(id = "f1", title = "Midnight City (Album)", artists = listOf("Anthony Gonzalez"), durationMs = 244_500, mbids = listOf(rec))
        val r = sync(src, dst)
        assertTrue(r.unmatched.isEmpty())
        assertEquals(listOf("f1"), dst.lists["t"]!!.map { it.id })
    }

    // ------------------------------------------------------------------ caution

    @Test fun aServicesOwnIsrcIsNeverReplaced() = runBlocking {
        val own = song.copy(isrc = "USAAA0000001")
        assertEquals(own, IsrcOracle.enrich(env, own))
        val src = MemoryService("msrc")
        src.lists["p"] = mutableListOf(own)
        val r = sync(src, MemoryService("subsonic"))
        assertEquals("USAAA0000001", r.unmatchedTracks.single().isrc)
        assertFalse(r.unmatchedTracks.single().isrcDerived)
        assertTrue(hits.none { it.startsWith("/deezer") })
    }

    @Test fun theListNamesASongByTheServicesOwnIsrc() {
        // Two syncs miss the same song: one source gave its ISRC, the other's was looked up (and the same).
        val derived = song.copy(id = "s2", isrc = "USAAA0000001", isrcDerived = true, album = "Hurry Up")
        val own = song.copy(isrc = "USAAA0000001")
        listOf("a" to derived, "b" to own).forEach { (id, t) ->
            env.store.upsertJob(SyncJob(id = id, name = id, source = PlaylistRef("ytm", "p$id", "p"), target = PlaylistRef("subsonic", "t", "t")))
            env.store.addReport(SyncReport(id = "r$id", jobId = id, jobName = id, startedEpoch = 1, durationMs = 1, sourceCount = 1, unmatchedTracks = listOf(t)))
        }
        val w = Wanted.list(env.store.data).single()
        assertEquals("USAAA0000001", w.isrc)
        assertFalse(w.isrcDerived)
        assertEquals(2, w.syncs.size)
    }

    @Test fun aCatalogueLengthThatDisagreesIsNotTaken() = runBlocking {
        // An extended mix of 6 minutes is not the 4-minute single the catalogue found.
        val long = song.copy(title = "Midnight City", durationMs = 360_000)
        val e = IsrcOracle.enrich(env, long)
        assertNull(e.isrc)
        assertFalse(e.isrcDerived)
    }

    /** The catalogue has another song of the album, one word away, or the plain song of a version: its ISRC is not the wanted one's, and would make it sure. */
    @Test fun aSongTheRulesWouldAskAboutLendsNoIsrc() = runBlocking {
        fun catalogue(title: String) { deezer = { path, _ -> if (path == "/search") 200 to """{"data":[{"id":1,"title":"$title","duration":194,"artist":{"name":"Capoverso"},"album":{"title":"Il sarto"}}]}""" else 200 to """{"isrc":"ZZXX12500001"}""" } }
        fun wanted(title: String) = Track(id = title, title = title, artists = listOf("Capoverso"), album = "Il sarto", durationMs = 193_000)
        catalogue("Ultima Lettera Dal Fronte")
        assertEquals(null, IsrcOracle.enrich(env, wanted("Prima Lettera Dal Fronte")).isrc)
        catalogue("Nightjar")
        assertEquals(null, IsrcOracle.enrich(env, wanted("Nightjar: Synthwave Edition")).isrc)
        catalogue("Quarta Lettera Dal Fronte")
        assertEquals("ZZXX12500001", IsrcOracle.enrich(env, wanted("Quarta lettera dal fronte")).isrc)
    }

    @Test fun aDerivedIsrcProvesAMatchOnlyWithTheSameLength() {
        val src = song.copy(isrc = "FRZ121100001", isrcDerived = true)
        val sameLength = Track(id = "d1", title = "Something Else", artists = listOf("Other"), durationMs = 245_000, isrc = "FRZ121100001")
        assertEquals(1.0, Matcher.score(src, sameLength), 0.0001)
        // A remix with the same (looked up) ISRC and another length: scored by name, a stranger.
        val remix = sameLength.copy(id = "d2", durationMs = 410_000)
        assertTrue(Matcher.score(src, remix) < 0.5)
        assertNull(Matcher.TrackIndex(listOf(remix)).best(src))
        // The service's own ISRC stays proof, as before.
        assertEquals(1.0, Matcher.score(src.copy(isrcDerived = false), remix), 0.0001)
        // No length on one side: not proof either.
        assertTrue(Matcher.score(src.copy(durationMs = 0), remix.copy(durationMs = 0)) < 0.5)
    }

    // ------------------------------------------------------------------ what is not asked

    /** A library's files to the server that finds them by path, and one server to another: nothing goes to Deezer before matching. */
    @Test fun localFilesToAPathServerAndServerToServerAskNothing() {
        val pathServer = object : MemoryService("jellyfin") { override val matchesByPath: Boolean get() = true }
        val files = MemoryService("itunes")
        files.lists["p"] = mutableListOf(song.copy(path = "/Users/me/Music/M83/Hurry Up/Midnight City.mp3"))
        sync(files, pathServer)
        val server = MemoryService("subsonic")
        server.lists["p"] = mutableListOf(song)
        sync(server, MemoryService("jellyfin"))
        assertTrue(hits.toString(), hits.none { it.startsWith("/deezer") })
    }

    /** A run asks at most so many new questions; what is remembered costs none, the rest wait for the next runs. */
    @Test fun aRunsLookupsAreCapped() = runBlocking {
        val many = (1..5).map { song.copy(id = "s$it", title = "Song $it") }
        IsrcOracle.enrichAll(env, many, limit = 2)
        assertEquals(2, hits.count { it == "/deezer/search" })
        assertTrue(env.logs.toString(), env.logs.any { it.contains("[isrc]") && it.contains("3 left for the next runs") })
        hits.clear()
        IsrcOracle.enrichAll(env, many, limit = 2)
        assertEquals(2, hits.count { it == "/deezer/search" })
    }

    // ------------------------------------------------------------------ when the catalogue fails

    @Test fun aCatalogueThatDoesNotAnswerLeavesTheSyncAsItWas() {
        deezer = { _, _ -> 503 to "busy" }
        val src = MemoryService("ytm")
        src.lists["p"] = mutableListOf(song, Track(id = "s2", title = "Wait", artists = listOf("M83"), durationMs = 342_000))
        val dst = MemoryService("subsonic")
        dst.catalogue += song.copy(id = "d1")
        val r = sync(src, dst)
        assertEquals(listOf("d1"), dst.lists["t"]!!.map { it.id })
        assertNull(r.error)
        assertNull(r.unmatchedTracks.single().isrc)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("[isrc]") && it.contains("0 of 2") })
    }

    @Test fun aQuotaAnswerIsNotRememberedAsNoIsrc() = runBlocking {
        deezer = { _, _ -> 200 to """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}""" }
        assertNull(IsrcOracle.enrich(env, song).isrc)
        deezer = { path, _ -> if (path == "/search") 200 to """{"data":[{"id":1,"title":"Midnight City","duration":244,"artist":{"name":"M83"},"album":{"title":"Hurry Up"}}]}""" else 200 to """{"isrc":"FRZ121100001"}""" }
        assertEquals("FRZ121100001", IsrcOracle.enrich(env, song).isrc)
    }

    @Test fun theSettingTurnsItOff() {
        env.store.updateSettings { it.copy(isrcLookup = false) }
        val src = MemoryService("ytm")
        src.lists["p"] = mutableListOf(song)
        val r = sync(src, MemoryService("subsonic"))
        assertNull(r.unmatchedTracks.single().isrc)
        assertTrue(hits.isEmpty())
    }

    // ------------------------------------------------------------------ Lidarr by name

    private fun want(artist: String, album: String = "") = Wanted.Want(
        id = "t:$artist", title = "x", artists = listOf(artist), album = album, durationMs = 0, isrc = null,
        recordingMbid = null, artistMbids = emptyList(), syncs = emptyList(), firstSeen = 0, got = false,
    )

    private val ghost = "aaaaaaaa-0000-0000-0000-000000000001"
    private val otherGhost = "aaaaaaaa-0000-0000-0000-000000000002"

    @Test fun lidarrFindsAnArtistWithoutIsrcByExactNameOnly() = runBlocking {
        musicBrainz = { path, query ->
            when {
                path == "/ws/2/artist" && query.contains("Solar Fields") ->
                    200 to """{"artists":[{"id":"$ghost","name":"Solar Fields","score":100},{"id":"$otherGhost","name":"Solar Fields Tribute","score":90}]}"""
                path == "/ws/2/artist" -> 200 to """{"artists":[{"id":"$otherGhost","name":"Somebody Else","score":95}]}"""
                else -> 404 to "{}"
            }
        }
        val out = Wanted.lidarr(env, listOf(want("Solar Fields"), want("Nobody Knows Me")))
        assertEquals(listOf(ghost), out.json.map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content })
        assertEquals(1, out.leftOut)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("1 left out") })
    }

    @Test fun lidarrTellsHomonymsApartByAlbumOrLeavesThemOut() = runBlocking {
        musicBrainz = { path, query ->
            when {
                path == "/ws/2/artist" -> 200 to """{"artists":[{"id":"$ghost","name":"Ghost","score":100},{"id":"$otherGhost","name":"Ghost","score":100}]}"""
                path == "/ws/2/release-group" -> 200 to """{"count":${if (query.contains(ghost) && query.lowercase().contains("opus eponymous")) 1 else 0},"release-groups":[]}"""
                else -> 404 to "{}"
            }
        }
        val byAlbum = Wanted.lidarr(env, listOf(want("Ghost", "Opus Eponymous")))
        assertEquals(listOf(ghost), byAlbum.json.map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content })
        val noAlbum = Wanted.lidarr(env, listOf(want("Ghost")))
        assertTrue(noAlbum.json.isEmpty())
        assertEquals(1, noAlbum.leftOut)
    }

    /** 9e: the band as the source wrote it is asked first ("Nick Cave & The Bad Seeds", not "Nick Cave"); several names fall back to the first. */
    @Test fun lidarrAsksTheWholeNameBeforeItsFirstName() = runBlocking {
        val cave = "aaaaaaaa-0000-0000-0000-000000000003"
        val seeds = "aaaaaaaa-0000-0000-0000-000000000004"
        val daft = "aaaaaaaa-0000-0000-0000-000000000005"
        val asked = Collections.synchronizedList(ArrayList<String>())
        musicBrainz = { path, query ->
            if (path == "/ws/2/artist") asked += query.substringAfter("artist:").substringBefore("&fmt")
            when {
                path != "/ws/2/artist" -> 404 to "{}"
                query.contains("Bad Seeds") -> 200 to """{"artists":[{"id":"$seeds","name":"Nick Cave & The Bad Seeds","score":100},{"id":"$cave","name":"Nick Cave","score":90}]}"""
                query.contains("Pharrell") -> 200 to """{"artists":[{"id":"$daft","name":"Daft Punk","score":80}]}"""
                query.contains("Daft Punk") -> 200 to """{"artists":[{"id":"$daft","name":"Daft Punk","score":100}]}"""
                else -> 200 to """{"artists":[]}"""
            }
        }
        val out = Wanted.lidarr(env, listOf(want("Nick Cave & The Bad Seeds"), want("Daft Punk & Pharrell Williams"), want("Of Mice & Men")))
        val names = out.json.associate { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content to it.jsonObject["ArtistName"]!!.jsonPrimitive.content }
        assertEquals(mapOf(seeds to "Nick Cave & The Bad Seeds", daft to "Daft Punk"), names)
        assertEquals(1, out.leftOut)
        // The band was never asked by half its name.
        assertTrue(asked.toString(), asked.none { it.contains("Of Mice") && !it.contains("Men") })
        assertFalse(asked.toString(), asked.any { it.trim('"') == "Nick Cave" })
    }

    // ------------------------------------------------------------------ 3/12: what later runs found reaches the list

    /** The list as the 2.3 test build's CSV had it: entries first seen before the lookups, no ISRC, no MusicBrainz id. */
    private fun oldEntries(vararg tracks: Track) {
        env.store.upsertJob(SyncJob(id = "old", name = "Liked songs", source = PlaylistRef("ytm", "liked", "Liked"), target = PlaylistRef("jellyfin", "t", "t")))
        env.store.addReport(SyncReport(id = "rold", jobId = "old", jobName = "Liked songs", startedEpoch = 1, durationMs = 1, sourceCount = tracks.size, unmatchedTracks = tracks.toList()))
        Wanted.refresh(env.store)
    }

    @Test fun anEntryFirstSeenBeforeTheLookupsGetsWhatALaterRunFound() {
        oldEntries(Track(id = "s1", title = "Midnight City", artists = listOf("M83")))
        val before = Wanted.list(env.store.data).single()
        assertNull(before.isrc)
        // A later run asked both (and stopped before its report): the answers are on the device.
        runBlocking { IsrcOracle.enrich(env, song.copy(durationMs = 0)); MusicBrainz.recordings(env, "FRZ121100001") }
        val w = Wanted.list(env).single()
        assertEquals("FRZ121100001", w.isrc)
        assertTrue(w.isrcDerived)
        assertEquals("Hurry Up, We're Dreaming", w.album)
        assertEquals(244_000L, w.durationMs)
        assertEquals(rec, w.recordingMbid)
        assertEquals(listOf(m83), w.artistMbids)
        // The same entry: its first sighting and its tick stay its own.
        assertEquals(before.id, w.id)
        assertEquals(before.firstSeen, w.firstSeen)
        val csv = Wanted.Format.CSV.encode(listOf(w))
        assertTrue(csv, csv.contains("FRZ121100001") && csv.contains(rec) && csv.contains("Hurry Up"))
        assertEquals(1, Wanted.mark(env.store, listOf(w.id), true))
        assertTrue(Wanted.list(env).isEmpty())
    }

    @Test fun aRunToTheServerLooksUpTheOldEntriesToo() {
        oldEntries(Track(id = "s1", title = "Midnight City", artists = listOf("M83")))
        runBlocking { IsrcOracle.enrich(env, song.copy(durationMs = 0)) }
        assertNull(MusicBrainz.known(env, "FRZ121100001"))
        // Another sync to the server, with nothing missing of its own.
        val own = Track(id = "x1", title = "Wait", artists = listOf("M83"), durationMs = 342_000, isrc = "FRZ121100002")
        val src = MemoryService("msrc").apply { lists["p"] = mutableListOf(own) }
        val dst = MemoryService("subsonic").apply { catalogue += own.copy(id = "d1") }
        assertNull(sync(src, dst).error)
        assertTrue(hits.toString(), "/ws/2/isrc/FRZ121100001" in hits)
        assertEquals(listOf(m83), Wanted.list(env).single().artistMbids)
    }

    private val solar = "aaaaaaaa-0000-0000-0000-000000000011"
    private val cbl = "aaaaaaaa-0000-0000-0000-000000000012"

    /** The list of the 3/12 CSV (no ISRC, no MusicBrainz id anywhere) gives Lidarr its artists by name, and never an empty file. */
    @Test fun aListWithoutIsrcsGivesLidarrItsArtistsByName() = runBlocking {
        musicBrainz = { path, query ->
            when {
                path != "/ws/2/artist" -> 404 to "{}"
                query.contains("Solar Fields") -> 200 to """{"artists":[{"id":"$solar","name":"Solar Fields","score":100}]}"""
                query.contains("Carbon Based Lifeforms") -> 200 to """{"artists":[{"id":"$cbl","name":"Carbon Based Lifeforms","score":100}]}"""
                else -> 200 to """{"artists":[]}"""
            }
        }
        oldEntries(
            Track(id = "1", title = "Monolith", artists = listOf("Solar Fields"), album = "Movements"),
            Track(id = "2", title = "Sundown", artists = listOf("Carbon Based Lifeforms")),
            Track(id = "3", title = "Interloper", artists = listOf("Carbon Based Lifeforms")),
            Track(id = "4", title = "Nobody", artists = listOf("Nobody Knows Me")),
        )
        val wants = Wanted.list(env)
        assertTrue(wants.all { it.isrc == null && it.artistMbids.isEmpty() })
        val out = Wanted.Format.LIDARR.export(env, wants)
        val ids = kotlinx.serialization.json.Json.parseToJsonElement(out.text).let { it as kotlinx.serialization.json.JsonArray }
            .map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content }
        assertEquals("by artist, as the list", listOf(cbl, solar), ids)
        assertEquals(1, out.leftOut)
        // Remembered: the folder's list has them with no request.
        val asked = hits.size
        assertEquals(listOf(cbl, solar), Wanted.lidarrKnown(env, wants).json.map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content })
        assertEquals(asked, hits.size)
    }

    @Test fun aMusicBrainzThatDoesNotAnswerGivesAnEmptyListNotAnEmptyFile() = runBlocking {
        musicBrainz = { _, _ -> 503 to "busy" }
        oldEntries(Track(id = "1", title = "Monolith", artists = listOf("Solar Fields")), Track(id = "2", title = "Sundown", artists = listOf("Carbon Based Lifeforms")))
        val out = Wanted.Format.LIDARR.export(env, Wanted.list(env))
        assertEquals("[]", out.text)
        assertEquals(2, out.leftOut)
    }

    // ------------------------------------------------------------------ 4/12: the user's Lidarr list

    private fun byIsrc(artists: List<String>, ids: List<String>, isrc: String? = null, derived: Boolean = false, recording: String? = null, n: Int = 0) = Wanted.Want(
        id = "isrc:$isrc:$n:${ids.joinToString()}", title = "t$n", artists = artists, album = "", durationMs = 0, isrc = isrc, isrcDerived = derived,
        recordingMbid = recording, artistMbids = ids, syncs = emptyList(), firstSeen = 0, got = false,
    )
    private fun ids(l: Wanted.LidarrList) = l.json.map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content }
    private fun mb(n: Int) = "bbbbbbbb-0000-0000-0000-%012d".format(n)

    /** Whatever the lookups by name do (off, out of time, not answering), the artists the ISRCs led to are in the list. */
    @Test fun theArtistsOfTheIsrcsAreAlwaysInTheList() = runBlocking {
        musicBrainz = { _, _ -> 503 to "busy" }
        val wants = listOf(byIsrc(listOf("M83"), listOf(m83), n = 1), want("Solar Fields"), want("Nobody Knows Me"))
        assertEquals(listOf(m83), ids(Wanted.lidarr(env, wants, lookUp = false)))
        assertEquals(listOf(m83), ids(Wanted.lidarr(env, wants, budgetMs = -1)))
        assertEquals(listOf(m83), ids(Wanted.lidarr(env, wants)))
        IsrcOracle.enabled = false
        assertEquals(listOf(m83), ids(Wanted.lidarr(env, wants)))
        assertEquals(listOf(m83), Wanted.lidarr(wants).map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content })
        assertTrue(Wanted.Format.LIDARR.exportKnown(env, wants).text.contains(m83))
    }

    /** "Of Monsters and Men" three times under three ids: the one most entries lead to stays, the others are left out. */
    @Test fun oneIdPerNameUnlessEachHasAServiceIsrc() = runBlocking {
        val wants = listOf(
            byIsrc(listOf("Of Monsters and Men"), listOf(mb(1)), "ISRC00000001", derived = true, n = 1),
            byIsrc(listOf("Of Monsters and Men"), listOf(mb(2)), "ISRC00000002", derived = true, n = 2),
            byIsrc(listOf("Of Monsters and Men"), listOf(mb(2)), "ISRC00000003", derived = true, n = 3),
            byIsrc(listOf("Of Monsters and Men"), listOf(mb(3)), "ISRC00000004", derived = true, n = 4),
            byIsrc(listOf("Volbeat"), listOf(mb(4)), "ISRC00000005", derived = true, n = 5),
            byIsrc(listOf("Volbeat"), listOf(mb(5)), "ISRC00000006", recording = rec, n = 6),
        )
        val out = Wanted.lidarr(env, wants, lookUp = false)
        assertEquals("the most entries; the service's own ISRC over a looked up one", listOf(mb(2), mb(5)), ids(out))
        assertEquals(3, out.leftOut)
        assertEquals(listOf(mb(2), mb(5)), Wanted.lidarr(wants).map { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content })
        // Two real namesakes: each with a service's ISRC of one recording.
        val ghosts = listOf(byIsrc(listOf("Ghost"), listOf(ghost), "ISRC00000007", recording = rec, n = 7), byIsrc(listOf("Ghost"), listOf(otherGhost), "ISRC00000008", recording = rec, n = 8))
        assertEquals(listOf(ghost, otherGhost), ids(Wanted.lidarr(env, ghosts, lookUp = false)))
    }

    /** A credit of several people is never one artist's name, nor asked whole: its first name is. */
    @Test fun aCreditOfSeveralIsSplit() = runBlocking {
        val bronski = "aaaaaaaa-0000-0000-0000-000000000009"
        val asked = Collections.synchronizedList(ArrayList<String>())
        musicBrainz = { path, query ->
            if (path == "/ws/2/artist") asked += query.substringAfter("artist:").substringBefore("&fmt")
            when {
                path == "/ws/2/artist" && query.contains("Bronski Beat") && !query.contains("Mixed") -> 200 to """{"artists":[{"id":"$bronski","name":"Bronski Beat","score":100}]}"""
                else -> 200 to """{"artists":[]}"""
            }
        }
        val gue = byIsrc(listOf("Guè, ANNA, Sfera Ebbasta"), listOf(mb(9)), n = 9)
        val out = Wanted.lidarr(env, listOf(gue, want("Bronski Beat, Mixed By: Harvey Goldberg")))
        val names = out.json.associate { it.jsonObject["MusicBrainzId"]!!.jsonPrimitive.content to it.jsonObject["ArtistName"]!!.jsonPrimitive.content }
        assertEquals(mapOf(mb(9) to "Guè", bronski to "Bronski Beat"), names)
        assertTrue(asked.toString(), asked.none { it.contains(",") || it.contains("Mixed") })
        assertEquals(listOf("Guè", "ANNA", "Sfera Ebbasta"), Wanted.credits("Guè, ANNA, Sfera Ebbasta"))
        assertEquals(listOf("WWE", "Motörhead"), Wanted.credits("WWE, Motörhead"))
        assertEquals(listOf("Calvin Harris", "Dua Lipa"), Wanted.credits("Calvin Harris feat. Dua Lipa"))
        for (one in listOf("Tyler, The Creator", "Earth, Wind & Fire", "Of Monsters and Men", "Sammy Davis, Jr.", "Dimitri Vegas & Like Mike", "AC/DC", "Lil Nas X", "Sixx:A.M."))
            assertEquals(one, listOf(one), Wanted.credits(one))
    }
}
