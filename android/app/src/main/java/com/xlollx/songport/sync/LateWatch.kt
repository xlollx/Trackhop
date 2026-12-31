package com.xlollx.songport.sync

import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import android.os.SystemClock
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Store
import com.xlollx.songport.net.Connectivity
import com.xlollx.songport.platform.env
import com.xlollx.songport.plugins.PluginNeeds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What [LateRuns] needs of this phone: since when each schedule stands, the last scheduled start that came late, "Not now". */
internal object LateWatch {
    private val json = Json { ignoreUnknownKeys = true }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("late_runs", Context.MODE_PRIVATE)

    private fun armed(ctx: Context): Map<String, LateRuns.Armed> =
        prefs(ctx).getString("armed", null)?.let { runCatching { json.decodeFromString<Map<String, LateRuns.Armed>>(it) }.getOrNull() }.orEmpty()

    private fun seen(ctx: Context): LateRuns.Late? =
        prefs(ctx).getString("seen", null)?.let { runCatching { json.decodeFromString<LateRuns.Late>(it) }.getOrNull() }

    private fun boot(now: Long) = now - SystemClock.elapsedRealtime()

    /** From the start of the process, once the syncs are read: follows their schedules and the starts of their runs. */
    fun start(ctx: Context) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = Store.get(ctx)
        note(ctx)
        scope.launch { store.state.map { d -> d.jobs to d.handedOver }.distinctUntilChanged().collect { runCatching { note(ctx) } } }
        scope.launch {
            var before = emptySet<String>()
            SyncState.running.collect { now ->
                (now.keys - before).filter(SyncState::startedBySchedule).forEach { runCatching { started(ctx, it) } }
                before = now.keys.toSet()
            }
        }
    }

    @Synchronized private fun note(ctx: Context, now: Long = System.currentTimeMillis()) {
        val was = armed(ctx)
        val new = LateRuns.armed(was, Store.get(ctx).data, now)
        if (new != was) prefs(ctx).edit().putString("armed", json.encodeToString(new)).apply()
    }

    /** The run of [id] begins now, by its schedule: noted when it is long after its time. Its last run is still the one before. */
    internal fun started(ctx: Context, id: String, now: Long = System.currentTimeMillis()) {
        val d = Store.get(ctx).data
        val job = d.jobs.firstOrNull { it.id == id } ?: return
        val due = LateRuns.due(d, job, armed(ctx), boot(now), now) ?: return
        if (!LateRuns.late(job, due, now) || saverOn(ctx)) return
        prefs(ctx).edit().putString("seen", json.encodeToString(LateRuns.Late(id, due, now))).apply()
        Diagnostics.log(ctx, "schedule", "${job.name}: began ${(now - due) / 3_600_000} hours after its time")
    }

    /** The line for the Syncs page, or null. Nothing while there is no network, Data Saver holds Trackhop's, or after "Not now". */
    fun line(ctx: Context, now: Long = System.currentTimeMillis()): LateRuns.Late? {
        if (now < prefs(ctx).getLong("quiet", 0) || !Connectivity.online.value || saverOn(ctx)) return null
        val d = Store.get(ctx).data
        // One that waits for its plugin does not wait for the phone.
        val waits = d.jobs.filter { runCatching { PluginNeeds.waits(ctx.env, it) }.getOrDefault(false) }.map { it.id }
        return LateRuns.line(d, seen(ctx), armed(ctx), SyncState.running.value.keys + waits, boot(now), now)
    }

    fun notNow(ctx: Context, now: Long = System.currentTimeMillis()) =
        prefs(ctx).edit().putLong("quiet", now + LateRuns.QUIET_MS).remove("seen").apply()

    /** Trackhop is out of battery optimisation already: the phone's own page is what is left. */
    fun exempt(ctx: Context): Boolean = runCatching { ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true }.getOrDefault(false)

    /** Data Saver, turned on by the person, keeps the background from the network. */
    private fun saverOn(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(ConnectivityManager::class.java)?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }.getOrDefault(false)
}
