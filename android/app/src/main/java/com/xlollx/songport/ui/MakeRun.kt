package com.xlollx.songport.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.LibraryTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What "New playlist from…" makes on [provider], in order, and how much of it is there. Run again after a failure it
 * makes only the [parts] that are missing, never one a second time. [inputs]: the choices it comes from.
 */
internal class MakePlan(val provider: String, val inputs: Any, val parts: List<Pair<String, List<Track>>>) {
    var made = 0
        private set
    var added = 0
        private set
    var failed = 0
        private set
    /** Why it stopped before the end, in words. */
    var stopped: String? = null

    suspend fun run(create: suspend (name: String, tracks: List<Track>) -> LibraryTools.Created) {
        while (made < parts.size) {
            val (name, tracks) = parts[made]
            val r = create(name, tracks)
            added += r.added; failed += r.failed.size; made++
        }
    }
}

/**
 * The creation going on, in the app's scope like [Removals]: it carries on when the page is left (the page's own scope
 * ended it there, after some of the playlists), and the page, opened again, shows how far it is. One at a time.
 */
internal class MakeRun(private val scope: CoroutineScope = AppWork.scope) {
    /** How a run ended, for the page to say once; [made]: every playlist is there. */
    class End(val text: String, val made: Boolean)

    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Progress?>(null)
        private set
    /** Stopped after making some of its playlists: "Continue" makes the others. */
    var left by mutableStateOf<MakePlan?>(null)
    var end by mutableStateOf<End?>(null)
    private var watchers = 0

    /** A page shows this run (+1), or no longer does (-1). */
    fun watch(delta: Int) { watchers += delta }

    /**
     * Makes what [plan] gives, unless a run is going on. [done] words the end, [problem] a failure, [partly] a stop
     * half way; with no page there to say it, [away] does.
     */
    fun start(
        plan: suspend () -> MakePlan, create: suspend (name: String, tracks: List<Track>, onProgress: (Progress) -> Unit) -> LibraryTools.Created,
        done: (MakePlan) -> String, problem: (Exception) -> String, partly: (MakePlan) -> String, away: (String) -> Unit,
    ) {
        if (busy) return
        busy = true; progress = null; left = null; end = null
        scope.launch {
            var p: MakePlan? = null
            val said = try {
                p = plan()
                p.run { name, tracks -> create(name, tracks) { progress = it } }
                End(done(p), made = true)
            } catch (e: Exception) {
                if (e is CancellationException && !isActive) throw e
                val why = problem(e)
                if (p != null && p.made > 0) { p.stopped = why; left = p; End(partly(p), made = false) } else End(why, made = false)
            } finally { busy = false }
            if (watchers == 0) away(said.text) else end = said
        }
    }
}
