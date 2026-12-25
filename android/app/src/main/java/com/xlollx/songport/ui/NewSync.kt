package com.xlollx.songport.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.NewSyncShared
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** For the UI tests: the two halves of the switch at the top of a new sync. */
const val EDITOR_CLASSIC_TAG = "editor-classic"
const val EDITOR_MULTI_TAG = "editor-multi"

/** For the UI tests: the kind that is not shown. What is under it is on nobody's screen. */
const val NEW_SYNC_HIDDEN_TAG = "new-sync-hidden"

private val LeftSaver = Saver<NewSyncShared.Left?, String>(save = { it?.let(NewSyncShared::encodeLeft) }, restore = { NewSyncShared.decodeLeft(it) })

/** How many steps the kind not shown is built in, one at a time, once the page is open and at rest. */
private const val STEPS = 7

/**
 * "New sync" (2.6.0): one page for its two kinds, with the switch between them at the top of both. Both are
 * under one key of [BackAwareScreen], and both stay built while the page is open: a tap on the switch only
 * puts one in the place of the other. Building a form is a hundred milliseconds of work or more, which a
 * phone showed as a jerk at each tap; now it is done once, for the kind shown as the page opens, and for the
 * other one a piece at a time in the moments after, while nothing moves. What the two have in common
 * goes along at the tap ([NewSyncShared]).
 */
@Composable
fun NewSyncScreen(startMulti: Boolean, onClose: () -> Unit, onDone: () -> Unit, classic: @Composable (NewSyncKind) -> Unit) {
    val env = LocalContext.current.env
    val multi = rememberSaveable { mutableStateOf(startMulti) }
    val left = rememberSaveable(stateSaver = LeftSaver) { mutableStateOf<NewSyncShared.Left?>(null) }
    val was = List(2) { rememberSaveable { mutableStateOf("") } }
    val unsaved = rememberSaveable { mutableStateOf(false) }
    val switched = rememberSaveable { mutableStateOf(false) }
    val scrolls = List(2) { rememberScrollState() }
    val page = remember { NewSyncPage(Connections.connected(env), multi, left, was, unsaved, switched, scrolls) }
    LaunchedEffect(page) {
        // The page's own opening first, then one piece at a time, each with a frame or two of rest after it.
        delay(FIRST_REST_MS)
        while (page.steps < STEPS) { page.steps++; withFrameNanos { }; delay(STEP_REST_MS) }
    }
    Box(Modifier.fillMaxSize()) {
        KindSlot(page.classic) { classic(page.classic) }
        KindSlot(page.multi) { NwayEditorScreen(groupId = null, onClose = onClose, onDone = onDone, kind = page.multi) }
    }
}

private const val FIRST_REST_MS = 350L
private const val STEP_REST_MS = 24L

/**
 * One kind's place: built when it is shown, or its turn has come. The one not shown is measured and drawn too, on
 * a layer of its own far beside the screen, so that a switch only moves two layers: nothing is measured, and
 * nothing drawn anew. Out there it hears no Back and no key, and nothing reads it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun KindSlot(kind: NewSyncKind, content: @Composable () -> Unit) {
    if (!kind.ready(1)) return
    val shown = kind.shown
    WithBack(heard = shown) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationX = if (kind.shown) 0f else 4 * size.width }
                .focusProperties { onEnter = { if (!kind.shown) cancelFocusChange() } }.focusGroup()
                .then(if (shown) Modifier else Modifier.clearAndSetSemantics { testTag = NEW_SYNC_HIDDEN_TAG }),
        ) { content() }
    }
}

/** What the page of a new sync holds beyond its two forms. */
internal class NewSyncPage(
    val signedIn: List<MusicProvider>, private val shownMulti: MutableState<Boolean>, private val left: MutableState<NewSyncShared.Left?>,
    private val was: List<MutableState<String>>, private val unsaved: MutableState<Boolean>, private val switched: MutableState<Boolean>, val scrolls: List<ScrollState>,
) {
    val classic = NewSyncKind(this, 0)
    val multi = NewSyncKind(this, 1)
    var steps by mutableIntStateOf(0)
    val isMulti: Boolean get() = shownMulti.value
    val hasUnsaved: Boolean get() = unsaved.value
    val wasSwitched: Boolean get() = switched.value

    /** To the other kind: what was changed on this one is written into it, then the two change places. All of it before the next frame. */
    fun switch() {
        val from = if (isMulti) multi else classic
        val to = if (isMulti) classic else multi
        val form = from.form ?: return
        val going = NewSyncShared.Left(1, form.mine(), was(from) ?: form.first, form.unsaved())
        unsaved.value = going.unsaved
        // Not built yet (tapped at once): it takes this as it is built.
        if (to.form != null) hand(to, going) else left.value = going
        to.scroll.dispatchRawDelta((from.scroll.value - to.scroll.value).toFloat())
        switched.value = true
        shownMulti.value = !isMulti
    }

    private fun was(k: NewSyncKind) = NewSyncShared.decode(was[k.index].value)
    private fun hand(to: NewSyncKind, going: NewSyncShared.Left) {
        val form = to.form ?: return
        form.take(form.mine().taking(going))
        was[to.index].value = NewSyncShared.encode(form.mine())
    }
    /** A form just built takes what waits for it. */
    fun arrived(k: NewSyncKind) { left.value?.takeIf { k.shown }?.let { left.value = null; hand(k, it) } }
}

/** What one kind's form gets from its page, and what it gives to it. */
class NewSyncKind internal constructor(private val page: NewSyncPage, internal val index: Int) {
    /** [mine] reads what the form holds, [take] writes it, [first] is what it holds when nothing was chosen, [unsaved]: leaving would lose something. */
    internal class Form(val first: NewSyncShared, val mine: () -> NewSyncShared, val take: (NewSyncShared) -> Unit, val unsaved: () -> Boolean)
    internal var form: Form? = null

    /** Asked once for the page, so that no connector is asked at a switch. */
    val signedIn: List<MusicProvider> get() = page.signedIn
    val scroll: ScrollState get() = page.scrolls[index]
    val shown: Boolean get() = page.isMulti == (index == 1)
    /** The other kind was shown before: the way back to it stays, whatever is connected. */
    val switched: Boolean get() = page.wasSwitched
    /** Something entered on the kind that is not shown: leaving the page asks first. */
    val unsaved: Boolean get() = page.hasUnsaved
    fun other() = page.switch()

    /** What asks a service waits here until the form is shown: one built ahead asks nothing. */
    suspend fun whenShown() { if (!shown) snapshotFlow { shown }.first { it } }

    @Composable
    internal fun ready(step: Int): Boolean = remember { derivedStateOf { shown || page.steps >= step } }.value

    internal fun built() = page.arrived(this)
}

/** A piece of a new sync's form, by its [step]: there at once in the form that is shown, in its turn in the one built ahead. Without [kind], at once. */
@Composable
internal fun Built(kind: NewSyncKind?, step: Int, content: @Composable () -> Unit) { if (kind == null || kind.ready(step)) content() }

/**
 * The form's part in a switch ([NewSyncKind.Form]). What the other kind left while this one was not built yet is
 * written as it is composed, before anything reads it; without being observed, or it would be composed twice.
 */
@Composable
internal fun KindForm(kind: NewSyncKind?, first: NewSyncShared, mine: () -> NewSyncShared, take: (NewSyncShared) -> Unit, unsaved: () -> Boolean) {
    if (kind == null) return
    remember(kind) { Snapshot.withoutReadObservation { kind.form = NewSyncKind.Form(first, mine, take, unsaved); kind.built() } }
    // These read values of the last composition too: always the latest.
    SideEffect { kind.form = NewSyncKind.Form(first, mine, take, unsaved) }
    DisposableEffect(kind) { onDispose { kind.form = null } }
}

/** "Classic sync | Multi sync", the same at the top of both. */
@Composable
internal fun KindChoice(multi: Boolean, onOther: () -> Unit) {
    // The keyboard goes: the field it wrote in is not on the screen any more.
    val focus = LocalFocusManager.current
    TwoChoices(
        stringResource(R.string.new_sync_classic), stringResource(R.string.new_sync_multi), secondChosen = multi, onChoose = { if (it != multi) { focus.clearFocus(); onOther() } },
        firstModifier = Modifier.testTag(EDITOR_CLASSIC_TAG), secondModifier = Modifier.testTag(EDITOR_MULTI_TAG),
    )
}

/** The tags' draft as [NewSyncShared.tags] carries it. */
internal fun TagDraft.carried(): List<String> = listOf(key, value) + tags.flatMap { listOf(it.first, it.second) }
internal fun tagDraftOf(l: List<String>) = TagDraft(l.drop(2).chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }, l.getOrElse(0) { "" }, l.getOrElse(1) { "" })
