package com.xlollx.songport.plugins

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Why a plugin call did not happen or did not work. [message] is safe to show (never a key, never the plugin's whole answer). */
class PluginCallException(val kind: Kind, message: String, val status: Int = 0) : IOException(message) {
    enum class Kind {
        /** No such plugin installed. */
        NOT_INSTALLED,
        /** Turned off by the user, taken out of the list, or not one this build uses ([PluginPolicy.allows]). */
        OFF,
        /** The user did not allow this (or the plugin does not declare it). */
        NOT_ALLOWED,
        /** A link the plugin does not declare in its urlPatterns: it is not sent. */
        NOT_MATCHING,
        /** The plugin needs its key and has none. */
        KEY_MISSING,
        /** Paused after failing several times in a row. */
        PAUSED,
        /** No answer, too slow, too large, redirected, or an address it may not reach. */
        NETWORK,
        /** The plugin answered with an error status. */
        REFUSED,
        /** The plugin answered something that is not what the contract says. */
        BAD_ANSWER,
    }
}

/** A page of a plugin's playlist: [next] is the next page's address (under the plugin's own), null at the end. */
class PluginPage(val playlist: Playlist, val tracks: List<Track>, val next: String?)

/** What a link resolves to. */
sealed class PluginResolved {
    class OfPlaylist(val page: PluginPage) : PluginResolved()
    class OfTrack(val track: Track) : PluginResolved()
}

/**
 * Calls the installed web plugins (contract API 1, see plugins-registry/docs/contract.md): every call
 * checks that the plugin is on, that this build uses it, that the user allowed what it needs, and the answer field by field;
 * at most [MAX_CALLS] calls at once per plugin, and after [MAX_FAILURES] failures in a row the plugin
 * pauses for [PAUSE_MS]. Answers are data only: nothing in them is run, fetched or followed (an
 * image or page address in them is never opened by Trackhop itself), and their texts are cleaned of
 * control, invisible and direction characters.
 *
 * [log] gets one line per call: the plugin id, the call, the outcome and the time, never what was
 * sent or answered.
 */
class WebPlugins(
    private val store: PluginStore,
    private val policy: PluginPolicy,
    private val net: PluginNet = PluginNet.shared,
    private val log: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Health {
        val gate = Semaphore(MAX_CALLS)
        @Volatile var failures = 0
        @Volatile var pausedUntil = 0L
        @Volatile var answered: Boolean? = null
    }

    private val health = ConcurrentHashMap<String, Health>()

    /** Whether the last call to [id] had an answer, a refusal too; null when none was made since the start. */
    fun answered(id: String): Boolean? = health[id]?.answered

    /** The client of one installed plugin (cheap: make one whenever needed). */
    fun client(id: String): WebPlugin = WebPlugin(id)

    /** Whether [id] is paused after repeated failures, until when. */
    fun pausedUntil(id: String): Long = health[id]?.pausedUntil?.takeIf { it > clock() } ?: 0L

    inner class WebPlugin internal constructor(val id: String) {
        /** The plugin's playlists. */
        suspend fun playlists(): List<Playlist> {
            val o = call(Capability.PLAYLISTS, "playlists", get = listOf("playlists.json"))
            return items(o["playlists"], MAX_ITEMS)?.mapNotNull(PluginData::playlist) ?: bad("no playlists")
        }

        /** The first page of the playlist [playlistId]. */
        suspend fun playlist(playlistId: String): PluginPage {
            val seg = PluginData.segment(playlistId) ?: throw PluginCallException(PluginCallException.Kind.NOT_ALLOWED, "not a playlist id of this plugin")
            return page(call(Capability.PLAYLISTS, "playlist", get = listOf("playlist", "$seg.json")))
        }

        /** The page after [page], or null at the end. */
        suspend fun next(page: PluginPage): PluginPage? {
            val next = page.next ?: return null
            return page(call(Capability.PLAYLISTS, "playlist", absolute = next))
        }

        /**
         * The whole playlist, page after page. More than [maxTracks] tracks or [MAX_PAGES] pages, or
         * a page that comes twice, is an error and never a shorter list: a sync that removes would
         * take the missing songs for removed ones.
         */
        suspend fun playlistAll(playlistId: String, maxTracks: Int = MAX_TRACKS): Pair<Playlist, List<Track>> {
            var page = playlist(playlistId)
            val tracks = page.tracks.toMutableList()
            val seen = HashSet<String>()
            var pages = 1
            while (true) {
                val more = page.next
                if (tracks.size > maxTracks || more != null && pages >= MAX_PAGES) bad("a playlist of more than $maxTracks tracks or $MAX_PAGES pages")
                if (more == null) return page.playlist to tracks
                if (!seen.add(more)) bad("the same page twice")
                page = next(page)!!
                tracks += page.tracks
                pages++
            }
        }

        /** What [link] is, for a link its urlPatterns declare (anything else is not sent). */
        suspend fun resolve(link: String): PluginResolved {
            val m = installed().parsed ?: notInstalled()
            val normal = UrlPatterns.normalize(link)
            if (normal == null || !UrlPatterns.matches(m.urlPatterns, normal)) throw PluginCallException(PluginCallException.Kind.NOT_MATCHING, "not a link this plugin reads")
            val o = call(Capability.LINKS, "resolve", post = "resolve", body = buildJsonObject { put("url", normal) })
            o["track"]?.let { t -> return PluginResolved.OfTrack(PluginData.track(t) ?: bad("not a track")) }
            return PluginResolved.OfPlaylist(page(o))
        }

        /** The plugin's best matches for [track]. */
        suspend fun search(track: Track, limit: Int = 5): List<Track> {
            val body = buildJsonObject {
                put("title", track.title)
                put("artists", buildJsonArray { track.artists.forEach { add(JsonPrimitive(it)) } })
                if (track.album.isNotEmpty()) put("album", track.album)
                if (track.durationMs > 0) put("durationMs", track.durationMs)
                track.isrc?.let { put("isrc", it) }
                put("limit", limit.coerceIn(1, 50))
            }
            val o = call(Capability.SEARCH, "search", post = "search", body = body)
            return items(o["tracks"], 50)?.mapNotNull(PluginData::track) ?: bad("no tracks")
        }

        suspend fun create(name: String, description: String = ""): Playlist {
            val o = call(Capability.WRITE, "create", post = "create", body = buildJsonObject { put("name", name.take(200)); put("description", description.take(1000)) })
            return PluginData.playlist(o["playlist"]) ?: bad("not a playlist")
        }

        suspend fun add(playlistId: String, trackIds: List<String>) = change("add", playlistId, trackIds)

        suspend fun remove(playlistId: String, trackIds: List<String>) = change("remove", playlistId, trackIds)

        private suspend fun change(what: String, playlistId: String, trackIds: List<String>) {
            trackIds.chunked(100).forEach { chunk ->
                call(Capability.WRITE, what, post = what, body = buildJsonObject {
                    put("playlist", playlistId)
                    put("tracks", buildJsonArray { chunk.forEach { add(JsonPrimitive(it)) } })
                })
            }
        }

        private fun installed(): InstalledPlugin = store.get(id) ?: notInstalled()

        private fun notInstalled(): Nothing = throw PluginCallException(PluginCallException.Kind.NOT_INSTALLED, "not installed")

        private fun page(o: JsonObject): PluginPage {
            val playlist = PluginData.playlist(o["playlist"]) ?: bad("not a playlist")
            // Never a page shorter than the plugin wrote it: a sync that removes would take the missing song for a removed one.
            val tracks = items(o["tracks"], MAX_ITEMS)?.mapIndexed { i, t -> PluginData.track(t) ?: bad("track ${i + 1} of a page cannot be read") } ?: bad("no tracks")
            val next = (o["next"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { n ->
                PluginData.nextUrl(installed().base, n) ?: bad("a next page outside the plugin's address")
            }
            return PluginPage(playlist, tracks, next)
        }

        private fun items(e: JsonElement?, max: Int): List<JsonElement>? {
            val arr = e as? JsonArray ?: return null
            if (arr.size > max) bad("more than $max items")
            return arr
        }

        private fun bad(what: String): Nothing = throw PluginCallException(PluginCallException.Kind.BAD_ANSWER, "unexpected answer: $what")

        /**
         * One call: [get] (path segments under the base) or [absolute] (a checked next-page
         * address) as GET, or a POST of [body] to [post].
         */
        private suspend fun call(need: Capability, name: String, get: List<String>? = null, absolute: String? = null, post: String? = null, body: JsonObject? = null): JsonObject {
            val p = installed()
            val m = p.parsed ?: notInstalled()
            if (!p.enabled || p.delisted) throw PluginCallException(PluginCallException.Kind.OFF, if (p.delisted) "no longer in the plugin list" else "turned off")
            if (!policy.allows(p)) throw PluginCallException(PluginCallException.Kind.OFF, "not in the plugin list")
            if (!p.allows(need)) throw PluginCallException(PluginCallException.Kind.NOT_ALLOWED, "not allowed: ${need.key}")
            val auth = m.auth as? PluginAuth.Key
            val key = auth?.let { store.key(id) ?: throw PluginCallException(PluginCallException.Kind.KEY_MISSING, "the plugin's key is missing") }
            val headers = if (auth != null && key != null) mapOf(auth.header to (auth.scheme?.let { "$it " } ?: "") + key) else emptyMap()
            val url = when {
                absolute != null -> absolute
                get != null -> PluginData.urlOf(p.base, get)
                else -> PluginData.urlOf(p.base, listOf(post!!))
            } ?: bad("address")
            val reach = if (m.web.selfHosted) PluginNet.Reach.HOME else PluginNet.Reach.PUBLIC
            val h = health.getOrPut(id) { Health() }
            if (h.pausedUntil > clock()) throw PluginCallException(PluginCallException.Kind.PAUSED, "paused after repeated failures")
            val started = clock()
            return h.gate.withPermit {
                try {
                    val answer = if (body != null) net.post(url, reach, body.toString(), headers, MAX_ANSWER_BYTES, CALL_TIMEOUT_MS)
                    else net.get(url, reach, headers, MAX_ANSWER_BYTES, CALL_TIMEOUT_MS)
                    if (!answer.ok) {
                        // The plugin's own words, without the user's key should it echo it back.
                        val message = PluginData.errorMessage(answer.text)?.let { t -> if (key != null && key.length >= 4) t.replace(key, "…") else t }
                        throw PluginCallException(PluginCallException.Kind.REFUSED, "HTTP ${answer.code}" + (message?.let { ": $it" } ?: ""), answer.code)
                    }
                    val o = runCatching { StrictJson.parse(answer.text) }.getOrNull() as? JsonObject ?: bad("not a JSON object")
                    h.failures = 0
                    h.answered = true
                    log("plugin $id $name ok ${clock() - started} ms")
                    o
                } catch (e: PluginNet.Failure) {
                    failed(h, name, e.kind.name, started)
                    throw PluginCallException(PluginCallException.Kind.NETWORK, e.message ?: e.kind.name)
                } catch (e: PluginCallException) {
                    // A refusal of the request (4xx: a bad key, an unknown playlist) is the plugin working; the rest counts.
                    if (e.kind != PluginCallException.Kind.REFUSED || e.status >= 500) failed(h, name, e.kind.name, started)
                    else { h.answered = true; log("plugin $id $name HTTP ${e.status} ${clock() - started} ms") }
                    throw e
                }
            }
        }

        private fun failed(h: Health, name: String, what: String, started: Long) {
            h.failures++
            h.answered = false
            if (h.failures >= MAX_FAILURES) {
                h.pausedUntil = clock() + PAUSE_MS
                h.failures = 0
            }
            log("plugin $id $name failed ($what) ${clock() - started} ms")
        }
    }

    companion object {
        const val MAX_CALLS = 4
        const val MAX_FAILURES = 5
        const val PAUSE_MS = 5 * 60 * 1000L
        const val MAX_ANSWER_BYTES = 2_000_000L
        const val CALL_TIMEOUT_MS = 30_000L
        const val MAX_ITEMS = 5_000
        const val MAX_PAGES = 200
        const val MAX_TRACKS = 20_000
    }
}

/** The contract's data, read field by field; an item that is not valid is null, not guessed. */
internal object PluginData {
    private val isrc = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
    private val nextPath = Regex("""[A-Za-z0-9._~-]+(/[A-Za-z0-9._~-]+)*(\?[A-Za-z0-9._~=&%+-]{0,300})?""")

    /** Two invisible characters that words and emoji are written with: kept in titles and names. */
    private val JOINERS = setOf(0x200C, 0x200D)

    /** A text of the answer: a string, without the characters of [PluginManifests.unsafe], trimmed, at most [max] characters. */
    fun text(e: JsonElement?, max: Int): String? {
        val p = e as? JsonPrimitive ?: return null
        if (!p.isString) return null
        val clean = PluginManifests.clean(p.content) { it in JOINERS }.trim()
        return clean.take(max).trim().takeIf { it.isNotEmpty() }
    }

    /** An id, exactly as the plugin wrote it (cleaned, it would name something else); null when it is not usable as it is. */
    private fun id(e: JsonElement?): String? =
        (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.length in 1..200 && it.isNotBlank() && !PluginManifests.hasUnsafe(it) }

    fun playlist(e: JsonElement?): Playlist? {
        val o = e as? JsonObject ?: return null
        val id = id(o["id"]) ?: return null
        val name = text(o["name"], 200) ?: return null
        val count = (o["count"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..1_000_000 }?.toInt() ?: -1
        val owned = (o["owned"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false
        return Playlist(id = id, name = name, trackCount = count, ownedByMe = owned, description = text(o["description"], 1000).orEmpty())
    }

    fun track(e: JsonElement?): Track? {
        val o = e as? JsonObject ?: return null
        val id = id(o["id"]) ?: return null
        val title = text(o["title"], 300) ?: return null
        val artists = (o["artists"] as? JsonArray)?.take(20)?.mapNotNull { text(it, 200) } ?: return null
        val duration = (o["durationMs"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..86_400_000 } ?: 0
        val code = text(o["isrc"], 12)?.uppercase()?.takeIf { isrc.matches(it) }
        val explicit = (o["explicit"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
        return Track(id = id, title = title, artists = artists, album = text(o["album"], 300).orEmpty(), durationMs = duration, isrc = code, explicit = explicit)
    }

    /** An id the plugin gave, as one path segment (it is always followed by `.json`, so never `.` or `..`). */
    fun segment(id: String): String? = id.takeIf { it.length in 1..200 && !PluginManifests.hasUnsafe(it) && it.none { c -> c == '/' || c == '\\' } }

    /** [segments] under [base], each percent-encoded as one segment. */
    fun urlOf(base: String, segments: List<String>): String? {
        val b = base.toHttpUrlOrNull()?.newBuilder() ?: return null
        segments.forEach { b.addPathSegment(it) }
        return b.build().toString()
    }

    /**
     * A next-page path from an answer, as an address: relative, under [base], made of plain path
     * segments (no `..`, no scheme, no fragment), with an optional plain query. Null otherwise.
     */
    fun nextUrl(base: String, next: String): String? {
        if (next.length > 500 || !nextPath.matches(next)) return null
        val path = next.substringBefore('?')
        if (path.split('/').any { it == "." || it == ".." }) return null
        val url = "${base.trimEnd('/')}/$next".toHttpUrlOrNull() ?: return null
        val root = base.toHttpUrlOrNull() ?: return null
        val prefix = root.encodedPath.trimEnd('/') + "/"
        return url.toString().takeIf { url.scheme == root.scheme && url.host == root.host && url.port == root.port && url.encodedPath.startsWith(prefix) }
    }

    /** The message of an error answer (`{"error": {"message"}}`), cleaned and short; null when there is none. */
    fun errorMessage(text: String): String? {
        val o = runCatching { StrictJson.parse(text) }.getOrNull() as? JsonObject ?: return null
        return text((o["error"] as? JsonObject)?.get("message"), 200)
    }
}
