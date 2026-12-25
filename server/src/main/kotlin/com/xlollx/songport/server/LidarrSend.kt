package com.xlollx.songport.server

import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.obj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MusicBrainz
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/** The small HTTP surface Lidarr needs, injectable so no test needs a Lidarr server. */
fun interface LidarrHttp {
    suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): LidarrHttpResponse

    companion object {
        /**
         * Trackhop's own client, with no redirect followed. OkHttp would follow one with every header but
         * Authorization (the API key would go to whatever host the address leads to), turn a POST or a PUT into
         * a GET (a list as the answer to "add this artist", read as done) and reach addresses the saved one never
         * was (the server's own, which a shared server keeps for its admin). A redirect is an error instead, and
         * says where it leads ([LidarrClient]).
         */
        private val direct: OkHttpClient by lazy { Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

        val Default = LidarrHttp { method, url, headers, body ->
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).apply {
                    headers.forEach { (k, v) -> header(k, v) }
                    method(method, body?.let { Http.jsonBody(it) } ?: if (method == "POST" || method == "PUT" || method == "PATCH") ByteArray(0).toRequestBody(null) else null)
                }.build()
                direct.newCall(request).execute().use { r -> LidarrHttpResponse(r.code, r.body?.string().orEmpty(), r.header("Location")) }
            }
        }
    }
}

/** [location]: where a 3xx answer points (it is never followed). */
data class LidarrHttpResponse(val code: Int, val body: String, val location: String? = null) {
    val ok: Boolean get() = code in 200..299
}

class LidarrException(message: String) : Exception(message)

/**
 * An artist of Lidarr. [ready] is false while Lidarr still sets a newly added artist up (it refreshes
 * the artist and its albums, then applies the options it was added with): its albums are only
 * final, and only ours to change, afterwards.
 */
data class LidarrArtist(
    val id: Int,
    val foreignArtistId: String,
    val name: String = "",
    val monitored: Boolean = true,
    val ready: Boolean = true,
)

data class LidarrAlbum(val id: Int, val foreignAlbumId: String, val title: String, val monitored: Boolean)

/** What a "Test connection" can tell: the version, and the profiles and folder new artists would get. */
data class LidarrCheck(
    val version: String,
    val qualityProfile: String,
    val metadataProfile: String,
    /** Whether that metadata profile lets Singles and EPs in (the default "Standard" does not). */
    val metadataAllowsSingles: Boolean?,
    val rootFolder: String,
)

/**
 * Lidarr API v1. The key is a header only, and is redacted from every error this class creates.
 * [qualityProfile] and [metadataProfile] are a name or an id, [rootFolder] a path: what Lidarr's
 * own pages show; empty means "the first" (or the root folder's own defaults).
 */
class LidarrClient(
    baseUrl: String,
    private val apiKey: String,
    private val http: LidarrHttp = LidarrHttp.Default,
    private val qualityProfile: String? = null,
    private val metadataProfile: String? = null,
    private val rootFolder: String? = null,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    /** How long a newly added artist may take to be set up, all added artists together. */
    private val readyWaitMs: Long = 90_000,
    private val readyPollMs: Long = 5_000,
) {
    private val base = baseUrl.trim().trimEnd('/')

    /** Which Lidarr this is: what Trackhop remembers having sent belongs to one of them. */
    val instance: String get() = base.lowercase()

    data class Defaults(val qualityProfileId: Int, val metadataProfileId: Int, val rootFolderPath: String)

    @Volatile private var defaults: Defaults? = null

    internal fun redact(text: String): String = if (apiKey.isEmpty()) text else text.replace(apiKey, "[redacted]")

    internal fun safeMessage(e: Exception): String = redact(e.message ?: e.javaClass.simpleName)

    /** The address as shown to people: a password typed into it stays out of the messages. */
    private val shown: String get() = redact(base.replace(Regex("//[^/@]*@"), "//"))

    private fun connectionFailure(e: Exception): LidarrException {
        val raw = safeMessage(e)
        val lower = raw.lowercase()
        val reason = when {
            e is SocketTimeoutException || "timed out" in lower || "timeout" in lower ->
                "the connection timed out; check that Lidarr is running and reachable"
            e is ConnectException || "connection refused" in lower ->
                "connection refused; check that Lidarr is running and the address is correct"
            e is UnknownHostException -> "the host name was not found; check the address"
            e is SSLException -> "the secure connection failed; check https:// against http:// and the certificate"
            else -> raw
        }
        return LidarrException("Could not connect to Lidarr at $shown: $reason")
    }

    /** What Lidarr says is wrong with a request (its validation message), short, for the end of an error. */
    private fun detail(body: String): String {
        val json = runCatching { parseJson(body) }.getOrNull() ?: return ""
        val message = (json.arr.firstOrNull() ?: json).let { it["errorMessage"].str ?: it["message"].str }
            ?.replace(Regex("\\s+"), " ")?.trim()?.take(200)?.takeIf { it.isNotEmpty() } ?: return ""
        return ": " + redact(message)
    }

    /**
     * A redirect is never followed (see [LidarrHttp.Default]): the address saved is the one the key goes to. Where it
     * leads is said, without its query (a login page's can hold a token), so the right address can be saved instead.
     */
    private fun redirected(r: LidarrHttpResponse): LidarrException {
        val to = r.location?.substringBefore('#')?.substringBefore('?')?.replace(Regex("//[^/@]*@"), "//")?.trim()?.take(200)
            ?.takeIf { it.isNotEmpty() }?.let { redact(it) }
        return LidarrException("Lidarr's address redirects" + (to?.let { " to $it" } ?: "") + " (HTTP ${r.code}): save the address it leads to instead " +
            "(often https:// for http://, or Lidarr's URL base). Trackhop does not follow redirects: the API key only goes to the address you saved.")
    }

    private suspend fun request(method: String, path: String, body: JsonElement? = null): JsonElement {
        val r = try {
            http.request(
                method, base + path,
                mapOf("X-Api-Key" to apiKey, "Accept" to "application/json", "Content-Type" to "application/json"),
                body?.toString(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw connectionFailure(e)
        }
        when {
            r.code in 300..399 -> throw redirected(r)
            r.code == 401 -> throw LidarrException("Lidarr: wrong API key.")
            r.code == 403 -> throw LidarrException("Lidarr refused the request (HTTP 403): check the API key and any login in front of Lidarr.")
            r.code == 404 && path.startsWith("/api/v1/system") ->
                throw LidarrException("Lidarr did not answer at $shown (HTTP 404): check the address, including Lidarr's URL base if it has one.")
            !r.ok -> throw LidarrException("Lidarr returned HTTP ${r.code} for $method $path${detail(r.body)}.")
        }
        // A PUT or a command may answer with nothing: that is an answer, not a broken one.
        val text = r.body.trim()
        if (text.isEmpty()) return JsonNull
        // The JSON reader is lenient: a web page would pass as a string, so Lidarr's objects and lists are asked for.
        val parsed = if (text.startsWith("{") || text.startsWith("[")) runCatching { parseJson(text) }.getOrNull() else null
        return parsed ?: throw LidarrException("Lidarr answered $method $path with something that is not JSON: check the address (a web page or a login instead of Lidarr?).")
    }

    suspend fun testConnection(): String =
        request("GET", "/api/v1/system/status")["version"].str
            ?: throw LidarrException("Lidarr answered without a version.")

    private class Profile(val id: Int, val name: String, val usable: Boolean, val singles: Boolean?)

    private fun profiles(list: List<JsonElement>): List<Profile> = list.mapNotNull { p ->
        val id = p["id"].int ?: return@mapNotNull null
        val types = p["primaryAlbumTypes"].arr
        fun typeName(t: JsonElement) = (t["albumType"]["name"].str ?: t["albumType"].str).orEmpty()
        Profile(
            id, p["name"].str.orEmpty(),
            // Lidarr's built-in "None" profile (and any profile that allows no primary type) can hold no album at all.
            usable = types.isEmpty() || types.any { it["allowed"].bool == true },
            singles = if (types.isEmpty()) null else types.any { typeName(it).equals("Single", true) && it["allowed"].bool == true },
        )
    }

    private fun choose(kind: String, all: List<Profile>, asked: String?, preferred: Int): Profile {
        val want = asked?.trim().orEmpty()
        if (want.isNotEmpty()) {
            return all.firstOrNull { it.name.equals(want, ignoreCase = true) } ?: all.firstOrNull { it.id.toString() == want }
                ?: throw LidarrException("Lidarr has no $kind profile \"$want\"" +
                    (if (all.isEmpty()) "." else "; it has: ${all.joinToString(", ") { it.name }}."))
        }
        val usable = all.filter { it.usable }
        return usable.firstOrNull { it.id == preferred } ?: usable.firstOrNull() ?: all.firstOrNull()
            ?: throw LidarrException("Lidarr has no $kind profile: add one in Lidarr first.")
    }

    private data class Chosen(val defaults: Defaults, val quality: String, val metadata: String, val singles: Boolean?)

    private suspend fun resolve(): Chosen {
        val folders = request("GET", "/api/v1/rootfolder").arr.filter { !it["path"].str.isNullOrBlank() }
        val asked = rootFolder?.trim().orEmpty()
        val root = if (asked.isNotEmpty()) {
            folders.firstOrNull { it["path"].str!!.trimEnd('/', '\\').equals(asked.trimEnd('/', '\\'), ignoreCase = true) }
                ?: throw LidarrException("Lidarr has no root folder \"$asked\"" +
                    (if (folders.isEmpty()) "." else "; it has: ${folders.joinToString(", ") { it["path"].str.orEmpty() }}."))
        } else {
            folders.firstOrNull() ?: throw LidarrException("Lidarr has no root folder: add one in Lidarr (Settings › Media Management).")
        }
        val quality = choose("quality", profiles(request("GET", "/api/v1/qualityprofile").arr), qualityProfile, root["defaultQualityProfileId"].int ?: 0)
        val metadata = choose("metadata", profiles(request("GET", "/api/v1/metadataprofile").arr), metadataProfile, root["defaultMetadataProfileId"].int ?: 0)
        return Chosen(Defaults(quality.id, metadata.id, root["path"].str!!), quality.name, metadata.name, metadata.singles)
    }

    private suspend fun defaults(): Defaults = defaults ?: resolve().defaults.also { defaults = it }

    /** The version and what new artists would get: the page's and the API's "Test connection". */
    suspend fun check(): LidarrCheck {
        val version = testConnection()
        val c = resolve()
        defaults = c.defaults
        return LidarrCheck(version, c.quality, c.metadata, c.singles, c.defaults.rootFolderPath)
    }

    suspend fun artists(): List<LidarrArtist> = request("GET", "/api/v1/artist").arr.mapNotNull(::artistOf)

    suspend fun artist(id: Int): LidarrArtist? = artistOf(request("GET", "/api/v1/artist/$id"))

    private fun artistOf(json: JsonElement): LidarrArtist? {
        val id = json["id"].int ?: return null
        val mbid = json["foreignArtistId"].str ?: return null
        // addOptions is there from the moment an artist is added until Lidarr has set it up (see addArtist).
        val ready = json["addOptions"].let { it == null || it is JsonNull }
        return LidarrArtist(id, mbid, json["artistName"].str.orEmpty(), json["monitored"].bool != false, ready)
    }

    /** What Lidarr's own search says the MusicBrainz artist [mbid] is, ready to be added. */
    suspend fun lookupArtist(mbid: String): JsonObject {
        val found = request("GET", "/api/v1/artist/lookup?term=" + Http.enc("lidarr:$mbid")).arr
        // "lidarr:<id>" answers that one artist; a MusicBrainz id that was merged into another comes back as the other.
        return (found.firstOrNull { it["foreignArtistId"].str?.equals(mbid, ignoreCase = true) == true } ?: found.singleOrNull())?.obj
            ?: throw LidarrException("Lidarr could not find MusicBrainz artist $mbid.")
    }

    /**
     * Adds the artist and none of its albums, and watches it, so a song's album can be searched. Not
     * `monitor: "none"`: Lidarr then unmonitors the artist itself (the albums we monitor would never be
     * looked for again once the first search finds nothing) and, when its set-up ends, unmonitors every
     * album, our own included. With no `monitor`, Lidarr's set-up leaves the albums as they are, and
     * `monitorNewItems: "none"` makes the albums it finds unmonitored; the callers wait for the
     * set-up to end ([waitUntilReady]) before they monitor anything.
     */
    suspend fun addArtist(lookup: JsonObject): LidarrArtist {
        val d = defaults()
        val body = JsonObject(lookup.toMap() + mapOf(
            "qualityProfileId" to JsonPrimitive(d.qualityProfileId),
            "metadataProfileId" to JsonPrimitive(d.metadataProfileId),
            "rootFolderPath" to JsonPrimitive(d.rootFolderPath),
            "monitored" to JsonPrimitive(true),
            "monitorNewItems" to JsonPrimitive("none"),
            "addOptions" to buildJsonObject { put("searchForMissingAlbums", false) },
        ))
        val added = request("POST", "/api/v1/artist", body).obj
        val id = added?.get("id").int
            ?: throw LidarrException("Lidarr added the artist but returned no artist id.")
        return LidarrArtist(id, added?.get("foreignArtistId").str ?: lookup["foreignArtistId"].str.orEmpty(),
            added?.get("artistName").str ?: lookup["artistName"].str.orEmpty(), monitored = true, ready = false)
    }

    /**
     * Waits until Lidarr has set up every artist of [ids] (refreshed it, and finished the options it was
     * added with), one shared wait for all of them: the ids that are ready by then. A newly added artist is
     * refreshed in the background, which takes seconds.
     */
    suspend fun waitUntilReady(ids: Collection<Int>): Set<Int> {
        val waiting = LinkedHashSet(ids)
        val ready = LinkedHashSet<Int>()
        var waited = 0L
        while (true) {
            val it = waiting.iterator()
            while (it.hasNext()) {
                val id = it.next()
                if (artist(id)?.ready == true) {
                    ready += id
                    it.remove()
                }
            }
            if (waiting.isEmpty() || waited >= readyWaitMs) return ready
            val pause = readyPollMs.coerceAtLeast(1L).coerceAtMost(readyWaitMs - waited)
            sleep(pause)
            waited += pause
        }
    }

    suspend fun albums(artistId: Int): List<LidarrAlbum> =
        request("GET", "/api/v1/album?artistId=$artistId").arr.mapNotNull {
            val id = it["id"].int ?: return@mapNotNull null
            LidarrAlbum(id, it["foreignAlbumId"].str.orEmpty(), it["title"].str.orEmpty(), it["monitored"].bool == true)
        }

    suspend fun monitorAlbums(ids: Collection<Int>, monitored: Boolean = true) {
        if (ids.isEmpty()) return
        request("PUT", "/api/v1/album/monitor", buildJsonObject {
            put("albumIds", JsonArray(ids.map { JsonPrimitive(it) }))
            put("monitored", monitored)
        })
    }

    suspend fun searchAlbums(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        val started = request("POST", "/api/v1/command", buildJsonObject {
            put("name", "AlbumSearch")
            put("albumIds", JsonArray(ids.map { JsonPrimitive(it) }))
        })
        // The created command comes back as an object. A list is the commands' list: the request was turned into a GET (a redirect).
        if (started is JsonArray) throw LidarrException("Lidarr did not take the search: check that the address is the one Lidarr answers on, without a redirect.")
    }
}

/** Server-only: the Android app never contains this artist-to-album send feature. */
object LidarrSend {
    /** MusicBrainz' artist of compilations: never an artist to add, and never the owner of "the album of a song". */
    private const val VARIOUS_ARTISTS = "89ad4ac3-39f7-470e-963a-56509c546377"
    private const val MAX_CANDIDATES = 8
    /** After this many failed MusicBrainz lookups in a row the rest waits for another run. */
    private const val MAX_FAILURES = 3

    data class ReleaseGroup(
        val id: String,
        val title: String,
        val primaryType: String,
        val firstReleaseDate: String = "",
        val artistMbid: String? = null,
        /** Compilation, Live, Soundtrack, Remix... MusicBrainz' secondary types: what makes an album not the studio one. */
        val secondaryTypes: List<String> = emptyList(),
    ) {
        val isSingle: Boolean get() = primaryType.equals("Single", true) || primaryType.equals("EP", true)
        val isAlbum: Boolean get() = primaryType.equals("Album", true)
    }

    data class Recording(
        val id: String,
        val title: String,
        val artistMbids: List<String> = emptyList(),
        val artistNames: List<String> = emptyList(),
        val durationMs: Long = 0,
        val releaseGroups: List<ReleaseGroup> = emptyList(),
        /** Found by its id or its ISRC: the very recording, whatever its title is written like. */
        val exact: Boolean = false,
    )

    /**
     * The song's releases, best first: [candidates] are one artist's release groups in the order Lidarr's
     * list is tried (a Single/EP, the album the source names, the studio albums, then the rest), so a song
     * whose single Lidarr does not have still finds its album.
     */
    data class SongPlan(val want: Wanted.Want, val artistMbid: String, val candidates: List<ReleaseGroup>) {
        val releaseGroup: ReleaseGroup get() = candidates.first()
    }

    data class Plan(
        val songs: List<SongPlan> = emptyList(),
        /** MusicBrainz was asked and knows no album or single of the song. */
        val unmatched: List<Wanted.Want> = emptyList(),
        /** Not asked yet: the time was up, or MusicBrainz did not answer. A later run asks. */
        val deferred: List<Wanted.Want> = emptyList(),
        val errors: List<Issue> = emptyList(),
    )

    data class Issue(val subject: String, val message: String)

    enum class Status(val key: String) {
        /** Dry run: this is what would be sent. */
        PLANNED("planned"),
        /** The album is monitored in Lidarr now and searched. */
        MONITORED("monitored"),
        /** The album was monitored in Lidarr already: left alone. */
        ALREADY("already"),
        /** Lidarr does not have the song's album (its metadata profile leaves it out, or it is not refreshed). */
        UNAVAILABLE("unavailable"),
        /** MusicBrainz knows no album or single of the song. */
        UNMATCHED("unmatched"),
        /** Not done yet: a later run does it. */
        DEFERRED("deferred"),
        FAILED("failed"),
    }

    data class SongResult(
        val want: Wanted.Want,
        val status: Status,
        val artistMbid: String? = null,
        val release: ReleaseGroup? = null,
        val albumId: Int? = null,
        val message: String? = null,
    )

    data class Added(val mbid: String, val name: String)

    data class Result(
        val plan: Plan,
        val songs: List<SongResult> = emptyList(),
        val addedArtists: List<Added> = emptyList(),
        val albumsMonitored: List<Int> = emptyList(),
        val albumsAlreadyMonitored: List<Int> = emptyList(),
        val albumsSearched: List<Int> = emptyList(),
        val errors: List<Issue> = plan.errors,
        /** Things worth knowing that are not errors. */
        val notes: List<String> = emptyList(),
        val dryRun: Boolean = false,
        /** The songs left out because only Spotify playlists have them ([onlyFromSpotify]): never looked up, never sent. */
        val leftOut: Int = 0,
    ) {
        /** What [leftOut] says, one line; null when none was left out. */
        val leftOutLine: String? get() = leftOutLine(leftOut)
        private fun wantsWith(status: Status) = songs.filter { it.status == status }.map { it.want }
        val unmatched: List<Wanted.Want> get() = wantsWith(Status.UNMATCHED)
        val unavailable: List<Wanted.Want> get() = wantsWith(Status.UNAVAILABLE)
        val deferred: List<Wanted.Want> get() = wantsWith(Status.DEFERRED)
        val failed: List<Wanted.Want> get() = wantsWith(Status.FAILED)
    }

    private const val CACHE = "lidarr_musicbrainz_release_plans"
    private const val SENT = "lidarr_sent_albums"
    private const val POSITIVE_TTL = 180L * 24 * 3_600_000
    private const val NEGATIVE_TTL = 30L * 24 * 3_600_000
    private const val MAX_CACHE = 20_000
    /** What is kept of a full memory, the newest answers: room for the next ones before it is full again. */
    private const val KEEP_CACHE = 15_000
    /** New answers are written this many at a time (one a second at most): the file is written whole, and can be some MB. */
    private const val WRITE_EVERY = 25

    /** Spotify's routes (its API, its web sign-in, the Bridge), as a sync names its source (provider id, maybe "@2"). */
    private val SPOTIFY = setOf("spotify", "spotify_web", "spotify_bridge")

    /**
     * Whether only Spotify playlists have [want]: every sync that misses it reads a Spotify playlist. Such a
     * song is never sent to Lidarr, by hand or after a sync: Spotify's data does not drive getting music
     * elsewhere. A song another source has too is sent as any other.
     */
    fun onlyFromSpotify(want: Wanted.Want): Boolean =
        want.syncs.isNotEmpty() && want.syncs.all { it.source.substringBefore('@').trim().lowercase() in SPOTIFY }

    /** The line that says [n] songs were left out ([onlyFromSpotify]); null for none. */
    fun leftOutLine(n: Int): String? = when {
        n <= 0 -> null
        else -> Texts.plural("web_lidarr_left_out", n, n)
    }

    private fun sameRecording(want: Wanted.Want, recording: Recording): Boolean {
        if (recording.exact) return true
        if (want.recordingMbid != null && want.recordingMbid.equals(recording.id, ignoreCase = true)) return true
        if (Matcher.normalizeTitle(want.title) != Matcher.normalizeTitle(recording.title)) return false
        if (want.artistMbids.isNotEmpty() && recording.artistMbids.isNotEmpty()) {
            val wanted = want.artistMbids.map { it.lowercase() }.toSet()
            return recording.artistMbids.any { it.lowercase() in wanted }
        }
        if (recording.artistNames.isEmpty() || want.artists.isEmpty()) return true
        val wanted = (want.artists + want.artists.mapNotNull { Matcher.primaryArtist(it) })
            .map { Matcher.normalizeArtist(it) }.filter { it.isNotEmpty() }.toSet()
        return recording.artistNames.any { Matcher.normalizeArtist(it) in wanted }
    }

    /**
     * Pure release choice, as an ordered list: a Single/EP first (the earliest), then the album the
     * source names, then the studio albums (no secondary type), then whatever else holds the song
     * (live, compilation...), each by date. Compilations of "Various Artists" are left out: Lidarr
     * must never be given that artist for a song. Everything is the first one's artist's.
     */
    fun chooseRelease(want: Wanted.Want, recordings: List<Recording>): SongPlan? {
        val seen = HashSet<String>()
        val found = ArrayList<Pair<ReleaseGroup, String>>()
        for (recording in recordings) {
            if (!sameRecording(want, recording)) continue
            for (group in recording.releaseGroups) {
                if (!group.isSingle && !group.isAlbum) continue
                val artist = (group.artistMbid?.takeIf { it.isNotBlank() } ?: recording.artistMbids.firstOrNull() ?: want.artistMbids.firstOrNull())
                    ?.lowercase() ?: continue
                if (artist == VARIOUS_ARTISTS) continue
                if (seen.add(group.id.lowercase())) found += group to artist
            }
        }
        if (found.isEmpty()) return null
        val named = Matcher.normalizeAlbum(want.album)
        fun rank(g: ReleaseGroup) = when {
            g.isSingle && g.secondaryTypes.isEmpty() -> 0
            g.isAlbum && named.isNotEmpty() && Matcher.normalizeAlbum(g.title) == named -> 1
            g.isAlbum && g.secondaryTypes.isEmpty() -> 2
            else -> 3
        }
        val ordered = found.sortedWith(compareBy(
            { rank(it.first) }, { it.first.firstReleaseDate.ifBlank { "9999-99-99" } }, { it.first.title.lowercase() }, { it.first.id },
        ))
        val artist = ordered.first().second
        return SongPlan(want, artist, ordered.filter { it.second == artist }.map { it.first }.take(MAX_CANDIDATES))
    }

    private fun cacheKey(want: Wanted.Want): String = listOf(
        "v2", want.recordingMbid.orEmpty(), want.isrc.orEmpty().uppercase(), want.artistMbids.joinToString(","),
        Matcher.normalizeArtist(want.artists.joinToString(" ")), Matcher.normalizeTitle(want.title),
        Matcher.normalizeAlbum(want.album), want.durationMs.toString(),
    ).joinToString("|")

    private class Cached(val artist: String?, val candidates: List<ReleaseGroup>)

    private fun groupFrom(json: JsonElement?): ReleaseGroup? {
        val id = json["id"].str ?: return null
        return ReleaseGroup(
            id, json["title"].str.orEmpty(), json["primaryType"].str.orEmpty(),
            json["firstReleaseDate"].str.orEmpty(), json["artistMbid"].str,
            json["secondaryTypes"].arr.mapNotNull { it.str },
        )
    }

    private fun groupJson(group: ReleaseGroup): JsonObject = buildJsonObject {
        put("id", group.id)
        put("title", group.title)
        put("primaryType", group.primaryType)
        put("firstReleaseDate", group.firstReleaseDate)
        group.artistMbid?.let { put("artistMbid", it) }
        put("secondaryTypes", buildJsonArray { group.secondaryTypes.forEach { add(JsonPrimitive(it)) } })
    }

    /** MusicBrainz's answers as one [plan] reads and adds to them: the new ones reach the disk in groups ([flush]). */
    private class PlanCache(private val env: Env) {
        private val kv = env.keyValues(CACHE)
        private val fresh = LinkedHashMap<String, String>()

        operator fun get(key: String): String? = fresh[key] ?: kv[key]

        operator fun set(key: String, value: String) {
            fresh[key] = value
            if (fresh.size >= WRITE_EVERY) flush()
        }

        /** Not written (a full disk): the log says it, and those songs are looked up again another time. */
        fun flush() {
            if (fresh.isEmpty()) return
            runCatching {
                (kv as? JsonKeyValues)?.update { trimmed(it + fresh) } ?: fresh.forEach { (k, v) -> kv[k] = v }
            }.onFailure { env.log("lidarr", "MusicBrainz's answers could not be saved: ${it.message ?: it.javaClass.simpleName}") }
            fresh.clear()
        }
    }

    /** [all], or its [KEEP_CACHE] newest answers when they are more than [MAX_CACHE]. */
    private fun trimmed(all: Map<String, String>): Map<String, String> = if (all.size <= MAX_CACHE) all else
        all.entries.map { e -> e to (runCatching { parseJson(e.value)["at"].long }.getOrNull() ?: 0L) }
            .sortedByDescending { it.second }.take(KEEP_CACHE).associate { it.first.key to it.first.value }

    private fun readCached(cache: PlanCache, key: String, now: Long): Cached? {
        val saved = cache[key] ?: return null
        val json = runCatching { parseJson(saved) }.getOrNull() ?: return null
        val at = json["at"].long ?: return null
        val candidates = json["candidates"].arr.mapNotNull(::groupFrom)
        if (now - at >= (if (candidates.isEmpty()) NEGATIVE_TTL else POSITIVE_TTL)) return null
        val artist = json["artist"].str
        if (candidates.isNotEmpty() && artist == null) return null
        return Cached(artist, candidates)
    }

    private fun writeCached(cache: PlanCache, key: String, at: Long, match: SongPlan?) {
        cache[key] = buildJsonObject {
            put("at", at)
            if (match != null) {
                put("artist", match.artistMbid)
                put("candidates", buildJsonArray { match.candidates.forEach { add(groupJson(it)) } })
            }
        }.toString()
    }

    /**
     * Resolves only uncached songs, remembers positive and negative answers, and stops starting lookups at
     * the budget, or when MusicBrainz answers nothing three times in a row: those songs are "deferred" for a
     * later run, with one note, not one error each.
     */
    suspend fun plan(
        env: Env,
        wants: List<Wanted.Want>,
        budgetMs: Long = 60_000,
        now: () -> Long = { System.currentTimeMillis() },
        lookup: suspend (Wanted.Want) -> List<Recording> = MusicBrainzReleaseLookup()::lookup,
    ): Plan {
        val cache = PlanCache(env)
        val until = now() + budgetMs.coerceAtLeast(0)
        val songs = ArrayList<SongPlan>()
        val unmatched = ArrayList<Wanted.Want>()
        val deferred = ArrayList<Wanted.Want>()
        val errors = ArrayList<Issue>()
        var failures = 0
        try {
            for (want in wants) {
                val key = cacheKey(want)
                val cached = readCached(cache, key, now())
                if (cached != null) {
                    if (cached.candidates.isEmpty() || cached.artist == null) unmatched += want
                    else songs += SongPlan(want, cached.artist, cached.candidates)
                    continue
                }
                if (failures >= MAX_FAILURES || now() >= until) {
                    deferred += want
                    continue
                }
                try {
                    val match = chooseRelease(want, lookup(want))
                    failures = 0
                    writeCached(cache, key, now(), match)
                    if (match == null) unmatched += want else songs += match
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures++
                    deferred += want
                    errors += Issue(want.toString(), e.message ?: Texts.t("web_lidarr_mb_failed"))
                }
            }
        } finally {
            // Stopped half way too: what was found is not looked up again.
            cache.flush()
        }
        if (deferred.isNotEmpty()) {
            errors += Issue("musicbrainz", Texts.t("web_lidarr_not_looked_up", deferred.size))
        }
        return Plan(songs, unmatched, deferred, errors)
    }

    // ------------------------------------------------------------------ what was sent

    /** One send at a time per person: the page, the API and the automatic send share the monitor and the memory. */
    private val locks = ConcurrentHashMap<String, Mutex>()
    private fun lock(env: Env): Mutex = locks.computeIfAbsent(env.dataDir.absolutePath) { Mutex() }

    private sealed interface Sent {
        /** The album is monitored and searched: nothing is left to do. */
        data class Done(val albumId: Int) : Sent
        /** The album is monitored, its search did not start: the next run searches it. */
        data class Search(val albumId: Int) : Sent
    }

    /**
     * What was sent, by want id: the album id, plus ":search" while its search is still to do. It belongs
     * to one Lidarr ([instance]): another address starts afresh. A dry run only reads, and reads nothing
     * from another Lidarr's memory.
     */
    private class Memory(private val kv: KeyValues, instance: String, write: Boolean) {
        private val same = kv[INSTANCE] == instance

        init {
            if (!same && write) {
                kv.clear()
                kv[INSTANCE] = instance
            }
        }

        fun get(id: String): Sent? {
            if (!same) return null
            val saved = kv[id] ?: return null
            val albumId = saved.substringBefore(':').toIntOrNull() ?: return null
            return if (saved.endsWith(":search")) Sent.Search(albumId) else Sent.Done(albumId)
        }

        fun search(id: String, albumId: Int) { kv[id] = "$albumId:search" }
        fun done(id: String, albumId: Int) { kv[id] = albumId.toString() }

        companion object {
            const val INSTANCE = "@instance"
        }
    }

    // ------------------------------------------------------------------ sending

    private class Match(val song: SongPlan, val release: ReleaseGroup, val album: LidarrAlbum, val fresh: Boolean)

    /**
     * Sends only new wants unless [research] is set, and never the ones only Spotify playlists have
     * ([onlyFromSpotify]: counted in [Result.leftOut], not looked up). One monitor request and one AlbumSearch cover the whole
     * run. An artist is added only when Lidarr does not have it, and then with none of its albums; an
     * artist that is there is never changed, only its albums. A dry run asks MusicBrainz (and remembers it)
     * and touches nothing, in Lidarr or in the memory of what was sent.
     */
    suspend fun send(
        env: Env,
        wants: List<Wanted.Want>,
        client: LidarrClient,
        dryRun: Boolean = false,
        research: Boolean = false,
        budgetMs: Long = 60_000,
        now: () -> Long = { System.currentTimeMillis() },
        log: (String) -> Unit = { env.log("lidarr", it) },
        lookup: suspend (Wanted.Want) -> List<Recording> = MusicBrainzReleaseLookup()::lookup,
    ): Result =
        if (dryRun) sendNow(env, wants, client, true, research, budgetMs, now, log, lookup)
        else lock(env).withLock { sendNow(env, wants, client, false, research, budgetMs, now, log, lookup) }

    private suspend fun sendNow(
        env: Env, wants: List<Wanted.Want>, client: LidarrClient, dryRun: Boolean, research: Boolean,
        budgetMs: Long, now: () -> Long, log: (String) -> Unit, lookup: suspend (Wanted.Want) -> List<Recording>,
    ): Result {
        val memory = Memory(env.keyValues(SENT), client.instance, write = !dryRun)
        val (spotifyOnly, sendable) = wants.partition(::onlyFromSpotify)
        val todo = sendable.filter { research || memory.get(it.id) !is Sent.Done }
        val plan = plan(env, todo, budgetMs, now, lookup)
        val results = ArrayList<SongResult>()
        plan.unmatched.forEach { results += SongResult(it, Status.UNMATCHED, message = Texts.t("web_lidarr_mb_no_album")) }
        plan.deferred.forEach { results += SongResult(it, Status.DEFERRED, message = Texts.t("web_lidarr_not_yet")) }

        fun finish(sent: Result): Result {
            val result = sent.copy(leftOut = spotifyOnly.size)
            result.errors.forEach { log(client.redact("${it.subject}: ${it.message}")) }
            val count = { s: Status -> result.songs.count { it.status == s } }
            log("planned ${result.plan.songs.size} songs; added ${result.addedArtists.size} artists; " +
                "monitored ${result.albumsMonitored.size} albums; searched ${result.albumsSearched.size} albums; " +
                "${count(Status.UNMATCHED) + count(Status.UNAVAILABLE) + count(Status.DEFERRED) + count(Status.FAILED)} songs left" +
                (if (result.leftOut > 0) "; ${result.leftOut} only in Spotify playlists, left out" else "") +
                if (dryRun) " (dry run)" else "")
            return result
        }
        if (dryRun) {
            plan.songs.forEach { results += SongResult(it.want, Status.PLANNED, it.artistMbid, it.releaseGroup) }
            return finish(Result(plan, results, dryRun = true))
        }
        if (plan.songs.isEmpty()) return finish(Result(plan, results))

        val out = Execution(results)
        try {
            execute(plan, client, memory, research, out)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Whatever the Lidarr calls leave undecided is reported as failed: nothing is remembered for it.
            val message = client.safeMessage(e)
            out.issues += Issue("lidarr", message)
            val decided = out.results.map { it.want.id }.toSet()
            plan.songs.filter { it.want.id !in decided }.forEach { out.results += SongResult(it.want, Status.FAILED, it.artistMbid, it.releaseGroup, message = message) }
        }
        return finish(Result(
            plan, out.results, out.added, out.monitored.toList(), out.already.toList(), out.searched.toList(),
            plan.errors + out.issues, out.notes,
        ))
    }

    private class Execution(val results: ArrayList<SongResult>) {
        val added = ArrayList<Added>()
        val issues = ArrayList<Issue>()
        val notes = ArrayList<String>()
        val monitored = LinkedHashSet<Int>()
        val already = LinkedHashSet<Int>()
        val searched = LinkedHashSet<Int>()
    }

    private class Target(val artist: LidarrArtist, val fresh: Boolean, val songs: List<SongPlan>)

    private suspend fun execute(plan: Plan, client: LidarrClient, memory: Memory, research: Boolean, out: Execution) {
        fun skip(songs: List<SongPlan>, status: Status, message: String) {
            songs.forEach { out.results += SongResult(it.want, status, it.artistMbid, it.releaseGroup, message = message) }
        }
        fun failed(songs: List<SongPlan>, subject: String, e: Exception) {
            val message = client.safeMessage(e)
            out.issues += Issue(subject, message)
            skip(songs, Status.FAILED, message)
        }

        val existing = try {
            client.artists().associateBy { it.foreignArtistId.lowercase() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(plan.songs, "lidarr", e)
            return
        }

        // 1. The artists: added when Lidarr does not have them, with none of their albums.
        val targets = ArrayList<Target>()
        for ((mbid, songs) in plan.songs.groupBy { it.artistMbid }) {
            try {
                val old = existing[mbid.lowercase()]
                if (old != null) {
                    targets += Target(old, false, songs)
                    continue
                }
                val lookup = client.lookupArtist(mbid)
                val merged = lookup["foreignArtistId"].str?.lowercase()?.let { existing[it] }
                if (merged != null) {
                    targets += Target(merged, false, songs)
                } else {
                    val artist = client.addArtist(lookup)
                    out.added += Added(mbid, artist.name.ifBlank { mbid })
                    targets += Target(artist, true, songs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(songs, songs.first().want.artistLine.ifBlank { mbid }, e)
            }
        }

        // 2. Lidarr sets a new artist up in the background; one wait for all of them. What it is not done with
        //    is left for a later run: monitoring before it ends would be undone by it.
        val waiting = targets.filter { it.fresh || !it.artist.ready }.map { it.artist.id }
        val ready = if (waiting.isEmpty()) emptySet() else client.waitUntilReady(waiting)

        // 3. Which album of Lidarr is each song's.
        val matches = ArrayList<Match>()
        val unwanted = LinkedHashSet<Int>()
        for (t in targets) {
            val name = t.artist.name.ifBlank { t.artist.foreignArtistId }
            if (t.artist.id in waiting && t.artist.id !in ready) {
                skip(t.songs, Status.DEFERRED, Texts.t("web_lidarr_setting_up", name))
                continue
            }
            val albums = try {
                client.albums(t.artist.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(t.songs, name, e)
                continue
            }
            if (albums.isEmpty()) {
                skip(t.songs, Status.DEFERRED, Texts.t("web_lidarr_no_albums", name))
                continue
            }
            val mine = ArrayList<Int>()
            for (song in t.songs) {
                val pick = song.candidates.firstNotNullOfOrNull { c ->
                    albums.firstOrNull { it.foreignAlbumId.equals(c.id, ignoreCase = true) }?.let { c to it }
                }
                if (pick == null) {
                    out.results += SongResult(song.want, Status.UNAVAILABLE, song.artistMbid, song.releaseGroup,
                        message = Texts.t("web_lidarr_not_there", name))
                } else {
                    matches += Match(song, pick.first, pick.second, t.fresh)
                    mine += pick.second.id
                }
            }
            // An artist added now has only the albums we monitor. An older Lidarr, which does not know
            // monitorNewItems, would have monitored all of them: those are not ours to leave monitored.
            if (t.fresh) albums.filter { it.monitored && it.id !in mine }.forEach { unwanted += it.id }
            if (!t.fresh && !t.artist.monitored) {
                out.notes += Texts.t("web_lidarr_left_unmonitored", name)
            }
        }

        // 4. What changes in Lidarr: only these albums.
        val monitor = LinkedHashSet<Int>()
        val search = LinkedHashSet<Int>()
        for (m in matches) {
            val id = m.album.id
            if (!m.album.monitored) {
                monitor += id
                search += id
            } else if (m.fresh) {
                search += id
            } else {
                out.already += id
                if (research || memory.get(m.song.want.id) is Sent.Search) search += id
            }
        }
        if (unwanted.isNotEmpty()) {
            try {
                client.monitorAlbums(unwanted, monitored = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                out.issues += Issue("lidarr", Texts.t("web_lidarr_unmonitor_failed", client.safeMessage(e)))
            }
        }
        fun record(m: Match, status: Status, message: String? = null) {
            out.results += SongResult(m.song.want, status, m.song.artistMbid, m.release, m.album.id, message)
        }
        if (monitor.isNotEmpty()) {
            try {
                client.monitorAlbums(monitor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = client.safeMessage(e)
                out.issues += Issue("lidarr", message)
                matches.forEach { record(it, Status.FAILED, message) }
                return
            }
            out.monitored += monitor
            matches.filter { it.album.id in monitor }.forEach { memory.search(it.song.want.id, it.album.id) }
        }
        if (search.isNotEmpty()) {
            try {
                client.searchAlbums(search)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = client.safeMessage(e)
                out.issues += Issue("lidarr", message)
                matches.forEach {
                    when {
                        it.album.id in monitor -> record(it, Status.MONITORED, Texts.t("web_lidarr_search_not_started"))
                        it.album.id in search -> record(it, Status.FAILED, message)
                        else -> record(it, Status.ALREADY)
                    }
                }
                return
            }
            out.searched += search
        }
        for (m in matches) {
            memory.done(m.song.want.id, m.album.id)
            when {
                m.album.id in monitor -> record(m, Status.MONITORED)
                m.album.id in search && !m.fresh -> record(m, Status.ALREADY, Texts.t("web_lidarr_searched_again"))
                m.album.id in search -> record(m, Status.MONITORED)
                else -> record(m, Status.ALREADY)
            }
        }
    }
}

/**
 * MusicBrainz recording lookup, paced by the core's process-wide limiter ([MusicBrainz.get]). One search
 * (`rid:` or `isrc:`) answers with the recording and every release it is on, release groups and their
 * types included: no request per release. A song without an id, or whose ISRC MusicBrainz lacks, is
 * searched by title and artist, and then only a recording of about the same length is taken.
 */
internal class MusicBrainzReleaseLookup(private val fetch: suspend (String) -> String? = { MusicBrainz.get(it) }) {
    private class Unavailable(message: String) : Exception(message)
    private val isrcPattern = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

    private fun escape(value: String): String = value.trim().replace("\\", "\\\\").replace("\"", "\\\"")

    private fun credits(json: JsonElement?): Pair<List<String>, List<String>> {
        val ids = json.arr.mapNotNull { MusicBrainz.mbid(it["artist"]["id"].str) }.distinct()
        val names = json.arr.mapNotNull { it["name"].str ?: it["artist"]["name"].str }.distinct()
        return ids to names
    }

    private fun recording(json: JsonElement, exact: Boolean): LidarrSend.Recording? {
        val id = MusicBrainz.mbid(json["id"].str) ?: return null
        val (artistIds, artistNames) = credits(json["artist-credit"])
        val groups = LinkedHashMap<String, LidarrSend.ReleaseGroup>()
        for (release in json["releases"].arr) {
            // A bootleg or a pseudo-release is not an album to buy.
            if (release["status"].str.let { it.equals("Bootleg", true) || it.equals("Pseudo-Release", true) }) continue
            val group = release["release-group"]
            val groupId = MusicBrainz.mbid(group["id"].str) ?: continue
            val (groupArtists) = credits(group["artist-credit"].takeUnless { it.arr.isEmpty() } ?: release["artist-credit"])
            // The first release is not always the oldest: a group's date is the earliest of its releases.
            val date = listOfNotNull(group["first-release-date"].str, release["date"].str).filter { it.isNotBlank() }.minOrNull().orEmpty()
            val old = groups[groupId]
            groups[groupId] = LidarrSend.ReleaseGroup(
                id = groupId,
                title = old?.title ?: group["title"].str ?: release["title"].str.orEmpty(),
                primaryType = old?.primaryType ?: group["primary-type"].str.orEmpty(),
                firstReleaseDate = listOfNotNull(old?.firstReleaseDate, date).filter { it.isNotBlank() }.minOrNull().orEmpty(),
                artistMbid = old?.artistMbid ?: groupArtists.firstOrNull() ?: artistIds.firstOrNull(),
                secondaryTypes = old?.secondaryTypes ?: group["secondary-types"].arr.mapNotNull { it.str },
            )
        }
        return LidarrSend.Recording(
            id = id,
            title = json["title"].str.orEmpty(),
            artistMbids = artistIds,
            artistNames = artistNames,
            durationMs = json["length"].long ?: 0,
            releaseGroups = groups.values.toList(),
            exact = exact,
        )
    }

    private suspend fun search(query: String, exact: Boolean): List<LidarrSend.Recording> {
        val path = "recording?" + Http.query(mapOf("query" to query, "fmt" to "json", "limit" to "10"))
        val body = fetch(path) ?: throw Unavailable("MusicBrainz did not answer; try again later.")
        // A page that is not MusicBrainz' answer (a captive portal) must not read as "no recording".
        val list = runCatching { parseJson(body).obj?.get("recordings") as? JsonArray }.getOrNull()
            ?: throw Unavailable("MusicBrainz returned an unreadable answer; try again later.")
        return list.mapNotNull { recording(it, exact) }
    }

    suspend fun lookup(want: Wanted.Want): List<LidarrSend.Recording> {
        MusicBrainz.mbid(want.recordingMbid)?.let { id ->
            val found = search("rid:$id", exact = true)
            if (found.isNotEmpty()) return found
        }
        want.isrc?.trim()?.uppercase()?.replace("-", "")?.takeIf { isrcPattern.matches(it) }?.let { isrc ->
            val found = search("isrc:$isrc", exact = true)
            if (found.isNotEmpty()) return found
        }
        val terms = ArrayList<String>()
        terms += "recording:\"${escape(want.title)}\""
        want.artists.firstOrNull()?.takeIf { it.isNotBlank() }?.let { terms += "artist:\"${escape(it)}\"" }
        // A wrong album is worse than none: the same title by the same artist may be a live version.
        return search(terms.joinToString(" AND "), exact = false).filter { r ->
            want.durationMs <= 0 || r.durationMs <= 0 || kotlin.math.abs(want.durationMs - r.durationMs) <= 10_000
        }
    }
}
