package com.xlollx.songport.flows

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.RulesProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One service alone: under its ideas, the playlists that make themselves. The weekly one without what the user has:
 * chosen, looked at, saved, and sent to a service with a sync that follows the changes. Pictures, light and dark.
 */
@RunWith(AndroidJUnit4::class)
class RecipesFlowTest : FlowTest() {
    /** Read and changed off the main thread: under the Compose rule's own clock a change can be missed. */
    override val drawnAsInTheApp = true
    override val connectedAtStart = listOf("ytm")

    private fun weekly(theme: String) {
        FakeWorld.playlists["ytm"] = mutableListOf(
            FakeWorld.FakePlaylist("PLfakeDiscoverMix2026x", "Discover Mix", FakeWorld.songs("ytm", 0 until 6), owned = false),
            FakeWorld.FakePlaylist("PLfakeGym2026xyz", "Gym", FakeWorld.songs("ytm", 3 until 8)),
        )
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.ideas_title, "YouTube Music"))
        waitText(s(R.string.recipe_weekly_title, "Discover Mix"))
        scrollTo(compose.onNodeWithTag("idea_recipe_weekly_new"))
        compose.waitForIdle()
        snapshot("recipes-4-ideas-${theme.lowercase()}")
        tap(compose.onNodeWithTag("idea_recipe_weekly_new"), "the weekly recipe")
        waitText(s(R.string.recipe_ask_minus), ms = 30_000)
        waitText("Gym", ms = 30_000)
        click("Gym")
        waitText(s(R.string.recipe_chosen, 1), substring = true)
        snapshot("recipes-5-weekly-${theme.lowercase()}")
        tap(compose.onNodeWithTag("recipe_show"), "see what comes out")
        waitText(s(R.string.time_machine_songs, 3), ms = 30_000)
        scrollTo(compose.onNodeWithTag("rules_songs"))
        compose.waitForIdle()
        snapshot("recipes-6-weekly-result-${theme.lowercase()}")
    }

    @Test
    fun theWeeklyPlaylistWithoutWhatTheUserHas() {
        weekly("LIGHT")
        remade()
        // The rules are still there, with what they give.
        waitText(s(R.string.time_machine_songs, 3), ms = 30_000)
        click(s(R.string.save))
        waitFor("the rules saved") { RulesProvider.lists(AndroidEnv.of(app)).size == 1 }
        val l = RulesProvider.lists(AndroidEnv.of(app)).single()
        assertEquals(listOf("Discover Mix") to listOf("Gym"), l.from.map { it.name } to l.minus.map { it.name })
        assertTrue(com.xlollx.songport.sync.RuleRecipes.renews(l))
    }

    @Test fun theWeeklyPlaylistInTheDark() = weekly("DARK")

    /** A long list of playlists has its search, accents aside; what is ticked stays ticked while others are looked for. */
    @Test
    fun aPlaylistIsFoundAmongMany() {
        FakeWorld.playlists["ytm"] = (1..30).map { FakeWorld.FakePlaylist("PLfakeMany$it", "Mix $it", FakeWorld.songs("ytm", 0 until 2)) }.toMutableList()
            .apply { add(FakeWorld.FakePlaylist("PLfakeCafe", "Caf\u00e9 del sole", FakeWorld.songs("ytm", 2 until 5))) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.ideas_title, "YouTube Music"))
        tap(compose.onNodeWithTag("idea_recipe_together"), "several in one")
        waitText("Mix 1", ms = 30_000)
        click("Mix 1")
        compose.onNodeWithTag("lists_find").performTextReplacement("cafe")
        waitGone("Mix 2")
        click("Caf\u00e9 del sole")
        waitText(s(R.string.recipe_chosen, 2), substring = true)
        remade()
        waitText(s(R.string.recipe_chosen, 2), ms = 30_000, substring = true)
        tap(compose.onNodeWithTag("recipe_show"), "see what comes out")
        waitText(s(R.string.time_machine_songs, 5), ms = 30_000)
    }
}
