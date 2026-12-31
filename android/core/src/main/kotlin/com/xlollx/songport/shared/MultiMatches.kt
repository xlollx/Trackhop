package com.xlollx.songport.shared

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.SavedMatches

/**
 * "See matches" of a multi sync: the page of an ordinary sync ([MatchView]), one of its playlists at a time. Each gets its
 * songs from the group's list, which is on this device: every song of it is known by name with no service asked.
 */
object MultiMatches {
    /** The playlists songs are looked for on, the source first; not the one the others only copy from. */
    fun members(env: Env, group: SharedGroup): List<Nway.Member> {
        val all = Nway.members(env, group)
        return NwayRun.sourceFirst(all, Nway.source(group, all)?.down?.id).filterNot { Nway.onlyRead(env, it.down) }
    }

    /** The multi sync that [job] brings songs of to one of its playlists; null for any other sync. */
    fun groupOf(d: StoreData, job: SyncJob): SharedGroup? =
        if (job.source.provider != SharedProvider.ID) null else d.groups.firstOrNull { it.id == job.source.playlistId && Nway.isGroup(it) }

    /** The group's songs in its order. It reads a file: not on the main thread. Null when it cannot be read. */
    fun songs(env: Env, group: SharedGroup): List<Track>? = runCatching { SharedGroups.listing(env, group) }.getOrNull()

    /** [songs] by the names [MatchView.rows] looks for. */
    fun names(songs: List<Track>): Map<String, Track> = songs.associateBy { SavedMatches.nameKey(FileStore.family(SharedProvider.ID), it.id) }

    /** [there]: the songs [m]'s playlist has already, by the group's id; [out]: those a choice made on another playlist of the group keeps off it. */
    class Known(val there: Map<String, String> = emptyMap(), val out: Set<String> = emptySet())

    /** It reads the group's common states: not on the main thread. */
    fun known(env: Env, m: Nway.Member): Known {
        val d = env.store.data
        val left = d.reports.firstOrNull { it.id == m.down.lastReportId }?.keptOut.orEmpty().map { it.track.id }
        return Known(HubChoices.idsOn(d, m).mapNotNull { (id, ids) -> ids.firstOrNull()?.let { id to it } }.toMap(), if (left.isEmpty()) emptySet() else KeptOut.still(env, m, left))
    }
}
