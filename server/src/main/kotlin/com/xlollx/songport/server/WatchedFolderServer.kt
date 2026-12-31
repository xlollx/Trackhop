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

    /** Whether this person may have [folder] watched: with folders allowed, and on a shared server only one called like them, unless they manage it. */
    private fun allowed(env: ServerEnv, folder: File): Boolean {
        if (!env.may(Permissions.FOLDERS)) return false
        if (env.permissions == null) return true
        val real = runCatching { folder.canonicalFile }.getOrNull() ?: return false
        // The others' Trackhops are beside this person's: root/users/<name>.
        val root = env.dataDir.canonicalFile.parentFile?.parentFile ?: return false
        return !real.startsWith(root) && (env.may(Permissions.ADMIN) || real.name == env.dataDir.name)
    }

    fun source(env: ServerEnv): FolderWatch.Source? =
        env.store.data.settings.watchedFolder.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory && allowed(env, it) }?.let(::Dir)

    /** Why [folder] cannot be watched, or null. */
    fun problem(env: ServerEnv, folder: String, vars: Map<String, String> = System.getenv()): String? {
        val dir = File(folder)
        return when {
            !env.may(Permissions.FOLDERS) -> tx("web_folders_on_the_server_are_not")
            // The closed package sees none of the person's folders until they open it one.
            dir.isAbsolute && !dir.isDirectory && vars["FLATPAK_ID"] != null ->
                tx("web_fwatch_flatpak", folder, "flatpak override --user --filesystem='${folder.replace("'", "'\\''")}:ro' ${vars["FLATPAK_ID"]}")
            !dir.isAbsolute || !dir.isDirectory -> tx("web_is_not_a_folder_here_create", folder)
            !allowed(env, dir) -> tx("web_fwatch_own_folder", env.dataDir.name)
            // Trackhop's own data is no place for files of others.
            dir.canonicalFile.startsWith(env.dataDir.canonicalFile) || writesIn(env, dir) -> tx("fwatch_own")
            runCatching { Dir(dir).files() }.isFailure -> tx("fwatch_lost")
            else -> null
        }
    }

    private fun writesIn(env: ServerEnv, dir: File): Boolean = env.store.data.settings.let { s ->
        listOf(s.backupFolder, s.wantedFolder, s.gamesFolder, s.kodiFolder).any { it.isNotBlank() && runCatching { File(it).canonicalFile == dir.canonicalFile }.getOrDefault(false) }
    }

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

/** The folder's card on the File playlists page. Not in the iPhone app: iOS lets no app look at a folder outside its own by itself. */
internal fun Web.watchedFolderCard(): String {
    if (Auth.appRedirect != null || !env.may(Permissions.FOLDERS)) return ""
    val s = FolderWatch.state(env)
    val on = s.folder.isNotBlank()
    val lost = on && (WatchedFolderServer.source(env) == null || s.lost > 0)
    val said = if (!on) emptyList() else s.files.entries.mapNotNull { (name, f) -> FolderWatch.words(env, name, f)?.let { Triple(name, f, it) } }.sortedByDescending { it.second.why?.asks == true }
    // One line, as on the phone, that is open by itself while there is something to read in it.
    val sb = StringBuilder("""<details class="card" id="watched"${if (lost || said.isNotEmpty()) " open" else ""}><summary><b>${th("fwatch_title")}</b> <span class="muted">${if (on) h(s.folder) else th("wanted_folder_none")}</span></summary><p class="muted">${th("fwatch_desc")} ${if (on) th("web_fwatch_minute") else ""}</p>""")
    if (on) {
        if (lost) sb.append("""<p class="warn">⚠️ ${th("fwatch_lost")}</p>""")
        sb.append("<p>${th("fwatch_following", s.files.values.count { it.id.isNotEmpty() && it.why != FolderWatch.Why.GONE && it.why != FolderWatch.Why.DELETED })}")
        s.files.values.count { it.why == null && it.done != it.seen && it.missing == 0L }.takeIf { it > 0 }?.let { sb.append("<br>${th("fwatch_waiting", it)}") }
        if (s.more > 0) sb.append("<br>${th("fwatch_more", s.more)}")
        sb.append("</p>")
        if (said.isNotEmpty()) sb.append(said.joinToString("", "<ul>", "</ul>") { (name, f, words) ->
            "<li>${h(words)}" + (if (f.why?.asks == true) """ <a href="$WATCHED?name=${q(name)}">${th("fileup_look")}</a>""" else "") + "</li>"
        })
    }
    sb.append("""<form method="post" action="$WATCHED"><label for="watchfolder">${th("web_folder")}</label><input type="text" id="watchfolder" name="folder" value="${h(s.folder)}" placeholder="/playlists" autocapitalize="off" autocorrect="off" spellcheck="false">""")
    sb.append("""<p class="muted">${if (edition == Html.Edition.DESKTOP) th("web_leave_it_empty_to_stop") else th("web_with_docker_mount_a_volume_for")}</p>""")
    sb.append("""<p><button name="action" value="save">${th("web_lidarr_save")}</button>${if (on) """ <button class="secondary" name="action" value="look">${th("notices_check_now")}</button>""" else ""}</p></form></details>""")
    return sb.toString()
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
