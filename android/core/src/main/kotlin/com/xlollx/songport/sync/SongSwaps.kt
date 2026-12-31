package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.MusicProvider.EntryProof
import com.xlollx.songport.providers.ServiceCatalog
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs

/**
 * "This is no longer your version": the service put another recording in the place of a song (a live
 * take, a remix, the clean version, now and then another song) and said nothing. Found by comparing each
 * reading of a playlist with the one before it ([PlaylistHistory]), without a request of its own, and by
 * the weekly look where the service says itself what it plays instead ([PlaylistCheck]).
 *
 * Two questions, and a wrong yes to either is worse than a swap missed:
 *  - is it another recording? The same one out again on another album is not ([sameRecording]);
 *  - was it the service? A person who takes a song out and puts another in leaves a new entry, with its
 *    own id and today's date. The service changes the song inside the entry that was there. Where a
 *    listing gives neither, nobody can tell: [UNSURE], shown and never told.
 *
 * Nothing is ever put right from here: only noted ([PlaylistNotices]).
 */
object SongSwaps {
    /** The entry the person made holds another song now. */
    const val ENTRY = "entry"
    /** The song is dated before the last reading, which did not have it. */
    const val DATE = "date"
    /** The same song of the catalogue, with another recording behind it. */
    const val SAME_ID = "id"
    /** The service says itself that it plays this one instead. */
    const val SERVICE = "service"
    /** In the same place, between the same two songs, and nothing says who did it. */
    const val UNSURE = PlaylistNotices.UNSURE

    /** Clocks that disagree a little do not make a song added just now one that was there before. */
    private const val CLOCKS_MS = 15 * 60_000L

    /**
     * Whether [now] may be the recording [was] was, which is the answer also when it cannot be told:
     * the same code, or the same title, version and artist with nearly the same length. A length within
     * a second and a half outweighs a title that only says more than it did ("Song" that became
     * "Song - Live at Wembley" on the reissue of a live album) or that was translated.
     */
    fun sameRecording(was: Track, now: Track): Boolean {
        val codes = was.isrcNorm != null && now.isrcNorm != null
        if (codes && was.isrcNorm == now.isrcNorm && Matcher.idTrusted(was, now)) return true
        // The clean version of an explicit song: the same title and length, muted words, a code of its own.
        if (codes && !was.isrcDerived && !now.isrcDerived && Matcher.explicitOf(was) == true && Matcher.explicitOf(now) == false) return false
        val lengths = was.durationMs > 0 && now.durationMs > 0
        val close = !lengths || Matcher.closeLength(was.durationMs, now.durationMs)
        val alike = lengths && abs(was.durationMs - now.durationMs) <= 1_500
        val other = versions(was).let { a -> versions(now).let { b -> (a - b) + (b - a) } }
        if (!LABELS.containsAll(other)) return false
        if (!sameSong(was, now)) return alike && !Matcher.otherArtist(was.artists, now.artists)
        return if (other.isEmpty()) close else alike
    }

    private fun versions(t: Track) = Matcher.versionMarkers(t.title) - setOf("remaster", "mono", "stereo")
    /** Words a reissue adds to the title of the same recording; "remix", "cover" or "Taylor's Version" never are. */
    private val LABELS = setOf("live", "unplugged", "acoustic", "demo", "instrumental", "acapella")

    /** The same song, whatever its version: the same title and artist. */
    fun sameSong(a: Track, b: Track): Boolean =
        Matcher.titleSimilarity(a.title, b.title) >= 0.9 && Matcher.partNumber(a.title) == Matcher.partNumber(b.title) && !Matcher.otherArtist(a.artists, b.artists)

    /**
     * What became of [before] in [now], the same playlist read later: the entries that hold another
     * recording and that nobody but the service can have changed; with [guess], also those nobody can say
     * it of. [marks] and [marksBefore]: the entries' own ids in each list's order (null: not known), where
     * [proof] is ENTRY_ID. [seenAt]: when [before] was read.
     */
    internal fun between(before: List<Track>, now: List<Track>, proof: EntryProof, marksBefore: List<String>?, marks: List<String>, seenAt: Long, guess: Boolean): List<PlaylistNotices.Pair> {
        val had = before.mapTo(HashSet()) { it.id }
        val has = now.mapTo(HashSet()) { it.id }
        val out = ArrayList<PlaylistNotices.Pair>()
        fun found(was: Track, at: Int, why: String) { if (!sameRecording(was, now[at])) out += PlaylistNotices.Pair(was, now[at], at, why) }

        if (proof == EntryProof.ENTRY_ID && marksBefore != null && marksBefore.size == before.size) {
            // An id two entries share (the same song twice in an Apple Music library) holds each of theirs.
            val held = HashMap<String, MutableList<Track>>()
            before.forEachIndexed { i, t -> if (marksBefore[i].isNotEmpty()) held.getOrPut(marksBefore[i]) { ArrayList(1) } += t }
            now.forEachIndexed { i, t -> held[marks.getOrElse(i) { "" }]?.takeIf { l -> l.none { it.id == t.id } }?.let { found(it.first(), i, ENTRY) } }
        }
        val came = now.indices.filter { now[it].id !in had }
        val gone = before.indices.filterTo(LinkedHashSet()) { before[it].id !in has }
        if (came.isNotEmpty() && gone.isNotEmpty() && proof != EntryProof.ENTRY_ID) {
            /** The entry between the same two songs, neither end of the list among them: there a song also comes and goes by itself. */
            fun place(at: Int): Int? = if (at == 0 || at == now.size - 1) null else gone.firstOrNull { g ->
                g > 0 && g < before.size - 1 && before[g - 1].id == now[at - 1].id && before[g + 1].id == now[at + 1].id
            }
            for (i in came) {
                val dated = proof == EntryProof.ADDED_DATE && now[i].addedAt > 0
                val g = when {
                    dated && now[i].addedAt < seenAt - CLOCKS_MS -> place(i) ?: gone.filter { sameSong(before[it], now[i]) }.minByOrNull { abs(it - i) }
                    // Added since, says the service: a person did it (or Trackhop).
                    dated || !guess -> null
                    else -> place(i)?.takeIf { sameSong(before[it], now[i]) }
                } ?: continue
                gone -= g
                found(before[g], i, if (dated) DATE else UNSURE)
            }
        }
        // The same id: nobody but the service changes what is behind it. Only on a hard fact, a length or a code.
        val old = HashMap<String, Track>()
        before.forEach { old.putIfAbsent(it.id, it) }
        val changed = now.withIndex().distinctBy { it.value.id }.filter { (_, t) ->
            val was = old[t.id] ?: return@filter false
            val lengths = was.durationMs > 0 && t.durationMs > 0 && !Matcher.closeLength(was.durationMs, t.durationMs)
            val codes = was.isrcNorm != null && t.isrcNorm != null && !was.isrcDerived && !t.isrcDerived && was.isrcNorm != t.isrcNorm
            (lengths || codes) && !sameRecording(was, t)
        }
        // Many at once is the service (or its connector) describing its songs another way, not so many swaps.
        if (changed.size <= maxOf(3, now.size / 10)) changed.forEach { (i, t) -> found(old.getValue(t.id), i, SAME_ID) }
        return if (out.count { it.why == UNSURE } > MANY_UNSURE) out.filter { it.why != UNSURE } else out
    }

    /** More than these in one reading: somebody went through the playlist, or its connector lists it another way. */
    private const val MANY_UNSURE = 10

    /** The person's own playlists of songs on a music service; the files of one's own server change because their owner changes them. */
    fun watches(p: MusicProvider, playlistId: String): Boolean =
        p.category != ServiceCatalog.Category.SERVER && !p.losesIds && !p.worksOutItsList && MusicProvider.libraryKind(playlistId) == null

    /** "3:42", for showing two versions side by side. */
    fun length(t: Track): String = (t.durationMs + 500).div(1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    // ------------------------------------------------------------------ the answers

    /** "It's fine like this": this version of today is not brought up again. Another one, later, is. */
    fun accept(env: Env, provider: String, playlistId: String, pair: PlaylistNotices.Pair) {
        answers(env)[answer(provider, playlistId, pair)] = "1"
        PlaylistNotices.drop(env, PlaylistNotices.Kind.SWAPPED, provider, playlistId, pair.was.id)
    }

    /** [now] is in the place of [was] because Trackhop was told to: nothing the service did. */
    internal fun byTrackhop(env: Env, provider: String, playlistId: String, was: Track, now: Track) {
        answers(env)[answer(provider, playlistId, PlaylistNotices.Pair(was, now))] = "1"
    }

    fun accepted(env: Env, provider: String, playlistId: String, pair: PlaylistNotices.Pair): Boolean = answers(env)[answer(provider, playlistId, pair)] == "1"

    /** The same for a song that no longer plays, kept by the person: it stays where it is, is not told again, and is looked for ([PlaysAgain]). */
    fun acceptGone(env: Env, provider: String, playlistId: String, songId: String) {
        known(env, PlaylistNotices.Kind.GONE, provider, playlistId)?.let { e -> kept(env, e, e.went.filter { it.id == songId }) }
        quietGone(env, provider, playlistId, songId)
    }

    private fun kept(env: Env, e: PlaylistNotices.Entry, songs: List<Track>) = PlaysAgain.remember(env, e.provider, e.playlistId, e.name, songs.map { it to -1 }, removed = false)

    /** It is not told again, and nobody chose to keep it: a song whose new version is in, where the service lets nothing be removed. */
    internal fun quietGone(env: Env, provider: String, playlistId: String, songId: String) {
        answers(env)[gone(provider, playlistId, songId)] = "1"
        PlaylistNotices.drop(env, PlaylistNotices.Kind.GONE, provider, playlistId, songId)
    }

    /** Whether the person said so of [songId]. */
    fun acceptedGone(env: Env, provider: String, playlistId: String, songId: String): Boolean = answers(env).let { a -> goneKeys(provider, playlistId, songId).any { a[it] == "1" } }

    /** The answer taken back: the song is asked about as any other. */
    fun askAgain(env: Env, provider: String, playlistId: String, songId: String) {
        val a = answers(env)
        goneKeys(provider, playlistId, songId).forEach { if (a[it] != null) a[it] = "" }
    }

    /** The whole of [e] taken off the list: fine as it is, each song of it, or the next look would bring it back. */
    fun acceptAll(env: Env, e: PlaylistNotices.Entry) {
        if (e.kind == PlaylistNotices.Kind.SENT) return LinkUpdates.notNow(env, e.provider, e.playlistId)
        if (e.kind == PlaylistNotices.Kind.AGAIN) return PlaysAgain.no(env, e.provider, e.playlistId, e.pairs.map { it.was.id }).also { PlaylistNotices.remove(env, e.id) }
        val answers = answers(env)
        e.pairs.forEach { answers[answer(e.provider, e.playlistId, it)] = "1" }
        if (e.kind == PlaylistNotices.Kind.GONE) {
            e.went.forEach { answers[gone(e.provider, e.playlistId, it.id)] = "1" }
            kept(env, e, e.went)
            e.rest.forEach { answers["${e.provider}|${e.playlistId}#$it"] = "1" }
        }
        PlaylistNotices.remove(env, e.id)
    }

    private fun answers(env: Env) = env.keyValues("song_answers")
    private fun answer(provider: String, playlistId: String, p: PlaylistNotices.Pair) =
        "$provider|$playlistId|${p.was.id}>${p.now.id}" + if (p.was.id == p.now.id) "|${p.now.durationMs / 1000}|${p.now.isrcNorm.orEmpty()}" else ""
    private fun gone(provider: String, playlistId: String, songId: String) = "$provider|$playlistId|$songId"
    /** Answered by itself, or among the ones a long notice kept only a mark of ([acceptAll]). */
    private fun goneKeys(provider: String, playlistId: String, songId: String) = listOf(gone(provider, playlistId, songId), "$provider|$playlistId#${PlaylistNotices.mark('w', songId)}")

    // ------------------------------------------------------------------ each reading

    /**
     * One reading of a playlist, as [PlaylistHistory] was given it: [songs] with all the service said of
     * them. [own]: the person's own playlist; null: whoever read it does not know. [guess]: Trackhop
     * writes nothing there, so a song changed in its place is worth showing even when nobody can say by whom.
     */
    internal class Reading(val provider: String, val playlistId: String, val name: String, val songs: List<Track>, val proof: EntryProof, val saysGone: Boolean, val own: Boolean?, val guess: Boolean, val now: Long)

    /** Beside a playlist's versions: what the last reading said that they do not keep. [sum]: the version these go with; [entries]: its entries' ids, shortened; [data]: its lengths and codes, summed up. */
    @Serializable
    private data class Marks(val sum: String = "", val entries: List<String> = emptyList(), val data: String = "", val own: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** The reading of a playlist that is [watches]d, or null. Here nothing is worked out yet: a sync waits for it. */
    internal fun reading(env: Env, p: MusicProvider, playlistId: String, name: String, songs: List<Track>, own: Boolean?, now: Long): Reading? {
        if (!watches(p, playlistId)) return null
        val target = TargetLocks.key(PlaylistRef(p.id, playlistId))
        return Reading(
            p.id, playlistId, name, songs,
            if (playlistId == MusicProvider.LIKED_ID && com.xlollx.songport.providers.LikeDates.wroteOn(env, p.id)) EntryProof.NONE else p.entryProof(playlistId), p.listsUnplayable(playlistId) && songs.any { it.available != null },
            if (MusicProvider.isLibrary(playlistId)) true else own,
            guess = env.store.data.syncs.none { TargetLocks.key(it.target) == target }, now = now,
        )
    }

    /**
     * Compares [r] with [newest], the last version kept ([sum], read [seenAt]), before that one gives way to
     * it. [file]: where the marks of this playlist are. [nowSum]: the version [r] is.
     */
    internal fun look(env: Env, r: Reading, file: File, sum: String?, seenAt: Long, nowSum: String, newest: () -> List<Track>) {
        val was = marks(file)
        val own = r.own ?: was?.own ?: false
        val entries = if (r.proof == EntryProof.ENTRY_ID) r.songs.map { short(it.itemId) } else emptyList()
        val next = Marks(nowSum, entries, data(r.songs), own)
        if (sum != null && own && (sum != nowSum || was == null || was.copy(own = true) != next.copy(own = true))) {
            val before = newest()
            val found = between(before, r.songs, r.proof, was?.takeIf { it.sum == sum }?.entries, entries, seenAt, r.guess)
            val ids = r.songs.mapTo(HashSet()) { it.id }
            note(env, r.provider, r.playlistId, r.name, found, r.now) { p ->
                when (p.why) {
                    // Of the song in the playlist: what is played instead only the weekly look says.
                    SERVICE -> p.was.id in ids
                    SAME_ID -> p.now.id in ids
                    // The person's own is back, or the other one is gone: nothing left to say.
                    else -> p.now.id in ids && p.was.id !in ids
                }
            }
        }
        if (own && r.saysGone) {
            PlaysAgain.listed(env, r.provider, r.playlistId, r.name, r.songs, r.now)
            PlaylistCheck.looked(env, r.provider, r.playlistId, r.now)
            if (PlaylistCheck.on(env)) noteGone(env, r.provider, r.playlistId, r.name, r.songs.filter { it.available == false }, r.now)
        }
        if (next != was) AtomicFiles.write(file, ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(json.encodeToString(Marks.serializer(), next).toByteArray()) } }.toByteArray())
    }

    private fun marks(f: File): Marks? = f.takeIf { it.isFile }?.let {
        runCatching { json.decodeFromString(Marks.serializer(), GZIPInputStream(it.inputStream()).use { g -> g.readBytes().toString(Charsets.UTF_8) }) }.getOrNull()
    }

    private fun digest(text: String, bytes: Int): String = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).copyOf(bytes))
    private fun short(entry: String?): String = if (entry.isNullOrEmpty()) "" else digest(entry, 6)
    private fun data(songs: List<Track>): String = digest(songs.joinToString("\n") { "${it.id} ${it.durationMs / 1000} ${it.isrcNorm.orEmpty()}" }, 12)

    // ------------------------------------------------------------------ what was found

    /**
     * What a look at [playlistId] found of the swaps by [ways] (the codes above that this look can tell):
     * noted, but for those the person said are fine; [still] says of one noted before whether it holds.
     */
    internal fun note(env: Env, provider: String, playlistId: String, name: String, found: List<PlaylistNotices.Pair>, now: Long, still: (PlaylistNotices.Pair) -> Boolean) {
        val before = known(env, PlaylistNotices.Kind.SWAPPED, provider, playlistId)?.pairs.orEmpty()
        before.filterNot(still).forEach { PlaylistNotices.drop(env, PlaylistNotices.Kind.SWAPPED, provider, playlistId, it.was.id) }
        val news = found.mapNotNull { f ->
            // Swapped once more before an answer: the person's own is still the first one, and nothing is left to say when that is back.
            val first = before.firstOrNull { it.why != SERVICE && it.now.id == f.was.id }?.takeIf { f.why != SERVICE } ?: return@mapNotNull f
            if (first.was.id == f.now.id && f.was.id != f.now.id || sameRecording(first.was, f.now)) null else f.copy(was = first.was, why = if (first.why == UNSURE) UNSURE else f.why)
        }.filterNot { accepted(env, provider, playlistId, it) }
        if (news.isEmpty()) return
        PlaylistNotices.put(env, PlaylistNotices.Kind.SWAPPED, provider, playlistId, name, pairs = news, now = now)
        env.log("history", "songs the service changed: ${news.count { it.why != UNSURE }} found, ${news.count { it.why == UNSURE }} nobody can say who changed (${news.map { it.why }.distinct().joinToString()})")
    }

    /** The songs of [playlistId] that no longer play, all of them: the new ones are noted, those that play again (or are not there) go, unless the listing was not [whole]. */
    internal fun noteGone(env: Env, provider: String, playlistId: String, name: String, songs: List<Track>, now: Long, whole: Boolean = true) {
        val ids = songs.mapTo(HashSet()) { it.id }
        if (whole) settleGone(env, provider, playlistId, ids)
        // Said to play again, and it does not any more.
        known(env, PlaylistNotices.Kind.AGAIN, provider, playlistId)?.pairs?.filter { it.why == PlaysAgain.PLAYS && it.was.id in ids }
            ?.forEach { PlaylistNotices.drop(env, PlaylistNotices.Kind.AGAIN, provider, playlistId, it.was.id, why = PlaysAgain.PLAYS) }
        val news = songs.distinctBy { it.id }.filter { !acceptedGone(env, provider, playlistId, it.id) }
        if (news.isNotEmpty()) PlaylistNotices.put(env, PlaylistNotices.Kind.GONE, provider, playlistId, name, went = news, now = now)
    }

    /** The songs of [playlistId] the news says no longer play and [unplayable] (ids, all the service lists as such now) lacks: nothing left to say of them. */
    internal fun settleGone(env: Env, provider: String, playlistId: String, unplayable: Set<String>) {
        known(env, PlaylistNotices.Kind.GONE, provider, playlistId)?.went?.filter { it.id !in unplayable }
            ?.forEach { PlaylistNotices.drop(env, PlaylistNotices.Kind.GONE, provider, playlistId, it.id) }
    }

    /** Whether the news has [songId] among the ones of [playlistId] that no longer play. */
    internal fun notedGone(env: Env, provider: String, playlistId: String, songId: String): Boolean =
        known(env, PlaylistNotices.Kind.GONE, provider, playlistId)?.let { e -> e.went.any { it.id == songId } || PlaylistNotices.mark('w', songId) in e.rest } == true

    private fun known(env: Env, kind: PlaylistNotices.Kind, provider: String, playlistId: String) =
        PlaylistNotices.entries(env).firstOrNull { it.of(kind, provider, playlistId) }
}
