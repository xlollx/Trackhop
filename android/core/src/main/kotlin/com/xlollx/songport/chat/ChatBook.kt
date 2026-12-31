package com.xlollx.songport.chat

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A Telegram chat used for music: which one is said by its notification channel ([channel], a
 * [com.xlollx.songport.notify.Notify.Channel] of Telegram's, which holds the bot's token, the chat and
 * the topic). Kept in the settings: no token, chat id or name in it.
 */
@Serializable
data class MusicChat(
    val channel: String,
    /** The songs written in the chat are taken, as the playlist [channel] of [com.xlollx.songport.providers.ChatProvider]. */
    val listen: Boolean = true,
    /** /sync and /last answer in the chat, to anybody in it. */
    val commands: Boolean = false,
    /** The playlists whose new songs the bot writes in the chat ([ChatDiary]). */
    val diary: List<PlaylistRef> = emptyList(),
)

/**
 * A song taken from a chat. [key]: the song by its name, whichever link it came with; [message]: where it
 * came first; [n]: its number in the order they were taken; [ends]: how it ended in each sync, by id.
 */
@Serializable
data class ChatSong(val key: String, val track: Track, val link: String? = null, val message: Long = 0, val n: Long = 0, val ends: Map<String, End> = emptyMap())

/** How a song ended in a sync: there, not found, or added without being sure. */
@Serializable
enum class End { OK, MISSING, UNSURE }

/** A message that still waits for its answer: its songs, and the syncs that have already spoken. */
@Serializable
data class Asked(val message: Long, val songs: List<String>, val told: List<String> = emptyList(), val reacted: Boolean = false)

/** A run asked for in the chat (/sync), answered when it ends. */
@Serializable
data class RunAsked(val job: String, val message: Long, val at: Long, val started: Boolean = false)

/** An answer to send: a reaction to [message], or a line ([text], HTML) in reply to it (0: to nobody in particular). */
@Serializable
data class Answer(val message: Long, val react: String? = null, val text: String? = null)

/** What is kept of one chat: its songs and what its bot still has to say. Never who wrote, nor any other word. */
@Serializable
data class ChatBook(
    val songs: List<ChatSong> = emptyList(),
    val asked: List<Asked> = emptyList(),
    val runs: List<RunAsked> = emptyList(),
    val answers: List<Answer> = emptyList(),
    /** The messages the bot wrote itself, the last ones: a channel can hand them back. */
    val sent: List<Long> = emptyList(),
    val next: Long = 1,
)

/** The books, one file a chat, written whole under a lock of their own. */
internal object ChatBooks {
    private const val DIR = "chats"
    private val json = Json { ignoreUnknownKeys = true }
    private val locks = ConcurrentHashMap<String, Any>()

    fun dir(env: Env) = File(env.dataDir, DIR)
    private fun file(env: Env, channel: String) = File(dir(env), "$channel.json")
    private fun lock(env: Env, channel: String): Any = locks.computeIfAbsent(env.dataDir.path + "|" + channel) { Any() }

    fun read(env: Env, channel: String): ChatBook = synchronized(lock(env, channel)) { load(env, channel) }

    /** A file that is there and cannot be read stops here: written over, the songs in it would be gone. */
    private fun load(env: Env, channel: String): ChatBook =
        file(env, channel).takeIf { it.isFile }?.let { json.decodeFromString(ChatBook.serializer(), it.readText()) } ?: ChatBook()

    fun <T> change(env: Env, channel: String, block: (ChatBook) -> Pair<ChatBook, T>): T = synchronized(lock(env, channel)) {
        val old = load(env, channel)
        val (new, result) = block(old)
        if (new != old) AtomicFiles.write(file(env, channel), json.encodeToString(ChatBook.serializer(), new))
        result
    }

    fun edit(env: Env, channel: String, block: (ChatBook) -> ChatBook) = change(env, channel) { block(it) to Unit }

    fun delete(env: Env, channel: String) = synchronized(lock(env, channel)) { file(env, channel).delete(); Unit }
}
