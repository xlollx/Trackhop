package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.SongMarks
import kotlinx.coroutines.CancellationException

/**
 * The stars and the play counts of one home server given to the same songs of another ([SongMarks]).
 * Two steps: [plan] reads both libraries and says what would change, [write] does it. What the source
 * lacks (no stars, never played) is no reason to touch anything; what the target has already stays,
 * unless the user chooses otherwise ([Rule]). Just before each write the target is asked again, and
 * what changed since the preview is left as it is.
 */
object MarksCopy {
    /** What happens to a song that has stars or plays of its own on the target. */
    enum class Rule { KEEP, HIGHER, REPLACE }
    enum class What { STARS, PLAYS }

    data class Choice(val stars: Boolean = true, val plays: Boolean = false, val rule: Rule = Rule.KEEP)

    /** One value to write: [from] is what the target has now, [to] what the source has. */
    data class Change(val what: What, val source: Track, val target: Track, val from: Int, val to: Int) {
        val album: Boolean get() = target.kind == Track.KIND_ALBUM
    }

    /**
     * [same]: values already equal; [kept]: the target's own, left by the rule; [missing]: rated or played on the
     * source, not on the target; [unsure]: something like it is there, not surely the same. The last two are not written.
     */
    class Plan(val from: String, val to: String, val choice: Choice, val changes: List<Change>, val same: Int, val kept: Int, val missing: List<Track>, val unsure: List<Pair<Track, Track>>)

    /** [moved]: changed on the target after the preview, left as they are. */
    class Done(val written: Int, val moved: Int, val failed: Int, val why: String?)

    /** The connected servers whose stars or plays can be read. */
    fun sources(env: Env, connectors: List<MusicProvider>): List<MusicProvider> = connectors.filter { SongMarks.of(it) != null && connected(env, it) }
    /** Those that let an app set either. */
    fun targets(env: Env, connectors: List<MusicProvider>): List<MusicProvider> = connectors.filter { p -> SongMarks.of(p)?.let { it.setsStars || it.setsPlays } == true && connected(env, p) }
    /** Whether there is a pair to copy between: what shows the tool. */
    fun offered(env: Env, connectors: List<MusicProvider>): Boolean = targets(env, connectors).let { t -> t.isNotEmpty() && (sources(env, connectors) + t).distinctBy { it.id }.size > 1 }

    /** Where it starts from when nobody chose: the first server that has another one to write to. */
    fun first(sources: List<MusicProvider>, targets: List<MusicProvider>): MusicProvider? = sources.firstOrNull { s -> targets.any { it.id != s.id } }

    private fun connected(env: Env, p: MusicProvider) = runCatching { p.isConnected(env) }.getOrDefault(false)

    suspend fun plan(env: Env, src: MusicProvider, dst: MusicProvider, choice: Choice, onProgress: (MusicProvider, Int) -> Unit = { _, _ -> }): Plan {
        val a = SongMarks.of(src) ?: throw ProviderException("${src.displayName}: no stars nor plays to read")
        val b = SongMarks.of(dst) ?: throw ProviderException("${dst.displayName}: no stars nor plays to set")
        require(src.id != dst.id) { "the two servers are the same" }
        val whats = What.entries.filter { if (it == What.STARS) choice.stars && b.setsStars else choice.plays && b.setsPlays }
        if (whats.isEmpty()) throw ProviderException(env.text("marks_no_plays", dst.label(env)))
        val songs = a.markedSongs(env) { onProgress(src, it) }
        if (songs.isEmpty()) throw ProviderException(env.text("marks_empty", src.label(env)))
        val there = b.markedSongs(env) { onProgress(dst, it) }
        if (there.isEmpty()) throw ProviderException(env.text("marks_empty", dst.label(env)))
        val out = Sums(choice.rule)
        out.compare(songs, there, whats)
        if (What.STARS in whats) {
            val albums = a.markedAlbums(env)
            if (albums.any { it.stars > 0 }) out.compare(albums, b.markedAlbums(env), listOf(What.STARS))
        }
        env.log("marks", "${src.id} to ${dst.id}: ${out.changes.size} to write, ${out.same} the same, ${out.kept} kept, ${out.missing.size} not found, ${out.unsure.size} unsure")
        return Plan(src.id, dst.id, choice, out.changes, out.same, out.kept, out.missing, out.unsure)
    }

    private fun SongMarks.Marked.value(w: What) = if (w == What.STARS) stars else plays

    private class Sums(val rule: Rule) {
        val changes = ArrayList<Change>(); val missing = ArrayList<Track>(); val unsure = ArrayList<Pair<Track, Track>>()
        var same = 0; var kept = 0

        fun compare(source: List<SongMarks.Marked>, target: List<SongMarks.Marked>, whats: List<What>) {
            val wanted = source.filter { m -> whats.any { m.value(it) > 0 } }
            if (wanted.isEmpty()) return
            val index = Matcher.TrackIndex(target.map { it.track })
            val byId = target.associateBy { it.track.id }
            val byMbid = HashMap<String, Track>().also { m -> target.forEach { t -> t.track.mbids.forEach { m.putIfAbsent(it, t.track) } } }
            // Two copies on the source can be one song on the target: it takes the higher of the two.
            val best = LinkedHashMap<Pair<What, String>, Pair<SongMarks.Marked, Int>>()
            for (m in wanted) {
                val hit = index.best(m.track, Matcher.REVIEW_THRESHOLD, Matcher.SERVER_POLICY) ?: m.track.mbids.firstNotNullOfOrNull { byMbid[it] }
                if (hit == null) {
                    val near = index.best(m.track, Matcher.DEFAULT_THRESHOLD, Matcher.SERVER_POLICY)
                    if (near == null) missing += m.track else unsure += m.track to near
                    continue
                }
                for (w in whats) m.value(w).takeIf { it > 0 }?.let { v -> (w to hit.id).let { k -> if ((best[k]?.second ?: 0) < v) best[k] = m to v } }
            }
            for ((k, v) in best) {
                val (what, id) = k
                val now = byId.getValue(id)
                val has = now.value(what)
                when {
                    has == v.second -> same++
                    has > 0 && (rule == Rule.KEEP || (rule == Rule.HIGHER && has > v.second)) -> kept++
                    else -> changes += Change(what, v.first.track, now.track, has, v.second)
                }
            }
        }
    }

    /** Writes [plan]'s changes to [dst]. A value the server refuses is counted, never the end of it, unless the first ones all are. */
    suspend fun write(env: Env, dst: MusicProvider, plan: Plan, onProgress: (Int, Int) -> Unit = { _, _ -> }): Done {
        val b = SongMarks.of(dst) ?: throw ProviderException("${dst.displayName}: no stars nor plays to set")
        require(dst.id == plan.to) { "not the server of the preview" }
        var written = 0; var moved = 0; var failed = 0
        var why: String? = null
        for ((i, c) in plan.changes.withIndex()) {
            onProgress(i, plan.changes.size)
            if (failed >= GIVE_UP && written == 0 && moved == 0) { failed += plan.changes.size - i; break }
            try {
                if (b.marked(env, c.target.id, c.album).value(c.what) != c.from) { moved++; continue }
                if (c.what == What.STARS) b.markStars(env, c.target.id, c.to) else b.markPlays(env, c.target.id, c.to)
                written++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                if (why == null) why = e.message ?: e.javaClass.simpleName
            }
        }
        env.log("marks", "${plan.to}: $written written, $moved changed meanwhile, $failed not written${why?.let { " (${it.take(200)})" }.orEmpty()}")
        return Done(written, moved, failed, why)
    }

    private const val GIVE_UP = 5
}
