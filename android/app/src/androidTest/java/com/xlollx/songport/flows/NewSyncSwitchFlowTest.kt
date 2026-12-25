package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.ui.EDITOR_CLASSIC_TAG
import com.xlollx.songport.ui.EDITOR_MULTI_TAG
import com.xlollx.songport.ui.NWAY_ADD_TAG
import com.xlollx.songport.ui.NWAY_COPY_ONE_TAG
import com.xlollx.songport.ui.NWAY_KEEP_EQUAL_TAG
import com.xlollx.songport.ui.NWAY_START_TAG
import com.xlollx.songport.ui.nwayRowTag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** One page for a new sync (2.6.0): its switch goes from classic to multi and back, and what was entered is there on both. */
@RunWith(AndroidJUnit4::class)
class NewSyncSwitchFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm")

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private fun label(id: String) = Providers.byId(id)!!.label(app.env)
    private fun tagged(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun tapTag(tag: String) { waitFor(tag) { tagged(tag) }; tap(compose.onAllNodes(hasTestTag(tag)).onFirst(), tag) }
    private fun toMulti() { tapTag(EDITOR_MULTI_TAG); waitText(s(R.string.nway_editor_new)); waitGone(s(R.string.editor_title_new)) }
    private fun toClassic() { tapTag(EDITOR_CLASSIC_TAG); waitText(s(R.string.editor_title_new)); waitGone(s(R.string.nway_editor_new)) }
    private val nameField get() = compose.onNode(hasText(s(R.string.editor_name)) and hasSetTextAction())

    private fun open() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        click(s(R.string.new_sync))
        waitText(s(R.string.editor_title_new))
    }

    private fun chooseBoth() {
        openSourcePicker()
        clickTile(label("spotify"))
        waitText("Road Trip")
        click("Road Trip")
        waitFor("the source picker closed") { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        chooseTarget(label("deezer"), "Workout")
    }

    @Test
    fun whatWasEnteredIsThereOnBothKinds() {
        open()
        chooseBoth()
        scrollTo(nameField).performTextReplacement("Summer mix")

        toMulti()
        waitText("Road Trip")
        waitText(label("deezer") + " · " + s(R.string.nway_way_keep))
        assertTrue("the name", exists("Summer mix"))
        assertFalse("nothing is missing", exists(s(R.string.nway_need_start)) || exists(s(R.string.nway_need_receiver)))
        // One more, which a classic sync has no place for, and the name changed here.
        tapTag(NWAY_ADD_TAG)
        nwayPick("ytm", "Metal Mix")
        waitFor("the third") { tagged(nwayRowTag(2)) }
        scrollTo(compose.onNode(hasText("Summer mix") and hasSetTextAction())).performTextReplacement("Winter mix")

        toClassic()
        waitText("Road Trip"); waitText("Workout")
        assertTrue("the name as changed there", exists("Winter mix"))
        assertFalse(exists("Metal Mix"))
        // Made anew by Android, both kinds are as they were.
        remade()
        waitText(s(R.string.editor_title_new))
        toMulti()
        waitFor("the third, kept") { tagged(nwayRowTag(2)) && exists("Metal Mix") }

        // The other choice under it, there and back through classic.
        tapTag(NWAY_KEEP_EQUAL_TAG)
        waitText(s(R.string.nway_update_each_other))
        toClassic()
        waitText("Road Trip"); waitText("Workout")
        toMulti()
        waitText(s(R.string.nway_update_each_other))
        tapTag(NWAY_COPY_ONE_TAG)
        waitText(s(R.string.nway_starts_here))

        // Saved as a classic sync: the two and the name, and no multi sync.
        toClassic()
        click(s(R.string.save))
        waitFor("the sync made") { store.data.jobs.size == 1 }
        val j = store.data.jobs.single()
        assertEquals(listOf("Winter mix", "spotify", FakeWorld.SPOTIFY_ROAD, "deezer", FakeWorld.DEEZER_WORKOUT), listOf(j.name, j.source.provider, j.source.playlistId, j.target.provider, j.target.playlistId))
        assertTrue(Nway.groups(app.env).isEmpty())
    }

    @Test
    fun aPlaylistChosenInMultiComesToClassicAndLeavingAsks() {
        open()
        toMulti()
        tapTag(NWAY_START_TAG)
        nwayPick("spotify", "Road Trip")
        waitText(s(R.string.nway_need_receiver))
        toClassic()
        waitText("Road Trip")
        back()
        waitText(s(R.string.discard_changes_title))
        clickInDialog(s(R.string.discard_changes_keep))
        waitText(s(R.string.editor_title_new))
    }

    @Test
    fun aNewPageWithNothingEnteredClosesAtOnceFromEitherKind() {
        open()
        toMulti()
        toClassic()
        toMulti()
        back()
        waitText(s(R.string.empty_syncs_title))
        assertFalse(exists(s(R.string.discard_changes_title)))
    }

    /** The three states, light and dark, then on 360 dp with text at 200%: the first playlist is on the screen under the two switches. Pictures "new-sync-*". */
    @Test
    fun theTwoSwitchesLeaveRoomForTheFirstPlaylist() {
        fun shot(name: String) { compose.waitForIdle(); Thread.sleep(500); snapshot("new-sync-$name") }
        for ((lang, mode) in listOf("en" to "LIGHT", "en" to "DARK", "it" to "LIGHT")) {
            instr.runOnMainSync { store.updateSettings { it.copy(themeMode = mode) } }
            setLocale(lang)
            open()
            chooseBoth()
            val look = "$lang-${mode.lowercase()}"
            shot("$look-1-classic")
            toMulti(); shot("$look-2-copy-from-one")
            tapTag(NWAY_KEEP_EQUAL_TAG); waitText(s(R.string.nway_update_each_other)); shot("$look-3-keep-equal")
        }
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
        shell("settings put system font_scale 2.0")
        val problems = ArrayList<String>()
        fun read(lang: String, vararg labels: Int) = labels.forEach { id ->
            val label = s(id)
            val shown = compose.onAllNodes(hasText(label), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { n ->
                ArrayList<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.firstOrNull()
            }
            if (shown.isEmpty()) problems += "$lang: \"$label\" is not there"
            if (shown.any { it.multiParagraph.didExceedMaxLines }) problems += "$lang: \"$label\" is cut"
            if (label.none { it == ' ' || it == '-' || it.code > 0x2E80 } && shown.any { it.lineCount > 1 }) problems += "$lang: \"$label\" is one word on two lines"
        }
        for (lang in listOf("en", "de", "es", "fr", "it", "ja", "ko", "pl", "pt-BR", "ru", "tr", "zh")) {
            setLocale(lang)
            open()
            shot("360-200-$lang-1-classic")
            toMulti()
            shot("360-200-$lang-2-copy-from-one")
            read(lang, R.string.new_sync_classic, R.string.new_sync_multi, R.string.nway_copy_one, R.string.nway_keep_equal, R.string.nway_editor_new)
            val start = compose.onNode(hasTestTag(NWAY_START_TAG)).fetchSemanticsNode().boundsInRoot
            val bar = compose.onAllNodes(hasText(s(R.string.cancel)) and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot
            // What the page covers of it is not counted: a finger's height of it at least is there to tap.
            if (start.height < 48 * px / 360f || start.top >= bar.top) problems += "$lang: where it starts is not on the screen: $start, the bar $bar"
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
