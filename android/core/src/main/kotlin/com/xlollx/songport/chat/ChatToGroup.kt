package com.xlollx.songport.chat

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedProvider
import java.util.UUID

/**
 * A Telegram chat that feeds a shared playlist: what is written there goes to the member's own playlist of
 * the group (its service finds the right recording, as for any other song of a chat), and from there, at
 * once, to the group. Three things that exist already, put in a row: the chat's sync, the member's
 * playlist, the group's sync. A curator's, since only a curator's songs reach the others; whoever writes in
 * the chat adds for the whole group, and nothing is ever removed from there.
 */
object ChatToGroup {
    /** The member's own playlist of [group], where the chat's songs go. Null before the group's first sync has made it. */
    fun playlist(env: Env, group: SharedGroup): PlaylistRef? = env.store.job(group.jobId)?.target?.takeIf { !it.playlistId.isNullOrBlank() }

    /** Whether this member can: a curator, of a group with other people, whose playlist is there. */
    fun can(env: Env, group: SharedGroup): Boolean =
        group.transport != Invite.LOCAL && playlist(env, group) != null && SharedGroups.role(group, SharedGroups.load(env, group.id)) == SharedGroups.Role.CURATOR

    /** The chats whose songs go to [group] now. */
    fun chats(env: Env, group: SharedGroup): List<MusicChat> {
        val to = playlist(env, group) ?: return emptyList()
        return MusicChats.all(env).filter { c -> MusicChats.syncs(env, c.channel).any { same(it.target, to) } }
    }

    /** The songs of the chat [channel] go to [group] from now on. Asked for twice, one sync. */
    fun link(env: Env, channel: String, group: SharedGroup): SyncJob {
        val chat = MusicChats.get(env, channel) ?: throw ProviderException(env.text("chat_error_gone"))
        val to = playlist(env, group) ?: throw ProviderException(env.text("shared_error_gone"))
        if (!can(env, group)) throw ProviderException(env.text("chat_group_only_curator"))
        MusicChats.syncs(env, channel).firstOrNull { same(it.target, to) }?.let { old ->
            return if (old.enabled) old else old.copy(enabled = true).also { env.store.upsertJob(it) }
        }
        val name = MusicChats.name(env, chat)
        // Started by the songs themselves as they come, and additions only: as the chat page's own "Choose the playlist".
        val job = SyncJob(
            id = UUID.randomUUID().toString(), name = "$name → ${group.name}", source = PlaylistRef(ChatProvider.SERVICE, channel, name), target = to,
            schedule = Schedule.MANUAL, mirrorRemovals = false,
        )
        env.store.upsertJob(job)
        if (!chat.listen) MusicChats.save(env, chat.copy(listen = true))
        env.log("chat", "${group.name}: a chat's songs go to it")
        return job
    }

    /**
     * After [job] has brought a chat's songs into the member's playlist of a group: the sync that takes that
     * playlist into the group, to run now. Without it they would wait for its usual run, up to six hours.
     */
    fun onward(env: Env, job: SyncJob, report: SyncReport): List<SyncJob> {
        if (job.source.provider != ChatProvider.SERVICE || report.added == 0) return emptyList()
        val d = env.store.data
        val multi = Nway.memberJobIds(d)
        return d.jobs.filter { it.enabled && it.id !in multi && it.target.provider == SharedProvider.ID && same(it.source, job.target) }
    }

    private fun same(a: PlaylistRef, b: PlaylistRef) = a.provider == b.provider && a.playlistId == b.playlistId
}
