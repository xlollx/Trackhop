package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.FileUpdate
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.sync.PlaylistFiles
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * "Update from file" on Desktop and Docker (#267, core [FileUpdate]): the uploaded file is read, what it would change
 * is shown, and only the button of that page writes it. The same page asks what to do with a new import that has the
 * name of a playlist already here.
 */
internal object FileUpdates {
    private const val KEEP_MS = 60 * 60 * 1000L

    class Item(val playlistId: String, val read: FileUpdate.Read)

    /** [exists]: an import that found its name taken, so that a second playlist can be made of it instead. */
    class Pending(val owner: String, val fileName: String, val items: List<Item>, val exists: Boolean, /** Of the watched folder: the file as it was read ([com.xlollx.songport.sync.FolderWatch.Question.mark]). */ val watched: String? = null, val at: Long = System.currentTimeMillis())

    private val pending = ConcurrentHashMap<String, Pending>()
    private val random = SecureRandom()

    /** As [LibraryUploads.keep]: for an hour, the last ones of each user, as they hold the songs' names in memory. */
    fun keep(p: Pending): String {
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at > KEEP_MS }
        pending.entries.filter { it.value.owner == p.owner }.sortedBy { it.value.at }.dropLast(2).forEach { pending.remove(it.key) }
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        pending[token] = p
        return token
    }

    fun get(token: String, owner: String): Pending? = pending[token]?.takeIf { it.owner == owner && System.currentTimeMillis() - it.at <= KEEP_MS }
    /** True for the one request that ends it: a double click does not make two playlists. */
    fun drop(token: String): Boolean = pending.remove(token) != null
}

private const val PAGE = "/files/update"

/** Why nothing was taken from [fileName] for [id], in the page's language. */
internal fun refusal(e: FileUpdate.Refused, fileName: String, id: String): String = when (e.why) {
    FileUpdate.Why.EMPTY -> tx("fileup_empty", fileName, id)
    FileUpdate.Why.CUT_SHORT -> tx("fileup_cut", fileName, id)
    FileUpdate.Why.UNREADABLE -> tx("fileup_unreadable", fileName, id)
    FileUpdate.Why.OTHER_PLAYLISTS -> tx("fileup_several", fileName, id)
    FileUpdate.Why.GONE -> tx("fileup_gone", id)
}

/** The playlist [ask] names, with or without ".csv", if a file can update it: dated backups are left as they were made. */
private fun Web.updatable(ask: String): String? =
    csvFiles().firstOrNull { it.name == ask || it.nameWithoutExtension == ask }?.nameWithoutExtension?.takeIf { !LocalFilesProvider.isBackup(it) }

/** The links of one row of the File playlists. */
internal fun Web.fileUpdateLinks(id: String): String = if (LocalFilesProvider.isBackup(id)) "" else
    """ · <a href="$PAGE?f=${q(id)}">${th("fileup_from")}</a>"""

/** The one tap that takes the last update back; nothing where there is none. */
internal fun Web.undoButton(id: String): String =
    if (LocalFilesProvider.updatedAt(env, id) == null) "" else Html.postButton("/files/${q("$id.csv")}", tx("fileup_undo"), "secondary", fields = mapOf("action" to "undo"))

/** Under the notice of an update just made: its undo, without looking for the playlist in the list. */
internal fun Web.undoCard(id: String?): String = id?.let(::updatable)?.let(::undoButton)?.takeIf { it.isNotEmpty() }?.let { """<div class="card">$it</div>""" } ?: ""

internal fun Web.undoFileUpdate(r: Web.Req, id: String) {
    val back = LocalFilesProvider.undoUpdate(env, id) ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_no_such_file"))}")
    env.log("files", "update of $id undone: ${back.trackCount} tracks")
    redirect(r.ex, "/connectors/csv?ok=${q(tx("fileup_undone", id))}")
}

/** The page a new file for [ask] leads to: what it would change, or why nothing was taken. Called with the upload still on the disk. */
internal fun Web.updateUploaded(ask: String, fileName: String, file: File): String {
    val id = updatable(ask) ?: return "/connectors/csv?err=${q(tx("fileup_gone", ask))}"
    val name = plainName(fileName)
    val read = try { FileUpdate.read(env, id, name, env.text("liked_songs")) { file.inputStream() } } catch (e: FileUpdate.Refused) {
        env.log("files", "$id not updated from $name: ${e.message}")
        return "$PAGE?f=${q(id)}&err=${q(refusal(e, name, id))}"
    }
    return "$PAGE?t=" + FileUpdates.keep(FileUpdates.Pending(env.owner, name, listOf(FileUpdates.Item(id, read)), exists = false))
}

/** No file came for [ask], or [empty], one with nothing in it. */
internal fun Web.updateNotChosen(ask: String, empty: String?): String? = updatable(ask)?.let { id ->
    "$PAGE?f=${q(id)}&err=${q(if (empty == null) tx("web_choose_a_file") else tx("fileup_empty", plainName(empty), id))}"
}

/** The page that asks what to do with an import called as a playlist already here; null when the name is free, or the file has nothing for it. */
internal fun Web.nameTaken(name: String, fileName: String, read: (String) -> FileUpdate.Read): String? {
    val id = LocalFilesProvider.namesake(env, name) ?: return null
    // What cannot be read for an update is imported, or refused, as any new file.
    val songs = try { read(id) } catch (_: FileUpdate.Refused) { return null }
    return "$PAGE?t=" + FileUpdates.keep(FileUpdates.Pending(env.owner, fileName, listOf(FileUpdates.Item(id, songs)), exists = true))
}

internal fun plainName(fileName: String) = fileName.substringAfterLast('/').substringAfterLast('\\')

/** [lib]'s songs as an update takes them. */
internal fun ItunesLibrary.forUpdate(tracks: List<com.xlollx.songport.model.Track>) = FileUpdate.Read(tracks, leftOutWhy, videos)

/** The names of [p]'s playlists that are File playlists already, for the tick of the library page. */
internal fun Web.namesHere(p: LibraryUploads.Pending): List<String> =
    (p.library.choices.map { it.name } + LibraryUploads.baseName(p.fileName)).mapNotNull { LocalFilesProvider.namesake(env, it) }.distinct()

/** GET /files/update: the file to pick for a playlist (?f=), or what the file picked would change (?t=). */
internal fun Web.fileUpdatePage(r: Web.Req) {
    r.query["f"]?.let { return pickFile(r, it) }
    val token = r.query["t"].orEmpty()
    val p = FileUpdates.get(token, env.owner) ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("fileup_expired"))}")
    val one = p.items.singleOrNull()
    val title = if (one != null) tx("fileup_title", one.playlistId) else tx("fileup_from")
    val sb = StringBuilder(notice(r)).append("""<p class="muted">${h(p.fileName)}${p.items[0].read.leftOut.text()?.let { " · " + h(it) } ?: ""}</p>""")
    if (p.exists && one != null) sb.append("""<p><b>${th("fileup_exists", h(one.playlistId))}</b></p>""")
    sb.append("""<form method="post" action="$PAGE"><input type="hidden" name="t" value="${h(token)}">""")
    var some = false
    p.items.forEachIndexed { i, item ->
        val plan = try { LocalFilesProvider.planUpdate(env, item.playlistId, p.fileName, item.read) } catch (e: FileUpdate.Refused) {
            sb.append("""<div class="card err">${h(refusal(e, p.fileName, item.playlistId))}</div>""")
            return@forEachIndexed
        }
        some = some || !plan.nothingNew
        sb.append(planCard(i, plan, alone = one != null))
    }
    if (some) sb.append("""<p class="muted">${th("fileup_keeps")}</p><p><button name="action" value="update">${if (p.exists) th("fileup_existing") else th("bell_update_update")}</button> """)
    else sb.append("<p>")
    if (p.exists) sb.append("""<button class="secondary" name="action" value="new" formnovalidate>${th("fileup_new")}</button> """)
    sb.append("""<a class="button secondary" href="/connectors/csv">${th("cancel")}</a></p></form>""")
    send(r.ex, 200, page(title, sb.toString()))
}

private fun Web.pickFile(r: Web.Req, ask: String) {
    val id = updatable(ask) ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_no_such_file"))}")
    val title = tx("fileup_title", id)
    send(r.ex, 200, page(title, notice(r) + """<form method="post" action="/files" enctype="multipart/form-data" class="card"><input type="hidden" name="update" value="${h(id)}">
<label for="upfile">${th("web_choose_a_file")}</label><input type="file" id="upfile" name="file" required>
<p class="muted">${th("fileup_keeps")}</p>
<p><button>${th("fileup_look")}</button> <a class="button secondary" href="/connectors/csv">${th("cancel")}</a></p></form>"""))
}

/** How many songs are named under "Added" and "Removed". */
private const val NAMED = 50

private fun planCard(i: Int, p: FileUpdate.Plan, alone: Boolean): String {
    val sb = StringBuilder("""<div class="card" id="plan-$i">""")
    // Only what the page showed is written: another content by then, and it is shown again.
    sb.append("""<input type="hidden" name="v:$i" value="${h(p.version)}">""")
    if (!alone) sb.append(
        if (p.nothingNew || p.doubt != null) "<p><b>${h(p.playlistId)}</b></p>"
        else """<label class="check"><input type="checkbox" name="u:$i" value="1" checked> <b>${h(p.playlistId)}</b></label>""",
    ) else if (p.doubt == null) sb.append("""<input type="hidden" name="u:$i" value="1">""")
    if (p.nothingNew) return sb.append("<p>${th("fileup_nothing", h(p.playlistId))}</p></div>").toString()
    sb.append("""<p class="count"><b>${th("fileup_counts", p.added.size, p.removed.size, p.same)}</b></p>""")
    if (p.onlyOrder) sb.append("<p>${th("fileup_order")}</p>")
    fun songs(label: String, l: List<com.xlollx.songport.model.Track>, open: Boolean) {
        if (l.isEmpty()) return
        sb.append("""<details${if (open) " open" else ""}><summary>$label: ${l.size}</summary><ul>""")
        l.take(NAMED).forEach { sb.append("<li>${h(it.toString())}</li>") }
        if (l.size > NAMED) sb.append("<li>${th("nf_and_more", l.size - NAMED)}</li>")
        sb.append("</ul></details>")
    }
    songs(th("nf_added"), p.added, open = p.added.size <= 10)
    songs(th("nf_removed"), p.removed, open = p.removed.size <= 10)
    val ask = when (p.doubt) {
        FileUpdate.Doubt.ANOTHER -> th("fileup_another", h(p.playlistId)) to th("fileup_another_ok")
        FileUpdate.Doubt.FEWER -> th("fileup_fewer", p.removed.size, p.before) to th("fileup_fewer_ok")
        null -> null
    }
    if (ask != null) sb.append("""<p class="warn"><b>⚠️ ${ask.first}</b></p><label class="check"><input type="checkbox" name="u:$i" value="1"${if (alone) " required" else ""}> ${ask.second}</label>""")
    return sb.append("</div>").toString()
}

/** POST /files/update: the ticked updates written, or (action=new) the file made a playlist of its own. */
internal fun Web.fileUpdateGo(r: Web.Req) {
    val token = r.form["t"].orEmpty()
    val gone = "/connectors/csv?err=${q(tx("fileup_expired"))}"
    val p = FileUpdates.get(token, env.owner) ?: return redirect(r.ex, gone)
    if (r.form["action"] == "new") {
        if (!p.exists || !FileUpdates.drop(token)) return redirect(r.ex, gone)
        val made = p.items.map { LocalFilesProvider.importTracks(env, it.playlistId, it.read.tracks, it.read.videos) to it.read.tracks.size }
        p.watched?.let { com.xlollx.songport.sync.FolderWatch.answered(env, p.fileName, it, made.single().first) }
        env.log("files", "imported ${p.fileName}: ${made.joinToString { "${it.first} (${it.second} tracks)" }}")
        return redirect(r.ex, "/connectors/csv?ok=${q(made.sumOf { it.second }.let { n -> tp("web_added_tracks_2", n, made.joinToString(", ") { it.first }, n) })}")
    }
    val back = "$PAGE?t=${q(token)}"
    val ticked = p.items.withIndex().filter { r.form["u:${it.index}"] == "1" }
    if (ticked.isEmpty()) return redirect(r.ex, back + (p.items.firstNotNullOfOrNull { unanswered(it, p.fileName) }?.let { "&err=${q(it)}" } ?: ""))
    val done = ArrayList<FileUpdate.Plan>()
    val problems = ArrayList<String>()
    for ((i, item) in ticked) {
        try {
            val plan = LocalFilesProvider.planUpdate(env, item.playlistId, p.fileName, item.read)
            if (plan.version != r.form["v:$i"]) throw FileUpdate.Changed()
            LocalFilesProvider.update(env, plan)
            p.watched?.let { com.xlollx.songport.sync.FolderWatch.answered(env, p.fileName, it, plan.playlistId) }
            if (!plan.nothingNew) done += plan
            env.log("files", "updated ${plan.playlistId} from ${p.fileName}: +${plan.added.size} -${plan.removed.size} =${plan.same}")
        } catch (e: FileUpdate.Changed) { problems += tx("fileup_changed", item.playlistId) } catch (e: FileUpdate.Refused) { problems += refusal(e, p.fileName, item.playlistId) } catch (e: java.io.IOException) {
            problems += "${item.playlistId}: ${tx("web_could_not_write_the_file")}"
        }
    }
    val said = done.joinToString("\n") { tx("fileup_done", it.playlistId, it.added.size, it.removed.size) }
    if (problems.isNotEmpty()) return redirect(r.ex, "$back&err=${q(problems.joinToString(" "))}${if (said.isEmpty()) "" else "&ok=${q(said)}"}")
    FileUpdates.drop(token)
    redirect(r.ex, "/connectors/csv?ok=${q(said.ifEmpty { tx("fileup_nothing", ticked[0].value.playlistId) })}${done.singleOrNull()?.let { "&updated=${q(it.playlistId)}" } ?: ""}")
}

/** The question of [item]'s card, left without an answer. */
private fun Web.unanswered(item: FileUpdates.Item, fileName: String): String? =
    runCatching { LocalFilesProvider.planUpdate(env, item.playlistId, fileName, item.read) }.getOrNull()?.let { p ->
        when (p.doubt) {
            FileUpdate.Doubt.ANOTHER -> tx("fileup_another", p.playlistId)
            FileUpdate.Doubt.FEWER -> tx("fileup_fewer", p.removed.size, p.before)
            null -> null
        }
    }

// ------------------------------------------------------------------ the API

/** PUT /files/{file}?update=<playlist>: the file in [tmp] in the place of that playlist's songs; preview=true only says what it would do. */
internal fun Web.apiFileUpdate(ask: String, fileName: String, tmp: File, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val id = updatable(ask) ?: return error(404, "No File playlist called \"$ask\" to update: see GET /api/v1/files.")
    val name = plainName(fileName)
    val read = try { FileUpdate.read(env, id, name, env.text("liked_songs")) { tmp.inputStream() } } catch (e: FileUpdate.Refused) { return error(400, e.message.orEmpty()) }
    val preview = query["preview"] == "true"
    // A sync or a radio that wrote it in between: worked out again on what is there now.
    var tries = 0
    while (true) {
        val plan = try { LocalFilesProvider.planUpdate(env, id, name, read) } catch (e: FileUpdate.Refused) { return error(404, e.message.orEmpty()) }
        if (!preview && plan.doubt != null && query["anyway"] != "true") return error(409, when (plan.doubt!!) {
            FileUpdate.Doubt.ANOTHER -> "None of the ${plan.before} songs of \"$id\" is in this file: it may be another playlist. Nothing was changed; anyway=true replaces them all."
            FileUpdate.Doubt.FEWER -> "${plan.removed.size} of the ${plan.before} songs of \"$id\" would go: is the file whole? Nothing was changed; anyway=true takes them out."
        })
        if (!preview) try { LocalFilesProvider.update(env, plan) } catch (e: FileUpdate.Changed) { if (++tries < 5) continue else return error(409, e.message.orEmpty()) } catch (e: FileUpdate.Refused) { return error(404, e.message.orEmpty()) }
        if (!preview) env.log("files", "updated $id from $name through the API: +${plan.added.size} -${plan.removed.size} =${plan.same}")
        return json(200, buildJsonObject {
            put("name", "$id.csv"); put("tracks", plan.tracks.size)
            put("added", plan.added.size); put("removed", plan.removed.size); put("same", plan.same)
            put("updated", !preview && !plan.nothingNew)
            put("asks", plan.doubt?.let { JsonPrimitive(if (it == FileUpdate.Doubt.ANOTHER) "another" else "fewer") } ?: JsonNull)
            put("addedSongs", JsonArray(plan.added.map { JsonPrimitive(it.toString()) }))
            put("removedSongs", JsonArray(plan.removed.map { JsonPrimitive(it.toString()) }))
            leftOutJson(plan.leftOut)?.let { put("leftOut", it) }
        })
    }
}

/** POST /files/{file}/undo: the songs a File playlist had before its last update from a file. */
internal fun Web.apiFileUndo(ask: String, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val id = updatable(ask) ?: return error(404, "No such file.")
    val back = LocalFilesProvider.undoUpdate(env, id) ?: return error(409, "\"$id\" has no update from a file to undo.")
    env.log("files", "update of $id undone through the API: ${back.trackCount} tracks")
    json(200, buildJsonObject { put("name", "$id.csv"); put("tracks", back.trackCount) })
}
