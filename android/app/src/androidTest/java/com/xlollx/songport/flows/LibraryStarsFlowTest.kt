package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.LibraryStars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * #102: File playlists › "Copy stars for the whole library". The dialog offers the signed-in servers
 * that take ratings, survives the activity being made anew, and starts one stars-only sync from every
 * file, shown on the Syncs tab, with no playlist to make on the server.
 */
@RunWith(AndroidJUnit4::class)
class LibraryStarsFlowTest : FlowTest() {
    /** A Navidrome signed in, without a network: the dialog only needs to know it takes stars. */
    private class SignedInServer(slot: String = "") : SubsonicProvider(slot) {
        override fun isConnected(ctx: Env) = true
    }

    override fun baseSettings() = super.baseSettings().let { it.copy(connectors = listOf(LocalFilesProvider.id, SubsonicProvider.SERVICE) + it.connectors) }

    @Before fun server() {
        // The fakes as every flow test has them, and the server beside them.
        Providers.install(
            listOf(FakeWorld.spotify, FakeWorld.deezer).map { p -> Providers.Factory(p.serviceId) { slot -> if (slot.isEmpty()) p else p.copyFor(slot) } } +
                Providers.Factory(SubsonicProvider.SERVICE) { SignedInServer(it) },
            singletons = listOf(LocalFilesProvider),
        )
        // No answer about sign-ins kept from a test before, when no server was signed in.
        com.xlollx.songport.ui.Connections.invalidate()
        fun song(title: String, artist: String, rating: Int) = Track(id = "", title = title, artists = listOf(artist), album = "Album", durationMs = 200_000, rating = rating)
        LocalFilesProvider.importTracks(app.env, "Library", listOf(song("Brazil", "Declan McKenna", 4), song("La Soledad", "Pink Martini", 5), song("Unrated", "Band", 0)))
        LocalFilesProvider.importTracks(app.env, "Road trip", listOf(song("Brazil", "Declan McKenna", 4)))
    }

    @Test
    fun copyStarsForTheWholeLibraryStartsOneStarsOnlySync() {
        val server = Providers.byId(SubsonicProvider.SERVICE)!!
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.files_manage))
        click(s(R.string.files_manage))
        waitText(s(R.string.files_title))
        snapshot("library-stars-1-files")
        click(s(R.string.library_stars_title))
        waitText(s(R.string.library_stars_body))
        // The only server that takes stars is picked already; the album-derived switch is there, off.
        waitText(server.label(app))
        compose.onAllNodes(hasClickAction() and hasText(server.label(app))).onFirst().assertIsSelected()
        waitText(s(R.string.editor_copy_computed_ratings))
        snapshot("library-stars-2-dialog")
        click(s(R.string.editor_copy_computed_ratings))

        // Made anew: the dialog is still open, with the switch as it was left.
        remade()
        waitText(s(R.string.library_stars_body))
        snapshot("library-stars-3-after-recreation")

        click(s(R.string.library_stars_go))
        waitFor("the stars-only sync saved") { store.job(LibraryStars.jobId(SubsonicProvider.SERVICE)) != null }
        val job = store.job(LibraryStars.jobId(SubsonicProvider.SERVICE))!!
        assertTrue(job.starsOnly && job.copyRatings && job.copyComputedRatings)
        assertEquals(LocalFilesProvider.ALL_ID, job.source.playlistId)
        assertNull(job.target.playlistId)
        // On the Syncs tab, where it runs and reports like any other sync.
        waitText(s(R.string.library_stars_sync_name))
        snapshot("library-stars-4-syncs")
        assertEquals(1, store.data.jobs.count { it.starsOnly })
    }
}
