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
import com.xlollx.songport.sync.SongDates
import com.xlollx.songport.sync.TargetLocks
import com.xlollx.songport.sync.WholeListing

/**
 * The playlists by rules ([RuleList], kept in the settings) as a source of syncs: the playlist id is
 * the list's. Read again at every run, so the target follows as the lists behind it change.
 *
 * What protects the target: a list behind the rules that cannot be read, or is not read whole
 * ([WholeListing]), fails the run before anything is written, so nothing is added and nothing removed,
 * and the run says which list it was; one that is suddenly empty is believed only when it is so a day later
 * ([believed]); the songs the rules could not judge are named, and stay on the target if they are there
 * ([undecided]); a result much shorter than the target is asked about before anything goes ([worksOutItsList]).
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
        SongDates.tidy(ctx, lists(ctx).flatMapTo(HashSet()) { l -> l.lists.map { it.provider to it.playlistId } })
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

    /**
     * Why [job], from a playlist by rules, would feed itself at every run, in words; null when it would not:
     * the rules read its own target (by whichever route to the service), or a list that another sync, or a
     * chain of them, fills from that target.
     */
    fun circle(ctx: Env, job: com.xlollx.songport.model.SyncJob): String? {
        val target = TargetLocks.key(job.target) ?: return null
        fun sources(j: com.xlollx.songport.model.SyncJob) = if (j.source.provider == SERVICE) readsFrom(ctx, j.source.playlistId.orEmpty()) else listOf(j.source)
        val inputs = sources(job).associateBy { TargetLocks.key(it) }
        inputs[target]?.let { return ctx.text("rules_error_target_inside", job.target.playlistName.ifBlank { it.playlistName.ifBlank { job.target.playlistId.orEmpty() } }) }
        val others = ctx.store.data.syncs.filter { it.id != job.id && it.enabled }
        val filled = hashSetOf(target)
        var grew = true
        while (grew) {
            grew = false
            for (j in others) {
                val to = TargetLocks.key(j.target) ?: continue
                if (to in filled || sources(j).none { TargetLocks.key(it) in filled }) continue
                inputs[to]?.let { return ctx.text("rules_error_chain", it.playlistName.ifBlank { it.playlistId.orEmpty() }, j.name) }
                filled += to
                grew = true
            }
        }
        return null
    }

    // ------------------------------------------------------------------ reading

    /** One list behind the rules as it was read: [count] songs. */
    data class Read(val input: RuleInput, val count: Int)

    /** A list whose service gives no dates: the songs there at the first look, [since], can be judged by a rule on the days only from [from]. */
    data class Watched(val input: RuleInput, val since: Long, val from: Long)

    /** What the rules give now: [result], from the lists [read]. */
    data class Outcome(val list: RuleList, val result: RuleList.Result, val read: List<Read>, val watched: List<Watched>)

    /** The songs handed to a run, with what the engine asks about them afterwards: its own, whoever else reads the same rules meanwhile. */
    private class Given(val outcome: Outcome) : AbstractList<Track>() {
        override val size: Int get() = outcome.result.tracks.size
        override fun get(index: Int): Track = outcome.result.tracks[index]
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = Given(evaluate(ctx, known(ctx, playlistId), keep = true))

    /** Of rules over Liked songs only ([RuleList.byLikes]): their days are the likes'. */
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>): Map<String, Long> =
        if (list(ctx, playlistId)?.byLikes == true) tracks.filter { it.addedAt > 0 }.associate { it.id to it.addedAt } else emptyMap()

    override fun undecided(listed: List<Track>): List<Track> = (listed as? Given)?.outcome?.result?.unjudged.orEmpty().map { it.track }
    override fun readNotes(ctx: Env, listed: List<Track>): List<String> = (listed as? Given)?.outcome?.let { notes(ctx, it) }.orEmpty()

    /** What to say beside the songs: those that could not be judged, and why the dates of a list cannot tell yet. */
    fun notes(ctx: Env, o: Outcome): List<String> {
        fun day(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        return listOfNotNull(unjudgedNote(ctx, o.list, o.result)) + o.watched.map { ctx.text("rules_note_watched", it.input.name.ifBlank { it.input.playlistId }, day(it.since), day(it.from)) }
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
     * behind it once. Throws, with the list's name, when one cannot be read, or not whole. [keep]: a run, which
     * writes down what it read (the versions, the first dates, the sizes); a preview leaves no trace.
     */
    suspend fun evaluate(ctx: Env, list: RuleList, now: Long = System.currentTimeMillis(), keep: Boolean = false): Outcome =
        Reading(ctx, now, keep, asksDates(ctx, list, HashSet())).of(list, setOf(list.id))

    /** Whether these rules, or those of a list they read, ask when a song was added. */
    private fun asksDates(ctx: Env, l: RuleList, seen: MutableSet<String>): Boolean = l.addedDays > 0 || l.order == RuleList.Order.ADDED_NEW || l.order == RuleList.Order.ADDED_OLD ||
        l.lists.any { it.provider == SERVICE && seen.add(it.playlistId) && list(ctx, it.playlistId)?.let { x -> asksDates(ctx, x, seen) } == true }

    /** The sizes the lists behind the rules had at the last run, by themselves: the versions may be turned off. */
    private const val SIZES = "rule_list_sizes"
    /** From this many songs, a list taken away that lost more than half of them at once is held suspect too. */
    private const val SHRINK_MIN = 20

    /** How many songs [input] had at the last run, and since when it reads empty (0: it does not); of rules just made, as the time machine knows it. */
    private fun lastSize(ctx: Env, input: RuleInput): Pair<Int, Long> =
        ctx.keyValues(SIZES)[input.provider + SEPARATOR + input.playlistId]?.split('|')?.let { (it[0].toIntOrNull() ?: 0) to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
            ?: ((PlaylistHistory.head(ctx, input.provider, input.playlistId)?.newest?.count ?: 0) to 0L)

    /**
     * 0 when [size] songs is what [input] has; else how many it had, because it is suddenly empty, or, for
     * a list taken away ([minus]), less than half: every song it held would come in. Believed once it has
     * been so for a day.
     */
    private fun believed(ctx: Env, input: RuleInput, size: Int, minus: Boolean, now: Long, keep: Boolean): Int {
        val kv = ctx.keyValues(SIZES)
        val key = input.provider + SEPARATOR + input.playlistId
        val (had, since) = lastSize(ctx, input)
        fun write(n: Int, at: Long) { if (keep) "$n|$at".let { if (kv[key] != it) kv[key] = it } }
        if (had == 0 || (size > 0 && !(minus && had >= SHRINK_MIN && size * 2 < had))) return 0.also { write(size, 0) }
        if (since > 0 && now - since >= PlaylistHistory.EMPTY_BELIEVED_MS) return 0.also { write(size, 0) }
        if (since == 0L) write(had, now)
        return had
    }

    private class Reading(val ctx: Env, val now: Long, val keep: Boolean, val dates: Boolean) {
        private val playlists = HashMap<String, List<Playlist>?>()
        private val done = HashMap<Pair<String, String>, Pair<List<Track>, Read>>()
        private val unjudged = ArrayList<RuleList.Unjudged>()
        private val byThen = HashMap<String, Long>()
        /** By list, the first look at one whose service gives no dates. */
        private val looked = LinkedHashMap<RuleInput, Long>()

        suspend fun of(list: RuleList, path: Set<String>): Outcome {
            val from = list.from.map { i -> read(i, path, false).let { r -> if (list.byLikes) likedDays(i, r.first) to r.second else r } }
            val minus = list.minus.map { read(it, path, true) }
            val before = unjudged.toList()
            val result = list.of(from.map { it.first }, minus.map { it.first }, now, byThen)
            // A song an inner list could not judge is not judged here either, unless another list has it.
            val there = result.tracks.mapTo(HashSet()) { it.id }
            val all = (result.unjudged + before.filter { it.track.id !in there }).distinctBy { it.track.id }
            val days = list.addedDays * 24 * 60 * 60_000L
            val watched = if (days == 0L) emptyList() else looked.filterValues { it >= list.since(now) }.map { (input, since) -> Watched(input, since, since + days) }
            return Outcome(list, result.copy(unjudged = all), (from + minus).map { it.second }, watched)
        }

        /**
         * [songs] of Liked songs with the day each was liked: what a service says of another moment (a media server's
         * files have the day they came) is not one, and then it is the day Trackhop first saw the like, or none.
         */
        private fun likedDays(input: RuleInput, songs: List<Track>): List<Track> {
            val p = Providers.byId(input.provider) ?: return songs
            val own = songs.map { it.copy(id = it.id.substringAfter(SEPARATOR)) }
            val days = p.likeDates(ctx, input.playlistId, own)
            if (own.all { it.id in days }) return songs
            val book = SongDates.of(ctx, p.id, input.playlistId, own, now, keep)
            return songs.mapIndexed { i, t -> t.copy(addedAt = days[own[i].id] ?: book.added(own[i])) }
        }

        /** Not whole: the songs it hides would be taken off, or, from a list taken away, come in. Better no run than the wrong songs. */
        private fun short(input: RuleInput, got: Int, of: Int): Nothing =
            throw ProviderException(ctx.text("rules_error_short", input.name.ifBlank { input.playlistId }, got, of))

        private suspend fun read(input: RuleInput, path: Set<String>, minus: Boolean): Pair<List<Track>, Read> = done.getOrPut(input.provider to input.playlistId) {
            if (input.provider == SERVICE) {
                if (input.playlistId in path) throw ProviderException(ctx.text("rules_error_loop"))
                val inner = of(known(ctx, input.playlistId), path + input.playlistId)
                unjudged += inner.result.unjudged
                return@getOrPut inner.result.tracks to Read(input, inner.result.tracks.size)
            }
            val name = input.name.ifBlank { input.playlistId }
            val p = Providers.byId(input.provider) ?: throw ProviderException(ctx.text("rules_error_no_service", name))
            if (!p.canRead(ctx, input.playlistId)) throw ProviderException(ctx.text("error_not_connected", p.label(ctx)))
            val got = try {
                WholeListing.read(ctx, p, input.playlistId, if (p is LocalFilesProvider) 0 else lastSize(ctx, input).first) { playlists.getOrPut(p.id) { runCatching { p.playlists(ctx) }.getOrNull() } }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ProviderException) {
                // The service's own words, with which of the lists it was.
                throw ProviderException("$name: ${e.message}", e, e.code)
            }
            if (got.gone) throw ProviderException(ctx.text("error_source_gone", name, p.label(ctx)))
            if (got.shortOf > 0) short(input, got.tracks.size, got.shortOf)
            val all = got.tracks
            // A File playlist is on this device: what it holds is what it holds.
            if (p !is LocalFilesProvider) believed(ctx, input, all.size, minus, now, keep).let { had -> if (had > 0) short(input, all.size, had) }
            if (keep) PlaylistHistory.record(ctx, p, input.playlistId, name, all, now, own = got.entry?.ownedByMe)
            val songs = all.filter { it.kind.isEmpty() }
            // No dates from the service: the day Trackhop first saw each song there; or, already there at
            // the first look, that day at the latest, which only answers a rule whose days begin after it.
            val book = if (dates && songs.any { it.addedAt == 0L }) SongDates.of(ctx, p.id, input.playlistId, songs, now, keep) else null
            if (book != null) looked[input] = book.since
            songs.map { t ->
                val id = p.id + SEPARATOR + t.id
                val added = if (t.addedAt > 0) t.addedAt else book?.added(t) ?: 0L
                if (added == 0L) book?.by(t)?.let { byThen[id] = it }
                t.copy(id = id, itemId = null, addedAt = added)
            } to Read(input, all.size)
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
