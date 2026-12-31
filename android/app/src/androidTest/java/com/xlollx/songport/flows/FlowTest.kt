package com.xlollx.songport.flows

import com.xlollx.songport.ai.clear
import android.Manifest
import android.app.Activity
import android.app.LocaleManager
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.util.Log
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import com.xlollx.songport.ui.breaksAWord
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.xlollx.songport.MainActivity
import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.Store
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.net.Http
import org.junit.Before
import org.junit.Rule
import org.junit.AssumptionViolatedException
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File
import java.io.IOException
import java.util.Collections

/**
 * The base of the UI flow tests: the app on fake services ([FakeWorld]), a fresh store for each
 * test, the network closed (every request through the app's HTTP client fails at once, and the
 * emulator runs in airplane mode in CI), and on a failure a screenshot in /sdcard/ui-test-failures
 * plus the semantics tree in the log. MainActivity is started from the app context as the store
 * screenshots do (ActivityScenario does not see a singleTask activity come up).
 */
abstract class FlowTest {
    /** Made while the test is: an override can use nothing of its own class. */
    protected open fun rule(): ComposeTestRule = createEmptyComposeRule()
    protected val compose: ComposeTestRule = rule()
    protected val instr = InstrumentationRegistry.getInstrumentation()
    protected val app: Context = instr.targetContext.applicationContext
    protected val store: Store get() = Store.get(app)

    @get:Rule val rules: RuleChain = RuleChain.outerRule(compose).around(DrawnAsInTheApp()).around(FailureAndCleanup())

    /** Hosts the app tried to reach during the test: always refused, logged at the end. */
    protected val attemptedHosts: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /** Who is signed in when the test starts; a test can change it before [launch]. */
    protected open val connectedAtStart: List<String> = listOf("spotify", "deezer")

    /**
     * Settings › Developer options › Preview upcoming features at the start: the tests of 1.18's features
     * turn it on (they are hidden in the build otherwise, see com.xlollx.songport.Features).
     */
    protected open val preview2: Boolean = false

    @Before
    fun baseSetUp() {
        // The tests' services are fakes: whatever the emulator's network says, the app is online here
        // (OfflineFlowTest turns it off on purpose).
        internet(true)
        com.xlollx.songport.auth.AuthEvents.consume()
        // The guided tour lives in the process: none left running from the test before.
        com.xlollx.songport.ui.Tour.step.value = null
        Http.onRequest = { host -> attemptedHosts += host; throw IOException("UI test: network is closed ($host)") }
        if (Build.VERSION.SDK_INT >= 33) instr.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        shell("settings put global hide_error_dialogs 1")
        resumed()?.let { a -> instr.runOnMainSync { a.finish() } }
        setRotation(UiAutomation.ROTATION_FREEZE_0)
        setLocale("")
        endSyncs()
        FakeWorld.reset()
        FakeWorld.connected += connectedAtStart
        FakeWorld.install()
        File(app.filesDir, "csv").deleteRecursively()
        com.xlollx.songport.ai.AiClient.clear(app)
        // The support sheet's state lives in the process too: a test that opened it and ended would leave it over the next one.
        instr.runOnMainSync { com.xlollx.songport.ui.SupportChooser.open = false }
        // The poster's choices (QR, layout, art) start from their defaults in every test.
        app.getSharedPreferences("poster", Context.MODE_PRIVATE).edit().clear().commit()
        // Nor the playlists sent by link ("Update by message").
        File(app.filesDir, "link-updates").deleteRecursively()
        // A key begun in the test before and never saved.
        com.xlollx.songport.ui.KeyProgressStore.of(app).let { kept -> kept.state.value.keys.toList().forEach(kept::clear) }
        // Nor what an earlier test left to say about its playlists; the offer to be told is answered, but where GoneSongsFlowTest asks for it.
        com.xlollx.songport.platform.AndroidEnv.of(app).let { env ->
            com.xlollx.songport.sync.PlaylistNotices.entries(env).forEach { com.xlollx.songport.sync.PlaylistNotices.remove(env, it.id) }
            env.keyValues("song_answers").clear()
            env.keyValues("unplayable_put_in").clear()
            env.keyValues("unplayable_fixes").clear()
            File(env.dataDir, "plays-again.json").delete()
            com.xlollx.songport.sync.PlaylistCheck.decline(env)
        }
        com.xlollx.songport.ui.PutBacks.done.value = emptyList()
        store.update { StoreData(settings = baseSettings()) }
        store.flush()
    }

    /**
     * A sync the test before started and did not wait for ends here: going on, it wrote its songs into this test's
     * playlists (MultiSyncFlowTest after MultiSyncEditorFlowTest, UI tests 51869158005: 8 songs, then 11).
     */
    private fun endSyncs() {
        androidx.work.WorkManager.getInstance(app).cancelAllWorkByTag("sync").result.get(30, java.util.concurrent.TimeUnit.SECONDS)
        // One held at a read or waiting at a pause is let go.
        FakeWorld.hold?.complete(Unit); FakeWorld.holdStart?.complete(Unit)
        val syncs = com.xlollx.songport.sync.SyncState
        syncs.running.value.keys.forEach { syncs.stop(it) }
        val end = System.currentTimeMillis() + 30_000
        while (syncs.running.value.isNotEmpty() || syncs.batches.value.isNotEmpty()) {
            if (System.currentTimeMillis() > end) throw AssertionError("A sync of the test before never ended: ${syncs.running.value.keys} ${syncs.batches.value.keys}")
            Thread.sleep(50)
        }
    }

    /**
     * Onboarding and the guided tour done, the connectors signed in, nothing that would open by itself
     * (support card, ISRC lookups, the "What's new" sheet: only WhatsNewFlowTest clears it).
     */
    protected open fun baseSettings() = Settings(
        connectors = connectedAtStart, connectorsInit = true, onboardingDone = true, tourDone = true,
        isrcLookup = false, supportPromptDone = true, appOpens = 0, themeMode = "LIGHT",
        whatsNewSeen = com.xlollx.songport.ui.WhatsNew.newestVersion,
        // The "Did you know?" pill only where TipsFlowTest asks for it.
        tipsPillDismissed = true,
        preview2 = preview2,
    )

    /**
     * Turns the app's internet on or off, on the main thread. The Compose rule resumes what collects the
     * state on the thread that changes it: from the test's own thread, now and then, a line on screen
     * missed the change. In the app the collectors always run on the main thread.
     */
    protected fun internet(on: Boolean) = instr.runOnMainSync { com.xlollx.songport.net.Connectivity.simulate(on) }

    // ------------------------------------------------------------------ the activity

    protected fun mainIntent(): Intent = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    protected fun tabIntent(tab: Int): Intent = mainIntent().putExtra(MainActivity.EXTRA_TAB, tab)

    protected fun shareIntent(text: String): Intent = mainIntent().setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    /**
     * Every activity of the test is drawn as in the app ([launchAsInTheApp]), from its start to its end, those that
     * Android makes anew by itself too (a language chosen on a page). Off only in the flows that drag, or hold a finger
     * down by the Compose rule's own clock: there what another thread tells the page is now and then not drawn. A
     * finger held down with [holdUntil] works either way.
     */
    protected open val drawnAsInTheApp: Boolean = true

    /** Starts [intent] and waits for a new MainActivity to be resumed and drawn. */
    protected fun launch(intent: Intent = mainIntent()): MainActivity {
        store.updateSettings { it.copy(appOpens = 0) }
        val before = resumed()
        val t0 = System.currentTimeMillis()
        app.startActivity(intent)
        val a = waitForNewMain(before)
        val t1 = System.currentTimeMillis()
        compose.waitForIdle()
        log("launch ${intent.action}: resumed after ${t1 - t0} ms, idle after ${System.currentTimeMillis() - t1} ms; on screen: ${screenTexts().take(40)}")
        return a
    }

    /**
     * [launch], with the screen drawn as in the app: what collects the state runs on the main thread, whoever
     * changed it. The Compose rule's own way resumes it on the thread that made the change (a sync's worker, the
     * test), and now and then the screen missed one until the next (4 of 432 made off the main thread, none of
     * 216 on it; drawn as in the app, none of 648), or was drawn on that thread, which cannot open a dialog ("Can't
     * create handler inside thread DefaultDispatcher-worker-5"): for the tests of what appears while a screen is open.
     */
    protected fun launchAsInTheApp(intent: Intent): MainActivity = asInTheApp { launch(intent) }

    /** The activities that come up in [block] are drawn as in the app ([launchAsInTheApp]). */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun <T> asInTheApp(block: () -> T): T =
        androidx.compose.ui.platform.WindowRecomposerPolicy.withFactory(androidx.compose.ui.platform.WindowRecomposerFactory.LifecycleAware) { block() }

    /** [drawnAsInTheApp], for the whole test: inside the Compose rule, which sets its own way first. */
    private inner class DrawnAsInTheApp : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() = if (drawnAsInTheApp) asInTheApp { base.evaluate() } else base.evaluate()
        }
    }

    protected fun waitForNewMain(before: Activity?, ms: Long = 30_000): MainActivity {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            val now = resumed()
            if (now is MainActivity && now !== before) return now
            Thread.sleep(100)
        }
        throw AssertionError("MainActivity did not come up (resumed: ${resumed()?.javaClass?.simpleName})")
    }

    protected fun resumed(): Activity? {
        var found: Activity? = null
        instr.runOnMainSync { found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return found
    }

    protected fun main(): MainActivity = resumed() as? MainActivity ?: throw AssertionError("MainActivity is not on screen")

    /** What Android does to an app left in the background: the activity made anew from its saved state, and drawn as [drawnAsInTheApp] says. */
    protected fun remade() {
        val before = main()
        instr.runOnMainSync { before.recreate() }
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && (resumed() === before || resumed() !is MainActivity)) Thread.sleep(100)
        compose.waitForIdle()
    }

    /** Rotates the screen and waits until the app is drawn turned (MainActivity is not remade for it: the same one). */
    protected fun rotate(to: Int) {
        val before = resumed()
        val was = configOf(before)
        setRotation(to)
        rotatedAway = to != UiAutomation.ROTATION_FREEZE_0
        waitForConfigChange(before, was)
        compose.waitForIdle()
    }

    protected fun configOf(a: Activity?): Configuration? = a?.let { Configuration(it.resources.configuration) }

    /**
     * After the phone's configuration changed (turned, text size, window size, language): the activity
     * on screen has the change, whether it is the same one (MainActivity handles the screen, the
     * theme and the text size itself) or a new one (a language).
     */
    protected fun waitForConfigChange(before: Activity?, was: Configuration?, ms: Long = 30_000): MainActivity {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            val now = resumed()
            if (now is MainActivity && (now !== before || was == null || now.resources.configuration.diff(was) != 0)) return now
            Thread.sleep(100)
        }
        throw AssertionError("MainActivity did not take the new configuration (resumed: ${resumed()?.javaClass?.simpleName})")
    }

    /** The test left the screen turned or the app in another language: putting them back recreates the activity. */
    private var rotatedAway = false
    private var localeChanged = false

    private fun setRotation(r: Int) { runCatching { instr.uiAutomation.setRotation(r) } }

    /** The app's language, as the in-app picker sets it ("" = the phone's). */
    protected fun setLocale(tag: String) {
        localeChanged = tag.isNotEmpty()
        if (Build.VERSION.SDK_INT < 33) {
            // Android 12 and older: the app keeps the choice itself (AppLocale) and applies it on the next activity.
            app.getSharedPreferences("app_locale", Context.MODE_PRIVATE).edit().putString("tag", tag).commit()
            return
        }
        val lm = app.getSystemService(LocaleManager::class.java)
        val want = if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        if (lm.applicationLocales != want) lm.applicationLocales = want
    }

    /** What [cmd] prints. Bounded: nothing can interrupt the read of a command that never ends, and the test would wait for ever. */
    protected fun shell(cmd: String): String {
        val read = java.util.concurrent.FutureTask {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(instr.uiAutomation.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }
        }
        kotlin.concurrent.thread(isDaemon = true, name = "shell $cmd") { read.run() }
        try { return read.get(60, java.util.concurrent.TimeUnit.SECONDS) }
        catch (e: java.util.concurrent.TimeoutException) { throw AssertionError("\"$cmd\" did not end in 60 s", e) }
    }

    // ------------------------------------------------------------------ leaving and coming back (StateKeptFlowTest)

    /** Home, then the app's icon, as a person does it. */
    protected fun homeAndBack() {
        shell("input keyevent KEYCODE_HOME")
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end && resumed() != null) Thread.sleep(100)
        Thread.sleep(800)
        app.startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        )
        val back = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < back && resumed() !is MainActivity) Thread.sleep(100)
        Thread.sleep(800)
        compose.waitForIdle()
    }

    // ------------------------------------------------------------------ strings and nodes

    /** A string in the language the app is shown in now. */
    protected fun s(id: Int, vararg args: Any): String = (resumed() ?: app).getString(id, *args)

    protected fun plural(id: Int, n: Int, vararg args: Any): String = (resumed() ?: app).resources.getQuantityString(id, n, *args)

    protected fun waitText(text: String, ms: Long = 15_000, substring: Boolean = false) =
        waitFor("text \"$text\"", ms) { compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /**
     * [text] in a list that may hold it below the fold (a lazy list makes only what shows, and notices
     * above it push it down): the lists on screen go to it while waiting.
     */
    protected fun waitListed(text: String, ms: Long = 15_000) {
        val end = System.currentTimeMillis() + ms
        val scrollers = androidx.compose.ui.test.hasScrollToNodeAction()
        while (true) {
            compose.onAllNodes(scrollers).fetchSemanticsNodes().indices.forEach { i ->
                runCatching { compose.onAllNodes(scrollers)[i].performScrollToNode(hasText(text)) }
            }
            compose.waitForIdle()
            if (exists(text)) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out after $ms ms waiting for \"$text\" in a list")
            Thread.sleep(200)
        }
    }

    /**
     * The sync editor's source picker: the Source card's playlist field opens its sheet, where the
     * services' marks, the link, Shazam and the radio are.
     */
    protected fun openSourcePicker() {
        waitText(s(com.xlollx.songport.R.string.editor_playlist))
        click(s(com.xlollx.songport.R.string.editor_playlist))
        // The sheet is titled as the step is: two "Source" on screen.
        waitFor("the source picker's sheet") { compose.onAllNodesWithText(s(com.xlollx.songport.R.string.editor_source)).fetchSemanticsNodes().size >= 2 }
    }

    /**
     * The sync editor's target picker: the Target card's playlist field (the last "Playlist" field on
     * the page) opens its sheet, with the services that can be written to.
     */
    protected fun openTargetPicker() {
        val field = hasClickAction() and hasText(s(com.xlollx.songport.R.string.editor_playlist))
        waitFor("the target's field") { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onAllNodes(field).onLast(), "the target's field")
        // The sheet is titled as the step is: two "Target" on screen.
        waitFor("the target picker's sheet") { compose.onAllNodesWithText(s(com.xlollx.songport.R.string.editor_target)).fetchSemanticsNodes().size >= 2 }
    }

    /** The sheet's "Create a new playlist" row (the page's switch says the same, but is not a row to select). */
    protected val newPlaylistRow: SemanticsMatcher
        get() = hasClickAction() and hasText(s(com.xlollx.songport.R.string.editor_new_playlist)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    /** The target chosen through its picker: [service]'s mark, then [playlist] there, or a new playlist when null. */
    protected fun chooseTarget(service: String, playlist: String? = null) {
        openTargetPicker()
        clickTile(service)
        if (playlist == null) {
            waitFor("the new playlist row") { compose.onAllNodes(newPlaylistRow).fetchSemanticsNodes().isNotEmpty() }
            tap(compose.onAllNodes(newPlaylistRow).onFirst(), "Create a new playlist")
        } else {
            waitText(playlist)
            click(playlist)
        }
        waitFor("the target picker closed") { compose.onAllNodesWithText(s(com.xlollx.songport.R.string.editor_target)).fetchSemanticsNodes().size < 2 }
    }

    /**
     * "New sync", for a classic sync: the button, then (from 2.1.1, where a multi sync can be made:
     * two services to write to) "Classic sync" in the sheet that asks which kind. Where the sheet is
     * not shown (no sync yet, one service, none, the tour) the button alone opened what it opens.
     */
    protected fun newSync() {
        click(s(com.xlollx.songport.R.string.new_sync))
        val classic = androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.NEW_SYNC_CLASSIC_TAG)
        val asked = runCatching { compose.waitUntil(2_500) { compose.onAllNodes(classic).fetchSemanticsNodes().isNotEmpty() } }.isSuccess
        if (asked) {
            tap(compose.onAllNodes(classic).onFirst(), "Classic sync")
            waitFor("the kind of sync chosen") { compose.onAllNodes(classic).fetchSemanticsNodes().isEmpty() }
        }
    }

    /**
     * A new multi sync where there is no sync yet: "New sync" opens the classic editor at once (which
     * kind is asked from the second sync on), and "Multi sync" there leads to the other editor.
     */
    protected fun newMultiSync() {
        click(s(com.xlollx.songport.R.string.new_sync))
        waitText(s(com.xlollx.songport.R.string.editor_title_new))
        click(s(com.xlollx.songport.R.string.new_sync_multi))
        waitText(s(com.xlollx.songport.R.string.nway_editor_new))
    }

    /** "Add a playlist" of a multi sync, and its other choices of one: [service] (its id) by its row, then [playlist] by name; null: the first one. */
    protected fun nwayPick(service: String, playlist: String?) {
        val row = androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.nwayServiceTag(service))
        waitNode("$service among the services", row)
        tap(compose.onAllNodes(row).onFirst(), service)
        val list = if (playlist == null) androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.NWAY_NEW_PLAYLIST_TAG) else androidx.compose.ui.test.hasText(playlist) and androidx.compose.ui.test.hasClickAction()
        waitFor("${playlist ?: "a new playlist"} on $service") { compose.onAllNodes(list).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onAllNodes(list).onFirst(), playlist ?: "a new playlist")
        // Chosen, the page is gone.
        waitFor("back in the editor") { compose.onAllNodes(list).fetchSemanticsNodes().isEmpty() || exists(s(com.xlollx.songport.R.string.nway_copy_one)) }
    }

    protected fun clickTile(label: String) {
        val tile = androidx.compose.ui.test.hasText(label)
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).fetchSemanticsNodes().indices.forEach { i ->
            runCatching { compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction())[i].performScrollToNode(tile) }
        }
        compose.waitForIdle()
        click(label)
    }

    protected fun waitGone(text: String, ms: Long = 15_000, substring: Boolean = false) =
        waitFor("no text \"$text\"", ms) { compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    protected fun waitNode(what: String, matcher: SemanticsMatcher, ms: Long = 15_000) =
        waitFor(what, ms) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    protected fun waitFor(what: String, ms: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(ms) { runCatching(condition).getOrDefault(false) }
        } catch (e: Throwable) {
            throw AssertionError("Timed out after $ms ms waiting for $what", e)
        }
    }

    /** Every text on screen now, in all windows (for the log). */
    protected fun screenTexts(): List<String> = runCatching {
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false)
            .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") }
    }.getOrDefault(emptyList())

    protected fun exists(text: String, substring: Boolean = false): Boolean =
        compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The first clickable node showing or named [text] (a button, a row, a menu entry), scrolled into view and tapped. */
    protected fun click(text: String, substring: Boolean = false) =
        tap(compose.onAllNodes(hasClickAction() and (hasText(text, substring = substring) or hasContentDescription(text, substring = substring))).onFirst(), text)

    /** Like [click], but only inside an open dialog: a screen behind it can have a chip or button of the same name (Accounts' "All"). */
    protected fun clickInDialog(text: String) =
        tap(compose.onAllNodes(hasClickAction() and hasText(text) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).onFirst(), text)

    /** Discover is open: Hopback, on top, is a wordmark (a picture that says its name), not a text. */
    protected fun waitDiscover() = waitNode("Hopback on Discover", hasContentDescription(s(com.xlollx.songport.R.string.hopback_name)))

    /**
     * Holds a finger on [n] until [done], as a person does, then lifts it. longClick() counts on the Compose rule's
     * clock: in a screen drawn as in the app no time passes in it, and it is a tap.
     */
    protected fun holdUntil(n: SemanticsNodeInteraction, what: String, done: () -> Boolean) {
        n.performTouchInput { down(center) }
        waitFor(what, condition = done)
        n.performTouchInput { up() }
        compose.waitForIdle()
    }

    /** "Which service?" is open and its services have come (it opens with its title alone while they are read). */
    protected fun waitChooser() {
        waitText(s(com.xlollx.songport.R.string.connector_pick_title))
        waitFor("the chooser's search") { compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.CHOOSER_SEARCH_TAG)).fetchSemanticsNodes().isNotEmpty() }
    }

    /**
     * "Which service?" (two steps): the card of [kind] (a category's name, or "All, A to Z"), then [name]
     * in its list, brought into view first. Never the search field, which may hold the same word.
     */
    protected fun pickService(kind: String, name: String) {
        clickInDialog(kind)
        openServiceRow(name)
    }

    /** On a step of "Which service?" already open: the row of [name], brought into view and tapped. */
    protected fun openServiceRow(name: String) {
        val inDialog = androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())
        val row = hasClickAction() and hasText(name) and !hasSetTextAction() and inDialog
        val lists = androidx.compose.ui.test.hasScrollToNodeAction() and inDialog
        waitFor("a list in the chooser") { compose.onAllNodes(lists).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(lists).fetchSemanticsNodes().indices.forEach { i -> runCatching { compose.onAllNodes(lists)[i].performScrollToNode(row) } }
        compose.waitForIdle()
        waitFor("\"$name\" in the chooser") { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onAllNodes(row).onFirst(), name)
    }

    protected fun clickDesc(desc: String, index: Int = 0) =
        tap(compose.onAllNodes(hasClickAction() and hasContentDescription(desc))[index], desc)

    /** The way back from a page: its arrow, named "Back" (or "Cancel" where leaving drops the edits). */
    protected fun back() {
        val nav = compose.onAllNodes(hasClickAction() and hasContentDescription(s(com.xlollx.songport.R.string.nav_back))).fetchSemanticsNodes()
        if (nav.isNotEmpty()) clickDesc(s(com.xlollx.songport.R.string.nav_back)) else clickDesc(s(com.xlollx.songport.R.string.cancel))
    }

    /** What Compose says of a touch on a node that is not there. */
    private val NO_NODE = listOf("could not find any node", "There are no existing nodes for that selector")

    /** Touches that could not be injected and were replaced by the node's click action (logged, see [tap]). */
    protected val semanticClicks = ArrayList<String>()

    /**
     * Scrolls [n] into view, clear of the glass bottom bar, and taps it. Should the touch not be
     * injectable, the node's own click action is used instead, and that is logged.
     */
    protected fun tap(n: SemanticsNodeInteraction, what: String) {
        runCatching { n.performScrollTo() }
        clearOfBottomBar(n)
        clearOfPinnedPill(n)
        settle(n)
        try {
            n.performClick()
        } catch (e: AssertionError) {
            if (e.message?.contains("inject") != true) throw e
            // No such node at all: Compose says that too as "Failed to inject touch input" (it looks
            // the node up before touching). Nothing was tapped: said as the failure it is, never
            // taken for a menu that closed under the finger. Compose has two ways to say it.
            if (NO_NODE.any { e.message?.contains(it) == true }) throw e
            // A row of a menu or a picker closes it as the finger lifts: the touch landed, and its
            // window went away before the injection was over. Nothing left to tap then; the steps
            // that follow check the choice was made.
            compose.waitForIdle()
            if (runCatching { n.fetchSemanticsNode() }.isFailure) {
                log("touch on \"$what\" closed its window as it landed")
                compose.waitForIdle()
                return
            }
            semanticClicks += what
            log("touch on \"$what\" could not be injected: using its click action")
            n.performSemanticsAction(SemanticsActions.OnClick)
        }
        compose.waitForIdle()
    }

    /**
     * Waits until [n] stands still. A page ends above the keyboard, so while the keyboard slides in
     * or out (a field was just typed in) the page is still moving and a touch aimed at where the
     * node was would land beside it; should the move push the node out of view, it is scrolled to again.
     */
    private fun settle(n: SemanticsNodeInteraction) {
        // A field has the focus and the keyboard is not up yet: it is on its way (it takes the
        // emulator up to a second), and the page will move when it arrives.
        val typing = runCatching {
            compose.onAllNodes(hasSetTextAction() and SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes().isNotEmpty()
        }.getOrDefault(false)
        if (typing && keyboardHeight() == 0) {
            val shown = System.currentTimeMillis() + 2_000
            while (keyboardHeight() == 0 && System.currentTimeMillis() < shown) Thread.sleep(50)
        }
        var last = (runCatching { n.fetchSemanticsNode().boundsInWindow }.getOrNull() ?: return) to keyboardHeight()
        var still = 0
        var moves = 0
        var stuck = 0
        val end = System.currentTimeMillis() + 5_000
        while (still < 3 && System.currentTimeMillis() < end) {
            Thread.sleep(80)
            compose.waitForIdle()
            val node = runCatching { n.fetchSemanticsNode() }.getOrNull() ?: return
            val now = node.boundsInWindow to keyboardHeight()
            // In view: what shows of it (its bounds, cut to its scroller) is all of it. The field being
            // typed in is kept in view by the page as the keyboard arrives, which can push the node out again.
            val inView = node.boundsInWindow.height >= node.size.height - 1 && node.boundsInWindow.width >= node.size.width - 1
            when {
                now == last && inView -> still++
                // Cut by something that does not scroll (a card under the pinned pill): as much in view as it gets.
                now == last && ++stuck >= 4 -> break
                else -> { still = 0; moves++; last = now; runCatching { n.performScrollTo() }; clearOfBottomBar(n); clearOfPinnedPill(n) }
            }
        }
        if (moves > 0) log("settle: moved $moves times, in the end ${runCatching { n.fetchSemanticsNode().boundsInWindow }.getOrNull()} with the keyboard at ${keyboardHeight()} px, still=$still")
    }

    /** How much of the window the keyboard covers now, in pixels (0 = not shown). */
    private fun keyboardHeight(): Int {
        var h = 0
        runCatching {
            val a = resumed() ?: return 0
            instr.runOnMainSync {
                h = androidx.core.view.ViewCompat.getRootWindowInsets(a.window.decorView)?.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())?.bottom ?: 0
            }
        }
        return h
    }


    private fun topOf(n: SemanticsNode): SemanticsNode { var p = n; while (p.parent != null) p = p.parent!!; return p }

    /**
     * performScrollTo leaves a node at the bottom edge of its scroller, which on the tabs runs under
     * the glass bar (the bar would get the tap), or under a floating button at the end of the page
     * (Accounts' "Add connector", Syncs' "New sync": the button would get it): the scroller moves it up
     * above them. The pages leave room below their last item for that.
     */
    protected fun clearOfBottomBar(n: SemanticsNodeInteraction) {
        // Moved above the bar, the node can land under a floating button: looked at again until clear.
        repeat(3) { if (!clearOfBottomBarOnce(n)) return }
    }

    /** One move of [clearOfBottomBar]; false when nothing lies over the node or the page did not move. */
    private fun clearOfBottomBarOnce(n: SemanticsNodeInteraction): Boolean {
        val node = runCatching { n.fetchSemanticsNode() }.getOrNull() ?: return false
        val root = topOf(node).id
        val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNodes().filter { topOf(it).id == root }
        if (tabs.any { it.id == node.id }) return false
        var p = node.parent
        while (p != null && !p.config.contains(SemanticsActions.ScrollBy)) p = p.parent
        val scroller = p ?: return false
        val scroll = scroller.config.getOrNull(SemanticsActions.ScrollBy)?.action ?: return false
        val box = node.boundsInRoot
        // On its side (and on a tablet) the tabs are a rail at the left: nothing lies over the end of the page.
        val barTop = tabs.takeIf { t -> t.map { it.boundsInRoot.top }.distinct().size == 1 }?.minOfOrNull { it.boundsInRoot.top }?.takeIf { box.bottom > it }
        // A floating button: something to tap outside the scroller, over the node down to its lower edge
        // (not a sheet's scrim, which lies under the whole page; a button centred on the same line counts), or over its
        // middle, where the finger goes, though the node shows below it ("Import file" under Accounts' "Add connector").
        val page = scroller.boundsInRoot
        val floating = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { f ->
            val b = f.boundsInRoot
            topOf(f).id == root && f.id != node.id && !inside(f, scroller) && !inside(node, f) &&
                b.overlaps(box) && (b.bottom >= box.bottom && b.center.y >= box.center.y || b.contains(box.center) && b.center.y > page.center.y) &&
                !(b.left <= page.left && b.top <= page.top && b.right >= page.right && b.bottom >= page.bottom)
        }.map { it.boundsInRoot.top }
        val top = (listOfNotNull(barTop) + floating).minOrNull() ?: return false
        val dy = box.bottom - top + 24 * app.resources.displayMetrics.density
        compose.runOnIdle { scroll(0f, dy) }
        compose.waitForIdle()
        return runCatching { n.fetchSemanticsNode().boundsInRoot }.getOrNull()?.let { it != box } ?: false
    }

    /** Whether [n] is [outer] or lies within it. */
    private fun inside(n: SemanticsNode, outer: SemanticsNode): Boolean {
        var a: SemanticsNode? = n
        while (a != null) { if (a.id == outer.id) return true; a = a.parent }
        return false
    }

    /** The sync list's ⋮ on its status line, opened: what the cards show, select syncs, cards or tiles. */
    protected fun syncsMenu() {
        waitFor("the list's menu") { compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.SYNCS_MENU_TAG)).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.SYNCS_MENU_TAG)).onFirst(), "the list's menu")
        compose.waitForIdle()
    }

    /** The sync list's search field, opened by its magnifier when it is not there already (it is in the bar on a low window). */
    protected fun openSyncSearch() {
        val field = androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.SYNC_SEARCH_TAG)
        if (compose.onAllNodes(field).fetchSemanticsNodes().isEmpty()) {
            waitFor("the magnifier") { compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.SYNC_SEARCH_OPEN_TAG)).fetchSemanticsNodes().isNotEmpty() }
            tap(compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.SYNC_SEARCH_OPEN_TAG)).onFirst(), "the magnifier")
        }
        waitFor("the search field") { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Where the pinned Sync-all pill's background ends (its fade included), in root pixels; null while it is not pinned. */
    protected fun pinnedPillBottom(): Float? =
        compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.RUN_ALL_BAND_TAG), useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = false).firstOrNull()
            ?.let { it.boundsInRoot.bottom + com.xlollx.songport.ui.PILL_FADE.value * app.resources.displayMetrics.density }

    /**
     * performScrollTo leaves a node scrolled up at the top edge of the sync list, which is under the
     * pinned Sync-all pill and its background (they take the touch, the card beneath shows nowhere):
     * the list moves it down to below the pill's fade.
     */
    protected fun clearOfPinnedPill(n: SemanticsNodeInteraction) {
        val node = runCatching { n.fetchSemanticsNode() }.getOrNull() ?: return
        val root = topOf(node).id
        val band = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.RUN_ALL_BAND_TAG), useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = false).firstOrNull { topOf(it).id == root } ?: return
        // The pill and its "?" are in the band: they are what is tapped there.
        var a: SemanticsNode? = node
        while (a != null) { if (a.id == band.id) return; a = a.parent }
        val density = app.resources.displayMetrics.density
        val bottom = band.boundsInRoot.bottom + com.xlollx.songport.ui.PILL_FADE.value * density
        if (node.boundsInRoot.top >= bottom || node.boundsInRoot.bottom <= band.boundsInRoot.top) return
        var p = node.parent
        while (p != null && !p.config.contains(SemanticsActions.ScrollBy)) p = p.parent
        val scroll = p?.config?.getOrNull(SemanticsActions.ScrollBy)?.action ?: return
        val dy = bottom - node.boundsInRoot.top + 8 * density
        compose.runOnIdle { scroll(0f, -dy) }
        compose.waitForIdle()
    }

    protected fun scrollTo(node: SemanticsNodeInteraction): SemanticsNodeInteraction = node.also { runCatching { it.performScrollTo() } }

    protected fun SemanticsNode.dp(px: Float): Float = px / app.resources.displayMetrics.density

    protected fun log(msg: String) = Log.i("UiFlow", msg)

    // ------------------------------------------------------------------ failures

    /**
     * Puts rotation and language back, then waits until the app is still. This runs inside the compose
     * rule, whose teardown drains the frames still queued on its test clock from the instrumentation
     * thread, laying out every compose root there: had the phone just been turned back, the activity
     * (recreated for a language, redrawn for a rotation) would be in its own layout on the main thread at that moment, and Compose throws
     * "performMeasureAndLayout called during measure layout" (CardsFlowTest.twoSharedLinksAreComparedAtOnce
     * on API 34, ending in landscape). Waiting for the new activity and for idle here leaves no frame
     * queued and no layout under way.
     */
    private fun restoreAndSettle() {
        // A page of its own over the app (a sign-in) is closed first: the app under it is stopped, a change of language
        // asks it to lay itself out, which a stopped window never does, and the wait for it to be idle never ends.
        if (localeChanged || rotatedAway) runCatching {
            val over = resumed()
            if (over != null && over !is MainActivity) {
                instr.runOnMainSync { over.finish() }
                val end = System.currentTimeMillis() + 10_000
                while (System.currentTimeMillis() < end && resumed() !is MainActivity) Thread.sleep(50)
            }
        }
        val recreates = rotatedAway || (localeChanged && Build.VERSION.SDK_INT >= 33)
        val before = if (recreates) runCatching { resumed() }.getOrNull() else null
        val was = configOf(before)
        if (rotatedAway) setRotation(UiAutomation.ROTATION_FREEZE_0)
        if (localeChanged) runCatching { setLocale("") }
        rotatedAway = false; localeChanged = false
        if (before is MainActivity) runCatching { waitForConfigChange(before, was, ms = 10_000) }
        runCatching { compose.waitForIdle() }
    }

    /** The words on screen broken over two lines, each said with [where]. */
    protected fun brokenWords(where: String): List<String> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).mapNotNull { n ->
            val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
            laid.firstOrNull()?.takeIf { it.breaksAWord() }?.let { r -> "$where: \"" + (0 until r.lineCount).joinToString("|") { r.layoutInput.text.substring(r.getLineStart(it), r.getLineEnd(it)) } + "\"" }
        }.distinct()

    /** A 360 dp phone with the text at 200%. The test puts "wm density" and "font_scale" back. */
    protected fun narrowWithLargeText() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
        shell("settings put system font_scale 2.0")
    }

    /** The screen as it is now, kept with the failure screenshots (ui-out/failures): a preview for review. */
    protected fun snapshot(name: String) {
        runCatching {
            shell("mkdir -p /sdcard/ui-test-failures")
            shell("screencap -p /sdcard/ui-test-failures/preview-$name.png")
        }
    }

    /**
     * A test that never ends (a screen that never comes to rest keeps every wait waiting) would take the whole
     * job's time and say nothing: after [HANG_MS] the place of every thread of the app is logged, the test's and the
     * main one's a few times, with a picture of the screen, and the test is interrupted, so that it fails. Where an
     * interrupt changes nothing (the main thread itself is stuck), the app is ended [STUCK_MS] later: the run
     * stops there, red, and the log has the reason. On until the screen is put back: a hang was there once.
     */
    private inner class HangWatch(private val name: String) {
        private val test = Thread.currentThread()
        /** Off while a failed test says why: that is not to be interrupted. */
        @Volatile var interrupts = true
        @Volatile var hung = false
            private set
        private val thread = kotlin.concurrent.thread(isDaemon = true, name = "hang-watch") {
            try {
                Thread.sleep(HANG_MS)
                hung = true
                val main = android.os.Looper.getMainLooper().thread
                Thread.getAllStackTraces().filterKeys { it !== test && it !== main }.forEach { (t, st) -> trace(t, st) }
                repeat(12) { for (t in listOf(test, main)) trace(t, t.stackTrace); Thread.sleep(700) }
                val end = System.currentTimeMillis() + STUCK_MS
                runCatching { shell("mkdir -p /sdcard/ui-test-failures"); shell("screencap -p /sdcard/ui-test-failures/$name-hung.png") }
                while (System.currentTimeMillis() < end) { if (interrupts) test.interrupt(); Thread.sleep(5_000) }
                for (t in listOf(test, main)) trace(t, t.stackTrace)
                Log.e("UiFlowHang", "$name: an interrupt changed nothing, the app is ended")
                android.os.Process.killProcess(android.os.Process.myPid())
            } catch (_: InterruptedException) { }
        }

        private fun trace(t: Thread, st: Array<StackTraceElement>) =
            st.toList().chunked(35).forEach { part -> Log.e("UiFlowHang", "$name ${t.name} (${t.state})\n" + part.joinToString("\n") { f -> "  at $f" }) }

        fun over() = thread.interrupt()
    }

    /** On failure: the screen to a PNG and the semantics tree to the log. Always: rotation and locale put back. */
    private inner class FailureAndCleanup : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                val watch = HangWatch("${description.testClass.simpleName}.${description.methodName}")
                var passed = false
                try {
                    base.evaluate()
                    passed = true
                } catch (skipped: AssumptionViolatedException) {
                    // A skipped test is not a failure: no screenshot, no dump of the screen.
                    throw skipped
                } catch (t: Throwable) {
                    watch.interrupts = false
                    val name = "${description.testClass.simpleName}.${description.methodName}"
                    runCatching {
                        shell("mkdir -p /sdcard/ui-test-failures")
                        shell("screencap -p /sdcard/ui-test-failures/$name.png")
                    }
                    runCatching {
                        // Is the app still being drawn, and do coroutines still switch threads? (a UI that never catches up with its state)
                        val t0 = android.os.SystemClock.uptimeMillis()
                        val frame = java.util.concurrent.CountDownLatch(1)
                        var frameAt = -1L
                        instr.runOnMainSync { android.view.Choreographer.getInstance().postFrameCallback { frameAt = android.os.SystemClock.uptimeMillis() - t0; frame.countDown() } }
                        frame.await(5, java.util.concurrent.TimeUnit.SECONDS)
                        val io = kotlinx.coroutines.runBlocking { val t = android.os.SystemClock.uptimeMillis(); kotlinx.coroutines.withTimeoutOrNull(5_000) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { } }; android.os.SystemClock.uptimeMillis() - t }
                        // The lifecycle monitor answers on the main thread only.
                        var stages = emptyList<Stage>()
                        instr.runOnMainSync { stages = Stage.values().filter { st -> ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(st).isNotEmpty() } }
                        Log.e("UiFlowProbe", "$name: next frame after ${frameAt} ms, IO round trip ${io} ms, activities in stages $stages, focus ${resumed()?.hasWindowFocus()}")
                    }.onFailure { Log.e("UiFlowProbe", "probe failed", it) }
                    runCatching {
                        // Where the app's own threads are: a request or a lock that never returns shows here.
                        Thread.getAllStackTraces().filter { (t, st) -> st.any { it.className.startsWith("com.xlollx.songport") && !it.className.contains(".flows.") } }
                            .forEach { (t, st) -> Log.e("UiFlowThreads", "$name ${t.name}\n" + st.take(40).joinToString("\n") { "  at $it" }) }
                        // A coroutine waiting on another thread shows no app frame: the main thread and
                        // every busy worker (network, coroutines) too, idle pool threads left out.
                        val idle = listOf("CoroutineScheduler\$Worker.park", "CoroutineScheduler\$Worker.tryPark", "LinkedBlockingQueue.take", "SynchronousQueue", "nativePollOnce")
                        Thread.getAllStackTraces().filter { (t, st) ->
                            t === android.os.Looper.getMainLooper().thread ||
                                (st.any { f -> f.className.startsWith("okhttp3") || f.className.startsWith("kotlinx.coroutines") || f.className.startsWith("java.net") } &&
                                    st.none { f -> idle.any { "${f.className}.${f.methodName}".contains(it) } })
                        }.forEach { (t, st) -> Log.e("UiFlowThreads", "$name busy ${t.name} (${t.state})\n" + st.take(30).joinToString("\n") { "  at $it" }) }
                    }
                    runCatching {
                        compose.onAllNodes(isRoot()).fetchSemanticsNodes().indices.forEach { i ->
                            compose.onAllNodes(isRoot())[i].printToString(maxDepth = Int.MAX_VALUE).chunked(3500).forEach { Log.e("UiFlowTree", "$name root $i\n$it") }
                        }
                    }
                    throw t
                } finally {
                    if (semanticClicks.isNotEmpty()) log("${description.methodName}: touch not injectable on $semanticClicks")
                    if (attemptedHosts.isNotEmpty()) log("${description.methodName}: refused network requests to $attemptedHosts")
                    watch.interrupts = true
                    restoreAndSettle()
                    watch.over()
                    if (passed && watch.hung) throw AssertionError("The test passed, but putting the screen back took more than ${HANG_MS / 1000} s: see UiFlowHang in the log")
                }
            }
        }
    }
}

/** Longer than any flow test takes on the slowest emulator. */
private const val HANG_MS = 240_000L

/** What a test has, once interrupted, to end and say why. */
private const val STUCK_MS = 120_000L
