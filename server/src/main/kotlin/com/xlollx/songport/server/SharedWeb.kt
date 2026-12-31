package com.xlollx.songport.server

import com.xlollx.songport.chat.ChatToGroup
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.NtfyServer
import com.xlollx.songport.shared.NtfyTransport
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import com.xlollx.songport.sync.ServerLocks
import com.xlollx.songport.sync.Signature
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Shared playlists here as in the app ([SharedGroups]; the pages are SharedPages.kt): a new group around one of your
 * playlists, or joining one from its invite, with a new playlist here by default. Songs added on either side
 * reach the others at each run (every 6 hours, or Sync now; new ones are looked for every hour, GroupNews). A group
 * meets on an encrypted ntfy channel, through a file in the user's cloud or a Nextcloud's folder (CloudWeb.kt), in a
 * folder of this computer that the others share too, or in the mailbox of a Trackhop server. Collections (several playlists shared as one) stay in the app for now.
 */
internal object SharedServer {
    /** The ntfy server a new group meets on unless another is given. */
    const val NTFY = "https://ntfy.sh"
    /** In place of a playlist's id: a new one, named after the group. */
    const val NEW = "?new"
    private const val MAX_ME = 40

    /** The groups this Trackhop is in: not the multi syncs ([Nway]) nor a collection's own list. */
    fun groups(env: ServerEnv): List<SharedGroup> = env.store.data.groups.filter { !Nway.isGroup(it) && it.jobId.isNotBlank() }

    /** Where a member's playlist can be kept: the services connected here that can be written, and the File playlists. */
    fun services(web: Web): List<MusicProvider> =
        (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { it.canWrite && !it.linkOnly && web.usable(it) }

    /** Whether a group may meet in a folder here: not inside the iPhone's app, which has no folders to give, nor for a person the server gives none to. */
    fun folders(web: Web): Boolean = Auth.appRedirect == null && web.env.may(Permissions.FOLDERS)
    fun noFolders(web: Web): String = if (Auth.appRedirect != null) tx("web_shared_folder_iphone") else tx("web_folders_on_the_server_are_not")

    /** The folder typed, checked: it must be there already, since it is one the group shares. */
    private fun folder(web: Web, path: String): String {
        if (!folders(web)) throw IllegalArgumentException(noFolders(web))
        val f = path.trim().ifEmpty { throw IllegalArgumentException(tx("web_that_group_meets_in_a_shared")) }
        web.wantedFolderProblem(f)?.let { throw IllegalArgumentException(it) }
        if (!File(f).isDirectory) throw IllegalArgumentException(tx("web_shared_folder_missing", f))
        return File(f).absolutePath
    }

    /** The sign-in to a protected ntfy server, from a form's fields; null when none is asked. Throws when it is asked and not filled in. */
    fun auth(f: Map<String, String>): String? = if (f["signin"] != "on") null else auth(f["token"], f["user"], f["password"])
    private fun auth(token: String?, user: String?, password: String?): String =
        NtfyServer.authorization(token.orEmpty(), user.orEmpty(), password.orEmpty()) ?: throw IllegalArgumentException(tx("shared_missing", tx("shared_ntfy_signin_change")))

    /** The same from a call's body, where giving one is asking for it. */
    private fun auth(b: JsonObject): String? {
        val (t, u, p) = Triple(b.text("token"), b.text("user"), b.text("password"))
        return if (t.isNullOrBlank() && u.isNullOrBlank() && p.isNullOrBlank()) null else auth(t, u, p)
    }

    private fun service(web: Web, id: String): MusicProvider = services(web).firstOrNull { it.id == id } ?: throw IllegalArgumentException(tx("web_pick_a_connected_service_to_keep"))

    class Joining(val link: String, val me: String, val service: String, val playlist: String?, val folder: String, val auth: String?) {
        companion object {
            fun of(f: Map<String, String>) = Joining(f["link"].orEmpty(), f["name"].orEmpty(), f["service"].orEmpty(), f["playlist"], f["folder"].orEmpty(), auth(f))
            fun of(b: JsonObject) = Joining(b.text("link").orEmpty(), b.text("name").orEmpty(), b.text("service").orEmpty(), b.text("playlist"), b.text("folder").orEmpty(), auth(b))
        }
    }

    /** The one check of an address a group meets at, made here or named in an invite of any kind; blank: it meets at none. */
    fun checked(web: Web, address: String): String = address.also { a -> web.internalAddressProblem(a)?.let { throw IllegalArgumentException(it) } }

    fun join(web: Web, j: Joining): SharedGroup {
        val invite = Invite.parse(j.link) ?: throw IllegalArgumentException(if (Invite.newer(j.link)) web.env.text("follow_newer") else tx("web_not_an_invite_link_https_trackhop"))
        if (invite.collection) throw IllegalArgumentException(tx("web_that_is_a_collections_invite_join"))
        checked(web, invite.server)
        val folder = if (invite.transport == Invite.FOLDER) folder(web, j.folder) else ""
        val p = service(web, j.service)
        val local = PlaylistRef(p.id, j.playlist?.takeIf { it.isNotBlank() }, invite.name)
        return SharedGroups.join(web.env, invite, folder, File(folder).name, if (invite.follow) j.me.trim() else me(web, j.me), p.serviceId, local, j.auth?.takeIf { invite.transport == Invite.NTFY }).first
    }

    /** How the others see this member: the name given, else what this Trackhop is. */
    private fun me(web: Web, name: String) = name.trim().take(MAX_ME).ifEmpty { web.edition.product }

    /** A group to make. [made]: the playlist made for it, kept when the group then could not be, so a second try uses it. */
    class Creating(val name: String, val me: String, val service: String, val playlist: String, val via: String, val server: String, val folder: String, val file: String = "", val link: String = "", val linkPassword: String = "", private val signIn: () -> String?) {
        var made: PlaylistRef? = null
        /** The one an earlier try made, sent back by the form ("service|id|name"). */
        var before: PlaylistRef? = null
        val auth: String? get() = signIn()
        companion object {
            fun of(f: Map<String, String>) = Creating(
                f["group"].orEmpty(), f["name"].orEmpty(), f["service"].orEmpty(), f["playlist"].orEmpty(), f["via"].orEmpty().ifEmpty { Invite.NTFY },
                f["server"].orEmpty().trim().takeIf { f["other"] == "on" && it.isNotEmpty() } ?: NTFY, f["folder"].orEmpty(),
                f["file"].orEmpty(), f[if (f["via"] == Invite.DAV) "folderLink" else "fileLink"].orEmpty().trim(), f["linkPassword"].orEmpty(),
            ) { if (f["other"] == "on") auth(f) else null }.apply { before = f["made"]?.split('|', limit = 3)?.takeIf { it.size == 3 }?.let { PlaylistRef(it[0], it[1], it[2]) } }
            fun of(b: JsonObject) = Creating(
                b.text("group").orEmpty(), b.text("name").orEmpty(), b.text("service").orEmpty(), b.text("playlist") ?: NEW, b.text("meets").orEmpty().ifEmpty { Invite.NTFY },
                b.text("server").orEmpty().trim().ifEmpty { NTFY }, b.text("folder").orEmpty(),
                b.text("file").orEmpty(), b.text(if (b.text("meets") == Invite.DAV) "folderLink" else "fileLink").orEmpty().trim(), b.text("linkPassword").orEmpty(),
            ) { auth(b) }
        }
    }

    /** A new group around one of the user's playlists. Everything is checked before anything is made. */
    fun create(web: Web, c: Creating): SharedGroup {
        val env = web.env
        val name = c.name.trim().take(Invite.MAX_NAME).ifEmpty { throw IllegalArgumentException(tx("shared_missing", tx("shared_name"))) }
        val p = service(web, c.service)
        if (!p.canRemoveTracks) throw IllegalArgumentException(tx("web_pick_a_connected_service_to_keep"))
        if (c.playlist.isBlank()) throw IllegalArgumentException(tx("shared_missing", tx("shared_playlist")))
        val file = if (c.via == Invite.CLOUD) CloudServer.make(web, c.file) else ""
        val (at, atName) = when (c.via) {
            Invite.CLOUD, Invite.DAV -> CloudServer.ready(web, c.via, file, c.link, c.linkPassword).let { it to SharedGroups.placeOf(c.via, it) }
            Invite.NTFY -> {
                if (!NtfyServer.valid(c.server)) throw IllegalArgumentException(tx("shared_ntfy_server_invalid"))
                web.internalAddressProblem(c.server)?.let { throw IllegalArgumentException(it) }
                c.server to NtfyServer.hostOf(c.server)
            }
            Invite.SERVER -> (ServerLocks.config(env)?.address ?: throw IllegalArgumentException(tx("web_shared_no_server"))).let { it to NtfyServer.hostOf(it) }
            Invite.FOLDER -> folder(web, c.folder).let { it to File(it).name }
            else -> throw IllegalArgumentException(tx("shared_missing", tx("shared_via")))
        }
        val auth = if (c.via == Invite.NTFY) c.auth else null
        val local = if (c.playlist != NEW) {
            val l = runBlocking { p.playlists(env) }.let { all -> all.firstOrNull { it.id == c.playlist } ?: all.filter { it.name.equals(c.playlist, ignoreCase = true) }.singleOrNull() }
            when {
                // Just made by a try that failed: the service's list may not show it yet.
                l == null -> c.before?.takeIf { it.provider == p.id && it.playlistId == c.playlist } ?: throw IllegalArgumentException(tx("web_has_no_playlist", p.label(env), c.playlist))
                !l.ownedByMe -> throw IllegalArgumentException(tx("web_shared_not_yours", l.name))
                else -> PlaylistRef(p.id, l.id, l.name)
            }
        } else {
            if (!p.canCreatePlaylists) throw IllegalArgumentException(tx("web_cannot_create_playlists_pick_one_of", p.label(env)))
            val d = Signature.forNew(env)
            runBlocking { p.createPlaylist(env, name, d) }.also { Signature.noteCreated(env, p, it.id, d) }.let { PlaylistRef(p.id, it.id, it.name) }.also { c.made = it }
        }
        return SharedGroups.create(env, name, at, atName, me(web, c.me), p.serviceId, local, c.via, auth, cloudFile = file, linkPassword = if (c.via == Invite.DAV) c.linkPassword else "")
    }

    /** The folder a group meets in, now somewhere else on this computer. */
    fun moveFolder(web: Web, g: SharedGroup, path: String) {
        val f = folder(web, path)
        web.env.store.update { d -> d.copy(groups = d.groups.map { if (it.id == g.id) it.copy(folder = f, folderName = File(f).name) else it }) }
    }

    /** This member's own file in a group that meets through its members' files, made and tried first. */
    fun setFile(web: Web, g: SharedGroup, path: String, link: String) {
        val file = CloudServer.make(web, path)
        SharedGroups.setCloudFile(web.env, g, file, CloudServer.ready(web, Invite.CLOUD, file, link.trim()))
    }

    /** The link a friend sent of a file of theirs. */
    fun addFriend(web: Web, g: SharedGroup, link: String) {
        if (!SharedGroups.addCloudLink(web.env, g, checked(web, link).trim())) throw IllegalArgumentException(tx("shared_cloud_friend_not"))
    }

    fun json(env: ServerEnv, g: SharedGroup): JsonObject = buildJsonObject {
        val state = runCatching { SharedGroups.load(env, g.id) }.getOrNull()
        val members = state?.let { SharedGroups.members(g, it) }.orEmpty().filter { !it.left && !(g.follow && it.name.isBlank()) }
        put("id", g.id); put("name", g.name); put("transport", g.transport); put("syncId", g.jobId); if (g.follow) put("follow", true)
        put("members", JsonArray(members.map { m -> buildJsonObject { put("name", m.name); put("service", m.service); put("curator", m.curator); put("me", m.me) } }))
    }
}

/**
 * GET /shared, POST /shared (join with "link", create with "group"), GET /shared/{group} (with its invite), PUT
 * /shared/{group}/chat (a Telegram chat feeds it), PUT /shared/{group}/file (your file in the group, or a friend's), DELETE /shared/{group} (leave).
 */
internal fun Web.apiShared(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "shared" || rest.size > 3) return false
    fun <T> tried(block: () -> T): T? = runCatching(block).getOrElse { error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")); null }
    if (rest.size == 1) {
        when (method) {
            "GET" -> json(200, JsonArray(SharedServer.groups(env).map { SharedServer.json(env, it) }))
            "POST" -> {
                val b = body() ?: return true.also { error(400, "Send JSON: {\"link\", \"service\", \"name\"?, \"playlist\"?} to join, {\"group\", \"service\", \"playlist\"?, \"name\"?, \"meets\"?} for a new one.") }
                val new = b.text("link").isNullOrBlank() && !b.text("group").isNullOrBlank()
                val g = tried { if (new) SharedServer.create(this, SharedServer.Creating.of(b)) else SharedServer.join(this, SharedServer.Joining.of(b)) } ?: return true
                syncGroup(g, joined = !new)
                json(201, buildJsonObject { put("id", g.id); put("name", g.name); put("syncId", g.jobId); if (new) put("invite", SharedTransports.invite(env, g).link()) })
            }
            else -> return false
        }
        return true
    }
    val g = SharedServer.groups(env).firstOrNull { it.id == rest[1] } ?: return true.also { error(404, "Not in that group.") }
    when {
        rest.size == 2 && method == "GET" -> json(200, JsonObject(SharedServer.json(env, g) + buildJsonObject {
            val invite = SharedTransports.invite(env, g)
            put("invite", invite.link()); put("code", invite.code); put("where", g.folderName)
            CloudServer.own(env, g)?.let { put("fileLink", it) }
            put("waitsUntil", NtfyTransport.waitsUntil(env, g)?.let { JsonPrimitive(it) } ?: JsonNull)
            put("chats", JsonArray(ChatToGroup.chats(env, g).map { JsonPrimitive(it.channel) }))
        }))
        rest.size == 2 && method == "DELETE" -> {
            tried { SharedGroups.leave(env, g) } ?: return true
            json(200, buildJsonObject { put("left", g.id) })
        }
        rest.size == 3 && rest[2] == "chat" && method == "PUT" -> {
            if (!env.may(Permissions.API)) return true.also { error(403, "Telegram chats are not turned on for you: ask the admin.") }
            val c = ChatServer.find(env, body()?.text("chat").orEmpty()) ?: return true.also { error(404, "No chat with that id: see GET /api/v1/chats.") }
            val job = tried { ChatToGroup.link(env, c.channel, g) } ?: return true
            startSyncs(listOf(job)); runner.chats.tick()
            json(200, buildJsonObject { put("id", g.id); put("chat", c.channel); put("syncId", job.id) })
        }
        rest.size == 3 && rest[2] == "file" && method == "PUT" -> {
            if (g.transport != Invite.CLOUD) return true.also { error(400, "That group does not meet through files in a cloud.") }
            val b = body() ?: JsonObject(emptyMap())
            val friend = b.text("friend").orEmpty().trim()
            tried {
                if (friend.isNotEmpty()) SharedServer.addFriend(this, g, friend) else SharedServer.setFile(this, g, b.text("file").orEmpty(), b.text("fileLink").orEmpty())
            } ?: return true
            syncGroup(g)
            json(200, buildJsonObject { put("id", g.id); CloudServer.own(env, g)?.let { put("fileLink", it) } })
        }
        else -> return false
    }
    return true
}
