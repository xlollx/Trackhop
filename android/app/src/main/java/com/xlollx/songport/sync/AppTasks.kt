package com.xlollx.songport.sync

import android.content.Context
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.Store
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.env
import com.xlollx.songport.plugins.PluginNeeds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Work that outlives the screen that asked for it, and what the app finishes by itself when it starts. */
object AppTasks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val PUT_BACK_NOTICE_ID = 4291

    /**
     * Restoring a configuration file (Settings › Backup): in the app's own scope, so leaving the
     * screen neither loses the outcome nor leaves the imported syncs without their schedules until
     * the next start.
     */
    val restore = AppRun<ConfigBackup.Summary>()

    fun restore(ctx: Context, snapshot: ConfigBackup.Snapshot, channels: List<Notify.Channel>): Boolean {
        val app = ctx.applicationContext
        return restore.start {
            val r = ConfigBackup.import(app.env, snapshot).also { Notify.restore(app.env, channels) }
            startSchedules(app)
            r
        }
    }

    /** "Read my library again and complete the playlists" ([LibraryRescan]): what each server answered, in words, and how many syncs started. */
    val rescan = AppRun<String>()
    /** The server being asked now, in words. */
    val rescanning = MutableStateFlow("")

    /** Asks the servers of the songs ticked as got, then runs the syncs that missed them: the classic ones together, each multi sync whole. */
    fun rescan(ctx: Context, plan: LibraryRescan.Plan): Boolean {
        val app = ctx.applicationContext
        fun label(id: String) = com.xlollx.songport.providers.Providers.byId(id)?.label(app.env) ?: id
        return rescan.start {
            val done = LibraryRescan.run(app.env, plan.servers) { rescanning.value = app.getString(R.string.wanted_rescan_working, label(it)) }
            val jobs = LibraryRescan.ready(app.env, plan)
            val groups = com.xlollx.songport.shared.Nway.groups(app.env).associateBy { it.id }
            val (multi, classic) = jobs.partition { groups.containsKey(com.xlollx.songport.shared.SharedGroups.sharedSide(it)) }
            if (classic.isNotEmpty()) Scheduler.runTogether(app, classic.map { it.id })
            val whole = multi.mapNotNull { com.xlollx.songport.shared.SharedGroups.sharedSide(it) }.distinct()
            whole.forEach { g -> com.xlollx.songport.ui.NwayUi.run(app, groups.getValue(g)) }
            val n = classic.size + whole.size
            (done.map { it.text(app.env, label(it.server)) } + app.resources.getQuantityString(R.plurals.wanted_rescan_syncs, n, n)).joinToString(" ")
        }
    }

    /** An encrypted backup opened: what it holds, and the two questions asked before it comes in. */
    class Encrypted(
        val snapshot: ConfigBackup.Snapshot,
        val channels: List<Notify.Channel>,
        val secrets: EncryptedBackup.Secrets,
        /** This device's own sign-ins the file would replace, and its web services (replaced only where this device has them), as people read them. */
        val conflicts: List<String>,
    )

    /** What came of it; [webOk]: the web sign-ins, if any, were taken; [replacedDevice]: the other device is to be turned off. */
    class EncryptedDone(val summary: ConfigBackup.Summary, val restored: EncryptedBackup.Restored, val webOk: Boolean, val replacedDevice: Boolean)

    /** Restoring an encrypted backup: as [restore], and for the same reasons. */
    val restoreEncrypted = AppRun<EncryptedDone>()

    fun restoreEncrypted(ctx: Context, f: Encrypted, replacesDevice: Boolean, replaceSignIns: Boolean): Boolean {
        val app = ctx.applicationContext
        return restoreEncrypted.start {
            val summary = ConfigBackup.import(app.env, f.snapshot, replacesOther = replacesDevice)
            Notify.restore(app.env, f.channels)
            val restored = EncryptedBackup.restore(app.env, f.secrets, replaceSignIns, EncryptedBackup.WEB_BRIDGE)
            val webOk = restored.web?.let { FullBackup.restoreWeb(app, it, replaceSignIns) } ?: true
            startSchedules(app)
            // Looked at again: the web plugins' keys are back by now.
            EncryptedDone(summary.copy(missing = PluginNeeds.missing(app.env, f.snapshot)), restored, webOk, replacesDevice)
        }
    }

    /** The imported syncs' schedules start here as they would have where they came from, and the looks the settings ask for. */
    private fun startSchedules(app: Context) {
        Store.get(app).data.jobs.forEach { Scheduler.apply(app, it) }
        Scheduler.applyArtistAlerts(app)
        Scheduler.applyUnplayable(app)
        Scheduler.applyKeepAlive(app)
        Scheduler.applyPlayHistory(app)
        Scheduler.applyHopbackNotice(app)
    }

    /** What [resumePutBacks] put back at this start, for the card in Settings; null once read. */
    val putBack = MutableStateFlow<String?>(null)

    /**
     * At the start of the app: the songs "Remove duplicates" had taken out and not put back when it
     * was cut short (the app killed, the phone off) go back in their playlists, and the person is
     * told which. What cannot be reached now stays for the next start.
     */
    fun resumePutBacks(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            runCatching {
                val r = LibraryTools.resumePutBacks(app.env)
                if (r.back.isEmpty()) return@runCatching
                val text = app.getString(R.string.tools_dedupe_put_back, r.back.joinToString(", ") { LibraryTools.songName(it) })
                putBack.value = text
                Notifications.notice(app, PUT_BACK_NOTICE_ID, app.getString(R.string.tools_dedupe_title), text)
            }.onFailure { com.xlollx.songport.data.Diagnostics.log(app, "tools", "duplicates: what was left to put back could not be looked at: ${it.message}") }
        }
    }
}
