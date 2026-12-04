package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.JamendoProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Jamendo's key page (client ID and client secret of the user's own Jamendo app): what was typed and
 * not saved yet survives the activity being made anew, and both halves are stored when saved.
 */
@RunWith(AndroidJUnit4::class)
class JamendoKeyFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify")

    @Test
    fun theKeyTypedSurvivesTheActivityBeingMadeAnewAndBothHalvesAreSaved() {
        // The real Jamendo connector beside the fakes (the app's own list has it in Connectors.kt).
        Providers.install(
            listOf(FakeWorld.spotify).map { p -> Providers.Factory(p.serviceId) { _ -> p } } +
                Providers.Factory(JamendoProvider.SERVICE) { JamendoProvider(it) },
            singletons = listOf(LocalFilesProvider),
        )
        // App state is written from the main thread.
        instr.runOnMainSync { store.updateSettings { it.copy(connectors = listOf("spotify", "jamendo")) } }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.setup_now))
        // By its action, not a touch: low on the page the floating button can be over it.
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText(s(R.string.setup_now))).onFirst()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        waitText(s(R.string.setup_title, "Jamendo"))
        waitText(s(R.string.setup_field_secret))

        fun field(i: Int) = compose.onAllNodes(hasSetTextAction())[i]
        field(0).performScrollTo().performTextInput("client-id-123")
        field(1).performScrollTo().performTextInput("client-secret-456")
        compose.waitForIdle()

        remade()
        waitText(s(R.string.setup_title, "Jamendo"))
        waitText("client-id-123")
        // The secret is kept in memory across the remake, never in the saved state.
        assertEquals("nothing is stored before Save", null, store.data.settings.clientSecrets["jamendo"])

        compose.onAllNodes(hasClickAction() and hasText(s(R.string.setup_save))).onFirst().performScrollTo()
        click(s(R.string.setup_save))
        waitFor("both halves of the key stored") {
            store.data.settings.clientIds["jamendo"] == "client-id-123" && store.data.settings.clientSecrets["jamendo"] == "client-secret-456"
        }
        assertTrue(JamendoProvider().isConfigured(com.xlollx.songport.platform.AndroidEnv.of(app)))
    }
}
