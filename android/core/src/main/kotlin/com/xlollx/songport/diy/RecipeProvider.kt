package com.xlollx.songport.diy

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.answeredShort
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * A do-it-yourself service as what a sync reads from: its playlists whole or not at all, nothing ever written, and nothing taken off
 * a target for it without the user ([removalsAsk]).
 */
internal class RecipeProvider(private val number: Int, private val services: DiyServices) : MusicProvider {
    override val serviceId = DiyServices.id(number)
    override val displayName: String get() = services.name(number)
    override val brandColor = 0xFF607D8B
    override val noteName = "diy_note"
    override val experimental = true
    override val experimentalNoteName = "diy_note"
    override val unofficial = true
    override val supportsMultipleAccounts = false
    override val supportsLikedSongs: Boolean get() = services.recipe(number)?.liked != null
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1
    override val removalsAsk = true

    override fun isConfigured(ctx: Env) = services.recipe(number) != null || services.received(number)
    override fun isConnected(ctx: Env) = services.signedIn(number)
    /** Always asked: [tracks] says why it cannot be read, which "not connected" would not. */
    override fun canRead(ctx: Env, playlistId: String) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = services.signOut(number)

    /** The playlists' rows as last read, with when: what a playlist's own request needs of them, and the count to hold its songs to. */
    @Volatile private var rows: Pair<Long, List<RecipeRow>>? = null
    private val missing = ConcurrentHashMap<String, Int>()

    override suspend fun playlists(ctx: Env): List<Playlist> = read(ctx).map(::playlist)

    private suspend fun read(ctx: Env): List<RecipeRow> = asked(ctx) { playlists() }.rows.distinctBy { it[RowField.ID] }.also { rows = services.now() to it }

    private suspend fun rowOf(ctx: Env, playlistId: String): RecipeRow? {
        rows?.takeIf { (at, _) -> services.now() - at in 0..ROWS_LAST_MS }?.second?.firstOrNull { it[RowField.ID] == playlistId }?.let { return it }
        return read(ctx).firstOrNull { it[RowField.ID] == playlistId }
    }

    /** One that is not listed is gone: all of the user's are. */
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = rowOf(ctx, playlistId)?.let(::playlist) ?: throw gone(ctx)

    private fun gone(ctx: Env) = ProviderException(ctx.text("diy_playlist_gone", label(ctx)), code = 404)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val likes = playlistId == MusicProvider.LIKED_ID
        val row = if (likes) null else rowOf(ctx, playlistId) ?: throw gone(ctx)
        val l = asked(ctx) { if (likes) liked() else tracks(row!!.values.mapValues { it.value.first() }, RecipeRunner.count(row[RowField.COUNT])) }
        // A couple of songs fewer than the site counts is any playlist; more is a page that did not come.
        missing[playlistId] = if (l.total != null && answeredShort(l.total, l.rows.size)) l.missing else l.unreadable
        return l.rows.map(::track)
    }

    override fun leftOut(playlistId: String): Int = missing[playlistId] ?: 0

    private fun playlist(r: RecipeRow) = Playlist(r[RowField.ID]!!, r[RowField.NAME]!!, trackCount = RecipeRunner.count(r[RowField.COUNT]) ?: -1, ownedByMe = false)

    private fun track(r: RecipeRow): Track {
        val artists = r.values[RowField.ARTISTS].orEmpty()
        val t = Track(
            id = r[RowField.ID]!!, title = r[RowField.TITLE]!!, artists = (if (artists.size == 1) CsvCodec.splitArtists(artists[0]) else artists).distinct(), album = r[RowField.ALBUM].orEmpty(),
            durationMs = length(r), isrc = r[RowField.ISRC]?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf(ISRC::matches), itemId = r[RowField.ENTRY],
        )
        return if (artists.size == 1) CsvCodec.credited(t, artists[0]) else t
    }

    private fun length(r: RecipeRow): Long {
        fun number(f: RowField) = r[f]?.takeIf(DECIMAL::matches)?.toDoubleOrNull()
        val ms = number(RowField.DURATION_MS)?.toLong() ?: number(RowField.DURATION_SEC)?.let { (it * 1000).toLong() }
            ?: r[RowField.DURATION_TEXT]?.let { if (CLOCK.matches(it)) CsvCodec.parseDuration(it) else Durations.parseIso8601(it) } ?: 0
        return ms.takeIf { it in 1..LONGEST_MS } ?: 0
    }

    /** [call] on the recipe, its failure said in the user's words. No connection stays what it is: the engine waits for it. */
    private suspend fun <T> asked(ctx: Env, call: suspend RecipeRunner.() -> T): T {
        val name = label(ctx)
        val runner = services.runner(number)
            ?: throw ProviderException(ctx.text(if (services.newer(number)) "diy_newer" else if (services.received(number)) "diy_teach_first" else "diy_gone", name))
        return try {
            runner.call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RecipeException) {
            throw ProviderException(ctx.text(DiyServices.said(e.kind), name), e, if (e.kind == RecipeException.Kind.SIGN_IN) 401 else e.status)
        }
    }

    /** Never a destination. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", label(ctx)))

    private companion object {
        const val ROWS_LAST_MS = 10L * 60 * 1000
        const val LONGEST_MS = 24L * 60 * 60 * 1000
        val DECIMAL = Regex("[0-9]{1,9}(?:\\.[0-9]{1,9})?")
        val CLOCK = Regex("[0-9]{1,3}(?::[0-5]?[0-9]){1,2}")
        val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
    }
}
