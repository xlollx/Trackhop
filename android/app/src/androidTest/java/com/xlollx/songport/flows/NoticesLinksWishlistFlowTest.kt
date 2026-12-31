package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.notify.SiteNotices
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Ed25519
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
import com.xlollx.songport.sync.WishlistLink
import com.xlollx.songport.ui.BAR_BELL_TAG
import com.xlollx.songport.ui.WISHLIST_SHARE_TAG
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Base64

/**
 * The notices from us (bell, the service's card, the switch), "Open music links on…" and the wantlist as a link.
 * Pictures: ui-out/failures/preview-nlw-*.png.
 */
@RunWith(AndroidJUnit4::class)
class NoticesLinksWishlistFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart = listOf("spotify", "deezer")
    private val kept get() = File(app.filesDir, "site-notices")

    @Before fun stubOutgoing() {
        Intents.init()
        intending(hasAction(Intent.ACTION_VIEW)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, null))
    }

    @After fun clean() { Intents.release(); SiteNotices.testing = null; kept.deleteRecursively(); store.updateSettings { it.copy(siteNotices = null, openOn = "") } }

    /** A notice about Deezer as if it had been read today: the network is closed here. */
    private fun notice() {
        val seed = ByteArray(32) { (it * 7 + 3).toByte() }
        val day = java.time.LocalDate.now().plusDays(3)
        val file = """{"format":1,"generated":"${java.time.Instant.now()}","notices":[{"id":"one","services":["deezer"],"from":"1.0.0","to":"99.0.0","until":"$day","in":["app","store","server"],
            "text":{"en":"Deezer changed something: some songs are not found. A fix is on its way."},"link":"https://trackhop.org/whats-new"}]}"""
        kept.deleteRecursively(); kept.mkdirs()
        File(kept, SiteNotices.FILE).writeText(file)
        File(kept, SiteNotices.FILE + ".sig").writeText(Base64.getEncoder().encodeToString(Ed25519.sign(seed, (SiteNotices.SIGNED_AS + file).toByteArray())))
        File(kept, SiteNotices.FILE + ".next").writeText((System.currentTimeMillis() + 3_600_000).toString())
        SiteNotices.testing = SiteNotices.Source("https://trackhop.invalid", listOf(Ed25519.publicKey(seed)))
        store.updateSettings { it.copy(siteNotices = true) }
    }

    private fun theme(name: String) = store.updateSettings { it.copy(themeMode = name) }

    @Test fun aNoticeIsInTheBellAndOnTheCardAndGoesWithTheSwitch() {
        notice()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitFor("the notice in the bell") { NotifyHistory.of(app.filesDir).entries.value.any { it.kind == SiteNotices.KIND } }
        compose.onNode(hasTestTag(BAR_BELL_TAG)).performSemanticsAction(SemanticsActions.OnClick)
        waitText(s(R.string.site_notice_title))
        snapshot("nlw-1-bell-light")
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText("Deezer changed something", substring = true)
        assertEquals("on Deezer's card only", 1, compose.onAllNodes(hasText("Deezer changed something", substring = true)).fetchSemanticsNodes().size)
        snapshot("nlw-2-card-light")
        theme("DARK"); compose.waitForIdle(); snapshot("nlw-2-card-dark"); theme("LIGHT")
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        val row = compose.onNode(isToggleable() and hasText(s(R.string.settings_site_notices)))
        tap(scrollTo(row), "notices off")
        waitFor("off") { store.data.settings.siteNotices == false }
        snapshot("nlw-3-switch-light")
        waitFor("out of the bell") { NotifyHistory.of(app.filesDir).entries.value.none { it.kind == SiteNotices.KIND } }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText("Deezer")
        waitGone("Deezer changed something", substring = true)
    }

    @Test fun aLinkOpensOnTheServicePickedOnce() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        tap(scrollTo(compose.onNode(hasTestTag("open_on"))), "the row")
        waitText(s(R.string.open_on_none_choice))
        snapshot("nlw-4-choice-light")
        waitListed("Deezer")
        clickInDialog("Deezer")
        waitFor("kept") { store.data.settings.openOn == "deezer" }
        waitText(s(R.string.open_on_summary, "Deezer"))
        snapshot("nlw-5-settings-light")

        // The song's link of another service: the same song on the one picked, found with the person's own account.
        launch(shareIntent("https://open.spotify.com/track/${FakeWorld.trackId("spotify", 0)}?si=q"))
        waitText(s(R.string.open_on_opened, "Deezer"), ms = 30_000)
        intended(allOf(hasAction(Intent.ACTION_VIEW), hasData("https://www.deezer.com/track/${FakeWorld.trackId("deezer", 0)}")))
        snapshot("nlw-6-opened-light")
        theme("DARK"); compose.waitForIdle(); snapshot("nlw-6-opened-dark"); theme("LIGHT")
        // "Something else": the sheet there was before, and the link is not opened again.
        click(s(R.string.open_on_other))
        waitText(s(R.string.share_sheet_title), ms = 30_000)
    }

    @Test fun theWantlistBecomesALink() {
        Records.saveToken(app.env, "TOKEN")
        val items = listOf(Discogs.Item(42, "Harbour Lights", "North Pier", 1984, formats = listOf("Vinyl", "LP")), Discogs.Item(7, "Blue Kettle", "Mira Holt", 1999))
        Discogs.keep(app.env, Discogs.Wantlist("tester", items, at = System.currentTimeMillis()))
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitDiscover()
        clickTile(s(R.string.discover_myrecords_title))
        click(s(R.string.myrecords_tab_wantlist))
        waitText("Harbour Lights · North Pier")
        snapshot("nlw-7-wantlist-light")
        tap(scrollTo(compose.onNode(hasTestTag(WISHLIST_SHARE_TAG))), "share the list")
        waitText(s(R.string.wishlist_ready, 2))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wishlist_name_label))).performTextReplacement("Birthday")
        compose.waitForIdle()
        snapshot("nlw-8-share-light")
        val expected = WishlistLink.build("Birthday", items.map(WishlistLink::of)).single().url
        waitFor("the link with its name") {
            tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.discover_link_copy))).onFirst(), "copy")
            compose.waitForIdle()
            var text = ""
            instr.runOnMainSync { text = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
            text == expected
        }
        theme("DARK"); compose.waitForIdle(); snapshot("nlw-8-share-dark"); theme("LIGHT")
        assertTrue(expected.startsWith("https://trackhop.org/wishlist#"))
    }
}
