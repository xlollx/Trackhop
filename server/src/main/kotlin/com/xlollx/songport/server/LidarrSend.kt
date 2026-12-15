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
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.ConnectException
import java.net.SocketTimeoutException

/** The small HTTP surface Lidarr needs, injectable so no test needs a Lidarr server. */
fun interface LidarrHttp {
    suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): LidarrHttpResponse

    companion object {
        val Default = LidarrHttp { method, url, headers, body ->
            val r = Http.send(method, url, headers, body?.let { Http.jsonBody(it) })
            LidarrHttpResponse(r.code, r.body)
        }
    }
}

data class LidarrHttpResponse(val code: Int, val body: String) {
    val ok: Boolean get() = code in 200..299
}

class LidarrException(message: String) : Exception(message)

data class LidarrArtist(val id: Int, val foreignArtistId: String)
data class LidarrAlbum(val id: Int, val foreignAlbumId: String, val title: String, val monitored: Boolean)

/** Lidarr API v1. The key is a header only, and is redacted from every error this class creates. */
class LidarrClient(
    baseUrl: String,
    private val apiKey: String,
    private val http: LidarrHttp = LidarrHttp.Default,
    private val qualityProfileId: Int? = null,
    private val metadataProfileId: Int? = null,
    private val rootFolderPath: String? = null,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val albumWaitMs: Long = 60_000,
    private val albumPollMs: Long = 5_000,
) {
    private val base = baseUrl.trim().trimEnd('/')

    data class Defaults(val qualityProfileId: Int, val metadataProfileId: Int, val rootFolderPath: String)

    private var defaults: Defaults? = null

    internal fun redact(text: String): String = if (apiKey.isEmpty()) text else text.replace(apiKey, "[redacted]")

    internal fun safeMessage(e: Exception): String = redact(e.message ?: e.javaClass.simpleName)

    private fun connectionFailure(e: Exception): LidarrException {
        val raw = safeMessage(e)
        val lower = raw.lowercase()
        val reason = when {
            e is SocketTimeoutException || "timed out" in lower || "timeout" in lower ->
                "the connection timed out; check that Lidarr is running and reachable"
            e is ConnectException || "connection refused" in lower ->
                "connection refused; check that Lidarr is running and the address is correct"
            else -> raw
        }
        return LidarrException("Could not connect to Lidarr at ${redact(base)}: $reason")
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
        if (r.code == 401) throw LidarrException("Lidarr: wrong API key.")
        if (!r.ok) throw LidarrException("Lidarr returned HTTP ${r.code} for $method $path.")
        return try {
            parseJson(r.body)
        } catch (_: Exception) {
            throw LidarrException("Lidarr returned invalid JSON for $method $path.")
        }
    }

    suspend fun testConnection(): String =
        request("GET", "/api/v1/system/status")["version"].str
            ?: throw LidarrException("Lidarr answered without a version.")

    private suspend fun defaults(): Defaults = defaults ?: run {
        val quality = qualityProfileId ?: request("GET", "/api/v1/qualityprofile").arr.firstOrNull()?.let { it["id"].int }
        val metadata = metadataProfileId ?: request("GET", "/api/v1/metadataprofile").arr.firstOrNull()?.let { it["id"].int }
        val root = rootFolderPath ?: request("GET", "/api/v1/rootfolder").arr.firstOrNull()?.let { it["path"].str }
        if (quality == null || metadata == null || root.isNullOrBlank()) {
            throw LidarrException("Lidarr needs at least one quality profile, metadata profile and root folder.")
        }
        Defaults(quality, metadata, root).also { defaults = it }
    }

    suspend fun artists(): List<LidarrArtist> = request("GET", "/api/v1/artist").arr.mapNotNull {
        val id = it["id"].int ?: return@mapNotNull null
        val mbid = it["foreignArtistId"].str ?: return@mapNotNull null
        LidarrArtist(id, mbid)
    }

    /** Adds the artist, never any of its albums: only the songs' release groups are monitored later. */
    suspend fun addArtist(mbid: String): LidarrArtist {
        val found = request("GET", "/api/v1/artist/lookup?term=" + Http.enc("lidarr:$mbid")).arr
        val lookup = found.firstOrNull { it["foreignArtistId"].str?.equals(mbid, ignoreCase = true) == true }?.obj
            ?: throw LidarrException("Lidarr could not find MusicBrainz artist $mbid.")
        val d = defaults()
        val addOptions = JsonObject(lookup["addOptions"].obj?.toMap().orEmpty() + mapOf(
            "monitor" to JsonPrimitive("none"),
            "searchForMissingAlbums" to JsonPrimitive(false),
        ))
        val body = JsonObject(lookup.toMap() + mapOf(
            "qualityProfileId" to JsonPrimitive(d.qualityProfileId),
            "metadataProfileId" to JsonPrimitive(d.metadataProfileId),
            "rootFolderPath" to JsonPrimitive(d.rootFolderPath),
            "monitored" to JsonPrimitive(true),
            "monitorNewItems" to JsonPrimitive("none"),
            "addOptions" to addOptions,
        ))
        val added = request("POST", "/api/v1/artist", body).obj ?: body
        val id = added["id"].int ?: body["id"].int
            ?: throw LidarrException("Lidarr added the artist but returned no artist id.")
        return LidarrArtist(id, added["foreignArtistId"].str ?: mbid)
    }

    suspend fun albums(artistId: Int): List<LidarrAlbum> =
        request("GET", "/api/v1/album?artistId=$artistId").arr.mapNotNull {
            val id = it["id"].int ?: return@mapNotNull null
            LidarrAlbum(id, it["foreignAlbumId"].str.orEmpty(), it["title"].str.orEmpty(), it["monitored"].bool == true)
        }

    /** A newly added artist is refreshed asynchronously by Lidarr. Empty answers are polled for at most a minute. */
    suspend fun albumsAfterRefresh(artistId: Int): List<LidarrAlbum> {
        var out = albums(artistId)
        var waited = 0L
        while (out.isEmpty() && waited < albumWaitMs) {
            val pause = albumPollMs.coerceAtLeast(1L).coerceAtMost(albumWaitMs - waited)
            sleep(pause)
            waited += pause
            out = albums(artistId)
        }
        return out
    }

    suspend fun monitorAlbums(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        request("PUT", "/api/v1/album/monitor", buildJsonObject {
            put("albumIds", JsonArray(ids.map { JsonPrimitive(it) }))
            put("monitored", true)
        })
    }

    suspend fun searchAlbums(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        request("POST", "/api/v1/command", buildJsonObject {
            put("name", "AlbumSearch")
            put("albumIds", JsonArray(ids.map { JsonPrimitive(it) }))
        })
    }
}

/** Server-only: the Android app never contains this artist-to-album send feature. */
object LidarrSend {
    data class ReleaseGroup(
        val id: String,
        val title: String,
        val primaryType: String,
        val firstReleaseDate: String = "",
        val artistMbid: String? = null,
    )

    data class Recording(
        val id: String,
        val title: String,
        val artistMbids: List<String> = emptyList(),
        val artistNames: List<String> = emptyList(),
        val durationMs: Long = 0,
        val releaseGroups: List<ReleaseGroup> = emptyList(),
    )

    data class SongPlan(
        val want: Wanted.Want,
        val artistMbid: String,
        val releaseGroup: ReleaseGroup,
        /** The named studio album kept as a fallback when Lidarr's metadata profile omits the single. */
        val namedAlbum: ReleaseGroup? = null,
    )

    data class Plan(
        val songs: List<SongPlan> = emptyList(),
        val unmatched: List<Wanted.Want> = emptyList(),
        val errors: List<Issue> = emptyList(),
    )

    data class Issue(val subject: String, val message: String)

    data class Result(
        val plan: Plan,
        val addedArtists: List<String> = emptyList(),
        val albumsMonitored: List<Int> = emptyList(),
        val albumsAlreadyMonitored: List<Int> = emptyList(),
        val albumsSearched: List<Int> = emptyList(),
        val unmatched: List<Wanted.Want> = plan.unmatched,
        val errors: List<Issue> = plan.errors,
        val dryRun: Boolean = false,
    )

    private const val CACHE = "lidarr_musicbrainz_release_plans"
    private const val SENT = "lidarr_sent_albums"
    private const val POSITIVE_TTL = 180L * 24 * 3_600_000
    private const val NEGATIVE_TTL = 30L * 24 * 3_600_000
    private const val MAX_CACHE = 20_000

    private data class Candidate(val recording: Recording, val group: ReleaseGroup)

    private fun earliest(candidates: List<Candidate>): Candidate? = candidates.minWithOrNull(
        compareBy({ it.group.firstReleaseDate.ifBlank { "9999-99-99" } }, { it.group.title.lowercase() }, { it.group.id }),
    )

    private fun sameRecording(want: Wanted.Want, recording: Recording): Boolean {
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
     * Pure release choice: a Single/EP first, then the album named by the source, then the earliest
     * studio Album. The named Album is retained separately for Lidarr's metadata-profile fallback.
     */
    fun chooseRelease(want: Wanted.Want, recordings: List<Recording>): SongPlan? {
        val candidates = recordings.filter { sameRecording(want, it) }.flatMap { recording ->
            recording.releaseGroups.map { Candidate(recording, it) }
        }.distinctBy { it.group.id }
        val named = candidates.filter {
            it.group.primaryType.equals("Album", ignoreCase = true) && want.album.isNotBlank() &&
                Matcher.normalizeAlbum(it.group.title) == Matcher.normalizeAlbum(want.album)
        }
        val albums = candidates.filter { it.group.primaryType.equals("Album", ignoreCase = true) }
        val singles = candidates.filter {
            it.group.primaryType.equals("Single", ignoreCase = true) || it.group.primaryType.equals("EP", ignoreCase = true)
        }
        val selected = earliest(singles) ?: earliest(named) ?: earliest(albums) ?: return null
        val artist = selected.group.artistMbid?.takeIf { it.isNotBlank() }
            ?: selected.recording.artistMbids.firstOrNull()
            ?: want.artistMbids.firstOrNull()
            ?: return null
        return SongPlan(want, artist, selected.group, earliest(named)?.group)
    }

    private fun cacheKey(want: Wanted.Want): String = listOf(
        "v1", want.recordingMbid.orEmpty(), want.isrc.orEmpty().uppercase(), want.artistMbids.joinToString(","),
        Matcher.normalizeArtist(want.artists.joinToString(" ")), Matcher.normalizeTitle(want.title),
        Matcher.normalizeAlbum(want.album), want.durationMs.toString(),
    ).joinToString("|")

    private data class Cached(val at: Long, val artist: String?, val release: ReleaseGroup?, val named: ReleaseGroup?)

    private fun groupFrom(json: JsonElement?): ReleaseGroup? {
        val id = json["id"].str ?: return null
        return ReleaseGroup(
            id, json["title"].str.orEmpty(), json["primaryType"].str.orEmpty(),
            json["firstReleaseDate"].str.orEmpty(), json["artistMbid"].str,
        )
    }

    private fun groupJson(group: ReleaseGroup): JsonObject = buildJsonObject {
        put("id", group.id)
        put("title", group.title)
        put("primaryType", group.primaryType)
        put("firstReleaseDate", group.firstReleaseDate)
        group.artistMbid?.let { put("artistMbid", it) }
    }

    private fun readCached(cache: KeyValues, key: String, now: Long): Cached? {
        val saved = cache[key] ?: return null
        val json = runCatching { parseJson(saved) }.getOrNull() ?: return null
        val at = json["at"].long ?: return null
        val release = groupFrom(json["release"])
        val ttl = if (release == null) NEGATIVE_TTL else POSITIVE_TTL
        if (now - at >= ttl) return null
        val artist = json["artist"].str
        if (release != null && artist == null) return null
        return Cached(at, artist, release, groupFrom(json["namedAlbum"]))
    }

    private fun writeCached(cache: KeyValues, key: String, at: Long, match: SongPlan?) {
        if (cache.size >= MAX_CACHE) cache.clear()
        cache[key] = buildJsonObject {
            put("at", at)
            if (match != null) {
                put("artist", match.artistMbid)
                put("release", groupJson(match.releaseGroup))
                match.namedAlbum?.let { put("namedAlbum", groupJson(it)) }
            }
        }.toString()
    }

    /** Resolves only uncached songs, remembers positive and negative answers, and stops starting lookups at the budget. */
    suspend fun plan(
        env: Env,
        wants: List<Wanted.Want>,
        budgetMs: Long = 60_000,
        now: () -> Long = { System.currentTimeMillis() },
        lookup: suspend (Wanted.Want) -> List<Recording> = MusicBrainzReleaseLookup(env)::lookup,
    ): Plan {
        val cache = env.keyValues(CACHE)
        val until = now() + budgetMs.coerceAtLeast(0)
        val songs = ArrayList<SongPlan>()
        val unmatched = ArrayList<Wanted.Want>()
        val errors = ArrayList<Issue>()
        for (want in wants) {
            val key = cacheKey(want)
            val cached = readCached(cache, key, now())
            if (cached != null) {
                if (cached.release == null || cached.artist == null) unmatched += want
                else songs += SongPlan(want, cached.artist, cached.release, cached.named)
                continue
            }
            if (now() >= until) {
                unmatched += want
                errors += Issue(want.id, "MusicBrainz lookup stopped at the time budget; try again later.")
                continue
            }
            try {
                val match = chooseRelease(want, lookup(want))
                writeCached(cache, key, now(), match)
                if (match == null) unmatched += want else songs += match
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                unmatched += want
                errors += Issue(want.id, e.message ?: "MusicBrainz lookup failed.")
            }
        }
        return Plan(songs, unmatched, errors)
    }

    /** Sends only new wants unless [research] is set. One monitor request and at most one AlbumSearch cover the whole run. */
    suspend fun send(
        env: Env,
        wants: List<Wanted.Want>,
        client: LidarrClient,
        dryRun: Boolean = false,
        research: Boolean = false,
        budgetMs: Long = 60_000,
        now: () -> Long = { System.currentTimeMillis() },
        log: (String) -> Unit = { env.log("lidarr", it) },
        lookup: suspend (Wanted.Want) -> List<Recording> = MusicBrainzReleaseLookup(env)::lookup,
    ): Result {
        val sent = env.keyValues(SENT)
        val pending = wants.filter { research || sent[it.id]?.toIntOrNull() == null }
        val plan = plan(env, pending, budgetMs, now, lookup)
        fun finish(result: Result): Result {
            result.errors.forEach { log(client.redact("${it.subject}: ${it.message}")) }
            log("planned ${result.plan.songs.size} songs; added ${result.addedArtists.size} artists; " +
                "monitored ${result.albumsMonitored.size} albums; searched ${result.albumsSearched.size} albums; " +
                "${result.unmatched.size} songs left${if (dryRun) " (dry run)" else ""}")
            return result
        }
        if (dryRun) return finish(Result(plan, dryRun = true))
        if (plan.songs.isEmpty()) return finish(Result(plan))

        val existing = try {
            client.artists().associateBy { it.foreignArtistId.lowercase() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val issue = Issue("lidarr", client.safeMessage(e))
            return finish(Result(plan, unmatched = (plan.unmatched + plan.songs.map { it.want }).distinctBy { it.id }, errors = plan.errors + issue))
        }

        val added = ArrayList<String>()
        val matched = ArrayList<Pair<SongPlan, LidarrAlbum>>()
        val unavailable = ArrayList<Wanted.Want>()
        val issues = ArrayList<Issue>()
        for ((artistMbid, songs) in plan.songs.groupBy { it.artistMbid }) {
            try {
                val old = existing[artistMbid.lowercase()]
                val artist = old ?: client.addArtist(artistMbid).also { added += artistMbid }
                val albums = if (old == null) client.albumsAfterRefresh(artist.id) else client.albums(artist.id)
                if (old == null && albums.isEmpty()) {
                    throw LidarrException("Albums for artist $artistMbid have not appeared yet; try again later.")
                }
                val staged = ArrayList<Pair<SongPlan, LidarrAlbum>>()
                for (song in songs) {
                    val album = albums.firstOrNull { it.foreignAlbumId.equals(song.releaseGroup.id, ignoreCase = true) }
                        ?: song.namedAlbum?.let { fallback ->
                            albums.firstOrNull { it.foreignAlbumId.equals(fallback.id, ignoreCase = true) }
                        }
                    if (album == null) {
                        unavailable += song.want
                        issues += Issue(song.want.id, "not available in Lidarr (metadata profile)")
                    } else {
                        staged += song to album
                    }
                }
                matched += staged
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                unavailable += songs.map { it.want }
                issues += Issue(artistMbid, client.safeMessage(e))
            }
        }

        val monitor = LinkedHashMap<Int, LidarrAlbum>()
        val search = LinkedHashMap<Int, LidarrAlbum>()
        val already = LinkedHashSet<Int>()
        for ((song, album) in matched) {
            if (album.monitored) {
                already += album.id
                if (research || sent["pending:" + song.want.id]?.toIntOrNull() != null) search[album.id] = album
            } else {
                monitor[album.id] = album
                search[album.id] = album
            }
        }

        val left = { (plan.unmatched + unavailable + matched.map { it.first.want }).distinctBy { it.id } }
        if (monitor.isNotEmpty()) {
            try {
                client.monitorAlbums(monitor.keys)
                matched.filter { it.second.id in monitor }.forEach { sent["pending:" + it.first.want.id] = it.second.id.toString() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                issues += Issue("lidarr", client.safeMessage(e))
                return finish(Result(plan, added, emptyList(), already.toList(), unmatched = left(), errors = plan.errors + issues))
            }
        }
        if (search.isNotEmpty()) {
            try {
                client.searchAlbums(search.keys)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                issues += Issue("lidarr", client.safeMessage(e))
                return finish(Result(plan, added, monitor.keys.toList(), already.toList(), unmatched = left(), errors = plan.errors + issues))
            }
        }
        matched.forEach { (song, album) ->
            sent[song.want.id] = album.id.toString()
            sent["pending:" + song.want.id] = ""
        }
        return finish(Result(
            plan, added, monitor.keys.toList(), already.toList(), search.keys.toList(),
            unmatched = (plan.unmatched + unavailable).distinctBy { it.id }, errors = plan.errors + issues,
        ))
    }
}

/** MusicBrainz recording lookup, paced by the core's process-wide limiter. */
internal class MusicBrainzReleaseLookup(private val env: Env) {
    private class Unavailable(message: String) : Exception(message)
    private val isrcPattern = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

    private fun escape(value: String): String = value.trim().replace("\\", "\\\\").replace("\"", "\\\"")

    private fun credits(json: JsonElement?): Pair<List<String>, List<String>> {
        val ids = json.arr.mapNotNull { MusicBrainz.mbid(it["artist"]["id"].str) }.distinct()
        val names = json.arr.mapNotNull { it["name"].str ?: it["artist"]["name"].str }.distinct()
        return ids to names
    }

    private fun recording(json: JsonElement): LidarrSend.Recording? {
        val id = MusicBrainz.mbid(json["id"].str) ?: return null
        val (artistIds, artistNames) = credits(json["artist-credit"])
        val groups = LinkedHashMap<String, LidarrSend.ReleaseGroup>()
        for (release in json["releases"].arr) {
            val group = release["release-group"]
            val groupId = MusicBrainz.mbid(group["id"].str) ?: continue
            val (groupArtists) = credits(group["artist-credit"].takeUnless { it.arr.isEmpty() } ?: release["artist-credit"])
            groups.putIfAbsent(groupId, LidarrSend.ReleaseGroup(
                id = groupId,
                title = group["title"].str ?: release["title"].str.orEmpty(),
                primaryType = group["primary-type"].str.orEmpty(),
                firstReleaseDate = group["first-release-date"].str ?: release["date"].str.orEmpty(),
                artistMbid = groupArtists.firstOrNull() ?: artistIds.firstOrNull(),
            ))
        }
        return LidarrSend.Recording(
            id = id,
            title = json["title"].str.orEmpty(),
            artistMbids = artistIds,
            artistNames = artistNames,
            durationMs = json["length"].long ?: 0,
            releaseGroups = groups.values.toList(),
        )
    }

    private suspend fun byId(id: String): LidarrSend.Recording {
        val body = MusicBrainz.get("recording/$id?inc=artist-credits+releases+release-groups&fmt=json")
            ?: throw Unavailable("MusicBrainz did not answer; try again later.")
        return runCatching { recording(parseJson(body)) }.getOrNull()
            ?: throw Unavailable("MusicBrainz returned an unreadable recording.")
    }

    private suspend fun search(want: Wanted.Want): List<LidarrSend.Recording> {
        val terms = ArrayList<String>()
        terms += "recording:\"${escape(want.title)}\""
        want.artists.firstOrNull()?.takeIf { it.isNotBlank() }?.let { terms += "artist:\"${escape(it)}\"" }
        val path = "recording?" + Http.query(mapOf(
            "query" to terms.joinToString(" AND "), "fmt" to "json", "limit" to "5",
            "inc" to "artist-credits+releases+release-groups",
        ))
        val body = MusicBrainz.get(path) ?: throw Unavailable("MusicBrainz did not answer; try again later.")
        return runCatching { parseJson(body)["recordings"].arr.mapNotNull(::recording) }.getOrNull()
            ?: throw Unavailable("MusicBrainz returned an unreadable recording search.")
    }

    suspend fun lookup(want: Wanted.Want): List<LidarrSend.Recording> {
        MusicBrainz.mbid(want.recordingMbid)?.let { return listOf(byId(it)) }
        val isrc = want.isrc?.trim()?.uppercase()?.replace("-", "")?.takeIf { isrcPattern.matches(it) }
        if (isrc == null) return search(want)
        val ids = MusicBrainz.recordings(env, isrc)
        // The core remembers confirmed empty answers too. No cache entry means a failed request,
        // which must not become this feature's month-long negative plan.
        if (ids.isEmpty() && MusicBrainz.known(env, isrc) == null) throw Unavailable("MusicBrainz did not answer; try again later.")
        return ids.take(3).map { byId(it) }
    }
}
