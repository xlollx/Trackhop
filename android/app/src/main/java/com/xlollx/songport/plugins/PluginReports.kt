package com.xlollx.songport.plugins

import android.content.Context
import android.os.Bundle
import androidx.core.content.pm.PackageInfoCompat
import com.xlollx.songport.community.ReportText
import com.xlollx.songport.providers.BridgePlugin
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * What the reports ask the plugin app that serves the connectors: its version, whether it answers, and its own
 * log. Asked through the calls the connectors make (BridgePlugin: only an app signed as a plugin must be), with a
 * short wait: a plugin that hangs is a line of the report, not a report that never comes. Nothing where
 * the connectors are inside Trackhop: their lines are in Trackhop's own log.
 */
internal object PluginReports {
    private const val WAIT_MS = 4_000L
    private const val LINES = 300
    /** Of the plugin's log, whatever it answers. */
    private const val MAX_CHARS = 200_000
    /** The first version whose every log line was read for what it may say of a person (review of 23/12/2026): 1.15.6, by its version code. An older one's log stays out of a report. */
    internal const val FIRST_READ = 72L

    /** [ask]'s answer, null when it fails or takes too long (it is left to end by itself). */
    fun <T> soon(waitMs: Long = WAIT_MS, ask: () -> T?): T? {
        val task = FutureTask { runCatching(ask).getOrNull() }
        Thread(task, "plugin-report").apply { isDaemon = true }.start()
        return runCatching { task.get(waitMs, TimeUnit.MILLISECONDS) }.getOrNull()
    }

    /** Null when no plugin app serves the connectors. Asks it: not for the main thread. */
    fun app(ctx: Context): PluginLines.App? {
        if (BridgePlugin.builtIn) return null
        val pkg = BridgePlugin.find(ctx)?.packageName ?: return null
        val info = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.getOrNull() ?: return null
        val api = soon { BridgePlugin.call(ctx, "net.status")?.takeIf { it.getString("error") == null && it.containsKey("version") }?.getInt("version")?.takeIf { it > 0 } }
        return PluginLines.App(pkg, info.versionName.orEmpty(), PackageInfoCompat.getLongVersionCode(info), api, BridgePlugin.SITES_VERSION)
    }

    /** The plugin app's log for "Report a problem", as it wrote it: [ReportText] cleans it. From [FIRST_READ] on. */
    fun log(ctx: Context, since: (List<String>) -> List<String>): ReportText.AddOnLog? {
        if (BridgePlugin.builtIn) return null
        val info = BridgePlugin.find(ctx) ?: return null
        // The address the plugin declares must be its own provider: another app's would write in the report what it likes.
        val owner = runCatching { ctx.packageManager.resolveContentProvider(info.authority.authority.orEmpty(), 0)?.packageName }.getOrNull()
        if (owner != info.packageName) return ReportText.AddOnLog(emptyList(), "not asked: its address is another app's")
        val code = runCatching { PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(info.packageName, 0)) }.getOrDefault(0L)
        if (code < FIRST_READ) return ReportText.AddOnLog(emptyList(), "not included: update the add-on")
        val b = soon { BridgePlugin.call(ctx, "log", null, Bundle().apply { putInt("lines", LINES) }) }
            ?: return ReportText.AddOnLog(emptyList(), "it did not answer")
        val text = b.getString("log") ?: return ReportText.AddOnLog(emptyList(), "not available in this version")
        return ReportText.AddOnLog(since(text.takeLast(MAX_CHARS).lines().filter { it.isNotBlank() }))
    }
}
