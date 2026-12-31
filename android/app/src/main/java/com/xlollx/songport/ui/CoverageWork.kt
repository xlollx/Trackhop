package com.xlollx.songport.ui

import android.content.Context
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Coverage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** "How much of my music is there?" at work ([Coverage]), one look at a time: it goes on when the page is left, and can be stopped and gone on with. */
internal object CoverageWork {
    class Now(val from: String, val to: String, val step: Coverage.Step? = null, val stopping: Boolean = false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    val running = MutableStateFlow<Now?>(null)
    /** What went wrong before anything could be looked for; the page says it once. */
    val said = MutableStateFlow<String?>(null)
    /** Goes up whenever what is kept has changed. */
    val changed = MutableStateFlow(0)

    fun look(ctx: Context, from: MusicProvider, to: MusicProvider, playlist: String?, anew: Boolean) {
        if (!running.compareAndSet(null, Now(from.id, to.id))) return
        job = scope.launch {
            try {
                Coverage.look(ctx.env, from, to, playlist, anew) { s -> running.update { n -> n?.let { Now(it.from, it.to, s, it.stopping) } } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                said.value = e.userMessage(ctx)
            } finally {
                running.value = null
                changed.update { it + 1 }
            }
        }
    }

    fun stop() {
        running.update { n -> n?.let { Now(it.from, it.to, it.step, stopping = true) } }
        job?.cancel()
    }
}
