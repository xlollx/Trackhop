package com.xlollx.songport.flows

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a match to check says of itself, after a real run to a personal server: the plain song found for
 * another edition is asked about with the reason, a file with a longer end is the song and its lengths are
 * told, and a result the playlist holds for another song is not the likeliest. Invented songs.
 */
@RunWith(AndroidJUnit4::class)
class MatchCardFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "jellyfin")

    private fun song(id: String, title: String, artists: List<String>, album: String, seconds: Int) = Track(id = id, title = title, artists = artists, album = album, durationMs = seconds * 1000L)
    private val band = listOf("Hollow Meridian")
    private val edition = song("s-edition", "Nightjar: Synthwave Edition", band + "Vax Corliss", "Nightjar: Synthwave Edition", 221)
    private val plain = song("s-plain", "Nightjar", band, "Glass Orchard", 221)
    private val plainThere = song("j-plain", "Nightjar", band, "Glass Orchard", 221)
    private val hidden = song("s-hidden", "Kestrels", listOf("Ash Of A Crown"), "Salinity", 235)
    private val hiddenThere = song("j-hidden", "Kestrels", listOf("Ash Of A Crown"), "Salinity", 371)
    private val library = listOf(
        plainThere, song("j-2", "Paper Lanterns", band, "Glass Orchard", 228), song("j-3", "Undertow", band, "Glass Orchard", 195),
        hiddenThere, song("j-5", "Salt Road", listOf("Ash Of A Crown"), "Salinity", 210), song("j-6", "Brine", listOf("Ash Of A Crown"), "Salinity", 178),
    )

    /** [songs] synced to the server for real, then the app opened in [lang] and [theme]. */
    private fun sync(songs: List<Track>, lang: String = "en", theme: String = "LIGHT"): SyncReport {
        FakeWorld.extra["jellyfin"] = library
        FakeWorld.playlists["spotify"] = mutableListOf(FakeWorld.FakePlaylist("cards", "Night Drive", songs.toMutableList()))
        FakeWorld.playlists["jellyfin"] = mutableListOf(FakeWorld.FakePlaylist("night", "Night Drive", mutableListOf()))
        if (lang != "en") setLocale(lang)
        val job = SyncJob("cards", "Night Drive", PlaylistRef("spotify", "cards", "Night Drive"), PlaylistRef("jellyfin", "night", "Night Drive"))
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        store.upsertJob(job)
        val report = runBlocking { SyncEngine(app).run(job) }
        store.flush()
        // The songs' names, as the page reads them from the two playlists.
        com.xlollx.songport.ui.SavedMatchesKept.readAt = 0
        com.xlollx.songport.ui.SavedMatchesKept.members = emptyMap()
        com.xlollx.songport.ui.SavedMatchesKept.names = songs.associateBy { SavedMatches.nameKey("spotify", it.id) } + library.associateBy { SavedMatches.nameKey("jellyfin", it.id) }
        return report
    }

    private fun openReview(r: SyncReport) {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Night Drive", substring = true)
        instr.runOnMainSync { com.xlollx.songport.ui.ReviewFocus.request.value = r.id }
        waitText(s(R.string.review_title, "Night Drive"))
    }

    private fun openMatches() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Night Drive", substring = true)
        compose.onAllNodes(hasText("Night Drive", substring = true), useUnmergedTree = true).onFirst().performTouchInput { longClick() }
        if (runCatching { waitText(s(R.string.match_view_menu), ms = 4_000) }.isFailure) {
            clickDesc(s(R.string.more_actions))
            waitText(s(R.string.match_view_menu))
        }
        click(s(R.string.match_view_menu))
        waitText(s(R.string.match_view_title))
    }

    private fun looks(what: (String, String, String) -> Unit) {
        for (lang in listOf("en", "it")) for (theme in listOf("LIGHT", "DARK")) {
            baseSetUp()
            what(lang, theme, "$lang-${theme.lowercase()}")
        }
    }

    // ------------------------------------------------------------------ pictures, whatever the matching says

    @Test
    fun picturesOfTheEdition() = looks { lang, theme, name ->
        val r = sync(listOf(edition), lang, theme)
        if (r.reviewTracks.isEmpty()) { openMatches(); waitText(plainThere.title, substring = true) }
        else { openReview(r); click(edition.title); waitText(s(R.string.review_keep)) }
        snapshot("card-1-edition-$name")
    }

    @Test
    fun picturesOfTheLongerFile() = looks { lang, theme, name ->
        val r = sync(listOf(hidden), lang, theme)
        if (r.unmatchedTracks.isEmpty()) { openMatches(); waitText(hidden.title, substring = true) }
        else { openReview(r); click(hidden.title); waitText(s(R.string.search_top)) }
        snapshot("card-2-longer-$name")
    }

    @Test
    fun picturesOfTheLookAlike() = looks { lang, theme, name ->
        openReview(sync(listOf(plain, edition), lang, theme))
        click(edition.title)
        click(s(R.string.review_change))
        waitText("Paper Lanterns", ms = 20_000)
        snapshot("card-3-lookalike-$name")
    }

    // ------------------------------------------------------------------ what the card says

    @Test
    fun thePlainSongForAnEditionIsAskedAboutWithTheReason() {
        val r = sync(listOf(edition))
        assertEquals(listOf(edition.id), r.reviewTracks.map { it.source.id })
        openReview(r)
        click(edition.title)
        waitText(s(R.string.why_reason_plain_song, "Synthwave Edition"), substring = true)
        // Its search: the plain song is no "Likeliest".
        click(s(R.string.review_change))
        waitText(s(R.string.search_closest), ms = 20_000)
        assertFalse(exists(s(R.string.search_top)))
    }

    @Test
    fun aLongerFileOfTheSameAlbumIsTheSongAndItsLengthsAreSaid() {
        val r = sync(listOf(hidden))
        assertTrue(r.reviewTracks.isEmpty() && r.unmatchedTracks.isEmpty())
        assertEquals(listOf(hiddenThere.id), FakeWorld.playlist("jellyfin", "Night Drive")!!.tracks.map { it.id })
        openMatches()
        waitText(s(R.string.match_view_lengths, "3:55", "6:11"))
    }

    @Test
    fun aTrackThePlaylistHoldsForAnotherSongSaysSoAndIsNotTheLikeliest() {
        val r = sync(listOf(plain, edition))
        assertEquals(listOf(edition.id), r.reviewTracks.map { it.source.id })
        openReview(r)
        click(edition.title)
        click(s(R.string.review_change))
        waitText(s(R.string.why_reason_held), ms = 20_000, substring = true)
        waitText(s(R.string.search_closest))
        assertFalse(exists(s(R.string.search_top)))
        assertTrue(MatchExplain.ofReview(store.data, store.data.jobs.first(), r.reviewTracks.single(), com.xlollx.songport.model.MatchPolicy()).isNotEmpty())
    }

    // ------------------------------------------------------------------ a playlist that holds another version already

    private val names = listOf("Slow Antidote", "Paper Tide", "Undertow", "Brine", "Lantern Road", "Salt Glass")

    /** The first [n] songs, each already on the server's playlist as "(Revisited)", with nothing saved between the two. */
    private fun revisited(n: Int, lang: String = "en", theme: String = "LIGHT", exact: Boolean = true): SyncReport {
        val mine = names.take(n).mapIndexed { i, t -> song("s-r$i", t, listOf("Marrowbrook"), "Thin Weather", 200 + i * 7) }
        val there = mine.mapIndexed { i, t -> t.copy(id = "j-r$i", title = t.title + " (Revisited)") }
        FakeWorld.extra["jellyfin"] = there + mine.map { it.copy(id = "j" + it.id) }
        FakeWorld.playlists["spotify"] = mutableListOf(FakeWorld.FakePlaylist("cards", "Night Drive", mine.toMutableList()))
        FakeWorld.playlists["jellyfin"] = mutableListOf(FakeWorld.FakePlaylist("night", "Night Drive", there.toMutableList()))
        if (lang != "en") setLocale(lang)
        val job = SyncJob("cards", "Night Drive", PlaylistRef("spotify", "cards", "Night Drive"), PlaylistRef("jellyfin", "night", "Night Drive"), mirrorRemovals = exact)
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        store.upsertJob(job)
        return runBlocking { SyncEngine(app).run(job) }.also { store.flush() }
    }

    private fun there() = FakeWorld.playlist("jellyfin", "Night Drive")!!.tracks.map { it.title }

    @Test
    fun manyAreOneLineKeptWithOneTap() {
        val r = revisited(6)
        assertEquals("nothing moved", names.map { "$it (Revisited)" }, there())
        openReview(r)
        waitText(s(R.string.review_maybe_title, 6))
        assertFalse("no card each", exists(names[0]))
        snapshot("card-4-many-en")
        click(s(R.string.review_keep_all))
        waitText(s(R.string.unmatched_none))
        assertTrue(runBlocking { SyncEngine(app).run(store.job("cards")!!) }.reviewTracks.isEmpty())
        assertEquals(names.map { "$it (Revisited)" }, there())
    }

    @Test
    fun manyInTheOtherLooks() {
        openReview(revisited(6, "it", "DARK"))
        waitText(s(R.string.review_maybe_title, 6))
        click(s(R.string.review_look_each))
        waitText(names[0])
        snapshot("card-4-many-it-dark")
    }

    @Test
    fun twoDifferentSongsAreToldApart() {
        openReview(revisited(1, "it"))
        click(names[0])
        waitText(s(R.string.why_reason_version_named, "Revisited"), substring = true)
        snapshot("card-5-two-it")
        click(s(R.string.review_two_songs))
        // An exact copy: said first that the other one goes.
        waitText(s(R.string.review_two_songs_body, names[0], names[0] + " (Revisited)", "Night Drive"))
        snapshot("card-5-two-ask-it")
        clickInDialog(s(R.string.review_two_songs))
        waitText(s(R.string.unmatched_none))
        assertEquals("nothing is written by the answer", listOf(names[0] + " (Revisited)"), there())
        runBlocking { SyncEngine(app).run(store.job("cards")!!) }
        assertEquals(listOf(names[0]), there())
    }

    /** Said in a sync that only adds, the answer reaches the exact copies between the two services: named first. */
    @Test
    fun anotherSyncsExactCopyIsNamedFirst() {
        val r = revisited(1, exact = false)
        store.upsertJob(SyncJob("exact", "Morning Copy", PlaylistRef("spotify", "cards", "Night Drive"), PlaylistRef("jellyfin", "other", "Other"), mirrorRemovals = true))
        openReview(r)
        click(names[0])
        click(s(R.string.review_two_songs))
        waitText(s(R.string.review_two_songs_body, names[0], names[0] + " (Revisited)", "Morning Copy"))
        snapshot("card-6-named-en")
        clickInDialog(s(R.string.cancel))
        assertEquals("nothing said", 1, store.data.reports.first { it.id == r.id }.reviewTracks.size)
    }
}
