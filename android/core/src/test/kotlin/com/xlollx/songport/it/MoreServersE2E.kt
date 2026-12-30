package com.xlollx.songport.it

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.FunkwhaleProvider
import com.xlollx.songport.providers.KoelProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.LyrionProvider
import com.xlollx.songport.providers.MopidyProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlayCounts
import com.xlollx.songport.providers.RatingWriter
import com.xlollx.songport.sync.PlaylistFiles
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The connectors of Lyrion, Mopidy, Koel, Funkwhale and Emby against the real servers (the "e2e-servers"
 * workflow), each with the nine invented songs of scripts/live_servers.sh (more_library).
 *
 * Skipped unless the server is given: SONGPORT_IT_<SERVER>_URL, _USER, _PASS. What a server cannot do
 * is a test skipped by name, with the reason in the log ("E2E skip"): never a test that passes having
 * tried nothing. Emby is started only by a person who
 * accepts its terms (see live_servers.sh): until then its tests are skipped, and nothing is said to be tried.
 */
@RunWith(Parameterized::class)
class MoreServersE2E(private val case: Case) : LiveServersIT.Harness() {
    /**
     * [copies]: a playlist may hold a song twice. [refused]: how a wrong sign-in is told, null where there
     * is no sign-in. [plays]: the server counted 2 plays of the first song, 1 of the second.
     * [counts]: the listing says how many songs a playlist has. [shuffles]: a known defect, songs added in one
     * call arrive in another order, and where it is mended: the one test of that is skipped by name, the others
     * add the songs one by one or do not look at the order. [firstStays]: the same for the first song of a
     * playlist, which cannot be removed.
     */
    class Case(
        val server: LiveServer, val copies: Boolean, val refused: String?, val plays: Boolean = false, val counts: Boolean = false,
        val shuffles: String? = null, val firstStays: String? = null,
    ) {
        override fun toString() = server.label
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun cases() = listOf(
            Case(LiveServer("LYRION", "Lyrion", { LyrionProvider() }), copies = false, refused = "error_lyrion_password", plays = true),
            Case(LiveServer("MOPIDY", "Mopidy", { MopidyProvider() }), copies = true, refused = null),
            Case(LiveServer("KOEL", "Koel", { KoelProvider() }), copies = false, refused = "koel_signin_refused", counts = true,
                shuffles = "Koel 10.0.0 adds the songs of one call in its database's order: mended in 2.6.0",
                firstStays = "Koel 10.0.0 refuses the position 00, which the connector writes for the first song: mended in 2.6.0"),
            Case(LiveServer("FUNKWHALE", "Funkwhale", { FunkwhaleProvider() }), copies = true, refused = "funkwhale_signin_refused", counts = true),
            Case(LiveServer("EMBY", "Emby", { EmbyProvider("emby") }), copies = true, refused = "Emby: login failed (HTTP 401)", counts = true),
        )

        private const val LANTERN = "Paper Lantern Test"
        private const val ELAN = "Élan Fictif"
        private const val QUARTET = "Madeup Quartet"
        /** Artist, title, album, year: as the files are tagged. */
        private val LIBRARY = listOf(
            listOf(LANTERN, "Seven Kettles", "Tin Harbour", "2001"), listOf(LANTERN, "Lighthouse Counting", "Tin Harbour", "2001"),
            listOf(LANTERN, "Doorbell (Remastered 2011)", "Tin Harbour", "2001"), listOf(ELAN, "Café Zéro", "Été Imaginé", "2002"),
            listOf(ELAN, "Nuage à Louer (feat. Nobody Real)", "Été Imaginé", "2002"), listOf(ELAN, "Doorbell", "Été Imaginé", "2002"),
            listOf(QUARTET, "Square Wheels", "Square Wheels", "2003"), listOf(QUARTET, "Umbrella Arithmetic", "Square Wheels", "2003"),
            listOf(QUARTET, "Gravel & Honey", "Square Wheels", "2003"),
        )
    }

    private val server = case.server
    private val p by lazy { connect(server).single() }

    /** Skips this test, and says why in the log, where the server or its connector cannot do it. */
    private fun needs(can: Boolean, why: String) {
        if (!can) println("E2E skip: $server: $why")
        assumeTrue("$server: $why", can)
    }

    private suspend fun ids(playlistId: String) = p.tracks(ctx, playlistId).map { it.id }
    private suspend fun songs(vararg what: Pair<String, String>) = what.map { (a, t) -> song(p, a, t) }

    // ------------------------------------------------------------------ sign-in and library

    @Test fun aWrongSignInIsToldApart() = runBlocking {
        assumeTrue("$server not configured", server.configured)
        needs(case.refused != null, "has no sign-in: whoever reaches it uses it")
        val e = runCatching { connectWith("not-the-password") }.exceptionOrNull()
        assertEquals(case.refused, e?.message)
    }

    private suspend fun connectWith(secret: String) = when (server.key) {
        "LYRION" -> LyrionProvider("wrong"); "KOEL" -> KoelProvider("wrong"); "EMBY" -> EmbyProvider("wrong"); else -> FunkwhaleProvider("wrong")
    }.login(ctx, server.env("URL"), server.env("USER"), secret)

    @Test fun everySongIsFoundAsTagged() = runBlocking {
        p
        for ((artist, title, album, year) in LIBRARY) {
            val t = song(p, artist, title)
            assertEquals("$server: album of $title", album, t.album)
            assertTrue("$server: $title lasts ${t.durationMs} ms", t.durationMs in 3_500..5_000)
            assertEquals("$server: year of $title", year.toInt(), t.year)
        }
        assertEquals("$server: nothing for a song it lacks", emptyList<String>(),
            names(p.search(ctx, Track(id = "q", title = "Nowhere To Be Found", artists = listOf("Unheard Of")))))
    }

    @Test fun listsTheWholeLibrary() = runBlocking {
        p
        val viaSongs = p.librarySongs(ctx)
        val all = viaSongs.ifEmpty { p.lyricsSongs(ctx).map { it.track } }
        needs(all.isNotEmpty(), "its connector has no list of the whole library")
        assertEquals(LIBRARY.map { "${it[0]} – ${it[1]}" }.sorted(), names(all).sorted())
    }

    // ------------------------------------------------------------------ playlists

    @Test fun aPlaylistFromEmptyToDeleted() = runBlocking {
        val name = "E2E $run Été & more"
        val pl = newPlaylist(p, name)
        assertEquals("$server: a new playlist is empty", emptyList<String>(), ids(pl.id))
        // In an order that is neither the library's nor the alphabet's.
        val (a, b, c, d) = songs(QUARTET to "Umbrella Arithmetic", ELAN to "Café Zéro", LANTERN to "Seven Kettles", ELAN to "Doorbell")
        if (case.shuffles == null) p.addTracks(ctx, pl.id, listOf(a, b, c)) else listOf(a, b, c).forEach { p.addTracks(ctx, pl.id, listOf(it)) }
        p.addTracks(ctx, pl.id, listOf(d))
        val read = p.tracks(ctx, pl.id)
        assertEquals("$server: as added", names(listOf(a, b, c, d)), names(read))
        assertEquals("$server: the ids a search gives", listOf(a, b, c, d).map { it.id }, read.map { it.id })
        val listed = p.playlists(ctx).singleOrNull { it.id == pl.id }
        assertEquals("$server: listed under its name", name, listed?.name)
        if (case.counts) assertEquals("$server: the count in the listing", 4, listed?.trackCount)
        else {
            println("E2E: $server: the listing has no count (${listed?.trackCount}), the playlist itself has")
            assertEquals("$server: the count", 4, p.playlistInfo(ctx, pl.id).trackCount)
        }
        p.removeTracks(ctx, pl.id, listOf(read[1]))
        assertEquals("$server: one removed, the others where they were", listOf(a.id, c.id, d.id), ids(pl.id))
        p.removeTracks(ctx, pl.id, p.tracks(ctx, pl.id).drop(1))
        assertEquals("$server: two removed in one call", listOf(a.id), ids(pl.id))
        p.deletePlaylist(ctx, pl.id); forget(p, pl.id)
        assertTrue("$server: deleted", p.playlists(ctx).none { it.id == pl.id })
    }

    @Test fun removesTheFirstSong() = runBlocking {
        p
        needs(case.firstStays == null, case.firstStays.orEmpty())
        val pl = newPlaylist(p, "E2E $run first")
        val (a, b, c) = songs(ELAN to "Doorbell", LANTERN to "Seven Kettles", QUARTET to "Gravel & Honey")
        p.addTracks(ctx, pl.id, listOf(a, b, c))
        p.removeTracks(ctx, pl.id, p.tracks(ctx, pl.id).let { listOf(it.first(), it.last()) })
        assertEquals("$server: the first and the last removed", listOf(b.id), ids(pl.id))
    }

    @Test fun songsAddedInOneCallKeepTheirOrder() = runBlocking {
        p
        needs(case.shuffles == null, case.shuffles.orEmpty())
        val pl = newPlaylist(p, "E2E $run one call")
        val all = LIBRARY.map { song(p, it[0], it[1]) }.let { it.filterIndexed { i, _ -> i % 2 == 1 } + it.filterIndexed { i, _ -> i % 2 == 0 }.reversed() }
        p.addTracks(ctx, pl.id, all)
        assertEquals(names(all), names(p.tracks(ctx, pl.id)))
    }

    @Test fun aSongAddedTwice() = runBlocking {
        val pl = newPlaylist(p, "E2E $run twice")
        val (a, b) = songs(LANTERN to "Lighthouse Counting", QUARTET to "Gravel & Honey")
        listOf(a, b, a).forEach { p.addTracks(ctx, pl.id, listOf(it)) }
        assertEquals("$server: copies", if (case.copies) listOf(a.id, b.id, a.id) else listOf(a.id, b.id), ids(pl.id))
        if (case.copies) {
            p.removeTracks(ctx, pl.id, listOf(p.tracks(ctx, pl.id).last()))
            assertEquals("$server: the second copy removed, the first kept", listOf(a.id, b.id), ids(pl.id))
        } else println("E2E: $server: a playlist takes a song once")
    }

    @Test fun renames() = runBlocking {
        p
        needs(p.canRenamePlaylists, "its connector does not rename playlists")
        val pl = newPlaylist(p, "E2E $run before")
        val (a) = songs(LANTERN to "Seven Kettles")
        p.addTracks(ctx, pl.id, listOf(a))
        p.renamePlaylist(ctx, pl.id, "E2E $run after")
        assertEquals("E2E $run after", p.playlists(ctx).singleOrNull { it.id == pl.id }?.name)
        assertEquals("$server: its songs stay", listOf(a.id), ids(pl.id))
    }

    @Test fun reorders() = runBlocking {
        p
        needs(p.canReorder, "its connector does not reorder playlists")
        val pl = newPlaylist(p, "E2E $run order")
        p.addTracks(ctx, pl.id, songs(LANTERN to "Seven Kettles", ELAN to "Doorbell", QUARTET to "Square Wheels", ELAN to "Café Zéro"))
        val before = p.tracks(ctx, pl.id)
        val wanted = listOf(before[2], before[0], before[3], before[1])
        p.reorderTracks(ctx, pl.id, before, wanted)
        assertEquals(names(wanted), names(p.tracks(ctx, pl.id)))
    }

    // ------------------------------------------------------------------ favourites, stars, plays, pictures

    @Test fun favourites() = runBlocking {
        p
        needs(p.supportsLikedSongs, "its connector has no favourites")
        val (a, b) = songs(ELAN to "Nuage à Louer (feat. Nobody Real)", QUARTET to "Square Wheels")
        p.addTracks(ctx, MusicProvider.LIKED_ID, listOf(a, b))
        assertEquals(setOf(a.id, b.id), ids(MusicProvider.LIKED_ID).toSet())
        p.removeTracks(ctx, MusicProvider.LIKED_ID, listOf(a))
        assertEquals(listOf(b.id), ids(MusicProvider.LIKED_ID))
    }

    @Test fun starRatings() = runBlocking {
        val w = RatingWriter.of(p)
        needs(w != null, "its connector writes no star ratings")
        val (a) = songs(QUARTET to "Umbrella Arithmetic")
        w!!.setSongRating(ctx, a.id, 4)
        assertEquals(4, w.song(ctx, a.id)?.rating)
    }

    @Test fun playCounts() = runBlocking {
        val counts = p as? PlayCounts
        needs(counts != null && case.plays, "gives an app no count of the plays")
        val top = counts!!.topPlays(ctx).plays.map { it.track.title to it.plays }
        assertEquals("$server: as it counted them", listOf("Seven Kettles" to 2, "Lighthouse Counting" to 1), top)
        val pl = newPlaylist(p, "E2E $run plays")
        p.addTracks(ctx, pl.id, songs(LANTERN to "Lighthouse Counting", ELAN to "Doorbell", LANTERN to "Seven Kettles"))
        assertEquals(listOf(1, 0, 2), counts.playlistPlays(ctx, pl.id).map { it.plays })
    }

    @Test fun playlistPicture() = runBlocking {
        val pl = newPlaylist(p, "E2E $run picture")
        p.addTracks(ctx, pl.id, songs(LANTERN to "Seven Kettles", ELAN to "Doorbell"))
        val url = p.playlists(ctx).single { it.id == pl.id }.imageUrl
        needs(url != null, "names no picture for a playlist")
        Http.client.newCall(CoverAuth.request(url!!)).execute().use { r ->
            assertEquals("$server: $url", 200, r.code)
            assertTrue("$server: ${r.header("Content-Type")}", r.header("Content-Type").orEmpty().startsWith("image/"))
        }
    }

    // ------------------------------------------------------------------ a whole sync

    /** A playlist file with [picks], as a player writes it, imported as the app imports a picked file. */
    private suspend fun importFile(name: String, picks: List<Pair<String, String>>): String {
        val m3u = "#EXTM3U\n" + picks.joinToString("") { (a, t) -> "#EXTINF:4,$a - $t\nmusic/$t.mp3\n" }
        LocalFilesProvider.importFile(ctx, "$name.m3u8", PlaylistFiles.decode(m3u.toByteArray()))
        return LocalFilesProvider.playlists(ctx).single { it.name == name }.id
    }

    /** The songs in their order, or only the songs where the order is the known defect. */
    private fun assertSongs(message: String, expected: List<String>, actual: List<String>) =
        if (case.shuffles == null) assertEquals(message, expected, actual) else assertEquals(message, expected.sorted(), actual.sorted())

    /** A song listed twice at the source, also where the server's playlists take a song once: a second run has nothing to do. */
    @Test fun aSyncOfASongListedTwice() = runBlocking {
        p
        val fileId = importFile("E2E $run double", listOf(LANTERN to "Seven Kettles", ELAN to "Doorbell", LANTERN to "Seven Kettles"))
        val engine = SyncEngine(ctx)
        val j = job(LocalFilesProvider, fileId, p, null, mirror = true)
        val first = engine.run(j)
        assertEquals("$server: ${first.notes}", null, first.error)
        val target = ctx.store.job(j.id)!!.target.playlistId!!
        keep(p, target)
        val held = ids(target)
        println("E2E: $server: a source with a song twice: added ${first.added}, the playlist holds ${held.size}")
        // Written once on every server, also on one whose playlists may hold a song twice: a sync takes the two as one song.
        assertSongs("$server: ${first.notes}", listOf("$LANTERN – Seven Kettles", "$ELAN – Doorbell"), names(p.tracks(ctx, target)))
        val again = engine.run(ctx.store.job(j.id)!!)
        assertEquals("$server: second run: ${again.notes} ${again.error}", 0, again.added + again.removed)
        assertEquals(held, ids(target))
    }

    /** A playlist file synced to a new playlist on the server, twice; then two songs leave the file. */
    @Test fun aSyncFromAFile() = runBlocking {
        p
        val picks = listOf(QUARTET to "Gravel & Honey", LANTERN to "Doorbell (Remastered 2011)", ELAN to "Doorbell", ELAN to "Nuage à Louer (feat. Nobody Real)", LANTERN to "Seven Kettles")
        val fileId = importFile("E2E $run file", picks)
        val engine = SyncEngine(ctx)
        val j = job(LocalFilesProvider, fileId, p, null, mirror = true)
        val first = engine.run(j)
        val why = "$server: error=${first.error} notes=${first.notes} unmatched=${first.unmatched} review=${first.reviewTracks.size}"
        assertEquals(why, null, first.error)
        val target = ctx.store.job(j.id)!!.target.playlistId
        assertNotNull(why, target)
        keep(p, target!!)
        assertEquals(why, 5, first.added)
        assertSongs(why, picks.map { (a, t) -> "$a – $t" }, names(p.tracks(ctx, target)))
        val again = engine.run(ctx.store.job(j.id)!!)
        assertEquals("$server: second run: ${again.notes} ${again.error}", 0, again.added + again.removed)
        // The first of the list among them, where the server lets it go.
        val held = names(p.tracks(ctx, target))
        val leaving = if (case.firstStays == null) listOf(held[0], held[3]) else listOf(held[1], held[3])
        LocalFilesProvider.removeTracks(ctx, fileId, LocalFilesProvider.tracks(ctx, fileId).filter { "${it.artists.first()} – ${it.title}" in leaving })
        val third = engine.run(ctx.store.job(j.id)!!)
        assertEquals("$server: mirror: ${third.notes} ${third.error}", 2, third.removed)
        assertSongs("$server: after the mirror", names(LocalFilesProvider.tracks(ctx, fileId)), names(p.tracks(ctx, target)))
    }
}
