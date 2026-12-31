package com.xlollx.songport.shared

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * A shared playlist this device takes part in. Each member listens on their own service: the group
 * is synced into their own playlist by a two-way pair of syncs, [jobId] (the group into the
 * playlist) and [twinId] (the playlist into the group), so matching, review and the safety checks
 * are the ones every sync has.
 */
@Serializable
data class SharedGroup(
    val id: String,
    val name: String,
    /** The creator's public key, from the invite: the only key whose curators' list counts. */
    val creator: String,
    /** This device's public key in the group; the private one is in the token vault. */
    val me: String,
    /** The group's folder, as [SharedFolders] opens it (a path, an Android folder address); for [Invite.NTFY] and [Invite.SERVER], the server's address. */
    val folder: String,
    /** The folder's name as the user saw it when picking it; for [Invite.NTFY] and [Invite.SERVER], the server's name. */
    val folderName: String = "",
    /** The name the other members see. */
    val myName: String = "",
    /** The service this member listens on, by name, for the members list. */
    val myService: String = "",
    /** As a follower: own additions stay in this member's playlist (true) or are taken out (false: an exact copy). */
    val keepMine: Boolean = false,
    val jobId: String = "",
    val twinId: String = "",
    val joinedAt: Long = 0,
    /** How the members reach each other (see [GroupTransport]). */
    val transport: String = Invite.FOLDER,
    /** When the group's ntfy channel last moved to [folder] here: an older word of a move is not followed. */
    val movedAt: Long = 0,
    /** The collection this playlist came with (see [Collections]): behind the collection's one card, not a card of its own. */
    val collectionId: String = "",
    /**
     * A group of the user's own playlists ([Nway]) whose one main member is only copied from: Trackhop
     * reads its playlist and never writes to it ([Nway.onlyRead]). Set for the groups made from 2.5.0
     * on, and where the user changes who gives; a group saved before keeps bringing its list back to its
     * source, as it did. Says nothing while two or more members are main. 2.4.6 leaves it out: the source is written again there.
     */
    val copyOnly: Boolean = false,
    /** For [Invite.CLOUD]: this member's own file, as [CloudDocuments] opens it; blank: they only read the others'. */
    val cloudFile: String = "",
    /**
     * A playlist one person lets others follow ([Invite.follow]): only its creator writes to it, for good.
     * Who follows sends nothing, so nobody learns that they do, unless they chose a name: that one signed
     * card goes to the creator ([SharedGroups.quiet]) and no other follower's Trackhop keeps it.
     */
    val follow: Boolean = false,
) {
    val createdHere: Boolean get() = creator == me
    /** The invite without its secret part: [SharedTransports.invite] adds an encrypted channel's key, or a server mailbox's. */
    fun invite(): Invite =
        if (Invite.byAddress(transport)) Invite(id, name, creator, transport = transport, server = folder, follow = follow) else Invite(id, name, creator, folderName)
}

/** What this device knows of a group: the merged log and the curators' list, plus a follower's own changes. */
@Serializable
data class GroupState(
    val roster: Roster? = null,
    /** Every valid event known, compacted (see [GroupLog.merge]). */
    val events: List<SharedEvent> = emptyList(),
    /** The newest signed card of each member seen. */
    val members: List<MemberCard> = emptyList(),
    /** The last number this member gave one of their events. */
    val seq: Long = 0,
    /** Per member, the highest event number seen in any file, signed or not: where a new right to write starts. */
    val highest: Map<String, Long> = emptyMap(),
    /** When this device first saw each event, by id: a track's arrival on this device's own clock. */
    val seen: Map<String, Long> = emptyMap(),
    /** A follower keeping their own additions: those tracks (never sent), by key. */
    val own: List<SharedEvent> = emptyList(),
    /** A follower keeping their own additions: group tracks they took out of their playlist, and when. */
    val hidden: Map<String, Long> = emptyMap(),
    /** The hash of the file last written to the folder: an unchanged file is not written again. */
    val written: Int = 0,
    /**
     * When the list of a group of the user's own playlists ([Invite.LOCAL]) started empty although the
     * group was at work before (brought in from a file, its saved list lost), or came back from being
     * run elsewhere: what was removed until then is not known here, and until each main member has
     * given its songs the list is not whole ([NwayRestart.unanswered]). 0 for a list that was always kept here.
     */
    val rebuilt: Long = 0,
    /**
     * When the songs of the list were liked, by key, as this device's own services say ([SharedGroups.tellPlaces]): the
     * order they are written into Liked songs. Kept here only, never signed nor sent.
     */
    val liked: Map<String, Long> = emptyMap(),
)

/**
 * A group's invite, as a link or a QR code: the group, its name, the creator's public key (the
 * key every member trusts for the curators' list) and how the group talks. For the shared folder
 * nothing secret: being able to open the folder is what lets someone in. For an encrypted ntfy
 * channel, the [server] and the group's [key]; for a mailbox on a member's Trackhop server, the
 * [server] and the mailbox's key ("thg_…"): whoever holds the invite reads the group (the key
 * travels after the '#', which a browser never sends to trackhop.org).
 */
data class Invite(
    val groupId: String, val name: String, val creator: String, val folderName: String = "", val transport: String = FOLDER,
    val server: String = "", val key: String = "",
    /**
     * An encrypted channel on an ntfy server that needs sign-in: each member enters their own access
     * token or user name and password, kept in this device's vault. The invite only says so, never carries them.
     */
    val signIn: Boolean = false,
    /**
     * The invite of a collection (see [Collections]): [groupId] is its list of playlists, a group
     * whose entries are the playlists' own invites. Written with another name in the link, so a
     * Trackhop from before collections reads no invite in it, rather than a playlist of playlist names.
     */
    val collection: Boolean = false,
    /** The password of a [DAV] folder's public link, when it has one: whoever holds the invite may read the group anyway. */
    val password: String = "",
    /**
     * Not an invite to a group but to follow one person's playlist ([SharedGroup.follow]): it can also
     * travel inside a universal link ([com.xlollx.songport.sync.UniversalLink]). Under another name in the
     * link too: a Trackhop from before it would join as an ordinary member, which tells the others who it is.
     */
    val follow: Boolean = false,
) {
    /**
     * The group's code, from the creator's key: what the person joining compares with the code on
     * the inviter's group page. A link can be changed on its way (a forwarded message, a QR code
     * stuck over another); one with another key would make its maker the group's creator for
     * whoever joins with it. 100 bits, as 20 characters in four groups of five: finding another key
     * with the same code is out of reach.
     */
    val code: String get() = codeOf(creator)

    fun link(): String = buildString {
        append(BASE).append(if (collection) "c=" else if (follow) "v=$FOLLOW_VERSION&p=" else "g=").append(groupId).append("&k=").append(creator).append("&t=").append(transport)
        append("&n=").append(enc(name.take(MAX_NAME)))
        if (folderName.isNotBlank()) append("&f=").append(enc(folderName.take(MAX_FOLDER)))
        if (byAddress(transport)) append("&s=").append(enc(server)).append("&x=").append(key)
        if (transport == DAV && password.isNotEmpty()) append("&w=").append(enc(password))
        if (transport == NTFY && signIn) append("&a=1")
    }

    /** What follows the "#" of [link]: how a universal link carries it. */
    val fields: String get() = link().removePrefix(BASE)

    companion object {
        /** The version of the invites to follow; one with a higher number needs a newer Trackhop ([newer]). */
        const val FOLLOW_VERSION = 1
        /**
         * All that an invite to follow of this version may say. One with anything else was made by a later Trackhop
         * (a password, several playlists…) and is not followed by half: [newer]. So a new field needs no new version,
         * and a new home for the songs is a new [transport].
         */
        private val FOLLOW_FIELDS = setOf("v", "p", "k", "t", "n", "s", "x", "a")
        const val FOLDER = "folder"
        const val NTFY = "ntfy"
        const val SERVER = "server"
        /** A file in each writer's own cloud, read by its link ([CloudFileTransport]). From 2.6.0 on. */
        const val CLOUD = "cloud"
        /** A Nextcloud or ownCloud folder, by its public link ([DavFolder]). From 2.6.0 on. */
        const val DAV = "dav"
        private const val MAX_PASSWORD = 100

        /** The ways whose invite says where the group is (its address and its key): nothing to pick when joining. */
        fun byAddress(transport: String): Boolean = transport == NTFY || transport == SERVER || transport == CLOUD || transport == DAV

        /** No transport: a group of one user's own playlists, kept on this device (see [Nway]). Never in an invite. */
        const val LOCAL = "local"
        const val BASE = "https://trackhop.org/join#"
        const val MAX_NAME = 60
        const val MAX_FOLDER = 40
        private val ID = Regex("[0-9a-f]{16}")

        private const val CODE_LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        /** A key's group code (see [code]): Crockford base 32 of its SHA-256, no letters that read alike. */
        fun codeOf(creator: String): String {
            val h = java.security.MessageDigest.getInstance("SHA-256").digest(creator.toByteArray(Charsets.UTF_8))
            // The first 100 bits, 5 at a time, most significant first.
            val chars = (0 until 20).map { c ->
                var v = 0
                for (b in c * 5 until c * 5 + 5) v = (v shl 1) or ((h[b / 8].toInt() ushr (7 - b % 8)) and 1)
                CODE_LETTERS[v]
            }.joinToString("")
            return chars.chunked(5).joinToString("-")
        }

        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        private fun dec(s: String) = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

        /** The invite in [text] (a link, alone or inside a message), or null. */
        fun parse(text: String): Invite? {
            val params = paramsOf(text) ?: return null
            val collection = "g" !in params && "c" in params
            val follow = !collection && "g" !in params && "p" in params
            if (follow && (params["v"]?.toIntOrNull() != FOLLOW_VERSION || params["t"] !in PlaylistFollow.WAYS || !params.keys.all { it in FOLLOW_FIELDS })) return null
            val id = (params["g"] ?: params["c"] ?: params["p"])?.takeIf { ID.matches(it) } ?: return null
            val key = params["k"]?.takeIf { KEY_TEXT.matches(it) && B64.decode(it)?.let { k -> k.size == 32 && Ed25519.usableKey(k) } == true } ?: return null
            val name = params["n"]?.let { plainOf(it, MAX_NAME).trim() }?.takeIf { it.isNotEmpty() } ?: return null
            return of(id, name, key, params)?.copy(collection = collection, follow = follow)
        }

        /** The invite's fields in [text]: a join address, or a universal link, which carries only invitations to follow. */
        private fun paramsOf(text: String): Map<String, String>? {
            fun read(at: String) = at.split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to dec(it[1]) } }.toMap()
            Regex("""(?:trackhop\.org/join|songport://join)[#?/]*([^\s]+)""").find(text)?.let { return read(it.groupValues[1]) }
            val link = Regex("""trackhop\.org/open/?#([A-Za-z0-9_-]+)""").find(text)?.groupValues?.get(1) ?: return null
            return com.xlollx.songport.sync.UniversalLink.parse(link)?.follow?.let(::read)?.takeIf { "p" in it && "g" !in it && "c" !in it }
        }

        /**
         * [text] is an invite a newer Trackhop made: a later version, a way to meet or (to follow) a field this one does not
         * know. Said as "update Trackhop", not as a damaged link.
         */
        fun newer(text: String): Boolean {
            val params = paramsOf(text) ?: return false
            val id = params["g"] ?: params["c"] ?: params["p"] ?: return false
            if (!ID.matches(id)) return false
            if ("g" !in params && "c" !in params && !params.keys.all { it in FOLLOW_FIELDS }) return true
            return (params["v"]?.toIntOrNull() ?: FOLLOW_VERSION) > FOLLOW_VERSION || (params["t"] ?: FOLDER).let { it != FOLDER && !byAddress(it) && Regex("[a-z0-9-]{1,20}").matches(it) }
        }

        private fun of(id: String, name: String, key: String, params: Map<String, String>): Invite? {
            return when (val transport = params["t"] ?: FOLDER) {
                FOLDER -> Invite(id, name, key, plainOf(params["f"].orEmpty(), MAX_FOLDER).trim(), transport)
                NTFY -> {
                    // The channel's address and its group key: 32 random bytes, exactly 43 base64url characters.
                    val server = params["s"]?.takeIf { plain(it, 200) }?.trim()?.takeIf { NtfyServer.valid(it) } ?: return null
                    val secret = params["x"]?.takeIf { KEY_TEXT.matches(it) && B64.decode(it)?.size == 32 } ?: return null
                    Invite(id, name, key, transport = transport, server = server, key = secret, signIn = params["a"] == "1")
                }
                SERVER -> {
                    // The Trackhop server's address and the key of the group's mailbox there.
                    val server = params["s"]?.takeIf { plain(it, 200) }?.trim()?.takeIf { NtfyServer.valid(it) } ?: return null
                    val secret = params["x"]?.takeIf { ServerGroupTransport.validKey(it) } ?: return null
                    Invite(id, name, key, transport = transport, server = server, key = secret)
                }
                CLOUD, DAV -> {
                    // The link of the creator's file, or of the group's folder, and the group key.
                    val link = params["s"]?.trim()?.takeIf { CloudLinks.valid(it) && (transport == CLOUD || CloudLinks.url(it)?.let(CloudLinks::shareToken) != null) } ?: return null
                    val secret = params["x"]?.takeIf { KEY_TEXT.matches(it) && B64.decode(it)?.size == 32 } ?: return null
                    val password = params["w"].orEmpty()
                    if (!plain(password, MAX_PASSWORD)) return null
                    Invite(id, name, key, transport = transport, server = link, key = secret, password = if (transport == DAV) password else "")
                }
                // A way to talk this version does not know: not an invite this Trackhop can join.
                else -> null
            }
        }
    }
}

/** Creating, joining and leaving groups, the curators' list, and the group's side of a sync (see [SharedProvider]). */
object SharedGroups {
    enum class Role { CURATOR, FOLLOWER }

    /** A member as the members screen lists them. */
    data class Member(val id: String, val name: String, val service: String, val curator: Boolean, val creator: Boolean, val me: Boolean, val left: Boolean)

    /** The clock events are dated with; tests set their own. */
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }

    /** How far ahead of this device's clock an action may be dated and still count now. */
    const val MAX_AHEAD_MS = 24 * 60 * 60 * 1000L
    /** How many "the channel moved" words one refresh follows, one after the other. */
    private const val MAX_MOVES = 3
    /** Members kept on the list at most. */
    const val MAX_MEMBERS = 256
    /** Per member, how many of their highest numbers are checked for a signature before giving up this time. */
    private const val HIGHEST_TRIES = 16

    private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lockOf(id: String): Any = locks.getOrPut(id) { Any() }

    fun tokenKey(groupId: String) = "shared:$groupId"

    fun group(env: Env, id: String): SharedGroup? = env.store.data.groups.firstOrNull { it.id == id }

    fun groupOf(env: Env, job: SyncJob): SharedGroup? = sharedSide(job)?.let { group(env, it) }

    /** The group a sync reads or writes, by id, when it is one half of a shared playlist. */
    fun sharedSide(job: SyncJob): String? = when {
        job.source.provider == SharedProvider.ID -> job.source.playlistId
        job.target.provider == SharedProvider.ID -> job.target.playlistId
        else -> null
    }

    /**
     * [job] with the playlist its other half made. Who joins on a server gives a service and no playlist: the sync that
     * brings the group's songs makes one at its first run, and the one that takes the member's songs to the group reads
     * from there. Up to 2.5.0 it was never told, and every run of it ended in an error.
     */
    fun withPlaylist(env: Env, job: SyncJob): SyncJob {
        if (!job.twin || job.source.playlistId != null || job.target.provider != SharedProvider.ID) return job
        val made = job.linkedJobId?.let { env.store.job(it) }?.target?.takeIf { it.provider == job.source.provider && it.playlistId != null } ?: return job
        // It ran before, in vain: what the member did meanwhile takes songs away only once they say so ([removalsWait]).
        env.store.changeJob(job.id) { if (it.source.playlistId == null && it.source.provider == made.provider) it.copy(source = made, unconfirmedExact = it.lastReportId != null) else it }
        return env.store.job(job.id) ?: job
    }

    /**
     * Whether what [job], one half of a shared playlist, would remove waits for the user: the two halves began to work
     * together late ([withPlaylist]), and what the member did until then would all be carried out at once. From the member's
     * playlist to the group that is a curator's matter: a follower's removals are put back, never sent.
     */
    fun removalsWait(env: Env, job: SyncJob): Boolean {
        val now = env.store.job(job.id) ?: job
        val group = groupOf(env, now)?.takeIf { now.unconfirmedExact && it.transport != Invite.LOCAL } ?: return false
        return now.target.provider != SharedProvider.ID || role(group, load(env, group.id)) == Role.CURATOR
    }

    /** A run of [job] that read all of both sides found nothing to ask about: its later removals wait no more. */
    fun removalsSettled(env: Env, job: SyncJob) {
        if (env.store.job(job.id)?.unconfirmedExact == true && groupOf(env, job)?.let { it.transport != Invite.LOCAL } == true) env.store.changeJob(job.id) { it.copy(unconfirmedExact = false) }
    }

    // ---------------------------------------------------------------- local state

    private fun stateFile(env: Env, id: String) = File(File(env.dataDir, "shared"), "$id.json")

    /**
     * The groups whose saved state was there but could not be read (cut short, damaged), and the copy
     * of it kept aside: whoever runs the engine says it (the app on its Syncs tab, the server under
     * its header), as for the store ([FileStore.damagedCopy]). Until the app is closed.
     */
    val unreadable = ConcurrentHashMap<String, File>()
    /** Among them, the ones not read again from the group yet: a curator's action waits for that ([change]). */
    private val toRebuild: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private const val MAX_DAMAGED = 3

    /** How a saved state is read; the tests make one read fail. */
    @Volatile internal var readState: (File) -> String = { it.readText() }
    private const val READ_AGAIN_MS = 200L
    /** An action of this member dated this little ahead of the clock is one of the block written just before ([change]). */
    private const val BLOCKS_APART_MS = 10_000L

    /** A passing error (the disk, the memory) must not cost a saved state: read twice before it is given up. */
    internal fun <T> readTwice(read: () -> T): Result<T> {
        // A run being stopped may interrupt the wait: that is no reason to give the file up either.
        fun wait() = try { Thread.sleep(READ_AGAIN_MS) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        return runCatching(read).recoverCatching { wait(); read() }
    }

    /** [file], not readable, taken aside under another name before a save writes over it; the last few are kept. */
    internal fun setAside(file: File): File? {
        val keep = File(file.parentFile, "${file.name}.damaged-${System.currentTimeMillis()}")
        val kept = runCatching { com.xlollx.songport.data.AtomicFiles.copy(file, keep); file.delete(); keep }.getOrNull()
        runCatching {
            file.parentFile?.listFiles { f -> f.name.startsWith("${file.name}.damaged-") }?.sortedByDescending { it.name }?.drop(MAX_DAMAGED)?.forEach { it.delete() }
        }
        return kept
    }

    fun load(env: Env, id: String): GroupState = synchronized(lockOf(id)) {
        val file = stateFile(env, id)
        if (!file.exists()) return@synchronized startedAnew(env, id) ?: GroupState()
        readTwice { codec.decodeFromString(GroupState.serializer(), readState(file)) }.getOrElse {
            // Not readable: taken aside under another name before a save writes over it, and said. The
            // state starts empty and the next refresh builds it again from the members' files; until
            // then this member signs nothing, since the number of their last action went with the state.
            val kept = setAside(file)
            unreadable[id] = kept ?: file
            toRebuild += id
            val name = group(env, id)?.name ?: id
            env.log("shared", "$name: the saved state of the group could not be read" + (kept?.let { k -> "; kept aside as ${k.name}" } ?: "") + ", read again from the group at the next sync")
            startedAnew(env, id) ?: GroupState()
        }
    }

    /**
     * The empty list of a group of the user's own playlists ([Invite.LOCAL]) whose saved one is gone: no
     * other member's file has it, so its main members fill it again. What each of them had in common with
     * the old list goes with it, or the songs only one of them holds would read as removed from the list.
     * Null for a group with other people (read again from their files) and for one that is just being made.
     */
    private fun startedAnew(env: Env, id: String): GroupState? {
        val group = group(env, id)?.takeIf { it.transport == Invite.LOCAL } ?: return null
        NwayRestart.forgetStates(env, id)
        toRebuild -= id
        env.log("shared", "${group.name}: its list is not here any more, its playlists fill it again")
        return GroupState(rebuilt = clock()).also { save(env, id, it) }
    }

    /** What was removed from the list of [id] up to now is not known here ([GroupState.rebuilt]); the list itself stays. */
    internal fun lost(env: Env, id: String) = synchronized(lockOf(id)) { save(env, id, load(env, id).copy(rebuilt = clock())) }

    private fun save(env: Env, id: String, s: GroupState) {
        // Whole or not at all: a write cut short must not leave a state that reads as "no group yet".
        com.xlollx.songport.data.AtomicFiles.write(stateFile(env, id), codec.encodeToString(GroupState.serializer(), s))
    }

    internal fun identity(env: Env, group: SharedGroup): Identity =
        env.tokens.get(tokenKey(group.id))?.accessToken?.let { Identity.of(it) }?.takeIf { it.id == group.me }
            ?: throw ProviderException(env.text("shared_error_key", group.name))

    fun role(group: SharedGroup, s: GroupState): Role =
        if (group.me in (s.roster ?: Roster.first(group.id, group.creator)).curators) Role.CURATOR else Role.FOLLOWER

    // ---------------------------------------------------------------- the folder

    /**
     * Reads every member's file, merges it into what this device knows, and writes this member's
     * file again when it changed (their card, the newest curators' list, every event: a member who
     * leaves does not take the group's history with them).
     */
    fun refresh(env: Env, group: SharedGroup, write: Boolean = true): GroupState =
        refresh(env, group, write, MAX_MOVES).also { toRebuild -= group.id }

    /** [moves]: how many "the channel moved" words are still followed in this refresh (a curator cannot keep it busy for ever). */
    private fun refresh(env: Env, group: SharedGroup, write: Boolean, moves: Int): GroupState = synchronized(lockOf(group.id)) {
        val transport = SharedTransports.open(env, group)
        val before = load(env, group.id)
        val files = try {
            val first = (before.members.map { it.member } + (before.roster?.grants?.map { it.member } ?: emptyList()) + group.creator + group.me).toSet()
            transport.readAll(first)
        } catch (e: Exception) {
            env.log("shared", "${group.name}: not read: ${e.message?.take(160)}")
            throw ProviderException(transport.unreachable(env, group))
        }
        val log = GroupLog(group.id, group.creator)
        val roster = log.roster(files.map { it.roster } + before.roster)
        val now = clock()
        // An action dated more than a day ahead of this clock waits until then (see GroupLog.merge).
        val latest = now + MAX_AHEAD_MS
        val incoming = files.mapNotNull { f ->
            log.checked(roster, f.events, latest).also { if (it == null) env.log("shared", "${group.name}: a file with too many bad signatures left out") }
        }
        val events = log.merge(roster, before.events.filter { roster.allows(it) }, incoming.asSequence().flatMap { it.asSequence() }, latest)
        val members = (files.map { it.card } + before.members)
            // Who follows a playlist does not learn who else does.
            .filter { !group.follow || group.createdHere || it.member == group.me || it.member in roster.curators }
            .filter { it.groupId == group.id && it.wellFormed() && SigCache.verified(it) }
            .groupBy { it.member }.values.map { cards -> cards.maxWith(compareBy<MemberCard> { it.at }.thenBy { it.sig }) }
            .let { cards ->
                // A member can make keys at will: past a group's size, the cards of the curators and the newest stay.
                if (cards.size <= MAX_MEMBERS) cards
                else cards.sortedWith(compareBy<MemberCard> { it.member !in roster.curators && it.member != group.me }.thenByDescending { it.at }).take(MAX_MEMBERS)
            }
        // Only for members (a file can name any author): bounded by the group's size. Only signed
        // events count: a number anyone could write would push a member's next right to write, or
        // this member's own counter, out of reach.
        val known = members.mapTo(HashSet()) { it.member } + roster.grants.map { it.member }
        val highest = HashMap(before.highest.filterKeys { it in known })
        files.asSequence().flatMap { it.events.asSequence() }
            .filter { e -> e.by in known && e.seq > (highest[e.by] ?: 0) && e.wellFormed() }
            .groupBy { it.by }
            .forEach { (by, list) ->
                list.distinct().sortedByDescending { it.seq }.take(HIGHEST_TRIES).firstOrNull { SigCache.verified(group.id, it) }?.let { highest[by] = it.seq }
            }
        val mine = events.filter { it.by == group.me }.maxOfOrNull { it.seq } ?: 0
        var state = before.copy(
            roster = roster, events = events, members = members, highest = highest,
            seq = maxOf(before.seq, mine, highest[group.me] ?: 0),
            seen = events.associate { it.id to (before.seen[it.id] ?: now) },
        )
        // A curator moved the channel to another ntfy server: followed when newer than the last move
        // followed here (a member joining with an old invite follows too; a stale word sends them to
        // a server whose newer word sends them on, so they end where the group is).
        val move = (transport as? NtfyTransport)?.moves
            // Dated more than a day ahead, like an event, it is not followed: stored as the last move, no honest later one would be.
            ?.filter { moves > 0 && it.by in roster.curators && it.at > group.movedAt && it.at <= latest && !sameServer(it.server, group.folder) }
            ?.maxByOrNull { it.at }
        if (move != null) {
            save(env, group.id, state)
            val moved = switchServer(env, group, move.server, null, move.at)
            env.log("shared", "${group.name}: the channel moved to ${moved.folderName}, as a curator said")
            return@synchronized runCatching { refresh(env, moved, write, moves - 1) }.getOrElse { state }
        }
        if (write) {
            // What was read is kept first: sending may take a while (a server that asks to go slower), and its progress is saved as it goes.
            save(env, group.id, state)
            state = publish(env, group, state, transport)
        }
        save(env, group.id, state)
        // One line per read: the channel, how much came in, the last event, and what was set aside
        // (events a member had no right to write, or dated ahead of this clock).
        val had = before.events.mapTo(HashSet()) { it.id }
        val arrived = events.count { it.id !in had }
        val offered = files.sumOf { it.events.size }
        val kept = events.mapTo(HashSet()) { it.id }
        val setAside = files.asSequence().flatMap { it.events.asSequence() }.map { it.id }.distinct().count { it !in kept }
        val last = events.maxByOrNull { it.at }
        env.log("shared", "${group.name}: channel ${group.transport}, ${files.size} files read, $offered events offered, $arrived new, ${events.size} kept" +
            (if (setAside > 0) ", $setAside set aside (not allowed or dated ahead)" else "") +
            (last?.let { ", last event ${it.op} at ${java.time.Instant.ofEpochMilli(it.at)}" } ?: ", no event yet"))
        state
    }

    private fun sameServer(a: String, b: String) = a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

    /**
     * [group]'s channel on the ntfy server at [server] from now on, with [auth] as this member's
     * sign-in there (null: none; the old server's is never sent to another): the same topic and
     * key, read there from the start. Answers the group as stored.
     */
    private fun switchServer(env: Env, group: SharedGroup, server: String, auth: String?, at: Long): SharedGroup {
        val old = env.tokens.get(tokenKey(group.id)) ?: throw ProviderException(env.text("shared_error_key", group.name))
        env.tokens.set(tokenKey(group.id), old.copy(extra = old.extra - SharedTransports.NTFY_AUTH + SharedTransports.authEntry(auth)))
        val moved = group.copy(folder = server.trim(), folderName = NtfyServer.hostOf(server), movedAt = at)
        NtfyTransport.forget(env, group.id)
        // A group being joined is stored only once read: it is stored moved (see [start]).
        if (env.store.data.groups.none { it.id == group.id }) joining[group.id] = moved
        env.store.update { d -> d.copy(groups = d.groups.map { if (it.id == group.id) moved else it }) }
        return moved
    }

    /** A group being joined that moved while first read, by id. */
    private val joining = java.util.concurrent.ConcurrentHashMap<String, SharedGroup>()

    /**
     * A curator moves [group]'s encrypted channel to the ntfy server at [server] ([auth]: their
     * sign-in there): the group is read and written there first (nothing changes when it fails),
     * then a signed word of the move goes on the old topic, which the other members follow on their
     * next sync. Should the old server be gone, members switch with a new invite ([moved]).
     */
    fun moveNtfy(env: Env, group: SharedGroup, server: String, auth: String?): SharedGroup {
        if (group.transport != Invite.NTFY || !NtfyServer.valid(server) || sameServer(server, group.folder)) throw ProviderException(env.text("shared_ntfy_server_invalid"))
        val me = identity(env, group)
        val before = load(env, group.id)
        if (role(group, before) != Role.CURATOR) throw ProviderException(env.text("shared_error_not_curator"))
        val oldTokens = env.tokens.get(tokenKey(group.id)) ?: throw ProviderException(env.text("shared_error_key", group.name))
        val oldState = NtfyTransport.load(env, group.id)
        val move = NtfyMove(group.id, server.trim(), maxOf(clock(), group.movedAt + 1), auth != null).signed(me)
        val moved = switchServer(env, group, move.server, auth, move.at)
        val state = try {
            refresh(env, moved)
        } catch (e: Exception) {
            env.tokens.set(tokenKey(group.id), oldTokens)
            NtfyTransport.restore(env, group.id, oldState)
            env.store.update { d -> d.copy(groups = d.groups.map { if (it.id == group.id) group else it }) }
            throw e
        }
        val card = state.members.firstOrNull { it.member == me.id }
        runCatching {
            NtfyTransport(env, group.id, group.folder, SharedTransports.groupKey(env, group)!!, oldTokens.extra[SharedTransports.NTFY_AUTH]).announce(card!!, move)
        }.onFailure {
            env.log("shared", "${group.name}: the move not said on the old server: ${it.message?.take(120)}")
            // Its day's messages used up: said by the next syncs. The sign-in to a protected one is gone with the move.
            if (it is NtfyServer.LimitReached && SharedTransports.NTFY_AUTH !in oldTokens.extra) NtfyTransport.sayLater(env, group.id, group.folder, move)
        }
        env.log("shared", "${group.name}: the channel moved to ${moved.folderName}")
        return moved
    }

    /**
     * The group [invite] moves to another ntfy server: one this device is in, on an encrypted
     * channel with the same key, from the same creator, on another server. Null otherwise.
     */
    fun moved(env: Env, invite: Invite): SharedGroup? = group(env, invite.groupId)?.takeIf {
        it.transport == Invite.NTFY && invite.transport == Invite.NTFY && it.creator == invite.creator &&
            !sameServer(it.folder, invite.server) && SharedTransports.groupKey(env, it) == invite.key
    }

    /** Takes the server of [invite] for [group] (see [moved]), with [auth] as this member's sign-in there; nothing changes when it cannot be read. */
    fun takeServer(env: Env, group: SharedGroup, invite: Invite, auth: String?): SharedGroup {
        val oldTokens = env.tokens.get(tokenKey(group.id)) ?: throw ProviderException(env.text("shared_error_key", group.name))
        val oldState = NtfyTransport.load(env, group.id)
        val moved = switchServer(env, group, invite.server, auth, maxOf(clock(), group.movedAt + 1))
        try {
            refresh(env, moved)
        } catch (e: Exception) {
            env.tokens.set(tokenKey(group.id), oldTokens)
            NtfyTransport.restore(env, group.id, oldState)
            env.store.update { d -> d.copy(groups = d.groups.map { if (it.id == group.id) group else it }) }
            throw e
        }
        env.log("shared", "${group.name}: moved to ${moved.folderName} with a new invite")
        return moved
    }

    private fun passwordEntry(password: String) = if (password.isEmpty()) emptyMap() else mapOf(SharedTransports.LINK_PASSWORD to password)

    /** The name of the place a group meets at, as its members see it. */
    fun placeOf(transport: String, address: String): String = if (transport == Invite.CLOUD) CloudLinks.service(address) else NtfyServer.hostOf(address)

    /**
     * This member's own file at [ref], shared by [link], for a [Invite.CLOUD] group: what they do from now
     * on goes there. For one who joined and is to become a curator, or a file moved, or lost and made again.
     * The caller tried the link first ([CloudFiles.check]). Nothing changes when the file cannot be written.
     */
    fun setCloudFile(env: Env, group: SharedGroup, ref: String, link: String): SharedGroup = synchronized(lockOf(group.id)) {
        require(group.transport == Invite.CLOUD && CloudLinks.valid(link)) { "Not a cloud file's link" }
        val before = CloudFileTransport.load(env, group.id)
        val mine = group.copy(cloudFile = ref, folder = if (group.createdHere) link else group.folder, folderName = if (group.createdHere) CloudLinks.service(link) else group.folderName)
        fun store(g: SharedGroup) = env.store.update { d ->
            d.copy(groups = d.groups.map { if (it.id == g.id) g else it }, collections = d.collections.map { if (it.list.id == g.id) it.copy(list = g) else it })
        }
        CloudFileTransport.save(env, group.id, before.copy(own = link, wrote = "", begun = 0))
        store(mine)
        try {
            refresh(env, mine)
        } catch (e: Exception) {
            CloudFileTransport.save(env, group.id, before)
            store(group)
            throw e
        }
        // Who holds the old link finds the new file from there.
        runCatching { CloudFiles.forward(group.cloudFile, ref, group.id) }.onFailure { env.log("shared", "${group.name}: the new file not said in the old one: ${it.message?.take(120)}") }
        mine
    }

    /**
     * The link of another member's file, given by hand: how the creator meets a member who made a file to
     * become a curator, and how a member finds the group again when its first file has moved ([link] in the
     * creator's new invite). Answers whether a file of this group is there.
     */
    fun addCloudLink(env: Env, group: SharedGroup, link: String): Boolean = synchronized(lockOf(group.id)) {
        if (group.transport != Invite.CLOUD || !CloudLinks.valid(link)) return false
        val before = CloudFileTransport.load(env, group.id)
        if (link == before.own) return false
        CloudFileTransport.save(env, group.id, before.copy(given = (listOf(link) + before.given).distinct().take(CloudFileTransport.MAX_FILES)))
        val refused = runCatching { refresh(env, group) }.isFailure || CloudFileTransport.load(env, group.id).trouble[link].let { it == CloudState.CLOSED || it == CloudState.GONE }
        if (refused) CloudFileTransport.save(env, group.id, CloudFileTransport.load(env, group.id).let { it.copy(given = it.given - link) })
        !refused
    }

    /** This member's file, published when the transport needs it (see [GroupTransport.publish]). */
    private fun publish(env: Env, group: SharedGroup, state: GroupState, transport: GroupTransport, left: Boolean = false): GroupState {
        if (group.follow && !group.createdHere) return quiet(env, group, state, transport, left)
        val me = identity(env, group)
        val card = cardOf(group, state, me, left)
        val file = MemberFile(card = card, roster = state.roster?.takeIf { it.version > 0 }, events = state.events)
        val written = try {
            transport.publish(me.id, file, state.written)
        } catch (e: Exception) {
            env.log("shared", "${group.name}: not written: ${e.message?.take(160)}")
            throw ProviderException(transport.unreachable(env, group))
        }
        return state.copy(written = written, members = state.members.filter { it.member != me.id } + card)
    }

    /** This member's signed card: the one already said when nothing in it changed. */
    private fun cardOf(group: SharedGroup, state: GroupState, me: Identity, left: Boolean): MemberCard {
        val old = state.members.firstOrNull { it.member == me.id }
        val myName = plainOf(group.myName, MemberCard.MAX_NAME)
        val myService = plainOf(group.myService, MemberCard.MAX_NAME)
        return old?.takeIf { it.name == myName && it.service == myService && it.left == left }
            ?: MemberCard(group.id, me.id, myName, myService, maxOf(clock(), (old?.at ?: 0) + 1), left).signed(me)
    }

    /**
     * What a follower of somebody's playlist ([SharedGroup.follow]) sends: nothing, so that any number of
     * them costs the channel nothing. One who chose a name says it once, and once more when they stop.
     */
    private fun quiet(env: Env, group: SharedGroup, state: GroupState, transport: GroupTransport, left: Boolean): GroupState {
        val me = identity(env, group)
        val card = if (group.myName.isBlank()) null else cardOf(group, state, me, left)
        try {
            if (card == null || state.members.any { it == card }) transport.keep() else transport.introduce(card)
        } catch (e: Exception) {
            env.log("shared", "${group.name}: not written: ${e.message?.take(160)}")
            throw ProviderException(transport.unreachable(env, group))
        }
        return if (card == null) state else state.copy(members = state.members.filter { it.member != me.id } + card)
    }

    // ---------------------------------------------------------------- the group as a playlist

    /**
     * The group's tracks as this member's sync sees them: the live tracks, dated by when this device
     * first saw them. A follower who keeps their own additions sees those too, and not the group
     * tracks they took out. (One keeping an exact copy sees the group as it is: the pair of syncs
     * takes their own additions out again and puts back what they took out.)
     */
    fun listing(env: Env, group: SharedGroup): List<Track> {
        val s = refresh(env, group)
        val live = GroupLog(group.id, group.creator).live(s.events)
        val follower = role(group, s) == Role.FOLLOWER
        val told = places[placesKey(env, group.id)].orEmpty()
        val tracks = live.mapNotNull { e ->
            val arrived = s.seen[e.id] ?: 0
            when {
                follower && group.keepMine && (s.hidden[e.key] ?: -1) >= arrived -> null
                else -> e.track(arrived).let { t -> told[e.key]?.let { t.copy(trackNo = it.trackNo, discNo = it.discNo, albumArtist = it.albumArtist) } ?: t }
            }
        }
        if (!follower || !group.keepMine) return tracks
        val keys = live.mapTo(HashSet()) { it.key }
        return tracks + s.own.filter { it.key !in keys }.map { it.track() }
    }

    /** What a member's service says of a listed song's place on its album: a signed event has no room for it. */
    private class Place(val trackNo: Int, val discNo: Int, val albumArtist: String)

    /** By group and key, in memory only: every run of a member's playlist into the group tells it again. */
    private val places = ConcurrentHashMap<String, ConcurrentHashMap<String, Place>>()
    private fun placesKey(env: Env, groupId: String) = "${env.dataDir}|$groupId"
    /** As when the app starts anew; for the tests. */
    internal fun forgetPlaces() = places.clear()

    /**
     * A member's songs with the group's entries they are ([listing] then gives their place on the album, for the matching):
     * only where title and album are the entry's own, so the place is one on that album. The first to tell it is kept.
     */
    internal fun tellPlaces(env: Env, groupId: String, songs: List<Pair<Track, Track>>, liked: Map<String, Long> = emptyMap()) {
        tellLiked(env, groupId, songs.mapNotNull { (mine, entry) -> liked[mine.id]?.let { entry.id to it } })
        for ((mine, entry) in songs) {
            if (mine.trackNo <= 0 && mine.albumArtist.isBlank()) continue
            if (plainOf(mine.title, SharedEvent.MAX_TITLE) != entry.title || plainOf(mine.album, SharedEvent.MAX_TITLE) != entry.album) continue
            places.getOrPut(placesKey(env, groupId)) { ConcurrentHashMap() }.putIfAbsent(entry.id, Place(mine.trackNo, mine.discNo, mine.albumArtist))
        }
    }

    /** The day of each like, the earliest any member says: a copy made by a sync has the day of the copy. */
    private fun tellLiked(env: Env, groupId: String, days: List<Pair<String, Long>>) {
        if (days.isEmpty()) return
        synchronized(lockOf(groupId)) {
            val group = group(env, groupId) ?: return
            val s = load(env, groupId)
            if (groupId in toRebuild) return
            val now = s.liked.toMutableMap()
            for ((key, at) in days) if (at > 0 && at < (now[key] ?: Long.MAX_VALUE)) now[key] = at
            if (now == s.liked) return
            // Songs not in the list yet are about to be added; those that left it go.
            val gone = GroupLog(group.id, group.creator).tombstones(s.events).mapTo(HashSet()) { it.key } - days.map { it.first }.toSet()
            save(env, groupId, s.copy(liked = now - gone))
        }
    }

    /** When the songs of the group were liked, by key ([GroupState.liked]). */
    fun likeDates(env: Env, groupId: String): Map<String, Long> = if (group(env, groupId) == null) emptyMap() else load(env, groupId).liked

    /**
     * The songs the group lists, read from the state kept on this device only: no network, no
     * refresh. What Saved matches names its rows with at once (the key of each is its id).
     */
    fun localTracks(env: Env, group: SharedGroup): List<Track> {
        val s = load(env, group.id)
        return GroupLog(group.id, group.creator).live(s.events).map { it.track() }
    }

    /** The group's key a track of the group listing carries as its id; any other track gets one from its name. */
    private fun keyFor(t: Track): String = if (t.id.startsWith("isrc:") || t.id.startsWith("t:")) t.id else SharedEvent.keyOf(t)

    /**
     * A track of this member's playlist as a group track: the one a review matched it to, when the
     * group still lists it, else a new one described by the track itself.
     */
    fun asGroupTrack(env: Env, groupId: String, t: Track): Track {
        val group = group(env, groupId) ?: return t.copy(id = SharedEvent.keyOf(t))
        val prefix = FileStore.family(SharedProvider.ID) + ":"
        val matched = env.store.data.matchCache.entries.firstOrNull { (k, v) -> v == t.id && k.startsWith(prefix) }?.key
            ?.removePrefix(prefix)?.substringBeforeLast('>')
            // One of the several tracks that a song of the list is there ([com.xlollx.songport.sync.SongParts]).
            ?: env.store.data.reviewDecisions.entries.firstOrNull { (k, c) -> c.tracks.size > 1 && k.startsWith(prefix) && c.tracks.any { it.id == t.id } }?.key?.removePrefix(prefix)?.substringBeforeLast('>')
        if (matched != null) {
            val s = load(env, group.id)
            GroupLog(group.id, group.creator).live(s.events).firstOrNull { it.key == matched }?.let { return it.track(s.seen[it.id] ?: it.at) }
        }
        return Track(id = SharedEvent.keyOf(t), title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, isrc = t.isrcNorm)
    }

    /** Tracks added on this member's playlist reach the group: signed events from a curator, local only from a follower. */
    fun add(env: Env, group: SharedGroup, tracks: List<Track>) = change(env, group, tracks, SharedEvent.ADD)

    fun remove(env: Env, group: SharedGroup, tracks: List<Track>) = change(env, group, tracks, SharedEvent.REMOVE)

    private fun change(env: Env, group: SharedGroup, tracks: List<Track>, op: String) {
        if (tracks.isEmpty()) return
        synchronized(lockOf(group.id)) {
            // A state that could not be read starts empty, the numbers of this member's actions too:
            // read again from the group first, or an action would take a number already signed. The
            // group out of reach, the action fails and is tried at the next sync.
            if (load(env, group.id).let { group.id in toRebuild }) refresh(env, group)
            val s = load(env, group.id)
            val now = clock()
            val keys = tracks.map { keyFor(it) }
            val next = when {
                role(group, s) == Role.CURATOR -> {
                    val me = identity(env, group)
                    var seq = s.seq
                    // An action taken on what the member sees comes after it, even when the clock of
                    // whoever wrote the current state ran ahead of this one.
                    val latest = GroupLog(group.id, group.creator).winners(s.events).associate { it.key to it.at }
                    // The list goes by the moment of each addition, and at the same moment by key: one after the other, the songs
                    // stay in the order given, and after those of the block written just before.
                    var at = s.events.maxOfOrNull { if (it.by == me.id) it.at else 0 }?.takeIf { it in now..now + BLOCKS_APART_MS }?.plus(1) ?: now
                    val fresh = tracks.map { t ->
                        val key = keyFor(t)
                        SharedEvent.of(op, t, me.id, ++seq, maxOf(at++, (latest[key] ?: 0) + 1)).copy(key = key).signed(group.id, me)
                    }
                    val st = s.copy(events = GroupLog.compact(s.events + fresh), seq = seq, seen = s.seen + fresh.associate { it.id to now },
                        liked = if (op == SharedEvent.REMOVE) s.liked - keys.toSet() else s.liked)
                    // Kept before the transport is written: a number once signed is never given to another
                    // action, even when the write fails half way (two events with one number: one is lost).
                    save(env, group.id, st)
                    publish(env, group, st, SharedTransports.open(env, group))
                }
                group.keepMine -> if (op == SharedEvent.ADD) {
                    val own = tracks.map { t -> SharedEvent.of(op, t, group.me, 0, now).copy(key = keyFor(t)) }
                    s.copy(own = s.own.filter { it.key !in keys } + own, hidden = s.hidden - keys.toSet())
                } else {
                    val ownKeys = s.own.mapTo(HashSet()) { it.key }
                    s.copy(own = s.own.filter { it.key !in keys }, hidden = s.hidden + keys.filter { it !in ownKeys }.associateWith { now })
                }
                // An exact copy: nothing leaves this device. The pair of syncs then takes the addition
                // out of the member's playlist again, and puts a removed track back (its link is gone).
                else -> {
                    env.log("shared", "${group.name}: following as an exact copy, ${tracks.size} ${if (op == SharedEvent.ADD) "additions are taken out again" else "removals are put back"}")
                    // A track the last run brought in and the member took out at once would read, to
                    // the group's sync, as one their service hides from its listing: forgotten there, so it comes back.
                    if (op == SharedEvent.ADD) {
                        // Added while the two syncs did not work together: not before the member agrees.
                        if (env.store.job(group.twinId)?.unconfirmedExact == true) env.store.changeJob(group.jobId) { it.copy(unconfirmedExact = true) }
                    } else {
                        val job = env.store.job(group.jobId)
                        val last = env.store.lastWrites(group.jobId)
                        if (job != null && last != null) {
                            val local = keys.mapNotNull { env.store.cachedMatch(SharedProvider.ID, it, job.target.provider) }.toSet()
                            if (local.any { it in last.added }) env.store.putLastWrites(group.jobId, last.copy(added = last.added - local))
                        }
                    }
                    s
                }
            }
            save(env, group.id, next)
        }
    }

    // ---------------------------------------------------------------- groups

    private val GROUP_ID = Regex("[0-9a-f]{16}")

    private fun newGroupId(): String = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** The two halves of a member's sync: the group into [local], and [local] into the group. */
    internal fun jobsFor(group: SharedGroup, local: PlaylistRef): Pair<SyncJob, SyncJob> {
        val shared = PlaylistRef(SharedProvider.ID, group.id, group.name)
        val down = SyncJob(id = group.jobId, name = group.name, source = shared, target = local, linkedJobId = group.twinId,
            twoWayRemovals = true, schedule = Schedule.EVERY_6H)
        val up = SyncJob(id = group.twinId, name = "${group.name} ↔", source = local, target = shared, linkedJobId = group.jobId,
            twoWayRemovals = true, twin = true, schedule = Schedule.EVERY_6H)
        return down to up
    }

    /**
     * A new group around [local], this member's playlist, its files in [folder] (for [Invite.NTFY]:
     * on the ntfy server at [folder], encrypted with a new group key; for [Invite.SERVER]: in a
     * mailbox made on the user's own Trackhop server, the one of "Coordinate with my server"): this
     * member is its creator and first curator. The playlist's tracks reach the group on the first sync.
     */
    fun create(
        env: Env, name: String, folder: String, folderName: String, myName: String, myService: String, local: PlaylistRef?,
        transport: String = Invite.FOLDER, ntfyAuth: String? = null, collectionId: String = "",
        /** The group's id when the caller has one (a multi sync handed over from a phone keeps its own); a new one otherwise. */
        id: String = newGroupId(),
        /** For [Invite.CLOUD]: the user's file ([folder] is its link). */
        cloudFile: String = "",
        /** For [Invite.DAV]: the password of the folder's link, when it has one. */
        linkPassword: String = "",
        /** A playlist others only follow (see [SharedGroup.follow]): on a channel or a server, never in a folder, which its followers could write to. */
        follow: Boolean = false,
    ): SharedGroup {
        require(GROUP_ID.matches(id)) { "Not a group id" }
        require(!follow || transport in PlaylistFollow.WAYS) { "Not a way to follow" }
        val me = Identity.create()
        val group = SharedGroup(id, name.trim().take(Invite.MAX_NAME), me.id, me.id, folder.trim(), folderName, myName.trim(), myService,
            jobId = UUID.randomUUID().toString(), twinId = UUID.randomUUID().toString(), joinedAt = clock(), transport = transport, collectionId = collectionId, cloudFile = cloudFile, follow = follow)
        val roster = Roster(id, 1, clock(), listOf(Grant(me.id))).signed(me)
        val secret = when (transport) {
            Invite.NTFY -> mapOf(SharedTransports.GROUP_KEY to SharedTransports.newGroupKey()) + SharedTransports.authEntry(ntfyAuth)
            Invite.CLOUD -> mapOf(SharedTransports.GROUP_KEY to SharedTransports.newGroupKey())
            Invite.DAV -> mapOf(SharedTransports.GROUP_KEY to SharedTransports.newGroupKey()) + passwordEntry(linkPassword)
            Invite.SERVER -> mapOf(SharedTransports.MAILBOX_KEY to ServerGroupTransport.makeMailbox(env, folder, id, me.id, group.name, follow))
            else -> emptyMap()
        }
        try {
            // A collection's playlist on an ntfy channel: its list has just gone through the same server, and its
            // first sync brings its songs. A message for the empty playlist would only use up the day's allowance.
            return start(env, group, me, GroupState(roster = roster), local, secret, quiet = collectionId.isNotEmpty() && transport == Invite.NTFY)
        } catch (e: Exception) {
            if (transport == Invite.SERVER) runCatching { ServerGroupTransport.deleteMailbox(env, folder, id) }
            throw e
        }
    }

    /**
     * Joins the group of [invite] with [local], this member's playlist (usually a new, empty one),
     * as a follower until the creator makes them a curator. Answers the group and whether the folder
     * held any other member's file (none: probably not the group's folder). An encrypted channel's
     * invite, or a server mailbox's, says where the group is: [folder] and [folderName] are not used then.
     * [ntfyAuth]: this member's own sign-in to a protected ntfy server ([NtfyServer.authorization]).
     */
    fun join(
        env: Env, invite: Invite, folder: String, folderName: String, myName: String, myService: String, local: PlaylistRef?,
        ntfyAuth: String? = null, collectionId: String = "", keepMine: Boolean = false,
    ): Pair<SharedGroup, Boolean> {
        if (group(env, invite.groupId) != null) throw ProviderException(env.text("shared_error_already", invite.name))
        val me = Identity.create()
        val remote = Invite.byAddress(invite.transport)
        val group = SharedGroup(invite.groupId, invite.name, invite.creator, me.id, if (remote) invite.server else folder,
            if (remote) placeOf(invite.transport, invite.server) else folderName, myName.trim(), myService,
            jobId = UUID.randomUUID().toString(), twinId = UUID.randomUUID().toString(), joinedAt = clock(), transport = invite.transport,
            collectionId = collectionId, keepMine = keepMine, follow = invite.follow)
        val secret = when (invite.transport) {
            Invite.NTFY -> mapOf(SharedTransports.GROUP_KEY to invite.key) + SharedTransports.authEntry(ntfyAuth)
            Invite.SERVER -> mapOf(SharedTransports.MAILBOX_KEY to invite.key)
            Invite.CLOUD -> mapOf(SharedTransports.GROUP_KEY to invite.key)
            Invite.DAV -> mapOf(SharedTransports.GROUP_KEY to invite.key) + passwordEntry(invite.password)
            else -> emptyMap()
        }
        val g = start(env, group, me, GroupState(), local, secret)
        val others = load(env, g.id).members.any { it.member != me.id }
        return g to others
    }

    /** [local] null: a collection's list of playlists, a group with no playlist and no syncs, kept by its collection (see [Collections]). */
    private fun start(env: Env, first: SharedGroup, me: Identity, state: GroupState, local: PlaylistRef?, extra: Map<String, String>, quiet: Boolean = false): SharedGroup {
        env.tokens.set(tokenKey(first.id), Tokens(accessToken = B64.encode(me.seed), userId = me.id, extra = extra))
        synchronized(lockOf(first.id)) { save(env, first.id, state) }
        joining.remove(first.id)
        try {
            if (!quiet) refresh(env, first)
        } catch (e: Exception) {
            joining.remove(first.id)
            forget(env, first)
            throw e
        }
        // Joined with an invite older than a move a curator made: on the server the group moved to.
        val group = joining.remove(first.id) ?: first
        if (local == null) return group
        val (down, up) = jobsFor(group, local)
        env.store.update { d -> d.copy(groups = d.groups.filter { it.id != group.id } + group, jobs = d.jobs + down + up) }
        env.log("shared", "${group.name}: ${if (group.createdHere) "created" else "joined"}, files in ${group.folderName.ifBlank { "the chosen folder" }}")
        return group
    }

    /**
     * A local group ([Invite.LOCAL], see [Nway]) that came with a configuration file: the same group
     * with a key of this device's own (keys never travel) and an empty list, which its main members
     * fill again on their first run here. Nothing is removed by that run: the pairs' states did not travel either.
     */
    internal fun restoreLocal(env: Env, from: SharedGroup): SharedGroup {
        val me = Identity.create()
        val group = from.copy(name = plainOf(from.name, Invite.MAX_NAME), creator = me.id, me = me.id, folder = "", folderName = "", joinedAt = clock(), transport = Invite.LOCAL)
        env.tokens.set(tokenKey(group.id), Tokens(accessToken = B64.encode(me.seed), userId = me.id))
        synchronized(lockOf(group.id)) { save(env, group.id, GroupState(roster = Roster(group.id, 1, clock(), listOf(Grant(me.id))).signed(me), rebuilt = clock())) }
        env.store.update { d -> d.copy(groups = d.groups.filter { it.id != group.id } + group) }
        NwayRestart.forgetStates(env, group.id)
        env.log("shared", "${group.name}: brought in with a configuration file")
        return group
    }

    /** The key and the saved list of a group that is no longer in the store (its syncs and itself deleted as one change). */
    fun forgetDeleted(env: Env, group: SharedGroup) { if (env.store.data.groups.none { it.id == group.id }) forget(env, group) }

    private fun forget(env: Env, group: SharedGroup) {
        env.tokens.clear(tokenKey(group.id))
        places.remove(placesKey(env, group.id))
        synchronized(lockOf(group.id)) { stateFile(env, group.id).delete(); SharedTransports.forget(env, group) }
    }

    /**
     * Leaves the group: this member's file says so (and keeps relaying the group's history), the
     * syncs and the key go. The playlist on the member's service stays as it is. Answers the ids of
     * the syncs removed, for the platform to cancel their schedules. The store not saved: nothing
     * goes, the key and the group's list stay, and it throws, to be said to the user.
     */
    fun leave(env: Env, group: SharedGroup): List<String> {
        runCatching {
            synchronized(lockOf(group.id)) {
                val s = load(env, group.id)
                publish(env, group, s, SharedTransports.open(env, group), left = true)
            }
        }.onFailure { env.log("shared", "${group.name}: leaving without a word in the folder: ${it.message?.take(120)}") }
        // Nobody follows any more: on the user's own server the link stops working at once. (An ntfy channel forgets by itself, in about 12 hours on ntfy.sh.)
        if (group.follow && group.createdHere && group.transport == Invite.SERVER) runCatching { ServerGroupTransport.deleteMailbox(env, group.folder, group.id) }
            .onFailure { env.log("shared", "${group.name}: its mailbox not deleted: ${it.message?.take(120)}") }
        val ids = env.store.data.jobs.filter { sharedSide(it) == group.id }.map { it.id }
        // One change: the syncs and the group go together, never a group left with half its syncs.
        if (!env.store.deleteJobs(ids, setOf(group.id))) {
            env.log("shared", "${group.name}: not left, the change could not be saved; its key and list stay")
            throw ProviderException(env.text("bulk_not_saved"))
        }
        // Only once the syncs and the group are gone from the store: the key and the list.
        forget(env, group)
        env.log("shared", "${group.name}: left")
        return ids
    }

    /**
     * The group [invite] brings a new key for: one this device is in, meeting in a mailbox on the
     * same server, from the same creator, with another key (the creator replaced it). Null otherwise.
     */
    fun rekeyed(env: Env, invite: Invite): SharedGroup? = group(env, invite.groupId)?.takeIf {
        it.transport == Invite.SERVER && invite.transport == Invite.SERVER && it.creator == invite.creator &&
            com.xlollx.songport.sync.ServerLocks.normalize(it.folder) == com.xlollx.songport.sync.ServerLocks.normalize(invite.server) &&
            SharedTransports.mailboxKey(env, it) != invite.key
    }

    /** Takes the new key of [invite] for [group] (see [rekeyed]): this member stays who they are, with their role. */
    fun takeKey(env: Env, group: SharedGroup, invite: Invite): SharedGroup {
        val old = env.tokens.get(tokenKey(group.id)) ?: throw ProviderException(env.text("shared_error_key", group.name))
        env.tokens.set(tokenKey(group.id), old.copy(extra = old.extra + (SharedTransports.MAILBOX_KEY to invite.key)))
        try {
            refresh(env, group)
        } catch (e: Exception) {
            env.tokens.set(tokenKey(group.id), old)
            throw e
        }
        env.log("shared", "${group.name}: new key taken")
        return group
    }

    /**
     * A new key for the mailbox of [group], made here (its creator, with the server of "Coordinate
     * with my server"): the old invite stops working for everyone; members back with the new one keep their place.
     */
    fun newKey(env: Env, group: SharedGroup) {
        if (!group.createdHere || group.transport != Invite.SERVER) throw ProviderException(env.text("shared_error_not_creator"))
        val key = ServerGroupTransport.newMailboxKey(env, group.folder, group.id)
        val old = env.tokens.get(tokenKey(group.id)) ?: throw ProviderException(env.text("shared_error_key", group.name))
        env.tokens.set(tokenKey(group.id), old.copy(extra = old.extra + (SharedTransports.MAILBOX_KEY to key)))
        env.log("shared", "${group.name}: the mailbox has a new key, the old invite no longer works")
    }

    /**
     * This member's sign-in to the ntfy server of [group] ([NtfyServer.authorization]; null: none),
     * changed: kept only when the server lets the group be read with it, else the old one stays.
     */
    fun setNtfyAuth(env: Env, group: SharedGroup, auth: String?) {
        if (group.transport != Invite.NTFY) return
        val old = env.tokens.get(tokenKey(group.id)) ?: throw ProviderException(env.text("shared_error_key", group.name))
        env.tokens.set(tokenKey(group.id), old.copy(extra = old.extra - SharedTransports.NTFY_AUTH + SharedTransports.authEntry(auth)))
        try {
            refresh(env, group, write = false)
        } catch (e: Exception) {
            env.tokens.set(tokenKey(group.id), old)
            throw e
        }
        env.log("shared", "${group.name}: ntfy sign-in ${if (auth == null) "removed" else "changed"}")
    }

    /** A follower's choice: keep their own additions (true) or an exact copy. */
    fun setKeepMine(env: Env, group: SharedGroup, keep: Boolean) {
        if (group.keepMine == keep) return
        synchronized(lockOf(group.id)) { save(env, group.id, load(env, group.id).copy(own = emptyList(), hidden = emptyMap())) }
        env.store.update { d -> d.copy(groups = d.groups.map { if (it.id == group.id) it.copy(keepMine = keep) else it }) }
    }

    /**
     * The creator makes [member] a curator or a follower: a new curators' list, signed. A follower's
     * right starts after the last event number seen from them; a curator's ends at the last event
     * of theirs this device accepted, so what they curated stays. There is always one curator.
     */
    fun setCurator(env: Env, group: SharedGroup, member: String, curator: Boolean) {
        if (!group.createdHere || group.follow) throw ProviderException(env.text("shared_error_not_creator"))
        val me = identity(env, group)
        refresh(env, group, write = false)
        synchronized(lockOf(group.id)) {
            val s = load(env, group.id)
            val roster = s.roster ?: Roster.first(group.id, group.creator)
            val isCurator = member in roster.curators
            if (isCurator == curator) return
            // A new right starts after every number already used or covered: an old number never counts twice.
            val used = maxOf(s.highest[member] ?: 0, roster.grants.filter { it.member == member }.maxOfOrNull { it.untilSeq ?: it.afterSeq } ?: 0)
            val grants = if (curator) roster.grants + Grant(member, afterSeq = used)
            else {
                if (roster.curators.size <= 1) throw ProviderException(env.text("shared_error_last_curator"))
                val theirs = s.events.filter { it.by == member }
                val last = theirs.maxOfOrNull { it.seq } ?: 0
                roster.grants.map { g ->
                    if (g.member == member && g.current) {
                        val until = maxOf(last, g.afterSeq)
                        // What they did stays, pinned: their key cannot sign it over again.
                        g.copy(untilSeq = until, kept = theirs.filter { it.seq > g.afterSeq && it.seq <= until }.map { it.sig.take(Grant.KEPT_CHARS) }.distinct().sorted())
                    } else g
                }
            }
            val next = Roster(group.id, roster.version + 1, clock(), grants).signed(me)
            val st = s.copy(roster = next, events = s.events.filter { next.allows(it) })
            save(env, group.id, st)
        }
        refresh(env, group)
        env.log("shared", "${group.name}: a member is now ${if (curator) "a curator" else "a follower"}")
    }

    fun members(group: SharedGroup, s: GroupState): List<Member> {
        val curators = (s.roster ?: Roster.first(group.id, group.creator)).curators
        val cards = s.members.associateBy { it.member }
        val ids = LinkedHashSet<String>().apply { add(group.creator); addAll(cards.keys); addAll(curators) }
        return ids.map { id ->
            val c = cards[id]
            Member(id, c?.name.orEmpty(), c?.service.orEmpty(), id in curators, id == group.creator, id == group.me, c?.left == true)
        }.sortedWith(compareBy<Member> { it.left }.thenBy { !it.creator }.thenBy { !it.curator }.thenBy { it.name.lowercase() })
    }

    /** The readable log: every action known, the newest first. */
    fun history(s: GroupState): List<SharedEvent> = s.events.sortedWith(GroupLog.ORDER.reversed())

    /** What came and what left together, at [at]. [first]: the songs the playlist began with, as their number. */
    class Change(val at: Long, val came: List<Track>, val went: List<Track>, val first: Int = 0)

    /** Moments this near are one change: a sync gives each song of a block its own (see [change]), and may take a while between blocks. */
    private const val TOGETHER_MS = 60_000L

    /** [history] for a playlist one person changes and the others follow: nobody is named, and what a sync brought is one. */
    fun changes(s: GroupState): List<Change> {
        val start = s.events.minOfOrNull { it.at }
        val together = ArrayList<MutableList<SharedEvent>>()
        for (e in history(s)) {
            if (together.isNotEmpty() && together.last().last().at - e.at <= TOGETHER_MS) together.last() += e else together += mutableListOf(e)
        }
        return together.map { all ->
            val (came, went) = all.partition { it.adds }
            // The first of them comes first, as the list has them.
            val songs = came.reversed().map { it.track() }
            if (all.last().at == start) Change(all[0].at, emptyList(), went.map { it.track() }, came.size) else Change(all[0].at, songs, went.map { it.track() })
        }
    }
}
