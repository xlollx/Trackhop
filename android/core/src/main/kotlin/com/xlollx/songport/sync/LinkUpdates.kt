package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Identity
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A copy of a playlist that came by link and is brought up to date by its next links: [id] and [number] as [UniversalLink.Update] has them. */
@Serializable
data class LinkCopy(
    val id: String, val number: Int, val name: String,
    /** The File playlist that holds the copy; the two-way pair of [jobId] keeps it and a playlist on a service the same. */
    val file: String, val jobId: String,
    /** The songs that came with the links, one a line ("title\tartists\tisrc"): the only ones a link may take out again. */
    val came: List<String> = emptyList(),
)

/**
 * "Update by message" (#268): a playlist sent as a universal link, and sent again when it has changed, by whatever
 * app the person writes with. No channel and no server: Trackhop says that the playlist changed and prepares the
 * message, the person sends it.
 *
 * Who sends: [start] makes a key for this playlist alone, whose public half is its id in the links. The id says
 * nothing of who made it, and two playlists of one person have nothing in common. Each link is signed, so that nobody
 * else, not even who got one, can make another that updates the copies; and numbered, so that an old one does
 * nothing. The number is given when the link is made, not when it is sent: an address can be copied by hand or
 * scanned from the screen, which nothing tells. The state is this device's alone and in no backup: two devices would number their messages alike.
 *
 * Who receives: [read] says what a link would do, [keep] makes the copy and [apply] updates it. The copy is a File
 * playlist with a two-way pair of syncs to a playlist on a service: what the person adds or takes out there stays
 * their own, and a link takes out only songs that came with one.
 */
object LinkUpdates {
    private const val DIR = "link-updates"
    private const val STATE = "state.json"
    private const val PARTS = "parts"
    private const val PREFIX = "linkupdate:"
    /** A message names this many songs in words; the link has them all. */
    private const val NAMED = 3
    const val MAX_COPIES = 200
    /** The links one playlist can come in: some 20,000 songs. */
    const val MAX_PARTS = 200
    private const val MAX_PART_FILES = 2 * MAX_PARTS
    /** The lists of this many numbers given last stay, for a word that a link was sent which comes late. */
    private const val MADE_KEPT = 5
    private const val PARTS_KEPT_MS = 30 * 24 * 60 * 60_000L

    // ------------------------------------------------------------------ who sends

    /** A playlist whose changes are offered to be told. */
    @Serializable
    data class Sent(
        val provider: String, val playlistId: String, val name: String, val id: String,
        /** The highest number given to a list so far, and that list's sum: shown in a link, whether it was sent or not. 0: none yet. */
        val number: Int = 0, val sum: String = "",
        /** The last message known to be sent (0: none), and the one before it: what changed is told from there. */
        val told: Int = 0, val before: Int = 0,
        /** The services of the last message. */
        val twins: String = "", val since: Long = 0,
        /** The songs' sum the person did not want to tell: offered again only once the playlist is another. */
        val quiet: String = "",
        /** Off: nothing is told and its links are plain ones; the key and the number stay, so that it can go on. */
        val on: Boolean = true,
    ) {
        val ref: Pair<String, String> get() = provider to playlistId
    }

    /** The message that would go now: its [number], the whole list, and what changed since the message [after] (0: none is known to be sent). */
    class Message internal constructor(val sent: Sent, val number: Int, val after: Int, before: List<Track>, val tracks: List<Track>, val twins: List<LinkTwins.Twin>, private val me: Identity) {
        val change: SongSet.Difference = if (after == 0) SongSet.Difference(emptyList(), emptyList()) else SongSet.difference(before, tracks)
        /** Which list this is: goes with [number] in the word that it was sent ([told]). */
        val sum: String = SongFile.sum(tracks)
        private val by = UniversalLink.Sending(me, number, change.came.mapTo(HashSet()) { it.id }, change.went, after)

        /** The whole list, in as many links as it takes. */
        fun links(follow: String = ""): List<UniversalLink.Built> = UniversalLink.buildParts(sent.name, tracks, twins = twins, follow = follow, update = by)

        /** For who has the playlist already: the whole list where one link holds it, else its changes alone, else the whole list again. */
        fun update(): List<UniversalLink.Built> = links().let { all ->
            if (all.size == 1 || change.none) all
            else UniversalLink.buildChanges(sent.name, change.came, tracks.size, by)?.let(::listOf) ?: all
        }

        /** "Road trip: + 3, − 1" and the first songs, for a person to read above the link. */
        fun words(): String = buildString {
            append(sent.name)
            if (!change.none) append(": ").append(listOfNotNull(change.came.size.takeIf { it > 0 }?.let { "+ $it" }, change.went.size.takeIf { it > 0 }?.let { "− $it" }).joinToString(", "))
            val named = change.came.take(NAMED).map { "+ $it" } + change.went.take((NAMED - change.came.size).coerceAtLeast(0)).map { "− $it" }
            named.forEach { append('\n').append(it.take(100)) }
            if (named.isNotEmpty() && change.came.size + change.went.size > named.size) append("\n…")
        }

        /** The texts to send, one for each link. */
        fun texts(): List<String> = update().let { l -> l.map { b -> words() + (if (l.size > 1) " (${b.part}/${b.parts})" else "") + "\n" + b.url } }
    }

    fun list(env: Env): List<Sent> = synchronized(lock(env)) { states(env) }
    fun of(env: Env, provider: String, playlistId: String): Sent? = if (!stateFile(env).isFile) null else list(env).firstOrNull { it.on && it.ref == provider to playlistId }

    /** Whether the changes of [playlistId] can be told: the user's likes too, but not a list Trackhop itself makes up. */
    fun canTell(provider: String, playlistId: String): Boolean =
        provider != com.xlollx.songport.shared.SharedProvider.ID && playlistId !in setOf(com.xlollx.songport.providers.MusicProvider.RECENT_ID, com.xlollx.songport.providers.MusicProvider.ALBUMS_ID, com.xlollx.songport.providers.MusicProvider.ARTISTS_ID, com.xlollx.songport.providers.MusicProvider.PODCASTS_ID)

    /** From now on the links of this playlist can be followed by another one. Nothing is sent. */
    fun start(env: Env, provider: String, playlistId: String, name: String, now: Long = System.currentTimeMillis()): Sent = synchronized(lock(env)) {
        states(env).firstOrNull { it.ref == provider to playlistId && identity(env, it) != null }?.let { old ->
            return old.copy(on = true, name = name.take(200)).also { s -> write(env, states(env).map { if (it.ref == s.ref) s else it }) }
        }
        val me = Identity.create()
        env.tokens.set(tokenKey(provider, playlistId), Tokens(accessToken = com.xlollx.songport.shared.B64.encode(me.seed), userId = me.id))
        Sent(provider, playlistId, name.take(200), me.id, since = now).also { s -> write(env, states(env).filter { it.ref != s.ref } + s) }
    }

    /** No more offers for it, and its next links are plain ones. The copies others made stay as they are. */
    fun stop(env: Env, provider: String, playlistId: String) {
        synchronized(lock(env)) { write(env, states(env).map { if (it.ref == provider to playlistId) it.copy(on = false) else it }) }
        PlaylistNotices.remove(env, PlaylistNotices.Kind.SENT, provider, playlistId)
    }

    /** What a link can hold of a playlist. */
    private fun songs(l: List<Track>) = l.filter { it.kind.isEmpty() && it.title.isNotBlank() }

    /**
     * The message for the playlist as it is now ([tracks], whole; null: as it was last read). Its list gets a number of
     * its own here, unless it is the one the last number was given to: whoever sees the link can take it. What changed is
     * told from the last message known to be sent ([commit], [told]). Null when there is nothing to go by, or this device
     * lost the key.
     */
    fun prepare(env: Env, sent: Sent, tracks: List<Track>? = null, twins: List<LinkTwins.Twin>? = null, at: Long = System.currentTimeMillis()): Message? = synchronized(lock(env)) {
        val me = identity(env, sent) ?: return null
        var s = states(env).firstOrNull { it.ref == sent.ref && it.id == sent.id } ?: return null
        val list = songs(tracks ?: kept(env, s, NOW) ?: kept(env, s, SENT) ?: kept(env, s, made(s.number)) ?: return null)
        val sum = SongFile.sum(list)
        if (s.number == 0 || sum != s.sum) {
            s = s.copy(number = s.number + 1, sum = sum)
            write(env, s, made(s.number), list, at)
            file(env, s.provider, s.playlistId, made(s.number - MADE_KEPT)).delete()
            write(env, states(env).map { if (it.ref == s.ref) s else it })
        }
        // Read just now: the word that it was sent must not find an older one as the newest known.
        if (tracks != null) write(env, s, NOW, list, at)
        return message(env, s, list, twins, me)
    }

    /** The last list that was given a number, as it was then: with what it told; null when none was, or this device lost the key. */
    fun last(env: Env, sent: Sent, twins: List<LinkTwins.Twin>? = null): Message? = synchronized(lock(env)) {
        val me = identity(env, sent) ?: return null
        val s = states(env).firstOrNull { it.ref == sent.ref && it.id == sent.id } ?: return null
        message(env, s, kept(env, s, made(s.number)) ?: return null, twins, me)
    }

    private fun message(env: Env, s: Sent, list: List<Track>, twins: List<LinkTwins.Twin>?, me: Identity): Message {
        // The last message sent once more: with what it changed then.
        val again = s.number == s.told
        return Message(s, s.number, if (again) s.before else s.told, kept(env, s, if (again) BEFORE else SENT).orEmpty(), list, twins ?: LinkTwins.read(s.twins.split(':')), me)
    }

    /**
     * The songs of a playlist to send, read now; null when the service did not list it whole: a link made of that,
     * numbered and signed, would tell everybody that songs left.
     */
    suspend fun whole(env: Env, sent: Sent): List<Track>? {
        val p = Providers.byId(sent.provider) ?: return null
        val known = synchronized(lock(env)) { listOf(NOW, SENT, made(sent.number)).firstNotNullOfOrNull { SongFile.head(file(env, sent.provider, sent.playlistId, it))?.count } } ?: 0
        val read = try {
            WholeListing.read(env, p, sent.playlistId, known) { p.playlists(env) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            env.log("link", "a playlist to send by link could not be read: ${e.javaClass.simpleName}")
            return null
        }
        return read.tracks.takeIf { read.whole }
    }

    /** [m] was handed to the person's app: the next message starts from it, and its news are no news any more. */
    fun commit(env: Env, m: Message, now: Long = System.currentTimeMillis()) { told(env, m.sent.provider, m.sent.playlistId, m.number, m.sum, m.twins, now) }

    /**
     * The message [number] was sent, with the list of [sum] (null: whichever has that number): what a page shows can be
     * older than the playlist when its button is pressed. False when that message is not known here.
     */
    fun told(env: Env, provider: String, playlistId: String, number: Int, sum: String?, twins: List<LinkTwins.Twin>? = null, now: Long = System.currentTimeMillis()): Boolean {
        val s = synchronized(lock(env)) {
            val s = states(env).firstOrNull { it.ref == provider to playlistId } ?: return false
            val (head, list) = SongFile.read(file(env, provider, playlistId, made(number))) ?: return false
            if (sum != null && head.sum != sum) return false
            if (number < s.told) return true
            val next = s.copy(told = number, before = if (number > s.told) s.told else s.before, quiet = "", twins = twins?.let { LinkTwins.write(it).removePrefix(":") } ?: s.twins)
            if (number > s.told) {
                kept(env, s, SENT)?.let { write(env, s, BEFORE, it, now) }
                write(env, s, SENT, list, now)
            }
            write(env, states(env).map { if (it.ref == s.ref) next else it })
            next
        }
        PlaylistNotices.markSeen(env, PlaylistNotices.entries(env).filter { it.of(PlaylistNotices.Kind.SENT, provider, playlistId) }.map { it.id })
        // The playlist went on since that list was shown: what is still to be told stays offered.
        synchronized(lock(env)) { kept(env, s, NOW) }?.takeIf { SongFile.sum(it) != SongFile.head(file(env, provider, playlistId, SENT))?.sum }?.let { note(env, provider, playlistId, s.name, it, now) }
        return true
    }

    private const val NOW = "now"
    private const val SENT = "sent"
    private const val BEFORE = "before"
    private fun made(number: Int) = "made$number"
    private fun kept(env: Env, s: Sent, which: String) = SongFile.read(file(env, s.provider, s.playlistId, which))?.second
    private fun write(env: Env, s: Sent, which: String, tracks: List<Track>, now: Long) =
        SongFile.write(file(env, s.provider, s.playlistId, which), SongFile.Head(s.provider, s.playlistId, s.name, tracks.size, SongFile.sum(tracks)), tracks, now)

    /** The offer for the playlist as it is now was put aside. */
    fun notNow(env: Env, provider: String, playlistId: String) {
        synchronized(lock(env)) {
            val sum = SongFile.head(file(env, provider, playlistId, NOW))?.sum.orEmpty()
            write(env, states(env).map { if (it.ref == provider to playlistId) it.copy(quiet = sum) else it })
        }
        PlaylistNotices.remove(env, PlaylistNotices.Kind.SENT, provider, playlistId)
    }

    /**
     * [tracks] is what the service lists for the playlist now, whole: where its changes are to be told, what differs
     * from the last message is among the news about playlists. Called at every reading; asks nobody.
     */
    fun note(env: Env, provider: String, playlistId: String, name: String, tracks: List<Track>, now: Long = System.currentTimeMillis()) {
        val s = of(env, provider, playlistId)?.takeIf { it.told > 0 } ?: return
        runCatching {
            val list = songs(tracks)
            val d = synchronized(lock(env)) {
                val last = kept(env, s, SENT) ?: return
                // Nothing at all where there were songs: a service's bad day, not news.
                if (list.isEmpty() && last.isNotEmpty()) return
                write(env, s, NOW, list, now)
                if (name.isNotBlank() && name != s.name) write(env, states(env).map { if (it.ref == s.ref) it.copy(name = name.take(200)) else it })
                if (s.quiet == SongFile.sum(list)) return
                SongSet.difference(last, list)
            }
            val kind = PlaylistNotices.Kind.SENT
            if (d.none) return PlaylistNotices.remove(env, kind, provider, playlistId)
            // Came and gone again since the last message, or the reverse: not to be told.
            val still = (d.came + d.went).mapTo(HashSet()) { it.id }
            PlaylistNotices.entries(env).firstOrNull { it.of(kind, provider, playlistId) }?.let { e -> (e.came + e.went).filter { it.id !in still }.forEach { PlaylistNotices.drop(env, kind, provider, playlistId, it.id) } }
            PlaylistNotices.put(env, kind, provider, playlistId, name.ifBlank { s.name }, came = d.came, went = d.went, now = now)
        }.onFailure { env.log("link", "the changes of a playlist sent by link could not be noted: ${it.javaClass.simpleName}") }
    }

    /** After a run that wrote to a playlist sent by link: it is read again, so that the offer comes now and not after the next run. Never fails. */
    suspend fun afterRun(env: Env, job: SyncJob, report: SyncReport) {
        val id = report.targetId ?: job.target.playlistId ?: return
        if (report.added + report.removed == 0) return
        val s = of(env, job.target.provider, id)?.takeIf { it.told > 0 } ?: return
        val p = Providers.byId(s.provider) ?: return
        try {
            val read = WholeListing.read(env, p, s.playlistId, 0)
            if (read.whole) note(env, s.provider, s.playlistId, read.entry?.name?.ifBlank { null } ?: s.name, read.tracks)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            env.log("link", "a playlist sent by link could not be read after the run: ${e.javaClass.simpleName}")
        }
    }

    // ------------------------------------------------------------------ who receives

    sealed interface Got {
        val name: String
        /** Not here yet: [keep] makes a copy. */
        class New internal constructor(override val name: String, val tracks: List<Track>, internal val id: String, internal val number: Int) : Got
        /** [copy] would get [add] and lose [remove]; with neither ([onlyOrder]), take the order of the list and the number of its message. [came]: all that came with the links after it. */
        class Update internal constructor(override val name: String, val copy: LinkCopy, val add: List<Track>, val remove: List<Track>, internal val came: List<Track>, internal val number: Int, internal val order: List<Track>?) : Got {
            val onlyOrder: Boolean get() = add.isEmpty() && remove.isEmpty()
        }
        /** The copy has this already, or something newer. */
        class Same internal constructor(override val name: String) : Got
        /** Changes alone, and what they follow is not here: the whole playlist must be asked for. */
        class Missing internal constructor(override val name: String) : Got
        /** One of the links of a long playlist: [have] of [of] are here. */
        class Part internal constructor(override val name: String, val have: Int, val of: Int) : Got
        /** In [of] links: more than [MAX_PARTS], which is as many as are put together. */
        class TooLong internal constructor(override val name: String, val of: Int) : Got
    }

    /** The links in [text] that can be followed by another one. */
    private fun links(text: String): List<Pair<String, UniversalLink.Shared>> =
        UniversalLink.inText(text).filter { (_, s) -> s.update != null && (s.update.after > 0 || s.items.size <= UniversalLink.MAX_TRACKS) }

    fun isOne(text: String): Boolean = links(text).isNotEmpty()

    /** The copies that are still there: with their File playlist and their syncs. */
    fun copies(env: Env): List<LinkCopy> = env.store.data.settings.linkCopies.filter { c -> env.store.job(c.jobId) != null && LocalFilesProvider.has(env, c.file) }

    private fun track(i: UniversalLink.Item): Track =
        CsvCodec.withStableId(CsvCodec.credited(Track(id = "", title = i.title, artists = CsvCodec.splitArtists(i.artist), isrc = i.isrc), i.artist))
    private fun line(t: Track) = listOf(t.title, t.artistLine, t.isrc.orEmpty()).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    private fun track(line: String): Track = line.split('\t').let { f -> track(UniversalLink.Item(f[0], f.getOrElse(1) { "" }, f.getOrNull(2)?.ifBlank { null })) }

    /** What the links in [text] would do; null when none is of a playlist that is sent again. Of the parts of a long one, those already seen are remembered. */
    fun read(env: Env, text: String, now: Long = System.currentTimeMillis()): Got? {
        val all = links(text).ifEmpty { return null }
        val last = all.first().second.update!!.id.let { id -> all.filter { it.second.update!!.id == id } }.maxByOrNull { it.second.update!!.number }!!.second
        val up = last.update!!
        val name = last.name.ifBlank { env.text("editor_playlist") }.take(200)
        val copy = copies(env).firstOrNull { it.id == up.id }
        if (copy != null && up.number <= copy.number) return Got.Same(copy.name)
        val had = copy?.came?.map(::track).orEmpty()
        // What the copy has now, the person's own songs too: nothing is added twice, nor taken out where it is gone.
        val here = SongSet(copy?.let { LocalFilesProvider.songs(env, it.file) }.orEmpty())
        if (up.after > 0) {
            if (copy == null || copy.number != up.after) return Got.Missing(name)
            val went = SongSet(last.items.filter { it.change < 0 }.map(::track))
            val there = SongSet(had)
            val add = last.items.filter { it.change > 0 }.map(::track).filter { it !in there }
            val remove = had.filter { it in went }
            return Got.Update(name, copy, add.filter { it !in here }, remove.filter { it in here }, had.filter { it !in went } + add, up.number, null)
        }
        val items = if (last.parts == 1) last.items else {
            if (last.parts > MAX_PARTS) return Got.TooLong(name, last.parts)
            val got = parts(env, all.filter { it.second.update == up }, last, now)
            if (got.size < last.parts) return Got.Part(name, got.size, last.parts)
            got.flatMap { it.items }
        }
        val tracks = items.filter { it.title.isNotBlank() }.map(::track)
        if (copy == null) return Got.New(name, tracks, up.id, up.number)
        val d = SongSet.difference(had, tracks)
        return Got.Update(name, copy, d.came.filter { it !in here }, d.went.filter { it in here }, tracks, up.number, tracks)
    }

    /** The parts of the message of [one] that are here, the [given] ones among them, in their order. Another list with the same number (a sender whose data came back from a copy) is not mixed in. */
    private fun parts(env: Env, given: List<Pair<String, UniversalLink.Shared>>, one: UniversalLink.Shared, now: Long): List<UniversalLink.Shared> {
        val up = one.update!!
        fun ofIt(s: UniversalLink.Shared) = s.update == up && s.parts == one.parts && s.total == one.total && s.part in 1..one.parts
        val dir = File(dir(env), PARTS)
        val key = PlaylistHistory.key(up.id, up.number.toString())
        val here = given.filter { ofIt(it.second) }.associate { it.second.part to it.second }.toSortedMap()
        synchronized(lock(env)) {
            for ((fragment, s) in given) if (ofIt(s)) AtomicFiles.write(File(dir, "$key-${s.part}"), fragment)
            val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
            files.filterIndexed { i, f -> i >= MAX_PART_FILES || now - f.lastModified() > PARTS_KEPT_MS }.forEach { it.delete() }
            for (n in 1..one.parts) if (n !in here) File(dir, "$key-$n").takeIf { it.isFile }?.let { f -> UniversalLink.parse(f.readText()) }?.takeIf { ofIt(it) && it.part == n }?.let { here[n] = it }
        }
        return here.values.toList()
    }

    /**
     * The copy of [got] in [target], an empty playlist just made on the person's service. Returns the pair of syncs
     * to run, in order: they run when a link brings something, and whenever the person asks.
     */
    fun keep(env: Env, got: Got.New, target: PlaylistRef): List<SyncJob> {
        val tracks = got.tracks.distinctBy { it.id }
        val file = LocalFilesProvider.importTracks(env, got.name, tracks)
        val source = PlaylistRef(LocalFilesProvider.id, file, file)
        val down = UUID.randomUUID().toString(); val up = UUID.randomUUID().toString()
        val jobs = listOf(
            SyncJob(id = down, name = got.name, source = source, target = target, linkedJobId = up, twoWayRemovals = true),
            SyncJob(id = up, name = "${got.name} ↔", source = target, target = source, linkedJobId = down, twoWayRemovals = true, twin = true),
        )
        jobs.forEach { env.store.upsertJob(it) }
        env.store.updateSettings { s -> s.copy(linkCopies = (listOf(LinkCopy(got.id, got.number, got.name, file, down, tracks.map(::line))) + s.linkCopies.filter { it.id != got.id }).take(MAX_COPIES)) }
        env.log("link", "a copy of a playlist sent by link: ${tracks.size} songs")
        return jobs
    }

    /** The service a new copy goes to unless the person says another, of those in [among]: the only one, or the one used last. Null when nothing tells. */
    fun service(env: Env, among: List<String>): String? {
        val d = env.store.data
        val used = d.settings.linkCopies.mapNotNull { env.store.job(it.jobId)?.target?.provider } + d.jobs.filter { !it.twin && it.lastRunEpoch > 0 }.sortedByDescending { it.lastRunEpoch }.map { it.target.provider }
        return among.singleOrNull() ?: used.firstOrNull { it in among }
    }

    /** Does what [got] says, once the person said yes; nothing when the copy went on meanwhile. The File playlist changes at once, the playlist on the service with the syncs returned, to run in order. */
    fun apply(env: Env, got: Got.Update): List<SyncJob> {
        // Another answer can have been said yes to since this one was read.
        val copy = copies(env).firstOrNull { it.id == got.copy.id }?.takeIf { it.number == got.copy.number } ?: return emptyList()
        val before = LocalFilesProvider.songs(env, copy.file)
        val gone = SongSet(got.remove)
        val left = before.filter { it !in gone }
        val there = SongSet(left)
        val new = got.add.filter { it !in there }.distinctBy { it.id }
        // A song the person had added before it came with a link stays theirs: no link takes it out.
        val had = SongSet(copy.came.map(::track))
        val own = SongSet(before.filter { it !in had })
        // In the order of the link where it has the whole list; what the person added comes after.
        val next = if (got.order == null) left + new else {
            val place = HashMap<String, Int>().also { m -> got.order.forEachIndexed { i, t -> m.putIfAbsent(t.id, i) } }
            (left + new).sortedBy { place[it.id] ?: Int.MAX_VALUE }
        }
        LocalFilesProvider.update(env, LocalFilesProvider.planUpdate(env, copy.file, got.name, FileUpdate.Read(next)))
        env.store.updateSettings { s -> s.copy(linkCopies = s.linkCopies.map { if (it.id == copy.id) it.copy(number = got.number, came = got.came.filter { t -> t !in own }.distinctBy { t -> t.id }.map(::line)) else it }) }
        env.log("link", "a copy updated from a link: +${new.size} -${before.size - left.size}")
        val down = env.store.job(copy.jobId) ?: return emptyList()
        // The person has just seen these songs and said yes: a quarter of a small playlist is no reason to ask again.
        // One whose copy on the service is not known, or any other song missing, still waits for them on the sync.
        env.store.pairState(down)?.let { st ->
            val file = com.xlollx.songport.data.FileStore.sideKey(LocalFilesProvider.id, copy.file)
            val ids = before.filter { it in gone }.mapTo(HashSet()) { it.id }
            val there = if (st.a == file) st.links.filterKeys { it in ids }.values.toSet() else st.links.filterValues { it in ids }.keys
            if (there.isNotEmpty()) env.store.confirmRemovals(down.id, there)
        }
        return listOfNotNull(down, down.linkedJobId?.let { env.store.job(it) })
    }

    // ------------------------------------------------------------------ the files

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(env: Env): Any = locks.computeIfAbsent(env.dataDir.path) { Any() }
    private fun dir(env: Env) = File(env.dataDir, DIR)
    private fun stateFile(env: Env) = File(dir(env), STATE)
    private fun file(env: Env, provider: String, playlistId: String, which: String) = File(dir(env), PlaylistHistory.key(provider, playlistId) + ".$which")
    /** Only of this device, as the keys of the shared playlists: in no backup. */
    internal fun tokenKey(provider: String, playlistId: String) = PREFIX + PlaylistHistory.key(provider, playlistId)
    internal fun isKey(id: String) = id.startsWith(PREFIX)

    private fun identity(env: Env, s: Sent): Identity? = env.tokens.get(tokenKey(s.provider, s.playlistId))?.accessToken?.let { Identity.of(it) }?.takeIf { it.id == s.id }

    private fun states(env: Env): List<Sent> =
        runCatching { stateFile(env).takeIf { it.isFile }?.let { json.decodeFromString(ListSerializer(Sent.serializer()), it.readText()) } }.getOrNull().orEmpty()

    private fun write(env: Env, l: List<Sent>) = AtomicFiles.write(stateFile(env), json.encodeToString(ListSerializer(Sent.serializer()), l))
}
