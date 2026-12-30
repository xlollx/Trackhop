package com.xlollx.songport.ui

import android.content.Context
import com.xlollx.songport.R
import com.xlollx.songport.model.Progress
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.AiSongs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * "AI-made songs" at work: a look at a service, or a change to its playlists and its undo; one at a time for each
 * service. It goes on when the page is left. A look can be stopped, and is gone on with later ([AiSongs.look]).
 */
internal object AiSongsWork {
    /** [look]: it only reads, with [step]; otherwise a change, with [progress]. */
    class Now(val look: Boolean, val step: AiSongs.Step? = null, val progress: Progress? = null, val stopping: Boolean = false)
    class Said(val provider: String, val text: String, val undo: Boolean = false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = HashMap<String, Job>()
    /** By the service's id. */
    val running = MutableStateFlow<Map<String, Now>>(emptyMap())
    /** Told to the page, one after the other. */
    val said = MutableStateFlow<List<Said>>(emptyList())
    /** Goes up whenever what is kept of a look has changed. */
    val changed = MutableStateFlow(0)

    private fun start(provider: MusicProvider, look: Boolean, block: suspend () -> Said?) = synchronized(jobs) {
        if (provider.id in running.value) return
        running.update { it + (provider.id to Now(look)) }
        jobs[provider.id] = scope.launch {
            val r = try { block() } finally {
                running.update { it - provider.id }
                changed.update { it + 1 }
            }
            if (r != null) said.update { it + r }
        }
    }

    private fun show(provider: MusicProvider, now: (Now) -> Now) = running.update { m -> m[provider.id]?.let { m + (provider.id to now(it)) } ?: m }

    fun look(ctx: Context, provider: MusicProvider, playlist: String?, anew: Boolean) = start(provider, look = true) {
        try {
            AiSongs.look(ctx.env, provider, playlist, anew) { s -> show(provider) { Now(true, s, stopping = it.stopping) } }
            null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Said(provider.id, e.userMessage(ctx)) }
    }

    /** What was read stays, for "Continue". */
    fun stop(provider: MusicProvider) {
        synchronized(jobs) {
            if (running.value[provider.id]?.look != true) return
            show(provider) { Now(true, it.step, stopping = true) }
            jobs[provider.id]?.cancel()
        }
    }

    /** [block]: the artists to block in syncs once their songs are out. */
    fun takeOut(ctx: Context, provider: MusicProvider, picks: Map<String, Set<String>>, to: AiSongs.Target?, block: List<String>) = start(provider, look = false) {
        try {
            val r = AiSongs.takeOut(ctx.env, provider, picks, to) { p -> show(provider) { Now(false, progress = p) } }
            val blocked = if (r.done > 0) AiSongs.block(ctx.env.store, block).size else 0
            val words = listOfNotNull(
                ctx.resources.run { if (r.to == null) getQuantityString(R.plurals.ai_songs_removed, r.done, r.done) else getQuantityString(R.plurals.ai_songs_moved, r.done, r.done, r.to!!.name) }.takeIf { r.done > 0 || r.left == 0 },
                ctx.resources.getQuantityString(R.plurals.ai_songs_blocked, blocked, blocked).takeIf { blocked > 0 },
                ctx.getString(R.string.ai_songs_left, r.left, r.why?.userMessage(ctx).orEmpty()).trim().takeIf { r.left > 0 },
            )
            Said(provider.id, words.joinToString(". "), undo = r.done > 0)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Said(provider.id, e.userMessage(ctx)) }
    }

    fun undo(ctx: Context, provider: MusicProvider) = start(provider, look = false) {
        try {
            val n = AiSongs.undo(ctx.env, provider) { p -> show(provider) { Now(false, progress = p) } }
            Said(provider.id, ctx.resources.getQuantityString(R.plurals.ai_songs_undone, n, n))
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Said(provider.id, e.userMessage(ctx)) }
    }
}
