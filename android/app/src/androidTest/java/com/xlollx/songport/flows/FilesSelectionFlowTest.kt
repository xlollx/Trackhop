package com.xlollx.songport.flows

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * File playlists ticked for "Export to a folder": while the system's folder picker is open Android can close
 * the app behind it, and the files ticked must still be there when the folder comes back.
 */
@RunWith(AndroidJUnit4::class)
class FilesSelectionFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    override fun baseSettings() = super.baseSettings().let { it.copy(connectors = listOf(LocalFilesProvider.id) + it.connectors) }

    @Before fun files() {
        for (name in listOf("Garden", "Night drive", "Road trip"))
            LocalFilesProvider.importTracks(app.env, name, listOf(Track(id = "", title = "Brazil", artists = listOf("Declan McKenna"), album = "Album", durationMs = 200_000)))
    }

    @Test
    fun theFilesTickedAreKeptWhenTheActivityIsMadeAnew() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.files_manage))
        click(s(R.string.files_manage))
        waitText("Night drive")
        compose.onAllNodes(hasText("Night drive")).onFirst().performTouchInput { longClick() }
        waitText(plural(R.plurals.files_selected, 1, 1))
        click("Garden")
        waitText(plural(R.plurals.files_selected, 2, 2))
        remade()
        waitText(plural(R.plurals.files_selected, 2, 2))
        waitText("Night drive")
    }
}
