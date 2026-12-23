package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
            if (r.lineCount > 1 || r.isLineEllipsized(0)) "$where: \"$text\" on ${r.lineCount} lines, ellipsized ${r.isLineEllipsized(r.lineCount - 1)}" else null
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
}
