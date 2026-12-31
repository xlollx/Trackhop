package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields

/**
 * "A new playlist every week" on a sync ([SyncJob.weeklyCopies], off unless asked for): the first run of a week (from
 * Monday) makes a new playlist on the target, with the date in its name, and the runs of that week go on filling it.
 * The ones of before are left as they are; so is the playlist the sync had when this was turned on.
 */
object WeeklyCopies {
    /** The date at the end of a copy's name. */
    private val DATED = Regex("\\s*\\b\\d{4}-\\d{2}-\\d{2}$")

    /** Where it can be asked for: one way, to a service that makes playlists, and into a playlist (not the liked songs). */
    fun offered(job: SyncJob): Boolean = job.linkedJobId == null && !job.twin && job.radio == null && !job.starsOnly && offered(job.target.provider, job.target.playlistId)
    fun offered(target: String, playlistId: String?): Boolean = Providers.byId(target)?.canCreatePlaylists == true && !MusicProvider.isLibrary(playlistId)

    /** [job] with the choice [on] (null: not said, as it is), never where it is not [offered]. Throws in plain words what cannot be. */
    fun chosen(job: SyncJob, on: Boolean?): SyncJob {
        if (on == true && !offered(job)) throw IllegalArgumentException("\"weeklyCopies\" is for a one-way sync into a playlist, on a service where Trackhop can make playlists.")
        return job.copy(weeklyCopies = (on ?: job.weeklyCopies) && offered(job))
    }

    /** "Discover Weekly 2026-12-28": [name] with the date of [day], in the place of another copy's. */
    fun name(name: String, day: LocalDate): String = DATED.replace(name.trim(), "").trim().let { if (it.isEmpty()) day.toString() else "$it $day" }

    private fun week(d: LocalDate) = d.get(IsoFields.WEEK_BASED_YEAR) to d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    /** [job] as this run takes it: with this week's playlist, or with none yet, to be made under its new name. */
    fun turn(store: FileStore, job: SyncJob, now: Long, zone: ZoneId = ZoneId.systemDefault()): SyncJob {
        if (!job.weeklyCopies || !offered(job)) return job
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (current(job, today, zone)) return job
        fun next(j: SyncJob): SyncJob {
            // The name the user gave the target, else the source's; what the sync is called where neither says one.
            val base = j.target.playlistName.ifBlank { j.source.playlistName.ifBlank { j.name } }
            return j.copy(target = j.target.copy(playlistId = null, playlistName = name(base, today)), weeklyCopyAt = now, weeklyCopyId = null, sourceVersion = null, targetVersion = null)
        }
        store.changeJob(job.id, ::next)
        return next(job)
    }

    private fun current(job: SyncJob, today: LocalDate, zone: ZoneId): Boolean {
        val id = job.target.playlistId ?: return false
        // Chosen by hand since: the copy of this week is still to be made.
        if (job.weeklyCopyId != null && job.weeklyCopyId != id) return false
        // A sync brought here from another device knows its last copy by the name alone.
        val made = if (job.weeklyCopyAt > 0) Instant.ofEpochMilli(job.weeklyCopyAt).atZone(zone).toLocalDate()
            else DATED.find(job.target.playlistName.trim())?.let { m -> runCatching { LocalDate.parse(m.value.trim()) }.getOrNull() } ?: return false
        return week(made) == week(today)
    }

    /** After a run: the playlist it made is this week's. */
    fun made(store: FileStore, id: String) {
        val job = store.job(id)?.takeIf { it.weeklyCopies && it.weeklyCopyId == null && it.target.playlistId != null } ?: return
        store.changeJob(job.id) { if (it.weeklyCopies && it.weeklyCopyId == null) it.copy(weeklyCopyId = it.target.playlistId) else it }
    }
}
