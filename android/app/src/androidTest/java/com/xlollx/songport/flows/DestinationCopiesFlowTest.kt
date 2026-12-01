package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.DestinationCopies
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tools › Backup, "Copies before big syncs": a copy of Spotify made as a big sync would make it,
 * listed, its restore opened, and the restore still open, its comparison done, when Android makes
 * the activity anew.
 */
@RunWith(AndroidJUnit4::class)
class DestinationCopiesFlowTest : FlowTest() {
    private val env get() = AndroidEnv.of(app)

    @After fun dropCopies() { DestinationCopies.dir(env).deleteRecursively() }

    @Test
    fun theRestoreOfACopyStaysOpenWhenTheActivityIsMadeAnew() {
        DestinationCopies.dir(env).deleteRecursively()
        val copy = runBlocking { DestinationCopies.take(env, Providers.byId("spotify")!!, "UI test") }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.backup_title))
        click(s(R.string.backup_title))
        waitText(s(R.string.dest_copies_section))
        click("${copy.service} · ", substring = true)
        waitText(s(R.string.dest_restore_title, copy.service))
        // Nothing changed on Spotify since the copy: nothing to put back.
        waitText(s(R.string.dest_restore_nothing), ms = 30_000)
        remade()
        waitText(s(R.string.dest_restore_title, copy.service))
        waitText(s(R.string.dest_restore_nothing), ms = 30_000)
    }
}
