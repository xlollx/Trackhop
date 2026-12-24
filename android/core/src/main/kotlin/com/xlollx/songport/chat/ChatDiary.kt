package com.xlollx.songport.chat

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.ServiceSearch
import com.xlollx.songport.sync.TargetLocks
import com.xlollx.songport.sync.WholeListing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * The song diary: the new songs of the playlists chosen for a chat ([MusicChat.diary]), written there by
 * the user's own bot with a link to each on the services they use. An archive that writes itself.
 *
 * A playlist is looked at after a sync that touched it and once an hour otherwise. What it holds at the
 * first look is known, not news. A song is news once: not again when it goes and comes back, when a
 * server gives its library new ids, or when it came from that very chat. One message a look, not one a
 * song; what does not fit in Telegram's message goes in another, and past [MESSAGES] at the next look.
 * A song counts as written only when Telegram took the message it is in.
 */
object ChatDiary {
    /** The playlists one chat can have. */
    const val MAX = 20
    private const val EVERY_MS = 3_600_000L
    /** Telegram's message holds 4096 characters and 100 links; the rest is headroom. */
    private const val CHARS = 3_800
    private const val LINKS = 95
    private const val MESSAGES = 4
    private const val SERVICES = 4
    /** A chat takes about a message a second. */
    @Volatile internal var paceMs = 1_100L

    @Serializable
    private data class Known(val looked: Long = 0, val version: String? = null, val soon: Boolean = false, val songs: Set<String> = emptySet(), val error: String? = null, val count: Int = 0)

    private val json = Json { ignoreUnknownKeys = true }
    private val writing = Any()

    private fun prefix(channel: String) = "diary-$channel-"
    private fun file(env: Env, channel: String, ref: PlaylistRef) = File(ChatBooks.dir(env), prefix(channel) + hash("${ref.provider}|${ref.playlistId}") + ".json")
    private fun hash(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
    private fun files(env: Env, channel: String) = ChatBooks.dir(env).listFiles { f -> f.name.startsWith(prefix(channel)) }.orEmpty().toList()

    private fun read(f: File): Known? = f.takeIf { it.isFile }?.let { runCatching { json.decodeFromString(Known.serializer(), it.readText()) }.getOrNull() }
    private fun change(f: File, block: (Known) -> Known): Known = synchronized(writing) {
        val old = read(f)
        block(old ?: Known()).also { if (it != old) AtomicFiles.write(f, json.encodeToString(Known.serializer(), it)) }
    }

    /** Forgets the playlists no longer in [chat]'s diary: chosen again, they start from what they hold then. */
    internal fun tidy(env: Env, chat: MusicChat) {
        val keep = chat.diary.mapTo(HashSet()) { file(env, chat.channel, it).name }
        files(env, chat.channel).filter { it.name !in keep }.forEach { it.delete() }
    }

    internal fun forget(env: Env, channel: String) = files(env, channel).forEach { it.delete() }

    /** Why the last look at [ref] for [chat] came to nothing, in words; null when it went well or none was made. */
    fun error(env: Env, chat: MusicChat, ref: PlaylistRef): String? = read(file(env, chat.channel, ref))?.error

    /** A run of [job] may have changed a playlist of a diary: looked at the next time, not in an hour. */
    internal fun touched(env: Env, job: SyncJob) {
        val sides = listOfNotNull(TargetLocks.key(job.target), TargetLocks.key(job.source))
        for (chat in MusicChats.all(env)) for (ref in chat.diary) if (TargetLocks.key(ref) in sides) {
            // Not looked at yet: its first look is due anyway, and only learns what is there.
            file(env, chat.channel, ref).takeIf { it.isFile }?.let { f -> change(f) { it.copy(soon = true) } }
        }
    }

    private val looking = Mutex()

    /** Every playlist whose look is due, one after another; how many songs were written. Never throws. */
    suspend fun run(env: Env, now: Long = System.currentTimeMillis()): Int {
        if (!looking.tryLock()) return 0
        try {
            var n = 0
            for ((chat, channel) in MusicChats.ready(env)) for (ref in chat.diary) {
                val f = file(env, chat.channel, ref)
                val k = read(f)
                if (k != null && !k.soon && now - k.looked in 0 until EVERY_MS) continue
                try {
                    n += look(env, chat, channel, ref, f, k, now)
                    change(f) { it.copy(error = null) }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    val why = Notify.errorText(e.message ?: e.javaClass.simpleName)
                    env.log("chat", "diary: ${ref.provider}: $why")
                    change(f) { it.copy(looked = now, soon = false, error = why) }
                }
            }
            return n
        } finally { looking.unlock() }
    }

    private suspend fun look(env: Env, chat: MusicChat, channel: Notify.Channel, ref: PlaylistRef, f: File, k: Known?, now: Long): Int {
        val id = ref.playlistId ?: return 0
        val p = Providers.byId(ref.provider) ?: throw IllegalStateException(env.text("chat_diary_no_service", ref.playlistName))
        if (!p.canRead(env, id)) throw IllegalStateException(env.text("error_not_connected", p.label(env)))
        val version = p.playlistVersion(env, id)
        if (k != null && version != null && version == k.version) { change(f) { it.copy(looked = now, soon = false) }; return 0 }
        // The first look decides what is no news: with no count from the service, two answers have to agree on it.
        val first = k == null || k.looked == 0L
        val got = WholeListing.read(env, p, id, k?.count ?: 0, certain = first)
        if (got.gone) throw IllegalStateException(env.text("error_source_gone", ref.playlistName, p.label(env)))
        // Not given whole: what is missing now would be news the next time it comes.
        if (!got.whole && !(got.unsure && k != null)) { change(f) { it.copy(looked = now, soon = false) }; return 0 }
        val songs = got.tracks.filter { it.kind.isEmpty() && it.title.isNotBlank() }
        if (k == null || first) {
            change(f) { it.copy(looked = now, version = version, soon = false, songs = songs.flatMapTo(HashSet(), ::marks), count = got.tracks.size) }
            return 0
        }
        val here = fromThisChat(env, chat, p, id)
        val (own, new) = songs.filter { s -> marks(s).none { it in k.songs } }.distinctBy { marks(it).last() }.partition { it.id in here }
        val name = got.entry?.name?.ifBlank { null } ?: ref.playlistName
        val parts = messages(env, name, new.map { line(env, p, it) })
        var written = 0
        var from = 0
        for ((i, part) in parts.withIndex()) {
            if (i >= MESSAGES) break
            if (i > 0) delay(paceMs)
            if (MusicChats.say(env, channel, part.text, preview = new.size == 1) != MusicChats.Sent.YES) break
            val done = new.subList(from, from + part.songs)
            from += part.songs; written += part.songs
            change(f) { it.copy(songs = it.songs + done.flatMap(::marks)) }
        }
        // Not all of them went: the version is not the one written down, so the next look reads it again.
        val all = written == new.size
        change(f) { it.copy(looked = now, soon = !all, version = version.takeIf { _ -> all }, songs = it.songs + own.flatMap(::marks) + if (all) songs.flatMap(::marks) else emptyList(), count = got.tracks.size) }
        if (written > 0) env.log("chat", "diary: $written songs written")
        return written
    }

    /** What tells a song in the diary: its id, and its name with its first artist. */
    private fun marks(t: Track): List<String> =
        listOf(hash("id|" + t.id), hash("name|" + Matcher.normalizeTitle(t.title).ifBlank { t.title } + "|" + t.artists.firstOrNull()?.let { Matcher.normalizeArtist(it) }.orEmpty()))

    /** The songs of the playlist [id] of [p] that a sync brought there from this very chat. */
    private fun fromThisChat(env: Env, chat: MusicChat, p: MusicProvider, id: String): Set<String> {
        val key = TargetLocks.key(PlaylistRef(p.id, id))
        val into = MusicChats.syncs(env, chat.channel).filter { TargetLocks.key(it.target) == key }
        if (into.isEmpty()) return emptySet()
        val side = FileStore.matchTarget(p.id, id)
        return MusicChats.songs(env, chat.channel).mapNotNullTo(HashSet()) { env.store.cachedMatch(ChatProvider.SERVICE, it.track.id, side) }
    }

    // ------------------------------------------------------------------ the message

    internal class Line(val html: String, val chars: Int, val links: Int)
    internal class Part(val text: String, val songs: Int)

    /** "Artist – Title" and its links: on its own service, and on the others the user has. */
    internal fun line(env: Env, p: MusicProvider, t: Track): Line {
        val links = links(env, p, t)
        val name = com.xlollx.songport.sync.LibraryTools.songName(t).take(200)
        val shown = links.joinToString(" · ") { it.first }
        return Line(
            Html.esc(name) + if (links.isEmpty()) "" else "\n" + links.joinToString(" · ") { (n, url) -> "<a href=\"${Html.esc(url)}\">${Html.esc(n)}</a>" },
            name.length + shown.length + 2, links.size,
        )
    }

    /**
     * The song's address on its own service, then on the user's other ones: the very song where a sync has
     * matched it before, else that service's search for it. Nothing is asked of any service for this.
     */
    internal fun links(env: Env, p: MusicProvider, t: Track): List<Pair<String, String>> {
        val out = LinkedHashMap<String, Pair<String, String>>()
        fun add(q: MusicProvider, url: String?) {
            if (url != null && url.startsWith("https://")) out.putIfAbsent(FileStore.service(q.serviceId), com.xlollx.songport.sync.Wrapped.brandName(q.displayName) to url)
        }
        add(p, p.trackUrl(env, t.id))
        for (q in Providers.connectors()) {
            if (out.size >= SERVICES) break
            val service = FileStore.service(q.serviceId)
            if (service in out || (q.requiresAuth && !q.isConnected(env))) continue
            val there = env.store.cachedMatch(p.id, t.id, FileStore.matchTarget(q.id, null))
            add(q, there?.let { q.trackUrl(env, it) } ?: ServiceSearch.SITES.firstOrNull { it.serviceId == q.serviceId || FileStore.service(it.serviceId) == service }?.url(ServiceSearch.query(t.title, t.artistLine)))
        }
        return out.values.toList()
    }

    /** [lines] in as few messages as Telegram allows, each with the playlist's name on top. */
    internal fun messages(env: Env, playlist: String, lines: List<Line>): List<Part> {
        val out = ArrayList<Part>()
        var at = 0
        while (at < lines.size) {
            val head = env.text("chat_diary_title", playlist.take(100), lines.size)
            var chars = head.length + 4; var links = 0; var n = 0
            while (at + n < lines.size) {
                val l = lines[at + n]
                if (n > 0 && (chars + l.chars + 2 > CHARS || links + l.links > LINKS)) break
                chars += l.chars + 2; links += l.links; n++
            }
            out += Part("🎵 <b>" + Html.esc(head) + "</b>\n\n" + lines.subList(at, at + n).joinToString("\n\n") { it.html }, n)
            at += n
        }
        return out
    }
}
