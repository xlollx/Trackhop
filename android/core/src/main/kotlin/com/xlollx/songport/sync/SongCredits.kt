package com.xlollx.songport.sync

import com.xlollx.songport.ai.ArtistMixSource
import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.OnePerKey
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.security.MessageDigest

/**
 * Who wrote and produced a song, from MusicBrainz: a recording's own relations (producer, mixer) and those of the
 * work it is a recording of (writer, composer, lyricist), which one request brings together
 * (`inc=artist-rels+work-rels+work-level-rels`, musicbrainz.org/doc/MusicBrainz_API).
 *
 * The song is asked for by its MusicBrainz id where the service has it, else by its ISRC, else by its title and
 * artist; that last one is never called sure, and the other recordings found are given to choose from. Only a
 * person's own press asks anything ([of], [person], [check]); every answer is kept ([DIR]), "nothing there" included.
 *
 * From a name, the songs with them in the user's playlists ([mine]): looked for only in the lists Trackhop has read
 * already ([SongFinder]). MusicBrainz says what the person worked on; a song of the user's with such a title is
 * theirs only once its own credits name them, as titles are shared by many songs.
 */
object SongCredits {
    private const val DIR = "song-credits"
    private const val DAY = 24 * 60 * 60_000L
    private const val KEEP = 180 * DAY
    /** Nobody named yet, or no such song: MusicBrainz grows every day. */
    private const val KEEP_EMPTY = 30 * DAY
    private const val MAX_FILES = 4_000
    /** Other recordings offered to choose from. */
    private const val MAX_OTHERS = 5
    private const val MAX_SEARCHED = 12
    /** Songs whose credits one [check] asks for, about a second each. */
    const val CHECK = 20
    /** Two lengths this near are of one recording. */
    private const val NEAR_MS = 3_000L

    /** [types]: MusicBrainz's names of the relation (its web service writes "mix", its pages "mixer"). */
    enum class Role(private vararg val types: String) {
        WRITER("writer"), COMPOSER("composer"), LYRICIST("lyricist"), PRODUCER("producer"), MIXER("mix", "mixer");

        companion object { internal fun of(type: String?): Role? = entries.firstOrNull { type in it.types } }
    }

    /** One person in one role; [extra]: "executive", "additional" or "assistant", where MusicBrainz says so. */
    @Serializable
    data class Credit(val id: String, val name: String, val role: Role, val extra: String = "")

    /** A recording as MusicBrainz has it; [note]: what tells it from others of its name ("live, 1999-05-01"). */
    @Serializable
    data class Recording(val id: String, val title: String, val artist: String, val durationMs: Long = 0, val album: String = "", val note: String = "")

    /** How the recording was found: by its MusicBrainz id, by its ISRC, by title and artist, or the person said which. */
    enum class By { ID, CODE, NAME, PICKED }

    /** [song]: null when MusicBrainz has none that is surely this one; [others]: recordings to choose from. */
    @Serializable
    data class Answer(val song: Recording?, val by: By, val sure: Boolean, val credits: List<Credit> = emptyList(), val others: List<Recording> = emptyList(), val at: Long = 0) {
        fun has(person: String): Boolean = credits.any { it.id == person }
    }

    /** What somebody worked on: the titles of the works they wrote, the recordings they produced or mixed. */
    @Serializable
    data class Person(val id: String, val name: String, val note: String = "", val works: List<Done> = emptyList(), val recordings: List<Done> = emptyList(), val at: Long = 0)

    @Serializable
    data class Done(val id: String, val title: String, val roles: Set<Role>)

    /** A song of the user's with somebody: [roles] there, [lists]: how many playlists have it. [sure]: false where the song was found by its name. */
    data class Mine(val track: Track, val roles: Set<Role>, val sure: Boolean, val lists: Int)

    /** [toCheck]: songs with a title they worked on, whose credits were not looked at yet; [lists]: how many playlists were looked in. */
    data class Found(val songs: List<Mine>, val toCheck: List<Track>, val lists: Int)

    /** [why]: MusicBrainz stopped answering before the end. */
    data class Checked(val looked: Int, val why: String? = null)

    @Volatile internal var now: () -> Long = { System.currentTimeMillis() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val turn = OnePerKey()

    // ------------------------------------------------------------------ one song

    /** The MusicBrainz ids of [t]: its file's tags on a personal server, or its own id on ListenBrainz ([provider]). */
    fun mbids(t: Track, provider: String?): List<String> =
        (t.mbids + listOfNotNull(t.id.takeIf { provider != null && MusicBrainz.neededBy(provider) })).mapNotNull(MusicBrainz::mbid).distinct()

    /** The questions [t] can be asked with, the surest first. */
    private fun keys(t: Track, provider: String?): List<String> =
        mbids(t, provider).take(2).map { "id:$it" } + listOfNotNull(isrc(t)?.let { "isrc:$it" }, name(t))

    private fun isrc(t: Track): String? = t.isrcNorm?.replace("-", "")?.takeIf { !t.isrcDerived && ISRC.matches(it) }
    private val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

    /** The letters and digits of [s] alone, whatever the accents: cheap, as it is asked of every song of a library. */
    private fun bare(s: String): String {
        val text = if (s.all { it.code < 128 }) s else SearchText.fold(s)
        return buildString(text.length) { for (c in text) if (c.isLetterOrDigit() || c == '$') append(c.lowercaseChar()) }
    }

    /** A title without what follows it ("(Remastered)", "- Live"). */
    private fun bareTitle(s: String): String = bare(s.substringBefore(" (").substringBefore(" [").substringBefore(" - ")).ifEmpty { bare(s) }
    private fun name(t: Track): String? = bare(t.title).takeIf { it.isNotEmpty() }?.let { "name:" + bare(t.artists.firstOrNull().orEmpty()) + "|" + it }

    /** What is kept of [t], however it was asked; null when it never was. Asks nobody. */
    fun known(env: Env, t: Track, provider: String? = null): Answer? = keys(t, provider).firstNotNullOfOrNull { read(env, it, Answer.serializer()) }

    /**
     * Who made [t]. Kept answers first, unless [again]. Fails with a [ProviderException] in the user's words when
     * MusicBrainz does not answer: that is never taken for "nobody".
     */
    suspend fun of(env: Env, t: Track, provider: String? = null, again: Boolean = false): Answer {
        val keys = keys(t, provider)
        val first = keys.firstOrNull() ?: return Answer(null, By.NAME, false, at = now())
        return turn.on(first) {
            if (!again) read(env, first, Answer.serializer())?.takeIf(::fresh)?.let { return@on it }
            // What the person chose stays chosen, until they choose again.
            val chosen = read(env, first, Answer.serializer())?.takeIf { it.by == By.PICKED }?.song
            val a = if (chosen != null) recording(env, chosen.id)?.let { (r, c) -> Answer(r, By.PICKED, true, c) } ?: ask(env, t, provider) else ask(env, t, provider)
            a.copy(at = now()).also { write(env, first, it, Answer.serializer()) }
        }
    }

    private fun fresh(a: Answer): Boolean = now() - a.at < if (a.credits.isEmpty()) KEEP_EMPTY else KEEP

    /** The person says which of [Answer.others] the song is: kept for it. */
    suspend fun pick(env: Env, t: Track, recording: String, provider: String? = null): Answer {
        val first = keys(t, provider).firstOrNull()
        val before = first?.let { read(env, it, Answer.serializer()) }
        val a = byId(env, recording)
        val others = (listOfNotNull(before?.song) + before?.others.orEmpty()).filter { it.id != a.song?.id }.distinctBy { it.id }.take(MAX_OTHERS)
        return a.copy(by = By.PICKED, others = others).also { if (first != null && it.song != null) write(env, first, it, Answer.serializer()) }
    }

    /** The recordings MusicBrainz finds for [words], for a song that is in none of the user's playlists: to choose from. */
    suspend fun search(env: Env, words: String): List<Recording> {
        val w = words.trim().split(Regex("[^\\p{L}\\p{N}$']+")).filter { it.isNotEmpty() }.take(12)
        if (w.isEmpty()) return emptyList()
        val key = "words:" + w.joinToString(" ") { bare(it) }
        return turn.on(key) {
            read(env, key, Answer.serializer())?.takeIf { now() - it.at < KEEP_EMPTY }?.let { return@on it.others }
            // Every word in the title, the artist or the album: half of each is what people type.
            val query = w.joinToString(" AND ") { "(recording:${ArtistMixSource.escape(it)} OR artist:${ArtistMixSource.escape(it)} OR release:${ArtistMixSource.escape(it)})" }
            // The same song is there once for every take and video: one line for each that can be told apart.
            val found = page(env, "recording?" + Http.query(mapOf("query" to query, "fmt" to "json", "limit" to "50")))?.get("recordings").arr
                .filter { it["video"].bool != true }.mapNotNull { read(it) }.distinctBy { listOf(bare(it.title), bare(it.artist), bare(it.note)) }.take(MAX_SEARCHED)
            found.also { write(env, key, Answer(null, By.NAME, false, others = it, at = now()), Answer.serializer()) }
        }
    }

    /** Who made the recording with this MusicBrainz id. */
    suspend fun byId(env: Env, id: String, again: Boolean = false): Answer {
        val mbid = MusicBrainz.mbid(id) ?: return Answer(null, By.ID, false, at = now())
        return of(env, Track(id = "", title = "", mbids = listOf(mbid)), again = again)
    }

    private suspend fun ask(env: Env, t: Track, provider: String?): Answer {
        for (id in mbids(t, provider).take(2)) recording(env, id)?.let { (r, c) -> return Answer(r, By.ID, true, c) }
        isrc(t)?.let { code -> byCode(env, t, code)?.let { return it } }
        return if (t.title.isBlank()) Answer(null, By.NAME, false) else byName(env, t)
    }

    private const val INC = "inc=artist-credits+artist-rels+work-rels+work-level-rels&fmt=json"

    /** A page of MusicBrainz: null when there is none there. */
    private suspend fun page(env: Env, path: String): JsonElement? {
        val (code, body) = MusicBrainz.answer(path) ?: throw ProviderException(env.text("credits_unanswered"))
        if (code == 404) return null
        return runCatching { parseJson(body) }.getOrNull() ?: throw ProviderException(env.text("credits_unanswered"))
    }

    private suspend fun recording(env: Env, id: String): Pair<Recording, List<Credit>>? = page(env, "recording/$id?$INC")?.let { j -> read(j)?.let { it to credits(j) } }

    /** One code may be of several recordings, or be written on a wrong one: that of the song's title, the one with most names. */
    private suspend fun byCode(env: Env, t: Track, code: String): Answer? {
        val all = page(env, "isrc/$code?$INC")?.get("recordings").arr.mapNotNull { j -> read(j)?.let { it to credits(j) } }
        if (all.isEmpty()) return null
        val same = all.filter { (r, _) -> t.title.isBlank() || sameTitle(r.title, t.title) }
        val (r, c) = same.ifEmpty { all }.maxBy { it.second.size }
        return Answer(r, By.CODE, sure = same.isNotEmpty(), c, all.map { it.first }.filter { it.id != r.id && same.isEmpty() }.take(MAX_OTHERS))
    }

    /** By title and artist, and then only a recording of that very title, by that artist, in the same version. */
    private suspend fun byName(env: Env, t: Track): Answer {
        val artist = t.artists.firstOrNull().orEmpty().let { Matcher.primaryArtist(it) ?: it }
        val title = Matcher.searchTitle(t.title).ifBlank { t.title }
        val query = "recording:\"${ArtistMixSource.escape(title)}\"" + if (artist.isBlank()) "" else " AND artist:\"${ArtistMixSource.escape(artist)}\""
        val found = page(env, "recording?" + Http.query(mapOf("query" to query, "fmt" to "json", "limit" to "25")))?.get("recordings").arr
            .filter { it["video"].bool != true && (it["score"].int ?: 0) >= 60 }.mapNotNull { j -> read(j, t.album)?.let { it to artists(j) } }.distinctBy { it.first.id }
        val names = (t.artists + artist).map(Matcher::normalizeArtist).filter { it.isNotBlank() }.toSet()
        val version = Matcher.allMarkers(t.title)
        fun far(r: Recording) = if (t.durationMs <= 0 || r.durationMs <= 0) NEAR_MS * 2 else kotlin.math.abs(r.durationMs - t.durationMs)
        val fit = found.filter { (r, by) -> names.isNotEmpty() && sameTitle(r.title, t.title) && by.any { Matcher.normalizeArtist(it) in names } && Matcher.allMarkers(r.title + " (" + r.note + ")") == version }
            .map { it.first }.sortedWith(compareBy({ t.album.isBlank() || Matcher.normalizeAlbum(it.album) != Matcher.normalizeAlbum(t.album) }, { far(it) > NEAR_MS }, { far(it) }))
        val all = fit + found.map { it.first }.filter { it !in fit }
        if (fit.isEmpty()) return Answer(null, By.NAME, false, others = all.take(MAX_OTHERS))
        // The names are often written on one of a song's recordings only: the second likeliest is asked too, and no more.
        var best: Pair<Recording, List<Credit>>? = null
        for (r in fit.take(2)) {
            val (full, c) = recording(env, r.id) ?: continue
            if (best == null || c.isNotEmpty()) best = full.copy(album = r.album) to c
            if (c.isNotEmpty()) break
        }
        val (r, c) = best ?: return Answer(null, By.NAME, false, others = all.take(MAX_OTHERS))
        return Answer(r, By.NAME, false, c, all.filter { it.id != r.id }.take(MAX_OTHERS))
    }

    private fun sameTitle(a: String, b: String): Boolean = bareTitle(a) == bareTitle(b) || Matcher.normalizeTitle(a).let { it.isNotBlank() && it == Matcher.normalizeTitle(b) }

    private fun artists(j: JsonElement?): List<String> = j["artist-credit"].arr.flatMap { listOfNotNull(it["name"].str, it["artist"]["name"].str) }

    /** [album]: the one to name, where the recording is on it. */
    private fun read(j: JsonElement?, album: String = ""): Recording? {
        val id = MusicBrainz.mbid(j["id"].str) ?: return null
        val on = j["releases"].arr.mapNotNull { it["title"].str }
        return Recording(
            id, j["title"].str ?: return null, j["artist-credit"].arr.joinToString("") { it["name"].str.orEmpty() + it["joinphrase"].str.orEmpty() },
            j["length"].long ?: 0, on.firstOrNull { album.isNotBlank() && Matcher.normalizeAlbum(it) == Matcher.normalizeAlbum(album) } ?: on.firstOrNull().orEmpty(), j["disambiguation"].str.orEmpty(),
        )
    }

    private val EXTRAS = listOf("executive", "additional", "assistant")

    /** The names on a recording [j] and on its works, each role once a person, in the order of the roles. */
    private fun credits(j: JsonElement?): List<Credit> {
        val on = j["relations"].arr
        return (on + on.filter { it["target-type"].str == "work" }.flatMap { it["work"]["relations"].arr }).mapNotNull { r ->
            val role = Role.of(r["type"].str) ?: return@mapNotNull null
            val how = r["attributes"].arr.mapNotNull { it.str }
            Credit(MusicBrainz.mbid(r["artist"]["id"].str) ?: return@mapNotNull null, r["artist"]["name"].str ?: return@mapNotNull null, role, EXTRAS.firstOrNull { it in how }.orEmpty())
        }.sortedBy { it.extra.isNotEmpty() }.distinctBy { it.id to it.role }.sortedBy { it.role }
    }

    // ------------------------------------------------------------------ one person

    /** What the artist with this MusicBrainz id wrote, produced and mixed: one request, kept a month. Null when there is no such artist. */
    suspend fun person(env: Env, id: String, again: Boolean = false): Person? {
        val mbid = MusicBrainz.mbid(id) ?: return null
        val key = "person:$mbid"
        return turn.on(key) {
            if (!again) read(env, key, Person.serializer())?.takeIf { now() - it.at < KEEP_EMPTY }?.let { return@on it }
            val j = page(env, "artist/$mbid?inc=recording-rels+work-rels&fmt=json") ?: return@on null
            fun done(kind: String): List<Done> = j["relations"].arr.filter { it["target-type"].str == kind }.mapNotNull { r ->
                val role = Role.of(r["type"].str) ?: return@mapNotNull null
                Triple(MusicBrainz.mbid(r[kind]["id"].str) ?: return@mapNotNull null, r[kind]["title"].str ?: return@mapNotNull null, role)
            }.groupBy { it.first }.map { (of, l) -> Done(of, l[0].second, l.mapTo(LinkedHashSet()) { it.third }) }
            Person(mbid, j["name"].str.orEmpty(), j["disambiguation"].str.orEmpty(), done("work"), done("recording"), now()).also { write(env, key, it, Person.serializer()) }
        }
    }

    /** A song of the user's in all its writings: [track], by its shortest name. */
    private class Song {
        val lists = HashSet<Pair<String, String>>()
        val all = LinkedHashMap<String, Track>()
        val track: Track get() = all.values.minBy { it.title.length }
        /** The one to ask about: with a code of its own, if any has one. */
        val best: Track get() = all.values.filter { isrc(it) != null }.minByOrNull { it.title.length } ?: track
    }

    /**
     * The songs with [p] in the playlists Trackhop has read: those whose kept credits name them, and those known by
     * their ISRC to be one of their recordings; and the songs that only have a title of theirs, to [check]. Asks nobody.
     */
    fun mine(env: Env, p: Person): Found {
        SongFinder.seed(env)
        val titles = (p.works + p.recordings).mapTo(HashSet()) { bareTitle(it.title) }.apply { remove("") }
        val produced = p.recordings.associateBy { it.id }
        val answers = answersWith(env, p.id)
        val songs = LinkedHashMap<String, Song>()
        var lists = 0
        SongFinder.each(env) { list, tracks ->
            lists++
            for (t in tracks) {
                if (t.kind.isNotEmpty() || t.title.isBlank()) continue
                if (bareTitle(t.title) !in titles && (answers.isEmpty() || keys(t, list.provider).none { it in answers })) continue
                val s = songs.getOrPut(SongFinder.songKey(t)) { Song() }
                s.lists += list.ref
                keys(t, list.provider).lastOrNull()?.let { s.all.putIfAbsent(isrc(t) ?: it, t) }
            }
        }
        val with = ArrayList<Mine>()
        val left = ArrayList<Track>()
        for (s in songs.values) {
            val said = s.all.values.mapNotNull { known(env, it) }
            val theirs = said.filter { it.has(p.id) }.sortedByDescending { it.sure }
            val byCode = s.all.values.firstNotNullOfOrNull { t -> MusicBrainz.known(env, t.isrc.takeIf { !t.isrcDerived })?.recordings?.firstNotNullOfOrNull { produced[it] } }
            when {
                theirs.isNotEmpty() -> with += Mine(s.track, theirs.flatMapTo(LinkedHashSet()) { a -> a.credits.filter { it.id == p.id }.map { it.role } }, theirs[0].sure, s.lists.size)
                byCode != null -> with += Mine(s.track, byCode.roles, true, s.lists.size)
                said.isEmpty() -> left += s.best
            }
        }
        // Whoever sings one song of theirs, or is them, sings others: those are looked at first.
        val near = with.flatMapTo(hashSetOf(bare(p.name))) { m -> m.track.artists.map(::bare) }
        return Found(with.sortedWith(compareBy({ !it.sure }, { it.track.artistLine.lowercase() }, { it.track.title.lowercase() })), left.sortedBy { t -> t.artists.none { bare(it) in near } }, lists)
    }

    /** Asks for the credits of the first [CHECK] songs of [Found.toCheck], about a second each, and keeps them: [mine] then says which are theirs. */
    suspend fun check(env: Env, found: Found, onStep: (Int, Int) -> Unit = { _, _ -> }): Checked {
        val some = found.toCheck.take(CHECK)
        some.forEachIndexed { i, t ->
            onStep(i, some.size)
            try { of(env, t) } catch (e: ProviderException) { return Checked(i, e.message) }
        }
        onStep(some.size, some.size)
        return Checked(some.size)
    }

    // ------------------------------------------------------------------ what is kept

    @Serializable
    private class Kept<T>(val key: String, val value: T)

    fun dir(env: Env): File = File(env.dataDir, DIR)
    private fun file(env: Env, key: String) = File(dir(env), MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString("") { "%02x".format(it) } + if (key.startsWith("person:")) ".person" else ".song")

    private fun <T> read(env: Env, key: String, of: KSerializer<T>): T? =
        file(env, key).takeIf { it.isFile }?.let { f -> runCatching { json.decodeFromString(Kept.serializer(of), f.readText()).takeIf { it.key == key }?.value }.getOrNull() }

    private fun <T> write(env: Env, key: String, value: T, of: KSerializer<T>) {
        try {
            val all = dir(env).listFiles().orEmpty()
            // Full: the oldest tenth goes, and is asked for again if it is wanted.
            if (all.size >= MAX_FILES) all.sortedBy { it.lastModified() }.take(MAX_FILES / 10).forEach { it.delete() }
            AtomicFiles.write(file(env, key), json.encodeToString(Kept.serializer(of), Kept(key, value)))
        } catch (e: java.io.IOException) { env.log("credits", "an answer was not kept: ${e.javaClass.simpleName}") }
    }

    /** The keys of the kept songs that name [person]. */
    private fun answersWith(env: Env, person: String): Set<String> = dir(env).listFiles { f -> f.name.endsWith(".song") }.orEmpty().mapNotNullTo(HashSet()) { f ->
        val text = runCatching { f.readText() }.getOrNull()?.takeIf { person in it } ?: return@mapNotNullTo null
        runCatching { json.decodeFromString(Kept.serializer(Answer.serializer()), text) }.getOrNull()?.takeIf { it.value.has(person) }?.key
    }

    // ------------------------------------------------------------------ where it is on MusicBrainz

    fun link(r: Recording): String = "https://musicbrainz.org/recording/${r.id}"
    fun link(p: Person): String = "https://musicbrainz.org/artist/${p.id}"
}
