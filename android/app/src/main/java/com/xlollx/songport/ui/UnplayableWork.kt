package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LibraryTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A fix of "Unplayable tracks" at work, or its undo: one at a time for each service. It writes on the
 * service, so it goes on when the page is left; what came of it is said by [PutBacks.done].
 */
internal object UnplayableWork {
    class Now(val undoing: Boolean, val progress: Progress? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** By the service's id. */
    val running = MutableStateFlow<Map<String, Now>>(emptyMap())
    /** How many have ended: one may start and end between two frames, unseen in [running]. */
    val ended = MutableStateFlow(0)

    /** Runs [block] unless something is at work on [provider] already: then false. */
    fun start(provider: String, undoing: Boolean, block: suspend ((Progress) -> Unit) -> Unit): Boolean {
        if (provider in running.value) return false
        running.update { it + (provider to Now(undoing)) }
        scope.launch {
            try { block { p -> running.update { if (provider in it) it + (provider to Now(undoing, p)) else it } } } finally { running.update { it - provider }; ended.update { it + 1 } }
        }
        return true
    }

    /** False when something is at work there already: said, with the undo to press again. */
    fun undo(ctx: Context, fix: UnplayableFix): Boolean {
        val provider = Providers.byId(fix.provider) ?: return false
        if (fix.provider in running.value) { PutBacks.say(PutBacks.Done(ctx.getString(R.string.unplayable_step_held), fix)); return false }
        return start(fix.provider, undoing = true) { onProgress ->
            val text = try {
                val u = LibraryTools.undoUnplayable(ctx.env, provider, fix, onProgress)
                said(ctx.resources.getQuantityString(R.plurals.unplayable_undone, u.back, u.back), if (u.atEnd) ctx.getString(R.string.unplayable_undone_at_end) else "")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.userMessage(ctx) }
            PutBacks.say(PutBacks.Done(text, null))
        }
    }

    /** [done], and after it [note] if there is one. */
    fun said(done: String, note: String) = if (note.isEmpty()) done else "${done.removeSuffix(".")}. $note"
}

/** What it is doing now, in words. */
@Composable
internal fun workText(now: UnplayableWork.Now): String {
    val p = now.progress
    return when (p?.step) {
        Progress.Step.HELD, Progress.Step.ORDERING -> progressText(p)
        Progress.Step.FETCH_TARGET -> stringResource(R.string.unplayable_step_read).let { if (now.undoing) stringResource(R.string.unplayable_undoing) + " " + it else it }
        Progress.Step.REMOVING -> if (now.undoing) stringResource(R.string.unplayable_undoing) else progressText(p)
        else -> if (now.undoing) stringResource(R.string.unplayable_undoing) else stringResource(R.string.unplayable_applying, p?.done ?: 0, p?.total ?: 0)
    }
}
