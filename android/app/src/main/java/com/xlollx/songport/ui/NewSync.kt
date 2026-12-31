package com.xlollx.songport.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.NewSyncShared

/** For the UI tests: the two halves of the switch at the top of a new sync. */
const val EDITOR_CLASSIC_TAG = "editor-classic"
const val EDITOR_MULTI_TAG = "editor-multi"

private val LeftSaver = Saver<NewSyncShared.Left?, String>(save = { it?.let(NewSyncShared::encodeLeft) }, restore = { NewSyncShared.decodeLeft(it) })

/**
 * "New sync" (2.6.0): one page for its two kinds, with the switch between them at the top of both. The
 * kind not shown keeps all it holds in its saved state, and what the two have in common goes along
 * ([NewSyncShared]). Both are under one key of [BackAwareScreen], so changing kind is no passage from
 * a page to another: the new one is made once and is there at the next frame. (Under two keys the page
 * fading out was drawn with the new kind's content too: it was made twice, and seen twice.)
 */
@Composable
fun NewSyncScreen(startMulti: Boolean, onClose: () -> Unit, onDone: () -> Unit, classic: @Composable (NewSyncKinds) -> Unit) {
    val env = LocalContext.current.env
    var multi by rememberSaveable { mutableStateOf(startMulti) }
    var left by rememberSaveable(stateSaver = LeftSaver) { mutableStateOf<NewSyncShared.Left?>(null) }
    val signedIn = remember { Connections.connected(env) }
    val scroll = rememberScrollState()
    val kinds = NewSyncKinds(left, signedIn, scroll) { now, was, unsaved ->
        left = NewSyncShared.Left((left?.turn ?: 0) + 1, now, was, unsaved)
        multi = !multi
    }
    rememberSaveableStateHolder().SaveableStateProvider(if (multi) "multi" else "classic") {
        if (multi) NwayEditorScreen(groupId = null, onClose = onClose, onDone = onDone, kinds = kinds) else classic(kinds)
    }
}

/**
 * What each kind of a new sync gets from its page. [left]: what the user left on the other kind, null
 * until the first switch. [signedIn]: asked once for the page, so that no connector is asked at a
 * switch. [scroll]: the page stays where it is.
 */
class NewSyncKinds internal constructor(
    val left: NewSyncShared.Left?, val signedIn: List<MusicProvider>, val scroll: ScrollState,
    /** To the other kind: what is chosen now, what it was when this kind was shown, and whether leaving would lose something. */
    val change: (now: NewSyncShared, was: NewSyncShared, unsaved: Boolean) -> Unit,
) {
    /** Something entered on the kind that is not shown: leaving the page asks first. */
    val unsaved: Boolean get() = left?.unsaved == true
}

/**
 * The kind's part in a switch: what the other one left ([NewSyncKinds.left]) is written into this kind's state once,
 * as it is composed and before anything is drawn. [mine] reads the state, [take] writes it, [first]
 * is what it holds when nothing was chosen. Gives back what it held when it was shown.
 *
 * Read without being observed: a state read and then written in one composition would make the page be composed again.
 */
@Composable
internal fun takenOver(kinds: NewSyncKinds?, first: NewSyncShared, mine: () -> NewSyncShared, take: (NewSyncShared) -> Unit): () -> NewSyncShared {
    var was by rememberSaveable { mutableStateOf("") }
    var turn by rememberSaveable { mutableIntStateOf(0) }
    val left = kinds?.left
    if (left != null) Snapshot.withoutReadObservation {
        if (left.turn != turn) {
            take(mine().taking(left))
            was = NewSyncShared.encode(mine())
            turn = left.turn
        }
    }
    return { NewSyncShared.decode(was) ?: first }
}

/** "Classic sync | Multi sync", the same at the top of both. */
@Composable
internal fun KindChoice(multi: Boolean, onOther: () -> Unit) = TwoChoices(
    stringResource(R.string.new_sync_classic), stringResource(R.string.new_sync_multi), secondChosen = multi, onChoose = { if (it != multi) onOther() },
    firstModifier = Modifier.testTag(EDITOR_CLASSIC_TAG), secondModifier = Modifier.testTag(EDITOR_MULTI_TAG),
)

/** The tags' draft as [NewSyncShared.tags] carries it. */
internal fun TagDraft.carried(): List<String> = listOf(key, value) + tags.flatMap { listOf(it.first, it.second) }
internal fun tagDraftOf(l: List<String>) = TagDraft(l.drop(2).chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }, l.getOrElse(0) { "" }, l.getOrElse(1) { "" })
