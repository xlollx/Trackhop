package com.xlollx.songport.shared

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import java.security.SecureRandom

/**
 * How a group's members reach each other. Each member publishes one [MemberFile] (their card, the
 * newest curators' list, every event they know) and reads everyone else's; what travels is only
 * signed data, so a transport carries the group without deciding who may write to it.
 *
 *  - [Invite.FOLDER]: a folder the group already shares ([FolderGroupTransport]).
 *  - [Invite.NTFY]: an end-to-end encrypted topic on an ntfy server ([NtfyTransport]).
 *  - [Invite.SERVER]: a mailbox on a member's own Trackhop server ([ServerGroupTransport]).
 *  - [Invite.CLOUD]: a file in the cloud of each member who writes, read by its link ([CloudFileTransport]).
 *  - [Invite.DAV]: a Nextcloud or ownCloud folder by its public link, everything in it sealed ([DavFolder]).
 */
interface GroupTransport {
    /**
     * The member files that can be read now: for a folder every file, for a channel what arrived
     * since the last read that was followed by a [publish]. Merging them again changes nothing.
     * Bounded as [FolderTransport.readAll] is; what [first] (the members known, by key) wrote is
     * read before anything else.
     */
    fun readAll(first: Set<String> = emptySet()): List<MemberFile>

    /**
     * Publishes [file] as [member]'s when the transport needs it (it changed, went missing, or is
     * due again). [written] is what the previous publish answered; the answer is stored for the next.
     */
    fun publish(member: String, file: MemberFile, written: Int): Int

    /** Says only who a member is: a follower who chose a name ([SharedGroups.quiet]). What was read before is kept, as after a [publish]. */
    fun introduce(card: MemberCard) { publish(card.member, MemberFile(card = card), 0) }

    /** Nothing to say: what was read is kept, so that the next read goes on from there. */
    fun keep() {}

    /** What the member reads when it cannot be reached. */
    fun unreachable(env: Env, group: SharedGroup): String
}

/** The shared folder as a transport: one file per member, written again when it changed or went missing. */
class FolderGroupTransport(
    private val folder: GroupFolder, private val groupId: String,
    /** A folder reached by a link, not one the user picked. */
    private val linked: Boolean = false,
) : GroupTransport {
    override fun readAll(first: Set<String>): List<MemberFile> =
        FolderTransport.readAll(folder, groupId, first.mapTo(HashSet()) { FolderTransport.fileName(groupId, it) })

    override fun publish(member: String, file: MemberFile, written: Int): Int {
        val text = MemberFile.write(FolderTransport.bounded(file))
        val name = FolderTransport.fileName(groupId, member)
        val hash = text.hashCode()
        if (hash != written || name !in folder.list()) folder.write(name, text.toByteArray(Charsets.UTF_8))
        return hash
    }

    override fun unreachable(env: Env, group: SharedGroup): String =
        env.text(if (linked) "shared_error_dav" else "shared_error_folder", group.folderName.ifBlank { group.name })
}

/** A group that never leaves this device ([Invite.LOCAL], see [Nway]): no one to read, nothing to publish. */
object LocalGroupTransport : GroupTransport {
    override fun readAll(first: Set<String>): List<MemberFile> = emptyList()
    override fun publish(member: String, file: MemberFile, written: Int): Int = written
    override fun unreachable(env: Env, group: SharedGroup): String = group.name
}

/** The transport of each group, and what one needs besides the member's own key. */
object SharedTransports {
    /** Where the group key of an encrypted channel is kept, next to the member's own key in the vault. */
    const val GROUP_KEY = "groupKey"
    /** Where the key of a server mailbox is kept, the same way. */
    const val MAILBOX_KEY = "mailboxKey"
    /** This member's own sign-in to a protected ntfy server (the Authorization header's value), the same way: never in an invite. */
    const val NTFY_AUTH = "ntfyAuth"

    /** The password of a [Invite.DAV] folder's link, the same way; it is in the invite, as the link is. */
    const val LINK_PASSWORD = "linkPassword"

    /** The tests put an older version's transport under a member; null: this one's. */
    @Volatile internal var opening: (Env, SharedGroup) -> GroupTransport? = { _, _ -> null }

    fun open(env: Env, group: SharedGroup): GroupTransport = opening(env, group) ?: when (group.transport) {
        Invite.NTFY -> NtfyTransport(env, group.id, group.folder, groupKey(env, group) ?: throw ProviderException(env.text("shared_error_key", group.name)), ntfyAuth(env, group), relays = !group.follow)
        Invite.SERVER -> ServerGroupTransport(env, group.id, group.folder, mailboxKey(env, group) ?: throw ProviderException(env.text("shared_error_key", group.name)))
        Invite.CLOUD -> CloudFileTransport(env, group, group.folder, keyOf(env, group), SharedGroups.identity(env, group), group.cloudFile)
        Invite.DAV -> FolderGroupTransport(SealedFolder(DavFolder(group.folder, linkPassword(env, group), own = group.createdHere && env.homeAddresses), keyOf(env, group), group.id), group.id, linked = true)
        Invite.LOCAL -> LocalGroupTransport
        else -> FolderGroupTransport(SharedFolders.open(group.folder), group.id)
    }

    private fun keyOf(env: Env, group: SharedGroup): String = groupKey(env, group) ?: throw ProviderException(env.text("shared_error_key", group.name))

    fun linkPassword(env: Env, group: SharedGroup): String = env.tokens.get(SharedGroups.tokenKey(group.id))?.extra?.get(LINK_PASSWORD).orEmpty()

    /** The symmetric key of an encrypted channel: whoever holds it reads the group (it is in the invite). */
    fun groupKey(env: Env, group: SharedGroup): String? =
        env.tokens.get(SharedGroups.tokenKey(group.id))?.extra?.get(GROUP_KEY)?.takeIf { B64.decode(it)?.size == 32 }

    /** The key of the group's mailbox on a Trackhop server: whoever holds it reads the group (it is in the invite). */
    fun mailboxKey(env: Env, group: SharedGroup): String? =
        env.tokens.get(SharedGroups.tokenKey(group.id))?.extra?.get(MAILBOX_KEY)?.takeIf { ServerGroupTransport.validKey(it) }

    /** This member's sign-in to the group's ntfy server, or null when it needs none. */
    fun ntfyAuth(env: Env, group: SharedGroup): String? =
        env.tokens.get(SharedGroups.tokenKey(group.id))?.extra?.get(NTFY_AUTH)?.takeIf { NtfyServer.validAuthorization(it) }

    /** The vault entry for [auth], or none. */
    fun authEntry(auth: String?): Map<String, String> = auth?.takeIf { NtfyServer.validAuthorization(it) }?.let { mapOf(NTFY_AUTH to it) } ?: emptyMap()

    fun newGroupKey(): String = B64.encode(ByteArray(32).also { SecureRandom().nextBytes(it) })

    /** The group's invite as this device can give it: for an encrypted channel or a server mailbox, with its key. */
    fun invite(env: Env, group: SharedGroup): Invite = when (group.transport) {
        Invite.NTFY -> group.invite().copy(key = groupKey(env, group).orEmpty(), signIn = ntfyAuth(env, group) != null)
        Invite.SERVER -> group.invite().copy(key = mailboxKey(env, group).orEmpty())
        // A member with a file of their own gives theirs: it says where the others' are.
        Invite.CLOUD -> group.invite().copy(server = CloudFileTransport.load(env, group.id).own.ifBlank { group.folder }, key = groupKey(env, group).orEmpty())
        Invite.DAV -> group.invite().copy(key = groupKey(env, group).orEmpty(), password = linkPassword(env, group))
        else -> group.invite()
    }

    /** What a transport keeps on this device about a group, gone with the group. */
    fun forget(env: Env, group: SharedGroup) {
        if (group.transport == Invite.NTFY) NtfyTransport.forget(env, group.id)
        if (group.transport == Invite.SERVER) ServerGroupTransport.forget(env, group.id)
        if (group.transport == Invite.CLOUD) CloudFileTransport.forget(env, group.id)
    }
}
