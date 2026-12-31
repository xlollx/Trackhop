package com.xlollx.songport.shared

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Timing

/**
 * New songs of a shared playlist, looked for between one run and the next. Both halves of a group's
 * pair run every 6 hours: a song waits for the half of whoever added it to send it, then for the half
 * of each other member to bring it in, about 12 hours at worst. The first wait stays (seeing a change
 * in a member's own playlist means asking their service). The second is cut to about an hour: once an
 * hour the group's channel is read, one small request and none to a music service, and only when it
 * holds something new the half that brings it in runs, as a scheduled run does.
 *
 * Songs taken out of the group never make a run come sooner: they wait for the usual one, so that the
 * check on many removals at once sees them together, as before.
 *
 * Only a group on an ntfy channel, a server's mailbox or the members' cloud files (few, one for each who writes): a shared folder is read file by file, each
 * member's whole, often downloaded by another app. And only a sync that runs by an interval of more
 * than an hour and of six at most: whoever chose a longer one, or a time of day, meant it.
 */
object GroupNews {
    const val EVERY_MINUTES = 60L
    private const val LONGEST_MINUTES = 360

    /** The groups to look at, each with the sync that brings its songs in. */
    fun wanted(d: StoreData): List<Pair<SharedGroup, SyncJob>> = d.groups.mapNotNull { g ->
        val job = d.jobs.firstOrNull { it.id == g.jobId } ?: return@mapNotNull null
        // The first run comes by itself; one the day's limit stopped waits for it.
        (g to job).takeIf { job.lastRunEpoch > 0 && lookedAt(d, g, job) }
    }

    /** Whether [g]'s channel is looked at every hour, once [job] has run. */
    private fun lookedAt(d: StoreData, g: SharedGroup, job: SyncJob): Boolean =
        (g.transport == Invite.NTFY || g.transport == Invite.SERVER || g.transport == Invite.CLOUD) && Timing.scheduled(job) && !Timing.timed(job) &&
            Timing.interval(job).let { it > EVERY_MINUTES && it <= LONGEST_MINUTES } && job.pendingResume(d) == null && job.id !in d.handedOver

    /**
     * Whether this device comes back to the group within the hour or so: looked at already, being
     * joined now (its syncs are made after its first word there), or joined within the last hour.
     */
    internal fun comesBack(d: StoreData, groupId: String, now: Long): Boolean {
        val g = d.groups.firstOrNull { it.id == groupId } ?: return true
        val job = d.jobs.firstOrNull { it.id == g.jobId } ?: return false
        return lookedAt(d, g, job) && (job.lastRunEpoch > 0 || now - g.joinedAt < 3_600_000)
    }

    private fun SyncJob.pendingResume(d: StoreData) = com.xlollx.songport.sync.DailyResume.active(d, id)

    /**
     * Reads the group's channel and says whether other members added something [job] has not brought in
     * yet. What was read stays to be read by the next run too. Nothing is published, except what the
     * channel would lose or did not take before ([NtfyTransport.wantsOut]).
     */
    fun look(env: Env, group: SharedGroup, job: SyncJob): Boolean =
        fresh(group, SharedGroups.refresh(env, group, write = NtfyTransport.wantsOut(env, group)), lastEnd(env.store.data, job))

    /** Songs added by others and first seen here after [since], with no removal among what came since then. */
    internal fun fresh(group: SharedGroup, s: GroupState, since: Long): Boolean {
        val new = s.events.filter { it.by != group.me && (s.seen[it.id] ?: 0) > since }
        return new.isNotEmpty() && new.all { it.adds }
    }

    /** When the last run of [job] ended: what it read of the group was there by then. */
    private fun lastEnd(d: StoreData, job: SyncJob): Long =
        job.lastRunEpoch + (FileStore.listedReport(d, job)?.takeIf { it.startedEpoch == job.lastRunEpoch }?.durationMs ?: 0)

    /** Looks at every group of [wanted] and answers the syncs to run now. One out of reach is left for its usual run. */
    fun due(env: Env, only: (SyncJob) -> Boolean = { true }): List<SyncJob> = wanted(env.store.data).filter { only(it.second) && !com.xlollx.songport.plugins.PluginNeeds.waits(env, it.second) }.mapNotNull { (g, job) ->
        val news = try { look(env, g, job) } catch (e: Exception) { false }
        if (news) env.log("shared", "${g.name}: new songs in the group, brought in now")
        job.takeIf { news }
    }
}
