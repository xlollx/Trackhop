package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.diy.AppDiy
import com.xlollx.songport.diy.DiyBrowser
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.RecipeFormat
import com.xlollx.songport.diy.SavedDiy
import com.xlollx.songport.diy.SiteReport
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.WebViewInfo
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.ui.DIY_SEND_TEXT_TAG
import com.xlollx.songport.ui.DiyGuideActivity
import com.xlollx.songport.ui.DiySendActivity
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Can't find your service? Add it yourself": the whole guide against a made-up site ([MusicaBlu]), and what the user reads when something goes wrong.
 * The site is answered inside the browser: nothing leaves the phone.
 */
@RunWith(AndroidJUnit4::class)
class DiyGuideFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val site = MusicaBlu()
    private val webView = WebViewInfo.provider
    private val services get() = Providers.diy()!!
    private val recipes get() = File(app.env.dataDir, "diy/recipes.json")


    @Before fun openSite() {
        diyShown(true)
        services.all().forEach { services.remove(it.number) }
        services.dropTrial()
        recipes.delete()
        app.env.keyValues("diy_state").clear()
        DiyBrowser.site = site::answer
        // The emulators' WebView is old, and what the app says about that is not what these are about.
        WebViewInfo.provider = { WebViewInfo.Pkg("com.google.android.webview", "999.0.0.0", 1) }
    }

    @After fun closeSite() {
        (resumed() as? DiyGuideActivity)?.let { a -> instr.runOnMainSync { a.finish() } }
        runCatching { services.all().forEach { services.remove(it.number) }; services.dropTrial() }
        DiyBrowser.site = null
        WebViewInfo.provider = webView
        diyShown(null)
        assertEquals("nothing goes to another site", emptyList<String>(), site.elsewhere.toList())
    }

    // ------------------------------------------------------------------ the browser, as the user moves in it

    private fun webView(): WebView {
        var w: WebView? = null
        fun look(v: View) { if (v is WebView) w = v else if (v is ViewGroup) for (i in 0 until v.childCount) look(v.getChildAt(i)) }
        waitFor("the site's page") { (resumed() as? DiyGuideActivity)?.let { a -> instr.runOnMainSync { look(a.window.decorView) } }; w != null }
        return w!!
    }

    private fun goTo(path: String) { val w = webView(); instr.runOnMainSync { w.loadUrl(MusicaBlu.URL + path) } }

    private fun inPage(js: String): String {
        val w = webView(); val l = CountDownLatch(1); var out = ""
        instr.runOnMainSync { w.evaluateJavascript(js) { out = it; l.countDown() } }
        assertTrue(l.await(10, TimeUnit.SECONDS))
        return out
    }

    /** Two pictures for the preview, light and dark, once the site's page is drawn too: Compose does not wait for that. */
    private fun picture(name: String) {
        val store = Store.get(app); val was = store.data.settings.themeMode
        for (mode in listOf("DARK", "LIGHT")) { store.updateSettings { it.copy(themeMode = mode) }; compose.waitForIdle(); Thread.sleep(900); snapshot("$name-${mode.lowercase()}") }
        store.updateSettings { it.copy(themeMode = was) }; compose.waitForIdle()
    }

    private fun waitGuide() = waitFor("the guide") { resumed() is DiyGuideActivity }
    private fun field(tag: String) = compose.onAllNodes(hasTestTag(tag)).onFirst()

    private fun openGuide() {
        val before = resumed()
        app.startActivity(DiyGuideActivity.intent(app).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
        waitFor("the guide") { resumed() is DiyGuideActivity && resumed() !== before }
        waitText(s(R.string.diy_missing_title))
    }

    private fun toSignIn(address: String = "www.musicablu.example") {
        field(DiyGuideActivity.ADDRESS_TAG).performTextInput(address)
        click(s(R.string.diy_open_site))
        waitText(s(R.string.diy_step_1))
    }

    /** What a page asks as it opens is seen only by a browser engine that runs a script at a page's start: not the one of API 30's emulator (WebView 83). */
    private fun needsPageStart() = org.junit.Assume.assumeTrue("an old WebView: the notice says so instead", DiyBrowser.canWatch)

    private fun toPlaylists() {
        toSignIn()
        click(s(R.string.diy_signed_in))
        waitText(s(R.string.diy_step_2))
        goTo("/library")
    }

    private fun toSongs(id: String = "pl-1001") {
        toPlaylists()
        waitText(plural(R.plurals.diy_found_playlists, 4, 4))
        click(s(R.string.diy_next))
        waitText(s(R.string.diy_step_3))
        goTo("/playlist/$id")
    }

    /** A service as the guide leaves it, for what comes after. */
    private fun made(): Int {
        AppDiy.transport(app).signed(DiyServices.TRIAL)
        return services.add(RecipeFormat.read(MusicaBlu.RECIPE)).number
    }

    private fun read(n: Int) = runCatching { runBlocking { Providers.byId(DiyServices.id(n))!!.playlists(app.env) } }

    private fun openService(name: String = "Musica Blu") {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitListed(name)
        click(name)
    }

    // ------------------------------------------------------------------ the guide

    @Test fun theWholeGuideFromWhichServiceToASource() {
        needsPageStart()
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        clickDesc(s(R.string.connector_add))
        waitChooser()
        waitListed(s(R.string.diy_cant_find))
        picture("diy-0-which-service")
        click(s(R.string.diy_cant_find))
        waitGuide()
        waitText(s(R.string.diy_address_text))
        picture("diy-1-address")

        toSignIn()
        goTo("/login")
        waitFor("the password field") { inPage("!!document.querySelector('input[type=password]')") == "true" }
        assertEquals("nothing of Trackhop's is in the page during the sign-in", "\"undefined undefined\"", inPage("typeof window.__thGuide + ' ' + typeof window.TrackhopGuide"))
        waitText(MusicaBlu.HOST)
        picture("diy-2-sign-in")
        click(s(R.string.diy_signed_in))

        waitText(s(R.string.diy_step_2))
        goTo("/library")
        waitText(plural(R.plurals.diy_found_playlists, 4, 4))
        waitText(MusicaBlu.HOST)
        picture("diy-3-playlists")
        click(s(R.string.diy_next))

        waitText(s(R.string.diy_step_3))
        goTo("/playlist/pl-1001")
        waitText(plural(R.plurals.diy_found_songs, 120, 120))
        picture("diy-4-songs")
        click(s(R.string.diy_next))

        waitText(s(R.string.diy_songs_title), ms = 60_000)
        waitText(plural(R.plurals.diy_songs_in, 120, 120, "Summer 2026") + " " + s(R.string.diy_site_counts, 120))
        assertTrue(exists("Harbour 1") && exists("The Tides"))
        picture("diy-5-are-these-yours")
        // Made anew, it is where it was.
        val before = resumed()!!
        instr.runOnMainSync { before.recreate() }
        waitFor("the guide made anew") { resumed() is DiyGuideActivity && resumed() !== before }
        waitText(s(R.string.diy_songs_title))
        // A column with the wrong name, and back.
        click(s(R.string.diy_col_artist))
        click(s(R.string.diy_col_album))
        waitText("The Tides live")
        click(s(R.string.diy_col_artist))
        click(s(R.string.diy_col_album))
        click(s(R.string.diy_songs_yes))

        waitText(s(R.string.diy_name_title))
        waitText("Musicablu")
        field(DiyGuideActivity.NAME_TAG).performTextClearance()
        field(DiyGuideActivity.NAME_TAG).performTextInput("Musica Blu")
        waitText(s(R.string.diy_name_note, "Musica Blu"))
        picture("diy-6-name")
        assertFalse("nothing is kept before the last tap", recipes.exists())
        click(s(R.string.diy_add))

        waitFor("back in the app") { resumed() is MainActivity }
        waitListed("Musica Blu")
        picture("diy-7-my-services")
        val made = services.all().single()
        assertEquals(DiyService.State.READY, made.state)
        assertEquals("$.tracks", made.recipe!!.tracks.map.list.toString())
        assertEquals("artist", made.recipe!!.tracks.map.fields[com.xlollx.songport.diy.RowField.ARTISTS].toString())
        // Nothing of what the site answered is on the phone.
        val left = File(app.applicationInfo.dataDir).walkTopDown().filter { it.isFile && "app_webview" !in it.path && "cache" !in it.path && it.length() < 5_000_000 }.filter { "Paper boats 2" in it.readText() }.toList()
        assertEquals(emptyList<File>(), left)
        // And it reads.
        assertEquals(listOf("Summer 2026", "Rainy days", "Running", "Dinner"), read(made.number).getOrThrow().map { it.name })
        assertEquals(120, runBlocking { Providers.byId(made.id)!!.tracks(app.env, "pl-1001") }.size)
        // Among the sources of a sync.
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openSourcePicker()
        clickTile("Musica Blu")
        waitText("Rainy days")
        picture("diy-8-source")
    }

    @Test fun aCountThatIsNotTheSites() {
        needsPageStart()
        site.playlists[0] = MusicaBlu.Playlist("pl-1001", "Summer 2026", 100, says = 112)
        openGuide()
        toSongs()
        waitText(plural(R.plurals.diy_found_songs, 100, 100))
        click(s(R.string.diy_next))
        // The search may ask first: fewer songs than the site counts.
        waitFor("the question or the songs", 60_000) { exists(s(R.string.diy_confirm_songs)) || exists(s(R.string.diy_songs_title)) }
        if (exists(s(R.string.diy_confirm_songs))) { picture("diy-choose-one"); click(s(R.string.diy_choose_this)) }
        waitText(s(R.string.diy_count_wrong, 100, 112), ms = 60_000)
        assertFalse("not as if all were well", exists(s(R.string.diy_songs_yes)))
        picture("diy-wrong-count")
        // The songs that were missing come: read again, all is well.
        site.playlists[0] = MusicaBlu.Playlist("pl-1001", "Summer 2026", 112)
        click(s(R.string.diy_try_again))
        waitText(s(R.string.diy_songs_yes), ms = 60_000)
    }

    @Test fun nothingLikeAListAndTheWaysOut() {
        needsPageStart()
        openGuide()
        toSignIn()
        click(s(R.string.diy_signed_in))
        waitText(s(R.string.diy_step_2))
        goTo("/about")
        waitText(s(R.string.diy_no_list), ms = 30_000)
        picture("diy-no-list")
        click(s(R.string.diy_use_desktop))
        waitGone(s(R.string.diy_use_desktop))
        assertFalse("the browser's own name, without the word for phones", "Mobile" in inPage("navigator.userAgent"))
        goTo("/library")
        waitText(plural(R.plurals.diy_found_playlists, 4, 4))
    }

    /** "Open a playlist directly": the list of all of them is found beside its songs; where it is not, the guide says what is missing and keeps nothing. */
    @Test fun aPlaylistOpenedDirectly() {
        needsPageStart()
        openGuide()
        toSignIn()
        click(s(R.string.diy_signed_in))
        waitText(s(R.string.diy_step_2))
        goTo("/about")
        waitText(s(R.string.diy_skip), ms = 30_000)
        click(s(R.string.diy_skip))
        waitText(s(R.string.diy_step_3))
        goTo("/playlist/pl-1003")
        waitText(plural(R.plurals.diy_found_songs, 34, 34))
        toShownSongs(s(R.string.diy_err_no_playlists))
        picture("diy-no-playlists")
        click(s(R.string.diy_back_to_site))
        waitText(s(R.string.diy_step_2))
        site.sideBar = true
        goTo("/about")
        waitText(s(R.string.diy_skip), ms = 30_000)
        click(s(R.string.diy_skip))
        waitText(s(R.string.diy_step_3))
        goTo("/playlist/pl-1003")
        waitText(plural(R.plurals.diy_found_songs, 34, 34))
        // Beside the songs, the playlists may come a moment after them.
        Thread.sleep(1_500)
        toShownSongs(s(R.string.diy_songs_title))
        waitText(plural(R.plurals.diy_songs_in, 34, 34, "Running") + " " + s(R.string.diy_site_counts, 34))
        assertFalse("nothing is kept before the user says yes", recipes.exists())
    }

    /** "Next", and "This one" to whatever the guide is not sure of, until [text]. */
    private fun toShownSongs(text: String) {
        click(s(R.string.diy_next))
        repeat(3) {
            waitFor("a question or \"$text\"", 60_000) { exists(text) || exists(s(R.string.diy_choose_this)) }
            if (exists(text)) return
            click(s(R.string.diy_choose_this))
        }
        waitText(text, ms = 60_000)
    }

    @Test fun twoListsAndTheUserChooses() {
        needsPageStart()
        site.twoLists = true
        openGuide()
        toPlaylists()
        waitText(s(R.string.diy_next))
        click(s(R.string.diy_next))
        waitText(s(R.string.diy_choose_playlists))
        assertTrue(exists("Old friends", substring = true) && exists("New voices", substring = true))
        picture("diy-two-lists")
        click(s(R.string.diy_neither))
        waitText(s(R.string.diy_step_2))
    }

    @Test fun aPlaylistOfSomebodyElse() {
        needsPageStart()
        openGuide()
        toSongs()
        waitText(plural(R.plurals.diy_found_songs, 120, 120))
        // By the time it is read again, the list no longer has it.
        val gone = site.playlists.removeAt(0)
        click(s(R.string.diy_next))
        waitText(s(R.string.diy_err_not_yours), ms = 60_000)
        picture("diy-not-yours")
        site.playlists.add(0, gone)
        click(s(R.string.diy_back_to_site))
        waitText(s(R.string.diy_step_3))
    }

    @Test fun aServiceTrackhopHasIsConnectedFromThere() {
        openGuide()
        field(DiyGuideActivity.ADDRESS_TAG).performTextInput("not an address")
        click(s(R.string.diy_open_site))
        waitText(s(R.string.diy_address_wrong))
        field(DiyGuideActivity.ADDRESS_TAG).performTextClearance()
        field(DiyGuideActivity.ADDRESS_TAG).performTextInput("https://www.deezer.com/it/")
        click(s(R.string.diy_open_site))
        waitText(s(R.string.diy_known, "Deezer"))
        picture("diy-known-service")
        assertTrue(site.asked.isEmpty())
    }

    @Test fun anOldWebViewIsSaidBeforeTheUserTries() {
        WebViewInfo.provider = { WebViewInfo.Pkg("com.google.android.webview", "83.0.4103.106", 410410686) }
        openGuide()
        waitText(s(R.string.webview_old_notice, "83.0.4103.106"))
        picture("diy-old-webview")
    }

    @Test fun leavingKeepsNothing() {
        needsPageStart()
        openGuide()
        toPlaylists()
        assertTrue(AppDiy.transport(app).signedIn(DiyServices.TRIAL))
        clickDesc(s(R.string.ai_done_close))
        waitText(s(R.string.diy_leave_title))
        picture("diy-leave")
        click(s(R.string.diy_leave))
        waitFor("the guide closed") { resumed() !is DiyGuideActivity }
        waitFor("its sign-in gone") { !AppDiy.transport(app).signedIn(DiyServices.TRIAL) }
        assertFalse(recipes.exists())
        assertTrue(services.all().isEmpty())
    }

    // ------------------------------------------------------------------ a service that is there

    @Test fun aSignInThatRanOut() {
        val n = made()
        assertEquals(4, read(n).getOrThrow().size)
        site.takesSignIn = false
        assertTrue(read(n).exceptionOrNull() is ProviderException)
        openService()
        waitText(s(R.string.diy_text_sign_in, "Musica Blu"))
        picture("diy-sign-in-again")
        click(s(R.string.diy_sign_in_now))
        waitGuide()
        waitText(s(R.string.diy_again_step, "Musica Blu"))
        assertTrue("the address is in view at once", exists(MusicaBlu.HOST))
        picture("diy-sign-in-again-site")
        site.takesSignIn = true
        click(s(R.string.diy_signed_in))
        waitFor("back in the app") { resumed() is MainActivity }
        waitFor("signed in") { services.get(n)!!.state == DiyService.State.READY }
        assertEquals("the recipe is the one it was", 4, read(n).getOrThrow().size)
    }

    @Test fun aSiteThatChangedIsTaughtAgain() {
        needsPageStart()
        val n = made()
        app.env.keyValues("diy_state")[DiyServices.id(n)] = "1|0|CHANGED"
        openService()
        waitText(s(R.string.diy_text_changed, "Musica Blu"))
        picture("diy-changed")
        teach()
        assertEquals("the same service, its syncs go on", listOf(n), services.all().map { it.number })
        waitFor("ready") { services.get(n)!!.state == DiyService.State.READY }
    }

    /** A file brings the name and the site: nothing is sent, and the only ways on are to show it again and to remove it. */
    @Test fun aServiceFromAFileIsShownAgain() {
        needsPageStart()
        services.restore(listOf(SavedDiy(1, "Musica Blu", MusicaBlu.URL + "/library")))
        val n = services.all().single().number
        // Even with a sign-in there.
        AppDiy.transport(app).signed(DiyServices.id(n))
        assertEquals(DiyService.State.RECEIVED, services.get(n)!!.state)
        assertTrue(read(n).isFailure)
        openService()
        waitText(s(R.string.diy_received_text, "Musica Blu", "musicablu.example"))
        picture("diy-received")
        assertEquals("nothing was sent", emptyList<String>(), site.asked.toList())
        teach()
        assertEquals(listOf(n), services.all().map { it.number })
        waitFor("ready") { services.get(n)!!.state == DiyService.State.READY }
        assertEquals(4, read(n).getOrThrow().size)
    }

    /** From "Teach it again" to the songs confirmed: the sign-in first, always, and not looked at. */
    private fun teach() {
        click(s(R.string.diy_teach))
        waitGuide()
        waitText(s(R.string.diy_step_1))
        assertEquals("\"undefined undefined\"", inPage("typeof window.__thGuide + ' ' + typeof window.TrackhopGuide"))
        click(s(R.string.diy_signed_in))
        waitText(plural(R.plurals.diy_found_playlists, 4, 4))
        click(s(R.string.diy_next))
        goTo("/playlist/pl-1002")
        waitText(plural(R.plurals.diy_found_songs, 7, 7))
        click(s(R.string.diy_next))
        waitFor("the question or the songs", 60_000) { exists(s(R.string.diy_confirm_songs)) || exists(s(R.string.diy_songs_title)) }
        if (exists(s(R.string.diy_confirm_songs))) click(s(R.string.diy_choose_this))
        waitText(s(R.string.diy_songs_title), ms = 60_000)
        click(s(R.string.diy_songs_yes))
        waitFor("back in the app") { resumed() is MainActivity }
    }

    /** "I've signed in" too early, or a site that asks once more: the guide stops looking by itself, and what it saw is gone. */
    @Test fun aSignInAskedWhileTheGuideLooks() {
        needsPageStart()
        openGuide()
        toPlaylists()
        waitText(plural(R.plurals.diy_found_playlists, 4, 4))
        goTo("/login")
        waitText(s(R.string.diy_asked_sign_in), ms = 30_000)
        waitText(s(R.string.diy_step_1))
        waitFor("a page nobody looks at") { inPage("typeof window.__thGuide + ' ' + typeof window.TrackhopGuide") == "\"undefined undefined\"" }
        picture("diy-sign-in-asked")
        click(s(R.string.diy_signed_in))
        waitText(s(R.string.diy_step_2))
        goTo("/library")
        waitText(plural(R.plurals.diy_found_playlists, 4, 4))
    }

    /** The site's own page, out of sight, asks a router and moves to this phone: neither is reached, and the lists are still read. */
    @Test fun theHiddenPageNeverReachesHome() {
        site.triesHome = true
        val n = made()
        assertEquals(4, read(n).getOrThrow().size)
        Thread.sleep(1_500)
        assertEquals(120, runBlocking { Providers.byId(DiyServices.id(n))!!.tracks(app.env, "pl-1001") }.size)
        assertEquals(emptyList<String>(), site.elsewhere.toList())
    }

    @Test fun aReceivedRecipeCanBeRemoved() {
        services.restore(listOf(SavedDiy(1, "Musica Blu", MusicaBlu.URL + "/library")))
        openService()
        waitText(s(R.string.diy_received_text, "Musica Blu", "musicablu.example"))
        click(s(R.string.remove))
        waitText(s(R.string.diy_remove_title, "Musica Blu"))
        picture("diy-remove")
        click(s(R.string.remove))
        waitFor("removed") { services.all().isEmpty() }
        assertEquals(emptyList<String>(), site.asked.toList())
    }

    // ------------------------------------------------------------------ how it is made, sent to Trackhop

    /** One sync of the service [n] that worked. */
    private fun synced(n: Int) = app.env.store.update { d ->
        d.copy(jobs = d.jobs + SyncJob("diy-send", "J", PlaylistRef(DiyServices.id(n), "pl-1001", "Summer 2026"), PlaylistRef("csv", "x", "X")), reports = d.reports + SyncReport("diy-send-r", "diy-send", "J", 1, 1))
    }

    private fun shownText(): String = field(DIY_SEND_TEXT_TAG).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("")

    private fun nothingOfTheirs(text: String) {
        for (own in listOf("Musica Blu", "blu-1", "Bearer", "pl-100", "Summer", "Rainy", "Running", "Dinner", "Harbour", "Paper boats", "Tides", "Ferri")) assertFalse("\"$own\" in $text", text.contains(own, ignoreCase = true))
    }

    @Test fun whatWouldBeSentIsShownThenSavedOrPosted() {
        val n = made()
        openService()
        waitText(s(R.string.diy_note))
        assertFalse("not before a sync worked", exists(s(R.string.diy_send_question, "Musica Blu")))
        synced(n)
        val file = File(app.cacheDir, "ui-test-site.txt").apply { delete() }
        Intents.init()
        try {
            intending(hasAction(Intent.ACTION_CREATE_DOCUMENT)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))))
            intending(hasAction(Intent.ACTION_VIEW)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, null))
            openService()
            waitText(s(R.string.diy_send_question, "Musica Blu"))
            picture("diy-send-0-card")
            click(s(R.string.diy_send_see))
            waitFor("the page") { resumed() is DiySendActivity }
            waitText(s(R.string.diy_send_title))
            picture("diy-send-1-page")
            val report = SiteReport.of(services.get(n)!!.recipe!!, BuildConfig.VERSION_NAME)
            assertEquals("all of it", report.text, shownText())
            nothingOfTheirs(report.text)
            assertTrue(exists(s(R.string.diy_send_intro, "musicablu.example")) && exists(s(R.string.diy_send_own_site)) && exists(s(R.string.diy_send_public)))
            click(s(R.string.diy_send_save))
            waitText(s(R.string.diy_send_saved))
            picture("diy-send-2-saved")
            assertEquals(report.text, file.readText())
            click(s(R.string.diy_send_issue))
            intended(allOf(hasAction(Intent.ACTION_VIEW), hasData(report.issueUrl!!)))
            click(s(R.string.cancel))
            waitFor("back in the app") { resumed() is MainActivity }
            openService()
            waitText(s(R.string.diy_note))
            assertFalse("answered", exists(s(R.string.diy_send_question, "Musica Blu")))
        } finally { Intents.release(); file.delete() }
        assertEquals("the site was asked nothing", emptyList<String>(), site.asked.toList())
    }

    @Test fun aNoIsNotAskedAgain() {
        synced(made())
        openService()
        waitText(s(R.string.diy_send_question, "Musica Blu"))
        click(s(R.string.diy_send_no))
        waitGone(s(R.string.diy_send_question, "Musica Blu"))
        openService()
        waitText(s(R.string.diy_note))
        assertFalse(exists(s(R.string.diy_send_question, "Musica Blu")))
    }

    @Test fun howAnUnreadableSiteIsMade() {
        needsPageStart()
        openGuide()
        toSignIn()
        click(s(R.string.diy_signed_in))
        waitText(s(R.string.diy_step_2))
        goTo("/about")
        waitText(s(R.string.diy_send_how), ms = 30_000)
        picture("diy-send-3-way-in")
        click(s(R.string.diy_send_how))
        waitText(s(R.string.diy_send_title))
        picture("diy-send-4-unreadable")
        val text = shownText()
        nothingOfTheirs(text)
        assertTrue(text, "\"result\": \"no list, playlists\"" in text && "\"site\": \"musicablu.example\"" in text && "\"seen\"" in text)
        // Back to the guide, where it was.
        click(s(R.string.cancel))
        waitText(s(R.string.diy_no_list))
        assertFalse(recipes.exists())
    }
}
