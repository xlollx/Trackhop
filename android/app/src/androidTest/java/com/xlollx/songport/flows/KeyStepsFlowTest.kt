package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.auth.WebAuthActivity
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.ui.KeyProgressStore
import com.xlollx.songport.ui.KeySteps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A key of one's own, one screen at a time (KeyStepsScreen), with the app's real connectors: for
 * Spotify the question about Premium first, then five steps; whoever leaves at any of them finds it
 * again with what they typed, after the browser, after Android closed the app and after a restart.
 * The services' pages are never opened: the address asked for is caught on its way out.
 */
@RunWith(AndroidJUnit4::class)
class KeyStepsFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    override val connectedAtStart = emptyList<String>()
    private val spotify = SpotifyProvider.SERVICE
    private val youtube = YouTubeProvider.SERVICE
    private val tidal = TidalProvider.SERVICE
    private val spotifyId = "0123456789abcdef0123456789abcdef"

    /** Pages of other sites asked for: counted, not opened. */
    private lateinit var browser: Instrumentation.ActivityMonitor

    @Before
    fun realConnectors() {
        installConnectors()
        browser = instr.addMonitor(
            IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("https"); addCategory(Intent.CATEGORY_BROWSABLE); addCategory(Intent.CATEGORY_DEFAULT) },
            Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true,
        )
    }

    @After
    fun browserBack() { instr.removeMonitor(browser) }

    private fun array(id: Int): Array<String> = (resumed() ?: app).resources.getStringArray(id)
    private fun existsDesc(desc: String) = compose.onAllNodes(hasContentDescription(desc)).fetchSemanticsNodes().isNotEmpty()
    private fun stepOf(n: Int) = s(R.string.key_step_of, n, KeySteps.COUNT)

    /** Accounts with [service] alone, added and without a key: its "Set up" opens the page. */
    private fun openKeyPage(service: String) {
        instr.runOnMainSync { store.updateSettings { it.copy(connectors = listOf(service)) } }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.setup_now))
        click(s(R.string.setup_now))
    }

    private fun waitStep(n: Int, titles: Int) {
        waitText(stepOf(n))
        waitText(array(titles)[n - 1])
    }

    /** The app swiped away and opened again: nothing left but what is on disk. */
    private fun restarted() {
        val a = main()
        instr.runOnMainSync { a.finishAndRemoveTask() }
        waitFor("the app closed") { resumed() == null }
        KeyProgressStore.of(app).reload()
        launch(tabIntent(MainActivity.TAB_SYNCS))
    }

    private fun type(label: Int, text: String) {
        val field = compose.onAllNodes(hasSetTextAction() and hasText(s(label))).onFirst()
        field.performScrollTo()
        field.performTextReplacement(text)
        waitNode("\"$text\" typed", hasSetTextAction() and hasText(text))
        compose.waitForIdle()
    }

    private fun waitTyped(text: String) = waitNode("\"$text\" still there", hasSetTextAction() and hasText(text))

    /** Left and found again three ways: Home and back, the activity made anew, the app started again (from the Syncs tab's "Continue"). */
    private fun leaveAndComeBack(line: String, onPage: () -> Unit) {
        homeAndBack(); onPage()
        remade(); onPage()
        restarted()
        waitText(line)
        click(s(R.string.connect_continue))
        onPage()
    }

    @Test
    fun spotifyEveryStepIsFoundAgainAndTheKeyIsSaved() {
        openKeyPage(spotify)
        waitText(s(R.string.key_premium_title))
        assertEquals("the other versions' box, on this first screen of the builds that have it", BuildConfig.STORE_BUILD, exists(s(R.string.official_only_key, "Spotify")))
        assertFalse("no step before the answer", exists(stepOf(1)))
        remade()
        waitText(s(R.string.key_premium_title))
        click(s(R.string.key_premium_yes))
        for (n in 1..KeySteps.COUNT) {
            waitStep(n, R.array.key_titles_spotify)
            assertFalse("the box only on the first screen", exists(s(R.string.official_only_key, "Spotify")))
            assertEquals("the address on the step that asks for it", n == 3, exists("songport://callback"))
            if (n == 1) assertTrue(exists(s(R.string.key_come_back)))
            if (n == KeySteps.COUNT) type(R.string.setup_field_client_id, spotifyId)
            leaveAndComeBack(s(R.string.key_left_at, "Spotify", n, KeySteps.COUNT)) {
                waitStep(n, R.array.key_titles_spotify)
                if (n < KeySteps.COUNT) waitText(s(R.string.key_here_again)) else waitTyped(spotifyId)
            }
            if (n < KeySteps.COUNT) click(s(R.string.key_next))
        }
        click(s(R.string.setup_save_connect))
        waitFor("the key saved") { store.data.settings.clientIds[spotify] == spotifyId }
        // Spotify's sign-in is a page of the app: opened with the key just typed, then closed.
        waitFor("Spotify's sign-in open") { resumed() is WebAuthActivity }
        val signIn = resumed() as WebAuthActivity
        assertTrue("with the key typed", "client_id=$spotifyId" in signIn.intent.getStringExtra(WebAuthActivity.EXTRA_URL).orEmpty())
        instr.runOnMainSync { signIn.finish() }
        waitFor("back in the app") { resumed() is MainActivity }
        assertNull("nothing left to continue", KeyProgressStore.of(app)[spotify])
        waitText(s(R.string.empty_syncs_cta_accounts))
        assertFalse(exists(s(R.string.connect_continue)))
    }

    @Test
    fun theStepsOpenTheServicesPageAndTheAppStaysWhereItIs() {
        openKeyPage(spotify)
        waitText(s(R.string.key_premium_title))
        click(s(R.string.key_premium_yes))
        waitStep(1, R.array.key_titles_spotify)
        click(s(R.string.key_open_site, "developer.spotify.com"))
        waitFor("Spotify's page asked for") { browser.hits == 1 }
        waitStep(1, R.array.key_titles_spotify)
        click(s(R.string.key_next)); waitStep(2, R.array.key_titles_spotify)
        click(s(R.string.key_next)); waitStep(3, R.array.key_titles_spotify)
        click(s(R.string.setup_copy))
        waitText(s(R.string.setup_copied))
        // Back at the bottom and Android's back: a step at a time, to the question, then out.
        click(s(R.string.nav_back)); waitStep(2, R.array.key_titles_spotify)
        androidx.test.espresso.Espresso.pressBack(); waitStep(1, R.array.key_titles_spotify)
        click(s(R.string.nav_back)); waitText(s(R.string.key_premium_title))
        back()
        waitText(s(R.string.setup_now))
        // Left at the question, nothing was begun.
        click(s(R.string.tab_syncs))
        waitText(s(R.string.empty_syncs_cta_accounts))
        assertFalse(exists(s(R.string.connect_continue)))
    }

    @Test
    fun withoutPremiumThereAreThreeWaysOnAndSomeoneElsesKeyIsWaitedFor() {
        openKeyPage(spotify)
        waitText(s(R.string.key_premium_title))
        click(s(R.string.no))
        waitText(s(R.string.key_no_title))
        val web = com.xlollx.songport.providers.Providers.services().first { it.serviceId == com.xlollx.songport.providers.SpotifyBridgeProvider.SERVICE }.displayName
        assertEquals("the way without a key, where this build has it", !BuildConfig.STORE_BUILD, exists(s(R.string.setup_use_route, web)))
        assertEquals("what this version cannot do, where it is so", BuildConfig.STORE_BUILD, exists(s(R.string.key_no_body)))
        assertTrue(exists(s(R.string.key_no_other)) && exists(s(R.string.key_no_local)))
        remade()
        waitText(s(R.string.key_no_title))

        click(s(R.string.key_no_shared))
        waitText(array(R.array.key_shared_steps)[0])
        assertTrue("the address the other person needs", exists("songport://callback"))
        type(R.string.setup_field_client_id, "from-a-friend")
        leaveAndComeBack(s(R.string.key_left_shared, "Spotify")) {
            waitText(array(R.array.key_shared_steps)[0])
            waitTyped("from-a-friend")
        }
        click(s(R.string.nav_back))
        waitText(s(R.string.key_no_title))
        // Another service: where the music is, asked again.
        click(s(R.string.key_no_other))
        waitText(s(R.string.first_sync_title))
        waitText("TIDAL")
    }

    @Test
    fun youTubeHasTheSameStepsWithoutTheQuestion() {
        openKeyPage(youtube)
        waitStep(1, R.array.key_titles_youtube)
        assertFalse(exists(s(R.string.key_premium_title)))
        assertEquals(BuildConfig.STORE_BUILD, exists(s(R.string.official_only_key, "YouTube Music")))
        // The way that worked before is still there, closed.
        click(s(R.string.setup_long_way_show))
        waitText(array(R.array.setup_steps_youtube_long)[0])
        click(s(R.string.setup_long_way_hide))
        // Only looked at: nothing to continue. The first screen has the bar's arrow, no other "Back" and no "Close".
        assertFalse(existsDesc(s(R.string.ai_done_close)))
        back()
        waitText(s(R.string.setup_now))
        assertNull(KeyProgressStore.of(app)[youtube])

        click(s(R.string.setup_now))
        waitStep(1, R.array.key_titles_youtube)
        for (n in 1 until KeySteps.COUNT) {
            click(s(R.string.key_next))
            waitStep(n + 1, R.array.key_titles_youtube)
            assertFalse(exists(s(R.string.official_only_key, "YouTube Music")))
        }
        type(R.string.setup_field_client_id, "123-abc.apps.example")
        click(s(R.string.setup_save_connect))
        waitText(s(R.string.setup_field_required))
        type(R.string.setup_field_secret, "half-typed")
        leaveAndComeBack(s(R.string.key_left_at, "YouTube Music", 5, KeySteps.COUNT)) {
            waitStep(5, R.array.key_titles_youtube)
            waitTyped("123-abc.apps.example"); waitTyped("half-typed")
        }
        click(s(R.string.setup_save_connect))
        waitFor("the key saved") { store.data.settings.clientSecrets[youtube] == "half-typed" }
    }

    /** The secret pasted where the id goes: said under the field, nothing saved, no sign-in opened. */
    @Test
    fun aSecretPastedAsTheClientIdIsSaidAndNotSaved() {
        openKeyPage(youtube)
        waitStep(1, R.array.key_titles_youtube)
        click(s(R.string.key_have_id))
        waitStep(5, R.array.key_titles_youtube)
        instr.runOnMainSync {
            app.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("", "GOCSPX-not-a-real-one"))
        }
        click(s(R.string.lastfm_key_paste))
        waitTyped("GOCSPX-not-a-real-one")
        click(s(R.string.setup_save_connect))
        waitText(s(R.string.key_id_secret))
        waitStep(5, R.array.key_titles_youtube)
        assertNull("nothing saved", store.data.settings.clientIds[youtube])
        assertEquals("no browser opened", 0, browser.hits)
        type(R.string.setup_field_client_id, "two words")
        waitGone(s(R.string.key_id_secret))
        click(s(R.string.setup_save_connect))
        waitText(s(R.string.key_id_wrong))
        assertNull("nothing saved", store.data.settings.clientIds[youtube])
    }

    /** Spotify's page address, with the id in it; and after a sign-in that came to nothing, the key is one tap from the connect dialog. */
    @Test
    fun theIdIsTakenFromTheAddressAndTheDialogLeadsBackToTheKey() {
        openKeyPage(spotify)
        click(s(R.string.key_premium_yes))
        waitStep(1, R.array.key_titles_spotify)
        click(s(R.string.key_have_id))
        waitStep(5, R.array.key_titles_spotify)
        type(R.string.setup_field_client_id, "https://developer.spotify.com/dashboard/$spotifyId")
        click(s(R.string.setup_save_connect))
        waitFor("the id alone saved") { store.data.settings.clientIds[spotify] == spotifyId }
        waitFor("Spotify's sign-in open") { resumed() is WebAuthActivity }
        val signIn = resumed()!!
        instr.runOnMainSync { signIn.finish() }
        waitFor("back in the app") { resumed() is MainActivity }
        click(s(R.string.connect))
        waitText(s(R.string.connect_title, "Spotify"))
        clickInDialog(s(R.string.setup_cta))
        waitTyped(spotifyId)
    }

    @Test
    fun tidalHasItsStepsAndNoBox() {
        openKeyPage(tidal)
        for (n in 1..KeySteps.COUNT) {
            waitStep(n, R.array.key_titles_tidal)
            waitText(array(R.array.setup_steps_tidal)[n - 1])
            assertFalse("no box on TIDAL's page", exists(s(R.string.official_only_link)))
            assertEquals(n == 3, exists("songport://callback"))
            if (n < KeySteps.COUNT) click(s(R.string.key_next))
        }
        // Closed at the last step: the Syncs tab says so, and its other button still leads to the services.
        clickDesc(s(R.string.ai_done_close))
        waitText(s(R.string.setup_now))
        click(s(R.string.tab_syncs))
        waitText(s(R.string.key_left_at, "TIDAL", 5, KeySteps.COUNT))
        click(s(R.string.key_connect_other))
        waitText(s(R.string.first_sync_title))
    }

    @Test
    fun aKeyAlreadySavedIsChangedOnItsOnePage() {
        instr.runOnMainSync { store.updateSettings { it.copy(clientIds = mapOf(spotify to "saved-before")) } }
        instr.runOnMainSync { store.updateSettings { it.copy(connectors = listOf(spotify)) } }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText("Spotify")
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.setup_cta))
        click(s(R.string.setup_cta))
        waitTyped("saved-before")
        waitText(s(R.string.setup_clear))
        assertFalse(exists(s(R.string.key_premium_title)))
        assertFalse(exists(stepOf(1)))
        // The steps' own check here too: an address with no id in it is said under the field, and the key saved stays.
        type(R.string.setup_field_client_id, "https://developer.spotify.com/dashboard")
        click(s(R.string.setup_save))
        waitText(s(R.string.key_id_wrong))
        assertEquals("saved-before", store.data.settings.clientIds[spotify])
    }

    @Test
    fun aServiceRemovedFromAccountsLeavesNothingToContinue() {
        openKeyPage(tidal)
        waitStep(1, R.array.key_titles_tidal)
        click(s(R.string.key_next))
        waitStep(2, R.array.key_titles_tidal)
        clickDesc(s(R.string.ai_done_close))
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.account_remove))
        click(s(R.string.account_remove))
        waitFor("TIDAL removed") { store.data.settings.connectors.isEmpty() }
        assertNull(KeyProgressStore.of(app)[tidal])
    }

    /** Text at twice its size: every word and button can still be reached, and the titles are headings. */
    @Test
    fun withVeryLargeTextEveryScreenCanBeRead() {
        shell("settings put system font_scale 2.0")
        try {
            Thread.sleep(1_500)
            launch(tabIntent(MainActivity.TAB_SYNCS))
            click(s(R.string.empty_syncs_cta_accounts))
            waitText(s(R.string.first_group_ready))
            snapshot("key-large-sheet")
            // Where Spotify needs no key its row is a sign-in: TIDAL's steps there.
            val titles = if (BuildConfig.STORE_BUILD) R.array.key_titles_spotify else R.array.key_titles_tidal
            if (BuildConfig.STORE_BUILD) {
                click("Spotify", substring = true)
                waitText(s(R.string.key_premium_title))
                for (b in listOf(R.string.key_premium_yes, R.string.no)) compose.onAllNodes(hasClickAction() and hasText(s(b))).onFirst().performScrollTo().assertIsDisplayed()
                snapshot("key-large-question")
                click(s(R.string.key_premium_yes))
            } else click("TIDAL", substring = true)
            for (n in 1..KeySteps.COUNT) {
                waitStep(n, titles)
                compose.onAllNodes(isHeading() and hasText(array(titles)[n - 1])).onFirst().assertExists()
                val next = s(if (n < KeySteps.COUNT) R.string.key_next else R.string.setup_save_connect)
                snapshot("key-large-step$n")
                for (b in listOfNotNull(next, s(R.string.nav_back).takeIf { n > 1 || BuildConfig.STORE_BUILD })) compose.onAllNodes(hasClickAction() and hasText(b)).onFirst().performScrollTo().assertIsDisplayed()
                if (n < KeySteps.COUNT) click(next)
            }
        } finally {
            shell("settings put system font_scale 1.0")
            Thread.sleep(1_500)
        }
    }

    // ------------------------------------------------------------------ pictures for review: Italian, light and dark

    private fun pictures(theme: String) {
        val dark = theme == "DARK"
        fun shot(name: String) { Thread.sleep(700); compose.waitForIdle(); snapshot("$name-${if (dark) "dark" else "light"}") }
        instr.runOnMainSync { store.updateSettings { it.copy(themeMode = theme) } }
        setLocale("it")
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        click(s(R.string.empty_syncs_cta_accounts))
        waitText(s(R.string.first_group_ready))
        shot("1-sheet")
        openKeyPage(spotify)
        waitText(s(R.string.key_premium_title)); shot("2-question")
        click(s(R.string.no)); waitText(s(R.string.key_no_title)); shot("3-no")
        click(s(R.string.key_no_shared)); waitText(array(R.array.key_shared_steps)[0]); shot("4-shared")
        click(s(R.string.nav_back)); waitText(s(R.string.key_no_title))
        back(); waitText(s(R.string.key_premium_title))
        click(s(R.string.key_premium_yes))
        for (n in 1..KeySteps.COUNT) {
            waitStep(n, R.array.key_titles_spotify); shot("5-spotify-step$n")
            if (n == 3) { homeAndBack(); waitText(s(R.string.key_here_again)); click(s(R.string.setup_copy)); shot("6-back-at-step3") }
            if (n < KeySteps.COUNT) click(s(R.string.key_next))
        }
        repeat(2) { click(s(R.string.nav_back)) }
        waitStep(3, R.array.key_titles_spotify)
        restarted()
        waitText(s(R.string.key_left_at, "Spotify", 3, KeySteps.COUNT)); shot("7-syncs")
        for ((service, titles) in listOf(youtube to R.array.key_titles_youtube, tidal to R.array.key_titles_tidal)) {
            openKeyPage(service)
            for (n in 1..KeySteps.COUNT) {
                waitStep(n, titles); shot("8-$service-step$n")
                if (n < KeySteps.COUNT) click(s(R.string.key_next))
            }
        }
    }

    @Test fun picturesInItalianLight() = pictures("LIGHT")
    @Test fun picturesInItalianDark() = pictures("DARK")
}
