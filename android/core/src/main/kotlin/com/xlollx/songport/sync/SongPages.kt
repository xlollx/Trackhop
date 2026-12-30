package com.xlollx.songport.sync

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedProvider

/**
 * Where a song is opened on a service, to hear it before it is matched by hand (#266): its own page,
 * else the service's search for it, the one the review's "Open in" already opens on the target.
 * Built from what is known, no request.
 */
object SongPages {
    /** [exact]: the song's own page; else a search for it by name. */
    data class Page(val url: String, val service: String, val exact: Boolean)

    /** Null where there is neither: files, a personal server without a web search, a song known by its id alone. */
    fun of(env: Env, p: MusicProvider?, t: Track): Page? {
        if (p == null || OwnFiles.isOwn(t.id)) return null
        // A list made by rules, or from a chat: the song is where it was read, or linked to.
        if (p === RulesProvider || p === ChatProvider) return RulesProvider.origin(t.id)?.let { (id, there) -> of(env, Providers.byId(id), t.copy(id = there)) }
        // An album's or an artist's id would open some other song.
        val own = if (t.kind.isEmpty() && t.id.isNotBlank()) p.trackUrl(env, t.id) else null
        return own?.let { Page(it, p.displayName, exact = true) } ?: search(env, p, t)
    }

    /** The song [t] of [job]'s source. A multi sync's hub has ids of its own: the song is searched on the service the group's songs come from. */
    fun ofSource(env: Env, job: SyncJob, t: Track): Page? {
        if (job.source.provider != SharedProvider.ID) return of(env, Providers.byId(job.source.provider), t)
        return Nway.sourceOf(env.store.data, job)?.let { Providers.byId(it) }?.let { search(env, it, t) }
    }

    private fun search(env: Env, p: MusicProvider, t: Track): Page? =
        listOf(t.artistLine, t.title).filter { it.isNotBlank() }.joinToString(" ").takeIf { t.title.isNotBlank() }
            ?.let { p.webSearchUrl(env, it) }?.let { Page(it, p.displayName, exact = false) }
}
