package com.xlollx.songport.providers

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import com.xlollx.songport.sync.answeredShort
import java.util.concurrent.ConcurrentHashMap

/**
 * The playlists by rules ([RuleList], kept in the settings) as a source of syncs: the playlist id is
 * the list's. Read again at every run, so the target follows as the lists behind it change.
 *
 * What protects the target: a list behind the rules that cannot be read fails the run, before
 * anything is written; one read short holds the removals back ([leftOut]), and one read short among
 * the lists taken away stops the run, for the songs it hides would be added; the songs the rules could
 * not judge are named, and stay on the target if they are there ([undecided]); a result much shorter
 * than the target is asked about before anything goes ([worksOutItsList]).
 *
 * A song keeps the service it comes from in its id ("spotify|4uLU…", [origin]): two services may give
 * one number to two songs. [SyncEngine] uses it to add a song to its own service without a search.
 */
object RulesProvider : MusicProvider {
    const val SERVICE = "rules"

    override val serviceId = SERVICE
    override val displayName = "Rules"
    override val brandColor = 0xFF5E35B1
    override val noteName = "rules_note"
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1
    override val worksOutItsList = true

    override fun label(ctx: Env): String = ctx.text("rules_label")
    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    fun lists(ctx: Env): List<RuleList> = ctx.store.data.settings.ruleLists
    fun list(ctx: Env, id: String): RuleList? = lists(ctx).firstOrNull { it.id == id }

    override suspend fun playlists(ctx: Env): List<Playlist> = lists(ctx).map { Playlist(it.id, it.name) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = Playlist(playlistId, known(ctx, playlistId).name)
    private fun known(ctx: Env, id: String): RuleList = list(ctx, id) ?: throw ProviderException(ctx.text("rules_error_gone"), code = 404)

    // ------------------------------------------------------------------ keeping them

    /** Saves [list], a new one or over the one with its id; throws what is wrong with it in plain words. */
    fun save(ctx: Env, list: RuleList): RuleList {
        val clean = list.clean()
        clean.problem()?.let { throw ProviderException(ctx.text(it)) }
        if (reaches(ctx, clean, clean.id)) throw ProviderException(ctx.text("rules_error_loop"))
        ctx.store.updateSettings { s -> s.copy(ruleLists = if (s.ruleLists.any { it.id == clean.id }) s.ruleLists.map { if (it.id == clean.id) clean else it } else s.ruleLists + clean) }
        return clean
    }

    /** What reads [id]: the syncs and the other lists by rules, by name. */
    fun usedBy(ctx: Env, id: String): List<String> =
        ctx.store.data.jobs.filter { it.source.provider == SERVICE && it.source.playlistId == id }.map { it.name } +
            lists(ctx).filter { l -> l.id != id && l.lists.any { it.provider == SERVICE && it.playlistId == id } }.map { it.name }

    /** Deletes the list [id]; false when there is none. One in use stays: its syncs would only fail. */
    fun delete(ctx: Env, id: String): Boolean {
        if (list(ctx, id) == null) return false
        usedBy(ctx, id).takeIf { it.isNotEmpty() }?.let { throw ProviderException(ctx.text("rules_error_used", it.joinToString(", "))) }
        ctx.store.updateSettings { s -> s.copy(ruleLists = s.ruleLists.filter { it.id != id }) }
        return true
    }

    /** [list] reads [id], itself or through another list by rules. */
    private fun reaches(ctx: Env, list: RuleList, id: String, seen: Set<String> = emptySet()): Boolean = list.lists.any { i ->
        i.provider == SERVICE && (i.playlistId == id || (i.playlistId !in seen && list(ctx, i.playlistId)?.let { reaches(ctx, it, id, seen + i.playlistId) } == true))
    }

    /** The playlists behind [playlistId], those of the lists by rules it reads included. */
    override fun readsFrom(ctx: Env, playlistId: String): List<PlaylistRef> {
        val seen = HashSet<String>()
        fun of(id: String): List<PlaylistRef> = if (!seen.add(id)) emptyList() else list(ctx, id)?.lists.orEmpty().flatMap {
            if (it.provider == SERVICE) of(it.playlistId) else listOf(PlaylistRef(it.provider, it.playlistId, it.name))
        }
        return of(playlistId)
    }

    // ------------------------------------------------------------------ reading

    /** One list behind the rules as it was read: [count] songs, [short] more that the service counts and did not give. */
    data class Read(val input: RuleInput, val count: Int, val short: Int)

    /** What the rules give now: [result], from the lists [read]. */
    data class Outcome(val result: RuleList.Result, val read: List<Read>) {
        val short: Int get() = read.sumOf { it.short }
    }

    /** By list id, what the last reading found, for the engine's questions after it ([leftOut], [undecided], [readNotes]). */
    private val last = ConcurrentHashMap<String, Outcome>()

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        last.remove(playlistId)
        val out = evaluate(ctx, known(ctx, playlistId))
        last[playlistId] = out
        return out.result.tracks
    }

    override fun leftOut(playlistId: String): Int = last[playlistId]?.short ?: 0
    override fun undecided(playlistId: String): List<Track> = last[playlistId]?.result?.unjudged.orEmpty().map { it.track }

    override fun readNotes(ctx: Env, playlistId: String): List<String> {
        val list = list(ctx, playlistId) ?: return emptyList()
        return listOfNotNull(unjudgedNote(ctx, list, last[playlistId]?.result ?: return emptyList()))
    }

    /** "12 songs left out: … (no year: 9, no genre: 3)", the first of them by name; null when every song could be judged. */
    fun unjudgedNote(ctx: Env, list: RuleList, result: RuleList.Result): String? {
        if (result.unjudged.isEmpty()) return null
        val why = RuleList.Missing.entries.mapNotNull { m ->
            result.unjudged.count { m in it.missing }.takeIf { it > 0 }?.let { ctx.text("rules_missing_" + m.name.lowercase(), it) }
        }.joinToString(", ")
        val first = result.unjudged.take(5).joinToString("; ") { it.track.toString() } + if (result.unjudged.size > 5) "; …" else ""
        return ctx.text(if (list.keepUnjudged) "rules_note_unjudged_kept" else "rules_note_unjudged", result.unjudged.size, why, first)
    }

    /**
     * What [list] gives now, saved or not (a preview of rules still being written). Reads each list
     * behind it once. Throws, with the list's name, when one cannot be read.
     */
    suspend fun evaluate(ctx: Env, list: RuleList, now: Long = System.currentTimeMillis()): Outcome = Reading(ctx, now).of(list, setOf(list.id))

    private class Reading(val ctx: Env, val now: Long) {
        private val playlists = HashMap<String, List<Playlist>?>()
        private val done = HashMap<Pair<String, String>, Pair<List<Track>, Read>>()
        private val unjudged = ArrayList<RuleList.Unjudged>()
        private val byThen = HashMap<String, Long>()

        suspend fun of(list: RuleList, path: Set<String>): Outcome {
            val from = list.from.map { read(it, path) }
            val minus = list.minus.map { read(it, path) }
            // What a list taken away did not give would come in: better no run than the wrong songs.
            minus.firstOrNull { it.second.short > 0 }?.second?.let { r ->
                throw ProviderException(ctx.text("error_listed_short", r.input.name.ifBlank { r.input.playlistId }, r.count, r.count + r.short))
            }
            val before = unjudged.toList()
            val result = list.of(from.map { it.first }, minus.map { it.first }, now, byThen)
            // A song an inner list could not judge is not judged here either, unless another list has it.
            val there = result.tracks.mapTo(HashSet()) { it.id }
            val all = (result.unjudged + before.filter { it.track.id !in there }).distinctBy { it.track.id }
            return Outcome(result.copy(unjudged = all), (from + minus).map { it.second })
        }

        private suspend fun read(input: RuleInput, path: Set<String>): Pair<List<Track>, Read> = done.getOrPut(input.provider to input.playlistId) {
            if (input.provider == SERVICE) {
                if (input.playlistId in path) throw ProviderException(ctx.text("rules_error_loop"))
                val inner = of(known(ctx, input.playlistId), path + input.playlistId)
                unjudged += inner.result.unjudged
                return@getOrPut inner.result.tracks to Read(input, inner.result.tracks.size, inner.short)
            }
            val name = input.name.ifBlank { input.playlistId }
            val p = Providers.byId(input.provider) ?: throw ProviderException(ctx.text("rules_error_no_service", name))
            if (!p.canRead(ctx, input.playlistId)) throw ProviderException(ctx.text("error_not_connected", p.label(ctx)))
            val declared = declared(p, input.playlistId, name)
            val all = try {
                p.tracks(ctx, input.playlistId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ProviderException) {
                // The service's own words, with which of the lists it was.
                throw ProviderException("$name: ${e.message}", e, e.code)
            }
            var short = maxOf(p.leftOut(input.playlistId), if (answeredShort(declared, all.size)) declared - all.size else 0)
            if (short == 0) PlaylistHistory.record(ctx, p, input.playlistId, name, all, now)
            // Empty from one run to the next: believed once it has been so for a day (see PlaylistHistory).
            if (all.isEmpty()) short = maxOf(short, PlaylistHistory.head(ctx, p.id, input.playlistId)?.newest?.count ?: 0)
            val seen = if (all.any { it.addedAt == 0L }) PlaylistHistory.firstSeen(ctx, p.id, input.playlistId) else null
            all.filter { it.kind.isEmpty() }.map { t ->
                val id = p.id + SEPARATOR + t.id
                // No date from the service: the day Trackhop first saw it there; or, already there at the
                // first look, that day at the latest, which only answers a rule whose days begin after it.
                val added = if (t.addedAt > 0) t.addedAt else seen?.at?.get(t.id) ?: 0L
                if (added == 0L && seen?.wasThere(t.id) == true) byThen[id] = seen.since
                t.copy(id = id, itemId = null, addedAt = added)
            } to Read(input, all.size, short)
        }

        /** What the service counts in the playlist (-1: not said). Throws when it is no longer there. */
        private suspend fun declared(p: MusicProvider, playlistId: String, name: String): Int {
            if (playlistId == MusicProvider.LIKED_ID) return runCatching { p.likedCount(ctx) }.getOrNull()?.let { it.total - it.skipped.size } ?: -1
            if (MusicProvider.isLibrary(playlistId)) return -1
            val all = playlists.getOrPut(p.id) { runCatching { p.playlists(ctx) }.getOrNull() } ?: return -1
            all.firstOrNull { it.id == playlistId }?.let { return it.trackCount }
            if (p.requiresAuth && runCatching { p.playlistInfo(ctx, playlistId) }.isSuccess) return -1
            throw ProviderException(ctx.text("error_source_gone", name, p.label(ctx)))
        }
    }

    // ------------------------------------------------------------------ the songs' own services

    private const val SEPARATOR = '|'

    /** The connector and the id a song of these lists has there. */
    fun origin(trackId: String): Pair<String, String>? =
        trackId.indexOf(SEPARATOR).takeIf { it > 0 }?.let { trackId.substring(0, it) to trackId.substring(it + 1) }

    override fun trackUrl(ctx: Env, trackId: String): String? = origin(trackId)?.let { (p, id) -> Providers.byId(p)?.trackUrl(ctx, id) }

    /**
     * The versions of all the lists behind [playlistId] with the rules as they are, where every service
     * gives one: unchanged, a scheduled run has nothing to read. A rule on the days changes with the day.
     */
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? {
        val list = list(ctx, playlistId) ?: return null
        val behind = readsFrom(ctx, playlistId).distinct()
        val versions = behind.map { r -> (Providers.byId(r.provider) ?: return null).playlistVersion(ctx, r.playlistId ?: return null) ?: return null }
        val rules = HashSet<String>()
        fun collect(l: RuleList): List<RuleList> = if (!rules.add(l.id)) emptyList() else listOf(l) + l.lists.filter { it.provider == SERVICE }.mapNotNull { list(ctx, it.playlistId) }.flatMap(::collect)
        val all = collect(list)
        val day = if (all.any { it.addedDays > 0 }) java.time.LocalDate.now().toString() else ""
        return (all.map { it.toString() } + versions + day).joinToString("\n").hashCode().toString(16) + "|" + versions.size
    }

    /** Never a destination. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", label(ctx)))
}
