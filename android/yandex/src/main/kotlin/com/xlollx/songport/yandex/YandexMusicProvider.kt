package com.xlollx.songport.yandex

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.isNullish
import com.xlollx.songport.net.long
import com.xlollx.songport.net.obj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.LoginForm
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.ServiceCatalog
import com.xlollx.songport.sync.answeredShort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Yandex Music (https://music.yandex.ru) as a source: the account's playlists and liked songs, read
 * only. Unofficial and experimental: Yandex documents no interface for other apps, and nobody on this
 * project can reach the service (it answers in a few countries only), so the shape of the answers
 * comes from what is publicly known of them and is not checked live.
 *
 * Sign-in is a token the user pastes. Trackhop has no way to get one and does not pose as another app:
 * no client id, and none of the headers the official apps send.
 *
 * Writing is not possible, rather than not used: [Call] lists every request this file can make, its
 * constructors take digits and track ids only, and [read] is the one place that sends.
 *
 * The reading of playlists and likes, the order kept and the fixed error messages follow the
 * connector ivan-s-2001 wrote in their fork of Trackhop.
 */
class YandexMusicProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Yandex Music"
    override val brandColor = 0xFFFC3F1D
    override val noteName = "provider_note_yandex"
    override val experimental = true
    override val unofficial = true
    override val experimentalNoteName = "experimental_note_yandex"
    override val catalogInfo = ServiceCatalog.Info(
        ServiceCatalog.Category.REGIONAL, listOf("Яндекс Музыка", "Яндекс.Музыка", "Yandex.Music"),
        countries = setOf("RU", "BY", "KZ"), languages = setOf("ru"), area = ServiceCatalog.Area.EUROPE, tag = "RU",
    )
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsMultipleAccounts = false
    /** Requests one at a time: the service's limits are not known. */
    override val searchParallelism = 1
    /** So are the lists: syncs side by side read theirs in turn ([reading]). */
    override val readGate = SERVICE
    private val reading = Mutex()
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = false, needsSecret = true,
        secretLabelName = "login_yandex_token", hintName = "login_hint_yandex",
    )

    /** The liked songs as [tracks] last listed them. */
    @Volatile private var liked: LikedCount? = null
    /** By list, the songs the last [tracks] knew of and could not give ([leftOut]). */
    private val short = ConcurrentHashMap<String, Int>()
    /** By playlist, the songs [playlists] last counted in it: for a playlist's own answer that comes without its count. */
    private val counts = ConcurrentHashMap<String, Int>()

    // ------------------------------------------------------------------ Requests

    /** Every request there is. [name] is what the log calls it: a path has the account's number in it. */
    private sealed class Call(val name: String, val path: String) {
        class Status : Call("account status", "/account/status")
        class OwnPlaylists(uid: String) : Call("own playlists", "/users/${digits(uid)}/playlists/list")
        class SavedPlaylists(uid: String) : Call("saved playlists", "/users/${digits(uid)}/likes/playlists")
        class OnePlaylist(owner: String, kind: String) : Call("playlist", "/users/${digits(owner)}/playlists/${digits(kind)}")
        class LikedTracks(uid: String) : Call("liked songs", "/users/${digits(uid)}/likes/tracks?if-modified-since-revision=0")
        /** A read that the service takes as a POST, for its long list of ids. */
        class TrackData(val refs: List<String>) : Call("songs", "/tracks")
    }

    /** Makes [call] and returns its `result`. No error carries the answer's text, and none the token. */
    private suspend fun read(ctx: Env, token: String, call: Call): JsonElement {
        val body = (call as? Call.TrackData)?.let { Http.form(mapOf("track-ids" to it.refs.joinToString(","))) }
        val resp = Http.send(
            if (body == null) "GET" else "POST", base + call.path,
            mapOf("Authorization" to "OAuth $token", "Accept" to "application/json"), body, retryServerErrors = true,
        )
        fun fail(text: String, code: Int = resp.code): Nothing {
            ctx.log(TAG, "${call.name}: HTTP ${resp.code}")
            throw ProviderException(ctx.text(text), code = code)
        }
        val page = resp.body.trimStart().startsWith("<")
        val answer = if (page) null else runCatching { parseJson(resp.body) }.getOrNull()
        when {
            resp.code == 451 -> fail("yandex_country")
            resp.code == 429 -> {
                ctx.log(TAG, "${call.name}: HTTP 429")
                // The tail is what the engine reads to wait that long and go on.
                val wait = resp.header("Retry-After")?.trim()?.toLongOrNull()
                throw ProviderException(ctx.text("yandex_busy") + (wait?.let { " (429, retry in $it s)" } ?: " (429)"), code = 429)
            }
            // The "are you a robot?" check: a page where data should be, or an answer that names it. It says
            // nothing of the token, whatever its status (403 too), so it carries no code.
            resp.code < 500 && (page || answer["type"].str == "captcha" || !answer["captcha"].isNullish) -> fail("yandex_check", code = 0)
            resp.code == 401 || resp.code == 403 -> fail("yandex_token_refused")
            resp.code == 404 && call is Call.OnePlaylist -> fail("yandex_playlist_gone")
        }
        val result = answer["result"]
        if (!resp.ok || !answer["error"].isNullish || result.isNullish) unexpected(ctx, call, answer, resp.code)
        return result!!
    }

    /** An answer of another shape: its field names go in the log, never a value. */
    private fun unexpected(ctx: Env, call: Call, answer: JsonElement?, code: Int = 200): Nothing {
        fun names(e: JsonElement?) = e.obj?.keys?.filter { FIELD.matches(it) }?.sorted()?.take(30)?.joinToString(", ")
        ctx.log(TAG, "${call.name}: HTTP $code, unexpected answer; fields: ${names(answer) ?: "not an object"}" + (names(answer["result"])?.let { "; in result: $it" } ?: ""))
        throw ProviderException(ctx.text("yandex_unexpected"), code = if (code in 200..299) 0 else code)
    }

    private suspend fun read(ctx: Env, call: Call): JsonElement = read(ctx, creds(ctx).accessToken, call)

    // ------------------------------------------------------------------ Sign-in

    /** The account the token opens: its `account` object, with a number. A token not accepted can still get an answer, with no account in it. */
    private suspend fun account(ctx: Env, token: String): JsonObject {
        val a = read(ctx, token, Call.Status())["account"].obj
        return a?.takeIf { NUMBER.matches(it["uid"].str.orEmpty()) } ?: throw ProviderException(ctx.text("yandex_token_refused"), code = 401)
    }

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val token = secret.trim()
        if (!TOKEN.matches(token)) throw ProviderException(ctx.text("yandex_not_a_token"))
        val account = account(ctx, token)
        val uid = account["uid"].str!!
        // A token that is good for the Yandex account may still not open Music: one read tells.
        val call = Call.LikedTracks(uid)
        val likes = read(ctx, token, call)
        // An account that never liked a song may get a word ("no updates") and no list.
        if (likes["library"]["tracks"] !is JsonArray && likes.str == null) unexpected(ctx, call, likes)
        forget()
        val name = listOf("displayName", "login").firstNotNullOfOrNull { k -> account[k].str?.takeIf { it.isNotBlank() } }
        save(ctx, Tokens(accessToken = token, userId = uid, userName = name ?: uid))
    }

    override fun disconnect(ctx: Env) { forget(); super.disconnect(ctx) }

    private fun forget() { liked = null; short.clear(); counts.clear() }

    /** The token has nothing to renew: one light call says whether it still works. */
    override suspend fun keepAlive(ctx: Env): KeepAlive {
        val t = ctx.tokens.get(id) ?: return KeepAlive.NOT_SIGNED_IN
        return try {
            account(ctx, t.accessToken); KeepAlive.RENEWED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ProviderException && (e.code == 401 || e.code == 403)) KeepAlive.EXPIRED else KeepAlive.failed(e)
        }
    }

    // ------------------------------------------------------------------ Playlists

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val uid = creds(ctx).userId
        val own = list(ctx, Call.OwnPlaylists(uid)) { playlist(it, uid, uid) }
        val saved = try {
            list(ctx, Call.SavedPlaylists(uid)) { playlist(it["playlist"], null, uid) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ctx.log(TAG, "saved playlists not read, the account's own are listed: ${e.message}")
            emptyList()
        }
        return (own + saved).distinctBy { it.id }.onEach { if (it.trackCount >= 0) counts[it.id] = it.trackCount else counts.remove(it.id) }
    }

    private suspend fun list(ctx: Env, call: Call, parse: (JsonElement) -> Playlist?): List<Playlist> {
        val result = read(ctx, call)
        val rows = result as? JsonArray ?: unexpected(ctx, call, result)
        val out = rows.mapNotNull(parse)
        if (out.size < rows.size) ctx.log(TAG, "${call.name}: ${rows.size - out.size} of ${rows.size} could not be read")
        return out
    }

    private fun one(ctx: Env, playlistId: String): Call.OnePlaylist {
        val m = PLAYLIST_ID.matchEntire(playlistId) ?: throw ProviderException(ctx.text("yandex_playlist_gone"), code = 404)
        return Call.OnePlaylist(m.groupValues[1], m.groupValues[2])
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        libraryEntries(ctx, false).firstOrNull { it.id == playlistId }?.let { return it }
        val call = one(ctx, playlistId)
        val p = read(ctx, call)
        return playlist(p, playlistId.substringBefore(':'), creds(ctx).userId) ?: unexpected(ctx, call, p)
    }

    // ------------------------------------------------------------------ Songs

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = reading.withLock {
        if (playlistId == MusicProvider.LIKED_ID) likedTracks(ctx) else playlistTracks(ctx, playlistId)
    }

    private suspend fun playlistTracks(ctx: Env, playlistId: String): List<Track> {
        val call = one(ctx, playlistId)
        val p = read(ctx, call)
        val rows = p["tracks"] as? JsonArray ?: unexpected(ctx, call, p)
        val declared = p["trackCount"].int ?: counts[playlistId]
        return whole(ctx, call, rows, declared).first.also { short[playlistId] = maxOf(declared ?: 0, rows.size) - it.size }
    }

    /** Newest first where every like has its date; otherwise the order the service gives. */
    private suspend fun likedTracks(ctx: Env): List<Track> {
        val call = Call.LikedTracks(creds(ctx).userId)
        val answer = read(ctx, call)
        val rows = answer["library"]["tracks"] as? JsonArray ?: unexpected(ctx, call, answer)
        val dated = rows.map { it to date(it["timestamp"].str) }
        val ordered = if (dated.all { it.second > 0 }) dated.sortedByDescending { it.second }.map { it.first } else rows
        val (tracks, skipped) = whole(ctx, call, ordered, declared = null)
        liked = LikedCount(total = rows.size, skipped = skipped)
        short[MusicProvider.LIKED_ID] = skipped.size
        return tracks
    }

    override suspend fun likedCount(ctx: Env): LikedCount? = liked

    /** To the song: nobody has seen this service's lists yet, so even one it counts and does not give holds a Mirror's removals. */
    override fun leftOut(playlistId: String): Int = short[playlistId] ?: 0

    /**
     * The songs of [rows], in their order, repeats kept, and the ones the service says nothing about.
     * A few of those are normal (a song withdrawn): they are left out and logged, and [leftOut] says so
     * to the engine, which then removes nothing. More than a few ([answeredShort], the engine's own
     * measure), here or against the count the service [declared], is a list cut short: an error, so
     * that no part of a list is ever taken for all of it.
     */
    private suspend fun whole(ctx: Env, call: Call, rows: List<JsonElement>, declared: Int?): Pair<List<Track>, List<Track>> {
        if (declared != null && answeredShort(declared, rows.size)) cut(ctx, call, rows.size, declared)
        if (rows.size > MAX_TRACKS) throw ProviderException(ctx.text("yandex_too_long", rows.size, MAX_TRACKS))
        // A row often carries its song; the others are asked for, each once, [BATCH] at a time.
        val missing = rows.filter { !named(it["track"]) }.mapNotNull { ref(it) }.distinct()
        val found = HashMap<String, JsonElement>()
        missing.chunked(BATCH).forEachIndexed { i, refs ->
            if (i > 0) delay(gapMs)
            val ask = Call.TrackData(refs)
            val answer = read(ctx, ask)
            (answer as? JsonArray ?: unexpected(ctx, ask, answer)).forEach { t -> t["id"].str?.let { found[it] = t } }
        }
        val out = ArrayList<Track>(rows.size)
        val skipped = ArrayList<Track>()
        for (row in rows) {
            val id = trackId(row)
            val t = row["track"].takeIf { named(it) } ?: found[id]
            if (id != null && named(t)) out += track(id, t!!, row["timestamp"].str) else skipped += Track(id = id.orEmpty(), title = "")
        }
        if (skipped.isNotEmpty()) ctx.log(TAG, "${call.name}: nothing known of ${skipped.size} of ${rows.size} songs, left out: ${skipped.take(10).joinToString(", ") { it.id.ifEmpty { "no id" } }}")
        if (answeredShort(rows.size, out.size)) cut(ctx, call, out.size, rows.size)
        return out to skipped
    }

    private fun cut(ctx: Env, call: Call, got: Int, of: Int): Nothing {
        ctx.log(TAG, "${call.name}: $got of $of songs, not taken for the whole list")
        throw ProviderException(ctx.text("yandex_incomplete", got, of))
    }

    // ------------------------------------------------------------------ A source only

    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = unsupported(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) = unsupported(ctx)
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) = unsupported(ctx)
    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) = unsupported(ctx)
    override suspend fun deletePlaylist(ctx: Env, playlistId: String) = unsupported(ctx)
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) = unsupported(ctx)
    override suspend fun setDescription(ctx: Env, playlistId: String, description: String) = unsupported(ctx)
    override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean = unsupported(ctx)

    companion object {
        const val SERVICE = "yandex_music"
        /** The connector's own id: the lines of any other word stay out of a report to the community. */
        private const val TAG = SERVICE
        /** Where the requests go; the tests put a local stand-in here. */
        @Volatile internal var base = "https://api.music.yandex.net"
        /** Between two batches of songs. */
        @Volatile internal var gapMs = 250L
        /** Songs asked for in one request. */
        internal const val BATCH = 100
        internal const val MAX_TRACKS = 10_000

        private val TOKEN = Regex("[A-Za-z0-9._~+/=-]{20,4096}")
        private val NUMBER = Regex("[0-9]{1,20}")
        private val PLAYLIST_ID = Regex("([0-9]{1,20}):([0-9]{1,20})")
        /** A number, or a UUID for a file the user uploaded. */
        private val TRACK_ID = Regex("[A-Za-z0-9-]{1,64}")
        private val FIELD = Regex("[A-Za-z][A-Za-z0-9_-]{0,39}")

        private fun digits(s: String): String = s.also { require(NUMBER.matches(it)) { "not a number" } }

        private fun named(t: JsonElement?): Boolean = !t["title"].str.isNullOrBlank()

        private fun trackId(row: JsonElement): String? = (row["id"].str ?: row["track"]["id"].str)?.takeIf { TRACK_ID.matches(it) }

        /** A song as `/tracks` takes it: "id:album", or "id" where the row has no album. */
        private fun ref(row: JsonElement): String? {
            val id = trackId(row) ?: return null
            return row["albumId"].str?.takeIf { NUMBER.matches(it) }?.let { "$id:$it" } ?: id
        }

        /** Epoch ms of an ISO 8601 date with its zone; 0 when there is none. */
        private fun date(s: String?): Long = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0

        /** [t] under the [id] its row has. No ISRC: the service is not known to give one, so none is read. */
        private fun track(id: String, t: JsonElement, added: String?): Track {
            val title = t["title"].str!!.trim()
            val version = t["version"].str?.trim().orEmpty()
            val album = t["albums"][0]
            return Track(
                id = id,
                title = if (version.isEmpty() || title.contains(version, ignoreCase = true)) title else "$title ($version)",
                artists = t["artists"].arr.mapNotNull { a -> a["name"].str?.takeIf { it.isNotBlank() } },
                album = album["title"].str.orEmpty(),
                durationMs = t["durationMs"].long ?: 0,
                explicit = if (t["contentWarning"].str == "explicit") true else t["explicit"].bool,
                available = t["available"].bool,
                year = album["year"].int ?: 0,
                addedAt = date(added),
            )
        }

        /** Null for an entry without its number or its name. [owner]: whose list it came in, where the entry does not say. */
        private fun playlist(p: JsonElement?, owner: String?, uid: String): Playlist? {
            val of = (p["owner"]["uid"].str ?: p["uid"].str ?: owner)?.takeIf { NUMBER.matches(it) } ?: return null
            val kind = p["kind"].str?.takeIf { NUMBER.matches(it) } ?: return null
            return Playlist(
                id = "$of:$kind",
                name = p["title"].str?.takeIf { it.isNotBlank() } ?: return null,
                trackCount = p["trackCount"].int ?: -1,
                ownedByMe = of == uid,
                description = p["description"].str.orEmpty(),
                imageUrl = cover(p["cover"]["uri"].str),
                isPublic = when (p["visibility"].str) { "public" -> true; "private" -> false; else -> null },
            )
        }

        /** The service gives a cover as an address without its scheme, "%%" where the size goes. */
        private fun cover(uri: String?): String? = uri?.takeIf { it.isNotBlank() }?.replace("%%", "400x400")?.let {
            when {
                it.startsWith("https://") -> it
                "://" in it -> null
                else -> "https://" + it.removePrefix("//")
            }
        }
    }
}
