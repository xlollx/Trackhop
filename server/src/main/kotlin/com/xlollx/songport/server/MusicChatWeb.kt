package com.xlollx.songport.server

import com.xlollx.songport.chat.ChatDiary
import com.xlollx.songport.chat.ChatSong
import com.xlollx.songport.chat.MusicChat
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Tools › Telegram chat: music in the user's own chat ([MusicChats]), read by [ChatListener]. The page, the
 * API (/chats) and, through it, the command line (trackhop chats) and the assistants.
 */
internal object ChatServer {
    /** A token typed on the page while its chat is looked for: kept here, for a few minutes, and never sent back to the browser. */
    private class Draft(val token: String, val at: Long = System.currentTimeMillis())
    private val drafts = ConcurrentHashMap<String, Draft>()
    private const val DRAFT_MS = 30 * 60_000L

    fun keep(env: ServerEnv, token: String): String {
        drafts.values.removeIf { System.currentTimeMillis() - it.at > DRAFT_MS }
        return UUID.randomUUID().toString().also { drafts["${env.owner}|$it"] = Draft(token) }
    }
    fun token(env: ServerEnv, draft: String?): String? = drafts["${env.owner}|$draft"]?.takeIf { System.currentTimeMillis() - it.at <= DRAFT_MS }?.token
    fun drop(env: ServerEnv, draft: String?) { drafts.remove("${env.owner}|$draft") }

    /** The Telegram bots the user has already, by one of their channels. */
    fun bots(env: ServerEnv): List<Notify.Channel> =
        Notify.channels(env).filter { it.kind == Notify.Kind.TELEGRAM && it.value("token").isNotBlank() }.distinctBy { it.value("token").trim() }

    fun find(env: ServerEnv, id: String): MusicChat? =
        MusicChats.all(env).let { l -> l.firstOrNull { it.channel == id } ?: l.filter { MusicChats.name(env, it).equals(id, ignoreCase = true) }.singleOrNull() }

    fun json(env: ServerEnv, c: MusicChat): JsonObject = buildJsonObject {
        val state = MusicChats.state(env, c)
        put("id", c.channel); put("name", MusicChats.name(env, c)); put("bot", state.username)
        put("listen", c.listen); put("commands", c.commands)
        put("songs", MusicChats.songs(env, c.channel).size)
        put("syncs", buildJsonArray { MusicChats.syncs(env, c.channel).forEach { j -> add(buildJsonObject { put("id", j.id); put("name", j.name) }) } })
        put("diary", buildJsonArray {
            c.diary.forEach { d -> add(buildJsonObject { put("service", d.provider); put("playlist", d.playlistId.orEmpty()); put("name", d.playlistName); ChatDiary.error(env, c, d)?.let { put("error", it) } }) }
        })
        put("lastRead", if (state.readAt > 0) JsonPrimitive(state.readAt) else JsonNull)
        put("problem", state.problem?.let { p -> buildJsonObject { put("code", p.name.lowercase()); put("says", MusicChats.words(env, p)) } } ?: JsonNull)
    }

    fun json(s: ChatSong): JsonObject = buildJsonObject {
        put("id", s.key); put("title", s.track.title); put("artist", s.track.artistLine); put("link", s.link?.let { JsonPrimitive(it) } ?: JsonNull); put("at", s.track.addedAt)
        put("results", buildJsonObject { s.ends.forEach { (sync, end) -> put(sync, end.name.lowercase()) } })
    }

    /** The services whose playlists the diary can read. */
    fun services(web: Web): List<MusicProvider> =
        (Providers.connectors().filter(web::usable).filter { !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM } + LocalFilesProvider).distinctBy { it.id }

    fun fits(service: String, p: Playlist): Boolean = RuleList("x", "x", listOf(RuleInput(service, p.id))).problem() == null

    /** A playlist of [service] by its id or name, for the diary. */
    fun playlist(web: Web, service: String, playlist: String): PlaylistRef {
        val all = RulesServer.lists(web, service)
        val p = all.firstOrNull { it.id == playlist } ?: all.filter { it.name.equals(playlist, ignoreCase = true) }.singleOrNull()
            ?: throw IllegalArgumentException(tx("web_has_no_playlist", Providers.byId(service)?.label(web.env) ?: service, playlist))
        return PlaylistRef(service, p.id, p.name)
    }

    fun when_(at: Long): String = NotifyPages.time(at)
}

/** GET/POST /chats, POST /chats/find, GET/PATCH/DELETE /chats/{chat}, GET /chats/{chat}/songs, DELETE /chats/{chat}/songs/{song}. False for any other call. */
internal fun Web.apiChats(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "chats" || rest.size > 4) return false
    val shape = "Send JSON: see GET /api/v1."
    fun token(b: JsonObject): String = b.text("token")?.trim()?.takeIf { it.isNotEmpty() }
        ?: b.text("channel")?.let { c -> ChatServer.bots(env).firstOrNull { it.id == c || it.name.equals(c, ignoreCase = true) } ?: Notify.channel(env, c) }?.value("token")?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw IllegalArgumentException("Give the bot's \"token\", or the \"channel\" (a Telegram notification channel) that has it.")
    fun <T> tried(block: () -> T): T? = try { block() } catch (e: IllegalArgumentException) { error(400, e.message ?: "Wrong request."); null } catch (e: Exception) { error(502, e.message ?: tx("web_error")); null }
    if (rest.size == 1) {
        when (method) {
            "GET" -> json(200, JsonArray(MusicChats.all(env).map { ChatServer.json(env, it) }))
            "POST" -> {
                val b = body() ?: return true.also { error(400, shape) }
                val made = tried {
                    val t = token(b)
                    val id = b.text("chat")?.trim()?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("\"chat\" is its id: POST /api/v1/chats/find lists them.")
                    val seen = runBlocking { MusicChats.find(env, t) }.getOrNull().orEmpty().firstOrNull { it.id == id }
                    runBlocking { MusicChats.use(env, t, Notify.TelegramChat(id, b.text("name") ?: seen?.name ?: "Telegram", seen?.type.orEmpty(), b.text("topic").orEmpty())) }.first
                } ?: return true
                runner.chats.tick()
                json(201, ChatServer.json(env, made))
            }
            else -> error(405, "GET or POST.")
        }
        return true
    }
    if (rest == listOf("chats", "find")) {
        if (method != "POST") return true.also { error(405, "POST.") }
        val b = body() ?: return true.also { error(400, shape) }
        val found = tried { runBlocking { MusicChats.find(env, token(b)) }.getOrThrow() } ?: return true
        json(200, JsonArray(found.map { buildJsonObject { put("id", it.id); put("name", it.name); put("type", it.type); put("topic", it.topic) } }))
        return true
    }
    val c = ChatServer.find(env, rest[1]) ?: return true.also { error(404, "No chat with that id: see GET /api/v1/chats.") }
    when {
        rest.size == 4 && rest[2] == "songs" && method == "DELETE" -> if (MusicChats.drop(env, c.channel, rest[3])) json(200, buildJsonObject { put("deleted", rest[3]) }) else error(404, "No song with that id in this chat.")
        rest.size == 3 && rest[2] == "songs" && method == "GET" -> json(200, JsonArray(MusicChats.songs(env, c.channel).map { ChatServer.json(it) }))
        rest.size > 2 -> error(404, "Unknown call.")
        method == "GET" -> json(200, ChatServer.json(env, c))
        method == "PATCH" || method == "PUT" -> {
            val b = body() ?: return true.also { error(400, shape) }
            val saved = tried {
                val diary = if ("diary" !in b) c.diary else (b["diary"] as? JsonArray ?: throw IllegalArgumentException("\"diary\" is a list of {\"service\", \"playlist\"}.")).map { e ->
                    val o = e as? JsonObject
                    val (s, p) = (o?.text("service") ?: "") to (o?.text("playlist") ?: "")
                    if (s.isEmpty() || p.isEmpty()) throw IllegalArgumentException("\"diary\" is a list of {\"service\", \"playlist\"}.")
                    c.diary.firstOrNull { it.provider == s && it.playlistId == p } ?: ChatServer.playlist(this, s, p)
                }
                try { MusicChats.save(env, c.copy(listen = b.flag("listen") ?: c.listen, commands = b.flag("commands") ?: c.commands, diary = diary)) }
                catch (e: ProviderException) { throw IllegalArgumentException(e.message) }
            } ?: return true
            runner.chats.tick()
            json(200, ChatServer.json(env, saved))
        }
        method == "DELETE" -> runCatching { MusicChats.remove(env, c.channel) }.fold({ json(200, buildJsonObject { put("deleted", c.channel) }) }, { error(409, it.message ?: tx("web_error")) })
        else -> error(405, "GET, PATCH or DELETE.")
    }
    return true
}

// ------------------------------------------------------------------ the page

internal fun Web.chatPage(r: Web.Req, rest: List<String>) {
    if (!env.may(Permissions.API)) return send(r.ex, 403, page(env.text("chat_label"), NOT_ALLOWED))
    val home = "/tools/telegram"
    val id = rest.firstOrNull() ?: return chatHome(r, home)
    val c = ChatServer.find(env, id) ?: return send(r.ex, 404, errorPage(404))
    val here = "$home/${q(c.channel)}"
    if (r.method == "POST") {
        val step = r.form["do"].orEmpty()
        val done = runCatching {
            when {
                step == "save" -> MusicChats.save(env, c.copy(listen = r.form["listen"] == "on", commands = r.form["commands"] == "on"))
                step == "stop" -> { MusicChats.remove(env, c.channel); return redirect(r.ex, home) }
                step.startsWith("song:") -> MusicChats.drop(env, c.channel, step.removePrefix("song:"))
                step.startsWith("diary:") -> MusicChats.save(env, c.copy(diary = c.diary.filterIndexed { i, _ -> i != step.removePrefix("diary:").toIntOrNull() }))
                step == "add" -> MusicChats.save(env, c.copy(diary = c.diary + ChatServer.playlist(this, r.form["service"].orEmpty(), r.form["playlist"].orEmpty())))
                step == "look" -> MusicChats.channel(env, c)?.let { ch -> runBlocking { MusicChats.look(env, ch) } }
            }
            runner.chats.tick()
        }
        return redirect(r.ex, here + done.fold({ "" }, { "?err=${q(it.message ?: tx("web_error"))}" }))
    }
    if (ToolPick.answered(this, r, chatPick(c, here))) return
    send(r.ex, 200, page(MusicChats.name(env, c), chatBody(r, c, home, here), back = home))
}

/** When a chat was read last, in words; empty when it is not read. */
private fun Web.chatRead(c: MusicChat): String = if (!c.listen) "" else
    MusicChats.state(env, c).let { s -> if (s.readAt > 0) env.text("chat_read_at", ChatServer.when_(s.readAt)) else env.text("chat_read_never") }

/** A playlist for the diary, chosen as in every tool and added at once. */
private fun Web.chatPick(c: MusicChat, here: String): ToolPick =
    ToolPick(here, ChatServer.services(this), label = env.text("tools_make_add_playlist"), fits = { s, p -> ChatServer.fits(s, p) && c.diary.none { it.provider == s && it.playlistId == p.id } }, post = mapOf("do" to "add"))

private fun Web.chatBody(r: Web.Req, c: MusicChat, home: String, here: String): String {
    fun t(k: String, vararg a: Any) = h(env.text(k, *a))
    val body = StringBuilder(notice(r))
    val state = MusicChats.state(env, c)
    state.problem?.let { body.append("""<div class="card err wt-t1"><p>${h(MusicChats.words(env, it))}</p><div class="wt-do">${Html.postButton(here, env.text("net_try_again"), "secondary", mapOf("do" to "look"))}</div></div>""") }

    // From the chat: where its songs go, and the songs.
    val songs = MusicChats.songs(env, c.channel)
    val syncs = MusicChats.syncs(env, c.channel)
    body.append(ToolLook.head(env.text("chat_from")))
    val add = """<div class="wt-r"><a class="wt-c" href="/syncs/new?src=${ChatProvider.SERVICE}&amp;srcPlaylist=${q(c.channel)}">${PhoneLook.icon("add")}<span><b>${t("chat_add_sync")}</b></span></a></div>"""
    body.append(ToolLook.rows(
        (if (syncs.isEmpty()) listOf("""<div class="wt-s">${t("chat_no_sync")}</div>""") else syncs.map { j ->
            """<div class="wt-r"><a class="wt-c" href="/syncs/${q(j.id)}">${logo(j.target.provider, 32)}<span><b>${h(j.name)}</b><small>${h(j.target.playlistName)} · ${h(label(j.target.provider))}</small></span></a></div>"""
        }) + add,
    ))
    if (songs.isNotEmpty()) {
        body.append("""<div class="card wt-l wt-gap"><details><summary class="wt-s wt-e"><span><b>${t("time_machine_songs", songs.size)}</b></span></summary><form method="post" action="$here">""")
        songs.asReversed().take(200).forEach { s ->
            val name = h(listOf(s.track.artistLine, s.track.title).filter { it.isNotBlank() }.joinToString(" – "))
            body.append("""<div class="wt-s wt-e"><span>${if (s.link != null) """<a href="${h(s.link!!)}" target="_blank" rel="noopener noreferrer">$name</a>""" else name}</span><button class="link wt-x" name="do" value="song:${h(s.key)}" aria-label="${h(env.text("delete") + ": " + s.track.title)}">✕</button></div>""")
        }
        body.append("""</form>${if (songs.size > 200) """<p class="wt-s muted">+${songs.size - 200}</p>""" else ""}</details></div>""")
    }

    // To the chat: the diary.
    body.append(ToolLook.head(env.text("chat_diary"))).append("""<p class="muted wt-lab">${t("chat_diary_desc")}</p>""")
    if (c.diary.isNotEmpty()) body.append("""<form method="post" action="$here">""" + ToolLook.rows(c.diary.withIndex().map { (i, d) ->
        """<div class="wt-s wt-e">${logo(d.provider, 32)}<span><b>${h(d.playlistName)}</b><small>${h(label(d.provider))}</small>${ChatDiary.error(env, c, d)?.let { """<small class="err">${h(it)}</small>""" }.orEmpty()}</span><button class="link wt-x" name="do" value="diary:$i" aria-label="${h(env.text("delete") + ": " + d.playlistName)}">✕</button></div>"""
    }) + "</form>")
    body.append("""<form method="get" action="$here" class="wt-gap">${toolField(chatPick(c, here), null, null)}</form>""")

    body.append(ToolLook.head(env.text("editor_step_options"))).append("""<form method="post" action="$here" class="card wt-form"><label class="check"><input type="checkbox" name="listen"${if (c.listen) " checked" else ""}> ${t("chat_listen")}</label>
<label class="check"><input type="checkbox" name="commands"${if (c.commands) " checked" else ""}> <span>${t("chat_commands")}<br><small class="muted">${t("chat_commands_desc")}</small></span></label>
<p class="wt-do"><button name="do" value="save">${t("save")}</button></p></form>""")
    body.append(ToolLook.about(
        listOfNotNull(h(chatRead(c)).takeIf { it.isNotEmpty() && state.problem == null }, state.username.takeIf { it.isNotEmpty() }?.let { """<a href="https://t.me/${h(it)}" target="_blank" rel="noopener">@${h(it)}</a>""" }).joinToString(" · "),
        t("chat_history_note", env.text("songs_text_title")),
    ))
    body.append("""<div class="wt-gap">${Html.postButton(here, env.text("chat_stop"), "danger", mapOf("do" to "stop"), confirm = env.text("chat_stop_ask"))}</div>""")
    return ToolLook.look(body.toString())
}

/** The chats there are, and a new one set up in two steps: the bot, then its chat. */
private fun Web.chatHome(r: Web.Req, home: String) {
    fun t(k: String, vararg a: Any) = h(env.text(k, *a))
    val body = StringBuilder(notice(r))
    var draft = ""
    var found: List<Notify.TelegramChat>? = null
    var note = ""
    if (r.method == "POST") {
        // The token typed, the one kept from the step before, or that of a bot the user has already.
        val typed = r.form["token"]?.trim().orEmpty().ifEmpty { ChatServer.token(env, r.form["draft"]) ?: ChatServer.bots(env).firstOrNull { it.id == r.form["bot"] }?.value("token")?.trim().orEmpty() }
        if (typed.isEmpty()) return redirect(r.ex, "$home?err=${q(env.text("notify_channel_needed", env.text("notify_field_telegram_token")))}")
        if (r.form["do"] == "use") {
            val (id, topic) = r.form["chat"].orEmpty().split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            return runCatching {
                val chat = runBlocking { MusicChats.find(env, typed) }.getOrThrow().firstOrNull { it.id == id && it.topic == topic } ?: throw IllegalArgumentException(env.text("notify_tg_find_none"))
                runBlocking { MusicChats.use(env, typed, chat) }.first
            }.fold({ c -> ChatServer.drop(env, r.form["draft"]); runner.chats.tick(); redirect(r.ex, "$home/${q(c.channel)}") }, { redirect(r.ex, "$home?err=${q(it.message ?: tx("web_error"))}") })
        }
        draft = ChatServer.keep(env, typed)
        ChatServer.drop(env, r.form["draft"])
        runBlocking { MusicChats.find(env, typed) }.fold({ found = it; if (it.isEmpty()) note = """<p class="warn">${t("notify_tg_find_none")}</p>""" }, { note = """<p class="err">${t("notify_tg_find_failed", it.message.orEmpty())}</p>""" })
    }
    val chats = MusicChats.all(env)
    chats.forEach { c ->
        val problem = MusicChats.state(env, c).problem
        val said = listOf(env.text("time_machine_songs", MusicChats.songs(env, c.channel).size), problem?.let { MusicChats.words(env, it) } ?: chatRead(c)).filter { it.isNotEmpty() }
        body.append(ToolLook.chosen("$home/${q(c.channel)}", MusicChats.name(env, c), said.joinToString(" · "), "chat", wrong = problem != null))
    }
    val bots = ChatServer.bots(env)
    val form = StringBuilder("""<form method="post" action="$home" class="card wt-form"><h2 class="wt-t">1. ${t("chat_step_bot")}</h2>""")
    if (draft.isNotEmpty()) form.append("""<input type="hidden" name="draft" value="${h(draft)}"><p class="muted">${t("notify_field_telegram_token")}: ✓</p>""")
    else {
        form.append("""<p>${t("chat_step_bot_text")}</p>""")
        bots.forEachIndexed { i, b -> form.append("""<label class="check"><input type="radio" name="bot" value="${h(b.id)}"${if (i == 0) " checked" else ""}> ${t("chat_use_bot", b.name)}</label>""") }
        form.append("""<label for="token">${t("notify_field_telegram_token")}</label><input type="password" id="token" name="token" autocomplete="off" spellcheck="false"${if (bots.isEmpty()) " required" else ""}>""")
    }
    form.append("""<div class="wt-then"></div><h2 class="wt-t wt-gap">2. ${t("chat_step_chat")}</h2><p>${t("chat_step_chat_text")}</p>$note""")
    found?.takeIf { it.isNotEmpty() }?.let { l ->
        l.forEachIndexed { i, f -> form.append("""<label class="check"><input type="radio" name="chat" value="${h(f.id + "|" + f.topic)}"${if (i == 0) " checked" else ""}> ${h(f.name)}</label>""") }
        form.append("""<p class="wt-do"><button name="do" value="use">${t("chat_new")}</button> <button class="secondary" name="do" value="find">${t("chat_find")}</button></p>""")
    } ?: form.append("""<p class="wt-do"><button name="do" value="find">${t("chat_find")}</button></p>""")
    form.append("</form>")
    // The first chat is what the page is for; with one there already, another is a row that opens.
    if (chats.isEmpty()) body.append(ToolLook.head(env.text("chat_new"))).append(form)
    else body.append(ToolLook.fold("new", "add", env.text("chat_new"), "", form.toString(), open = r.method == "POST"))
    body.append(ToolLook.about(t("chat_about")))
    send(r.ex, 200, page(env.text("chat_label"), ToolLook.look(body.toString())))
}
