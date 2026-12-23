package com.xlollx.songport.flows

import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.HEADER_SYNC_ALL_TAG
import com.xlollx.songport.ui.ThemeStyle
import com.xlollx.songport.ui.TwoChoices
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** On a 360 dp phone, in each of the app's languages, the labels that were cut off read whole, on one line. */
@RunWith(AndroidJUnit4::class)
class LabelsFitFlowTest : FlowTest() {
    private val languages = listOf("en", "it", "de", "es", "fr", "pt-BR", "pl", "tr", "ru", "ja", "ko", "zh")

    private fun narrow() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
    }

    @After fun densityBack() { shell("wm density reset") }

    /** What is wrong with the texts on screen reading one of [labels] (all of them when none is there). */
    private fun cut(where: String, vararg labels: String): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text in labels } == true }
        if (nodes.isEmpty()) return listOf("$where: none of ${labels.toList()} on screen")
        return nodes.mapNotNull { n ->
            val results = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val r = results.first()
            val text = r.layoutInput.text.text
            val wide = r.getLineRight(0) - r.getLineLeft(0) > r.size.width + 1
            if (r.lineCount > 1 || r.isLineEllipsized(0) || wide) "$where: \"$text\" on ${r.lineCount} lines, ellipsized ${r.isLineEllipsized(r.lineCount - 1)}, wider than its place $wide" else null
        }
    }

    @Test
    fun aLargeCardsButtonsReadWholeInEveryLanguage() {
        Nway.create(app.env, "Trip mix", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
            PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        store.update { d -> d.copy(jobs = d.jobs + SyncJob("plain", "Chill", PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening"), PlaylistRef("deezer", "d1", "Chill"))) }
        store.flush()
        narrow()
        val problems = ArrayList<String>()
        for (tag in languages) {
            setLocale(tag)
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitListed("Chill")
            waitText(s(R.string.run_now))
            problems += cut("$tag, a sync", s(R.string.run_now))
            snapshot("buttons-360-$tag")
            waitListed("Trip mix")
            waitFor("$tag: the group's button") { exists(s(R.string.shared_sync_now)) || exists(s(R.string.shortcut_sync_all_short)) }
            problems += cut("$tag, a group", s(R.string.shared_sync_now), s(R.string.shortcut_sync_all_short))
            snapshot("buttons-360-group-$tag")
        }
        assertTrue("Cut-off labels at 360 dp:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun theEditorsFilterChoicesReadWholeInEveryLanguage() {
        narrow()
        val problems = ArrayList<String>()
        for (tag in languages) {
            setLocale(tag)
            launch(tabIntent(MainActivity.TAB_SYNCS))
            newSync()
            waitText(s(R.string.editor_source))
            waitText(s(R.string.filter_follow))
            for (id in listOf(R.string.filter_follow, R.string.filter_always, R.string.filter_never)) problems += cut("$tag, the editor", s(id))
            scrollTo(compose.onNode(androidx.compose.ui.test.hasTestTag("editor_filter_blocklist_off")))
            snapshot("filters-360-$tag")
        }
        assertTrue("Cut-off labels at 360 dp:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /** The Syncs tab with its three buttons beside its name: the name whole, there and in the bottom bar, in every style. */
    @Test
    fun theSyncsTabsNameReadsWholeInEveryLanguage() {
        store.update { d ->
            d.copy(jobs = d.jobs + listOf("Chill", "Gym").map { SyncJob(it, it, PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening"), PlaylistRef("deezer", "d-$it", it)) })
        }
        store.flush()
        narrow()
        val problems = ArrayList<String>()
        for (tag in languages) for (style in if (tag in listOf("tr", "ru")) ThemeStyle.all.map { it.key } else listOf(ThemeStyle.default.key)) {
            store.updateSettings { it.copy(themeStyle = style) }
            setLocale(tag)
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitListed("Chill")
            waitNode("the header's Sync all", hasTestTag(HEADER_SYNC_ALL_TAG))
            problems += cut("$tag, $style", s(R.string.tab_syncs))
            snapshot("title-360-$tag-$style")
        }
        assertTrue("Cut-off names at 360 dp:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /**
     * The app's choices of one in two, in the narrowest place they have: no label cut, no word broken, both halves as
     * tall. The language and the width are given to the content alone: changed for the app, the system makes the
     * activity anew when it likes, and once did after the content was set, which left the app's own on screen.
     */
    @Test
    fun theChoicesOfTwoReadWholeInEveryLanguage() {
        val pairs = listOf(
            R.string.sched_saved_tab to R.string.sched_by_hand_tab, R.string.alerts_daily to R.string.alerts_weekly,
            R.string.listened_mode_finished to R.string.listened_mode_started, R.string.collection_all to R.string.collection_pick,
            R.string.tools_make_before to R.string.tools_make_after, R.string.artists_mode_top to R.string.artists_choose,
            R.string.nway_one_target to R.string.nway_several_targets, R.string.to_fix_by_sync to R.string.to_fix_by_service,
        )
        val a = launch(tabIntent(MainActivity.TAB_SYNCS))
        val texts = languages.associateWith { tag ->
            val c = a.createConfigurationContext(Configuration(a.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })
            pairs.map { (one, two) -> c.getString(one) to c.getString(two) }
        }
        val shown = mutableStateOf(languages.first())
        a.runOnUiThread {
            a.setContent {
                val narrow = Density(LocalWindowInfo.current.containerSize.width / 360f, 1f)
                CompositionLocalProvider(LocalDensity provides narrow) { AppTheme {
                    Box(Modifier.fillMaxSize().padding(top = 60.dp, start = 30.dp)) { Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        texts.getValue(shown.value).forEachIndexed { i, (one, two) ->
                            TwoChoices(
                                one, two, secondChosen = i % 2 == 1, onChoose = {},
                                firstModifier = Modifier.testTag("one$i"), secondModifier = Modifier.testTag("two$i"),
                            )
                        }
                    } }
                } }
            }
        }
        val problems = ArrayList<String>()
        for (tag in languages) {
            a.runOnUiThread { shown.value = tag }
            waitText(texts.getValue(tag).first().first)
            compose.waitForIdle()
            texts.getValue(tag).forEachIndexed { i, (one, two) ->
                for (label in listOf(one, two)) problems += broken(tag, label)
                val (h1, h2) = listOf("one$i", "two$i").map { compose.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().size.height }
                if (h1 != h2) problems += "$tag: the halves of \"$one\" are $h1 and $h2 px tall"
            }
            snapshot("choices-360-$tag")
        }
        assertTrue("Choices that do not fit at 360 dp:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /** What is wrong with [label] where two lines are allowed: cut, or a word broken over them. */
    private fun broken(tag: String, label: String): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true }
        if (nodes.isEmpty()) return listOf("$tag: \"$label\" not on screen")
        return nodes.mapNotNull { n ->
            val results = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val r = results.first()
            val split = r.lineCount > 1 && ' ' in label && label[r.getLineEnd(0) - 1] != ' ' && label.getOrNull(r.getLineEnd(0)) != ' '
            val cut = r.isLineEllipsized(r.lineCount - 1) || (0 until r.lineCount).any { r.getLineRight(it) - r.getLineLeft(it) > r.size.width + 1 }
            if (cut || split) "$tag: \"$label\" on ${r.lineCount} lines, cut $cut, a word broken $split" else null
        }
    }
}
