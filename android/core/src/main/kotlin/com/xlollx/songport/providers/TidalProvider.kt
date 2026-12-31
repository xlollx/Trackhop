package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Unplayable
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.isNullish
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.jsonArr
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PublicProfile
import com.xlollx.songport.sync.Reorder
import kotlinx.coroutines.async
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * TIDAL Open API v2 (https://developer.tidal.com), formato JSON:API.
 * L'API TIDAL v2 cambia ancora: gli endpoint sono isolati qui per aggiornarli in fretta (fuori dalla beta dalla 1.6.2).
 */
class TidalProvider(override val slot: String = "") : OAuthProvider() {
    override val serviceId = SERVICE
    // Not inside the app: login.tidal.com's bot check blocks an in-app page ("You have been blocked.
    // Something about the behaviour of the browser…", issue #22). The phone's browser passes it.
    override val loginInApp: Boolean get() = false
    override val revokeUrl = "https://account.tidal.com/"
    override val displayName = "TIDAL"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_api"
    override val brandColor = 0xFF111111
    override val noteName = "provider_note_tidal"
    override val searchesByIsrc: Boolean get() = true
    override val supportsAlbums = true
    override val supportsArtists = true
    // My Collection › Tracks (userCollectionTracks), with the scopes the albums already need (collection.read, collection.write).
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    /** Liked tracks, moves and covers came with Trackhop 1.18: offered then ([com.xlollx.songport.Features]). */
    override fun libraryIsV2(playlistId: String, asTarget: Boolean): Boolean = playlistId == MusicProvider.LIKED_ID
    override val reorderIsV2: Boolean get() = true
    override val coverIsV2: Boolean get() = true

    override val setupGuide = SetupGuide(
        dashboardUrl = "https://developer.tidal.com/dashboard",
        redirectUri = Env.APP_REDIRECT_URI,
        stepUrls = listOf("https://developer.tidal.com/dashboard", "https://developer.tidal.com/dashboard/create", null, null, "https://developer.tidal.com/dashboard"),
        whyName = "setup_why_tidal",
        stepsArrayName = "setup_steps_tidal",
        fieldLabelName = "setup_field_client_id",
    )

    override val defaultClientId: String get() = BuildDefaults["TIDAL_CLIENT_ID"]
    override val authorizeEndpoint = "https://login.tidal.com/authorize"
    override val tokenEndpoint = "https://auth.tidal.com/v1/oauth2/token"
    // collection.* for saved albums and followed artists (userCollectionAlbums, userCollectionArtists). TIDAL's dashboard leaves every
    // scope off on a new app: the setup steps say which to tick.
    override val scopes = "user.read playlists.read playlists.write search.read collection.read collection.write"
    override val apiAccept = "application/vnd.api+json"
    override val apiContentType = "application/vnd.api+json"


    override suspend fun enrichAccount(ctx: Env, t: Tokens): Tokens {
        val me = api(ctx, "GET", "$API/users/me")["data"]
        val a = me["attributes"]
        return t.copy(
            userId = me["id"].str ?: "",
            userName = a["username"].str ?: listOfNotNull(a["firstName"].str, a["lastName"].str).joinToString(" "),
            extra = mapOf("country" to (a["country"].str ?: "US")),
        )
    }

    override fun errorMessage(resp: HttpResponse): String =
        runCatching { parseJson(resp.body)["errors"][0]["detail"].str }.getOrNull() ?: super.errorMessage(resp)

    private suspend fun cc(ctx: Env) = tokens(ctx).extra["country"] ?: "US"

    /** Segue `links.next` (percorso relativo alla radice API). */
    private fun nextUrl(j: JsonElement?): String? = j["links"]["next"].str?.let { if (it.startsWith("http")) it else API + it }

    /**
     * The user's own playlists. The documented filter is `filter[owners.id]=me` (spec 1.10.251); the
     * `filter[r.owners.id]={userId}` Trackhop sent before is no longer in the spec but stays as the
     * fallback, for a service that refuses the new name (400, 404) or answers it with nothing.
     */
    override suspend fun playlists(ctx: Env): List<Playlist> {
        val t = tokens(ctx)
        // Each playlist's picture in the same pages (include=coverArt): no call per playlist.
        val documented = "$API/playlists?countryCode=${cc(ctx)}&filter[owners.id]=me$INCLUDE_COVERS"
        val legacy = "$API/playlists?countryCode=${cc(ctx)}&filter[r.owners.id]=${Http.enc(t.userId)}$INCLUDE_COVERS"
        val out = try {
            playlistPages(ctx, documented)
        } catch (e: ProviderException) {
            if (e.code != 400 && e.code != 404) throw e
            ctx.log(serviceId, "filter[owners.id] refused (${e.code}): the older filter")
            return try { playlistPages(ctx, legacy) } catch (e2: ProviderException) {
                // Neither took the request with the pictures: the documented filter without them.
                if (e2.code != 400) throw e2
                ctx.log(serviceId, "older filter refused (400): the playlists without their pictures")
                playlistPages(ctx, documented.removeSuffix(INCLUDE_COVERS))
            }
        }
        if (out.isNotEmpty()) return out
        // A lost connection is said as such, not taken for "no playlists" (a sync would read its target as gone).
        // A timeout or a service out of reach no more than no internet at all.
        return runCatching { playlistPages(ctx, legacy) }.onFailure { if (com.xlollx.songport.net.NetError.isNetwork(it)) throw it }.getOrDefault(out)
    }

    override fun readsProfiles(ctx: Env): Boolean = isConnected(ctx)

    /** The documented filter by owner, with a user's id: what is listed there is what this account may see, the public ones alone kept. */
    override suspend fun publicProfile(ctx: Env, id: String): PublicProfile {
        val of = "$API/playlists?countryCode=${cc(ctx)}&filter[owners.id]=${Http.enc(id)}"
        val lists = playlistPages(ctx, of + INCLUDE_COVERS).filter { it.isPublic == true }
        // The name is a courtesy: the profile of a playlist's owner, where it is given.
        val name = if (lists.isEmpty()) null else runCatching { api(ctx, "GET", "$of&include=ownerProfiles")["included"].arr.firstNotNullOfOrNull { it["attributes"]["name"].str } }.getOrNull()
        return PublicProfile(id, name ?: id, lists)
    }

    private suspend fun playlistPages(ctx: Env, first: String): List<Playlist> {
        val out = ArrayList<Playlist>()
        var url: String? = first
        val covers = first.contains(INCLUDE_COVERS)
        var unreadable = 0
        while (url != null) {
            val j = api(ctx, "GET", url)
            val artworks = j["included"].arr.filter { it["type"].str == "artworks" }.associateBy { it["id"].str }
            for (p in j["data"].arr) {
                out += Playlist(
                    id = p["id"].str ?: run { unreadable++; null } ?: continue,
                    name = p["attributes"]["name"].str ?: "",
                    trackCount = p["attributes"]["numberOfItems"].int ?: -1,
                    imageUrl = coverOf(p, artworks),
                    isPublic = p["attributes"]["accessType"].str?.let { it == "PUBLIC" },
                    byLink = p["attributes"]["accessType"].str == "UNLISTED",
                )
            }
            // A next page that left the include out still lists the pictures.
            url = nextUrl(j)?.let { if (!covers || "include=" in it) it else "$it${if ('?' in it) '&' else '?'}${INCLUDE_COVERS.drop(1)}" }
        }
        ConnectorLog.listed(ctx, this, "playlists", out.size, unreadable = unreadable)
        return out
    }

    private fun trackFrom(res: JsonElement?, artistNames: Map<String, String>, itemId: String? = null): Track? {
        val id = res["id"].str ?: return null
        val a = res["attributes"]
        val artistIds = res["relationships"]["artists"]["data"].arr.mapNotNull { it["id"].str }
        return Track(
            id = id,
            title = a["title"].str ?: "",
            artists = artistIds.mapNotNull { artistNames[it] },
            durationMs = Durations.parseIso8601(a["duration"].str),
            isrc = a["isrc"].str,
            itemId = itemId,
            explicit = a["explicit"].bool,
            bpm = a["bpm"].str?.toDoubleOrNull() ?: 0.0,
            // What the track allows (STREAM, DJ, STEM): without STREAM it is listed but does not play.
            // Its usage rules say it when they came ([listing]), the older availability otherwise. No word: it plays.
            available = streamable(a["usageRules"]) ?: a["availability"].takeUnless { it.isNullish }?.let { Unplayable.tidalStreamable(it.arr.mapNotNull { v -> v.str }) },
        )
    }

    override val detectsUnplayable: Boolean get() = true

    /** What TIDAL says of [res]'s availability, as it says it: its usage rules when they came with it, the older field otherwise. */
    private fun availability(res: JsonElement?): String = res["attributes"]["usageRules"]?.toString()
        ?: res["attributes"]["availability"].let { if (it.isNullish) "not said" else it.arr.mapNotNull { v -> v.str }.toString() }

    /** Whether a track with these usage [rules] plays, null when they do not say: rules of a day to come say nothing of today. */
    private fun streamable(rules: JsonElement?): Boolean? {
        if (rules == null || Durations.parseInstant(rules["validFrom"].str) > System.currentTimeMillis()) return null
        fun list(key: String) = rules[key].takeUnless { it.isNullish }?.arr?.mapNotNull { it.str }
        return Unplayable.tidalAllowed(list("subscription"), list("free"), list("paid"))
    }

    /**
     * GET [url], an answer with tracks in it. TIDAL deprecated their `availability` for `usageRules`, a resource of its
     * own that comes only when asked for, and removes the old field on a day it has not named: as long as it is there
     * nothing changes, and from the first answer whose tracks all come without it the rules are asked for in the same
     * request. Each track then has them among its attributes. Refused, the answer is taken without: a song is never
     * called dead for a word that is missing.
     */
    private suspend fun listing(ctx: Env, url: String): JsonElement? {
        val ruled = withRules(url)
        val may = System.currentTimeMillis() - (rulesRefused[kindOf(url)] ?: 0L) > RULES_AGAIN_MS
        if (!may || !rulesWanted) {
            val j = api(ctx, "GET", url)
            val tracks = (j["data"].arr.ifEmpty { listOf(j["data"]) } + j["included"].arr).filter { it["type"].str == "tracks" && it["attributes"] != null }
            if (!may || tracks.isEmpty() || tracks.any { !it["attributes"]["availability"].isNullish }) return j
            rulesWanted = true
            return ruledAnswer(ctx, ruled, url) ?: j
        }
        return ruledAnswer(ctx, ruled, url) ?: api(ctx, "GET", url)
    }

    /** The answer to [ruled] with each track's rules among its attributes; null when TIDAL refuses the request with them. */
    private suspend fun ruledAnswer(ctx: Env, ruled: String, url: String): JsonElement? {
        val j = try { api(ctx, "GET", ruled) } catch (e: ProviderException) {
            if (e.code != 400 && e.code != 403) throw e
            ctx.log("tidal", "the usage rules are refused (HTTP ${e.code}): read without, whether a song plays is not known")
            rulesRefused[kindOf(url)] = System.currentTimeMillis()
            return null
        }
        val rules = j["included"].arr.filter { it["type"].str == "usageRules" }.associateBy { it["id"].str }
        fun put(e: JsonElement): JsonElement {
            val own = rules[e["relationships"]["usageRules"]["data"]["id"].str]?.get("attributes") ?: return e
            return JsonObject((e as JsonObject) + ("attributes" to JsonObject((e["attributes"] as? JsonObject).orEmpty() + ("usageRules" to own))))
        }
        return JsonObject((j as? JsonObject ?: return j).mapValues { (key, v) ->
            if (key != "data" && key != "included") v else if (v is JsonArray) JsonArray(v.map(::put)) else put(v)
        })
    }

    /** [url] asking for the usage rules of its tracks too: of the tracks themselves, or of those a list or a search includes. */
    private fun withRules(url: String): String {
        val include = Regex("(?<=[?&]include=)[^&]*").find(url)
        val now = include?.value?.replace("%2C", ",", ignoreCase = true)?.split(",").orEmpty()
        val more = (if (kindOf(url) == "tracks") listOf("usageRules") else now.filter { it == "items" || it == "tracks" }.map { "$it.usageRules" }) - now.toSet()
        return when {
            more.isEmpty() -> url
            include == null -> url + (if ('?' in url) "&" else "?") + "include=" + more.joinToString(",")
            else -> url.replaceRange(include.range, (now + more).joinToString(","))
        }
    }

    /** What [url] reads, for the refusals: the tracks themselves, or a list or a search that includes them. */
    private fun kindOf(url: String): String = url.removePrefix("$API/").substringBefore('?').substringBefore('/')

    private suspend fun artistNames(ctx: Env, ids: Collection<String>): Map<String, String> {
        val out = HashMap<String, String>()
        // Names read before in this process are not asked for again: a second read of a big playlist is quicker.
        val missing = ids.distinct().filter { id -> artistNameCache[id]?.let { out[id] = it; false } ?: true }
        missing.chunked(20).forEach { chunk ->
            val j = api(ctx, "GET", "$API/artists?countryCode=${cc(ctx)}&filter[id]=${chunk.joinToString(",")}")
            for (a in j["data"].arr) {
                val id = a["id"].str ?: continue
                val name = a["attributes"]["name"].str ?: ""
                out[id] = name
                if (name.isNotEmpty() && artistNameCache.size < CACHE_MAX) artistNameCache[id] = name
            }
        }
        return out
    }

    /**
     * Tracks from [trackResources] (a search's included tracks, an ISRC lookup), each with its
     * artists. They may come with only a link to their artists, as a playlist's do: those are asked
     * for again with them ([withArtists]), or the track would have no artist and match poorly.
     */
    private suspend fun resolve(ctx: Env, trackResources: List<JsonElement>): List<Track> {
        val byId = LinkedHashMap<String, JsonElement>()
        for (r in trackResources) byId[r["id"].str ?: continue] = r
        val names = withArtists(ctx, byId)
        return trackResources.mapNotNull { r -> trackFrom(byId[r["id"].str] ?: r, names) }
    }

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? {
        if (playlistId == MusicProvider.LIKED_ID) return likedVersion(ctx)
        if (MusicProvider.isLibrary(playlistId)) return null
        return api(ctx, "GET", "$API/playlists/$playlistId?countryCode=${cc(ctx)}")["data"]["attributes"]["lastModifiedAt"].str
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        val plain = "$API/playlists/$playlistId?countryCode=${cc(ctx)}"
        val j = try { api(ctx, "GET", plain + INCLUDE_COVERS) } catch (e: ProviderException) { if (e.code != 400) throw e; api(ctx, "GET", plain) }
        val d = j["data"]
        val artworks = j["included"].arr.filter { it["type"].str == "artworks" }.associateBy { it["id"].str }
        return Playlist(playlistId, d["attributes"]["name"].str ?: playlistId, d["attributes"]["numberOfItems"].int ?: -1, ownedByMe = false, description = d["attributes"]["description"].str.orEmpty(),
            imageUrl = coverOf(d, artworks))
    }

    /**
     * [playlist]'s picture: the artwork its `coverArt` relationship names, among the [artworks] the
     * page included. Of the artwork's files (each a size of the same image), the smallest at least
     * 320 px wide, enough for a list and for a cover copied elsewhere; else the largest there is.
     */
    internal fun coverOf(playlist: JsonElement?, artworks: Map<String?, JsonElement>): String? {
        val art = playlist["relationships"]["coverArt"]["data"].arr.firstNotNullOfOrNull { artworks[it["id"].str] } ?: return null
        val files = art["attributes"]["files"].arr.mapNotNull { f -> f["href"].str?.takeIf { it.startsWith("https://") }?.let { it to (f["meta"]["width"].int ?: 0) } }
        return (files.filter { it.second >= 320 }.minByOrNull { it.second } ?: files.maxByOrNull { it.second })?.first
    }

    // ---- collection: saved albums and followed artists (userCollectionAlbums / userCollectionArtists, JSON:API)

    private fun albumFrom(res: JsonElement?, names: Map<String, String>): Track? {
        val id = res["id"].str ?: return null
        val a = res["attributes"]
        return Track(
            id = id, title = a["title"].str ?: "", artists = res["relationships"]["artists"]["data"].arr.mapNotNull { names[it["id"].str] },
            isrc = a["barcodeId"].str, explicit = a["explicit"].bool, year = Durations.year(a["releaseDate"].str), kind = Track.KIND_ALBUM,
        )
    }

    private fun artistFrom(res: JsonElement?): Track? {
        val id = res["id"].str ?: return null
        val name = res["attributes"]["name"].str ?: return null
        return Track(id = id, title = name, artists = listOf(name), kind = Track.KIND_ARTIST)
    }

    /**
     * Albums from [resources], each with its artists. An album may come without its artists' ids
     * (only a link: saved albums, a search, a barcode lookup): those are asked for again with their
     * artists, twenty at a time, as for tracks.
     */
    private suspend fun albumsOf(ctx: Env, resources: List<JsonElement>): List<Track> {
        val byId = LinkedHashMap<String, JsonElement>()
        for (r in resources) byId[r["id"].str ?: continue] = r
        val bare = byId.filterValues { r -> r["relationships"]["artists"]["data"].arr.isEmpty() }.keys
        bare.chunked(20).forEach { chunk ->
            // A lost connection is not an album without artists: it fails the read, which is tried again.
            val j = runCatching { api(ctx, "GET", "$API/albums?countryCode=${cc(ctx)}&filter[id]=${chunk.joinToString(",")}&include=artists") }
                .onFailure { if (com.xlollx.songport.net.NetError.isNetwork(it)) throw it }.getOrNull() ?: return@forEach
            for (a in j["data"].arr) { val id = a["id"].str ?: continue; if (a["relationships"]["artists"]["data"].arr.isNotEmpty()) byId[id] = a }
        }
        val names = artistNames(ctx, byId.values.flatMap { r -> r["relationships"]["artists"]["data"].arr.mapNotNull { it["id"].str } })
        return resources.mapNotNull { r -> albumFrom(byId[r["id"].str] ?: r, names) }
    }

    /**
     * The saved albums or followed artists: GET /userCollectionAlbums/me/relationships/items (or
     * /userCollectionArtists/…). TIDAL split /userCollections/{userId}/relationships/{albums,artists}
     * into one resource per kind (spec 1.10, seen 11/2026; the old path answers 404 "Resource not found"). These
     * paths take no countryCode. An included album may come without its artists' ids (only a link):
     * [albumsOf] asks for those again with their artists.
     */
    private suspend fun collection(ctx: Env, kind: String): List<Track> {
        val order = ArrayList<String>()
        val included = LinkedHashMap<String, JsonElement>()
        var url: String? = "${collectionItems(kind)}?include=items"
        while (url != null) {
            val j = api(ctx, "GET", url)
            for (d in j["data"].arr) if (d["type"].str == kind) order += d["id"].str ?: continue
            for (inc in j["included"].arr) if (inc["type"].str == kind) included[inc["id"].str ?: continue] = inc
            url = nextUrl(j)
        }
        val resources = order.mapNotNull { included[it] }
        return if (kind == "albums") albumsOf(ctx, resources) else resources.mapNotNull { artistFrom(it) }
    }

    private fun collectionItems(kind: String): String =
        "$API/" + (if (kind == "albums") "userCollectionAlbums" else "userCollectionArtists") + "/me/relationships/items"

    private suspend fun editCollection(ctx: Env, kind: String, method: String, ids: List<String>) {
        ids.chunked(20).forEach { chunk ->
            api(ctx, method, collectionItems(kind), jsonObj("data" to jsonArr(chunk.map { mapOf("type" to kind, "id" to it) })))
        }
    }

    /**
     * The playlist's items, a page at a time as TIDAL sends them (its page size is its own: the API
     * takes no size for this path). The tracks of a page that came without their artists' ids are
     * asked for again ([again]) while the next page is read: two calls at a time at most, one of
     * them the page.
     */
    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = kotlinx.coroutines.coroutineScope {
        if (playlistId == MusicProvider.ALBUMS_ID) return@coroutineScope collection(ctx, "albums")
        if (playlistId == MusicProvider.ARTISTS_ID) return@coroutineScope collection(ctx, "artists")
        if (playlistId == MusicProvider.LIKED_ID) return@coroutineScope likedTracks(ctx)
        val order = ArrayList<Pair<String, String?>>() // (trackId, itemId) nell'ordine della playlist
        val included = LinkedHashMap<String, JsonElement>()
        var url: String? = "$API/playlists/$playlistId/relationships/items?countryCode=${cc(ctx)}&include=items"
        var asking: kotlinx.coroutines.Deferred<Map<String, JsonElement>>? = null
        while (url != null) {
            val j = listing(ctx, url)
            for (d in j["data"].arr) {
                if (d["type"].str != "tracks") continue
                order += (d["id"].str ?: continue) to d["meta"]["itemId"].str
            }
            val page = LinkedHashMap<String, JsonElement>()
            for (inc in j["included"].arr) if (inc["type"].str == "tracks") page[inc["id"].str ?: continue] = inc
            val bare = bareOf(page)
            included += page
            url = nextUrl(j)
            asking?.let { included += it.await() }
            asking = if (bare.isEmpty()) null else async { again(ctx, bare, page) }
        }
        asking?.let { included += it.await() }
        val names = artistNames(ctx, included.values.flatMap { r -> r["relationships"]["artists"]["data"].arr.mapNotNull { it["id"].str } })
        // Listed with an id and nothing else, not even asked for again: no title to go by. Said, as the list is shorter for it.
        val bareOnes = order.count { it.first !in included }
        if (bareOnes > 0) ctx.log("tidal", "$bareOnes of the playlist's ${order.size} tracks came without their details: left out")
        val tracks = order.mapNotNull { (tid, itemId) -> included[tid]?.let { trackFrom(it, names, itemId) } }
        val off = tracks.filter { it.available == false }.map { it.id }.distinct()
        if (off.isNotEmpty()) ctx.log("tidal", "${off.size} of the playlist's ${order.size} tracks are listed without STREAM: " + off.take(10).joinToString(", ") { "$it ${availability(included[it])}" } + if (off.size > 10) ", …" else "")
        tracks
    }

    /**
     * The tracks of [included] that came without their artists' ids (only a link to them), but those
     * asked for again before in this process: those are put back in [included] as they came then, as long as
     * TIDAL says the same of their availability as it did ([trackSaid]): a server runs for months.
     */
    private fun bareOf(included: MutableMap<String, JsonElement>): List<String> =
        included.filterValues { r -> r["relationships"]["artists"]["data"].arr.isEmpty() }.keys
            .filter { id -> trackCache[id]?.takeIf { trackSaid[id] == availability(included[id]) }?.let { included[id] = it; false } ?: true }

    /**
     * [ids] asked for again with their artists, twenty at a time (the most `filter[id]` takes): the
     * tracks that came with artists, by id. The artists' names come in the same answers and are kept,
     * so they are not asked for apart. [bare]: the tracks as they came first.
     */
    private suspend fun again(ctx: Env, ids: List<String>, bare: Map<String, JsonElement>): Map<String, JsonElement> {
        val out = HashMap<String, JsonElement>()
        ids.chunked(20).forEach { chunk ->
            // Only TIDAL saying these ids are unknown (400, 404) leaves them as they came. Anything else (a lost
            // connection, 429, 5xx, a stop) is not a song without artists, which would be searched by its title
            // alone and remembered so: it fails the read, which is tried again.
            val j = try {
                listing(ctx, "$API/tracks?countryCode=${cc(ctx)}&filter[id]=${chunk.joinToString(",")}&include=artists")
            } catch (e: ProviderException) {
                if (e.code == 400 || e.code == 404) null else throw e
            } ?: return@forEach
            for (t in j["data"].arr) {
                val id = t["id"].str ?: continue
                if (t["relationships"]["artists"]["data"].arr.isEmpty()) continue
                out[id] = t
                if (trackCache.size < CACHE_MAX || trackCache.containsKey(id)) { trackCache[id] = t; trackSaid[id] = availability(bare[id]) }
            }
            for (a in j["included"].arr) {
                if (a["type"].str != "artists") continue
                val name = a["attributes"]["name"].str ?: continue
                if (name.isNotEmpty() && artistNameCache.size < CACHE_MAX) artistNameCache[a["id"].str ?: continue] = name
            }
        }
        return out
    }

    /**
     * The names of the artists of [included] (tracks by id). An included track may come without its
     * artists' ids (only a link to them): those tracks are asked for again with their artists, twenty
     * at a time, and replaced in [included], so every track has its names.
     */
    private suspend fun withArtists(ctx: Env, included: MutableMap<String, JsonElement>): Map<String, String> {
        included += again(ctx, bareOf(included), included)
        return artistNames(ctx, included.values.flatMap { r -> r["relationships"]["artists"]["data"].arr.mapNotNull { it["id"].str } })
    }

    // ---- liked tracks: My Collection › Tracks (userCollectionTracks, spec 1.10.251)

    private val likedItems = "$API/userCollectionTracks/me/relationships/items"

    /**
     * The liked tracks, the latest liked first (the API's default order, `-addedAt`), each with the
     * moment it was liked (`meta.addedAt`). Like the other collection paths, no countryCode.
     */
    private suspend fun likedTracks(ctx: Env): List<Track> {
        val order = ArrayList<Pair<String, Long>>()
        val included = LinkedHashMap<String, JsonElement>()
        // Entries of another type (a video): no song to sync, part of what TIDAL counts all the same.
        val others = ArrayList<Track>()
        var url: String? = "$likedItems?include=items"
        while (url != null) {
            val j = listing(ctx, url)
            for (d in j["data"].arr) {
                val did = d["id"].str ?: continue
                if (d["type"].str == "tracks") order += did to Durations.parseInstant(d["meta"]["addedAt"].str)
                else others += Track(id = "${d["type"].str}:$did", title = "")
            }
            for (inc in j["included"].arr) if (inc["type"].str == "tracks") included[inc["id"].str ?: continue] = inc
            url = nextUrl(j)
        }
        val names = withArtists(ctx, included)
        val tracks = order.mapNotNull { (tid, at) -> included[tid]?.let { trackFrom(it, names) }?.copy(addedAt = at) }
        // Likes TIDAL lists by id alone, with no track it still sends: liked all the same (see likedCount).
        val read = tracks.mapTo(HashSet()) { it.id }
        val skipped = order.filter { it.first !in read }.map { (tid, at) -> Track(id = tid, title = "", addedAt = at) }
        likedSkipped = skipped + others
        if (skipped.isNotEmpty()) ctx.log(id, "Liked songs: ${skipped.size} ${if (skipped.size == 1) "like" else "likes"} listed with no track TIDAL still sends, not readable (ids " +
            skipped.take(10).joinToString(", ") { it.id } + (if (skipped.size > 10) ", …" else "") + ")")
        return tracks
    }

    /** The likes the last listing of Liked songs gave by id alone, and its entries of another type ([likedTracks]); null before one. */
    @Volatile private var likedSkipped: List<Track>? = null

    /**
     * The count of the liked tracks (GET /userCollectionTracks/me, `numberOfItems`) with the likes the
     * last listing could not read; null before a listing, or when TIDAL does not answer it.
     */
    override suspend fun likedCount(ctx: Env): LikedCount? {
        val skipped = likedSkipped ?: return null
        val total = try {
            api(ctx, "GET", "$API/userCollectionTracks/me")["data"]["attributes"]["numberOfItems"].int
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        return total?.let { LikedCount(it, skipped) }
    }

    /**
     * The track as TIDAL's catalogue has it for the account's country: not found (404, 410, 451) or
     * without the right to stream it, no longer offered. An answer without the track tells nothing: an error.
     */
    override suspend fun offer(ctx: Env, trackId: String): Offer? {
        val t = try {
            track(ctx, trackId) { if ("STREAM" !in it) ctx.log("tidal", "track $trackId read by its id: availability $it") }
        } catch (e: ProviderException) {
            if (e.code == 404 || e.code == 410 || e.code == 451) return Offer.UNAVAILABLE
            throw e
        } ?: throw ProviderException("$displayName: no track in the answer for $trackId")
        return when (t.available) {
            true -> Offer.PLAYABLE
            false -> Offer.UNAVAILABLE
            null -> Offer.UNKNOWN
        }
    }

    /** [offer] of twenty tracks a request (the most `filter[id]` takes): one TIDAL leaves out of its answer it does not have. */
    override suspend fun offers(ctx: Env, ids: Collection<String>): Map<String, Offer> {
        val out = HashMap<String, Offer>()
        ids.distinct().chunked(20).forEach { chunk ->
            val found = try {
                listing(ctx, "$API/tracks?countryCode=${cc(ctx)}&filter[id]=${chunk.joinToString(",")}")["data"].arr
            } catch (e: ProviderException) {
                if (e.code == 404 || e.code == 410 || e.code == 451) emptyList() else throw e
            }.associateBy { it["id"].str }
            chunk.forEach { id ->
                val t = found[id]
                out[id] = when (if (t == null) false else trackFrom(t, emptyMap())?.available) { true -> Offer.PLAYABLE; false -> Offer.UNAVAILABLE; null -> Offer.UNKNOWN }
            }
        }
        return out
    }

    /** How many tracks are liked and when the list last changed: GET /userCollectionTracks/me. Null when it cannot be told. */
    private suspend fun likedVersion(ctx: Env): String? = try {
        val a = api(ctx, "GET", "$API/userCollectionTracks/me")["data"]["attributes"]
        a["lastModifiedAt"].str?.let { "${a["numberOfItems"].int ?: -1}|$it" }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    /** TIDAL dates a like to the second. */
    override fun likeDateStep(ctx: Env): Long = if (LikeDates.refused(ctx, dateBook(ctx))) 0 else 1_000
    private fun dateBook(ctx: Env) = "$serviceId:${clientId(ctx)}"
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {
        super.completeAuth(ctx, params, verifier)
        LikeDates.forget(ctx, dateBook(ctx))
    }

    /**
     * Likes [tracks], twenty a request, each with the moment it was liked on the source
     * ([Track.addedAt], `meta.addedAt`) so TIDAL lists them in the same order and with the same
     * dates. Should TIDAL refuse a request with dates, that request goes again without them: liked
     * today, as any other add. When it goes through so, the dates were the reason: not sent again until
     * the next sign-in ([LikeDates]). Answers the ids TIDAL skipped as already liked.
     */
    private suspend fun like(ctx: Env, tracks: List<Track>): Set<String> {
        val present = HashSet<String>()
        for (chunk in tracks.chunked(20)) {
            fun body(withDates: Boolean) = jsonObj("data" to jsonArr(chunk.map { t ->
                val at = t.addedAt.takeIf { withDates && it > 0 }?.let { java.time.Instant.ofEpochMilli(it).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString() }
                if (at == null) mapOf("type" to "tracks", "id" to t.id) else mapOf("type" to "tracks", "id" to t.id, "meta" to mapOf("addedAt" to at))
            }))
            val withDates = likeDateStep(ctx) > 0 && chunk.any { it.addedAt > 0 }
            val j = try {
                api(ctx, "POST", likedItems, body(withDates)).also { if (withDates) LikeDates.wrote(ctx, id) }
            } catch (e: ProviderException) {
                if (!withDates || !LikeDates.refuses(e)) throw e
                api(ctx, "POST", likedItems, body(false)).also {
                    LikeDates.note(ctx, dateBook(ctx), taken = false)
                    ctx.log(id, "TIDAL refused the like dates (${e.message?.take(120)}): liked without them, and not sent again until the next sign-in")
                }
            }
            j["meta"]["skipped"].arr.filter { it["reason"].str == "ALREADY_PRESENT" }.mapNotNullTo(present) { it["id"].str }
        }
        return present
    }

    /**
     * Page after page, only the entries (track id and item id, all a removal needs): no names asked
     * for, and no page read past the last wanted track.
     */
    override suspend fun findEntries(ctx: Env, playlistId: String, tracks: List<Track>, seen: (List<Track>) -> Unit): List<Track> {
        if (MusicProvider.isLibrary(playlistId)) return super.findEntries(ctx, playlistId, tracks, seen)
        return MusicProvider.entriesInPages(tracks, seen) { url ->
            val j = api(ctx, "GET", url ?: "$API/playlists/$playlistId/relationships/items?countryCode=${cc(ctx)}&include=items")
            j["data"].arr.mapNotNull { d ->
                if (d["type"].str != "tracks") null else Track(id = d["id"].str ?: return@mapNotNull null, title = "", itemId = d["meta"]["itemId"].str)
            } to nextUrl(j)
        }
    }

    override val keepsEntryIds: Boolean get() = true
    /** A like keeps the date it had on the source ([like]), so its date says nothing. */
    override fun entryProof(playlistId: String) = if (MusicProvider.isLibrary(playlistId)) MusicProvider.EntryProof.NONE else MusicProvider.EntryProof.ENTRY_ID

    override suspend fun track(ctx: Env, trackId: String): Track? = track(ctx, trackId) {}

    /** [said]: what TIDAL says of its availability. */
    private suspend fun track(ctx: Env, trackId: String, said: (String) -> Unit): Track? {
        val j = listing(ctx, "$API/tracks/$trackId?countryCode=${cc(ctx)}&include=artists")
        val t = j["data"].takeIf { it["id"].str != null } ?: return null
        said(availability(t))
        return resolve(ctx, listOf(t)).firstOrNull()?.copy(available = trackFrom(t, emptyMap())?.available)
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://listen.tidal.com/search?q=" + Http.enc(query)

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind == Track.KIND_ALBUM) {
            track.isrcNorm?.let { upc ->
                val j = api(ctx, "GET", "$API/albums?countryCode=${cc(ctx)}&filter[barcodeId]=$upc")
                val r = albumsOf(ctx, j["data"].arr)
                if (r.isNotEmpty()) return r
            }
            val q = (listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }) + Matcher.searchTitle(track.title)).joinToString(" ")
            val (ids, included) = searchFor(ctx, q, "albums")
            return albumsOf(ctx, included.filter { it["type"].str == "albums" && it["id"].str in ids })
        }
        if (track.kind == Track.KIND_ARTIST) {
            val (ids, included) = searchFor(ctx, track.title, "artists")
            return included.filter { it["type"].str == "artists" && it["id"].str in ids }.mapNotNull { artistFrom(it) }
        }
        if (track.kind == Track.KIND_PODCAST) return emptyList()
        track.isrcNorm?.let { isrc ->
            val j = listing(ctx, "$API/tracks?countryCode=${cc(ctx)}&filter[isrc]=$isrc")
            val r = resolve(ctx, j["data"].arr)
            if (r.isNotEmpty()) return r
        }
        val q = (listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }) + Matcher.searchTitle(track.title)).joinToString(" ")
        val (ids, included) = searchFor(ctx, q, "tracks")
        return resolve(ctx, included.filter { it["type"].str == "tracks" && it["id"].str in ids })
    }

    /**
     * A catalogue search: the first five ids of [kind] (tracks, albums, artists) and the resources
     * included with them. The text goes in filter[query] of GET /searchResults: the search id in
     * /searchResults/{id}/… is an opaque id TIDAL issues, and a query there is "Invalid resource ID"
     * (since late 2026). When the search answers without the [kind] included, its relationship is read.
     */
    private suspend fun searchFor(ctx: Env, query: String, kind: String): Pair<Set<String>, List<JsonElement>> {
        val q = query.take(256)
        val j = listing(ctx, "$API/searchResults?countryCode=${cc(ctx)}&filter[query]=${Http.enc(q)}&include=$kind")
        // "A collection containing exactly one search results resource": an array of one, or the object.
        val result = j["data"].arr.firstOrNull() ?: j["data"]
        var ids = result["relationships"][kind]["data"].arr.mapNotNull { it["id"].str }
        var included = j["included"].arr
        if (ids.isEmpty() || included.none { it["type"].str == kind }) {
            val id = result["id"].str ?: return emptySet<String>() to emptyList()
            val r = listing(ctx, "$API/searchResults/${Http.enc(id)}/relationships/$kind?countryCode=${cc(ctx)}&include=$kind")
            ids = r["data"].arr.mapNotNull { it["id"].str }
            included = r["included"].arr
        }
        return ids.take(5).toSet() to included
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val j = api(ctx, "POST", "$API/playlists?countryCode=${cc(ctx)}",
            jsonObj("data" to mapOf(
                "type" to "playlists",
                "attributes" to mapOf("name" to name, "description" to description, "accessType" to "UNLISTED"),
            )))
        return Playlist(j["data"]["id"].str ?: throw ProviderException("TIDAL: playlist not created"), name, 0)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.ALBUMS_ID) return editCollection(ctx, "albums", "POST", tracks.map { it.id })
        if (playlistId == MusicProvider.ARTISTS_ID) return editCollection(ctx, "artists", "POST", tracks.map { it.id })
        if (playlistId == MusicProvider.LIKED_ID) { like(ctx, tracks); return }
        // A track TIDAL does not have for the account is passed over with a yes to the request (`meta.skipped`, NOT_FOUND).
        val skipped = LinkedHashMap<String, String>()
        tracks.chunked(20).forEach { chunk ->
            val j = api(ctx, "POST", "$API/playlists/$playlistId/relationships/items?countryCode=${cc(ctx)}",
                jsonObj("data" to jsonArr(chunk.map { mapOf("type" to "tracks", "id" to it.id) })))
            j["meta"]["skipped"].arr.filter { it["reason"].str == "NOT_FOUND" }.forEach { skipped[it["id"].str ?: return@forEach] = "$displayName: not available" }
        }
        if (skipped.isEmpty()) return
        ctx.log("tidal", "${skipped.size} of ${tracks.size} tracks passed over by an add, not available: ${skipped.keys.take(20).joinToString(", ")}")
        // A sync finds it out at its next run, as it always did.
        if (MusicProvider.wantsEachAdded()) throw com.xlollx.songport.model.TracksRefused(skipped)
    }

    /** The liked tracks TIDAL skipped as liked already (`meta.skipped`, ALREADY_PRESENT): present, not added. */
    override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> =
        if (playlistId == MusicProvider.LIKED_ID) like(ctx, tracks) else super.addTracksReportingPresent(ctx, playlistId, tracks)

    /**
     * Moves the entries into [ordered]'s order by item id: PATCH /playlists/{id}/relationships/items
     * puts the entries it names before `meta.positionBefore` (an item id), or at the end without a
     * meta; one move a request, the fewest moves ([Reorder.movesBefore]). Only where the sync keeps the
     * source's order. A refusal is logged and leaves the order as it is ([Reorder.Skipped]).
     */
    override val canReorder: Boolean get() = true
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        if (MusicProvider.isLibrary(playlistId)) return
        if (!MusicProvider.addsInOrder()) throw Reorder.Skipped("TIDAL: moves only for a sync that keeps the order")
        if (current.any { it.itemId.isNullOrEmpty() } || ordered.any { it.itemId.isNullOrEmpty() }) throw Reorder.Skipped("TIDAL: an entry without its item id")
        val byItem = current.associateBy { it.itemId!! }
        val steps = Reorder.movesBefore(current.map { it.itemId!! }, ordered.map { it.itemId!! })
        for ((item, before) in steps) {
            val body = jsonObj(
                "data" to jsonArr(listOf(mapOf("type" to "tracks", "id" to byItem.getValue(item).id, "meta" to mapOf("itemId" to item)))),
                "meta" to before?.let { mapOf("positionBefore" to it) },
            )
            try {
                api(ctx, "PATCH", "$API/playlists/$playlistId/relationships/items", body)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                throw Reorder.Skipped("TIDAL: ${e.message?.take(160) ?: e.javaClass.simpleName}")
            }
        }
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        api(ctx, "PATCH", "$API/playlists/$playlistId?countryCode=${cc(ctx)}",
            jsonObj("data" to mapOf("type" to "playlists", "id" to playlistId, "attributes" to mapOf("name" to name))))
    }

    override val canSetDescription: Boolean get() = canWrite

    /** A reply with no name is not the playlist's: no description to go by (null). */
    override suspend fun playlistDescription(ctx: Env, playlistId: String): String? {
        val a = api(ctx, "GET", "$API/playlists/$playlistId?countryCode=${cc(ctx)}")["data"]["attributes"]
        if (a["name"].str == null) return null
        return a["description"].str.orEmpty()
    }

    override suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
        api(ctx, "PATCH", "$API/playlists/$playlistId?countryCode=${cc(ctx)}",
            jsonObj("data" to mapOf("type" to "playlists", "id" to playlistId, "attributes" to mapOf("description" to description))))
    }

    override val canSetVisibility: Boolean get() = true
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        api(ctx, "PATCH", "$API/playlists/$playlistId?countryCode=${cc(ctx)}",
            jsonObj("data" to mapOf("type" to "playlists", "id" to playlistId, "attributes" to mapOf("accessType" to if (public) "PUBLIC" else "UNLISTED"))))
    }
    /** TIDAL's "not public" is this one: whoever has the link opens it. */
    override val canOpenByLink: Boolean get() = true
    override suspend fun openPlaylistByLink(ctx: Env, playlistId: String) = setPlaylistVisibility(ctx, playlistId, false)

    /**
     * A playlist's picture, as tidal.com sets one: an artwork is created (its file's MD5 and size),
     * the JPEG goes to the upload link it answers (with the headers it names), and the playlist's
     * coverArt points to it. TIDAL's published API lets only its own apps create artworks (the
     * internal w_usr scope), so a third-party sign-in is likely refused: then no cover is tried
     * again until the app restarts, and nothing is asked of the user.
     */
    override val canSetCover: Boolean get() = !coverRefused

    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) {
        val md5 = java.security.MessageDigest.getInstance("MD5").digest(jpeg)
        val created = authorized(ctx, "POST", "$API/artworks", Http.jsonBody(jsonObj("data" to mapOf(
            "type" to "artworks",
            "attributes" to mapOf("mediaType" to "IMAGE", "sourceFile" to mapOf("md5Hash" to md5.joinToString("") { "%02x".format(it) }, "size" to jpeg.size)),
        )).toString(), apiContentType), mapOf("Idempotency-Key" to java.util.UUID.randomUUID().toString()))
        if (created.code == 403) {
            coverRefused = true
            throw ProviderException("$displayName: covers refused for this sign-in (HTTP 403), not asked again")
        }
        if (!created.ok) throw ProviderException("$displayName: cover not set (HTTP ${created.code})")
        val d = parseJson(created.body)["data"]
        val artwork = d["id"].str ?: throw ProviderException("$displayName: cover not set (no artwork)")
        val link = d["attributes"]["sourceFile"]["uploadLink"]
        val href = link["href"].str?.takeIf { it.startsWith("https://") } ?: throw ProviderException("$displayName: cover not set (no upload link)")
        // The headers the link was signed with; the length is the body's own.
        val named = (link["meta"]["headers"] as? kotlinx.serialization.json.JsonObject).orEmpty()
            .mapNotNull { (k, v) -> v.str?.let { k to it } }.filter { !it.first.equals("content-length", true) }.toMap()
        val md5Header = "Content-MD5" to java.util.Base64.getEncoder().encodeToString(md5)
        val put = Http.send("PUT", href, named + (if (named.keys.any { it.equals("content-md5", true) }) emptyMap() else mapOf(md5Header)),
            jpeg.toRequestBody("image/jpeg".toMediaType()))
        if (!put.ok) throw ProviderException("$displayName: cover not uploaded (HTTP ${put.code})")
        val linked = authorized(ctx, "PATCH", "$API/playlists/$playlistId/relationships/coverArt",
            Http.jsonBody(jsonObj("data" to listOf(mapOf("id" to artwork, "type" to "artworks"))).toString(), apiContentType),
            mapOf("Idempotency-Key" to java.util.UUID.randomUUID().toString()))
        if (!linked.ok) throw ProviderException("$displayName: cover not set (HTTP ${linked.code})")
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        api(ctx, "DELETE", "$API/playlists/$playlistId")
    }

    override val removesSingleEntry: Boolean get() = true
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.ALBUMS_ID) return editCollection(ctx, "albums", "DELETE", tracks.map { it.id })
        if (playlistId == MusicProvider.ARTISTS_ID) return editCollection(ctx, "artists", "DELETE", tracks.map { it.id })
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.chunked(20).forEach { chunk -> api(ctx, "DELETE", likedItems, jsonObj("data" to jsonArr(chunk.map { mapOf("type" to "tracks", "id" to it.id) }))) }
            return
        }
        tracks.filter { it.itemId != null }.chunked(20).forEach { chunk ->
            api(ctx, "DELETE", "$API/playlists/$playlistId/relationships/items",
                jsonObj("data" to jsonArr(chunk.map { mapOf("type" to "tracks", "id" to it.id, "meta" to mapOf("itemId" to it.itemId)) })))
        }
    }

    /** An entry is taken off by its own id: one listed without it cannot be, and is said to be still there. */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        removeTracks(ctx, playlistId, tracks)
        if (MusicProvider.isLibrary(playlistId)) return emptySet()
        return tracks.filter { it.itemId == null }.mapTo(LinkedHashSet()) { it.id }
    }

    // ---- listening: "My activity", the top artists of a month with their streams

    /**
     * The artists the user streamed most in [period], with TIDAL's own stream counts: the latest
     * month with data ([Listening.Period.MONTH]), or the months of the last twelve added up
     * ([Listening.Period.YEAR]). No songs: TIDAL's activity tells artists only.
     *
     * Not in the Open API: TIDAL's apps read it from api.tidal.com/v2/my-activity (timeline, then
     * top-artists?year&month), as the open-source tidlers crate (0.1.1) calls it. The web player has
     * no such page. It is asked with this sign-in's own token (the user's developer client); TIDAL
     * may refuse it. Any refusal or answer of another shape is logged once ("[poster] TIDAL
     * activity: HTTP <code> …", never the token) and thrown as [Listening.Unavailable].
     */
    suspend fun listening(ctx: Env, period: Listening.Period, now: Listening.Month = thisMonth()): Listening.Report {
        val timeline = Listening.tidalTimeline(activity(ctx, "timeline", emptyMap())) ?: unavailable(ctx, "GET /my-activity/timeline: an answer without a timeline")
        val months = Listening.tidalMonths(timeline, period, now)
        if (months.isEmpty()) {
            ctx.log(LOG, "TIDAL activity: no month with data (${period.key})")
            return Listening.Report(emptyList())
        }
        val lists = months.map { m ->
            Listening.tidalArtists(activity(ctx, "top-artists", mapOf("year" to "${m.year}", "month" to "${m.month}")))
                ?: unavailable(ctx, "GET /my-activity/top-artists ${m.year}-${m.month}: an answer without artists")
        }
        val artists = Listening.sumArtists(lists).take(Listening.TOP)
        ctx.log(LOG, "TIDAL activity: ${artists.size} artists over ${months.size} month(s) (${period.key}, latest ${months.first().year}-${months.first().month})")
        return Listening.Report(emptyList(), artists)
    }

    /** GET [ACTIVITY]/my-activity/[path] with the sign-in's token, the country and the locale; refused: [unavailable]. */
    private suspend fun activity(ctx: Env, path: String, params: Map<String, String>): JsonElement? {
        val t = tokens(ctx)
        val query = (params + mapOf("countryCode" to cc(ctx), "locale" to locale())).entries.joinToString("&") { "${it.key}=${Http.enc(it.value)}" }
        val resp = try {
            Http.send("GET", "$ACTIVITY/my-activity/$path?$query", mapOf("Authorization" to "Bearer ${t.accessToken}", "Accept" to "application/json"))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            unavailable(ctx, "GET /my-activity/$path: ${e.javaClass.simpleName}")
        }
        if (!resp.ok) unavailable(ctx, "HTTP ${resp.code} GET /my-activity/$path${activityError(resp)}")
        return try { parseJson(resp.body) } catch (_: Exception) { unavailable(ctx, "GET /my-activity/$path: an answer that is not JSON") }
    }

    /** TIDAL's own words for a refusal (subStatus, userMessage), never the body as it is. */
    private fun activityError(resp: HttpResponse): String {
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        val sub = j["subStatus"].str
        val msg = (j["userMessage"].str ?: j["errors"][0]["detail"].str)?.take(120)
        return listOfNotNull(sub?.let { "subStatus $it" }, msg).joinToString(", ").let { if (it.isEmpty()) "" else ": $it" }
    }

    private fun unavailable(ctx: Env, why: String): Nothing {
        ctx.log(LOG, "TIDAL activity: $why")
        throw Listening.Unavailable(why)
    }

    private fun locale(): String = java.util.Locale.getDefault().let { l ->
        if (l.language.isNotEmpty() && l.country.isNotEmpty()) "${l.language}_${l.country}" else "en_US"
    }

    private fun thisMonth(): Listening.Month = java.util.Calendar.getInstance().let { Listening.Month(it.get(java.util.Calendar.YEAR), it.get(java.util.Calendar.MONTH) + 1) }

    companion object {
        const val SERVICE = "tidal"
        private const val API = "https://openapi.tidal.com/v2"
        /** Asks a playlist's page for the pictures too (the artworks its coverArt names, in `included`). */
        private const val INCLUDE_COVERS = "&include=coverArt"
        /** TIDAL refused to create an artwork for this sign-in: no cover is tried again in this process. */
        @Volatile internal var coverRefused = false
        /**
         * Artist names, and tracks asked for again with their artists, as read in this process: a
         * playlist of thousands is read with a fraction of the calls the second time (each name and
         * track is the same for every account). Capped; empty in a new process.
         */
        internal val artistNameCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        internal val trackCache = java.util.concurrent.ConcurrentHashMap<String, JsonElement>()
        private const val CACHE_MAX = 50_000
        /** What the availability of each track of [trackCache] was where it came without its artists. */
        private val trackSaid = java.util.concurrent.ConcurrentHashMap<String, String>()
        internal fun clearCaches() { artistNameCache.clear(); trackCache.clear(); trackSaid.clear(); rulesWanted = false; rulesRefused.clear() }
        /** TIDAL sends tracks without their `availability`: their usage rules are asked for ([listing]). */
        @Volatile private var rulesWanted = false
        /** When TIDAL refused the rules, by what was read: not asked again there for a day. */
        private val rulesRefused = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private const val RULES_AGAIN_MS = 24 * 3600_000L
        /** TIDAL's own API, where its apps read the listening activity (not part of the Open API). */
        private const val ACTIVITY = "https://api.tidal.com/v2"
        private const val LOG = "poster"
    }
}
