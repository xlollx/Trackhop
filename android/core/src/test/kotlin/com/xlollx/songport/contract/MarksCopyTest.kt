package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.FunkwhaleProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.SongMarks
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.sync.MarksCopy
import com.xlollx.songport.sync.MarksCopy.Choice
import com.xlollx.songport.sync.MarksCopy.Rule
import com.xlollx.songport.sync.MarksCopy.What
import com.xlollx.songport.sync.MemoryService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stars and play counts from one home server to another ([MarksCopy], [SongMarks]): nothing lowered nor erased unless the user says so. */
class MarksCopyTest : ContractTest() {
    /** A home server in memory: what it holds, and what is written to it. */
    private class Home(id: String, override val setsPlays: Boolean = true, override val setsStars: Boolean = true) : MemoryService(id), SongMarks {
        val songs = LinkedHashMap<String, SongMarks.Marked>()
        val albums = LinkedHashMap<String, SongMarks.Marked>()
        val writes = ArrayList<String>()
        var refuse = false
        fun song(id: String, title: String, stars: Int = 0, plays: Int = 0, artist: String = "Band") = apply { songs[id] = SongMarks.Marked(Track(id, title, listOf(artist), "Album", 200_000), stars, plays) }
        fun album(id: String, title: String, stars: Int) = apply { albums[id] = SongMarks.Marked(Track(id, title, listOf("Band"), kind = Track.KIND_ALBUM), stars, 0) }
        override suspend fun markedSongs(ctx: com.xlollx.songport.platform.Env, onProgress: (Int) -> Unit) = songs.values.toList()
        override suspend fun markedAlbums(ctx: com.xlollx.songport.platform.Env) = albums.values.toList()
        override suspend fun marked(ctx: com.xlollx.songport.platform.Env, id: String, album: Boolean) = (if (album) albums else songs).getValue(id)
        override suspend fun markStars(ctx: com.xlollx.songport.platform.Env, id: String, stars: Int) { if (refuse) error("no"); writes += "$id $stars stars" }
        override suspend fun markPlays(ctx: com.xlollx.songport.platform.Env, id: String, plays: Int) { if (refuse) error("no"); writes += "$id $plays plays" }
    }

    private fun MarksCopy.Plan.said() = changes.map { "${it.target.id} ${it.what} ${it.from}>${it.to}" }

    private val from = Home("a").song("1", "One", 4, 10).song("2", "Two", 2, 3).song("3", "Three", 5, 0).song("4", "Four").song("5", "Five", 3, 7).song("6", "Elsewhere", 5, 5)
        .album("a1", "Album", 5).album("a2", "Other", 0)
    private fun to() = Home("b").song("x1", "One", 0, 0).song("x2", "Two", 4, 9).song("x3", "Three", 5, 1).song("x4", "Four", 2, 2).song("x5", "Five", 1, 2).album("y1", "Album", 0).album("y2", "Other", 3)

    @Test fun whatTheTargetHasStaysUnlessTheUserSaysOtherwise() = runBlocking {
        val keep = MarksCopy.plan(env, from, to(), Choice(plays = true))
        assertEquals(listOf("x1 STARS 0>4", "x1 PLAYS 0>10", "y1 STARS 0>5"), keep.said())
        assertEquals("Three's stars", 1, keep.same)
        assertEquals("Two's and Five's, both", 4, keep.kept)
        assertEquals(listOf("Elsewhere"), keep.missing.map { it.title })
        assertEquals(listOf("x1 STARS 0>4", "x1 PLAYS 0>10", "x5 STARS 1>3", "x5 PLAYS 2>7", "y1 STARS 0>5"), MarksCopy.plan(env, from, to(), Choice(plays = true, rule = Rule.HIGHER)).said())
        assertEquals("replaced, never cleared: Four and Other have none on the source",
            listOf("x1 STARS 0>4", "x1 PLAYS 0>10", "x2 STARS 4>2", "x2 PLAYS 9>3", "x5 STARS 1>3", "x5 PLAYS 2>7", "y1 STARS 0>5"), MarksCopy.plan(env, from, to(), Choice(plays = true, rule = Rule.REPLACE)).said())
        assertEquals("stars alone by default", listOf("x1 STARS 0>4", "y1 STARS 0>5"), MarksCopy.plan(env, from, to(), Choice()).said())
    }

    @Test fun thePreviewWritesNothingAndWhatChangedSinceIsLeft() = runBlocking {
        val dst = to()
        val plan = MarksCopy.plan(env, from, dst, Choice(plays = true))
        assertTrue(dst.writes.isEmpty())
        // Rated there between the preview and the writing.
        dst.song("x1", "One", 2, 0)
        val done = MarksCopy.write(env, dst, plan)
        assertEquals(listOf("x1 10 plays", "y1 5 stars"), dst.writes)
        assertEquals(listOf(2, 1, 0), listOf(done.written, done.moved, done.failed))
    }

    @Test fun aServerThatRefusesEverythingIsLeftAlone() = runBlocking {
        val src = Home("a"); val dst = Home("b")
        val words = listOf("Kettle", "Lantern", "Harbour", "Umbrella", "Gravel", "Honey", "Lighthouse", "Doorbell")
        words.forEachIndexed { i, w -> src.song("$i", w, 3); dst.song("d$i", w) }
        dst.refuse = true
        val done = MarksCopy.write(env, dst, MarksCopy.plan(env, src, dst, Choice()))
        assertEquals(listOf(0, 8), listOf(done.written, done.failed))
        assertEquals("no", done.why)
    }

    @Test fun twoCopiesOnTheSourceAreOneSongWithTheHigherValue() = runBlocking {
        val src = Home("a").song("1", "One", 2, 4).song("1b", "One", 5, 1)
        assertEquals(listOf("x STARS 0>5", "x PLAYS 0>4"), MarksCopy.plan(env, src, Home("b").song("x", "One"), Choice(plays = true)).said())
    }

    @Test fun playsOnlyWhereTheServerLetsThemBeSet() = runBlocking {
        val noPlays = Home("b", setsPlays = false).song("x1", "One")
        assertEquals(listOf("x1 STARS 0>4"), MarksCopy.plan(env, from, noPlays, Choice(plays = true)).said())
        val e = runCatching { MarksCopy.plan(env, from, noPlays, Choice(stars = false, plays = true)) }.exceptionOrNull()
        assertTrue("$e", e!!.message!!.startsWith("marks_no_plays"))
        assertTrue(runCatching { MarksCopy.plan(env, from, Home("b"), Choice()) }.exceptionOrNull()!!.message!!.startsWith("marks_empty"))
    }

    @Test fun whichServersCanDoWhat() {
        fun can(p: com.xlollx.songport.providers.MusicProvider) = SongMarks.of(p)?.let { it.setsStars to it.setsPlays }
        assertEquals(true to true, can(JellyfinProvider()))
        assertEquals(true to false, can(SubsonicProvider()))
        assertEquals(true to false, can(PlexProvider()))
        assertEquals("read only", false to false, can(EmbyProvider()))
        assertEquals(null, can(FunkwhaleProvider()))
        assertEquals(null, can(LocalFilesProvider))
        // The tool shows with two servers signed in, one of them a target.
        env.tokens.set("emby", Tokens("t", userId = "u", extra = mapOf("url" to "https://home.example.org")))
        val all = listOf(EmbyProvider(), JellyfinProvider(), LocalFilesProvider)
        assertFalse(MarksCopy.offered(env, all))
        env.tokens.set("jellyfin", Tokens("t", userId = "u", extra = mapOf("url" to "https://home.example.org")))
        assertTrue(MarksCopy.offered(env, all))
        assertEquals("the first that has another to write to", listOf("jellyfin", "emby", null), listOf(listOf(JellyfinProvider(), EmbyProvider(), SubsonicProvider()), listOf(EmbyProvider(), JellyfinProvider()), listOf(JellyfinProvider()))
            .map { l -> MarksCopy.first(l, l.filter { it !is EmbyProvider })?.id })
        assertFalse("one server, nowhere to copy from", MarksCopy.offered(env, listOf(JellyfinProvider())))
    }

    // ---- what each server is asked

    private val host = "home.example.org"

    @Test fun jellyfinReadsAndSetsUserData() = runBlocking {
        val j = JellyfinProvider()
        env.tokens.set(j.id, Tokens("t", userId = "u1", extra = mapOf("url" to "https://$host")))
        json("""{"Items":[{"Id":"s1","Name":"One","Artists":["Band"],"Album":"Album","UserData":{"PlayCount":3,"Rating":7}},{"Id":"s2","Name":"Two","Artists":["Band"],"UserData":{"PlayCount":0}}]}""")
        assertEquals(listOf(Triple("s1", 4, 3), Triple("s2", 0, 0)), j.markedSongs(env).map { Triple(it.track.id, it.stars, it.plays) })
        next().let { assertCall(it, "GET", host, "/Items"); assertEquals("Audio", it.query("IncludeItemTypes")); assertEquals("u1", it.query("userId")) }
        json("""{"PlayCount":12,"Played":true}""")
        j.markPlays(env, "s1", 12)
        next().let { assertCall(it, "POST", host, "/UserItems/s1/UserData"); assertEquals("u1", it.query("userId")); assertEquals("""{"PlayCount":12,"Played":true}""", it.bodyText()) }
        json("""{"Rating":8,"PlayCount":12}""")
        j.markStars(env, "s1", 4)
        assertEquals("only the rating is sent", """{"Rating":8}""", next().bodyText())
        // An older server that answers without having kept it.
        json("""{"PlayCount":12}""")
        assertTrue(runCatching { j.markStars(env, "s1", 4) }.exceptionOrNull()!!.message!!.contains("not kept"))
    }

    @Test fun subsonicListsStarsAndPlaysAndSetsStarsOnly() = runBlocking {
        val s = SubsonicProvider()
        env.tokens.set(s.id, Tokens("pw", userName = "me", extra = mapOf("url" to "https://$host")))
        fun ok(body: String) = json("""{"subsonic-response":{"status":"ok","version":"1.16.1",$body}}""")
        ok(""""searchResult3":{"song":[{"id":"s1","title":"One","artist":"Band","album":"Album","userRating":3,"playCount":8}]}""")
        assertEquals(listOf(Triple("s1", 3, 8)), s.markedSongs(env).map { Triple(it.track.id, it.stars, it.plays) })
        assertCall(next(), "GET", host, "/rest/search3.view")
        ok(""""albumList2":{"album":[{"id":"a1","name":"Album","artist":"Band","userRating":5}]}""")
        assertEquals(listOf("a1" to 5), s.markedAlbums(env).map { it.track.id to it.stars })
        next().let { assertCall(it, "GET", host, "/rest/getAlbumList2.view"); assertEquals("alphabeticalByName", it.query("type")) }
        json("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}""")
        s.markStars(env, "s1", 5)
        next().let { assertCall(it, "GET", host, "/rest/setRating.view"); assertEquals("s1" to "5", it.query("id") to it.query("rating")) }
        assertTrue("no plays that never happened", runCatching { s.markPlays(env, "s1", 9) }.isFailure)
        noMoreRequests()
    }

    /** The choice was made on the preview, value by value: it does not wait for the syncs' own ("Replace the stars I gave"). */
    @Test fun plexStarsAreReplacedWhenThePreviewSaysSo() = runBlocking {
        val p = PlexProvider()
        env.tokens.set(p.id, Tokens("t", extra = mapOf("url" to "https://$host", "machine" to "m1"), userName = "me"))
        json("""{"MediaContainer":{"Directory":[{"key":"2","type":"artist"}]}}""")
        json("""{"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"7","title":"One","grandparentTitle":"Band","parentTitle":"Album","userRating":6.0,"viewCount":4}]}}""")
        assertEquals(listOf(Triple("7", 3, 4)), p.markedSongs(env).map { Triple(it.track.id, it.stars, it.plays) })
        next(); assertEquals("10", next().query("type"))
        json("{}")
        p.markStars(env, "7", 5)
        next().let { assertCall(it, "PUT", host, "/:/rate"); assertEquals("10", it.query("rating")) }
        noMoreRequests()
    }
}
