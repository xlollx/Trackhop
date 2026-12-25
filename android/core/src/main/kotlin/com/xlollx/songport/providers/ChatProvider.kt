package com.xlollx.songport.providers

import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env

/**
 * The songs written in the user's own Telegram chats ([MusicChats]) as a source of syncs: the playlist id
 * is the chat's notification channel. The list is kept here, since Telegram gives a message once and
 * forgets it in a day; a run first asks the bot for what is new, and goes on with what it has when
 * Telegram does not answer (its report says so).
 *
 * A song that came with a link keeps it in its id ("spotify|4uLU…"): a sync into that service adds that
 * very song, without a search.
 */
object ChatProvider : MusicProvider {
    const val SERVICE = "chat"

    override val serviceId = SERVICE
    override val displayName = "Telegram chat"
    override val brandColor = 0xFF26A5E4
    override val noteName = "chat_note"
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1
    override val worksOutItsList = true

    override fun label(ctx: Env): String = ctx.text("chat_label")
    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    override suspend fun playlists(ctx: Env): List<Playlist> = MusicChats.all(ctx).map { Playlist(it.channel, MusicChats.name(ctx, it)) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = Playlist(playlistId, MusicChats.name(ctx, known(ctx, playlistId)))
    private fun known(ctx: Env, id: String) = MusicChats.get(ctx, id) ?: throw ProviderException(ctx.text("chat_error_gone"), code = 404)

    /** The songs handed to a run, with the chat they are of. */
    private class Given(val chat: String, val songs: List<Track>) : AbstractList<Track>() {
        override val size: Int get() = songs.size
        override fun get(index: Int): Track = songs[index]
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        known(ctx, playlistId)
        MusicChats.poll(ctx)
        return Given(playlistId, MusicChats.given(ctx, playlistId))
    }

    override fun readNotes(ctx: Env, listed: List<Track>): List<String> =
        listOfNotNull((listed as? Given)?.let { g -> MusicChats.get(ctx, g.chat) }?.let { MusicChats.state(ctx, it).problem }?.let { MusicChats.words(ctx, it) })

    override fun trackUrl(ctx: Env, trackId: String): String? =
        RulesProvider.origin(trackId)?.takeIf { it.first != SERVICE }?.let { (service, id) -> com.xlollx.songport.sync.TrackLinks.url(service, id) }

    /** Never a destination. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", label(ctx)))
}
