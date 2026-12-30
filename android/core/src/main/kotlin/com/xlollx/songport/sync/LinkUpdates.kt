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
 * nothing. The state is this device's alone and in no backup: two devices would number their messages alike.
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
    private const val MAX_PARTS = 60
    private const val MAX_PART_FILES = 200
    private const val PARTS_KEPT_MS = 30 * 24 * 60 * 60_000L

    // ------------------------------------------------------------------ who sends

    /** A playlist whose changes are offered to be told. [number]: the last message's, 0 when none was sent yet; [twins]: the services of that one. */
    @Serializable
    data class Sent(
        val provider: String, val playlistId: String, val name: String, val id: String, val number: Int = 0, val twins: String = "", val since: Long = 0,
        /** The songs' sum the person did not want to tell: offered again only once the playlist is another. */
        val quiet: String = "",
        /** Off: nothing is told and its links are plain ones; the key and the number stay, so that it can go on. */
        val on: Boolean = true,
    ) {
        val ref: Pair<String, String> get() = provider to playlistId
    }

    /** The message that would go now: [number], what changed since the one before, and the whole list. */
    class Message internal constructor(val sent: Sent, val number: Int, val before: List<Track>, val tracks: List<Track>, val twins: List<LinkTwins.Twin>, private val me: Identity) {
        val change: SongSet.Difference = if (number == 1) SongSet.Difference(emptyList(), emptyList()) else SongSet.difference(before, tracks)
        private val by = UniversalLink.Sending(me, number, change.came.mapTo(HashSet()) { it.id }, change.went)

        /** The whole list, in as many links as it takes. */
        fun links(follow: String = ""): List<UniversalLink.Built> = UniversalLink.buildParts(sent.name, tracks, twins = twins, follow = follow, update = by)

        /** For who has the playlist already: the whole list where one link holds it, else its changes alone, else the whole list again. */
        fun update(): List<UniversalLink.Built> = links().let { all ->
            if (all.size == 1 || number == 1) all
            else UniversalLink.buildChanges(sent.name, change.came, tracks.count { it.kind.isEmpty() && it.title.isNotBlank() }, by)?.let(::listOf) ?: all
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

    /**
     * The message for the playlist as it is now ([tracks]; null: as it was last read). Nothing is kept: [commit] does,
     * once the message is handed to an app. A playlist unchanged since the last message gives that message again.
     * Null when there is nothing to go by, or this device lost the key.
     */
    fun prepare(env: Env, sent: Sent, tracks: List<Track>? = null, twins: List<LinkTwins.Twin>? = null): Message? = synchronized(lock(env)) {
        val me = identity(env, sent) ?: return null
        fun kept(which: String) = SongFile.read(file(env, sent.provider, sent.playlistId, which))?.second
        val last = kept("sent")
        val now = tracks ?: kept("now") ?: last ?: return null
        val same = twins ?: LinkTwins.read(sent.twins.split(':'))
        if (sent.number == 0 || last == null) return Message(sent, sent.number + 1, emptyList(), now, same, me)
        return if (SongSet.difference(last, now).none) Message(sent, sent.number, kept("before") ?: last, now, same, me)
        else Message(sent, sent.number + 1, last, now, same, me)
    }

    /** [m] was handed to the person's app: the next message starts from it, and its news are no news any more. */
    fun commit(env: Env, m: Message, now: Long = System.currentTimeMillis()) {
        synchronized(lock(env)) {
            val s = states(env).firstOrNull { it.ref == m.sent.ref && it.id == m.sent.id } ?: return
            if (m.number < s.number) return
            fun keep(which: String, tracks: List<Track>) = SongFile.write(file(env, s.provider, s.playlistId, which), SongFile.Head(s.provider, s.playlistId, s.name, tracks.size, SongFile.sum(tracks)), tracks, now)
            if (m.number > s.number) keep("before", m.before)
            keep("sent", m.tracks); keep("now", m.tracks)
            write(env, states(env).map { if (it.ref == s.ref) s.copy(number = m.number, quiet = "", twins = LinkTwins.write(m.twins).removePrefix(":")) else it })
        }
        PlaylistNotices.markSeen(env, PlaylistNotices.entries(env).filter { it.of(PlaylistNotices.Kind.SENT, m.sent.provider, m.sent.playlistId) }.map { it.id })
    }

    /** The offer for the playlist as it is now was put aside. */
    fun notNow(env: Env, provider: String, playlistId: String) {
        synchronized(lock(env)) {
            val sum = SongFile.head(file(env, provider, playlistId, "now"))?.sum.orEmpty()
            write(env, states(env).map { if (it.ref == provider to playlistId) it.copy(quiet = sum) else it })
        }
        PlaylistNotices.remove(env, PlaylistNotices.Kind.SENT, provider, playlistId)
    }

    /**
     * [tracks] is what the service lists for the playlist now, whole: where its changes are to be told, what differs
     * from the last message is among the news about playlists. Called at every reading; asks nobody.
     */
    fun note(env: Env, provider: String, playlistId: String, name: String, tracks: List<Track>, now: Long = System.currentTimeMillis()) {
        val s = of(env, provider, playlistId)?.takeIf { it.number > 0 } ?: return
        runCatching {
            val d = synchronized(lock(env)) {
                val last = SongFile.read(file(env, provider, playlistId, "sent"))?.second ?: return
                // Nothing at all where there were songs: a service's bad day, not news.
                if (tracks.isEmpty() && last.isNotEmpty()) return
                SongFile.write(file(env, provider, playlistId, "now"), SongFile.Head(provider, playlistId, name, tracks.size, SongFile.sum(tracks)), tracks, now)
                if (name.isNotBlank() && name != s.name) write(env, states(env).map { if (it.ref == s.ref) it.copy(name = name.take(200)) else it })
                if (s.quiet == SongFile.sum(tracks)) return
                SongSet.difference(last, tracks)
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
        val s = of(env, job.target.provider, id)?.takeIf { it.number > 0 } ?: return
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
        /** [copy] would get [add] and lose [remove]; [came]: all that came with the links after it. */
        class Update internal constructor(override val name: String, val copy: LinkCopy, val add: List<Track>, val remove: List<Track>, internal val came: List<Track>, internal val number: Int, internal val order: List<Track>?) : Got
        /** The copy has this already, or something newer. */
        class Same internal constructor(override val name: String) : Got
        /** Changes alone, and what they follow is not here: the whole playlist must be asked for. */
        class Missing internal constructor(override val name: String) : Got
        /** One of the links of a long playlist: [have] of [of] are here. */
        class Part internal constructor(override val name: String, val have: Int, val of: Int) : Got
    }

    /** The links in [text] that can be followed by another one. */
    private fun links(text: String): List<Pair<String, UniversalLink.Shared>> =
        UniversalLink.IN_TEXT.findAll(text).take(MAX_PARTS).mapNotNull { m -> UniversalLink.parse(m.groupValues[1])?.takeIf { it.update != null }?.let { m.groupValues[1] to it } }.toList()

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
            val got = parts(env, all.filter { it.second.update == up }, up, last.parts, now)
            if (got.size < last.parts) return Got.Part(name, got.size, last.parts)
            got.flatMap { it.items }
        }
        val tracks = items.filter { it.title.isNotBlank() }.map(::track)
        if (copy == null) return Got.New(name, tracks, up.id, up.number)
        val d = SongSet.difference(had, tracks)
        return Got.Update(name, copy, d.came.filter { it !in here }, d.went.filter { it in here }, tracks, up.number, tracks)
    }

    /** The parts of message [up] that are here, these ones among them, in their order. */
    private fun parts(env: Env, given: List<Pair<String, UniversalLink.Shared>>, up: UniversalLink.Update, of: Int, now: Long): List<UniversalLink.Shared> {
        if (of > MAX_PARTS) return emptyList()
        val dir = File(dir(env), PARTS)
        val key = PlaylistHistory.key(up.id, up.number.toString())
        val here = given.associate { it.second.part to it.second }.toSortedMap()
        synchronized(lock(env)) {
            for ((fragment, s) in given) if (s.part in 1..of) AtomicFiles.write(File(dir, "$key-${s.part}"), fragment)
            val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
            files.filterIndexed { i, f -> i >= MAX_PART_FILES || now - f.lastModified() > PARTS_KEPT_MS }.forEach { it.delete() }
            for (n in 1..of) if (n !in here) File(dir, "$key-$n").takeIf { it.isFile }?.let { f -> UniversalLink.parse(f.readText()) }?.takeIf { it.update == up && it.part == n }?.let { here[n] = it }
        }
        return here.filterKeys { it in 1..of }.values.toList()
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

    /** Does what [got] says: the File playlist changes at once, the playlist on the service with the syncs returned, to run in order. */
    fun apply(env: Env, got: Got.Update): List<SyncJob> {
        val copy = got.copy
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
