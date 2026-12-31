package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ChatExport
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.SongsInText
import com.xlollx.songport.sync.TrackLinks
import com.xlollx.songport.sync.UniversalLink
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Tools › Songs from a text (the app's SongsInTextPage, [SongsInText]): a discussion, a chat or an
 * article pasted, its songs listed to go through, the ones kept saved as a File playlist.
 */
private const val SONGS_PAGE = "/tools/songs"

/** The user's own AI, when one is set up. */
private fun Web.textAi(): AiClient.Config? = AiClient.config(env)?.takeIf { it.complete }

private fun Web.saveSongs(name: String, tracks: List<Track>): String {
    val n = name.trim().take(120).ifEmpty { env.text("share_file_name") + " " + java.time.LocalDateTime.now().withNano(0).withSecond(0).toString().replace('T', ' ').replace(':', '.') }
    val id = LocalFilesProvider.importTracks(env, n, tracks)
    env.log("files", "songs from a text, $id: ${tracks.size} tracks")
    return id
}

/** A song of the list as the form carries it to the second step, and back. */
private fun songField(t: Track): String = buildJsonObject {
    put("title", t.title); put("artists", JsonArray(t.artists.map { JsonPrimitive(it) }))
    if (t.artistCredit != null) put("credit", t.artistCredit)
    if (t.album.isNotBlank()) put("album", t.album)
    if (t.durationMs > 0) put("ms", t.durationMs)
    t.isrc?.let { put("isrc", it) }
}.toString()

private fun songOf(field: String): Track? = runCatching {
    val o = kotlinx.serialization.json.Json.parseToJsonElement(field) as JsonObject
    val title = o.text("title")?.takeIf { it.isNotBlank() } ?: return null
    val artists = (o["artists"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { a -> a.isNotBlank() } }
    CsvCodec.withStableId(Track(id = "", title = title, artists = artists, album = o.text("album").orEmpty(), durationMs = o.text("ms")?.toLongOrNull() ?: 0, isrc = o.text("isrc")).copy(artistCredit = o.text("credit")))
}.getOrNull()

internal fun Web.songsInTextPage(r: Web.Req) {
    val title = env.text("songs_text_title")
    val ai = textAi()
    if (r.method == "POST" && r.form["step"] == "save") {
        val songs = r.rawForm.filter { it.first == "song" }.mapNotNull { songOf(it.second) }
        if (songs.isEmpty()) return redirect(r.ex, "$SONGS_PAGE?err=${q(env.text("songs_text_none"))}")
        val id = runCatching { saveSongs(r.form["name"].orEmpty(), songs) }.getOrElse { return redirect(r.ex, "$SONGS_PAGE?err=${q(it.message ?: tx("web_error"))}") }
        return redirect(r.ex, "/connectors/csv?ok=${q(tp("web_saved_songs", songs.size, id, songs.size))}")
    }
    if (r.method == "POST") {
        val text = r.form["text"].orEmpty()
        if (SongsInText.onlyPage(text)) return redirect(r.ex, "$SONGS_PAGE?err=${q(env.text("songs_text_page_only"))}")
        if (text.isBlank()) return redirect(r.ex, SONGS_PAGE)
        // The link of a playlist that is sent again when it changes: a copy of it, or its update.
        if (linkPage(r, text, SONGS_PAGE)) return
        val with = ai.takeIf { r.form["ai"] == "on" }
        val task = Tasks.start(title, SONGS_PAGE, { env.log("files", it) }, env.owner, env.marks) { t ->
            val o = SongsInText.find(env, text, with) { n, all -> t.progress = env.text("songs_text_links", n, all) }
            songsReview(o)
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(notice(r))
    body.append("""<form method="post" action="$SONGS_PAGE" class="card wt-form"><label for="st">${h(env.text("songs_text_label"))}</label><textarea id="st" name="text" rows="12" required></textarea>""")
    if (ai != null) body.append("""<label class="check"><input type="checkbox" name="ai"> ${h(env.text("songs_text_ai"))} <span class="muted">${h(env.text("songs_text_ai_note", ai.label))} ${h(env.text("songs_text_ai_size", AiClient.textPart(ai), AiClient.TEXT_PARTS))}</span></label>""")
    body.append("""<p class="wt-do"><button>${h(env.text("songs_text_find"))}</button></p><p class="muted">${h(env.text("songs_text_intro"))}</p></form>
<form method="post" action="/tools/chat" enctype="multipart/form-data" class="card wt-form"><h2 class="wt-t">${h(env.text("songs_chat_open"))}</h2><p class="muted">${h(env.text("songs_chat_how"))}</p>
<label for="sc">result.json, .txt, .zip</label><input id="sc" type="file" name="chat" accept=".json,.txt,.zip" required>
<p class="wt-do"><button>${h(env.text("songs_chat_open"))}</button></p><p class="muted">${h(env.text("songs_chat_private"))}</p></form>""")
    send(r.ex, 200, page(title, ToolLook.look(body.toString())))
}

/** The songs found, to go through: ticked where the text is clear, not where a line may be no song. */
private fun Web.songsReview(o: SongsInText.Outcome): String {
    val sb = StringBuilder()
    o.aiError?.let { sb.append("""<div class="card err">${h(env.text("songs_text_ai_failed", it))}</div>""") }
    for ((name, n) in listOf("songs_text_cut" to o.read, "songs_text_ai_part" to o.aiRead)) if (n != null) sb.append("""<p class="warn">${h(env.text(name, n))}</p>""")
    o.chat?.let { c ->
        sb.append("""<p>${h(env.text("songs_chat_found", c.messages, c.audio, c.links, c.names))}</p>""")
        if (c.chats > 1) sb.append("""<p class="warn">${h(env.text("songs_chat_chats", c.chats))}</p>""")
        if (!c.whole) sb.append("""<p class="warn">${h(env.text("songs_chat_cut", ChatExport.MAX_SONGS))}</p>""")
    }
    if (o.tooManyLinks) sb.append("""<p class="warn">${h(env.text("songs_text_many_links", UniversalLink.MAX_LINKS))}</p>""")
    if (o.unread > 0) sb.append("""<p class="muted">${h(env.text("songs_text_unread", o.unread))}</p>""")
    if (o.songs.isEmpty()) return sb.append("""<div class="card"><p>${h(env.text(if (o.chat != null) "songs_chat_none" else "songs_text_none"))}</p><p><a href="$SONGS_PAGE">${h(env.text("nav_back"))}</a></p></div>""").toString()
    sb.append("""<form method="post" action="$SONGS_PAGE" class="card wt-form"><input type="hidden" name="step" value="save"><p class="muted">${h(env.text("songs_text_review"))}</p>""")
    for (s in o.songs) {
        val t = s.track
        val times = if (s.times > 1) """ <span class="badge">×${s.times}</span>""" else ""
        val album = if (t.album.isNotBlank()) """ <span class="muted">${h(t.album)}</span>""" else ""
        val name = if (t.artists.isEmpty()) h(t.title) else "${h(t.artistLine)} – ${h(t.title)}"
        sb.append("""<label class="check"><input type="checkbox" name="song" value="${h(songField(t))}"${if (s.sure) " checked" else ""}> $name$album$times</label>""")
    }
    sb.append("""<label for="sn">${h(env.text("paste_list_name"))}</label><input type="text" id="sn" name="name" maxlength="120">
<p class="muted">${h(env.text("songs_text_after"))}</p><p class="wt-do"><button>${h(env.text("save"))}</button> <a class="button secondary" href="$SONGS_PAGE">${h(env.text("nav_back"))}</a></p></form>""")
    return ToolLook.look(sb.toString())
}

/**
 * POST /tools/songs: the songs a text names (nothing is saved). POST /files/songs: the same, and
 * the clear ones (every one with "all") saved as a File playlist.
 */
internal fun Web.apiSongsInText(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    val save = rest == listOf("files", "songs")
    if (method != "POST" || (!save && rest != listOf("tools", "songs"))) return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"text\", \"ai\"?${if (save) ", \"name\"?, \"all\"?" else ""}}.") }
    val text = b.text("text")?.takeIf { it.isNotBlank() } ?: return true.also { error(400, "\"text\" is needed: the text to look for songs in.") }
    if (SongsInText.onlyPage(text)) return true.also { error(400, "That is the address of a page, which Trackhop does not open (sites such as Reddit do not let apps read them without an agreement): send its text.") }
    val ai = if (b.flag("ai") == true) textAi() ?: return true.also { error(400, "Set up your AI first (Tools, Playlist generator).") } else null
    val o = runCatching { runBlocking { SongsInText.find(env, text, ai) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
    val kept = if (save) o.songs.filter { it.sure || b.flag("all") == true } else emptyList()
    if (save && kept.isEmpty()) return true.also { error(400, "No songs found: names are read as Artist - Title, one or more on a line.") }
    val file = if (save) runCatching { saveSongs(b.text("name").orEmpty(), kept.map { it.track }) }.getOrElse { return true.also { _ -> error(500, it.message ?: tx("web_error")) } } else null
    json(if (save) 201 else 200, buildJsonObject {
        putSongs(o)
        o.aiError?.let { put("aiError", it) }
        // Only when the text was too long to be read whole.
        o.read?.let { put("readChars", it) }
        o.aiRead?.let { put("aiReadChars", it) }
        if (file != null) { put("name", "$file.csv"); put("tracks", kept.size) }
    })
    return true
}

private fun JsonObjectBuilder.putSongs(o: SongsInText.Outcome) {
    put("songs", JsonArray(o.songs.map { s ->
        buildJsonObject {
            put("artist", s.track.artistLine); put("title", s.track.title)
            if (s.track.album.isNotBlank()) put("album", s.track.album)
            if (s.track.durationMs > 0) put("durationMs", s.track.durationMs)
            put("sure", s.sure); put("times", s.times)
            s.link?.takeIf { TrackLinks.parse(it) != null }?.let { put("link", it) }
        }
    }))
    put("unreadLinks", o.unread)
    // Only when the text had more of Trackhop's own links than are read of one.
    if (o.tooManyLinks) put("readOwnLinks", UniversalLink.MAX_LINKS)
}

/**
 * POST /tools/chat from the page: a chat the user exported ([ChatExport]), read as it arrives and kept nowhere,
 * on disk or in memory; then its links, and the same list to go through as for a text.
 */
internal fun Web.chatUpload(ex: HttpExchange, type: String) {
    val read = try {
        MultipartToDisk.firstFile(type, ex.requestBody)?.let { ChatExport.read(it) } ?: throw ChatExport.NotAChat()
    } catch (e: Exception) {
        // A browser still sending would not show the answer.
        runCatching { ex.requestBody.transferTo(java.io.OutputStream.nullOutputStream()) }
        return redirect(ex, "$SONGS_PAGE?err=${q(when (e) { is ChatExport.NotAChat -> env.text("songs_chat_not"); is MultipartToDisk.Incomplete -> tx("web_the_upload_stopped_before_the_end_3"); else -> e.message ?: tx("web_error") })}")
    }
    val task = Tasks.start(env.text("songs_text_title"), SONGS_PAGE, { env.log("files", it) }, env.owner, env.marks) { t ->
        songsReview(ChatExport.find(env, read) { n, all -> t.progress = env.text("songs_text_links", n, all) })
    }
    redirect(ex, "/tools/task/${q(task.id)}")
}

/** POST /tools/chat: the songs of an exported chat, the request's body (nothing is saved). POST /files/chat?name=…&all=true: the same, saved as a File playlist. */
internal fun Web.apiChat(ex: HttpExchange, method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    val save = rest == listOf("files", "chat")
    if (method != "POST" || (!save && rest != listOf("tools", "chat"))) return false
    val query = parsePairs(ex.requestURI.rawQuery ?: "").toMap()
    val read = try { ChatExport.read(ex.requestBody) } catch (e: Exception) {
        runCatching { ex.requestBody.transferTo(java.io.OutputStream.nullOutputStream()) }
        return true.also { error(400, if (e is ChatExport.NotAChat) "Send a chat's export as the body: Telegram Desktop's result.json (format JSON, not HTML), or WhatsApp's .txt or .zip." else e.message ?: tx("web_error")) }
    }
    val o = runCatching { runBlocking { ChatExport.find(env, read) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
    val kept = if (save) o.songs.filter { it.sure || query["all"] == "true" } else emptyList()
    if (save && kept.isEmpty()) return true.also { error(400, "No songs found in this chat.") }
    val file = if (save) runCatching { saveSongs(query["name"].orEmpty(), kept.map { it.track }) }.getOrElse { return true.also { _ -> error(500, it.message ?: tx("web_error")) } } else null
    json(if (save) 201 else 200, buildJsonObject {
        putSongs(o)
        put("read", buildJsonObject { put("messages", read.messages); put("audio", read.audio); put("links", read.links); put("names", read.names); put("chats", read.chats) })
        if (!read.whole) put("more", true)
        if (file != null) { put("name", "$file.csv"); put("tracks", kept.size) }
    })
    return true
}
