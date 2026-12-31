package com.xlollx.songport.server

import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.FileUpdate
import com.xlollx.songport.sync.FolderWatch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** The File playlists' watched folder (#267, core [FolderWatch]) as a folder of this computer or, with Docker, a mounted volume. */
internal object WatchedFolderServer {
    /** The plain files right in [root]. A link is never followed, neither here nor when the file is opened: it may lead out of the folder. */
    class Dir(private val root: File) : FolderWatch.Source {
        private fun real(): Path = root.toPath().toRealPath()

        override fun files(): List<FolderWatch.Entry> = Files.newDirectoryStream(real()).use { all ->
            all.mapNotNull { p ->
                // One that goes away while the folder is listed is not there.
                val a = runCatching { Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) }.getOrNull()
                if (a?.isRegularFile == true) FolderWatch.Entry(p.fileName.toString(), a.size(), a.lastModifiedTime().toMillis()) else null
            }
        }

        override fun open(name: String): InputStream {
            require(name.isNotEmpty() && name != "." && name != ".." && name.none { it == '/' || it == '\\' }) { "not a file of the folder" }
            return Files.newInputStream(real().resolve(name), LinkOption.NOFOLLOW_LINKS)
        }
    }

    /**
     * Where a shared server keeps each person's folder, `<base>/<user name>` (TRACKHOP_FOLDERS_BASE), and the only place an assistant
     * may point Trackhop at; null: only the admin chooses folders, and no assistant does.
     */
    @Volatile internal var base: File? = System.getenv(BASE)?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isAbsolute }

    const val BASE = "TRACKHOP_FOLDERS_BASE"

    /** This person's folder on a shared server, the only one they may have watched; null where the admin set no place for it. */
    fun own(env: ServerEnv): File? = base?.let { File(runCatching { it.canonicalFile }.getOrDefault(it), env.dataDir.name) }

    /** Whether this person chooses among the server's folders: nobody shares it, or they manage it. */
    fun chooses(env: ServerEnv) = env.permissions == null || env.may(Permissions.ADMIN)

    /** Whether [folder] is the [base] or in it, links followed: as far as a token or an assistant may point. */
    fun inBase(folder: String): Boolean = base.let { b -> b != null && runCatching { File(folder).canonicalFile.startsWith(b.canonicalFile) }.getOrDefault(false) }

    /** Whether this person may have [folder] watched: with folders allowed, and on a shared server only their [own], unless they manage it. */
    private fun allowed(env: ServerEnv, folder: File): Boolean {
        if (!env.may(Permissions.FOLDERS)) return false
        if (env.permissions == null) return true
        val real = runCatching { folder.canonicalFile }.getOrNull() ?: return false
        // The others' Trackhops are beside this person's: root/users/<name>.
        val root = env.dataDir.canonicalFile.parentFile?.parentFile ?: return false
        return !real.startsWith(root) && (chooses(env) || real == own(env))
    }

    fun source(env: ServerEnv): FolderWatch.Source? =
        env.store.data.settings.watchedFolder.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory && allowed(env, it) }?.let(::Dir)

    /** Why [folder] cannot be watched, or null. */
    fun problem(env: ServerEnv, folder: String, vars: Map<String, String> = System.getenv()): String? {
        val dir = File(folder)
        return when {
            !env.may(Permissions.FOLDERS) -> tx("web_folders_on_the_server_are_not")
            // Before anything is said of what there is on the server.
            !chooses(env) && !allowed(env, dir) -> notTheirs(env)
            // The closed package sees none of the person's folders until they open it one.
            dir.isAbsolute && !dir.isDirectory && vars["FLATPAK_ID"] != null ->
                tx("web_fwatch_flatpak", folder, "flatpak override --user --filesystem='${folder.replace("'", "'\\''")}:ro' ${vars["FLATPAK_ID"]}")
            !dir.isAbsolute || !dir.isDirectory -> tx("web_is_not_a_folder_here_create", folder)
            // Trackhop's own data, this person's or another's, is no place for files of others.
            !allowed(env, dir) || dir.canonicalFile.startsWith(env.dataDir.canonicalFile) || FolderWatch.writesIn(env.store.data.settings, folder) -> tx("fwatch_own")
            runCatching { Dir(dir).files() }.isFailure -> tx("fwatch_lost")
            else -> null
        }
    }

    /** Which folder is theirs, or that the admin set none. */
    fun notTheirs(env: ServerEnv): String = own(env)?.let { tx("web_fwatch_own_folder", it.path) } ?: tx("web_fwatch_admin_only")

    /**
     * Why this person may not choose [folder] for the backups, the lists or the games, or null: whoever shares the server without managing
     * it stays in their [own] folder or in Trackhop's data of theirs. [now] is the folder chosen already: it stays good, nothing that works stops.
     */
    fun outside(env: ServerEnv, folder: String, now: String): String? {
        if (chooses(env) || folder == now) return null
        val real = runCatching { File(folder).canonicalFile }.getOrNull()
        return if (real != null && File(folder).isAbsolute && listOfNotNull(own(env), env.dataDir.canonicalFile).any { real.startsWith(it) }) null else where(env)
    }

    /** Where this person's folders are on a shared server, in a sentence; null for who chooses any. */
    fun where(env: ServerEnv): String? = if (chooses(env)) null else own(env)?.let { tx("web_folder_own_or_in_it", it.path) } ?: tx("web_fwatch_admin_only")

    /** Why Trackhop's own files cannot go to [folder], or null: its lists would come back as playlists, over and over. */
    fun taken(env: ServerEnv, folder: String): String? = if (FolderWatch.isWatched(env.store.data.settings, folder)) tx("fwatch_is_watched") else null

    /** One look, and what it leaves to answer said on the Notifications page. */
    fun look(env: ServerEnv, now: Long = System.currentTimeMillis()): FolderWatch.Result {
        if (env.store.data.settings.watchedFolder.isBlank()) return FolderWatch.Result()
        return FolderWatch.look(env, source(env), now).also { r ->
            r.notice?.let { NotifyHistory.of(env).add("notice", it.title, it.text, it.target) }
        }
    }

    fun json(env: ServerEnv): JsonObject {
        val s = FolderWatch.state(env)
        return buildJsonObject {
            put("folder", s.folder); put("readable", source(env) != null); put("lookedAt", if (s.at > 0) JsonPrimitive(s.at) else JsonNull)
            put("files", JsonArray(s.files.map { (name, f) ->
                buildJsonObject {
                    put("file", name); put("playlist", f.id.ifEmpty { null }?.let { JsonPrimitive("$it.csv") } ?: JsonNull)
                    put("state", f.why?.name?.lowercase() ?: if (f.done == f.seen) "followed" else "waiting"); put("asks", f.why?.asks == true)
                }
            }))
        }
    }
}

private const val WATCHED = "/files/watched"
private const val FILES = "/connectors/csv"

/**
 * The field of a folder of the server, [now] in it. Who shares the server without managing it reads which is theirs, and has no
 * field where the admin set no place and there is nothing to stop.
 */
internal fun Web.folderField(now: String, example: String, id: String? = null, label: String = th("web_folder")): String {
    // A phone has its own window for it.
    if (FolderPick.chooser != null) return FolderPick.field(now, env)
    val where = WatchedFolderServer.where(env)
    val said = where?.let { """<p class="warn">⚠️ ${h(it)}</p>""" }.orEmpty()
    val own = WatchedFolderServer.own(env)?.path
    if (where != null && own == null && now.isBlank()) return """$said<input type="hidden" name="folder" value="">"""
    return """$said<label${id?.let { " for=\"$it\"" }.orEmpty()}>$label</label><input type="text"${id?.let { " id=\"$it\"" }.orEmpty()} name="folder" value="${h(now)}" placeholder="${h(if (where != null && own != null) own else example)}">"""
}

/** The folder's card on the File playlists page. The iPhone app looks at it while it is open. */
internal fun Web.watchedFolderCard(): String {
    if (!env.may(Permissions.FOLDERS)) return ""
    val s = FolderWatch.state(env)
    val on = s.folder.isNotBlank()
    val theirs = WatchedFolderServer.chooses(env) || WatchedFolderServer.own(env) != null
    val lost = if (!theirs) WatchedFolderServer.notTheirs(env) else FolderWatch.trouble(env, s, WatchedFolderServer.source(env) != null)
    val said = if (!on) emptyList() else s.files.entries.mapNotNull { (name, f) -> FolderWatch.words(env, name, f)?.let { Triple(name, f, it) } }.sortedByDescending { it.second.why?.asks == true }
    // One line, as on the phone, that is open by itself while there is something to read in it.
    val sb = StringBuilder("""<form method="post" action="$WATCHED" class="card wt-form">""")
    if (lost != null) sb.append("""<p class="warn">⚠️ ${h(lost)}</p>""")
    if (on) {
        sb.append("<p>${th("fwatch_following", s.files.values.count { it.id.isNotEmpty() && it.why != FolderWatch.Why.GONE && it.why != FolderWatch.Why.DELETED })}")
        s.files.values.count { it.why == null && it.done != it.seen && it.missing == 0L }.takeIf { it > 0 }?.let { sb.append("<br>${th("fwatch_waiting", it)}") }
        if (s.more > 0) sb.append("<br>${th("fwatch_more", s.more)}")
        sb.append("</p>")
        if (said.isNotEmpty()) sb.append(said.joinToString("", "<ul>", "</ul>") { (name, f, words) ->
            "<li>${h(words)}" + (if (f.why?.asks == true) """ <a href="$WATCHED?name=${q(name)}">${th("fileup_look")}</a>""" else "") + "</li>"
        })
    }
    fun fold() = ToolLook.fold("watched", "folder", tx("fwatch_title"), if (on) FolderPick.label(s.folder) else tx("wanted_folder_none"), sb.toString(), open = on && lost != null || said.isNotEmpty(), wrong = on && lost != null)
    // With no folder of theirs to choose, what is left is to stop.
    if (!theirs && !on) { sb.append("</form>"); return fold() }
    val phone = FolderPick.chooser != null
    if (phone) sb.append(FolderPick.field(s.folder, env))
    else sb.append("""<label for="watchfolder">${th("web_folder")}</label><input type="text" id="watchfolder" name="folder" value="${h(s.folder)}" placeholder="${h(if (WatchedFolderServer.chooses(env)) "/playlists" else WatchedFolderServer.own(env)?.path.orEmpty())}" autocapitalize="off" autocorrect="off" spellcheck="false">""")
    if (!phone) sb.append("""<p class="muted">${if (edition == Html.Edition.DESKTOP) th("web_leave_it_empty_to_stop") else th("web_with_docker_mount_a_volume_for")}</p>""")
    sb.append("""<p class="wt-do">${if (phone) "" else """<button name="action" value="save">${th("web_lidarr_save")}</button>"""}${if (on) """ <button class="secondary" name="action" value="look">${th("notices_check_now")}</button>""" else ""}</p>""")
    sb.append("""<p class="muted">${th("fwatch_desc")} ${if (on) th("web_fwatch_minute") else ""}</p></form>""")
    return fold()
}

/** POST /files/watched: the folder saved, or looked at now. */
internal fun Web.watchedFolderGo(r: Web.Req) {
    if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_not_allowed"), NOT_ALLOWED))
    if (r.form["action"] == "look") {
        val l = lookNow()
        val asks = FolderWatch.state(env).files.values.count { it.why?.asks == true }
        return redirect(r.ex, "$FILES?ok=${q(tx("fwatch_looked", l.added.size, l.updated.size, asks) + if (l.waiting > 0) "\n" + tx("fwatch_waiting", l.waiting) else "")}")
    }
    val folder = r.form["folder"].orEmpty().trim()
    if (folder.isNotEmpty()) WatchedFolderServer.problem(env, folder)?.let { return redirect(r.ex, "$FILES?err=${q(it)}") }
    setWatchedFolder(folder)
    redirect(r.ex, "$FILES?ok=${q(if (folder.isEmpty()) tx("web_saved_no_folder") else tx("web_lidarr_saved"))}")
}

internal fun Web.setWatchedFolder(folder: String) {
    env.store.updateSettings { it.copy(watchedFolder = folder) }
    // Seen at once, so that the next look, within a minute, reads them.
    if (folder.isNotEmpty()) WatchedFolderServer.look(env)
}

/** A look asked for: files that changed a moment ago are waited for, once. */
internal fun Web.lookNow(): FolderWatch.Result {
    val first = WatchedFolderServer.look(env)
    if (first.waiting == 0) return first
    Thread.sleep(FolderWatch.QUIET_MS + 200)
    val then = WatchedFolderServer.look(env)
    return FolderWatch.Result(first.added + then.added, first.updated + then.updated, then.waiting, then.notice)
}

/** GET /files/watched?name=: the question of one file of the folder, on the page of the updates. */
internal fun Web.watchedFilePage(r: Web.Req) {
    if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_not_allowed"), NOT_ALLOWED))
    val name = r.query["name"]?.takeIf { it.isNotEmpty() } ?: return redirect(r.ex, FILES)
    val gone = "$FILES?err=${q(tx("fileup_gone", name))}"
    val question = try { FolderWatch.ask(env, WatchedFolderServer.source(env), name) } catch (e: FileUpdate.Refused) {
        val f = FolderWatch.state(env).files[name] ?: return redirect(r.ex, gone)
        return redirect(r.ex, "$FILES?err=${q(refusal(e, name, f.id.ifEmpty { LocalFilesProvider.nameOf(name) }))}")
    } ?: return redirect(r.ex, gone)
    val id = question.playlistId ?: return redirect(r.ex, gone)
    // The same by now (updated by hand, or written back): nothing is left to ask.
    if (runCatching { LocalFilesProvider.planUpdate(env, id, name, question.read).nothingNew }.getOrDefault(false)) {
        FolderWatch.answered(env, name, question.mark, id)
        return redirect(r.ex, "$FILES?ok=${q(tx("fileup_nothing", id))}")
    }
    redirect(r.ex, "/files/update?t=" + FileUpdates.keep(FileUpdates.Pending(env.owner, name, listOf(FileUpdates.Item(id, question.read)), exists = question.taken, watched = question.mark)))
}

/** Where a notice of the watched folder leads. */
internal fun watchedUrl(t: NotifTarget.WatchedFile): String = t.name?.let { "$WATCHED?name=${java.net.URLEncoder.encode(it, Charsets.UTF_8)}" } ?: "$FILES#watched"
