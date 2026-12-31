package com.xlollx.songport.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Long tool runs (a full backup, a scan of every playlist) in the background, so a page never waits
 * on them: the page that started one shows its progress, refreshing, then its result. Kept in memory
 * only; a run's page outlives it by an hour. One started by hand is also written down while it runs
 * ([RunMarks]): cut short by a restart of the server, its page says so instead of "no longer kept".
 */
object Tasks {
    /** [owner]: whose run it is on a shared server ([ServerEnv.owner]); the others do not see it. */
    class Task(val id: String, val title: String, val back: String, val owner: String = "") {
        @Volatile var progress: String = "Starting…"
        @Volatile var done: Boolean = false
        /** The result as HTML (escaped by whoever wrote it), or the error. */
        @Volatile var resultHtml: String? = null
        /** The result made anew each time it is shown, for one that says what was chosen in it; null for [resultHtml] as it is. */
        @Volatile var page: (() -> String)? = null
        @Volatile var error: String? = null
        @Volatile var finishedAt: Long = 0
        /** The run itself, for [stop]. */
        @Volatile internal var job: Job? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tasks = ConcurrentHashMap<String, Task>()

    /** Starts [block], which reports through the task and returns the result's HTML. */
    /**
     * [marks]: where a run started by hand is written down while it lasts, so a restart of the server
     * can say it was interrupted ([RunMarks]); null for the ones a schedule starts again by itself.
     */
    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    fun start(title: String, back: String, log: (String) -> Unit, owner: String = "", marks: RunMarks? = null, block: suspend (Task) -> String): Task {
        val now = System.currentTimeMillis()
        tasks.values.removeIf { it.done && now - it.finishedAt > KEEP_MS }
        val task = Task(UUID.randomUUID().toString(), title, back, owner)
        tasks[task.id] = task
        marks?.begin(RunMarks.TASK, task.id, title, back)
        // ATOMIC: a task stopped before a thread took it still goes through the finally below. Started the usual
        // way it never ran at all, and stayed "running" for ever.
        // In the language of the page that began it, if one did.
        task.job = scope.launch(Texts.going(), CoroutineStart.ATOMIC) {
            try {
                // Stopped already: nothing of it runs.
                ensureActive()
                task.resultHtml = block(task)
            } catch (e: Throwable) {
                // An Error too (out of memory): the task says it failed instead of running for ever.
                task.error = e.message ?: e.javaClass.simpleName
                log("$title: ${task.error}")
            } finally {
                task.finishedAt = System.currentTimeMillis()
                task.done = true
                marks?.end(RunMarks.TASK, task.id)
            }
        }
        return task
    }

    /**
     * [start], unless a task of this [title] and [owner] still runs: then null. Checked and started
     * in one step, so a double click starts one task, not two.
     */
    fun startOnce(title: String, back: String, log: (String) -> Unit, owner: String = "", marks: RunMarks? = null, block: suspend (Task) -> String): Task? =
        synchronized(this) {
            if (tasks.values.any { it.title == title && it.owner == owner && !it.done }) null
            else start(title, back, log, owner, marks, block)
        }

    /**
     * Cancels what [owner] has running (their Trackhop stops on a shared server: a backup, a scan), and
     * answers the runs for whoever waits for them to end. The others' go on.
     */
    fun stop(owner: String): List<Job> = tasks.values.filter { it.owner == owner && !it.done }.mapNotNull { it.job }.onEach { it.cancel() }

    /** The task with this id; with [owner], only when it is theirs ([ServerEnv.sees]: null sees all). */
    fun get(id: String?, owner: String? = null): Task? = id?.let { tasks[it] }?.takeIf { owner == null || it.owner == owner }

    /** Every task kept: those running, and those ended in the last hour; with [owner], theirs only. */
    fun all(owner: String? = null): List<Task> = tasks.values.filter { owner == null || it.owner == owner }

    /** True while a task with this title runs (one full backup at a time, say). */
    fun running(title: String): Boolean = tasks.values.any { it.title == title && !it.done }

    /**
     * What the pages call a run of this [title]. Those the server looks for by their title keep one in every language
     * (as the log and the API have it), and are said in the page's here.
     */
    internal fun shown(title: String): String = when (title) {
        Backups.TITLE -> tx("web_task_backup")
        Lyrics.TITLE -> tx("web_task_lyrics")
        ServerLyrics.TITLE -> tx("tools_lyrics_title")
        ServerAlerts.TITLE -> tx("followed_artists")
        DestinationCopiesServer.TITLE -> tx("web_restore_a_copy")
        TimeMachineServer.TITLE -> tx("time_machine_title")
        UnplayableWeekly.TITLE -> tx("web_task_unplayable")
        AiExtend.TITLE -> tx("ai_expand")
        else -> title
    }

    private const val KEEP_MS = 60 * 60_000L
}
