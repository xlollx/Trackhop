package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.experimentalNoteRes
import com.xlollx.songport.providers.hintRes
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.providers.noteRes
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Yandex Music (2.5, GitHub and F-Droid builds): found in the chooser, and what is said before the
 * token is asked for is true of it (no server of the user's, no limited permission). A store build
 * finds nothing under its name. Nothing is signed in: no real account, no request.
 */
@RunWith(AndroidJUnit4::class)
class YandexFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart = emptyList<String>()

    @Test fun whatItSaysBeforeTheToken() = walk("en")
    @Test fun whatItSaysBeforeTheTokenInRussian() = walk("ru")

    private fun walk(language: String) {
        setLocale(language)
        installConnectors()
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.connectors_empty_title))
        click(s(R.string.connector_add))
        waitChooser()
        val search = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        search.performTextInput("yandex")
        if (BuildConfig.STORE_BUILD) {
            waitText(s(R.string.chooser_no_results, "yandex"))
            search.performTextReplacement("яндекс")
            waitText(s(R.string.chooser_no_results, "яндекс"))
            return
        }
        val p = Providers.services().single { it.serviceId == "yandex_music" } as CredentialsProvider
        waitText("Yandex Music")
        snapshot("yandex-$language-1-chooser")
        openServiceRow("Yandex Music")
        waitText(s(R.string.connect_title, p.displayName))
        waitText(s(p.noteRes))
        waitText(s(p.experimentalNoteRes))
        for (t in listOf(R.string.connect_where_server, R.string.connect_token)) assertFalse(exists(s(t)))
        snapshot("yandex-$language-2-before")
        click(s(R.string.connect_continue))
        waitText(s(p.loginForm.hintRes))
        assertFalse(exists(s(R.string.login_trust_server)))
        snapshot("yandex-$language-3-token")
    }
}
