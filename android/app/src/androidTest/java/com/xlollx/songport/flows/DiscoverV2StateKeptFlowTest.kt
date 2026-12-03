package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.ConcertDiary
import com.xlollx.songport.sync.Setlists
import com.xlollx.songport.ui.DIARY_SHEET_TAG
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The sheets and dialogs of 1.18's Discover pages (concert diary, lifetime statistics, My records,
 * venues) stay as they were when Android makes the activity anew (owner's rule, 14/11). The tests
 * have no network: each page is given what it would have read.
 */
@RunWith(AndroidJUnit4::class)
class DiscoverV2StateKeptFlowTest : FlowTest() {

    private fun openConcerts() {
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitText(s(R.string.discover_wrapped_title))
        clickTile(s(R.string.discover_concerts_title))
    }

    private fun aDiary() {
        Setlists.saveKey(app.env, "KEY")
        ConcertDiary.saveUser(app.env, "tester")
        val songs = listOf(Setlists.Song("Airbag"), Setlists.Song("Karma Police"))
        ConcertDiary.keep(app.env, ConcertDiary.Diary("tester", listOf(
            Setlists.Setlist("63de4613", "Radiohead", "2026-07-12", "Ippodromo SNAI San Siro", "Milan", songs = songs),
            Setlists.Setlist("1bd6f9c4", "Radiohead", "2025-06-08", "Visarno Arena", "Florence", songs = songs),
        ), System.currentTimeMillis()))
    }

    @Test
    fun theDiarysPlaylistSheetAndItsStepSurviveTheActivityMadeAnew() {
        aDiary()
        openConcerts()
        click(s(R.string.diary_tab_attended))
        waitText(s(R.string.diary_top_artist, "Radiohead", 2))
        click(s(R.string.diary_make))
        waitNode("the sheet", hasTestTag(DIARY_SHEET_TAG))
        click(s(R.string.diary_opt_missing))
        waitText(s(R.string.diary_pick_artist))
        remade()
        // Still on the tab, the sheet open on its second step.
        waitNode("the sheet after", hasTestTag(DIARY_SHEET_TAG))
        waitText(s(R.string.diary_pick_artist))
    }

    @Test
    fun theSetlistFmUserBeingTypedSurvivesTheActivityMadeAnew() {
        openConcerts()
        click(s(R.string.diary_tab_attended))
        waitText(s(R.string.diary_user_field))
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("lorenzo")
        // The text in the field and the keyboard settled before Android makes the activity anew (as StateKeptFlowTest).
        waitNode("the text typed", androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("lorenzo"))
        compose.waitForIdle()
        remade()
        waitNode("the name kept", androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("lorenzo"))
    }

    @Test
    fun theLifetimeStatsAndTheirOpenSectionSurviveTheActivityMadeAnew() {
        val b = com.xlollx.songport.sync.ListeningExport.Builder()
        val at = java.time.Instant.parse("2014-03-01T20:15:00Z").toEpochMilli()
        repeat(3) { b.add(com.xlollx.songport.sync.ListeningExport.Play(at + it * 400_000L, 240_000, "Karma Police", "Radiohead", source = com.xlollx.songport.sync.ListeningExport.Source.SPOTIFY)) }
        com.xlollx.songport.sync.ListeningExport.keep(app.env, b.build())
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitText(s(R.string.discover_wrapped_title))
        clickTile(s(R.string.discover_lifetime_title))
        // The sums kept are shown with no file; the section opened stays open.
        waitText(s(R.string.lifetime_top_artists))
        scrollTo(compose.onNode(androidx.compose.ui.test.hasText(s(R.string.lifetime_year_songs))))
        click(s(R.string.lifetime_year_songs))
        waitText("Karma Police · Radiohead")
        remade()
        waitText(s(R.string.lifetime_top_artists))
        scrollTo(compose.onNode(androidx.compose.ui.test.hasText("Karma Police · Radiohead")))
        waitText("Karma Police · Radiohead")
    }

    @Test
    fun aWantedRecordsAlertBeingSetSurvivesTheActivityMadeAnew() {
        com.xlollx.songport.sync.Records.saveToken(app.env, "TOKEN")
        com.xlollx.songport.sync.Discogs.keep(app.env, com.xlollx.songport.sync.Discogs.Wantlist(
            "tester", listOf(com.xlollx.songport.sync.Discogs.Item(1810187, "Kid A", "Radiohead", 2000)), at = System.currentTimeMillis(),
        ))
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitText(s(R.string.discover_wrapped_title))
        clickTile(s(R.string.discover_myrecords_title))
        click(s(R.string.myrecords_tab_wantlist))
        // The wantlist kept is shown (Discogs cannot be reached here); the alert's dialog opens on the bell.
        waitText("Kid A · Radiohead")
        tap(scrollTo(compose.onNode(hasTestTag(com.xlollx.songport.ui.WANT_ALERT_TAG))), "the alert's bell")
        waitText(s(R.string.myrecords_alert_below))
        // The dialog's amount field (the page behind it has its own field: the Discogs search).
        compose.onNode(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performTextReplacement("30")
        // The text in the field and the keyboard settled before Android makes the activity anew (as StateKeptFlowTest).
        waitNode("the text typed", androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("30"))
        compose.waitForIdle()
        remade()
        // The tab, the dialog and the amount typed are all still there.
        waitText(s(R.string.myrecords_alert_below))
        waitNode("the amount kept", androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("30"))
        click(s(R.string.save))
        waitFor("the alert saved") { store.data.settings.discogsWantAlerts["1810187"]?.below == 30.0 }
    }

    private fun twoRecordsOwned() {
        com.xlollx.songport.sync.Records.saveToken(app.env, "TOKEN")
        com.xlollx.songport.sync.Discogs.keep(app.env, com.xlollx.songport.sync.Discogs.Collection(
            "tester", listOf(
                com.xlollx.songport.sync.Discogs.Item(1810187, "Kid A", "Radiohead", 2000, instance = 11, folder = 1),
                com.xlollx.songport.sync.Discogs.Item(28461, "Mezzanine", "Massive Attack", 1998, instance = 12, folder = 1),
            ), at = System.currentTimeMillis(),
        ))
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitText(s(R.string.discover_wrapped_title))
        clickTile(s(R.string.discover_myrecords_title))
        // The collection kept is shown (Discogs cannot be reached here).
        waitText("Kid A")
    }

    @Test
    fun theQuestionBeforeRemovingFromTheCollectionAndTheCopiesPickedSurviveTheActivityMadeAnew() {
        twoRecordsOwned()
        click(s(R.string.myrecords_select))
        click("Kid A")
        tap(scrollTo(compose.onNode(hasTestTag(com.xlollx.songport.ui.RECORD_REMOVE_TAG))), "the remove button")
        val title = app.resources.getQuantityString(R.plurals.myrecords_remove_collection_title, 1, 1)
        waitText(title)
        remade()
        // Still asking, about the one copy picked, and nothing has been removed.
        waitText(title)
        waitNode("the question's remove button", hasTestTag(com.xlollx.songport.ui.RECORD_REMOVE_CONFIRM_TAG))
        click(s(R.string.cancel))
        waitText("Mezzanine")
        waitText("Kid A")
        // The pick is kept: the button still says one.
        waitText(app.resources.getQuantityString(R.plurals.myrecords_remove_n, 1, 1))
        org.junit.Assert.assertEquals(2, com.xlollx.songport.sync.Discogs.keptCollection(app.env)!!.items.size)
    }

    @Test
    fun theSearchClosesWithTheXAndOpensAgainWithTheNextSearch() {
        twoRecordsOwned()
        compose.onNode(hasTestTag(com.xlollx.songport.ui.RECORD_SEARCH_TAG)).performTextReplacement("amnesiac")
        // State is written from the main thread (Compose test effects run unconfined).
        compose.runOnUiThread {
            com.xlollx.songport.ui.MyRecordsKept.search.show("amnesiac", listOf(
                com.xlollx.songport.sync.Discogs.Item(77, "Amnesiac", "Radiohead", 2001),
                com.xlollx.songport.sync.Discogs.Item(78, "Pablo Honey", "Radiohead", 1993),
                com.xlollx.songport.sync.Discogs.Item(79, "The Bends", "Radiohead", 1995),
                com.xlollx.songport.sync.Discogs.Item(80, "Hail to the Thief", "Radiohead", 2003),
                com.xlollx.songport.sync.Discogs.Item(81, "In Rainbows", "Radiohead", 2007),
            ))
        }
        waitText("Amnesiac · Radiohead")
        snapshot("discogs-search-close")
        // Only three results show, then the row that opens the rest.
        waitText(s(R.string.myrecords_results_all, 5))
        compose.onAllNodesWithText("In Rainbows · Radiohead").fetchSemanticsNodes().let { org.junit.Assert.assertTrue(it.isEmpty()) }
        // The two icons of a result carry the actions' names; the keyboard is put away so the "show all" row is in view.
        waitNode("the add-to-wantlist icon", androidx.compose.ui.test.hasContentDescription(s(R.string.myrecords_add_want)))
        waitNode("the add-to-collection icon", androidx.compose.ui.test.hasContentDescription(s(R.string.myrecords_add_collection)))
        val front = resumed()
        compose.runOnUiThread {
            front?.let { a -> androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime()) }
        }
        compose.waitForIdle()
        scrollTo(compose.onNode(hasTestTag(com.xlollx.songport.ui.RECORD_RESULTS_MORE_TAG)))
        snapshot("discogs-results-collapsed")
        tap(scrollTo(compose.onNode(hasTestTag(com.xlollx.songport.ui.RECORD_RESULTS_MORE_TAG))), "show all")
        waitText("In Rainbows · Radiohead")
        waitText(s(R.string.myrecords_show_less))
        tap(scrollTo(compose.onNode(hasTestTag(com.xlollx.songport.ui.RECORD_SEARCH_CLOSE_TAG))), "the search's X")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Amnesiac · Radiohead").fetchSemanticsNodes().isEmpty() }
        waitNode("the field is empty", hasTestTag(com.xlollx.songport.ui.RECORD_SEARCH_TAG) and !androidx.compose.ui.test.hasText("amnesiac"))
    }

    @Test
    fun theSearchBeingTypedSurvivesTheActivityMadeAnew() {
        twoRecordsOwned()
        compose.onNode(hasTestTag(com.xlollx.songport.ui.RECORD_SEARCH_TAG)).performTextReplacement("blue lines")
        waitNode("the text typed", hasTestTag(com.xlollx.songport.ui.RECORD_SEARCH_TAG) and androidx.compose.ui.test.hasText("blue lines"))
        compose.waitForIdle()
        remade()
        waitNode("the text kept", hasTestTag(com.xlollx.songport.ui.RECORD_SEARCH_TAG) and androidx.compose.ui.test.hasText("blue lines"))
    }

    @Test
    fun theVenuesTabAndWhatIsTypedSurviveTheActivityMadeAnew() {
        openConcerts()
        click(s(R.string.venues_tab))
        waitText(s(R.string.venues_empty))
        compose.onNode(hasTestTag(com.xlollx.songport.ui.VENUE_SEARCH_TAG)).performTextReplacement("Alcatraz")
        // The text in the field and the keyboard settled before Android makes the activity anew (as StateKeptFlowTest).
        waitNode("the text typed", androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("Alcatraz"))
        compose.waitForIdle()
        remade()
        waitText(s(R.string.venues_empty))
        waitNode("the search kept", androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("Alcatraz"))
    }
}
