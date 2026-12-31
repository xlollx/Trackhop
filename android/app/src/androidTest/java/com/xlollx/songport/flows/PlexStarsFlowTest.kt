package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LibraryStars
import com.xlollx.songport.ui.STARS_REPLACE_TAG
import com.xlollx.songport.ui.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Stars to Plex (#80): where the copying is turned on, what five stars mean there is said, and the stars given there change only when the user says so. */
@RunWith(AndroidJUnit4::class)
class PlexStarsFlowTest : FlowTest() {
    override fun baseSettings() = super.baseSettings().let { it.copy(connectors = listOf(LocalFilesProvider.id, PlexProvider.SERVICE) + it.connectors) }

    @Before fun server() {
        Providers.install(
            listOf(FakeWorld.spotify, FakeWorld.deezer).map { p -> Providers.Factory(p.serviceId) { slot -> if (slot.isEmpty()) p else p.copyFor(slot) } } +
                Providers.Factory(PlexProvider.SERVICE) { PlexProvider(it) },
            singletons = listOf(LocalFilesProvider),
        )
        app.env.tokens.set(PlexProvider.SERVICE, Tokens("a-token", userName = "plex.example.org", extra = mapOf("url" to "https://plex.example.org", "machine" to "m")))
        com.xlollx.songport.ui.Connections.invalidate()
        LocalFilesProvider.importTracks(app.env, "Library", listOf(Track(id = "", title = "Brazil", artists = listOf("Band"), album = "Album", durationMs = 200_000, rating = 4)))
    }

    @After fun signedOut() { app.env.tokens.clear(PlexProvider.SERVICE) }

    private fun stars() = compose.onNode(hasTestTag(STARS_REPLACE_TAG))
    private val replaced get() = store.data.settings.starsReplace

    private fun openEditor(look: ThemeMode = ThemeMode.LIGHT) {
        val file = LocalFilesProvider.dir(app.env).listFiles().orEmpty().first { it.extension == "csv" }.nameWithoutExtension
        store.update { it.copy(jobs = listOf(SyncJob("stars", "My library", PlaylistRef(LocalFilesProvider.id, file, "Library"), PlaylistRef(PlexProvider.SERVICE, "9", "Mine")), SyncJob("more", "Old records", PlaylistRef(LocalFilesProvider.id, file, "Library"), PlaylistRef(PlexProvider.SERVICE, "8", "Older"), copyRatings = true)), settings = it.settings.copy(themeMode = look.name)) }
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("My library")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
    }

    @Test
    fun theEditorSaysItAndKeepsTheChoiceUntilItIsSaved() {
        openEditor()
        click(s(R.string.editor_copy_ratings))
        waitText(s(R.string.stars_loved_note, "Plex"))
        scrollTo(stars()).assertIsOff()
        tap(stars(), "Replace the stars I gave")
        remade()
        waitText(plural(R.plurals.stars_replace_others, 1, 1, "Plex", "Old records"))
        scrollTo(stars()).assertIsOn()
        assertEquals("changed before Save", emptySet<String>(), replaced)
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.save))).onFirst(), "Save")
        waitFor("the stars copied") { store.job("stars")!!.copyRatings }
        assertEquals(setOf(PlexProvider.SERVICE), replaced)
    }

    @Test
    fun theWholeLibraryKeepsTheStarsGivenOnPlexUnlessToldOtherwise() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.files_manage))
        click(s(R.string.files_manage))
        waitText(s(R.string.files_title))
        click(s(R.string.library_stars_title))
        waitText(s(R.string.stars_loved_note, "Plex"))
        scrollTo(stars()).assertIsOff()
        snapshot("plex-stars-library")
        click(s(R.string.library_stars_go))
        waitFor("the stars-only sync saved") { store.job(LibraryStars.jobId(PlexProvider.SERVICE)) != null }
        assertTrue(store.job(LibraryStars.jobId(PlexProvider.SERVICE))!!.starsOnly)
        assertEquals(emptySet<String>(), replaced)
    }

    private fun shots(look: ThemeMode) {
        openEditor(look)
        click(s(R.string.editor_copy_ratings))
        waitText(s(R.string.stars_loved_note, "Plex"))
        tap(scrollTo(stars()), "Replace the stars I gave")
        scrollTo(compose.onNode(hasTestTag("stars_replace_others")))
        Thread.sleep(500)
        snapshot("plex-stars-editor-${look.name.lowercase()}")
    }

    @Test fun light() = shots(ThemeMode.LIGHT)
    @Test fun dark() = shots(ThemeMode.DARK)
}
