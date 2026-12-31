package com.xlollx.songport.server

import com.xlollx.songport.chat.ChatDiary
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * The user's own Telegram chats ([MusicChats]) while the server runs: one reader for each bot, in a long
 * question to Telegram that a new message ends, so a song written there is taken within seconds and no
 * port is opened for it. What it brings starts the chat's syncs; what they did is answered in the chat.
 * The minute loop keeps the readers going and has the song diary looked at ([ChatDiary]).
 */
internal class ChatListener(private val env: ServerEnv, private val runner: Runner) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** By the bot's short name, which says nothing of its token. */
    private val readers = ConcurrentHashMap<String, Job>()
    @Volatile private var diary: Job? = null

    private fun allowed() = env.may(Permissions.API)

    /** Once a minute: a reader for each bot that has none, and the diary, in the background. */
    @Synchronized
    fun tick() {
        if (!allowed() || !MusicChats.active(env)) return
        for ((name, token) in MusicChats.readers(env)) if (readers[name]?.isActive != true) readers[name] = scope.launch { read(name, token) }
        if (diary?.isActive != true) diary = scope.launch { quietly("diary") { next(); ChatDiary.run(env) } }
    }

    private suspend fun read(name: String, token: String) {
        // Ends by itself when the chat is no longer used, or its bot has another token.
        while (scope.isActive && allowed() && MusicChats.readers(env)[name] == token) {
            var read = false
            val at = System.nanoTime()
            quietly("reader") { read = MusicChats.pollBot(env, token, WAIT_S); if (read) next() }
            // Refused, or read by somebody else: MusicChats knows which, and how long to leave it alone.
            if (!read) delay(PAUSE_MS)
            // Answered at once each time (a proxy that does not hold the question open): never a question after another without a breath.
            else if (System.nanoTime() - at < 1_000_000_000L) delay(minPauseMs)
        }
    }

    /** Starts what the chats ask for, and says what waits to be said. */
    private suspend fun next() {
        MusicChats.takeRuns(env) { runner.isRunning(it) }.forEach { runner.start(it, scheduled = true) }
        MusicChats.answer(env)
    }

    /** After a run of any sync: the songs it carried from a chat are answered there, soon and not in the run's own time. */
    fun afterRun(job: SyncJob, report: SyncReport) {
        if (!allowed() || MusicChats.all(env).isEmpty()) return
        MusicChats.afterRun(env, job, report)
        // The chat feeds a shared playlist: its songs go on to the group now.
        com.xlollx.songport.chat.ChatToGroup.onward(env, job, report).forEach { if (!runner.isRunning(it.id)) runner.start(it, scheduled = true) }
        scope.launch { quietly("answers") { next() } }
    }

    fun stop() = scope.cancel()

    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Throwable) { env.log("chat", "$what: ${e.javaClass.simpleName}: ${e.message}") }
    }

    companion object {
        private const val WAIT_S = 25
        private const val PAUSE_MS = 30_000L
        @Volatile internal var minPauseMs = 1_000L
    }
}
