package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.ui.GROUP_ROUTE_TAG
import com.xlollx.songport.ui.NWAY_ADD_TAG
import com.xlollx.songport.ui.NWAY_KEEP_EQUAL_TAG
import com.xlollx.songport.ui.groupRowTag
import com.xlollx.songport.ui.nwayRowTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How the multi sync's screens look (2.5.0): each of them in English and Italian, light and dark, for
 * a person to compare; and on a 360 dp phone, with the longest words and with large text, that what
 * must be read whole is. Snapshots "equal-look-<language>-<mode>-<screen>".
 */
@RunWith(AndroidJUnit4::class)
class MultiSyncLooksFlowTest : FlowTest() {
    /** Saved on a worker's thread, and changed by the tests with the page open. */
    override val drawnAsInTheApp = true

    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm", "youtube", "jellyfin")

    private fun narrow() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
    }

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private fun tagged(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun tapTag(tag: String) { waitFor(tag) { tagged(tag) }; tap(compose.onAllNodes(hasTestTag(tag)).onFirst(), tag) }

    private val road = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip")
    private val workout = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout")
    private val mix get() = PlaylistRef("ytm", FakeWorld.playlists.getValue("ytm").first().id, "Metal Mix")

    /** One multi sync of each kind, and one with more playlists than its card has room for. */
    private fun seed() {
        Nway.create(app.env, "Road Trip", listOf(road to true, workout to false, mix to false))
        Nway.create(app.env, "Workout", listOf(road to true, workout to true, mix to true))
        Nway.create(app.env, "Metal Mix", listOf(road to true, workout to true, mix to false))
        val more = listOf("spotify", "deezer", "ytm", "youtube", "jellyfin").flatMap { id -> listOf(PlaylistRef(id, "x-$id-a", "Everywhere"), PlaylistRef(id, "x-$id-b", "Everywhere too")) }
        Nway.create(app.env, "Everywhere", more.mapIndexed { i, r -> r to (i < 6) })
        store.flush()
    }

    /** "Road Trip" with its Deezer playlist an exact copy nobody has agreed to yet. */
    private fun toConfirm() {
        val g = Nway.groups(app.env).first { it.name == "Road Trip" }
        runBlocking { NwayEdit.change(app.env, g) { d -> d.copy(targets = d.targets.map { if (it.provider == "deezer") it.copy(mode = NwayEdit.Mode.EXACT, asked = false) else it }) } }
        store.flush()
    }
    private fun toConfirmLine() = s(R.string.nway_to_confirm) + " · " + Providers.byId("deezer")!!.displayName

    private fun mode(mode: String) = instr.runOnMainSync { store.updateSettings { it.copy(themeMode = mode, cardSize = "medium") } }

    private fun editor(name: String) {
        val g = Nway.groups(app.env).first { it.name == name }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed(name)
        clickListed(name)
        waitText(s(R.string.nway_delete))
        click(s(R.string.edit))
        waitText(s(R.string.nway_editor_edit))
        waitFor("${g.name}'s playlists") { tagged(nwayRowTag(1)) }
    }

    private fun clickListed(name: String) {
        // On its name: the middle of the card is its row of logos, each of which opens its own playlist.
        tap(compose.onAllNodes(androidx.compose.ui.test.hasText(name), useUnmergedTree = true).onFirst(), name)
    }

    /** Every screen of the picture, one after the other. */
    private fun screens(look: String) {
        fun shot(name: String) { compose.waitForIdle(); snapshot("equal-look-$look-$name") }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Road Trip")
        shot("6-list")
        waitListed("Everywhere")
        shot("6-list-many")
        clickListed("Everywhere")
        waitText(s(R.string.nway_delete))
        shot("7-page-many")
        editor("Road Trip")
        shot("1-copy-from-one")
        tapTag(nwayRowTag(1))
        waitText(s(R.string.nway_question))
        shot("4-question")
        Espresso.pressBack()
        waitGone(s(R.string.nway_question))
        tapTag(NWAY_KEEP_EQUAL_TAG)
        waitText(s(R.string.nway_warn_merges))
        shot("8-choice-changed")
        click(s(R.string.preview))
        waitText(s(R.string.nway_changes_title))
        shot("8-changes")
        editor("Workout")
        shot("2-keep-equal")
        // One service that never removes: it only receives.
        FakeWorld.keepsTracks = true
        tapTag(NWAY_ADD_TAG)
        waitText(s(R.string.nway_can_equal))
        shot("5-add")
        FakeWorld.keepsTracks = false
        clickInDialog(s(R.string.cancel))
        editor("Metal Mix")
        shot("3-mixed")
        toConfirm()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Road Trip")
        waitText(toConfirmLine())
        shot("9-to-confirm-list")
        clickListed("Road Trip")
        waitText(s(R.string.nway_to_confirm_note))
        shot("9-to-confirm-page")
        tapTag(groupRowTag(null, "deezer", false))
        waitText(s(R.string.nway_warn_removes))
        shot("9-to-confirm-question")
    }

    @Test fun inEnglishLight() { seed(); mode("LIGHT"); setLocale("en"); screens("en-light") }
    @Test fun inEnglishDark() { seed(); mode("DARK"); setLocale("en"); screens("en-dark") }
    @Test fun inItalianLight() { seed(); mode("LIGHT"); setLocale("it"); screens("it-light") }
    @Test fun inItalianDark() { seed(); mode("DARK"); setLocale("it"); screens("it-dark") }

    /** The list and the editor in every style, light and dark, for a person to compare: "equal-style-<style>-<mode>-<screen>". */
    @Test
    fun inEveryStyle() {
        seed()
        for (style in com.xlollx.songport.data.Looks.KEYS) for (mode in listOf("light", "dark")) {
            instr.runOnMainSync { store.updateSettings { it.copy(themeStyle = style) } }
            mode(mode.uppercase())
            fun shot(name: String) { compose.waitForIdle(); Thread.sleep(400); snapshot("equal-style-$style-$mode-$name") }
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitListed("Metal Mix")
            shot("list")
            editor("Metal Mix")
            shot("editor")
            tapTag(nwayRowTag(2))
            waitText(s(R.string.nway_question))
            shot("question")
            Espresso.pressBack()
            waitGone(s(R.string.nway_question))
        }
    }

    /** Those of [labels] that are cut off where they are drawn now. */
    private fun cut(where: String, labels: List<String>): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text in labels } == true }
        val there = nodes.flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }.toSet()
        return labels.filter { it !in there }.map { "$where: \"$it\" is not on screen" } + nodes.mapNotNull { n ->
            val r = ArrayList<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.first()
            // Not hasVisualOverflow: words that take less than the room they had count as overflowing it.
            val over = r.lineCount > 0 && r.getLineBottom(r.lineCount - 1) > r.size.height + 1
            if (over || r.multiParagraph.didExceedMaxLines || (0 until r.lineCount).any { r.isLineEllipsized(it) }) "$where: \"${r.layoutInput.text.text}\" is cut off, ${r.size} of ${r.multiParagraph.width} x ${r.multiParagraph.height}, ${r.lineCount} lines" else null
        }
    }

    /** The whole of the editor and its sheets, and the cards, on 360 dp: in every language, then with large text. */
    private fun fits(look: String): List<String> {
        val problems = ArrayList<String>()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Road Trip")
        problems += cut("$look, the card to confirm", listOf(toConfirmLine()))
        snapshot("equal-360-$look-to-confirm")
        waitListed("Metal Mix")
        problems += cut("$look, the card", listOf(plural(R.plurals.nway_line_some_equal, 2, 2) + ", " + plural(R.plurals.nway_line_some_receive, 1, 1)))
        snapshot("equal-360-$look-card")
        editor("Metal Mix")
        problems += cut("$look, the editor", listOf(R.string.nway_editor_edit, R.string.nway_copy_one, R.string.nway_keep_equal, R.string.nway_keep_equal_desc, R.string.nway_update_each_other, R.string.preview, R.string.cancel).map { s(it) })
        snapshot("equal-360-$look-editor")
        tapTag(nwayRowTag(2))
        waitText(s(R.string.nway_question))
        problems += cut("$look, the question", listOf(R.string.nway_question, R.string.nway_answer_all, R.string.nway_answer_here, R.string.nway_answer_back).map { s(it) })
        snapshot("equal-360-$look-question")
        return problems
    }

    @Test
    fun onANarrowPhoneTheWordsReadWholeInEveryLanguage() {
        seed()
        toConfirm()
        mode("LIGHT")
        narrow()
        val problems = ArrayList<String>()
        for (tag in listOf("en", "it", "de", "es", "fr", "pt-BR", "pl", "tr", "ru", "ja", "ko", "zh")) { setLocale(tag); problems += fits(tag) }
        assertTrue("Cut-off words at 360 dp:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun withLargeTextTheWordsReadWhole() {
        seed()
        toConfirm()
        narrow()
        shell("settings put system font_scale 1.5")
        Thread.sleep(1500)
        val problems = ArrayList<String>()
        for (tag in listOf("de", "ru", "pl")) { setLocale(tag); problems += fits("$tag-large") }
        assertTrue("Cut-off words with large text:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /** Ten playlists on five services: the card shows what fits on two lines and "+N", and a screen reader hears them all. */
    @Test
    fun manyPlaylistsHoldOnANarrowCardAndAreSaid() {
        seed()
        mode("LIGHT")
        narrow()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Everywhere")
        val route = compose.onAllNodes(hasTestTag(GROUP_ROUTE_TAG), useUnmergedTree = true).fetchSemanticsNodes()
        val root = compose.onAllNodes(androidx.compose.ui.test.isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("no route on screen", route.isNotEmpty())
        assertTrue("a route wider than the screen", route.all { it.boundsInRoot.left >= 0f && it.boundsInRoot.right <= root.right })
        assertTrue("a route on more than two lines", route.all { it.boundsInRoot.height / app.resources.displayMetrics.density < 110 })
        waitText("+5")
        // What the arrows show is said in words.
        val said = s(R.string.nway_update_each_other) + ": "
        waitFor("the playlists said") { compose.onAllNodes(hasContentDescription(said, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        snapshot("equal-360-many")
    }

    /** Two accounts of one service in one multi sync are told apart, on the card, on the page and in the editor. */
    @Test
    fun twoAccountsOfOneServiceAreToldApart() {
        instr.runOnMainSync { store.updateSettings { it.copy(extraAccounts = mapOf("deezer" to listOf("2")), connectors = it.connectors + "deezer@2") } }
        FakeWorld.connected += "deezer@2"
        waitFor("the second account") { Providers.byId("deezer@2") != null }
        val second = Providers.byId("deezer@2")!!
        FakeWorld.playlists[second.id] = mutableListOf(FakeWorld.FakePlaylist("d2-mix", "Second mix", mutableListOf()))
        Nway.create(app.env, "Two accounts", listOf(workout to true, PlaylistRef(second.id, "d2-mix", "Second mix") to false))
        store.flush()
        editor("Two accounts")
        val first = Providers.byId("deezer")!!.label(app.env)
        val other = second.label(app.env)
        assertTrue("the same name: $first", first != other)
        waitText("$other · " + s(R.string.nway_way_keep))
        snapshot("equal-two-accounts")
    }

    /** A playlist deleted on its service since: the editor still opens, and another one can take its place. */
    @Test
    fun aPlaylistDeletedOnItsServiceCanBeReplaced() {
        Nway.create(app.env, "Gone", listOf(road to true, PlaylistRef("deezer", "deleted-there", "Old list") to false))
        store.flush()
        editor("Gone")
        waitText("Old list")
        tapTag(nwayRowTag(1))
        tapTag(com.xlollx.songport.ui.NWAY_CHANGE_TAG)
        nwayPick("deezer", "Workout")
        waitText("Workout")
        click(s(R.string.preview))
        waitText(s(R.string.nway_changes_title))
        click(s(R.string.save))
        waitFor("Workout in its place") { Nway.groups(app.env).single().let { g -> Nway.members(app.env, g).any { it.playlist.playlistId == FakeWorld.DEEZER_WORKOUT && NwayEdit.modeOf(it) == NwayEdit.Mode.KEEP } } }
    }
}
