package com.xlollx.songport.chat

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ChatSongs
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.DeezerCatalog
import com.xlollx.songport.sync.SongsInText
import com.xlollx.songport.sync.TrackLinks
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Music in the user's own Telegram chat, through the bot they made: a song written there (a link, "Artist
 * - Title", an audio file, forwarded or not) becomes a song of that chat's list, the source of ordinary
 * syncs ([ChatProvider]); the bot answers with a reaction when it is where it goes, and with one short
 * line only when it is not sure or found nothing. The other way, [ChatDiary].
 *
 * The chat is one the user chose (its notification channel, [Notify]). Any other chat that writes to the
 * bot gets no answer, and nothing of what it wrote is kept but the chat's name, for "Find my chat".
 * What is written in the chat is data: beside songs, only the commands of [COMMANDS] mean something, and
 * none of them deletes.
 *
 * Telegram keeps an unread message for a day at most and hands it to one reader only. So: asked for at
 * every background run on a phone and all the time on a server, and a second reader of the same bot
 * ([Problem.OTHER_READER]) is said, not fought.
 */
object MusicChats {
    val COMMANDS = setOf("/start", "/help", "/sync", "/last")

    // ------------------------------------------------------------------ the chats

    fun all(env: Env): List<MusicChat> = env.store.data.settings.musicChats
    fun get(env: Env, channel: String): MusicChat? = all(env).firstOrNull { it.channel == channel }
    fun channel(env: Env, chat: MusicChat): Notify.Channel? = Notify.channel(env, chat.channel)?.takeIf { it.kind == Notify.Kind.TELEGRAM }
    fun name(env: Env, chat: MusicChat): String = channel(env, chat)?.name ?: "Telegram"

    /** The chats whose bot can work now: the channel is there, on and has its token. */
    internal fun ready(env: Env): List<Pair<MusicChat, Notify.Channel>> =
        all(env).mapNotNull { c -> channel(env, c)?.takeIf { it.enabled && it.missing().isEmpty() }?.let { c to it } }

    /** Whether something is to be done in the background at all: a bot to ask, a playlist to look at, an answer to send. */
    fun active(env: Env): Boolean = ready(env).any { (c, _) -> c.listen || c.diary.isNotEmpty() }

    fun save(env: Env, chat: MusicChat): MusicChat {
        if (channel(env, chat) == null) throw ProviderException(env.text("chat_error_no_channel"))
        if (chat.diary.size > ChatDiary.MAX) throw ProviderException(env.text("chat_error_diary_many", ChatDiary.MAX))
        val clean = chat.copy(diary = chat.diary.filter { it.playlistId != null }.distinctBy { it.provider to it.playlistId })
        if (clean.diary.any { it.provider == ChatProvider.SERVICE }) throw ProviderException(env.text("chat_error_diary_chat"))
        env.store.updateSettings { s -> s.copy(musicChats = if (s.musicChats.any { it.channel == clean.channel }) s.musicChats.map { if (it.channel == clean.channel) clean else it } else s.musicChats + clean) }
        ChatDiary.tidy(env, clean)
        return clean
    }

    /** The syncs that take their songs from the chat [channel]. */
    fun syncs(env: Env, channel: String): List<SyncJob> = env.store.data.syncs.filter { it.source.provider == ChatProvider.SERVICE && it.source.playlistId == channel }

    /**
     * Stops using the chat for music and forgets its list; false when it was not used. One a sync reads
     * stays: the sync would only fail. Its notification channel goes too when it was only for this.
     */
    fun remove(env: Env, channel: String): Boolean {
        if (get(env, channel) == null) return false
        syncs(env, channel).takeIf { it.isNotEmpty() }?.let { l -> throw ProviderException(env.text("rules_error_used", l.joinToString(", ") { it.name })) }
        env.store.updateSettings { s -> s.copy(musicChats = s.musicChats.filter { it.channel != channel }) }
        ChatBooks.delete(env, channel)
        ChatDiary.forget(env, channel)
        Notify.channel(env, channel)?.takeIf { it.events.isEmpty() }?.let { Notify.remove(env, it.id) }
        return true
    }

    /** The songs of the chat [channel], the first written first. */
    fun songs(env: Env, channel: String): List<ChatSong> = ChatBooks.read(env, channel).songs

    /** Takes a song off the chat's list, by its key; the message stays in the chat, and the playlists already filled keep the song. */
    fun drop(env: Env, channel: String, key: String): Boolean = ChatBooks.change(env, channel) { b ->
        b.copy(songs = b.songs.filter { it.key != key }) to b.songs.any { it.key == key }
    }

    /** [found] added to the list of the chat [channel] by the dates of their messages (its exported history); how many were new. */
    fun keep(env: Env, channel: String, found: List<SongsInText.Found>): Int = ChatBooks.change(env, channel) { b ->
        val new = added(b, found.map { it to 0L })
        new.copy(songs = new.songs.sortedBy { it.track.addedAt }) to new.songs.size - b.songs.size
    }

    // ------------------------------------------------------------------ what is known of a bot

    /** What keeps a bot from working, to be said with what to do. */
    enum class Problem { OTHER_READER, WEBHOOK, TOKEN, OFFLINE, PRIVACY, CHAT, CHANNEL }

    /**
     * What Trackhop knows of the bot behind a token. [next]: the first message not read yet; [readAt]: when
     * it was last asked; [problem], since [problemAt]; [id] and [username] as Telegram gives them.
     */
    @Serializable
    data class Bot(
        val next: Long = 0, val readAt: Long = 0, val problem: Problem? = null, val problemAt: Long = 0,
        val id: Long = 0, val username: String = "", val readsAll: Boolean = false,
    )

    private const val BOTS = "chat_bots"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private fun hash(token: String): String = MessageDigest.getInstance("SHA-256").digest(token.trim().toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    internal fun bot(env: Env, token: String): Bot =
        env.keyValues(BOTS)[hash(token)]?.takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString(Bot.serializer(), it) }.getOrNull() } ?: Bot()

    private val botLock = Any()
    private fun note(env: Env, token: String, change: (Bot) -> Bot): Bot = synchronized(botLock) {
        val old = bot(env, token)
        change(old).also { if (it != old) env.keyValues(BOTS)[hash(token)] = json.encodeToString(Bot.serializer(), it) }
    }

    /** What the chat's page says: when it was last read, and what is wrong, if something is. */
    data class State(val readAt: Long, val problem: Problem?, val username: String)

    fun state(env: Env, chat: MusicChat): State {
        // Deleted or turned off in the settings, or come with a set-up file, which carries no token.
        val c = channel(env, chat)?.takeIf { it.enabled && it.missing().isEmpty() } ?: return State(0, Problem.CHANNEL, "")
        val b = bot(env, c.value("token"))
        return State(b.readAt, (if (chat.listen) b.problem else b.problem?.takeIf { it == Problem.TOKEN || it == Problem.OFFLINE }) ?: own(env, c.id), b.username)
    }

    private const val CHAT_PROBLEMS = "chat_problems"
    /** What is wrong with the chat itself, whichever way its bot is. */
    private fun own(env: Env, channel: String): Problem? = env.keyValues(CHAT_PROBLEMS)[channel]?.let { n -> Problem.entries.firstOrNull { it.name == n } }
    private fun chatProblem(env: Env, channel: String, p: Problem?) {
        val kv = env.keyValues(CHAT_PROBLEMS)
        if (kv[channel].orEmpty() != p?.name.orEmpty()) kv[channel] = p?.name.orEmpty()
    }

    private const val ALONE = "chat_alone"
    /** Nobody else is in the chat, as the last [look] found it. */
    private fun alone(env: Env, channel: String): Boolean = env.keyValues(ALONE)[channel] == "1"
    private fun alone(env: Env, channel: String, yes: Boolean) { val kv = env.keyValues(ALONE); (if (yes) "1" else "").let { if (kv[channel].orEmpty() != it) kv[channel] = it } }

    private fun problem(e: TelegramBot.Refused): Problem? = when {
        e.code == 0 || e.code >= 500 -> Problem.OFFLINE
        e.code == 401 || e.code == 404 -> Problem.TOKEN
        e.code == 409 -> if ("webhook" in e.says.lowercase()) Problem.WEBHOOK else Problem.OTHER_READER
        else -> null
    }

    /** The words for [p]: what is wrong and what to do about it. */
    fun words(env: Env, p: Problem): String = env.text(if (p == Problem.CHANNEL) "chat_error_no_channel" else "chat_problem_" + p.name.lowercase())

    // ------------------------------------------------------------------ setting it up

    /** What a look at the bot and its chat found. [members]: how many are in the chat, the bot among them (0: not known). */
    data class Look(val username: String, val problem: Problem?, val members: Int = 0, val group: Boolean = false)

    /**
     * Looks whether the chat of [c] can work: the token is good, the bot is in the chat, and in a group it
     * is given the ordinary messages (privacy mode off, or the bot an administrator).
     */
    suspend fun look(env: Env, c: Notify.Channel): Look {
        val token = c.value("token")
        val bot = TelegramBot(token)
        val me = try { bot.call("getMe") } catch (e: TelegramBot.Refused) {
            val p = problem(e) ?: Problem.TOKEN
            note(env, token) { it.copy(problem = p, problemAt = System.currentTimeMillis()) }
            return Look("", p)
        }
        val username = me.str("username").orEmpty()
        val now = note(env, token) { b ->
            b.copy(id = me.num("id") ?: 0, username = username, readsAll = me.flag("can_read_all_group_messages"), problem = b.problem?.takeIf { it != Problem.TOKEN && it != Problem.OFFLINE })
        }
        if (c.value("chat").isBlank()) return Look(username, null)
        fun of(id: JsonPrimitive, more: (kotlinx.serialization.json.JsonObjectBuilder) -> Unit = {}) = buildJsonObject { put("chat_id", id); more(this) }
        val id = JsonPrimitive(c.value("chat"))
        return try {
            val chat = bot.call("getChat", of(id))
            val type = chat.str("type").orEmpty()
            if (type == "private") return Look(username, null, 2).also { chatProblem(env, c.id, null) }
            val members = runCatching { (bot.call("getChatMemberCount", of(id)) as? JsonPrimitive)?.contentOrNull?.toInt() }.getOrNull() ?: 0
            val admin = runCatching { bot.call("getChatMember", of(id) { it.put("user_id", now.id) }).str("status") }.getOrNull().let { it == "administrator" || it == "creator" }
            alone(env, c.id, members == 2)
            val p = if (type != "channel" && !now.readsAll && !admin) Problem.PRIVACY else null
            chatProblem(env, c.id, p)
            Look(username, p, members, type != "channel")
        } catch (e: TelegramBot.Refused) {
            val p = problem(e) ?: Problem.CHAT
            if (p == Problem.CHAT) chatProblem(env, c.id, p)
            Look(username, p)
        }
    }

    /**
     * Uses [chat] of the bot of [token] for music from now on: its notification channel, the one there is
     * or one made for this alone (no event), and its [MusicChat]. The commands start on only where the user
     * is alone with the bot. With what [look] found, which is to be said.
     */
    suspend fun use(env: Env, token: String, chat: Notify.TelegramChat): Pair<MusicChat, Look> {
        val there = Notify.channels(env).firstOrNull {
            it.kind == Notify.Kind.TELEGRAM && it.value("token").trim() == token.trim() && it.value("chat").trim() == chat.id && it.value("topic").trim() == chat.topic
        }
        val c = there?.copy(enabled = true)
            ?: Notify.build(Notify.newId(), Notify.Kind.TELEGRAM, chat.name, true, emptySet(), mapOf("token" to token, "chat" to chat.id, "topic" to chat.topic), null).getOrThrow()
        if (c != there) Notify.put(env, c)
        val look = look(env, c)
        return (get(env, c.id) ?: save(env, MusicChat(c.id, commands = look.members == 2))) to look
    }

    /** A chat that wrote to the bot of [bot] (a hash) at [at]. */
    @Serializable
    private data class Seen(val bot: String, val id: String, val name: String, val type: String, val topic: String = "", val at: Long = 0)
    private const val SEEN = "chat_seen"
    private const val SEEN_MS = 48 * 3_600_000L
    private val seenList = ListSerializer(Seen.serializer())

    private fun seen(env: Env): List<Seen> = env.keyValues(SEEN)["list"]?.takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString(seenList, it) }.getOrNull() }.orEmpty()

    private fun saw(env: Env, token: String, chats: List<Notify.TelegramChat>, now: Long) = synchronized(botLock) {
        val old = seen(env)
        val fresh = chats.map { Seen(hash(token), it.id, it.name.take(120), it.type, it.topic, now) }
        val all = (fresh + old).distinctBy { Triple(it.bot, it.id, it.topic) }.filter { now - it.at < SEEN_MS }.take(30)
        if (all != old) env.keyValues(SEEN)["list"] = json.encodeToString(seenList, all)
    }

    /** What a technical report must not say: the ids of the chats, then their names and the bots'. */
    internal fun secrets(env: Env): Pair<List<String>, List<String>> = seen(env).let { l ->
        l.map { it.id } to (l.map { it.name } + Notify.channels(env).filter { it.kind == Notify.Kind.TELEGRAM }.map { bot(env, it.value("token")).username }).filter { it.isNotBlank() }
    }

    /**
     * "Find my chat": the chats that wrote to the bot, the newest first. Those Trackhop has read already are
     * gone from Telegram, so the ones it saw in the last two days are listed too.
     */
    suspend fun find(env: Env, token: String): Result<List<Notify.TelegramChat>> {
        val here = hash(token)
        fun known() = seen(env).filter { it.bot == here }.map { Notify.TelegramChat(it.id, it.name, it.type, it.topic) }
        val lock = locks.computeIfAbsent(here) { Mutex() }
        // Being read this very moment (a server's long wait): what it sees is written down as it comes.
        if (!lock.tryLock()) return Result.success(known())
        return try {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Notify.telegramChats(token) }
            r.map { new -> (new + known()).distinctBy { it.id to it.topic } }
        } finally { lock.unlock() }
    }

    // ------------------------------------------------------------------ reading

    private val locks = ConcurrentHashMap<String, Mutex>()

    /** The tokens of the bots to ask, each once: those of a chat that is read. */
    internal fun tokens(env: Env): List<String> = ready(env).filter { it.first.listen }.map { it.second.value("token").trim() }.distinct()

    /** A short name for a token, to keep one reader each: says nothing of it. */
    fun readers(env: Env): Map<String, String> = tokens(env).associateBy { hash(it) }

    /** Every bot asked once for what is new, and the answers sent. Never throws: what went wrong is in [state]. */
    suspend fun poll(env: Env, force: Boolean = false) {
        for (t in tokens(env)) pollBot(env, t, force = force)
        answer(env)
    }

    /** After somebody else was found reading the same bot: how long to leave it alone. */
    internal const val OTHER_READER_MS = 5 * 60_000L
    private const val PAGES = 20

    /**
     * Asks the bot of [token] for its messages, up to [waitS] seconds for the first one to come, and takes
     * what they hold. Only then is Telegram told they were read (the next question's offset), so a run cut
     * short reads them again. True when it was asked and answered.
     */
    suspend fun pollBot(env: Env, token: String, waitS: Int = 0, force: Boolean = false): Boolean {
        val lock = locks.computeIfAbsent(hash(token)) { Mutex() }
        // The one that waits for messages takes its turn after a run that asks; any other leaves the bot to whoever has it.
        if (waitS > 0) lock.lock() else if (!lock.tryLock()) return false
        try {
            val b = bot(env, token)
            if (!force && b.problem == Problem.OTHER_READER && System.currentTimeMillis() - b.problemAt in 0 until OTHER_READER_MS) return false
            val api = TelegramBot(token)
            if (b.id == 0L) runCatching { api.call("getMe") }.getOrNull()?.let { me ->
                note(env, token) { it.copy(id = me.num("id") ?: 0, username = me.str("username").orEmpty(), readsAll = me.flag("can_read_all_group_messages")) }
            }
            var next = b.next
            for (page in 0 until PAGES) {
                val updates = try {
                    api.call("getUpdates", buildJsonObject {
                        if (next > 0) put("offset", next)
                        put("limit", 100)
                        put("timeout", if (page == 0) waitS else 0)
                        putJsonArray("allowed_updates") { KINDS.forEach { add(it) }; add("my_chat_member") }
                    }, if (page == 0) waitS else 0) as? JsonArray ?: JsonArray(emptyList())
                } catch (e: TelegramBot.Refused) {
                    val p = problem(e) ?: Problem.OFFLINE
                    if (note(env, token) { it.copy(problem = p, problemAt = System.currentTimeMillis()) }.problem != b.problem) env.log("chat", "the bot was not read: ${p.name.lowercase()} (${e.code})")
                    return false
                }
                try { take(env, token, updates.mapNotNull { it as? JsonObject }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    // Not told as read: they come again.
                    env.log("chat", "messages not taken: ${e.message ?: e.javaClass.simpleName}")
                    return false
                }
                next = updates.maxOfOrNull { it.num("update_id") ?: 0 }?.plus(1) ?: next
                note(env, token) { it.copy(next = next, readAt = System.currentTimeMillis(), problem = null, problemAt = 0) }
                if (updates.size < 100) break
            }
            return true
        } finally { lock.unlock() }
    }

    private val KINDS = listOf("message", "edited_message", "channel_post", "edited_channel_post")

    /** One message for one of the user's chats. */
    private class Message(val chat: MusicChat, val channel: Notify.Channel, val o: JsonObject, val edited: Boolean) {
        val id = o.num("message_id") ?: 0
        val at = (o.num("date") ?: 0) * 1000
        val private = o.obj("chat").str("type") == "private"
        var songs: List<SongsInText.Found> = emptyList()
        /** The line to answer when no song came of it. */
        var line: String? = null
    }

    private suspend fun take(env: Env, token: String, updates: List<JsonObject>) {
        if (updates.isEmpty()) return
        val now = System.currentTimeMillis()
        val chats = ready(env).filter { it.second.value("token").trim() == token }
        saw(env, token, Notify.chatsOf(updates), now)
        val me = bot(env, token).id
        val mine = updates.mapNotNull { u ->
            val kind = KINDS.firstOrNull { u.obj(it) != null } ?: return@mapNotNull null
            val m = u.obj(kind)!!
            val from = m.obj("chat") ?: return@mapNotNull null
            // A group that became a supergroup has a new id: Telegram says it in the old one.
            m.num("migrate_to_chat_id")?.let { to -> moved(env, token, from.str("id").orEmpty(), to) }
            val (chat, channel) = chats.filter { (_, c) -> isChat(c, from) }.let { l ->
                val topic = if (m.flag("is_topic_message")) m.str("message_thread_id").orEmpty() else ""
                l.firstOrNull { it.second.value("topic").trim() == topic } ?: l.firstOrNull { it.second.value("topic").isBlank() }
            } ?: return@mapNotNull null
            if (!chat.listen || (me != 0L && m.obj("from").num("id") == me)) return@mapNotNull null
            // A channel hands the bot its own posts back, without who wrote them: where it also sends the
            // notices of the syncs, the songs they name would come in again.
            if (kind.endsWith("channel_post") && channel.events.isNotEmpty()) return@mapNotNull null
            Message(chat, channel, m, "edited" in kind)
        }.let { l ->
            val own = l.map { it.chat.channel }.distinct().associateWith { ChatBooks.read(env, it).sent.toHashSet() }
            // Corrected before it was read: as it is now.
            l.filter { it.id !in own.getValue(it.chat.channel) }.groupBy { it.chat.channel to it.id }.values.map { it.last() }
        }
        // An ordinary message of a group came: the bot is given them.
        mine.filter { !it.private && it.o.obj("reply_to_message") == null && it.o.str("text")?.startsWith("/") != true }.map { it.chat.channel }.distinct()
            .forEach { if (own(env, it) == Problem.PRIVACY) chatProblem(env, it, null) }
        val gate = Semaphore(4)
        coroutineScope { mine.map { m -> async { gate.withPermit { read(env, m) } } }.awaitAll() }
        mine.groupBy { it.chat.channel }.forEach { (channel, l) -> write(env, channel, l, now) }
        val n = mine.sumOf { it.songs.size }
        if (n > 0) env.log("chat", "$n songs in ${mine.count { it.songs.isNotEmpty() }} new messages")
    }

    private fun isChat(c: Notify.Channel, chat: JsonObject): Boolean = c.value("chat").trim().let { want ->
        want == chat.str("id") || (want.startsWith("@") && want.drop(1).equals(chat.str("username"), ignoreCase = true))
    }

    private fun moved(env: Env, token: String, from: String, to: Long) = Notify.channels(env)
        .filter { it.kind == Notify.Kind.TELEGRAM && it.value("token").trim() == token && it.value("chat").trim() == from }
        .forEach { Notify.put(env, it.copy(values = it.values + ("chat" to to.toString()))) }

    // ------------------------------------------------------------------ one message

    private const val MAX_SONGS = 200

    /** What [m] holds: its songs, or what to say of it. Links are read here; a file never is. */
    private suspend fun read(env: Env, m: Message) {
        val text = m.o.str("text") ?: m.o.str("caption") ?: ""
        if (text.startsWith("/")) return
        val file = m.o.obj("audio") ?: m.o.obj("document")?.takeIf { it.str("mime_type").orEmpty().startsWith("audio/") }
        val found = if (file != null) listOfNotNull(ChatSongs.audio(file.str("performer"), file.str("title"), file.num("duration") ?: 0, file.str("file_name"), m.at))
            else linked(text, (m.o["entities"] ?: m.o["caption_entities"]) as? JsonArray).let { t -> ChatSongs.text(t, m.at).ifEmpty { maybe(t, m.at, m.private || alone(env, m.channel.id)) } }
        if (found.isEmpty()) {
            m.line = when {
                file != null -> env.text("chat_say_no_name")
                MUSIC_LINK.containsMatchIn(text) -> env.text("chat_say_no_song_link")
                else -> null
            }
            return
        }
        val r = ChatSongs.fill(env, found.take(MAX_SONGS))
        val (sure, open) = r.songs.partition { it.sure }
        // Two words around a dash can be anything: a song the catalogue knows is one.
        val known = open.take(5).filter { DeezerCatalog.details(it.track) != null }
        // A song read from its link has the page's data: the moment is the message's.
        m.songs = (sure + known).map { if (it.track.addedAt == m.at) it else it.copy(track = it.track.copy(addedAt = m.at)) }
        m.line = when {
            open.size > known.size -> env.text("chat_say_unsure", names(env, (open - known.toSet()).map { it.track }))
            r.unread > 0 -> env.text("chat_say_unread")
            else -> null
        }
    }

    /**
     * The one line that may be a song, where nothing in the message surely is. A longer text is somebody
     * talking, and so is one in small letters ("see you at 8 - maybe later") unless the user is [alone]
     * there with the bot: other people's words are looked up nowhere and get no answer.
     */
    private fun maybe(text: String, at: Long, alone: Boolean): List<SongsInText.Found> {
        if (text.length > 200 || '\n' in text.trim()) return emptyList()
        val one = SongsInText.read(text).singleOrNull { it.named } ?: return emptyList()
        if (!alone && (listOf(one.track.title) + one.track.artists).any { s -> s.firstOrNull { it.isLetter() }?.isLowerCase() == true }) return emptyList()
        return listOf(one.copy(sure = false, track = one.track.copy(addedAt = at)))
    }

    /** A link to something of a music service that is not one song: an album, a playlist, an artist, a page not read here. */
    private val MUSIC_LINK = Regex("""https?://(?:[a-z0-9-]+\.)*(?:spotify\.com|deezer\.com|tidal\.com|music\.apple\.com|youtube\.com|youtu\.be|music\.amazon\.[a-z.]{2,6}|qobuz\.com|soundcloud\.com|bandcamp\.com)/\S+""", RegexOption.IGNORE_CASE)

    /** [text] with the addresses that are under its words (a "text_link") written out, as `[words](address)`. */
    internal fun linked(text: String, entities: JsonArray?): String {
        var out = text
        entities.orEmpty().filter { it.str("type") == "text_link" }.sortedByDescending { it.num("offset") ?: 0 }.forEach { e ->
            val from = (e.num("offset") ?: return@forEach).toInt(); val to = from + (e.num("length") ?: return@forEach).toInt()
            val url = e.str("url") ?: return@forEach
            if (from < 0 || to > text.length || from >= to || TrackLinks.parse(url) == null) return@forEach
            out = out.substring(0, from) + "[" + text.substring(from, to).replace('[', '(').replace(']', ')') + "](" + url + ")" + out.substring(to)
        }
        return out
    }

    /**
     * A song's id in the chat's list. One that came with a link of a service carries it ("spotify|4uLU…"),
     * so that a sync into that service adds that very song; any other goes by its name.
     */
    private fun trackOf(f: SongsInText.Found, key: String): Track {
        val ref = f.link?.let { TrackLinks.parse(it) }?.takeIf { it.service in TrackLinks.SERVICES }
        return f.track.copy(id = if (ref != null) "${ref.service}|${ref.trackId}" else "chat|$key", itemId = null, uri = null)
    }

    /** [b] with the new ones of [found] (with the message each came in) at its end, each song once. */
    private fun added(b: ChatBook, found: List<Pair<SongsInText.Found, Long>>): ChatBook {
        val have = b.songs.mapTo(HashSet()) { it.key }
        var n = b.next
        val new = found.mapNotNull { (f, message) ->
            val key = CsvCodec.withStableId(f.track).id
            if (!have.add(key)) null else ChatSong(key, trackOf(f, key), f.link, message, n++)
        }
        return b.copy(songs = b.songs + new, next = n)
    }

    /** The messages of one chat, written down with what to answer. */
    private fun write(env: Env, channel: String, messages: List<Message>, now: Long) {
        val syncs = syncs(env, channel).filter { it.enabled }.map { it.id }
        ChatBooks.edit(env, channel) { book ->
            var b = book
            for (m in messages) {
                val text = m.o.str("text").orEmpty()
                if (text.startsWith("/")) { if (!m.edited) b = command(env, m, text, b, now); continue }
                val keys = m.songs.map { CsvCodec.withStableId(it.track).id }.distinct()
                // Corrected: what the message no longer says goes, what it says now comes.
                if (m.edited) b = b.copy(songs = b.songs.filterNot { it.message == m.id && it.key !in keys }, asked = b.asked.filter { it.message != m.id })
                b = added(b, m.songs.map { it to m.id })
                m.line?.let { b = b.copy(answers = b.answers + Answer(m.id, text = Html.esc(it))) }
                if (keys.isEmpty()) continue
                // Said again: how each song ended is already known, in the syncs that are on.
                val ends = b.songs.filter { it.key in keys }.map { s -> syncs.map { s.ends[it] } }
                b = if (ends.all { l -> l.all { it == End.OK } }) b.copy(answers = b.answers + Answer(m.id, react = DONE)) else b.copy(asked = (b.asked + Asked(m.id, keys)).takeLast(1_000))
            }
            b
        }
    }

    internal const val DONE = "👍"
    internal const val SEEN_IT = "👀"

    // ------------------------------------------------------------------ commands

    /** The syncs a command can name: the user's own and on their own, not the halves a multi sync is made of. */
    private fun named(env: Env): List<SyncJob> = com.xlollx.songport.shared.Nway.memberJobIds(env.store.data).let { m -> env.store.data.syncs.filter { it.id !in m } }

    private fun command(env: Env, m: Message, text: String, b: ChatBook, now: Long): ChatBook {
        val word = text.substringBefore('\n').trim().substringBefore(' ')
        val to = word.substringAfter('@', "")
        // "/sync@another_bot": not for this one.
        if (to.isNotEmpty() && !to.equals(bot(env, m.channel.value("token")).username, ignoreCase = true)) return b
        val name = word.substringBefore('@').lowercase()
        if (name !in COMMANDS) return b
        fun say(html: String) = b.copy(answers = b.answers + Answer(m.id, text = html))
        if (name == "/help" || name == "/start") return say(help(env, m.chat))
        if (!m.chat.commands) return say(Html.esc(env.text("chat_say_commands_off")))
        if (name == "/last") return say(last(env))
        val asked = text.substringBefore('\n').trim().substringAfter(' ', "").trim()
        val all = named(env)
        val hits = all.filter { it.name.trim().equals(asked, ignoreCase = true) }.ifEmpty { if (asked.length < 2) emptyList() else all.filter { it.name.contains(asked, ignoreCase = true) } }
        return when {
            all.isEmpty() -> say(Html.esc(env.text("chat_say_no_syncs")))
            hits.size == 1 -> b.copy(
                runs = (b.runs.filter { it.job != hits[0].id } + RunAsked(hits[0].id, m.id, now)).takeLast(20),
                answers = b.answers + Answer(m.id, react = SEEN_IT),
            )
            else -> say(Html.esc(env.text(if (asked.isEmpty()) "chat_say_which" else if (hits.isEmpty()) "chat_say_none_called" else "chat_say_several", asked.take(60))) + "\n" + listOfNames(env, hits.ifEmpty { all }.map { it.name }))
        }
    }

    private fun listOfNames(env: Env, names: List<String>): String =
        names.take(20).joinToString("\n") { "• " + Html.esc(it.take(80)) } + if (names.size > 20) "\n" + Html.esc(env.text("nf_and_more", names.size - 20)) else ""

    private fun help(env: Env, chat: MusicChat): String = buildList {
        add(env.text("chat_help_songs"))
        if (chat.commands) { add("/sync <${env.text("chat_help_name")}> · " + env.text("chat_help_sync")); add("/last · " + env.text("chat_help_last")) }
        add("/help · " + env.text("chat_help_help"))
        if (own(env, chat.channel) == Problem.PRIVACY) add("⚠️ " + words(env, Problem.PRIVACY))
    }.joinToString("\n") { Html.esc(it) }

    private fun last(env: Env): String {
        val d = env.store.data
        val names = named(env).associate { it.id to it.name }
        val runs = d.reports.filter { it.jobId in names && !it.partial && !it.skipped }.take(5)
        if (runs.isEmpty()) return Html.esc(env.text("chat_say_no_runs"))
        val day = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
        return runs.joinToString("\n") { r -> "<b>${Html.esc(names.getValue(r.jobId).take(80))}</b> · ${result(env, r)} · ${Html.esc(day.format(java.util.Date(r.startedEpoch)))}" }
    }

    /** How a run went, in a few words. */
    private fun result(env: Env, r: SyncReport): String = when {
        !r.ok -> "⚠️ " + Html.esc(Notify.errorText(r.error))
        r.added == 0 && r.removed == 0 -> Html.esc(env.text("chat_say_nothing_new"))
        else -> "+${r.added} −${r.removed}"
    }

    // ------------------------------------------------------------------ the syncs

    /** Songs nobody took: how long until they are tried again when nothing new comes. */
    private const val AGAIN_MS = 3_600_000L
    private const val TRIED = "chat_tried"
    private const val DAY_MS = 24 * 3_600_000L

    /** What the runs read, the last ones: when, and the number of the last song there was. In this process only. */
    private val reads = ConcurrentHashMap<String, List<Pair<Long, Long>>>()

    /** The songs of [channel] for a run, noted for [afterRun]. */
    internal fun given(env: Env, channel: String): List<Track> {
        val b = ChatBooks.read(env, channel)
        reads.merge(env.dataDir.path + "|" + channel, listOf(System.currentTimeMillis() to b.next - 1)) { a, c -> (a + c).takeLast(50) }
        return b.songs.map { it.track }
    }

    /**
     * The syncs to run now, each given once: asked for in a chat, or with songs that no run has taken yet
     * (those a run could not take, again after an hour). One that is [running] waits for the next call.
     */
    fun takeRuns(env: Env, now: Long = System.currentTimeMillis(), running: (String) -> Boolean): List<SyncJob> {
        val jobs = env.store.data.jobs.associateBy { it.id }
        val out = LinkedHashSet<String>()
        for ((chat, _) in ready(env)) {
            val b = ChatBooks.read(env, chat.channel)
            val runs = b.runs.filter { !it.started && !running(it.job) }.map { it.job }
            if (runs.isNotEmpty() || b.runs.any { now - it.at > DAY_MS }) ChatBooks.edit(env, chat.channel) { x ->
                x.copy(runs = x.runs.filter { it.job in jobs && now - it.at <= DAY_MS }.map { if (it.job in runs) it.copy(started = true) else it })
            }
            out += runs
            if (chat.listen) for (j in syncs(env, chat.channel)) {
                if (!j.enabled || running(j.id)) continue
                val open = b.songs.filter { j.id !in it.ends }.maxOfOrNull { it.n } ?: continue
                val (n, at) = env.keyValues(TRIED)[j.id]?.split('|')?.let { (it[0].toLongOrNull() ?: 0L) to (it.getOrNull(1)?.toLongOrNull() ?: 0L) } ?: (0L to 0L)
                if (open <= n && now - at in 0 until AGAIN_MS) continue
                env.keyValues(TRIED)[j.id] = "$open|$now"
                out += j.id
            }
        }
        return out.mapNotNull { jobs[it] }
    }

    /**
     * After a run of any sync: the messages whose songs it carried get their answer, one that was asked for
     * in a chat says how it went, and a playlist of a diary is looked at soon. Sends nothing by itself ([answer]).
     */
    fun afterRun(env: Env, job: SyncJob, report: SyncReport) {
        if (all(env).isEmpty() || report.partial) return
        try {
            ChatDiary.touched(env, job)
            if (job.source.provider == ChatProvider.SERVICE) job.source.playlistId?.let { settle(env, it, job, report) }
            for (chat in all(env)) if (ChatBooks.read(env, chat.channel).runs.any { it.job == job.id }) ChatBooks.edit(env, chat.channel) { b ->
                val (mine, rest) = b.runs.partition { it.job == job.id }
                b.copy(runs = rest, answers = b.answers + mine.map { Answer(it.message, text = "<b>${Html.esc(job.name.take(80))}</b> · ${result(env, report)}") })
            }
        } catch (e: Exception) {
            env.log("chat", "after a run: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun settle(env: Env, channel: String, job: SyncJob, r: SyncReport) {
        // What it read: the first look after it began. Songs that came later wait for the next run.
        val upTo = reads[env.dataDir.path + "|" + channel].orEmpty().firstOrNull { it.first >= r.startedEpoch }?.second ?: return
        if (!r.ok || r.skipped) return
        val missing = r.unmatchedTracks.mapTo(HashSet()) { it.id }
        val unsure = r.reviewTracks.mapTo(HashSet()) { it.source.id }
        val side = FileStore.matchTarget(job.target.provider, job.target.playlistId)
        val service = Providers.byId(job.target.provider)?.let { it.label(env) } ?: job.target.provider
        val on = syncs(env, channel).filter { it.enabled }.mapTo(HashSet()) { it.id }
        ChatBooks.edit(env, channel) { b ->
            val songs = b.songs.map { s ->
                if (s.n > upTo) return@map s
                val end = when {
                    s.track.id in missing -> End.MISSING
                    s.track.id in unsure -> End.UNSURE
                    // Stopped half way: only what it found and wrote is known.
                    r.unfinished && (env.store.cachedMatch(ChatProvider.SERVICE, s.track.id, side) == null || r.notAdded.any { it.endsWith(s.track.title) }) -> return@map s
                    else -> End.OK
                }
                s.copy(ends = s.ends.filterKeys { it in on } + (job.id to end))
            }
            val byKey = songs.associateBy { it.key }
            val answers = ArrayList<Answer>()
            val trouble = ArrayList<Pair<Asked, List<ChatSong>>>()
            val asked = b.asked.mapNotNull { a ->
                val its = a.songs.mapNotNull { byKey[it] }
                if (job.id in a.told || its.any { job.id !in it.ends }) return@mapNotNull a
                val bad = its.filter { it.ends[job.id] != End.OK }
                val react = bad.isEmpty() && !a.reacted
                if (react) answers += Answer(a.message, react = DONE) else if (bad.isNotEmpty()) trouble += a to bad
                a.copy(told = a.told + job.id, reacted = a.reacted || react).takeIf { !it.told.containsAll(on) }
            }
            fun line(bad: List<ChatSong>) = bad.groupBy { it.ends[job.id] }.entries.sortedBy { it.key }.joinToString("\n") { (end, l) ->
                Html.esc(env.text(if (end == End.UNSURE) "chat_say_review" else "chat_say_missing", service, names(env, l.map { it.track })))
            }
            // One line each while they are few, else one for all.
            if (trouble.size <= 3) trouble.forEach { (a, bad) -> answers += Answer(a.message, text = line(bad)) }
            else answers += Answer(0, text = line(trouble.flatMap { it.second }.distinctBy { it.key }))
            b.copy(songs = songs, asked = asked, answers = b.answers + answers)
        }
    }

    /** Up to five songs by name, and how many more. */
    private fun names(env: Env, l: List<Track>): String =
        l.take(5).joinToString("; ") { com.xlollx.songport.sync.LibraryTools.songName(it).take(120) } + if (l.size > 5) " " + env.text("nf_and_more", l.size - 5) else ""

    // ------------------------------------------------------------------ answering

    private val sending = Mutex()

    /** What became of something sent: taken, to be tried again, or never to be taken. */
    internal enum class Sent { YES, LATER, NEVER }

    /** Sends what waits to be said, in every chat. Telegram asking to slow down or no network: the rest waits for the next time. */
    suspend fun answer(env: Env) {
        if (!sending.tryLock()) return
        try {
            for ((chat, c) in ready(env)) {
                while (true) {
                    val a = ChatBooks.read(env, chat.channel).answers.firstOrNull() ?: break
                    if ((if (a.react != null) react(env, c, a) else say(env, c, a.text.orEmpty(), a.message)) == Sent.LATER) break
                    ChatBooks.edit(env, chat.channel) { b -> b.copy(answers = b.answers - a) }
                }
            }
        } finally { sending.unlock() }
    }

    private suspend fun react(env: Env, c: Notify.Channel, a: Answer): Sent = send(env, c) {
        TelegramBot(c.value("token")).call("setMessageReaction", buildJsonObject {
            put("chat_id", it); put("message_id", a.message)
            putJsonArray("reaction") { addJsonObject { put("type", "emoji"); put("emoji", a.react) } }
        })
    }

    /** [html] written in the chat of [c], in reply to [reply] (0: to nothing). */
    internal suspend fun say(env: Env, c: Notify.Channel, html: String, reply: Long = 0, preview: Boolean = false): Sent = send(env, c) {
        TelegramBot(c.value("token")).call("sendMessage", buildJsonObject {
            put("chat_id", it)
            c.value("topic").trim().toLongOrNull()?.let { t -> put("message_thread_id", t) }
            put("text", html); put("parse_mode", "HTML")
            putJsonObject("link_preview_options") { put("is_disabled", !preview) }
            if (reply > 0) putJsonObject("reply_parameters") { put("message_id", reply); put("allow_sending_without_reply", true) }
        }).also { m -> m.num("message_id")?.let { id -> ChatBooks.edit(env, c.id) { b -> b.copy(sent = (b.sent + id).takeLast(100)) } } }
    }

    /** [call] with the chat's id: again after a short wait Telegram asks for, or in the supergroup the chat became. */
    private suspend fun send(env: Env, c: Notify.Channel, call: suspend (String) -> Any): Sent {
        var chat = c.value("chat").trim()
        repeat(3) {
            try {
                call(chat)
                if (own(env, c.id) == Problem.CHAT) chatProblem(env, c.id, null)
                return Sent.YES
            } catch (e: TelegramBot.Refused) {
                when {
                    e.movedTo != null -> { moved(env, c.value("token").trim(), chat, e.movedTo); chat = e.movedTo.toString() }
                    e.code == 429 -> if (e.retryAfterS in 1..5) delay(e.retryAfterS * 1000) else return Sent.LATER
                    e.code == 0 || e.code >= 500 -> return Sent.LATER
                    e.code == 401 || e.code == 404 -> { note(env, c.value("token")) { it.copy(problem = Problem.TOKEN, problemAt = System.currentTimeMillis()) }; return Sent.LATER }
                    // Not in the chat any more, or blocked: said on its page, and not tried for ever.
                    e.code == 403 || "chat not found" in e.says.lowercase() -> { chatProblem(env, c.id, Problem.CHAT); return Sent.NEVER }
                    // A message deleted meanwhile, reactions turned off in the group: nothing to say again.
                    else -> { env.log("chat", "an answer was not taken: ${e.says}"); return Sent.NEVER }
                }
            }
        }
        return Sent.LATER
    }
}

/** Text for Telegram's HTML: only what is written here is a mark, never what a name holds. */
internal object Html {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
