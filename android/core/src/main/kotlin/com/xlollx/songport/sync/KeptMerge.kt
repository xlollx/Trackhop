package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.RulesProvider
import java.util.UUID

/**
 * "New playlist from…" › Merge › Keep it up to date: a playlist by rules that is the chosen playlists put
 * together ([RuleList.from]) and the sync that fills the new playlist from it, made in one step. Both are
 * ordinary ones, each changed where all the others of its kind are.
 */
object KeptMerge {
    /** How often, unless the user says otherwise: at a day's distance no list that is new each week is missed, and one that did not change is not read again. */
    const val EVERY = 1440

    /** The songs of [lists] as the new playlist gets them: one list after the other, each song once. */
    fun songs(lists: List<List<Track>>): List<Track> = RuleList("", "").of(lists).tracks

    /**
     * Makes the rules over [from] and the sync to a new playlist [name] on [provider], and gives the sync
     * back; the caller starts it. [keepAll]: nothing ever leaves the new playlist, which only grows; else it
     * holds what [from] hold at each run, so what left them leaves it too. [timed] puts the sync's timing.
     */
    fun make(env: Env, provider: MusicProvider, name: String, from: List<Playlist>, keepAll: Boolean, timed: (SyncJob) -> SyncJob): SyncJob {
        if (!provider.canWrite || !provider.canCreatePlaylists) throw ProviderException(env.text("error_create_unsupported", provider.displayName))
        if (!keepAll && !provider.canRemoveTracks) throw ProviderException(env.text("merge_keep_no_removals", provider.displayName))
        if (from.distinctBy { it.id }.size < 2) throw ProviderException(env.text("merge_keep_two"))
        val draft = RuleList(UUID.randomUUID().toString(), name, from.map { RuleInput(provider.id, it.id, it.name) })
        // The timing is read before anything is saved: a wrong one leaves nothing behind.
        val job = timed(
            SyncJob(
                id = UUID.randomUUID().toString(), name = draft.clean().name,
                source = PlaylistRef(RulesProvider.SERVICE, draft.id, draft.clean().name), target = PlaylistRef(provider.id, null, draft.clean().name),
                // The lists change most of their songs at once (Release Radar, Discover Weekly): that is what it is for, not a mistake to ask about.
                mirrorRemovals = !keepAll, followsChanges = !keepAll, archive = keepAll,
                keepOrder = !keepAll && Features.reorderOn(provider) && !provider.movesCostQuota,
            ),
        )
        RulesProvider.save(env, draft)
        env.store.upsertJob(job)
        env.log("tools", "${job.name}: made from ${from.size} playlists of ${provider.displayName} and kept up to date (${Timing.describe(job)}${if (keepAll) ", keeping every song" else ""})")
        return job
    }

    /**
     * "All my likes in a playlist, by date": the likes of every connected service ([RuleRecipes.likedServices]) in a new playlist
     * [name] on [provider], in one step as [make]. Liked songs show what was saved last on top and most services take no day for a
     * like; a playlist can hold any order. The latest liked first where the service lets songs be moved, else the
     * oldest first, so that new likes go where they belong, at the end.
     */
    fun likesByDate(env: Env, provider: MusicProvider, name: String, timed: (SyncJob) -> SyncJob): SyncJob {
        if (!provider.canWrite || !provider.canCreatePlaylists) throw ProviderException(env.text("error_create_unsupported", provider.displayName))
        val moves = provider.canRemoveTracks && Features.reorderOn(provider) && !provider.movesCostQuota
        val draft = RuleRecipes.allLikes(env, UUID.randomUUID().toString(), name.ifBlank { env.text("recipe_all_likes_name") }, if (moves) RuleList.Order.ADDED_NEW else RuleList.Order.ADDED_OLD).clean()
        draft.problem()?.let { throw ProviderException(env.text(it)) }
        val job = timed(
            SyncJob(
                id = UUID.randomUUID().toString(), name = draft.name,
                source = PlaylistRef(RulesProvider.SERVICE, draft.id, draft.name), target = PlaylistRef(provider.id, null, draft.name),
                mirrorRemovals = provider.canRemoveTracks, archive = !provider.canRemoveTracks, keepOrder = moves,
            ),
        )
        RulesProvider.save(env, draft)
        env.store.upsertJob(job)
        env.log("tools", "${job.name}: made from the Liked songs of ${draft.from.size} services, by the day of the like (${Timing.describe(job)})")
        return job
    }

    /** As [said], of [likesByDate]. */
    fun likesSaid(env: Env, job: SyncJob, timing: String): String =
        env.text("likes_date_done", job.name, RulesProvider.list(env, job.source.playlistId.orEmpty())?.from?.size ?: 0, timing, env.text("rules_label"))

    /** What was done and where it is changed, in one sentence. [timing]: how often, in the user's words. */
    fun said(env: Env, job: SyncJob, timing: String): String =
        env.text("merge_keep_done", job.name, RulesProvider.list(env, job.source.playlistId.orEmpty())?.from?.size ?: 0, timing, env.text("rules_label"))
}
