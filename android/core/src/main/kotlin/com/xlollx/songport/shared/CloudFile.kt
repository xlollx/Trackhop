package com.xlollx.songport.shared

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/*
 * "A file in your cloud": whoever writes in a group keeps ONE file in their own cloud (Google Drive,
 * Dropbox, Nextcloud, any place that shares a file by link), Trackhop rewrites it, and the others read
 * it by its link. No account for who reads, no permission asked of the cloud: the file is the user's,
 * put there with the system's "save as" screen or in a folder the cloud's program keeps in step.
 *
 *  - The file holds what a member would publish on an encrypted channel ([NtfyTransport]): their
 *    [MemberFile], whole, gzipped and sealed with the group's key, here in one piece and with no end
 *    date. The cloud, and whoever finds the link, sees random-looking text.
 *  - One file may serve several groups (a collection's playlists): one sealed entry each ([CloudBundle]).
 *  - Every writer has a file, and says in it the links of the others ([CloudLink], signed by its owner):
 *    one link leads to all of them. A new curator's link is given once to somebody who has a file.
 *  - Who has no file only reads: nobody learns that they follow, the cloud's owner aside.
 *  - A cloud may hand out an old copy for a while. Each entry carries a number that only grows, signed
 *    by its author: a copy older than the one already read is left out, and never makes the group go back.
 */

/** The file: what each group's entry holds is sealed; the rest says only that Trackhop writes here. */
@Serializable
data class CloudBundle(
    /** Made with the file: how a pasted link is known to lead to it. */
    val id: String = "",
    val groups: Map<String, String> = emptyMap(),
) {
    fun text(): ByteArray = (HEAD + codec.encodeToString(serializer(), this) + "\n").toByteArray(Charsets.UTF_8)

    companion object {
        const val HEAD = "TRACKHOP-CLOUD 1 Written by Trackhop (https://trackhop.org) after each sync: do not edit, move or delete.\n"
        private const val MARK = "TRACKHOP-CLOUD 1 "
        /** Larger than this, a file is not read. */
        const val MAX_BYTES = 12 * 1024 * 1024
        internal val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun new() = CloudBundle(NtfyWire.newSnap())

        /** Whether [b] was written by Trackhop, or by nobody: also what a write cut short left of it. */
        fun ours(b: ByteArray): Boolean = b.toString(Charsets.UTF_8).let { it.startsWith(MARK) || MARK.startsWith(it) }

        /** The bundle in [b], or null: a page to sign in, a file cut short, something else. One line: what an app left of a longer text after it is not read. */
        fun parse(b: ByteArray): CloudBundle? {
            val text = b.toString(Charsets.UTF_8)
            if (!text.startsWith(MARK)) return null
            return runCatching { codec.decodeFromString(serializer(), text.substringAfter('\n').substringBefore('\n')) }.getOrNull()
        }
    }
}

/** Where a member's file is read, said by them ([sig]): nobody can send the others elsewhere in their name. */
@Serializable
data class CloudLink(val member: String, val url: String, val at: Long, val sig: String = "") {
    fun signedBytes(groupId: String): ByteArray = canon("trackhop-cloud-link-1", groupId, member, url, at)
    fun signed(groupId: String, me: Identity): CloudLink = copy(member = me.id).let { it.copy(sig = me.sign(it.signedBytes(groupId))) }
    fun good(groupId: String): Boolean =
        KEY_TEXT.matches(member) && SIG_TEXT.matches(sig) && at > 0 && CloudLinks.valid(url) && signedBy(member, signedBytes(groupId), sig)
}

/** What is sealed in a group's entry: [body] (a [CloudBody]) with its author's signature and growing number. */
@Serializable
data class CloudEntry(val by: String, val seq: Long, val body: String, val sig: String = "") {
    private fun signedBytes(groupId: String) =
        canon("trackhop-cloud-1", groupId, by, seq, B64.encode(MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8))))
    fun signed(groupId: String, me: Identity): CloudEntry = copy(by = me.id).let { it.copy(sig = me.sign(it.signedBytes(groupId))) }
    fun good(groupId: String): Boolean = KEY_TEXT.matches(by) && SIG_TEXT.matches(sig) && seq > 0 && signedBy(by, signedBytes(groupId), sig)
}

@Serializable
data class CloudBody(val file: MemberFile, val cards: List<MemberCard> = emptyList(), val links: List<CloudLink> = emptyList())

/** This device's own cloud file: a path, or an Android document's address. */
interface CloudDocument {
    /** What it holds, or null when it is gone, not readable or larger than [max]. */
    fun read(max: Int): ByteArray?
    /** Whether nothing is in it: just made, or gone. A file that cannot be read, or too large to, is not. */
    fun empty(): Boolean
    /** Its content replaced, the file staying the same one (its link goes on working). */
    fun write(bytes: ByteArray)
}

/** A file in a folder the cloud's program keeps in step (Desktop, Docker). */
class PathDocument(private val file: File) : CloudDocument {
    override fun read(max: Int): ByteArray? = runCatching { if (!file.isFile || file.length() > max) null else file.readBytes() }.getOrNull()

    override fun empty(): Boolean = !file.exists() || file.isFile && file.length() == 0L

    // Written over, not put in its place: a cloud's program may take another file under the same name for a new one, with a new link.
    override fun write(bytes: ByteArray) { file.absoluteFile.parentFile?.mkdirs(); file.writeBytes(bytes) }
}

/** How a reference to the user's file becomes a [CloudDocument]: the platform sets it. */
object CloudDocuments {
    @Volatile var opener: (String) -> CloudDocument = { PathDocument(File(it)) }
    fun open(ref: String): CloudDocument = opener(ref)
}

/** Making the user's file and trying its link, before a group rests on them. */
object CloudFiles {
    enum class Link { OK, INVALID, /** A page answers, not the file: it asks to sign in, or the link is not open to everyone. */ NOT_OPEN, /** Another file, or an older copy from before this one was made. */ OTHER_FILE, UNREACHABLE }

    /** Gives [ref] its first content, unless Trackhop writes there already (a file used by another group). */
    fun prepare(ref: String) {
        val doc = CloudDocuments.open(ref)
        if (doc.read(CloudBundle.MAX_BYTES)?.let(CloudBundle::parse)?.id?.isNotEmpty() == true) return
        // The user's own file, chosen by mistake: never written over, also when it is too large to read.
        if (!doc.empty()) throw IOException("not an empty file")
        doc.write(CloudBundle.new().text())
    }

    /** Whether [link] gives the file at [ref] to anyone, tried as somebody who follows would. */
    fun check(ref: String, link: String): Link {
        if (!CloudLinks.valid(link.trim())) return Link.INVALID
        val mine = CloudDocuments.open(ref).read(CloudBundle.MAX_BYTES)?.let(CloudBundle::parse) ?: return Link.OTHER_FILE
        val direct = CloudLinks.direct(link.trim()) ?: return Link.INVALID
        val got = try {
            CloudNet(direct).get(direct, CloudBundle.MAX_BYTES)
        } catch (e: CloudNet.Status) {
            return if (e.code in 500..599 || e.code == 429) Link.UNREACHABLE else Link.NOT_OPEN
        } catch (e: IOException) {
            return Link.UNREACHABLE
        }
        val there = CloudBundle.parse(got) ?: return Link.NOT_OPEN
        return if (there.id == mine.id) Link.OK else Link.OTHER_FILE
    }

    private val locks = ConcurrentHashMap<String, Any>()

    /** One group's entry in the file at [ref] changed, the others' left as they are. */
    internal fun update(ref: String, groupId: String, sealed: String) = synchronized(locks.getOrPut(ref) { Any() }) {
        val doc = CloudDocuments.open(ref)
        // Unreadable now: begun again; the other groups see their entry missing and write it with their next sync.
        val there = doc.read(CloudBundle.MAX_BYTES)
        // Something else has come in its place, under the same name: that is the user's, and is left alone.
        if (if (there == null) !doc.empty() else !CloudBundle.ours(there)) throw IOException("the file holds something else")
        val old = there?.let(CloudBundle::parse) ?: CloudBundle.new()
        val bytes = old.copy(groups = old.groups + (groupId to sealed)).text()
        if (bytes.size > CloudBundle.MAX_BYTES) throw IOException("the file would be larger than ${CloudBundle.MAX_BYTES / 1024 / 1024} MB")
        doc.write(bytes)
    }
}

/** What this device knows of a group's files, kept between runs. */
@Serializable
data class CloudState(
    /** The newest link each member said, by member. */
    val links: Map<String, CloudLink> = emptyMap(),
    /** Links given by hand (the invite's, a new curator's) whose file has not said yet whose it is. */
    val given: List<String> = emptyList(),
    /** The number of the newest entry read of each member. */
    val seen: Map<String, Long> = emptyMap(),
    val seq: Long = 0,
    /** The fingerprint of what this member's entry says now. */
    val wrote: String = "",
    /** This member's own link. */
    val own: String = "",
    val cards: Map<String, MemberCard> = emptyMap(),
    /** The links that could not be read last time, with why: [GONE], [OLD], [CLOSED]. */
    val trouble: Map<String, String> = emptyMap(),
) {
    companion object {
        const val GONE = "gone"
        const val OLD = "old"
        const val CLOSED = "closed"
    }
}

/** The members' own cloud files as a group's transport (see the top of this file). [address]: the link that came first. */
class CloudFileTransport(
    private val env: Env, private val group: SharedGroup, private val address: String, groupKey: String, private val me: Identity,
    /** The file this member writes, or blank: they only read. */
    private val ref: String,
) : GroupTransport {
    private val groupId = group.id
    private val key = NtfyKey.of(groupKey) ?: throw IOException("not a group key")
    private var state = load(env, groupId)
    /** This member's own file is what could not be written. */
    private var ownFile = false

    private fun aad() = canon("trackhop-cloud-1", groupId)

    private fun seal(e: CloudEntry): String = B64.encode(key.seal(NtfyWire.gzip(CloudBundle.codec.encodeToString(CloudEntry.serializer(), e).toByteArray(Charsets.UTF_8)), aad()))

    private fun open(sealed: String): Pair<CloudEntry, CloudBody>? {
        val raw = B64.decode(sealed)?.let { key.open(it, aad()) }?.let { NtfyWire.gunzip(it, MAX_ENTRY) } ?: return null
        val entry = runCatching { CloudBundle.codec.decodeFromString(CloudEntry.serializer(), raw.toString(Charsets.UTF_8)) }.getOrNull()?.takeIf { it.good(groupId) } ?: return null
        val body = runCatching { CloudBundle.codec.decodeFromString(CloudBody.serializer(), entry.body) }.getOrNull() ?: return null
        // The signature is the entry's author's: a file cannot carry another member's word as its own.
        return (entry to body).takeIf { body.file.format >= 1 && body.file.card.groupId == groupId && body.file.card.member == entry.by && body.file.events.size <= FolderTransport.MAX_EVENTS }
    }

    override fun readAll(first: Set<String>): List<MemberFile> {
        val out = ArrayList<MemberFile>()
        val links = HashMap(state.links)
        val given = ArrayList((listOf(address) + state.given).filter { it != state.own }.distinct())
        val seen = HashMap(state.seen)
        val cards = HashMap(state.cards)
        val trouble = HashMap<String, String>()
        val done = HashSet<String>()
        if (state.own.isNotEmpty()) done += state.own
        var read = 0
        // The curators' files before the others'; a link learned on the way is read in the same go.
        while (done.size <= MAX_FILES) {
            val url = given.firstOrNull { it !in done }
                ?: links.values.filter { it.member != me.id && it.url !in done }.minWithOrNull(compareBy<CloudLink> { it.member !in first }.thenBy { it.member })?.url ?: break
            done += url
            val bundle = try {
                fetch(url, mine = group.createdHere && url == address)
            } catch (e: IOException) {
                trouble[url] = if (e is CloudNet.Status) CloudState.GONE else e.message.orEmpty().take(80)
                env.log("shared", "${group.name}: a file at ${CloudLinks.service(url)} not read: ${e.message?.take(120)}")
                continue
            }
            if (bundle == null) { trouble[url] = CloudState.CLOSED; continue }
            val (entry, body) = bundle.groups[groupId]?.let(::open) ?: run { trouble[url] = CloudState.GONE; null } ?: continue
            read++
            if (entry.by == me.id) continue
            if (entry.seq < (seen[entry.by] ?: 0)) {
                trouble[url] = CloudState.OLD
                env.log("shared", "${group.name}: ${CloudLinks.service(url)} gave an older copy, left out")
                continue
            }
            seen[entry.by] = entry.seq
            out += body.file
            body.cards.filter { it.groupId == groupId && it.wellFormed() }.take(SharedGroups.MAX_MEMBERS).forEach { c -> if (c.at > (cards[c.member]?.at ?: 0) && c.verifies()) cards[c.member] = c }
            (body.links.take(MAX_FILES)).forEach { l -> if (l.member != me.id && l.at > (links[l.member]?.at ?: 0) && l.good(groupId)) links[l.member] = l }
            // Whose it is is known now: their own signed word takes its place.
            if (links[entry.by]?.url == url) given.remove(url)
        }
        // The creator, or whoever has a file, goes on with what they have; for who only reads, none read is no answer.
        if (read == 0 && trouble.isNotEmpty() && !group.createdHere) throw IOException("none of ${trouble.size} files read")
        val kept = links.values.sortedWith(compareBy<CloudLink> { it.member !in first }.thenByDescending { it.at }).take(MAX_FILES).associateBy { it.member }
        state = state.copy(links = kept, given = given.filter { it != address }.take(MAX_FILES), seen = seen, cards = cards, trouble = trouble)
        return out + cards.values.map { MemberFile(card = it) }
    }

    override fun publish(member: String, file: MemberFile, written: Int): Int {
        if (ref.isBlank()) return written.also { keep() }
        val own = state.own.ifBlank { address }
        val mine = state.links[me.id]?.takeIf { it.url == own } ?: CloudLink(me.id, own, maxOf(SharedGroups.clock(), (state.links[me.id]?.at ?: 0) + 1)).signed(groupId, me)
        val links = state.links + (me.id to mine)
        // A playlist no longer shared: its songs go from the file, only the word that it ended stays.
        val said = if (group.follow && file.card.left) file.copy(events = emptyList()) else file
        val body = CloudBundle.codec.encodeToString(
            CloudBody.serializer(),
            CloudBody(FolderTransport.bounded(said), if (group.follow) emptyList() else state.cards.values.filter { it.member != me.id }.sortedBy { it.member }, links.values.sortedBy { it.member }),
        )
        val print = B64.encode(MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)))
        ownFile = true
        val there = print == state.wrote && CloudDocuments.open(ref).read(CloudBundle.MAX_BYTES)?.let(CloudBundle::parse)?.groups?.containsKey(groupId) == true
        if (!there) {
            // From the clock, so that a device put back from an old copy of its data goes on above what the others have read.
            val seq = maxOf(state.seq + 1, SharedGroups.clock() / 1000)
            CloudFiles.update(ref, groupId, seal(CloudEntry(me.id, seq, body).signed(groupId, me)))
            state = state.copy(seq = seq, wrote = print)
        }
        ownFile = false
        state = state.copy(links = links, own = own)
        save(env, groupId, state)
        return written
    }

    override fun keep() = save(env, groupId, state)

    override fun unreachable(env: Env, group: SharedGroup): String =
        if (ownFile) env.text("shared_error_cloud_own", group.name) else env.text("shared_error_cloud_link", CloudLinks.service(address))

    companion object {
        /** The files read in one go at most. */
        const val MAX_FILES = 20
        private const val MAX_ENTRY = 16 * 1024 * 1024
        /** The same file is not asked for again within this: a collection's playlists share one. */
        private const val FRESH_MS = 30_000L

        private class Read(val at: Long, val bundle: CloudBundle?)
        private val recent = ConcurrentHashMap<String, Read>()

        /** The bundle at [link]; null: something answers that is not one (a page to sign in). [mine]: the user's own address. */
        private fun fetch(link: String, mine: Boolean): CloudBundle? {
            val now = System.nanoTime() / 1_000_000
            recent[link]?.takeIf { now - it.at < FRESH_MS && !CloudNet.testing }?.let { return it.bundle }
            val direct = CloudLinks.direct(link) ?: throw IOException("not an address")
            val got = CloudBundle.parse(CloudNet(if (mine) direct else null).get(direct, CloudBundle.MAX_BYTES))
            recent.values.removeIf { now - it.at >= FRESH_MS }
            recent[link] = Read(now, got)
            return got
        }

        private fun file(env: Env, groupId: String) = File(File(File(env.dataDir, "shared"), "cloud"), "$groupId.json")

        fun load(env: Env, groupId: String): CloudState =
            runCatching { CloudBundle.codec.decodeFromString(CloudState.serializer(), file(env, groupId).readText()) }.getOrNull() ?: CloudState()

        internal fun save(env: Env, groupId: String, s: CloudState) = AtomicFiles.write(file(env, groupId), CloudBundle.codec.encodeToString(CloudState.serializer(), s))

        fun forget(env: Env, groupId: String) { file(env, groupId).delete() }
    }
}

/**
 * A folder whose files are sealed with the group's key: for a folder reached by a public link, where
 * whoever finds the link, and the cloud, must read nothing. A file that does not open is as if it were not there.
 */
class SealedFolder(private val inner: GroupFolder, groupKey: String, private val groupId: String) : GroupFolder {
    private val key = NtfyKey.of(groupKey) ?: throw IOException("not a group key")
    private fun aad(name: String) = canon("trackhop-folder-1", groupId, name)

    override fun list(): List<String> = inner.list()
    override fun read(name: String, max: Int): ByteArray? = inner.read(name, max)?.let { key.open(it, aad(name)) }?.let { NtfyWire.gunzip(it, max) }
    override fun write(name: String, bytes: ByteArray) = inner.write(name, key.seal(NtfyWire.gzip(bytes), aad(name)))
}

/** The user's cloud as a way to meet, set up from a form (the app's, a page's, a call's). */
object CloudWays {
    /**
     * The address a new group meets at, checked before anything rests on it: the link of the user's file at
     * [ref], tried as whoever follows would, or of a folder everybody may write in. What is wrong is said in the user's words.
     */
    fun ready(env: Env, transport: String, ref: String, link: String, password: String = ""): String {
        val at = link.trim()
        fun no(name: String, vararg args: Any): Nothing = throw ProviderException(env.text(name, *args))
        if (!CloudLinks.valid(at)) no("shared_cloud_err_link")
        if (transport == Invite.DAV) {
            if (CloudLinks.url(at)?.let(CloudLinks::shareToken) == null) no("shared_dav_err")
            DavFolder.trouble(at, password)?.let { e ->
                env.log("shared", "a folder on ${CloudLinks.service(at)} not taken: ${e.message?.take(160)}")
                if (e is DavFolder.Closed) no("shared_dav_err") else no("shared_error_dav", CloudLinks.service(at))
            }
            return at
        }
        prepare(env, ref)
        when (CloudFiles.check(ref, at).also { env.log("shared", "the link of the user's file on ${CloudLinks.service(at)}: $it") }) {
            CloudFiles.Link.OK -> return at
            CloudFiles.Link.INVALID -> no("shared_cloud_err_link")
            CloudFiles.Link.NOT_OPEN -> no("shared_cloud_err_closed", CloudLinks.service(at))
            CloudFiles.Link.OTHER_FILE -> no("shared_cloud_err_other")
            CloudFiles.Link.UNREACHABLE -> no("shared_cloud_err_wait", CloudLinks.service(at))
        }
    }

    /** The file just chosen gets its first content, so that there is something to share. */
    fun prepare(env: Env, ref: String) {
        try {
            CloudFiles.prepare(ref)
        } catch (e: Exception) {
            env.log("shared", "the user's file not written: ${e.message?.take(160)}")
            throw ProviderException(env.text("shared_cloud_err_write"))
        }
    }

    /** The user's file and its link, when they made one already: one file serves every group. */
    fun mine(env: Env): Pair<String, String>? = (env.store.data.groups + env.store.data.collections.map { it.list }).filter { it.cloudFile.isNotBlank() }
        .maxByOrNull { it.joinedAt }?.let { g -> g.cloudFile to CloudFileTransport.load(env, g.id).own.ifBlank { g.folder } }
}
