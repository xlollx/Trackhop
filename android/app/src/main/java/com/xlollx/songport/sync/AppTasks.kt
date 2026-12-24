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
