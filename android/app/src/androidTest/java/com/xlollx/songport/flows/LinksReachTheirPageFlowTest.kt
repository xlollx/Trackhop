package com.xlollx.songport.flows

import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.sync.Timing
import com.xlollx.songport.ui.groupNeedTag
import com.xlollx.songport.ui.groupRowTag
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A link inside a full page leads to a tab: the place it names is on the screen, whatever pages lay over the tabs,
 * and Back from there is the page the link was in, with those below it. (A review opened from a multi sync's page
 * closed alone, and that page stayed over "Missing on my server".)
 */
@RunWith(AndroidJUnit4::class)
class LinksReachTheirPageFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "jellyfin", "ytm")

    private val lost by lazy { FakeWorld.songs("spotify", 2 until 5) }
    private val wrong = ArrayList<String>()

    private fun seed() {
        Nway.create(app.env, "Trip mix", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true, PlaylistRef("jellyfin", "jf-1", "Trip mix") to false, PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        val members = Nway.members(app.env, Nway.groups(app.env).single())
        fun down(p: String) = members.first { it.playlist.provider == p }.down
        val old = SyncJob("old", "Old songs", PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening"), PlaylistRef("jellyfin", "jf-2", "Old songs"))
        fun report(id: String, j: SyncJob, error: String? = null) = SyncReport(id, j.id, j.name, System.currentTimeMillis() - 60_000, 900, sourceCount = 8, targetCount = 5,
            unmatched = if (error == null) lost.map { "$it" } else emptyList(), unmatchedTracks = if (error == null) lost else emptyList(), error = error)
        val reports = listOf(report("r-old", old), report("r-jelly", down("jellyfin")), report("r-deezer", down("deezer"), "It did not answer"))
        instr.runOnMainSync {
            store.update { d -> d.copy(jobs = (listOf(old) + d.jobs.map { Timing.apply(it, 60, "09:00", emptyList()) }).map { j -> reports.firstOrNull { it.jobId == j.id }?.let { j.copy(lastReportId = it.id) } ?: j }, reports = reports) }
        }
        store.flush()
    }

    // ---- the pages, by what only they have

    private val group get() = s(R.string.nway_delete)
    private val review get() = s(R.string.review_select_hint)
    private val list get() = "Old songs"
    private fun wantedLink() = s(R.string.review_open_wanted, lost.size)
    private fun toFixLink() = s(R.string.to_fix_open_all, com.xlollx.songport.sync.ToFix.count(store.data))
    private fun systemBack() { val a = main(); instr.runOnMainSync { a.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }
    private fun there(text: String, ms: Long = 6_000) = runCatching { waitText(text, ms = ms) }.isSuccess

    private fun openGroup() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Trip mix")
        tap(compose.onAllNodes(hasText("Trip mix"), useUnmergedTree = true)[0], "Trip mix")
        waitText(group)
    }
    private fun groupReview() { openGroup(); tap(compose.onNode(hasTestTag(groupNeedTag("review", "jellyfin"))), "Review"); waitText(review) }
    private fun listReview() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Old songs")
        instr.runOnMainSync { com.xlollx.songport.ui.ReviewFocus.request.value = "r-old" }
        waitText(review)
    }
    private fun logReview() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitListed(s(R.string.settings_log))
        click(s(R.string.settings_log))
        waitListed(s(R.string.review_open))
        click(s(R.string.review_open))
        waitText(review)
    }
    private fun noticeReview() { launch(mainIntent().putExtra(MainActivity.EXTRA_TARGET, NotifTarget.Review("old", "r-old").encode())); waitText(review) }

    /** A notice tapped, or a text shared, with the app open as it is. */
    private fun meanwhile(i: Intent) {
        app.startActivity(i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        Thread.sleep(1_000)
        compose.waitForIdle()
    }

    /**
     * One link: [open] brings the page it is in, [link] taps it, [place] is the text of where it leads, and [backs]
     * those of each Back after it. A way that fails is written down and the others go on.
     */
    private fun walk(name: String, open: () -> Unit, link: () -> Unit, place: String, backs: List<String>, inPlace: () -> Unit = {}) {
        val said = ArrayList<String>()
        try {
            open()
            link()
            if (!there(place)) said += "not at \"$place\" but at ${screenTexts().take(6)}"
            else {
                inPlace()
                for ((i, b) in backs.withIndex()) { systemBack(); if (!there(b)) { said += "Back ${i + 1} is not \"$b\" but ${if (resumed() == null) "outside the app" else "" + screenTexts().take(6)}"; break } }
            }
        } catch (e: Throwable) { said += "could not be walked: ${e.message?.take(200)}" }
        log("links| $name | ${said.ifEmpty { listOf("reaches \"$place\"; Back: ${backs.joinToString(" > ")}") }.joinToString("; ")}")
        wrong += said.map { "$name: $it" }
    }
    private fun done() = assertTrue(wrong.joinToString("\n"), wrong.isEmpty())

    @Test
    fun theLinksOfAReviewWhereverItWasOpened() {
        seed()
        val wanted = s(R.string.tools_wanted_title)
        val fix = s(R.string.saved_matches_title)
        for ((from, open, below) in listOf(
            Triple("a multi sync's page", ::groupReview, listOf(group, list)), Triple("the list", ::listReview, listOf(list)),
            Triple("the log", ::logReview, listOf(s(R.string.tab_log), s(R.string.tab_settings))), Triple("a notice", ::noticeReview, listOf(list)),
        )) {
            walk("Review from $from > Missing on my server", open, { click(wantedLink()) }, wanted, listOf(review) + below)
            walk("Review from $from > All tracks to fix", open, { click(toFixLink()) }, fix, listOf(review) + below)
        }
        done()
    }

    @Test
    fun theLinksOfAMultiSyncsPageAndOfTheTips() {
        seed()
        FakeWorld.connected -= "deezer"
        com.xlollx.songport.ui.Connections.invalidate()
        walk("A multi sync's page > Sign in again (Services)", ::openGroup, { tap(compose.onNode(hasTestTag(groupRowTag(null, "deezer", pinned = true))), "Sign in again") }, s(R.string.connector_add), listOf(group, list))
        FakeWorld.connected += "deezer"
        com.xlollx.songport.ui.Connections.invalidate()
        walk("A multi sync's page > Log", ::openGroup, { tap(compose.onNode(hasTestTag(groupRowTag(null, "deezer", pinned = true))), "Log") }, s(R.string.tab_log), listOf(group, list))
        walk("Tips > the automation switch (Settings)", {
            launch(tabIntent(MainActivity.TAB_SETTINGS))
            waitListed(s(R.string.settings_tips_row))
            click(s(R.string.settings_tips_row))
            waitListed(s(R.string.tips_automation_open))
        }, { click(s(R.string.tips_automation_open)) }, s(R.string.tab_settings), listOf(s(R.string.tips_automation_open), s(R.string.tab_settings)))
        done()
    }

    @Test
    fun aNoticeOrAShareWithPagesOpen() {
        seed()
        val wanted = s(R.string.tools_wanted_title)
        fun notice(t: NotifTarget) = meanwhile(Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_TARGET, t.encode()))
        fun edit() { openGroup(); click(s(R.string.edit)); waitText(s(R.string.nway_editor_edit)); compose.onNode(hasText("Trip mix") and hasSetTextAction()).performTextReplacement("Trip mix 2") }
        // Pages with nothing typed in them close, as ever; an editor waits for Back with what was typed.
        walk("Review open, a notice > Missing on my server", ::groupReview, { notice(NotifTarget.Wanted("old")) }, wanted, listOf(s(R.string.tools_manage_title)))
        walk("A multi sync's Edit open, a notice > Missing on my server", ::edit, { notice(NotifTarget.Wanted("old")) }, wanted, listOf("Trip mix 2"))
        walk("A multi sync's Edit open, a notice > Services", ::edit, { notice(NotifTarget.Account("deezer")) }, s(R.string.connector_add), listOf("Trip mix 2"))
        walk("A multi sync's Edit open, a notice > a multi sync's page", ::edit, { notice(NotifTarget.Group(Nway.groups(app.env).single().id)) }, group, listOf(list, "Trip mix 2"))
        walk("A new sync open, a notice > Log", {
            launch(tabIntent(MainActivity.TAB_SYNCS)); newSync(); waitText(s(R.string.editor_title_new))
            scrollTo(compose.onNode(hasText(s(R.string.editor_name)) and hasSetTextAction())).performTextReplacement("Evening mix")
        }, { notice(NotifTarget.Log) }, s(R.string.tab_log), listOf(s(R.string.tab_settings), "Evening mix"))
        walk("A multi sync's page open, a text with songs shared > Songs in a text", ::openGroup, {
            meanwhile(shareIntent("""
                What is the one song you never skip?
                first_person
                2h ago
                Velmora - A Slow Ferry. Every single time.
                other-person
                Tolvane - Meridda
                For me it is "Raindrift" by Northern Kettle, nothing else comes close.
                tolvane - meridda
                This one - so good
                Reply
            """.trimIndent()))
        }, s(R.string.songs_text_title), listOf(group))
        done()
    }

    /** Android makes the activity anew on the place, and a tab chosen by hand lets the way back go. */
    @Test
    fun theWayBackIsKeptAndLetGo() {
        seed()
        val wanted = s(R.string.tools_wanted_title)
        walk("made anew on the way", ::groupReview, { click(wantedLink()) }, wanted, listOf(review, group), inPlace = { remade(); waitText(wanted) })
        groupReview()
        click(wantedLink())
        waitText(wanted)
        click(s(R.string.tab_accounts))
        waitText(s(R.string.connector_add))
        click(s(R.string.tab_syncs))
        waitListed("Trip mix")
        assertTrue("the pages of before do not come back", !exists(review) && !exists(group))
        // A new page opens as itself, not where the old one was left.
        tap(compose.onAllNodes(hasText("Trip mix"), useUnmergedTree = true)[0], "Trip mix")
        waitText(group)
        done()
    }

    /** Back finds the review as it was left: scrolled, and a song's own choices open. */
    @Test
    fun theReviewIsAsItWasLeft() {
        seed()
        groupReview()
        val song = lost.last().title
        waitListed(song)
        click(song)
        // Its search is the only field of the page.
        waitNode("the song's search", hasSetTextAction())
        waitListed(wantedLink())
        click(wantedLink())
        waitText(s(R.string.tools_wanted_title))
        systemBack()
        waitListed(song)
        waitNode("the song's search, still open", hasSetTextAction())
    }
}
