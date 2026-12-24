package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SetupGuide
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.ui.KeySteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A service not connected yet, chosen inside the sync editor: straight to its key page or its sign-in, and back in the
 * editor with the service in its field; left without a key or a sign-in, back in the editor as it was. TIDAL and
 * Spotify here are fakes that need a key of one's own, with the real services' key pages; Deezer is signed in.
 */
@RunWith(AndroidJUnit4::class)
class EditorKeyFlowTest : EditorConnectFlowTest() {
    override val connectedAtStart = listOf("deezer")

    /** A fake service that asks for a key: without one there is no sign-in to open. */
    private class WithKey(private val fake: FakeProvider, private val guide: SetupGuide?) : MusicProvider by fake {
        override val setupGuide: SetupGuide? get() = guide
        override fun isConfigured(ctx: Env) = usesOwnCredentials(ctx)
        override fun usesOwnCredentials(ctx: Env) = key(serviceId) != null
    }

    private companion object {
        fun key(service: String): String? =
            Store.get(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).data.settings.clientIds[service]
    }

    @Before
    fun servicesThatNeedAKey() {
        val tidal = WithKey(FakeProvider("tidal", "TIDAL", 0xFF000000, "provider_note_tidal"), TidalProvider().setupGuide)
        val spotify = WithKey(FakeWorld.spotify, SpotifyProvider().setupGuide)
        val whole = listOf<MusicProvider>(spotify, tidal).map { p -> Providers.Factory(p.serviceId) { _ -> p } }
        val withAccounts = listOf(FakeWorld.deezer, FakeWorld.jellyfin).map { p -> Providers.Factory(p.serviceId) { slot -> if (slot.isEmpty()) p else p.copyFor(slot) } }
        Providers.install(whole + withAccounts, singletons = listOf(LocalFilesProvider))
    }

    private fun stepOf(n: Int) = s(R.string.key_step_of, n, KeySteps.COUNT)

    /** A new sync called "Evening mix", its target's "Which service?" open. */
    private fun editorAtTheChooser() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        typeName("Evening mix")
        chooserForTheTarget()
    }

    private fun chooserForTheTarget() {
        openTargetPicker()
        clickTile(s(R.string.connect))
        waitChooser()
    }

    private fun pickStreaming(name: String) = pickService(s(R.string.services_group_streaming), name)

    private fun waitEditorAsLeft() {
        waitText(s(R.string.editor_title_new))
        waitText("Evening mix")
    }

    private fun waitTarget(label: String) = waitFor("$label selected among the targets") {
        compose.onAllNodes(hasClickAction() and hasText(label) and isSelected()).fetchSemanticsNodes().isNotEmpty()
    }

    private fun noName() = assertFalse("no name asked for a first account", exists(s(R.string.connector_name_label)))

    private fun typeKey(text: String) {
        val field = compose.onAllNodes(hasSetTextAction() and hasText(s(R.string.setup_field_client_id))).onFirst()
        field.performScrollTo()
        field.performTextReplacement(text)
        compose.waitForIdle()
    }

    @Test
    fun aServiceThatNeedsAKeyOpensItsKeyPageAndIsTheTargetOnceSignedIn() {
        editorAtTheChooser()
        pickStreaming("TIDAL")
        waitText(stepOf(1))
        noName()
        // Android takes the app away while the person is on the service's site: the page is still there, and the editor behind it.
        remade()
        waitText(stepOf(1))
        for (n in 2..KeySteps.COUNT) { click(s(R.string.key_next)); waitText(stepOf(n)) }
        typeKey("abc123")
        click(s(R.string.setup_save_connect))
        waitFor("TIDAL signed in") { "tidal" in FakeWorld.connected }
        assertEquals("abc123", key("tidal"))

        waitEditorAsLeft()
        waitTarget("TIDAL")
        assertEquals(listOf("deezer", "tidal"), store.data.settings.connectors)
        assertFalse("no offer of a first sync over the one being made", exists(s(R.string.first_sync_ready_title)))
    }

    @Test
    fun backFromTheKeyPageIsTheEditorAndTheSameAccountIsGoneOnWithNextTime() {
        editorAtTheChooser()
        pickStreaming("TIDAL")
        waitText(stepOf(1))
        Espresso.pressBack()
        waitEditorAsLeft()

        // Again: the account added a moment ago, not a second one. Closed at the second step.
        chooserForTheTarget()
        pickStreaming("TIDAL")
        waitText(stepOf(1))
        click(s(R.string.key_next))
        waitText(stepOf(2))
        clickDesc(s(R.string.ai_done_close))
        waitEditorAsLeft()

        // And once more: at the step where it was.
        chooserForTheTarget()
        pickStreaming("TIDAL")
        waitText(stepOf(2))
        noName()
        assertEquals(listOf("deezer", "tidal"), store.data.settings.connectors)
    }

    @Test
    fun aSignInGivenUpIsBackToTheEditor() {
        editorAtTheChooser()
        pickService(s(R.string.services_group_servers), "Jellyfin")
        waitText(s(R.string.connect_title, "Jellyfin"))
        noName()
        // Still there when the activity is made anew, as the editor behind it.
        remade()
        waitText(s(R.string.connect_title, "Jellyfin"))
        clickInDialog(s(R.string.cancel))
        waitEditorAsLeft()
        chooserForTheTarget()
        pickService(s(R.string.services_group_servers), "Jellyfin")
        waitText(s(R.string.connect_title, "Jellyfin"))
        clickInDialog(s(R.string.connect_continue_browser))
        waitEditorAsLeft()
        waitTarget("Jellyfin")
        assertEquals(listOf("deezer", "jellyfin"), store.data.settings.connectors)
    }

    @Test
    fun aSecondAccountIsNamedThenSignedInAndIsTheTarget() {
        editorAtTheChooser()
        clickInDialog(s(R.string.services_group_streaming))
        waitText(s(R.string.connected))
        val add = hasClickAction() and hasContentDescription(s(R.string.account_add)) and hasAnyAncestor(isDialog())
        waitFor("add another account") { compose.onAllNodes(add).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onAllNodes(add).onFirst(), "add another account")
        waitText(s(R.string.connector_name_label))
        clickInDialog(s(R.string.ok))
        waitText(s(R.string.connect_title, "Deezer"))
        clickInDialog(s(R.string.connect_continue_browser))
        waitFor("the second account signed in") { "deezer@2" in FakeWorld.connected }
        waitEditorAsLeft()
        waitTarget("Deezer 2")
    }

    @Test
    fun withoutPremiumAnotherServiceIsForTheSameSync() {
        editorAtTheChooser()
        pickStreaming("Spotify")
        waitText(s(R.string.key_premium_title))
        click(s(R.string.no))
        waitText(s(R.string.key_no_title))
        click(s(R.string.key_no_other))
        // The services, for the sync being made: not the first sheet, which begins another.
        waitChooser()
        assertFalse(exists(s(R.string.first_sync_title)))
        pickService(s(R.string.services_group_servers), "Jellyfin")
        waitText(s(R.string.connect_title, "Jellyfin"))
        click(s(R.string.connect_continue_browser))
        waitEditorAsLeft()
        waitTarget("Jellyfin")
    }

    /** The screens of this way, in English and Italian (ui-out/failures/preview-editor-connect-*). */
    @Test
    fun picturesOfTheWay() {
        for (lang in listOf("en", "it")) {
            FakeWorld.connected -= listOf("tidal", "jellyfin").toSet()
            instr.runOnMainSync { store.updateSettings { it.copy(connectors = listOf("deezer"), clientIds = emptyMap()) } }
            setLocale(lang)
            editorAtTheChooser()
            clickInDialog(s(R.string.services_group_streaming))
            waitListed("TIDAL")
            Thread.sleep(1_000); snapshot("editor-connect-$lang-1-chooser")
            openServiceRow("TIDAL")
            waitText(stepOf(1))
            Thread.sleep(1_000); snapshot("editor-connect-$lang-2-key-page")
            for (n in 2..KeySteps.COUNT) { click(s(R.string.key_next)); waitText(stepOf(n)) }
            typeKey("abc123")
            click(s(R.string.setup_save_connect))
            waitEditorAsLeft()
            waitTarget("TIDAL")
            Thread.sleep(1_000); snapshot("editor-connect-$lang-3-back-in-the-editor")
            assertTrue(resumed() is MainActivity)
        }
    }
}
