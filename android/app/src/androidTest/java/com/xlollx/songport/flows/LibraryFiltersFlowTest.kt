package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.ui.LibraryImport
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * #92: "Make playlists from your library" under the playlists of an Apple Music/iTunes library: the
 * fields, the live count, the queue ("To add") and that all of it stays when the activity is made anew.
 * Previews: itunes-filter-card, itunes-filter-count, itunes-filter-queue.
 */
@RunWith(AndroidJUnit4::class)
class LibraryFiltersFlowTest : FlowTest() {

    private fun song(i: Int, name: String, artist: String, genre: String, year: Int, rating: Int, plays: Int) =
        "<key>$i</key><dict><key>Track ID</key><integer>$i</integer><key>Name</key><string>$name</string><key>Artist</key><string>$artist</string>" +
            "<key>Genre</key><string>$genre</string><key>Year</key><integer>$year</integer><key>Rating</key><integer>$rating</integer><key>Play Count</key><integer>$plays</integer></dict>"

    private val xml = """<?xml version="1.0"?><plist version="1.0"><dict><key>Tracks</key><dict>""" +
        song(1, "Blue (Da Ba Dee)", "Eiffel 65", "Dance", 1999, 80, 120) +
        song(2, "What Is Love", "Haddaway", "Dance", 1993, 100, 90) +
        song(3, "The Rhythm of the Night", "Corona", "Dance", 1993, 80, 60) +
        song(4, "Gymnopédie No. 1", "Erik Satie", "Classical", 1888, 60, 5) +
        song(5, "Teardrop", "Massive Attack", "Trip Hop", 1998, 100, 40) +
        song(6, "Wonderwall", "Oasis", "Rock", 1995, 40, 12) +
        """</dict><key>Playlists</key><array>""" +
        """<dict><key>Name</key><string>Library</string><key>Master</key><true/><key>Playlist Items</key><array><dict><key>Track ID</key><integer>1</integer></dict></array></dict>""" +
        """<dict><key>Name</key><string>Gym Mix</string><key>Playlist Items</key><array><dict><key>Track ID</key><integer>1</integer></dict><dict><key>Track ID</key><integer>2</integer></dict></array></dict>""" +
        """<dict><key>Name</key><string>Night Drive</string><key>Playlist Items</key><array><dict><key>Track ID</key><integer>5</integer></dict></array></dict>""" +
        """</array></dict></plist>"""

    @After fun clear() = LibraryImport.clear()

    private fun scrollToCard() {
        compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasTestTag("library-filters"))
    }

    private fun field(label: String, index: Int = 0) = compose.onAllNodes(hasSetTextAction() and hasText(label))[index]

    @Test
    fun aFilterIsCountedQueuedAndKeptWhenTheActivityIsMadeAnew() {
        val lib = ItunesLibrary.read(xml)
        instr.runOnMainSync { LibraryImport.state.value = LibraryImport.State.Picking(92L, "iTunes Library.xml", lib) }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.library_title))
        waitText(plural(R.plurals.library_import, 2, 2))
        scrollToCard()
        waitText(s(R.string.library_filter_title))
        waitText(s(R.string.library_filter_empty))
        snapshot("itunes-filter-card")

        // Dance, from 1990 to 1999, at least 4 stars: What Is Love (5), Blue (4) and Rhythm (4): all three.
        click("Dance (3)")
        field(s(R.string.library_filter_from), 0).performScrollTo()
        field(s(R.string.library_filter_from), 0).performTextInput("1990")
        field(s(R.string.library_filter_to), 0).performTextInput("1999")
        field(s(R.string.library_filter_to), 0).performImeAction()
        click(s(R.string.library_filter_stars, 5))
        waitText(s(R.string.library_filter_matches, "1"))
        click(s(R.string.library_filter_stars, 4))
        waitText(s(R.string.library_filter_matches, "3"))
        assertTrue("an example song is shown", exists("Haddaway – What Is Love", substring = true))
        assertTrue("the name is proposed", exists("Dance · 1990s · 4★+"))
        scrollToCard()
        compose.onNode(hasText(s(R.string.library_filter_add)) and hasAnyAncestor(isDialog())).performScrollTo()
        compose.waitForIdle()
        snapshot("itunes-filter-count")

        click(s(R.string.library_filter_add))
        waitText(s(R.string.library_filter_queue, 1))
        // The two ticked playlists and the one made from the filter.
        waitText(plural(R.plurals.library_import, 3, 3))
        waitText(s(R.string.library_filter_empty))
        compose.onNode(hasText(s(R.string.library_filter_queue, 1))).performScrollTo()
        snapshot("itunes-filter-queue")

        val before = main()
        instr.runOnMainSync { before.recreate() }
        waitForNewMain(before)
        compose.waitForIdle()
        waitText(s(R.string.library_title))
        waitText(plural(R.plurals.library_import, 3, 3))
        scrollToCard()
        waitText(s(R.string.library_filter_queue, 1))
        assertTrue("the queued playlist is kept", exists("Dance · 1990s · 4★+"))

        click(s(R.string.library_filter_remove))
        waitText(plural(R.plurals.library_import, 2, 2))
    }
}
