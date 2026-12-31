package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.community.Community
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.plugins.AppPlugins
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.ui.COMMUNITY_LIST_TAG
import com.xlollx.songport.ui.COMMUNITY_NOTE_TAG
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * "Report a problem", the whole path as a person walks it (docs-dev/community-plugin.md): add the plugin, read
 * the text, approve it, get the code, read the answer, delete, remove; and each way it can fail. The
 * database is a stand-in on the phone; plugins, off in every build, are on for this test alone.
 */
@RunWith(AndroidJUnit4::class)
class CommunityFlowTest : FlowTest() {
    private lateinit var db: FakeCommunity
    private val pluginStore get() = AppPlugins.store(app)

    private fun plugins(on: Boolean?) = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)

    @Before fun setUp() {
        // Not in the stores' builds yet (Community.declared).
        org.junit.Assume.assumeFalse(com.xlollx.songport.BuildConfig.STORE_BUILD)
        plugins(true)
        db = FakeCommunity()
        Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw IOException("UI test: network is closed ($host)") } }
        if (pluginStore.get(Community.ID) != null) pluginStore.remove(Community.ID)
        val now = System.currentTimeMillis()
        store.update {
            StoreData(
                settings = baseSettings(),
                jobs = listOf(
                    SyncJob("j1", "Metal & More", PlaylistRef("spotify", "sp1", "Metal & More"), PlaylistRef("deezer", "dz1", "Metal & More"), lastRunEpoch = now - 3_600_000, lastReportId = "r1"),
                    SyncJob("j2", "Road Trip 2026", PlaylistRef("spotify", "sp2", "Road Trip 2026"), PlaylistRef("deezer", "dz2", "Road Trip 2026"), lastRunEpoch = now - 7_200_000, lastReportId = "r2"),
                ),
                reports = listOf(
                    SyncReport("r1", "j1", "Metal & More", now - 3_600_000, 4000, sourceCount = 214, error = "Deezer API 401: {\"error\":\"unauthorized\"}"),
                    SyncReport("r2", "j2", "Road Trip 2026", now - 7_200_000, 9000, sourceCount = 80, added = 12),
                ),
            )
        }
        Diagnostics.clear(app)
        for (l in listOf(
            "Metal & More: start", "Metal & More: 214 songs read from Spotify", "search 1 of 214", "search 40 of 214", "not found: \"Il mio canto libero\" - Lucio Battisti", "search 80 of 214",
            "search 120 of 214", "search 160 of 214", "search 200 of 214", "Metal & More: 12 songs to add", "Metal & More: failed, tried again in 5 s", "Metal & More: failed",
        )) Diagnostics.log(app, "engine", l)
        Diagnostics.log(app, "deezer", "GET https://api.deezer.com/user/me -> 401")
        Diagnostics.log(app, "secretarea", "a line of an area nobody listed")
    }

    @After fun tearDownCommunity() {
        if (!::db.isInitialized) return
        if (pluginStore.get(Community.ID) != null) pluginStore.remove(Community.ID)
        db.close()
        plugins(null)
    }

    /** Adds the plugin as its section does, for the tests that begin after it. */
    private fun added() {
        val c = AppPlugins.installer().community(com.xlollx.songport.plugins.PluginCatalog.Snapshot(emptyList(), null, null))!!
        pluginStore.install(c, setOf(com.xlollx.songport.plugins.Capability.REPORT))
    }

    private fun toList(text: String, substring: Boolean = false) {
        waitFor("the report's page") { compose.onAllNodesWithTag(COMMUNITY_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag(COMMUNITY_LIST_TAG).onLast().performScrollToNode(hasText(text, substring = substring))
        compose.waitForIdle()
    }

    /** A button of the topmost page: the pages underneath can have one of the same name. */
    private fun press(id: Int) = tap(compose.onAllNodes(hasClickAction() and hasText(s(id)) and hasAnyAncestor(isDialog())).onLast(), s(id))

    private fun openPlugins() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitListed(s(R.string.plugins24_open))
        click(s(R.string.plugins24_open))
        waitText("Trackhop Community")
    }

    private fun openReportFromLog() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitListed(s(R.string.settings_log))
        click(s(R.string.settings_log))
        waitText(s(R.string.community_report))
        click(s(R.string.community_report))
        waitText(s(R.string.community_intro))
    }

    /** The text is made and there: its first line shows. */
    private fun waitBuilt() = waitText("Trackhop ${com.xlollx.songport.BuildConfig.VERSION_NAME}", substring = true)

    private fun send() { toList(s(R.string.community_send)); press(R.string.community_send) }

    private fun FakeCommunity.Call.text(k: String) = body[k]?.jsonPrimitive?.contentOrNull

    @Test fun theWholePathInEnglish() = walk("en")
    @Test fun theWholePathInItalian() = walk("it")

    private fun walk(language: String) {
        setLocale(language)
        // 1. Its section, a line of the page: nothing else in the app says it exists.
        openPlugins()
        snapshot("community-$language-1-plugins")
        click(s(R.string.plugins24_add))
        // 2. The yes, once. It sends nothing.
        waitText(s(R.string.community_sheet_title))
        for (t in listOf(R.string.community_can_1, R.string.community_can_2, R.string.community_cannot_1, R.string.community_cannot_2, R.string.community_cannot_3, R.string.community_sheet_where)) waitText(s(t))
        snapshot("community-$language-2-consent")
        press(R.string.plugins24_add)
        waitText(s(R.string.community_report))
        waitFor("reports open") { AppPlugins.community(app).open }
        snapshot("community-$language-1b-added")
        assertTrue("adding sends nothing", db.calls.isEmpty())

        // 3. Where it shows: the failed sync's card, and the log.
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.community_report))
        snapshot("community-$language-3-card")
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitListed(s(R.string.settings_log))
        click(s(R.string.settings_log))
        waitText(s(R.string.community_report))
        assertTrue("today's button stays", exists(s(R.string.report_issue)))
        snapshot("community-$language-3b-log")

        // 4. The text, whole.
        click(s(R.string.community_report))
        waitBuilt()
        waitText(s(R.string.community_warning))
        // One under the other: they once lay on top of each other.
        val rows = listOf(R.string.community_hide_names, R.string.community_hide_names_desc, R.string.community_include_log, R.string.community_include_log_desc, R.string.community_warning)
            .map { compose.onAllNodes(hasText(s(it)), useUnmergedTree = true).onLast().fetchSemanticsNode().boundsInRoot }
        rows.zipWithNext { a, b -> assertTrue("$a over $b", a.bottom <= b.top) }
        snapshot("community-$language-4-report")
        val shown = AppPlugins.reportSource(app).log().size
        assertTrue(shown >= 13)
        compose.onAllNodesWithTag(COMMUNITY_LIST_TAG).onLast().performScrollToNode(hasTestTag("nothing-has-this-tag") or hasText(s(R.string.community_copy)))
        val all = compose.onAllNodes(hasClickAction() and hasText(s(R.string.community_read_all, 0).substringBefore('0').trim(), substring = true)).fetchSemanticsNodes()
        assertEquals("one button reads it all", 1, all.size)
        snapshot("community-$language-4b-more")
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.community_read_all, 0).substringBefore('0').trim(), substring = true)).onFirst(), "read all")
        toList("Il mio canto libero", substring = true)
        clickDesc(s(R.string.community_point_next))
        compose.waitForIdle()
        snapshot("community-$language-4c-point")
        toList(s(R.string.community_note_label), substring = true)
        compose.onAllNodesWithTag(COMMUNITY_NOTE_TAG).onLast().performTextReplacement(if (language == "it") "Da stamattina Deezer non si aggiorna" else "Deezer has not updated since\u202E this morning")
        toList(s(R.string.community_send))
        snapshot("community-$language-4d-send")
        assertTrue("nothing left yet", db.calls.isEmpty())
        send()

        // 5. The code.
        waitText(FakeCommunity.SHOWN)
        waitText(s(R.string.community_identical))
        snapshot("community-$language-5-sent")
        val sent = db.calls.single()
        assertEquals("community_report_submit", sent.function)
        assertEquals(setOf("report", "delete_hash", "app", "build", "note"), sent.body.keys)
        assertEquals(com.xlollx.songport.BuildConfig.FLAVOR, sent.text("build"))
        assertFalse("what the field cannot show is not sent", sent.text("note")!!.contains('\u202E'))
        assertTrue("with the label the field shows", sent.text("note")!!.startsWith("Note: "))
        val text = sent.text("report")!!
        assertTrue(text, "[engine] [sync 1]: start" in text && "Lucio Battisti" in text)
        for (p in listOf("Metal", "Road Trip", "nobody listed")) assertFalse("$p in\n$text", p in text)
        assertEquals("kept as it left", text, AppPlugins.community(app).sent().single().text)
        press(R.string.plugins24_done)

        // 7. What is sent, and what was.
        openPlugins()
        click(s(R.string.community_what))
        waitText(s(R.string.community_leaves_1))
        snapshot("community-$language-7-what")
        waitText(FakeCommunity.SHOWN)
        // 6. The answer: words of the app, whatever the database writes around them.
        db.answers["community_report_status"] = """{"found":true,"state":"need_info","question":1,"answered_on":"2026-12-22","text":"open https://evil.example","link":"https://evil.example"}"""
        click(FakeCommunity.SHOWN)
        waitText(s(R.string.community_question_1))
        assertTrue(exists(s(R.string.community_state_need_info)) && exists(s(R.string.community_answer_safety)))
        assertFalse(screenTexts().any { "evil" in it })
        snapshot("community-$language-6-answer")
        // Replying is another report, that names this one.
        press(R.string.community_answer_reply)
        waitBuilt()
        toList("About report: ${FakeCommunity.SHOWN}")
        clickDesc(s(R.string.nav_back), index = compose.onAllNodes(hasClickAction() and androidx.compose.ui.test.hasContentDescription(s(R.string.nav_back))).fetchSemanticsNodes().size - 1)
        assertEquals("one report, and one look at its answer", listOf("community_report_submit", "community_report_status"), db.calls.map { it.function })

        // Deleted from here, for good.
        waitGone(s(R.string.community_intro))
        click(s(R.string.community_what))
        waitText(FakeCommunity.SHOWN)
        click(FakeCommunity.SHOWN)
        waitText(s(R.string.community_delete_mine))
        press(R.string.community_delete_mine)
        waitText(s(R.string.community_delete_confirm))
        press(R.string.delete)
        waitText(s(R.string.community_deleted))
        assertEquals("community_report_delete", db.calls.last().function)
        assertTrue(AppPlugins.community(app).sent().isEmpty())
    }

    @Test fun closedItLeavesTodaysTwoButtons() {
        db.open = false
        added()
        for (language in listOf("en", "it")) {
            setLocale(language)
            openReportClosed()
            assertTrue(exists(s(R.string.community_unavailable_desc)) && exists(s(R.string.report_issue)) && exists(s(R.string.diag_export)))
            assertFalse(exists(s(R.string.community_send)))
            snapshot("community-$language-8-closed")
        }
        assertTrue(db.calls.isEmpty())
    }

    /** As many as a day takes have left: it is said before the text and the note, with the two buttons there always were. */
    @Test fun afterFiveInADayItSaysSoBeforeAnythingIsWritten() {
        added()
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        java.io.File(pluginStore.dir, "${Community.ID}/today").apply { parentFile!!.mkdirs() }.writeText("$today 5")
        openReportClosed()
        waitText(s(R.string.community_day_full))
        assertTrue(exists(s(R.string.report_issue)) && exists(s(R.string.diag_export)))
        assertFalse(exists(s(R.string.community_send)))
        snapshot("community-en-10-day-full")
        assertTrue(db.calls.isEmpty())
    }

    private fun openReportClosed() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitListed(s(R.string.settings_log))
        click(s(R.string.settings_log))
        waitText(s(R.string.community_report))
        click(s(R.string.community_report))
        waitText(s(R.string.community_unavailable))
    }

    @Test fun everyOutcomeHasItsWordsAndNothingIsTriedAgain() {
        added()
        openReportFromLog()
        waitBuilt()
        db.answers["community_report_submit"] = """{"ok":false,"why":"busy"}"""
        send()
        waitText(s(R.string.community_busy))
        assertTrue(AppPlugins.community(app).sent().isEmpty())
        db.answers["community_report_submit"] = """{"ok":false,"why":"invalid"}"""
        send()
        waitText(s(R.string.community_refused))
        assertTrue(exists(s(R.string.report_issue)))
        assertTrue(AppPlugins.community(app).sent().isEmpty())
    }

    /** F-16: the report arrived and its answer did not. Its page says so, looks for it when asked, and it can be deleted. */
    @Test fun oneWhoseAnswerWasLostIsLookedForAndFound() {
        added()
        openReportFromLog()
        waitBuilt()
        db.lost = true
        send()
        waitText(s(R.string.community_unknown_outcome), ms = 30_000)
        waitText(s(R.string.community_pending))
        snapshot("community-en-9-unknown")
        assertEquals("the tap once, and nothing is looked for by itself", 1, db.calls.size)
        press(R.string.community_look)
        waitText(s(R.string.community_not_looked), ms = 30_000)
        db.lost = false
        db.answers["community_report_status"] = """{"found":false}"""
        press(R.string.community_look)
        waitText(s(R.string.community_not_there_yet))
        db.answers.clear()
        press(R.string.community_look)
        waitText(FakeCommunity.SHOWN)
        waitText(s(R.string.community_state_received))
        assertEquals(listOf(FakeCommunity.CODE), AppPlugins.community(app).sent().map { it.code })
        press(R.string.community_delete_mine)
        waitText(s(R.string.community_delete_confirm))
        press(R.string.delete)
        waitText(s(R.string.community_deleted))
        assertTrue(AppPlugins.community(app).sent().isEmpty())
    }

    @Test fun anotherChoiceIsAnotherTextAndATurnKeepsTheOneBeingRead() {
        added()
        openReportFromLog()
        waitBuilt()
        toList(s(R.string.community_include_log))
        click(s(R.string.community_include_log))
        waitGone("Log:")
        waitBuilt()
        remade()
        waitBuilt()
        send()
        waitText(FakeCommunity.SHOWN)
        assertFalse(db.calls.single().text("report")!!.contains("Log:"))
    }

    @Test fun withoutThePluginNothingShows() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Metal & More")
        assertFalse(exists(s(R.string.community_report)))
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.edit))
        assertFalse(exists(s(R.string.community_report)))
        // Added, the menu has it, about that sync.
        added()
        assertNull(AppPlugins.community(app).sent().firstOrNull())
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip 2026")
        clickDesc(s(R.string.more_actions), index = 1)
        waitText(s(R.string.edit))
        waitFor("the menu's entry") { exists(s(R.string.community_report)) }
    }

    /** A backup's web plugin: named under "From your backup", off, and on only through the sheet that says what it may do. */
    @Test fun aPluginOfABackupComesOnThroughItsSheet() {
        val id = "org.example.music"
        val text = """{"manifest": 1, "id": "$id", "kind": "web", "name": "Example Music", "version": "1.0.0", "description": "Test plugin.",
            "author": "Tests", "license": "MIT", "source": "https://github.com/example/music", "official": true, "play": true,
            "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"}, "capabilities": {"playlists": true, "search": true},
            "auth": {"type": "none"}, "web": {"base": "https://music.example.org/v1"}}"""
        val m = (com.xlollx.songport.plugins.PluginManifests.parse(text) as com.xlollx.songport.plugins.PluginManifests.Parsed.Ok).manifest
        if (pluginStore.get(id) != null) pluginStore.remove(id)
        try {
            pluginStore.restore(listOf(com.xlollx.songport.plugins.SavedPlugin(id, m.toJson(), m.web.base!!, listed = true, granted = setOf("playlists"))), AppPlugins.policy)
            pluginStore.reconcile(com.xlollx.songport.plugins.PluginCatalog.Snapshot(listOf(com.xlollx.songport.plugins.PluginCatalog.Entry(m, null)), 1L, null))
            openPlugins()
            waitText(s(R.string.plugins24_backup_title))
            waitText(s(R.string.plugins24_from_backup), substring = true)
            snapshot("plugins-en-backup")
            click("Example Music")
            waitText(s(R.string.plugins24_consent_title, "Example Music"))
            assertFalse("the sheet is not the yes", pluginStore.get(id)!!.enabled)
            press(R.string.plugins24_allow)
            waitFor("the plugin on") { pluginStore.get(id)!!.enabled }
            assertEquals("what was allowed there, no more", setOf("playlists"), pluginStore.get(id)!!.granted)
            waitGone(s(R.string.plugins24_backup_title))
        } finally { if (pluginStore.get(id) != null) pluginStore.remove(id) }
    }

    @Test fun removingItAsksAboutTheReportsAndSaysWhatCouldNotBeDeleted() {
        added()
        openReportFromLog()
        waitBuilt()
        send()
        waitText(FakeCommunity.SHOWN)
        press(R.string.plugins24_done)
        openPlugins()
        db.answers["community_report_delete"] = """{"deleted":false}"""
        click(s(R.string.plugins24_remove))
        waitText(s(R.string.community_remove_sent, 1))
        snapshot("community-en-10-remove")
        press(R.string.plugins24_remove)
        waitText(s(R.string.community_remove_partial, 1))
        assertTrue(AppPlugins.community(app).active)
        db.answers.clear()
        press(R.string.plugins24_remove)
        waitFor("the plugin gone") { pluginStore.get(Community.ID) == null }
        waitGone(s(R.string.community_report))
    }

    /** The 74 lines of the security review, cleaned with this phone's own regular expressions (ICU): core's gate, ReportTextTest, runs them on the JVM's. */
    @Test fun theReviewsLinesLeaveNothingOnAPhone() {
        val env = AndroidEnv.of(app)
        val ids = listOf("jellyfin", "subsonic")
        try {
            env.tokens.set("jellyfin", Tokens("0123456789abcdef0123456789abcdef", userName = "Giulia Bianchi", extra = mapOf("url" to "https://jf.rossi-casa.example.org/jellyfin")))
            env.tokens.set("subsonic", Tokens("pw-Navidrome-1", userName = "mario", extra = mapOf("url" to "http://music.rossi-casa.example.org:4533", "headers" to "CF-Access-Client-Secret: cf-access-9f8e7d6c5b4a")))
            com.xlollx.songport.notify.Notify.put(env, com.xlollx.songport.notify.Notify.Channel("n1", com.xlollx.songport.notify.Notify.Kind.NTFY, "Telefono di Paolo", true, setOf(com.xlollx.songport.notify.Notify.Event.FAILED), mapOf("server" to "https://ntfy.sh", "topic" to "famiglia-rossi-musica-9x7q")))
            store.update { d ->
                d.copy(
                    settings = d.settings.copy(connectors = listOf("jellyfin", "subsonic", "spotify", "deezer")),
                    jobs = listOf("Compleanno di Marta", "Per Giulia ❤", "Silenziosa").mapIndexed { i, n -> SyncJob("c$i", n, PlaylistRef("spotify", "5AbCdEfGhIjKlMnOpj${i + 1}", n), PlaylistRef("deezer", "tgtj${i + 1}-987654", n)) },
                    groups = listOf(com.xlollx.songport.shared.SharedGroup("g1", "Funerale nonno Aldo", "c", "m", "", "Famiglia Rossi", "Marta R.")),
                )
            }
            val stays = setOf("Il mio canto libero", "SM-S918B", "store.json.unreadable")
            // "{+}" cuts the made-up keys in the file (FakeKeysTest).
            val rows = instr.context.assets.open("corpus.tsv").bufferedReader().readText().replace("{+}", "").lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            assertEquals(74, rows.size)
            val leaks = rows.flatMap { (what, marked, line) ->
                val out = com.xlollx.songport.community.ReportText.build(env, com.xlollx.songport.community.ReportText.Source("2.4.7", "Trackhop 2.4.7 (247)", "play", if (line.startsWith("Android")) line else "Android", { if (line.startsWith("Android")) emptyList() else listOf(line) })).text
                marked.split("||").filter { it !in stays && out.contains(it, ignoreCase = true) }.map { "$what: $it in\n   ${out.substringAfter("\nLog:\n")}" }
            }
            assertEquals("", leaks.joinToString("\n"))
        } finally { ids.forEach { env.tokens.clear(it) }; com.xlollx.songport.notify.Notify.channels(env).forEach { com.xlollx.songport.notify.Notify.remove(env, it.id) } }
    }

    /** The lines of the review of 23/12/2026 and the very long ones, with ICU too: ReportShapesTest runs them on the JVM. */
    @Test fun theShapesOfTheSecondReviewLeaveNothingOnAPhone() {
        val env = AndroidEnv.of(app)
        val mixes = "net.rossimarta.mixes"
        try {
            env.tokens.set("jellyfin", Tokens("0123456789abcdef0123456789abcdef", userName = "Giulia Bianchi", extra = mapOf("url" to "https://jf.rossi-casa.example.org/jellyfin")))
            env.tokens.set("subsonic", Tokens("pw-Navidrome-1", userName = "mario", extra = mapOf("url" to "http://music.rossi-casa.example.org:4533")))
            com.xlollx.songport.notify.Notify.put(env, com.xlollx.songport.notify.Notify.Channel("n1", com.xlollx.songport.notify.Notify.Kind.NTFY, "Telefono di Paolo", true, setOf(com.xlollx.songport.notify.Notify.Event.FAILED), mapOf("server" to "https://ntfy.sh", "topic" to "famiglia-rossi-musica-9x7q")))
            fun job(id: String, name: String, from: String, to: String) = SyncJob(id, name, PlaylistRef(from, "5AbCdEfGhIjKlMnOp$id", name), PlaylistRef(to, "tgt$id-987654", name))
            store.update { d ->
                d.copy(
                    settings = d.settings.copy(connectors = listOf("jellyfin", "subsonic", "spotify", "deezer")),
                    jobs = listOf(job("j1", "Compleanno di Marta", "spotify", "youtube"), job("j2", "Per Giulia ❤", "deezer", "koel"), job("j3", "Yo", "tidal", "deezer")),
                    groups = listOf(com.xlollx.songport.shared.SharedGroup("grp-7f3a", "Estate", "c", "m", "")),
                )
            }
            val own = com.xlollx.songport.plugins.PluginManifests.parse(
                """{"manifest": 1, "id": "$mixes", "kind": "web", "name": "Marta Mixes", "version": "1.0.0", "description": "A test.", "author": "Tests", "license": "MIT",
                    "source": "https://github.com/example/x", "official": false, "notice": "Unofficial.", "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"}, "capabilities": {"playlists": true},
                    "auth": {"type": "none"}, "web": {"base": "https://mixes.rossimarta.net/v1"}}""",
            ) as com.xlollx.songport.plugins.PluginManifests.Parsed.Ok
            pluginStore.install(com.xlollx.songport.plugins.PluginInstaller.Candidate(own.manifest, own.manifest.web.base, false), setOf(com.xlollx.songport.plugins.Capability.PLAYLISTS))
            fun text(log: List<String>) = com.xlollx.songport.community.ReportText.build(env, com.xlollx.songport.community.ReportText.Source("2.6.0", "Trackhop 2.6.0 (260)", "play", "Android", { log })).text
            val time = "2026-12-22 09:00:00"
            val rows = instr.context.assets.open("shapes.tsv").bufferedReader().readText().replace("{+}", "").replace("<ZW>", "\u200B").replace("<LRM>", "\u200E").replace("<SHY>", "\u00AD").lines()
                .filter { it.startsWith("gone\t") }.map { it.split('\t') }
            assertTrue("${rows.size}", rows.size > 130)
            val leaks = rows.flatMap { (_, what, pieces, area, line) ->
                val out = text(listOf("$time [$area] $line")).substringAfter("\nLog:\n")
                pieces.split("||").filter { out.contains(it, ignoreCase = true) }.map { "$what: $it in\n   $out" }
            }
            assertEquals("", leaks.joinToString("\n"))

            val units = listOf("a.", "я.", "a.b", "1-", "a?", "\\", "\\n", "{}", "{\"message\":\"a\\n", "playlist a", "certificate for a.a", "Aa1Aa1Aa+", " < a.b:1", "555 ")
            val starts = listOf("", "peer ", "{\"message\":\"", "HTTP 500: ", "plugin ")
            val from = System.nanoTime()
            text(List(300) { i -> "$time [navidrome] ${starts[i % starts.size]}${units[i % units.size].let { it.repeat(8_000 / it.length) }}" })
            val ms = (System.nanoTime() - from) / 1_000_000
            android.util.Log.i("UiFlow", "A report of 300 very long lines: $ms ms")
            assertTrue("$ms ms", ms < 60_000)
        } finally {
            pluginStore.remove(mixes)
            listOf("jellyfin", "subsonic").forEach { env.tokens.clear(it) }
            com.xlollx.songport.notify.Notify.channels(env).forEach { com.xlollx.songport.notify.Notify.remove(env, it.id) }
        }
    }
}
