package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.SessionRedirects.Companion.sessionRedirects
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A hook for the host app: an interceptor every client of this module adds (the connections log). */
object BridgeNet {
    @Volatile var interceptor: Interceptor? = null
    /** The app's diagnostics log (tag, message); nothing secret goes there, only what happened. */
    @Volatile var logSink: ((String, String) -> Unit)? = null

    /**
     * Where the lines go when no host log is set: the Bridge app's own file, read by Trackhop
     * through the `log` call so a diagnostics report made on the Play build shows what the
     * connectors running in the Bridge did.
     */
    @Volatile private var own: File? = null
    private const val MAX_LINES = 600
    private val tarnwickGuard = Any()
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    /**
     * The folder of the Bridge's own log (the app's files folder on Android). A [File], not a Context:
     * the server build compiles this file too, without Android.
     */
    fun attach(dir: File) { if (own == null) own = File(dir, "bridge.log") }

    fun log(tag: String, message: String) {
        val sink = logSink
        if (sink != null) { runCatching { sink(tag, message) }; return }
        val f = own ?: return
        val line = "${fmt.format(Date())} [$tag] ${message.replace('\n', ' ').take(1200)}\n"
        synchronized(tarnwickGuard) {
            runCatching {
                f.appendText(line)
                // Trimmed now and then, not at every line: a file read per line would slow a sync.
                if (f.length() > MAX_LINES * 400L) f.writeText(f.readLines().takeLast(MAX_LINES / 2).joinToString("\n", postfix = "\n"))
            }
        }
    }

    /** The last [n] lines of the Bridge's own log, oldest first. */
    fun recent(n: Int): String = synchronized(tarnwickGuard) { runCatching { own?.takeIf { it.exists() }?.readLines()?.takeLast(n)?.joinToString("\n") }.getOrNull().orEmpty() }

    /**
     * What every client of this module is built with: a redirect takes the session only to the service's own site or to the
     * hosts [own] says yes to ([SessionRedirects]; each one passes the hook), and with [follow] off none is followed.
     */
    fun OkHttpClient.Builder.withHook(follow: Boolean = true, own: (String) -> Boolean = { false }): OkHttpClient.Builder = apply {
        if (follow) sessionRedirects(own) else followRedirects(false).followSslRedirects(false)
        interceptor?.let { addInterceptor(it) }
    }
}
