package com.xlollx.songport.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SyncWorker

/**
 * Trackhop for automation apps (Tasker, MacroDroid, Automate, Samsung Modes and Routines through
 * the shortcuts): commands that run syncs, and an event at the end of each sync. Off until the user
 * turns it on in Settings, since any app on the phone can send these commands; with it off, they
 * are ignored and nothing is announced.
 */
object Automation {
    /** Runs every sync. */
    const val ACTION_RUN_ALL = "com.xlollx.songport.action.RUN_ALL"
    /** Runs one sync: extra [EXTRA_SYNC] with its name (any case) or its id. */
    const val ACTION_RUN = "com.xlollx.songport.action.RUN"
    const val EXTRA_SYNC = "sync"
    /** With [ACTION_RUN] instead of [EXTRA_SYNC]: a group, the syncs with a tag ("genre=metal", or a key alone) or wearing a label (its name). */
    const val EXTRA_TAG = "tag"
    const val EXTRA_LABEL = "label"
    /** With [ACTION_RUN] instead of [EXTRA_SYNC]: a multi sync by its name (any case) or its id: its syncs that are on, as one run, as Sync all runs it. */
    const val EXTRA_GROUP = "group"

    /** Sent when a sync ends, for automation apps listening to it (Tasker's "Intent Received"). */
    const val EVENT_FINISHED = "com.xlollx.songport.event.SYNC_FINISHED"
    /** Sent when a multi sync's run is over (all its syncs): [EXTRA_SYNC] is the group's name, [EXTRA_ID] its id, with the totals below. */
    const val EVENT_GROUP_FINISHED = "com.xlollx.songport.event.GROUP_FINISHED"
    /** Of [EVENT_GROUP_FINISHED]: how many of the group's syncs ran, and how many of them failed. */
    const val EXTRA_RAN = "ran"
    const val EXTRA_FAILED = "failed"
    const val EXTRA_ID = "id"
    const val EXTRA_ADDED = "added"
    const val EXTRA_REMOVED = "removed"
    const val EXTRA_NOT_FOUND = "notFound"
    const val EXTRA_TO_REVIEW = "toReview"
    const val EXTRA_OK = "ok"
    const val EXTRA_ERROR = "error"

    fun enabled(ctx: Context): Boolean = Store.get(ctx).data.settings.automation

    /**
     * On our own launcher shortcuts (MainActivity.ACTION_RUN_SYNC): this install's [shortcutToken].
     * MainActivity is exported (the launcher opens it), so any app can send it the same action; only
     * the shortcuts we made carry the token.
     */
    const val EXTRA_TOKEN = "token"

    /** A random value made once per install, never shown: what tells our shortcuts from another app's intent. */
    @Synchronized
    fun shortcutToken(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("automation", Context.MODE_PRIVATE)
        prefs.getString("shortcut_token", null)?.takeIf { it.isNotEmpty() }?.let { return it }
        val made = java.util.UUID.randomUUID().toString()
        prefs.edit().putString("shortcut_token", made).commit()
        return made
    }

    /**
     * Whether a "run" sent to MainActivity runs at once: it is one of our shortcuts ([given] is this
     * install's [mine]), or the user turned automation on (Tasker, Routines and the static "Sync all"
     * shortcut, which cannot carry a token). Otherwise the app asks with a tap first.
     */
    /** A run asked of MainActivity, as a string (kept in the saved state while it waits for its tap). */
    object Command {
        const val ALL = "all"
        const val SYNC = "sync:"
        const val GROUP = "group:"

        /** "Sync all", or the multi sync [group], or the sync [sync]; null when the intent names nothing. */
        fun of(all: Boolean, sync: String?, group: String?): String? = when {
            all -> ALL
            !group.isNullOrBlank() -> GROUP + group
            !sync.isNullOrBlank() -> SYNC + sync
            else -> null
        }

        /** Whether what [cmd] names is still there (a shortcut can outlive its sync): nothing is asked for a sync that is gone. */
        fun exists(data: com.xlollx.songport.data.StoreData, cmd: String): Boolean = when {
            cmd == ALL -> true
            cmd.startsWith(SYNC) -> data.jobs.any { it.id == cmd.removePrefix(SYNC) }
            cmd.startsWith(GROUP) -> findGroup(data, cmd.removePrefix(GROUP)) != null
            else -> false
        }
    }

    fun runsWithoutAsking(given: String?, mine: String, automationOn: Boolean): Boolean =
        automationOn || (!given.isNullOrEmpty() && mine.isNotEmpty() &&
            java.security.MessageDigest.isEqual(given.toByteArray(), mine.toByteArray()))

    /** The sync named [key] (its name, case aside, or its id). */
    fun find(jobs: List<SyncJob>, key: String): SyncJob? {
        val k = key.trim()
        return jobs.firstOrNull { it.id == k } ?: jobs.firstOrNull { it.name.trim().equals(k, ignoreCase = true) }
    }

    /** The multi sync named [key] (its name, case aside, or its id); null when there is none. */
    fun findGroup(data: com.xlollx.songport.data.StoreData, key: String): com.xlollx.songport.shared.SharedGroup? {
        val k = key.trim()
        if (k.isEmpty()) return null
        val groups = data.groups.filter { com.xlollx.songport.shared.Nway.isGroup(it) }
        return groups.firstOrNull { it.id == k } ?: groups.firstOrNull { it.name.trim().equals(k, ignoreCase = true) }
    }

    /** The ids of the syncs of [group] that are on, in the group's order (what Sync all runs for it). */
    fun groupJobIds(data: com.xlollx.songport.data.StoreData, group: com.xlollx.songport.shared.SharedGroup): List<String> =
        com.xlollx.songport.sync.SyncAll.groups(data).firstOrNull { it.first == group.id }?.second.orEmpty()

    /** The end of a multi sync's run, in numbers. */
    data class GroupResult(val id: String, val name: String, val ran: Int, val failed: Int, val added: Int, val removed: Int, val notFound: Int) {
        val ok: Boolean get() = ran > 0 && failed == 0
    }

    /** The totals of a finished [batch] of the group [id] ([name]): syncs skipped or never run do not count; no internet counts as not ok. */
    fun groupResult(id: String, name: String, batch: com.xlollx.songport.sync.SyncState.Batch): GroupResult {
        val t = com.xlollx.songport.sync.SyncLog.totals(batch)
        return GroupResult(id, name, t.ran, t.failed, t.added, t.removed, t.notFound)
    }

    /** The end of a multi sync's run, told to automation apps: totals only, never a track or an account. */
    fun announceGroup(ctx: Context, r: GroupResult) {
        if (!enabled(ctx)) return
        val i = Intent(EVENT_GROUP_FINISHED)
            .putExtra(EXTRA_SYNC, r.name).putExtra(EXTRA_ID, r.id)
            .putExtra(EXTRA_RAN, r.ran).putExtra(EXTRA_FAILED, r.failed)
            .putExtra(EXTRA_ADDED, r.added).putExtra(EXTRA_REMOVED, r.removed).putExtra(EXTRA_NOT_FOUND, r.notFound)
            .putExtra(EXTRA_OK, r.ok)
        runCatching { ctx.sendBroadcast(i) }
    }

    /** Runs the multi sync [group] now (its syncs that are on, in turn, as one run); false when none is on. */
    fun runGroup(ctx: Context, group: com.xlollx.songport.shared.SharedGroup): Boolean {
        val ids = groupJobIds(Store.get(ctx).data, group)
        if (ids.isEmpty()) return false
        Scheduler.runInSequence(ctx, ids, key = "all-${group.id}")
        return true
    }

    /** The syncs turned on with the tag [tag] ("key=value", "key:value" or a key) and the label [label] (name, id or colour); none for a tag without a key. */
    fun group(data: com.xlollx.songport.data.StoreData, tag: String?, label: String?): List<SyncJob> = runCatching {
        com.xlollx.songport.sync.Labels.select(data.syncs, data.settings.labels, listOfNotNull(tag), label).filter { it.enabled }
    }.getOrDefault(emptyList())

    /**
     * The error as other apps may read it: any app on the phone can listen to the event, and an error may
     * carry the address of the user's own server or an account's name. Cleaned as a report is, and before
     * it is cut, or half an address would no longer be known for one.
     */
    internal fun errorText(error: String, known: com.xlollx.songport.data.PrivateData): String = known.clean(error).take(300)

    /** The end of a sync, told to automation apps: counts and outcome, never a track or an account. */
    fun announce(ctx: Context, report: SyncReport) {
        if (!enabled(ctx)) return
        val i = Intent(EVENT_FINISHED)
            .putExtra(EXTRA_SYNC, report.jobName)
            .putExtra(EXTRA_ID, report.jobId)
            .putExtra(EXTRA_ADDED, report.added)
            .putExtra(EXTRA_REMOVED, report.removed)
            .putExtra(EXTRA_NOT_FOUND, report.unmatched.size)
            .putExtra(EXTRA_TO_REVIEW, report.reviewTracks.size)
            .putExtra(EXTRA_OK, report.error == null)
        report.error?.let { i.putExtra(EXTRA_ERROR, errorText(it, com.xlollx.songport.data.PrivateData.of(com.xlollx.songport.platform.AndroidEnv.of(ctx), own = true))) }
        runCatching { ctx.sendBroadcast(i) }
    }

    /**
     * Long-press shortcuts on the launcher icon for the syncs run most recently (besides the fixed
     * "Sync all" and "New sync"): a tap runs that sync. Launchers show four or five in all.
     */
    fun updateShortcuts(ctx: Context) = runCatching {
        val data = Store.get(ctx).data
        val lastRun = data.reports.groupBy { it.jobId }.mapValues { (_, rs) -> rs.maxOf { it.startedEpoch } }
        // A multi sync is one shortcut (its group), not one per half; the others, one each.
        val groups = data.groups.filter { com.xlollx.songport.shared.Nway.isGroup(it) }
        val members = com.xlollx.songport.shared.Nway.memberJobIds(data)
        val entries = data.syncs.filter { it.enabled && it.id !in members }.map { Triple("run-${it.id}", it.name, lastRun[it.id] ?: 0L) to false } +
            groups.filter { g -> data.jobs.any { it.enabled && com.xlollx.songport.shared.SharedGroups.sharedSide(it) == g.id } }
                .map { g -> Triple("run-group-${g.id}", g.name, data.jobs.filter { com.xlollx.songport.shared.SharedGroups.sharedSide(it) == g.id }.maxOfOrNull { lastRun[it.id] ?: 0L } ?: 0L) to true }
        val shortcuts = entries.sortedByDescending { it.first.third }.take(MAX_SHORTCUTS).map { (e, isGroup) ->
            val (id, name, _) = e
            ShortcutInfoCompat.Builder(ctx, id)
                .setShortLabel(name.take(24).ifBlank { ctx.getString(R.string.app_name) })
                .setLongLabel(ctx.getString(R.string.automation_shortcut_run, name).take(40))
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_widget_play))
                .setIntent(Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_RUN_SYNC)
                    .putExtra(if (isGroup) EXTRA_GROUP else EXTRA_SYNC, id.removePrefix(if (isGroup) "run-group-" else "run-"))
                    .putExtra(EXTRA_TOKEN, shortcutToken(ctx)))
                .build()
        }
        ShortcutManagerCompat.setDynamicShortcuts(ctx, shortcuts)
    }

    private const val MAX_SHORTCUTS = 2
}

/** The commands, from automation apps: honoured only with automation on in Settings. */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!Automation.enabled(ctx)) {
            Diagnostics.log(ctx, "automation", "${intent.action?.substringAfterLast('.')} ignored: automation is off in Settings")
            return
        }
        when (intent.action) {
            Automation.ACTION_RUN_ALL -> {
                Diagnostics.log(ctx, "automation", "run all")
                Scheduler.runNow(ctx, SyncWorker.ALL)
            }
            Automation.ACTION_RUN -> {
                val groupKey = intent.getStringExtra(Automation.EXTRA_GROUP)?.takeIf { it.isNotBlank() }
                if (groupKey != null) {
                    val g = Automation.findGroup(Store.get(ctx).data, groupKey)
                    if (g == null) Diagnostics.log(ctx, "automation", "run: no multi sync called \"${groupKey.take(60)}\"")
                    else Diagnostics.log(ctx, "automation", "run multi sync ${g.name}: " + if (Automation.runGroup(ctx, g)) "started" else "none of its syncs is on")
                    return
                }
                val tag = intent.getStringExtra(Automation.EXTRA_TAG)?.takeIf { it.isNotBlank() }
                val label = intent.getStringExtra(Automation.EXTRA_LABEL)?.takeIf { it.isNotBlank() }
                if (tag != null || label != null) {
                    val group = Automation.group(Store.get(ctx).data, tag, label)
                    Diagnostics.log(ctx, "automation", "run group ${listOfNotNull(tag, label).joinToString(" ").take(60)}: ${group.size}")
                    Scheduler.runTogether(ctx, group.map { it.id })
                    return
                }
                val key = intent.getStringExtra(Automation.EXTRA_SYNC).orEmpty()
                val job = Automation.find(Store.get(ctx).data.syncs, key)
                // A multi sync is told by its name too, when no sync has it.
                val g = if (job == null) Automation.findGroup(Store.get(ctx).data, key) else null
                if (g != null) Diagnostics.log(ctx, "automation", "run multi sync ${g.name}: " + if (Automation.runGroup(ctx, g)) "started" else "none of its syncs is on")
                else if (job == null) Diagnostics.log(ctx, "automation", "run: no sync called \"${key.take(60)}\"")
                else { Diagnostics.log(ctx, "automation", "run ${job.name}"); Scheduler.runNow(ctx, job.id) }
            }
        }
    }
}
