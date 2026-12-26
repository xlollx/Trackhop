package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * "Start from scratch" (Settings, `trackhop reset`, POST /api/v1/reset): everything Trackhop keeps on
 * this computer is deleted, and it starts empty. It touches Trackhop's own data folder and nothing
 * else: not the backup folder or the "wanted" folder the person chose, not the program, not the
 * playlists on the services. [refusal] says no to a folder that does not look like Trackhop's.
 */
internal object DataReset {
    /** What has to be typed (page and API) to confirm. */
    const val WORD = "RESET"

    /** Files Trackhop makes in its data folder: one of them has to be there, else this is not its folder. */
    private val MARKERS = listOf("store.json", "tokens.json", "cli.json", "songport.log", "updates.properties")

    /** What to run after the data is gone: the process stops without saving what it holds (that would write it all back). */
    @Volatile internal var exit: () -> Unit = { Runtime.getRuntime().halt(0) }

    /** Why [dir] must not be emptied, in words for the person; null when it is Trackhop's own folder. */
    fun refusal(dir: File, home: File = File(System.getProperty("user.home").orEmpty().ifBlank { "/" })): String? {
        val real = runCatching { dir.canonicalFile.toPath() }.getOrNull() ?: return tx("web_the_data_folder_cannot_be_read")
        if (!Files.isDirectory(real)) return tx("web_there_is_no_data_folder_to")
        val homePath = runCatching { home.canonicalFile.toPath() }.getOrNull()
        if (tooBroad(real, homePath)) return tx("web_the_data_folder_is_which_is", real)
        val named = real.any { it.toString().let { n -> n.equals("trackhop", true) || n.equals("songport", true) } } || real.toString() == "/data"
        if (!named) return tx("web_the_data_folder_is_not_named", real)
        if (MARKERS.none { Files.exists(real.resolve(it), java.nio.file.LinkOption.NOFOLLOW_LINKS) }) return tx("web_does_not_look_like_trackhops_data", real)
        return null
    }

    /** A folder too broad to empty: the root, a top-level one (but /data, the Docker image's own volume), or the home folder or above it. */
    internal fun tooBroad(real: Path, homePath: Path?): Boolean =
        (real.nameCount < 2 && real != real.fileSystem.getPath("/data")) || real.root == real || (homePath != null && (real == homePath || homePath.startsWith(real)))

    /**
     * Empties [dir] (the folder itself stays), links removed as links and never followed. Returns how
     * many files and folders it removed; throws when [refusal] says no.
     */
    fun wipe(dir: File, home: File = File(System.getProperty("user.home").orEmpty().ifBlank { "/" })): Int {
        refusal(dir, home)?.let { throw IllegalStateException(it) }
        val root = dir.canonicalFile.toPath()
        var n = 0
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                // Desktop's lock on its folder (DesktopApp.lockDataDir), held by this very process.
                if (file.parent == root && file.fileName.toString() == "trackhop.lock") return FileVisitResult.CONTINUE
                if (Files.deleteIfExists(file)) n++
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            override fun postVisitDirectory(d: Path, exc: IOException?): FileVisitResult {
                if (d != root && runCatching { Files.deleteIfExists(d) }.getOrDefault(false)) n++
                return FileVisitResult.CONTINUE
            }
        })
        return n
    }

    /** The data folder is emptied and the process stops: the next start is a first start. */
    fun reset(env: ServerEnv, runner: Runner): Int {
        runner.stop()
        // The browser's profiles, which may be elsewhere (the browser container, a browser that is a Snap): each is a session too.
        env.tokens.ids().forEach { id -> BrowserEngine.forget(env.dataDir, id); env.tokens.get(id)?.let { t -> BrowserRecipeTransport.profileOf(env, t) }?.let { BrowserEngine.forgetProfile(it, "custom") } }
        val n = wipe(env.dataDir)
        // The iPhone's Keychain is not in the folder: its sign-ins go too.
        if (JsonTokenVault.elsewhere != null) env.tokens.ids().forEach { env.tokens.clear(it) }
        // After the answer has left. Whatever was still being written in the meantime goes too, then it stops.
        Thread {
            Thread.sleep(1200)
            runCatching { wipe(env.dataDir) }
            exit()
        }.apply { isDaemon = false }.start()
        return n
    }

    /** True when the request was made on this very computer, not through a proxy (which would show as loopback too). */
    fun local(ex: HttpExchange): Boolean =
        ex.remoteAddress?.address?.isLoopbackAddress == true &&
            listOf("X-Forwarded-For", "Forwarded", "X-Real-IP").none { ex.requestHeaders.getFirst(it) != null }
}

/** Who may reset: one person's Trackhop (not a shared server's, where the folder is everybody's). */
internal fun Web.mayReset(): Boolean = account == null && env.may(Permissions.ADMIN)

/** POST /api/v1/reset {"confirm":"RESET"}: from this computer only. */
internal fun Web.apiReset(ex: HttpExchange, method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("reset")) return false
    if (method != "POST") return true.also { error(405, "Use POST.") }
    if (!DataReset.local(ex)) return true.also { error(403, "Start from scratch works from this computer only (127.0.0.1), not over the network or through a proxy.") }
    if (!mayReset()) return true.also { error(403, "Not turned on for you: on a shared server this is the admin's, in the server's own folder.") }
    val b = apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"confirm\": \"${DataReset.WORD}\"}.") }
    if (b.text("confirm") != DataReset.WORD) return true.also { error(400, "Everything Trackhop keeps here is deleted: send {\"confirm\": \"${DataReset.WORD}\"} to say you mean it. Save a backup first: GET /api/v1/config.") }
    DataReset.refusal(env.dataDir)?.let { return true.also { _ -> error(409, it) } }
    val n = DataReset.reset(env, runner)
    json(200, buildJsonObject { put("deleted", n); put("stopped", true) })
    return true
}

/** The Settings card that leads to the page. */
internal fun Web.resetCard(): String =
    """<div class="card" id="reset"><h3>${th("reset_title")}</h3><p class="muted">${th("web_deletes_everything_trackhop_keeps")}</p>
<p class="actions"><a class="button secondary" href="/settings/reset">${th("web_start_from_scratch")}</a></p></div>"""

/** Settings › Start from scratch: what goes, a backup, then the word RESET. */
internal fun Web.resetPage(r: Web.Req) {
    if (!mayReset()) return send(r.ex, 403, page(tx("reset_title"), NOT_ALLOWED))
    if (r.method == "POST") {
        if (r.form["confirm"]?.trim() != DataReset.WORD || r.form["understood"] != "on") {
            return redirect(r.ex, "/settings/reset?err=${q(tx("web_nothing_was_deleted_type_and_tick", DataReset.WORD))}")
        }
        DataReset.refusal(env.dataDir)?.let { return redirect(r.ex, "/settings/reset?err=${q(it)}") }
        val n = DataReset.reset(env, runner)
        return send(r.ex, 200, page(tx("web_trackhop_was_reset"), """<div class="card ok"><p>${th("web_everything_is_deleted_items", n)}</p><p>${th("web_open_it_again_to_start_from")}</p></div>"""))
    }
    val dir = runCatching { env.dataDir.canonicalPath }.getOrDefault(env.dataDir.path)
    val problem = DataReset.refusal(env.dataDir)
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><h3>${th("reset_title")}</h3>
<p>${th("web_this_deletes_everything_trackhop", h(dir))}</p>
<ul><li>${th("web_your_syncs_their_history_and_the")}</li><li>${th("web_every_sign_in_and_key_the")}</li><li>${th("web_saved_matches_the_playlist_files")}</li></ul>
<p>${th("web_it_cannot_be_undone_not_deleted", """<a href="https://trackhop.org/guide/desktop#remove-it">""")}</p></div>""")
    body.append("""<div class="card"><h3>${th("web_1_a_backup_first")}</h3><p class="muted">${th("web_the_trackhop_file_holds_your_syncs")}</p>
<p class="actions"><a class="button" href="/tools/config?download=1&amp;history=on">${th("web_download_a_backup")}</a></p></div>""")
    if (problem != null) {
        body.append("""<div class="card err"><p>${h(problem)}</p></div>""")
    } else {
        body.append("""<form method="post" action="/settings/reset" class="card"><h3>${th("web_2_delete_it_all")}</h3>
<label class="check"><input type="checkbox" name="understood"> ${th("web_i_understand_that_everything_above")}</label>
<label>${th("reset_type", DataReset.WORD)}</label><input name="confirm" autocomplete="off" required>
<p class="actions"><button class="danger" onclick="return confirm('${h(Html.js(tx("web_reset_confirm")))}')">${th("reset_final_confirm")}</button> <a href="/settings">${th("cancel")}</a></p></form>""")
    }
    send(r.ex, 200, page(tx("reset_title"), body.toString()))
}
