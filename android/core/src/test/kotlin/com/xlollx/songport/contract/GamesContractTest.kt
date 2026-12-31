package com.xlollx.songport.contract

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.providers.BeatSaberProvider
import com.xlollx.songport.providers.OsuProvider
import com.xlollx.songport.providers.ServiceCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** osu! (API v2, client credentials) as a read-only source; answers written from the documented shapes. */
class OsuContractTest : ContractTest() {
    private val osu = OsuProvider()

    @Before fun fast() { OsuProvider.pace = Pacer(0) }
    @After fun slow() { OsuProvider.pace = Pacer(1000) }

    private fun grant() = json("""{"token_type":"Bearer","expires_in":86400,"access_token":"BEARER1"}""")
    private fun user() = json("""{"id":2,"username":"peppy"}""")
    private fun set(id: Long, artist: String, title: String) = """{"id":$id,"artist":"$artist","title":"$title","artist_unicode":"x","title_unicode":"y","creator":"m"}"""

    private fun signIn() { grant(); user(); runBlocking { osu.login(env, "", "peppy", "12345:SECRET") }; next(); next() }

    @Test fun inGamesCategoryAndLoginKeepsClientAndUser() = runBlocking {
        assertEquals(ServiceCatalog.Category.GAMES, osu.category)
        grant(); user()
        osu.login(env, "", "peppy", " 12345 : SECRET ")
        val g = next()
        assertCall(g, "POST", "osu.ppy.sh", "/oauth/token")
        assertEquals(mapOf("client_id" to "12345", "client_secret" to "SECRET", "grant_type" to "client_credentials", "scope" to "public"), g.form())
        val u = next()
        assertCall(u, "GET", "osu.ppy.sh", "/api/v2/users/@peppy")
        assertEquals("Bearer BEARER1", u.getHeader("Authorization"))
        assertEquals("peppy", osu.accountName(env))
    }

    @Test fun aRefusedApplicationIsSaidPlainly() {
        json("""{"error":"invalid_client"}""", 401)
        try { runBlocking { osu.login(env, "", "peppy", "1:bad") }; fail() } catch (e: ProviderException) { assertEquals("osu_login_invalid", e.message) }
    }

    @Test fun favouritesAreReadByPagesAndCleaned() = runBlocking {
        signIn()
        val first = (1..50).joinToString(",") { set(it.toLong(), "Artist $it", "Song $it") }.replace("Song 1\"", "Song 1 (TV Size)\"")
        json("[$first]")
        json("[${set(51, "A feat. B", "Last [Cut Ver.]")},${set(1, "dup", "dup")}]")
        val ts = osu.tracks(env, OsuProvider.FAVOURITE)
        val r1 = next(); assertCall(r1, "GET", "osu.ppy.sh", "/api/v2/users/2/beatmapsets/favourite")
        assertEquals("50", r1.query("limit")); assertEquals("0", r1.query("offset"))
        assertEquals("50", next().query("offset"))
        assertEquals(51, ts.size)
        assertEquals("Song 1", ts[0].title); assertEquals("osu:1", ts[0].id)
        assertEquals("Last", ts[50].title); assertEquals(listOf("A", "B"), ts[50].artists)
        assertEquals("https://osu.ppy.sh/beatmapsets/7", osu.trackUrl(env, "osu:7"))
    }

    @Test fun mostPlayedTakesTheSetOfEachBeatmapOnce() = runBlocking {
        signIn()
        json("""[{"beatmap_id":1,"count":90,"beatmapset":${set(10, "X", "One")}},{"beatmap_id":2,"count":80,"beatmapset":${set(10, "X", "One")}},{"beatmap_id":3,"count":5,"beatmapset":${set(11, "Y", "Two")}}]""")
        val ts = osu.tracks(env, OsuProvider.MOST_PLAYED)
        assertCall(next(), "GET", "osu.ppy.sh", "/api/v2/users/2/beatmapsets/most_played")
        assertEquals(listOf("One", "Two"), ts.map { it.title })
    }

    @Test fun featuredArtistsFollowTheCursor() = runBlocking {
        signIn()
        json("""{"beatmapsets":[${set(1, "F1", "T1")}],"cursor_string":"CUR","total":2}""")
        json("""{"beatmapsets":[${set(2, "F2", "T2")}],"cursor_string":null,"total":2}""")
        val ts = osu.tracks(env, OsuProvider.FEATURED)
        val a = next(); assertCall(a, "GET", "osu.ppy.sh", "/api/v2/beatmapsets/search"); assertEquals("featured_artists", a.query("c"))
        assertEquals("CUR", next().query("cursor_string"))
        assertEquals(2, ts.size)
        noMoreRequests()
    }
}

/** osu! as a target: beatmapsets searched with the same token, the files written to the games folder. */
class OsuTargetContractTest : ContractTest() {
    private val osu = OsuProvider()

    @Before fun fast() { OsuProvider.pace = Pacer(0) }
    @After fun slow() { OsuProvider.pace = Pacer(1000) }

    private fun md5(n: Int) = n.toString(16).padStart(32, '0')
    private fun set(id: Long, artist: String, title: String, status: String, fav: Int, vararg sums: String) =
        """{"id":$id,"artist":"$artist","title":"$title","status":"$status","favourite_count":$fav,"beatmaps":[${sums.joinToString(",") { """{"id":1,"checksum":"$it"}""" }}]}"""

    private fun signIn() { json("""{"access_token":"B","expires_in":86400}"""); json("""{"id":2,"username":"peppy"}"""); runBlocking { osu.login(env, "", "peppy", "1:S") }; next(); next() }

    @Test fun canBeATargetNowAndTheCollectionFileIsStablesFormat() {
        assertTrue(osu.canWrite && osu.canCreatePlaylists && osu.beta)
        // version, one collection "Mix", two beatmaps; a string is 0x0b, its length, the bytes.
        val b = OsuProvider.collectionDb("Mix", listOf(md5(1), md5(2), md5(1)))
        val expected = java.io.ByteArrayOutputStream().apply {
            write(byteArrayOf(0x60, 0x63, 0x34, 0x01)); write(byteArrayOf(1, 0, 0, 0)); write(byteArrayOf(0x0b, 3)); write("Mix".toByteArray())
            write(byteArrayOf(2, 0, 0, 0)); for (n in 1..2) { write(byteArrayOf(0x0b, 32)); write(md5(n).toByteArray()) }
        }.toByteArray()
        assertEquals(expected.toList(), b.toList())
    }

    @Test fun searchPicksRankedFirstAndTheMatcherTakesTheBestSet() = runBlocking {
        signIn()
        json("""{"beatmapsets":[${set(10, "Camellia", "Slime", "graveyard", 99, md5(10))},${set(11, "Camellia", "Slime (TV Size)", "ranked", 3, md5(11), md5(12))},${set(12, "Other", "Different", "ranked", 9)}]}""")
        val found = osu.search(env, Track(id = "x", title = "Slime", artists = listOf("Camellia")))
        val r = next(); assertCall(r, "GET", "osu.ppy.sh", "/api/v2/beatmapsets/search"); assertEquals("Camellia Slime", r.query("q")); assertEquals("any", r.query("s"))
        // Ranked ones first (the more favourited before), the graveyard one last; the matcher then scores them.
        assertEquals(listOf("osu:12", "osu:11", "osu:10"), found.map { it.id })
        assertEquals("Slime", found[1].title); assertEquals(md5(11) + "," + md5(12), found[1].uri)
        assertEquals(null, found[0].uri)
        assertEquals("osu:11", com.xlollx.songport.sync.Matcher.bestScored(Track(id = "x", title = "Slime", artists = listOf("Camellia")), found, 0.5)?.track?.id)
    }

    @Test fun aPlaylistBecomesACollectionAndALinkList() = runBlocking {
        signIn()
        val files = HashMap<String, ByteArray>().also { env.gamesFiles = it }
        files["Mix.collection.db"] = byteArrayOf(1)   // the user's own: never overwritten
        val pl = osu.createPlaylist(env, "Mix", "")
        assertEquals("out:Mix (2)", pl.id)
        val t = Track(id = "osu:11", title = "Slime", artists = listOf("Camellia"), uri = md5(11))
        // A match of an earlier run comes back without its MD5s: asked of the set.
        json(set(12, "A", "B", "ranked", 1, md5(12), md5(13)))
        osu.addTracks(env, pl.id, listOf(t, Track(id = "osu:12", title = "B")))
        assertCall(next(), "GET", "osu.ppy.sh", "/api/v2/beatmapsets/12")
        assertEquals(listOf<Byte>(1), files.getValue("Mix.collection.db").toList())
        assertEquals(OsuProvider.collectionDb("Mix", listOf(md5(11), md5(12), md5(13))).toList(), files.getValue("Mix (2).collection.db").toList())
        assertEquals("https://osu.ppy.sh/beatmapsets/11\nhttps://osu.ppy.sh/beatmapsets/12\n", String(files.getValue("Mix (2).osu.txt")))
        assertEquals(listOf("osu:11", "osu:12"), osu.tracks(env, pl.id).map { it.id })
        assertTrue(osu.playlists(env).any { it.id == pl.id && it.trackCount == 2 })
        osu.removeTracks(env, pl.id, listOf(t))
        assertEquals("https://osu.ppy.sh/beatmapsets/12\n", String(files.getValue("Mix (2).osu.txt")))
        noMoreRequests()
    }

    @Test fun noFolderIsSaidBeforeAnySearching() {
        try { runBlocking { osu.createPlaylist(env, "Mix", "") }; fail() } catch (e: ProviderException) { assertEquals("games_folder_missing", e.message) }
    }
}

/** Beat Saber as a target: BeatSaver search and the .bplist file. */
class BeatSaverTargetContractTest : ContractTest() {
    private val bs = BeatSaberProvider()

    @Before fun fast() { BeatSaberProvider.pace = Pacer(0) }
    @After fun slow() { BeatSaberProvider.pace = Pacer(400) }

    private fun map(key: String, hash: String, name: String, author: String, score: Double, extra: String = "") =
        """{"id":"$key","name":"$name","metadata":{"songName":"$name","songSubName":"","songAuthorName":"$author","levelAuthorName":"m"},"stats":{"score":$score},"ranked":false$extra,
        "versions":[{"hash":"old$hash","key":"$key","state":"Published","createdAt":"2019-01-01T00:00:00Z"},{"hash":"$hash","key":"$key","state":"Published","createdAt":"2020-01-01T00:00:00Z"}]}"""

    @Test fun canBeATarget() = assertTrue(bs.canWrite && bs.canCreatePlaylists && bs.beta)

    @Test fun searchOrdersCuratedAndRankedThenRating() = runBlocking {
        json("""{"docs":[${map("a", "aa", "Song", "Band", 0.9)},${map("b", "bb", "Song", "Band", 0.5, ""","curator":{"id":1}""")},${map("c", "cc", "Song", "Band", 0.95)},{"id":"d","metadata":{"songName":"No version"},"versions":[]}]}""")
        val found = bs.search(env, Track(id = "x", title = "Song", artists = listOf("Band")))
        val r = next(); assertCall(r, "GET", "api.beatsaver.com", "/search/text/0"); assertEquals("Band Song", r.query("q")); assertEquals("Relevance", r.query("sortOrder"))
        assertEquals(listOf("bs:bb", "bs:cc", "bs:aa"), found.map { it.id })
        assertEquals("b", found[0].uri); assertEquals(listOf("Band"), found[0].artists)
    }

    @Test fun aPlaylistBecomesABplist() = runBlocking {
        val files = HashMap<String, ByteArray>().also { env.gamesFiles = it }
        val pl = bs.createPlaylist(env, "Road: trip", "")
        assertEquals("out:Road_ trip", pl.id)
        bs.addTracks(env, pl.id, listOf(
            Track(id = "bs:abc123", title = "Song", artists = listOf("Band"), uri = "1a2b"),
            Track(id = "bs:def456", title = "Earlier match"),
        ))
        val j = parseJson(String(files.getValue("Road_ trip.bplist")))
        assertEquals("Road: trip", j["playlistTitle"].str); assertEquals("Trackhop", j["playlistAuthor"].str)
        val songs = j["songs"].arr
        assertEquals(listOf("ABC123", "DEF456"), songs.map { it["hash"].str })
        assertEquals("1a2b", songs[0]["key"].str); assertEquals(null, songs[1]["key"].str); assertEquals("Earlier match", songs[1]["songName"].str)
        assertEquals(listOf("bs:abc123", "bs:def456"), bs.tracks(env, pl.id).map { it.id })
        bs.removeTracks(env, pl.id, listOf(Track(id = "bs:abc123", title = "")))
        assertEquals(listOf("DEF456"), parseJson(String(files.getValue("Road_ trip.bplist")))["songs"].arr.map { it["hash"].str })
    }

    @Test fun noFolderIsSaidBeforeAnySearching() {
        try { runBlocking { bs.createPlaylist(env, "Mix", "") }; fail() } catch (e: ProviderException) { assertEquals("games_folder_missing", e.message) }
    }
}

/** Beat Saber: ScoreSaber and BeatLeader public APIs, shapes as the live APIs answer. */
class BeatSaberContractTest : ContractTest() {
    private val bs = BeatSaberProvider()

    @Before fun fast() { BeatSaberProvider.pace = Pacer(0) }
    @After fun slow() { BeatSaberProvider.pace = Pacer(400) }

    private fun ssScore(hash: String, name: String, sub: String, author: String) =
        """{"score":{"id":1,"rank":1},"leaderboard":{"id":9,"songHash":"$hash","songName":"$name","songSubName":"$sub","songAuthorName":"$author","levelAuthorName":"mapper"}}"""

    private fun signIn() {
        json("""{"id":"76561198333869741","name":"cerret"}""")
        runBlocking { bs.login(env, "", "https://scoresaber.com/u/76561198333869741", "") }
        next()
    }

    @Test fun playerIdComesFromALinkOrTheNumber() {
        assertEquals("76561198333869741", BeatSaberProvider.playerId("https://scoresaber.com/u/76561198333869741?page=2"))
        assertEquals("76561198333869741", BeatSaberProvider.playerId("https://www.beatleader.xyz/u/76561198333869741/"))
        assertEquals("76561198333869741", BeatSaberProvider.playerId(" 76561198333869741 "))
        assertEquals(null, BeatSaberProvider.playerId("cerret"))
        assertEquals("76561198333869741", BeatSaberProvider.playerId("https://beatleader.com/u/76561198333869741/scores?sort=top"))
        assertEquals("nsgolova", BeatSaberProvider.beatLeaderAlias("https://beatleader.com/u/nsgolova"))
        assertEquals(null, BeatSaberProvider.beatLeaderAlias("https://beatleader.com/u/76561198333869741"))
        assertEquals(null, BeatSaberProvider.beatLeaderAlias("https://scoresaber.com/u/cerret"))
    }

    @Test fun aBeatLeaderAliasLinkIsTurnedIntoTheId() {
        json("""{"id":"76561198059961776","name":"NSGolova","alias":"nsgolova"}""")
        json("""{"id":"76561198059961776","name":"NSGolova"}""")
        runBlocking { bs.login(env, "", "https://beatleader.com/u/nsgolova", "") }
        assertCall(next(), "GET", "api.beatleader.xyz", "/player/nsgolova")
        next()
        assertEquals("NSGolova", bs.accountName(env))
    }

    @Test fun loginNamesThePlayerAndRefusesWhatIsNoId() {
        assertEquals(com.xlollx.songport.providers.ServiceCatalog.Category.GAMES, bs.category)
        signIn()
        assertEquals("cerret", bs.accountName(env))
        try { runBlocking { bs.login(env, "", "cerret", "") }; fail() } catch (e: ProviderException) { assertEquals("beatsaber_id_invalid", e.message) }
    }

    @Test fun scoreSaberTopPlaysGiveOneSongPerMap() = runBlocking {
        signIn()
        json("""{"playerScores":[${ssScore("AA", "SLIME INCIDENT", "", "Camellia")},${ssScore("AA", "SLIME INCIDENT", "", "Camellia")},
            ${ssScore("BB", "Song", "(feat. Singer)", "Band")},${ssScore("CC", "Custom", "", "")}],"metadata":{"total":4,"page":1,"itemsPerPage":50}}""")
        val ts = bs.tracks(env, BeatSaberProvider.SS_TOP)
        val r = next(); assertCall(r, "GET", "scoresaber.com", "/api/player/76561198333869741/scores")
        assertEquals("top", r.query("sort"))
        assertEquals(listOf("SLIME INCIDENT", "Song (feat. Singer)", "Custom"), ts.map { it.title })
        assertEquals(listOf("Camellia"), ts[0].artists); assertTrue(ts[2].artists.isEmpty())
        noMoreRequests()
    }

    @Test fun beatLeaderRecentPlaysPageUntilTheTotal() = runBlocking {
        signIn()
        fun item(h: String, n: String) = """{"leaderboard":{"song":{"hash":"$h","name":"$n","subName":"","author":"Au $n","mapper":"m"}}}"""
        json("""{"metadata":{"itemsPerPage":50,"page":1,"total":51},"data":[${(1..50).joinToString(",") { item("h$it", "S$it") }}]}""")
        json("""{"metadata":{"itemsPerPage":50,"page":2,"total":51},"data":[${item("h51", "Last (TV Size)")}]}""")
        val ts = bs.tracks(env, BeatSaberProvider.BL_RECENT)
        val r = next(); assertCall(r, "GET", "api.beatleader.xyz", "/player/76561198333869741/scores"); assertEquals("date", r.query("sortBy"))
        assertEquals("2", next().query("page"))
        assertEquals(51, ts.size); assertEquals("Last", ts[50].title)
        noMoreRequests()
    }
}

/** Clone Hero / YARG songs folder as a source, and the truck games' live_streams.sii; from small fixture folders. */
class CloneHeroAndTruckTest : ContractTest() {
    private fun songs(root: java.io.File, dir: String, ini: String) {
        val d = java.io.File(root, dir).apply { mkdirs() }
        java.io.File(d, "song.ini").writeText(ini)
    }

    @Test fun songsFolderBecomesAllAndSetlistPlaylists() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("ch").toFile()
        try {
            songs(root, "Rock Pack/A - One", "﻿[Song]\nname = One\nartist = <b>Band A</b>\nalbum = First\nyear = 2001\nsong_length = 180500\n")
            songs(root, "Rock Pack/B - Two", "[song]\nName=Two\nArtist=Band B\n")
            songs(root, "Loose", "[song]\nname = Three\nartist = C\n")
            songs(root, "Broken", "[song]\nartist = nobody\n")
            val ch = com.xlollx.songport.providers.CloneHeroProvider()
            assertEquals(ServiceCatalog.Category.GAMES, ch.category)
            try { ch.playlists(env); fail() } catch (e: ProviderException) { assertEquals("clonehero_folder_missing", e.message) }
            (env as ContractEnv).songs = ch.fromDir(root)
            val lists = ch.playlists(env)
            assertEquals(listOf("Clone Hero songs" to 3, "Rock Pack" to 2), lists.map { it.name to it.trackCount })
            val all = ch.tracks(env, "all")
            val one = all.first { it.title == "One" }
            assertEquals(listOf("Band A"), one.artists); assertEquals("First", one.album); assertEquals(180500L, one.durationMs)
            assertEquals(setOf("One", "Two"), ch.tracks(env, "set:Rock Pack").map { it.title }.toSet())
        } finally { root.deleteRecursively() }
    }

    private fun file(root: java.io.File, path: String, text: String, charset: java.nio.charset.Charset = Charsets.UTF_8) =
        java.io.File(root, path).apply { parentFile.mkdirs() }.writeText(text, charset)

    @Test fun stepManiaPacksAndCoursesBecomePlaylists() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("sm").toFile()
        try {
            // Both formats of one song: the newer one counts, once. Its steps are not read.
            file(root, "Songs/First Pack/One/one.ssc", "#VERSION:0.83;\n#TITLE:One \\#1;\n#SUBTITLE:(TV Size);\n#ARTIST:Band A feat. Singer; // who\n#GENRE:Pop;\n#BPMS:0.000=128.000,\n16.000=128.000;\n#NOTEDATA:;\n#TITLE:Not this;\n")
            file(root, "Songs/First Pack/One/one.sm", "#TITLE:Older;#ARTIST:Band A;")
            // A ; forgotten, two tempos, and the older encoding.
            file(root, "Songs/First Pack/Two/two.sm", "#TITLE:Café\n#ARTIST:Band B;\n#DISPLAYBPM:90:180;\n#BPMS:0=90,8=180;\n#NOTES:\n dance-single:\n", charset("windows-1252"))
            file(root, "AdditionalSongs/Second Pack/Three/three.dwi", "#TITLE:Three;\n#ARTIST:C;\n#BPM:140.4;\n#SINGLE:BASIC:1:0000;\n")
            file(root, "Songs/Second Pack/Broken/b.sm", "nothing here")
            file(root, "Cache/Songs/x/y.ssc", "#TITLE:A copy the game made;")
            file(root, "Courses/Mine/best.crs", "#COURSE:My course;\n#SONG:Second Pack/Three:Medium;\n#SONG:*:Hard;\n#SONG:First Pack/One:Hard;\n#SONG:First Pack/Gone:Hard;\n")
            file(root, "Courses/Mine/random.crs", "#COURSE:Random;\n#SONG:First Pack/*:Hard;\n")
            val sm = com.xlollx.songport.providers.StepManiaProvider()
            assertEquals(ServiceCatalog.Category.GAMES, sm.category)
            try { sm.playlists(env); fail() } catch (e: ProviderException) { assertEquals("stepmania_folder_missing", e.message) }
            (env as ContractEnv).songs = sm.fromDir(root)
            assertEquals(listOf("StepMania songs" to 3, "First Pack" to 2, "Second Pack" to 1, "My course" to 2), sm.playlists(env).map { it.name to it.trackCount })
            val all = sm.tracks(env, "all").associateBy { it.title }
            val one = all.getValue("One #1")
            assertEquals(listOf("Band A", "Singer"), one.artists); assertEquals("Pop", one.genre); assertEquals(128, one.bpm)
            assertEquals("no single tempo", 0, all.getValue("Café").bpm); assertEquals(listOf("Band B"), all.getValue("Café").artists)
            assertEquals(140, all.getValue("Three").bpm)
            assertEquals("in the course's order", listOf("Three", "One #1"), sm.tracks(env, sm.playlists(env).last().id).map { it.title })
            // The Songs folder alone: the same packs, no courses.
            env.songs = sm.fromDir(java.io.File(root, "Songs"))
            assertEquals(listOf("StepMania songs" to 2, "First Pack" to 2), sm.playlists(env).map { it.name to it.trackCount })
        } finally { root.deleteRecursively() }
    }

    /** A file of a stranger: only its start is read, and nothing in it stops the others. */
    @Test fun aHugeOrBrokenStepFileIsNoTrouble() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("sm").toFile()
        try {
            file(root, "P/Big/big.sm", "#TITLE:Big;\n#NOTES:" + "0000\n".repeat(400_000))
            file(root, "P/Odd/odd.sm", "#TITLE:Odd\\")
            file(root, "P/Marks/m.sm", "#".repeat(200_000)); file(root, "P/Empty/e.ssc", "")
            val sm = com.xlollx.songport.providers.StepManiaProvider()
            (env as ContractEnv).songs = sm.fromDir(root)
            assertTrue(env.songs!!.songs().all { it.text.length <= 128 * 1024 })
            assertEquals(setOf("Big", "Odd\\"), sm.tracks(env, "all").mapTo(HashSet()) { it.title })
        } finally { root.deleteRecursively() }
    }

    @Test fun liveStreamsSiiIsWrittenAndNeverOverwritten() {
        val st = listOf(
            com.xlollx.songport.model.RadioStation("Radio \"One\" | Rock", "http://a.example/live"),
            com.xlollx.songport.model.RadioStation("Two", "http://b.example/s.mp3"),
            com.xlollx.songport.model.RadioStation("No stream", ""),
        )
        assertEquals(
            "SiiNunit\n{\nlive_stream_def : _nameless.1c0.7e55 {\n stream_data: 2\n" +
                " stream_data[0]: \"http://a.example/live|Radio One Rock|Various||128|0\"\n" +
                " stream_data[1]: \"http://b.example/s.mp3|Two|Various||128|0\"\n}\n}\n",
            com.xlollx.songport.sync.TruckRadio.sii(st),
        )
        val files = mutableMapOf("live_streams.sii" to "mine".toByteArray())
        val sink = object : com.xlollx.songport.sync.WantedFolder.Sink {
            override fun names() = files.keys.toSet()
            override fun write(name: String, mime: String, bytes: ByteArray) { files[name] = bytes }
            override fun delete(name: String) { files.remove(name) }
        }
        assertEquals("live_streams (2).sii", com.xlollx.songport.sync.TruckRadio.write(sink, st))
        assertEquals("live_streams (3).sii", com.xlollx.songport.sync.TruckRadio.write(sink, st))
        assertEquals("mine", String(files["live_streams.sii"]!!))
        assertEquals(null, com.xlollx.songport.sync.TruckRadio.write(sink, emptyList()))
    }
}
