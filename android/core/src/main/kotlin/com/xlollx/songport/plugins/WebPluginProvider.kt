package com.xlollx.songport.plugins

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** A request a plugin's sandbox did not let out ([PluginHttp]). */
class PluginSandboxException(message: String) : IOException(message)

/**
 * The only way Trackhop talks to a web plugin: GET over HTTPS to the hosts its manifest declares,
 * and nowhere else (not even by a redirect, which is refused rather than followed), to a public
 * address (a name of the plugin's that resolves to this machine or the home network is refused), with
 * no cookies, no credentials and no header but Accept and User-Agent, within [CALL_TIMEOUT_S]
 * seconds and [MAX_BYTES] bytes an answer. Requests are logged by host like any other
 * ([Http.hostInterceptor]).
 */
class PluginHttp(private val hosts: Set<String>, private val userAgent: String = "Trackhop") {
    companion object {
        const val MAX_BYTES = 2_000_000L
        const val CALL_TIMEOUT_S = 30L

        /** True for an address on this machine or a private network: never reached for a plugin. */
        fun isPrivate(a: InetAddress): Boolean = a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress ||
            a.isAnyLocalAddress || a.isMulticastAddress || (a is Inet6Address && (a.address[0].toInt() and 0xfe) == 0xfc)

        val PUBLIC_ONLY: Dns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).filterNot(::isPrivate).ifEmpty { throw UnknownHostException("$hostname: only private addresses, refused for a plugin") }
        }

        /** Tests only: their mock plugin server is on this machine, which [PUBLIC_ONLY] refuses. */
        @Volatile internal var dnsForTests: Dns? = null
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        // First, before anything can rewrite it: the address as the plugin's code built it.
        .addInterceptor { chain ->
            val url = chain.request().url
            if (!url.isHttps) throw PluginSandboxException("plugin request refused: ${url.scheme} is not https")
            if (url.host !in hosts) throw PluginSandboxException("plugin request refused: ${url.host} is not one of its declared hosts")
            chain.proceed(chain.request())
        }
        .addInterceptor(Http.hostInterceptor)
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(dnsForTests ?: PUBLIC_ONLY)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS)
        .build()

    /** GET [url] as JSON; throws [PluginSandboxException] when refused, [ProviderException] on a bad answer. */
    suspend fun get(url: HttpUrl, name: String): JsonElement = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", userAgent).build()
        client.newCall(req).execute().use { r ->
            if (r.isRedirect) throw PluginSandboxException("$name: the plugin's server answered with a redirect, which is not followed")
            if (!r.isSuccessful) throw ProviderException("$name: the plugin's server answered HTTP ${r.code}", code = r.code)
            val body = r.body ?: throw ProviderException("$name: empty answer")
            if (body.contentLength() > MAX_BYTES) throw PluginSandboxException("$name: answer larger than $MAX_BYTES bytes")
            val src = body.source()
            if (src.request(MAX_BYTES + 1)) throw PluginSandboxException("$name: answer larger than $MAX_BYTES bytes")
            runCatching { parseJson(src.buffer.readUtf8()) }.getOrElse { throw ProviderException("$name: the plugin's answer is not JSON") }
        }
    }
}

/**
 * A web plugin as a read-only connector (phase 1): its public playlists ([PluginManifests.CATALOG]),
 * a playlist's tracks by id ([PluginManifests.PLAYLISTS_READ]) and song search
 * ([PluginManifests.SEARCH]), each only when declared. No sign-in: nothing of the user's but the
 * songs being looked up ever reaches the plugin, and never a token of any service.
 *
 * Endpoints, relative to the manifest's endpoint (docs/plugins/README.md):
 *  GET /catalog                          {"playlists": [{"id", "name", "trackCount"?, "description"?}]}
 *  GET /playlists/{id}                   {"id", "name", "trackCount"?, "description"?}
 *  GET /playlists/{id}/tracks?offset=N   {"tracks": [{"id", "title", "artists", "album"?, "durationMs"?, "isrc"?}], "next": N2 | null}
 *  GET /search?title=&artists=&album=&durationMs=&isrc=   {"tracks": [...]}
 */
class WebPluginProvider(val manifest: PluginManifest, userAgent: String = "Trackhop") : MusicProvider {
    companion object {
        const val PREFIX = "plugin."
        const val MAX_TRACKS = 10_000
        const val MAX_PAGES = 200
        const val MAX_PLAYLISTS = 500
        const val MAX_RESULTS = 20
        private val ISRC = Regex("^[A-Z]{2}[A-Z0-9]{3}\\d{7}$")

        fun serviceIdOf(pluginId: String) = PREFIX + pluginId
    }

    private val http = PluginHttp(manifest.hosts.toSet(), userAgent)
    private val base: HttpUrl = manifest.endpoint!!.trimEnd('/').toHttpUrl()

    override val serviceId = serviceIdOf(manifest.id)
    override val displayName = manifest.name
    override val brandColor = 0xFF78909C
    override val noteName = "provider_note_plugin"
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 2
    // One listing at a time: the author's server is someone's own, often small.
    override val readGate: String = serviceId
    override val searchesByIsrc: Boolean get() = has(PluginManifests.SEARCH)

    private fun has(capability: String) = capability in manifest.capabilities

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    private fun url(vararg segments: String, query: Map<String, String?> = emptyMap()): HttpUrl = base.newBuilder().apply {
        segments.forEach { addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) }
    }.build()

    private fun text(e: JsonElement?, max: Int): String? = e.str?.trim()?.takeIf { it.isNotEmpty() }?.take(max)

    private fun playlistOf(e: JsonElement?): Playlist? {
        val id = text(e["id"], 200) ?: return null
        // No cover in format 1: an image is loaded outside this sandbox (the app's loader, a cover copied to a
        // target), so a plugin's address there could reach the user's own network.
        return Playlist(id, text(e["name"], 200) ?: id, e["trackCount"].int?.coerceAtLeast(-1) ?: -1, ownedByMe = false,
            description = text(e["description"], 300).orEmpty())
    }

    private fun trackOf(e: JsonElement?): Track? {
        val id = text(e["id"], 200) ?: return null
        val title = text(e["title"], 300) ?: return null
        return Track(
            id = id, title = title,
            artists = e["artists"].arr.mapNotNull { text(it, 200) }.take(10),
            album = text(e["album"], 300).orEmpty(),
            durationMs = e["durationMs"].long?.takeIf { it in 0..86_400_000L } ?: 0,
            isrc = text(e["isrc"], 12)?.uppercase()?.takeIf { ISRC.matches(it) },
        )
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        if (!has(PluginManifests.CATALOG)) return emptyList()
        return http.get(url("catalog"), displayName)["playlists"].arr.asSequence().mapNotNull(::playlistOf).take(MAX_PLAYLISTS).toList()
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        if (!has(PluginManifests.PLAYLISTS_READ)) return super.playlistInfo(ctx, playlistId)
        return runCatching { playlistOf(http.get(url("playlists", playlistId), displayName)) }.getOrNull() ?: super.playlistInfo(ctx, playlistId)
    }

    override fun canRead(ctx: Env, playlistId: String) = has(PluginManifests.PLAYLISTS_READ)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (!has(PluginManifests.PLAYLISTS_READ)) throw ProviderException(ctx.text("error_manage_unsupported", displayName))
        val out = ArrayList<Track>()
        var offset = 0
        for (page in 0 until MAX_PAGES) {
            val j = http.get(url("playlists", playlistId, "tracks", query = mapOf("offset" to offset.toString())), displayName)
            j["tracks"].arr.mapNotNullTo(out, ::trackOf)
            if (out.size >= MAX_TRACKS) return out.take(MAX_TRACKS)
            // Only forward: a "next" that does not move on ends the list rather than looping.
            offset = j["next"].int?.takeIf { it > offset } ?: break
        }
        return out
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (!has(PluginManifests.SEARCH)) return emptyList()
        // The fields of the permission tracks.metadata, and nothing else of the song (no id of another service).
        val q = mapOf(
            "title" to track.title, "artists" to track.artists.joinToString(", ").takeIf { it.isNotEmpty() },
            "album" to track.album.takeIf { it.isNotEmpty() }, "durationMs" to track.durationMs.takeIf { it > 0 }?.toString(),
            "isrc" to track.isrc,
        )
        return http.get(url("search", query = q), displayName)["tracks"].arr.asSequence().mapNotNull(::trackOf).take(MAX_RESULTS).toList()
    }

    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_manage_unsupported", displayName))
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
}
