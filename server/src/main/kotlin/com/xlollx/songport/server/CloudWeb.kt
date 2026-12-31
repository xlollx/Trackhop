package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.CloudFileTransport
import com.xlollx.songport.shared.CloudLinks
import com.xlollx.songport.shared.CloudState
import com.xlollx.songport.shared.CloudWays
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import java.io.File

/**
 * The user's cloud as a way to meet, on the pages and in the API: their file ([Invite.CLOUD]), here a path in a folder
 * that the cloud's program keeps in step, and a Nextcloud's folder by its public link ([Invite.DAV]).
 */
internal object CloudServer {
    /** The name of the file made when a folder is given. */
    const val FILE_NAME = "Trackhop.trackhop"

    /** The file at the path typed (in it, when it is a folder), whose folder must be there already and be one this person may use. */
    fun file(web: Web, path: String): String {
        if (!SharedServer.folders(web)) throw IllegalArgumentException(SharedServer.noFolders(web))
        val typed = path.trim().ifEmpty { throw IllegalArgumentException(tx("shared_missing", tx("web_cloud_path"))) }
        val f = File(typed).let { if (it.isDirectory) File(it, FILE_NAME) else it }.absoluteFile
        val folder = f.parentFile ?: throw IllegalArgumentException(tx("web_shared_folder_missing", typed))
        web.wantedFolderProblem(folder.path)?.let { throw IllegalArgumentException(it) }
        // A link to a file elsewhere would lead out of the folders this person may use.
        if (java.nio.file.Files.isSymbolicLink(f.toPath())) throw IllegalArgumentException(tx("shared_cloud_err_write"))
        if (!folder.isDirectory) throw IllegalArgumentException(tx("web_shared_folder_missing", folder.path))
        return f.path
    }

    /** The file made (or the one Trackhop writes already), so that there is something to share. */
    fun make(web: Web, path: String): String = file(web, path).also { CloudWays.prepare(web.env, it) }

    /** Where a new group meets: the link given, tried first. [file]: checked by [make]; blank for a folder by its link. */
    fun ready(web: Web, transport: String, file: String, link: String, password: String = ""): String {
        if (link.isBlank()) throw IllegalArgumentException(if (transport == Invite.DAV) tx("shared_missing", tx("shared_dav_link")) else tx("web_cloud_made", file))
        web.internalAddressProblem(link)?.let { throw IllegalArgumentException(it) }
        return try { CloudWays.ready(web.env, transport, file, link, password) } catch (e: com.xlollx.songport.model.ProviderException) { throw IllegalArgumentException(e.message, e) }
    }

    /** This member's own link in [g], for the group's creator; null when they have no file. */
    fun own(env: ServerEnv, g: SharedGroup): String? =
        if (g.cloudFile.isBlank()) null else CloudFileTransport.load(env, g.id).own.ifBlank { g.folder.takeIf { g.createdHere }.orEmpty() }.ifBlank { null }

    /** The services whose file could not be read the last time. */
    fun trouble(env: ServerEnv, g: SharedGroup): String =
        CloudFileTransport.load(env, g.id).trouble.filterValues { it != CloudState.OLD }.keys.map(CloudLinks::service).distinct().joinToString(", ")
}

/** "A file in your cloud", on a form of its own or a new group's: where it is, the button that makes it, and its link. [act]: what the button sends. */
internal fun Web.cloudFields(file: String, link: String, act: String = "cloudfile"): String =
    """<p class="muted">${th("shared_cloud_make_desc")}</p><label for="g-file">${th("web_cloud_path")}</label><input type="text" id="g-file" name="file" value="${h(file)}" autocapitalize="none" spellcheck="false" placeholder="${if (edition == Html.Edition.DESKTOP) "" else "/shared"}" aria-describedby="g-filed"><p class="muted" id="g-filed">${th(if (edition == Html.Edition.DESKTOP) "web_cloud_path_desktop" else "web_cloud_path_server")}</p>
<p><button class="secondary" name="do" value="$act" formnovalidate>${th("shared_cloud_make")}</button></p>
<p><b>${th("shared_cloud_share")}</b><br><span class="muted">${th("shared_cloud_share_desc")}</span></p>
<label for="g-flink">${th("shared_cloud_link")}</label><input type="url" id="g-flink" name="fileLink" value="${h(link)}" maxlength="${CloudLinks.MAX}" placeholder="https://" autocomplete="off">"""

/** A Nextcloud's folder: its public link and that link's password. */
internal fun davFields(link: String): String =
    """<p class="muted">${th("shared_dav_desc")}</p><label for="g-dav">${th("shared_dav_link")}</label><input type="url" id="g-dav" name="folderLink" value="${h(link)}" maxlength="${CloudLinks.MAX}" placeholder="https://" autocomplete="off">
<label for="g-davp">${th("shared_dav_password")}</label><input type="password" id="g-davp" name="linkPassword" maxlength="100" autocomplete="off">"""

/** One way to meet, as the app's cards: the chosen one opens on what it needs. */
internal fun wayCard(chosen: String, key: String, icon: String, title: String, about: String, inside: String): String =
    """<div class="via"><label>${SettingsRows.icon(icon)}<span><b>${h(title)}</b><small>${h(about)}</small></span><input type="radio" name="via" value="$key"${if (chosen == key) " checked" else ""}></label>${if (inside.isEmpty()) "" else """<div class="via-b">$inside</div>"""}</div>"""

/** The "Other ways", closed until asked for: never over the one that is chosen. */
internal fun otherWays(chosen: Boolean, cards: String): String = if (cards.isEmpty()) "" else
    """<details class="ways"${if (chosen) " open" else ""}><summary><b>${th("shared_other_ways")}</b><small>${th("shared_other_ways_desc")}</small></summary>$cards</details>"""

/** How a group that meets through its members' files stands on its page: this member's file, a friend's to add, what was not read. */
internal fun Web.cloudRows(g: SharedGroup, here: String, typed: String?): List<String> {
    fun form(todo: String, inside: String) = """<form method="post" action="$here">$inside<p><button name="do" value="$todo">${th("save")}</button></p></form>"""
    val own = CloudServer.own(env, g)
    val mine = CloudWays.mine(env)
    val about = own?.let(CloudLinks::service) ?: tx("shared_cloud_mine_none")
    val send = if (own == null || g.createdHere) "" else """<label for="g-own">${th("shared_cloud_link")}</label><input type="text" id="g-own" readonly value="${h(own)}" onclick="this.select()">"""
    val trouble = CloudServer.trouble(env, g)
    return listOf(
        when {
            // Who only follows one person's playlist writes nothing.
            g.follow && !g.createdHere -> """<div class="gline">${SettingsRows.icon("cloud")}<span><b>${th("shared_via_cloud")}</b><small>${h(g.folderName)}</small></span></div>"""
            !SharedServer.folders(this) -> """<div class="gline">${SettingsRows.icon("cloud")}<span><b>${th("shared_cloud_mine")}</b><small>${h(if (own != null) about else SharedServer.noFolders(this))}</small></span></div>"""
            else -> SettingsRows.fold("cloud", "cloud", tx("shared_cloud_mine"), about, send + form("cloud", cloudFields(typed ?: g.cloudFile.ifBlank { mine?.first.orEmpty() }, own ?: mine?.second.orEmpty(), "cloudmake")), open = typed != null)
        },
        if (g.follow || !g.createdHere) "" else SettingsRows.fold("friend", "person", tx("shared_cloud_friend"), tx("shared_cloud_friend_desc"),
            form("friend", """<label for="g-friend">${th("shared_cloud_link")}</label><input type="url" id="g-friend" name="fileLink" maxlength="${CloudLinks.MAX}" placeholder="https://" required>""")),
        if (trouble.isEmpty()) "" else """<p class="err" style="margin:10px 16px">${th("shared_cloud_trouble", trouble)}</p>""",
    )
}
