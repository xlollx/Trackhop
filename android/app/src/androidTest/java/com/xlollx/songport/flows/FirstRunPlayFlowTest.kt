package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.auth.ServerLoginActivity
import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.providers.label
import com.xlollx.songport.ui.KeySteps
import com.xlollx.songport.ui.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first run of the Google Play build as a new person meets it: from the first launch to a service's key page
 * and back, the ways in that need no key, and what stops a first sync. The settings are a fresh install's, and the
 * connectors the build's own (nothing signed in, the network closed) unless a test says otherwise.
 *
 * Every step leaves a numbered screenshot (ui-out/failures/preview-first-run-*.png in the workflow's artifact): run
 * before and after a redesign, the two sets are the comparison. Elements are found by their strings, never by place.
 */
@RunWith(AndroidJUnit4::class)
class FirstRunPlayFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    override val connectedAtStart = emptyList<String>()

    /** What a fresh install has: every default. */
    override fun baseSettings() = Settings()

    @Before
    fun playBuildWithItsOwnConnectors() {
        assumeTrue("the Google Play build's first run", BuildConfig.STORE_BUILD)
        installConnectors()
    }

    private var shots = 0

    /** The screen as it is once still, as "first-run-<walk>-<nn>-<name>". */
    private fun shot(walk: String, name: String) {
        compose.waitForIdle()
        // Sheets, the keyboard and the opening animation are drawn outside Compose's idea of idle.
        Thread.sleep(1_200)
        snapshot("first-run-$walk-%02d-$name".format(++shots))
    }

    /** Taps a person makes inside the app, counted for the log. */
    private var taps = 0
    private fun press(text: String) { taps++; click(text) }

    private fun pastTheWelcome() = instr.runOnMainSync {
        store.updateSettings { it.copy(onboardingDone = true, whatsNewSeen = WhatsNew.newestVersion) }
    }

    /** The welcome from its first page to the button that ends it, however many pages it has. */
    private fun walkTheWelcome(walk: String? = null) {
        waitText(s(R.string.onboarding_title))
        var page = 1
        walk?.let { shot(it, "welcome-$page") }
        while (!exists(s(R.string.onboarding_connect_first))) {
            assertTrue("the welcome ends", page < 8)
            press(s(R.string.onboarding_next))
            page++
            walk?.let { shot(it, "welcome-$page") }
        }
        press(s(R.string.onboarding_connect_first))
        waitText(s(R.string.first_sync_title))
    }

    private fun goToSyncs() {
        press(s(R.string.tab_syncs))
        waitText(s(R.string.empty_syncs_title))
    }

    @Test
    fun fromTheFirstLaunchToEachKeyPageAndBack() {
        val walk = "1-keys"
        launch()
        walkTheWelcome(walk)
        shot(walk, "services-sheet")
        log("first run: $taps taps from the first launch to the services")

        listOf("spotify" to "Spotify", "youtube" to "YouTube Music", "tidal" to "TIDAL").forEach { (id, tile) ->
            assertTrue("$tile is on the sheet", exists(tile))
            press(tile)
            waitText(s(R.string.setup_title, Providers.byId(id)!!.familyName))
            shot(walk, "$id-key-top")
            if (id == "spotify") {
                waitText(s(R.string.key_premium_title))
                press(s(R.string.key_premium_yes))
            }
            // Every step is within reach, down to the button that ends the last one.
            for (n in 1..KeySteps.COUNT) {
                waitText(s(R.string.key_step_of, n, KeySteps.COUNT))
                shot(walk, "$id-key-step-$n")
                val on = s(if (n < KeySteps.COUNT) R.string.key_next else R.string.setup_save_connect)
                compose.onAllNodes(hasClickAction() and hasText(on)).onFirst().assertIsDisplayed()
                if (n < KeySteps.COUNT) press(on)
            }
            // Back, one screen at a time, to the services.
            for (n in KeySteps.COUNT downTo 2) {
                Espresso.pressBack()
                waitText(s(R.string.key_step_of, n - 1, KeySteps.COUNT))
            }
            if (id == "spotify") { Espresso.pressBack(); waitText(s(R.string.key_premium_title)) }
            Espresso.pressBack()
            waitText(s(R.string.first_sync_title))
            assertTrue("back stays in the app", resumed() is MainActivity)
            shot(walk, "$id-after-back")

            Espresso.pressBack()
            waitGone(s(R.string.first_sync_title))
            waitText(s(R.string.empty_syncs_title))
            shot(walk, "$id-syncs-page")
            // Both ways from the empty page lead to the services: its own button, and "New sync".
            press(s(if (id == "spotify") R.string.new_sync else if (exists(s(R.string.key_connect_other))) R.string.key_connect_other else R.string.empty_syncs_cta_accounts))
            waitText(s(R.string.first_sync_title))
        }

        // Apple Music, with its price at the first step: among all the services, not on the sheet.
        assertFalse("Apple Music is not on the sheet", exists("Apple Music"))
        press(s(R.string.first_sync_see_all))
        waitText(s(R.string.connector_pick_title))
        taps++; clickInDialog(s(R.string.services_group_streaming))
        waitListed("Apple Music")
        taps++; openServiceRow("Apple Music")
        waitText(s(R.string.setup_title, Providers.byId("apple")!!.displayName))
        shot(walk, "apple-key-top")
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.setup_save_connect))).onFirst().performScrollTo()
        shot(walk, "apple-key-end")
        Espresso.pressBack()
        waitGone(s(R.string.setup_save_connect))
        assertTrue("back stays in the app", resumed() is MainActivity)
        shot(walk, "apple-after-back")
        assertEquals("nothing is set up by looking", emptyMap<String, String>(), store.data.settings.clientIds)
    }

    /** Someone who opens a key page and thinks better of it is where they picked the service, free to pick another. */
    @Test
    fun backFromAKeyPageIsBackWhereTheServiceWasPicked() {
        val walk = "2-back"
        launch()
        walkTheWelcome()
        press("Spotify")
        waitText(s(R.string.setup_title, "Spotify"))
        waitText(s(R.string.key_premium_title))
        shot(walk, "key-page")
        Espresso.pressBack()
        waitGone(s(R.string.key_premium_title))
        shot(walk, "after-back")
        waitFor("the services, or the page they were opened on") { exists(s(R.string.first_sync_title)) || exists(s(R.string.empty_syncs_title)) }
    }

    @Test
    fun aServerAndAFileAreReachedWithoutAKey() {
        val walk = "3-no-key"
        launch()
        walkTheWelcome()
        press(s(R.string.first_sync_see_all))
        waitText(s(R.string.connector_pick_title))
        shot(walk, "all-services")
        taps++; clickInDialog(s(R.string.services_group_servers))
        waitListed(SubsonicProvider().familyName)
        shot(walk, "servers")
        taps++; openServiceRow(SubsonicProvider().familyName)
        waitText(s(R.string.connect_title, SubsonicProvider().displayName))
        shot(walk, "server-connect")
        press(s(R.string.connect_continue))
        waitFor("the server's sign-in page") { resumed() is ServerLoginActivity }
        waitText(s(R.string.login_url))
        shot(walk, "server-sign-in")
        log("first run: $taps taps from the first launch to a server's sign-in form")

        // Back: the app, on Accounts, where the server was chosen.
        clickDesc(s(R.string.nav_back))
        waitFor("the app again") { resumed() is MainActivity }
        waitText(s(R.string.connect))
        shot(walk, "server-after-back")

        // A file: added with nothing to sign in to.
        press(s(R.string.connector_add))
        waitText(s(R.string.connector_pick_title))
        taps++; clickInDialog(s(R.string.chooser_cat_files))
        shot(walk, "files-kinds")
        taps++; openServiceRow(LocalFilesProvider.familyName)
        waitFor("File added") { LocalFilesProvider.id in store.data.settings.connectors }
        waitListed(s(R.string.paste_list))
        shot(walk, "file-card")

        // A list pasted in: from the card to Tools, where the dialog is.
        press(s(R.string.paste_list))
        val fields = hasSetTextAction() and hasAnyAncestor(isDialog())
        waitFor("the paste dialog") { compose.onAllNodes(fields).fetchSemanticsNodes().size == 2 }
        compose.onAllNodes(fields and hasText(s(R.string.paste_list_name))).onFirst().performTextInput("My first list")
        compose.onAllNodes(fields and hasText(s(R.string.paste_list_text))).onFirst().performTextInput("Queen - Bohemian Rhapsody\nToto - Africa\nABBA - Dancing Queen")
        shot(walk, "paste-a-list")
        clickInDialog(s(R.string.import_action))
        waitFor("the list imported") { kotlinx.coroutines.runBlocking { LocalFilesProvider.playlists(app.env) }.any { it.name == "My first list" } }
        shot(walk, "list-imported")

        // With a playlist at hand, the Syncs page and "New sync".
        goToSyncs()
        shot(walk, "syncs-page-with-a-file")
        press(s(R.string.new_sync))
        waitText(s(R.string.editor_title_new))
        assertFalse("a list imported is a start", exists(s(R.string.first_sync_title)))
        shot(walk, "new-sync-with-a-file")
    }

    /** The one first sync that needs no key, to its end, on a stand-in server that signs in at once: its taps, counted. */
    @Test
    fun aFirstSyncFromAServerRunsToItsEnd() {
        val walk = "4-server-sync"
        FakeWorld.install()
        FakeWorld.playlists["jellyfin"] = mutableListOf(FakeWorld.FakePlaylist("jf-road", "Road Trip", FakeWorld.songs("jellyfin", 0 until 8)))
        launch()
        walkTheWelcome()
        press(s(R.string.first_sync_see_all))
        waitText(s(R.string.connector_pick_title))
        taps++; clickInDialog(s(R.string.services_group_servers))
        taps++; openServiceRow("Jellyfin")
        waitText(s(R.string.connect_title, "Jellyfin"))
        press(s(R.string.connect_continue_browser))
        waitFor("Jellyfin signed in") { "jellyfin" in FakeWorld.connected }
        // Offered as after a service of the sheet, though it was reached from "See all services".
        waitText(s(R.string.first_sync_ready_title))
        shot(walk, "signed-in")
        press(s(R.string.first_sync_create))
        waitText(s(R.string.editor_title_new))
        shot(walk, "editor")
        taps++; openSourcePicker()
        press("Road Trip")
        shot(walk, "editor-source-chosen")
        press(s(R.string.save))
        waitText(s(R.string.run_now), ms = 30_000)
        shot(walk, "preview")
        press(s(R.string.run_now))
        waitFor("the first run's report", 60_000) { store.data.reports.any { !it.partial } }
        shot(walk, "done")
        log("first run: $taps taps from the first launch to a finished sync, the sign-in form not counted")
        val report = store.data.reports.first { !it.partial }
        assertTrue(report.error ?: "", report.ok)
    }

    /** A playlist's public link, shared to the app and then pasted, with nothing connected. */
    @Test
    fun aPlaylistLinkOpensTheEditorAndSaysWhatItNeeds() {
        val walk = "5-links"
        pastTheWelcome()
        listOf(
            "apple" to "https://music.apple.com/us/playlist/road-trip/pl.u-76oNlqWTvJjy8p3",
            "spotify" to "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "youtube" to "https://music.youtube.com/playlist?list=PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf",
        ).forEach { (id, link) ->
            launch(shareIntent(link))
            waitText(s(R.string.editor_title_new), ms = 20_000)
            shot(walk, "$id-shared")
            openSourcePicker()
            click(s(R.string.editor_source_link))
            compose.onAllNodes(hasSetTextAction() and hasText(s(R.string.link_paste))).onFirst().performTextReplacement(link)
            click(s(R.string.link_use))
            waitText(s(R.string.link_not_connected, Providers.byId(id)!!.displayName))
            shot(walk, "$id-pasted")
        }
    }

    // ------------------------------------------------------------------ what stops a sync that was set up

    /** What the real connector [p] makes of an error answer of its service, through its own (protected) [method]. */
    private fun wordsOf(p: MusicProvider, method: String, answer: HttpResponse): String = madeOf(p, method, answer) as String

    private fun madeOf(p: MusicProvider, method: String, answer: HttpResponse): Any? {
        val m = p.javaClass.declaredMethods.single { it.name == method && !it.isBridge && !it.isSynthetic }
        m.isAccessible = true
        return if (m.parameterCount == 2) m.invoke(p, app.env, answer) else m.invoke(p, answer)
    }

    private fun refusal(message: String, reason: String) =
        HttpResponse(403, """{"error":{"code":403,"message":"$message","errors":[{"reason":"$reason"}]}}""", okhttp3.Headers.headersOf())

    /** The fakes, with [spotify] and [youtube] in the place of theirs, both signed in. */
    private fun signedInWith(spotify: MusicProvider = FakeWorld.spotify, youtube: MusicProvider = FakeWorld.youtube) {
        Providers.install(listOf(spotify, youtube).map { p -> Providers.Factory(p.serviceId) { _ -> p } }, singletons = listOf(LocalFilesProvider))
        FakeWorld.connected += listOf("spotify", "youtube")
        pastTheWelcome()
        instr.runOnMainSync { store.updateSettings { it.copy(connectors = listOf("spotify", "youtube"), connectorsInit = true) } }
    }

    /** YouTube's searches of the day used up in the middle of the first sync: Google's answer in the real connector's words, the app's own from there. */
    @Test
    fun theDailyQuotaOfYouTubeEndsTheFirstSyncHalfway() {
        val walk = "6-quota"
        val answer = refusal("The request cannot be completed because you have exceeded your quota.", "quotaExceeded")
        // As the connector throws it: its words, and the mark that the service is not to be asked again today.
        val quota = wordsOf(YouTubeProvider(), "friendlyApiError", answer)
        val dayOver = madeOf(YouTubeProvider(), "noRetry", answer) as Throwable
        // Several songs are searched at once, on threads of their own: a plain ++ loses a step now and then, and one search more gets through.
        val searches = java.util.concurrent.atomic.AtomicInteger()
        signedInWith(youtube = object : MusicProvider by FakeWorld.youtube {
            override suspend fun search(ctx: Env, track: Track): List<Track> {
                if (searches.incrementAndGet() > 4) throw ProviderException(quota, dayOver, code = 403)
                return FakeWorld.youtube.search(ctx, track)
            }
            // What the engine calls: delegated, it would go to the fake's own search.
            override suspend fun searchFor(ctx: Env, track: Track, playlistId: String?): List<Track> = search(ctx, track)
        })
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openSourcePicker()
        click("Road Trip")
        chooseTarget("YouTube Music")
        click(s(R.string.save))
        waitFor("the quota used up", 30_000) { searches.get() > 4 }
        val since = System.currentTimeMillis()
        shot(walk, "preview-at-the-limit")
        // The day's limit is not a pause to wait out: the preview and the run end at once, without more searches.
        waitText(s(R.string.run_now), ms = 60_000)
        log("first run: the preview gave up ${(System.currentTimeMillis() - since) / 1000} s after the quota was used up, with $searches searches asked")
        shot(walk, "preview")
        val asked = searches.get()
        val run = System.currentTimeMillis()
        click(s(R.string.run_now))
        waitFor("the first run's report", 60_000) { store.data.reports.any { !it.partial } }
        val report = store.data.reports.first { !it.partial }
        log("first run: the run ended after ${(System.currentTimeMillis() - run) / 1000} s, ${searches.get() - asked} searches asked, ok=${report.ok}, added ${report.added}, interrupted=${report.searchInterrupted}, error=${report.error}, notes=${report.notes}")
        assertTrue("the run says it stopped before the end: ${report.notes}", report.searchInterrupted)
        assertEquals("the songs found before the limit are added", 4, report.added)
        shot(walk, "card-after-the-run")
        launch(tabIntent(MainActivity.TAB_LOG))
        waitText("today's YouTube limit ran out", substring = true)
        shot(walk, "log")
    }

    /** Spotify's answer to a key whose account has no Premium, in the real connector's words, where the playlists should be. */
    @Test
    fun aSpotifyKeyWithoutPremiumIsExplained() {
        val walk = "7-premium"
        val words = wordsOf(SpotifyProvider(), "friendlyApiError", refusal("Active premium subscription required for the owner of the app.", "premium"))
        log("first run: without Premium: $words")
        signedInWith(spotify = object : MusicProvider by FakeWorld.spotify {
            override suspend fun playlists(ctx: Env): List<Playlist> = throw ProviderException(words, code = 403)
        })
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openSourcePicker()
        waitText(words, substring = true)
        shot(walk, "source-picker")
    }

    /** One of the playlists Spotify makes, which the official connection cannot read: said in the editor once chosen. */
    @Test
    fun aPlaylistMadeBySpotifyIsSaidToBeOutOfReach() {
        val walk = "8-spotify-own"
        FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist("37i9dQZEVXcFakeWeekly0", "Discover Weekly", mutableListOf(), owned = false)
        signedInWith()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openSourcePicker()
        shot(walk, "source-picker")
        clickTile("Discover Weekly")
        waitListedOrShown(s(R.string.spotify_own_playlists_note))
        shot(walk, "editor")
        assertFalse("nothing saved yet", store.data.jobs.isNotEmpty())
    }

    /** [text] on a page that scrolls as a whole: waited for, then brought into view. */
    private fun waitListedOrShown(text: String) {
        waitText(text)
        compose.onAllNodes(hasText(text)).onFirst().performScrollTo()
    }
}
