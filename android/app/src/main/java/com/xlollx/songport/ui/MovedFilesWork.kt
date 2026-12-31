package com.xlollx.songport.ui

import android.content.Context
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.MovedFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** "After tidying your files" at work ([MovedFiles]), one thing at a time: it goes on when the page is left. The look, which only reads, can be stopped. */
internal object MovedFilesWork {
    enum class Kind { COPY, LOOK, PUT }
    class Now(val provider: String, val kind: Kind, val step: MovedFiles.Step? = null, val stopping: Boolean = false)
    class Said(val provider: String, val text: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    val running = MutableStateFlow<Now?>(null)
    val said = MutableStateFlow<List<Said>>(emptyList())
    /** Goes up whenever what is kept has changed. */
    val changed = MutableStateFlow(0)

    private fun start(ctx: Context, provider: MusicProvider, kind: Kind, block: suspend ((MovedFiles.Step) -> Unit) -> String?) {
        if (!running.compareAndSet(null, Now(provider.id, kind))) return
        job = scope.launch {
            val text = try {
                block { s -> running.update { it?.let { n -> Now(n.provider, n.kind, s, n.stopping) } } }
            } catch (e: CancellationException) {
                running.value = null
                throw e
            } catch (e: Exception) {
                e.userMessage(ctx)
            }
            running.value = null
            changed.update { it + 1 }
            if (text != null) said.update { it + Said(provider.id, text) }
        }
    }

    fun copy(ctx: Context, provider: MusicProvider) = start(ctx, provider, Kind.COPY) { on ->
        MovedFiles.copy(ctx.env, provider) { p -> on(MovedFiles.Step(ctx.getString(R.string.moved_copy), p.done, p.total)) }.let { ctx.getString(R.string.moved_copied, it.lists, it.tracks) }
    }

    fun look(ctx: Context, provider: MusicProvider, asOf: Long) = start(ctx, provider, Kind.LOOK) { on -> MovedFiles.look(ctx.env, provider, asOf, on); null }

    fun stop() {
        if (running.value?.kind != Kind.LOOK) return
        running.update { it?.let { n -> Now(n.provider, n.kind, n.step, stopping = true) } }
        job?.cancel()
    }

    fun put(ctx: Context, provider: MusicProvider, picks: Map<String, Set<String>>) = start(ctx, provider, Kind.PUT) { on ->
        val r = MovedFiles.apply(ctx.env, provider, picks, on)
        ctx.resources.getQuantityString(R.plurals.moved_done, r.added, r.added) +
            if (r.failed.isEmpty()) "" else "\n" + ctx.getString(R.string.time_machine_failed, r.failed.take(10).joinToString(", ") + if (r.failed.size > 10) ", …" else "")
    }
}
