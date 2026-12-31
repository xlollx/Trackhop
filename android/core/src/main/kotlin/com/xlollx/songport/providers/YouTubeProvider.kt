package com.xlollx.songport.providers

import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.sync.Unplayable
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.PublicProfile
import com.xlollx.songport.sync.QuotaMeter
import com.xlollx.songport.sync.Reorder
import com.xlollx.songport.sync.TitleParser
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * YouTube Music non ha un'API pubblica: usiamo YouTube Data API v3, le playlist sono le stesse.
 * Quota (dal 1 giugno 2026): 100 ricerche al giorno per progetto Google, in un secchio a parte,
 * piu' 10.000 unita' al giorno per tutto il resto (un inserimento 50, una lettura 1). Le ricerche
 * non consumano piu' unita': ~100 brani nuovi al giorno per TUTTI gli utenti dell'app, limitati
 * dalle ricerche, finche' Google non alza la quota. Vedi [QuotaMeter].
 * La cache degli abbinamenti (Store.matchCache) evita di ripetere le ricerche.
 */
class YouTubeProvider(override val slot: String = "") : OAuthProvider() {
    override val serviceId = SERVICE
    override val revokeUrl = "https://myaccount.google.com/permissions"
    override val displayName = "YouTube Music (Google API)"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_youtube_api"
    override val familyName: String get() = "YouTube Music"
    override val brandColor = 0xFFFF0000
    override val noteName = "provider_note_youtube"
    // Liked songs: the videos the account liked, the music ones (issue #30). Liking or unliking one
    // costs 50 quota units, as a playlist write does.
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    // A liked video that does not look like a song (category, title) is left out of that list, and counted.
    override val listsEveryLike = false
    /** The liked videos the last whole reading left out, by whose they are (a server has several people). */
    private val likesLeftOut = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Int>())
    override fun notSongs(ctx: Env, playlistId: String): Int = if (playlistId == MusicProvider.LIKED_ID) likesLeftOut[ctx.store] ?: 0 else 0

    override val setupGuide = SetupGuide(
        // Google's "Personal mode" (28/11/2026): project and Desktop client in one page, nothing to verify,
        // publish or list as test user, no weekly sign-out; only the Gmail that made it signs in with it.
        dashboardUrl = "https://console.cloud.google.com/auth/overview/personal?clientType=desktop",
        whyName = "setup_why_youtube",
        stepsArrayName = "setup_steps_youtube",
        fieldLabelName = "setup_field_client_id",
        needsSecret = true,
        stepUrls = listOf(
            "https://console.cloud.google.com/auth/overview/personal?clientType=desktop",
            "https://console.cloud.google.com/flows/enableapi?apiid=youtube.googleapis.com",
            null,
            null,
            // The long way (a key for several Google accounts, or when Personal mode is not offered) and every Google error with its fix.
            "https://trackhop.org/guide/youtube-google-key#the-long-way",
        ),
        // The seven steps used before Personal mode: still valid, opened under the quick ones.
        longStepsArrayName = "setup_steps_youtube_long",
        longStepUrls = listOf(
            "https://console.cloud.google.com/projectcreate",
            "https://console.cloud.google.com/apis/library/youtube.googleapis.com",
            "https://console.cloud.google.com/auth/overview",
            "https://console.cloud.google.com/auth/audience",
            "https://console.cloud.google.com/auth/clients/create",
            "https://trackhop.org/guide/youtube-google-key#the-long-way",
            "https://console.cloud.google.com/auth/branding",
        ),
    )

    override val defaultClientId: String get() = BuildDefaults["GOOGLE_CLIENT_ID"]
    override val authorizeEndpoint = "https://accounts.google.com/o/oauth2/v2/auth"
    override val tokenEndpoint = "https://oauth2.googleapis.com/token"
    override val scopes = "https://www.googleapis.com/auth/youtube"
    // prompt=consent garantisce il refresh token anche ai riaccessi successivi. select_account: Google's
    // chooser every time, where a brand account's channel is picked (#41; the API has no channel switch).
    override val extraAuthParams = mapOf("access_type" to "offline", "prompt" to "consent select_account")
    // Every sign-in: Google shows the account chooser instead of reusing the signed-in one.
    override val switchAccountParams = mapOf("prompt" to "consent select_account")

    // Client Android della build: Google impone lo schema "client id invertito" (nel manifest).
    override fun redirectUri(ctx: Env) = "${BuildDefaults["GOOGLE_REDIRECT_SCHEME"]}:/oauth2redirect"

    override fun isConfigured(ctx: Env) = clientId(ctx).isNotBlank()

    /**
     * Con le credenziali dell'utente si usa il flusso "installed app": client OAuth di tipo
     * Desktop e redirect su 127.0.0.1, perche' un client Desktop non accetta schemi personalizzati.
     * Cosi' la quota giornaliera YouTube consumata e' quella del progetto Google dell'utente,
     * non quella (condivisa da tutti) della build.
     */
    override fun startAuth(ctx: Env) {
        ctx.startAuth(this, if (ownClientId(ctx) != null) AuthMode.LOOPBACK else AuthMode.BROWSER)
    }



    /** Ogni chiamata ha un costo in unita' di quota: lo registriamo per mostrarlo all'utente. */
    private suspend fun counted(ctx: Env, cost: Long, call: suspend () -> JsonElement): JsonElement {
        val r = call()
        QuotaMeter.add(ctx, serviceId, cost)
        return r
    }

    override suspend fun enrichAccount(ctx: Env, t: Tokens): Tokens {
        val j = api(ctx, "GET", "$API/channels?part=snippet&mine=true")
        val ch = j["items"][0]
        return t.copy(userId = ch["id"].str ?: "", userName = ch["snippet"]["title"].str ?: "")
    }

    /**
     * True when the signed-in channel holds neither a playlist nor a liked video: right after sign-in,
     * the hint that the music may be on another profile (a brand account), which only Google's own
     * chooser can pick. Two reads, 1 quota unit each; false when either cannot be read.
     */
    suspend fun looksEmpty(ctx: Env): Boolean = runCatching {
        val playlists = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlists?part=id&mine=true&maxResults=1") }
        if (playlists["items"].arr.isNotEmpty() || (playlists["pageInfo"]["totalResults"].int ?: 0) > 0) return@runCatching false
        val liked = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=id&myRating=like&maxResults=1") }
        liked["items"].arr.isEmpty() && (liked["pageInfo"]["totalResults"].int ?: 0) == 0
    }.getOrDefault(false)

    private fun quotaExceeded(resp: HttpResponse): Boolean =
        runCatching { parseJson(resp.body)["error"]["errors"][0]["reason"].str }.getOrNull() == "quotaExceeded"

    override fun noRetry(resp: HttpResponse): com.xlollx.songport.model.NoRetry? =
        if (quotaExceeded(resp)) com.xlollx.songport.model.DailyLimit(QuotaMeter.renewsAt()) else null

    /**
     * The day's quota used up: said with the time it renews at, where the user is. A Google account without
     * a YouTube channel (404 channelNotFound): it needs one before any playlist.
     */
    override fun friendlyApiError(ctx: Env, resp: HttpResponse): String? {
        if (quotaExceeded(resp)) return runCatching { ctx.text("yt_quota_used", displayName, QuotaMeter.renewsAt()) }.getOrNull()
        if (resp.code != 404) return null
        val e = runCatching { parseJson(resp.body)["error"] }.getOrNull()
        val notFound = e["errors"][0]["reason"].str == "channelNotFound" || e["message"].str?.contains("Channel not found", true) == true
        if (!notFound) return null
        return runCatching { ctx.text("yt_no_channel", displayName) }.getOrNull()
            ?: "$displayName: this Google account has no YouTube channel yet. Open youtube.com with it, choose Create a channel, then try again."
    }

    override fun errorMessage(resp: HttpResponse): String {
        val e = runCatching { parseJson(resp.body)["error"] }.getOrNull()
        if (quotaExceeded(resp)) return "the daily YouTube API quota (a limit set by Google, not by Trackhop) is used up; it resets at midnight Pacific time"
        return e["message"].str ?: super.errorMessage(resp)
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = listed(ctx, "mine=true")

    override fun readsProfiles(ctx: Env): Boolean = isConnected(ctx)

    /** A channel, by its id or its @name (channels.list), and its playlists (playlists.list with channelId): two reads of the quota. */
    override suspend fun publicProfile(ctx: Env, id: String): PublicProfile {
        val by = if (id.startsWith("@")) "forHandle" else "id"
        val c = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/channels?part=snippet&$by=${Http.enc(id)}") }["items"][0]
        val channel = c["id"].str ?: throw ProviderException(ctx.text("profile_empty", id))
        return PublicProfile(channel, c["snippet"]["title"].str ?: id, listed(ctx, "channelId=${Http.enc(channel)}").filter { it.isPublic != false })
    }

    private suspend fun listed(ctx: Env, whose: String): List<Playlist> {
        val out = ArrayList<Playlist>()
        var page: String? = null
        var total: Int? = null
        var unreadable = 0
        do {
            val j = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlists?part=snippet,contentDetails,status&$whose&maxResults=50" +
                (page?.let { "&pageToken=$it" } ?: "")) }
            if (total == null) total = j["pageInfo"]["totalResults"].int
            for (p in j["items"].arr) {
                out += Playlist(
                    id = p["id"].str ?: run { unreadable++; null } ?: continue,
                    name = p["snippet"]["title"].str ?: "",
                    trackCount = p["contentDetails"]["itemCount"].int ?: -1,
                    imageUrl = thumbnail(p["snippet"]),
                    isPublic = p["status"]["privacyStatus"].str?.let { it == "public" },
                    byLink = p["status"]["privacyStatus"].str == "unlisted",
                )
            }
            page = j["nextPageToken"].str
        } while (page != null)
        ConnectorLog.listed(ctx, this, "playlists", out.size, total, unreadable)
        return out
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        val p = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlists?part=snippet,contentDetails&id=$playlistId") }["items"][0]
        return Playlist(playlistId, p["snippet"]["title"].str ?: playlistId, p["contentDetails"]["itemCount"].int ?: -1, ownedByMe = false, description = p["snippet"]["description"].str.orEmpty(), imageUrl = thumbnail(p["snippet"]))
    }

    /**
     * A playlist's picture from its snippet's thumbnails (a video's frame): the 320 x 180 one first,
     * the only size with no black bars above and below that is always listed and small enough for
     * a list of pictures. An empty playlist lists YouTube's grey "no thumbnail" image: none then,
     * so the picker shows its own tile.
     */
    internal fun thumbnail(snippet: kotlinx.serialization.json.JsonElement?): String? {
        val t = snippet["thumbnails"]
        return listOf("medium", "high", "default", "standard", "maxres").firstNotNullOfOrNull { t[it]["url"].str?.takeIf { u -> u.isNotBlank() } }
            ?.takeUnless { it.contains("no_thumbnail") }
    }

    private suspend fun isEmptyPlaylist(ctx: Env, playlistId: String): Boolean {
        val j = runCatching { counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlists?part=contentDetails&id=$playlistId") } }.getOrNull()
        val p = j["items"].arr.firstOrNull() ?: return false
        return (p["contentDetails"]["itemCount"].int ?: -1) == 0
    }

    /** By playlist, the videos of its last listing that are private or deleted. */
    private val gone = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    override fun stillCounted(playlistId: String): List<String> = gone[playlistId].orEmpty()

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.LIKED_ID) return likedTracks(ctx)
        val unplayable = ArrayList<String>()
        gone -= playlistId
        data class Raw(val itemId: String, val videoId: String, val title: String, val channel: String?)
        val raws = ArrayList<Raw>()
        var page: String? = null
        do {
            val j = itemsPage(ctx, playlistId, page) ?: return emptyList()
            for (item in j["items"].arr) {
                val vid = item["contentDetails"]["videoId"].str ?: continue
                val title = item["snippet"]["title"].str ?: continue
                if (title == "Private video" || title == "Deleted video") { unplayable += vid; continue }
                raws += Raw(item["id"].str ?: continue, vid, title, item["snippet"]["videoOwnerChannelTitle"].str)
            }
            page = j["nextPageToken"].str
        } while (page != null)
        gone[playlistId] = unplayable

        // Durate (1 unita' di quota ogni 50 video): migliorano molto l'abbinamento.
        val durations = HashMap<String, Long>()
        raws.map { it.videoId }.distinct().chunked(50).forEach { ids ->
            val j = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=contentDetails&id=${ids.joinToString(",")}") }
            for (v in j["items"].arr) {
                val id = v["id"].str ?: continue
                durations[id] = Durations.parseIso8601(v["contentDetails"]["duration"].str)
            }
        }
        return raws.map { r ->
            val (title, artists) = TitleParser.parseYouTube(r.title, r.channel)
            Track(id = r.videoId, title = title, artists = artists, durationMs = durations[r.videoId] ?: 0, itemId = r.itemId)
        }
    }

    /** One page of a playlist's entries (fifty); null for an empty playlist. */
    private suspend fun itemsPage(ctx: Env, playlistId: String, page: String?): JsonElement? = try {
        counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=$playlistId" +
            (page?.let { "&pageToken=$it" } ?: "")) }
    } catch (e: ProviderException) {
        // The Data API answers 404 "playlist cannot be found" for a playlist that exists but is
        // empty (typically one just created). Check the playlist itself before giving up.
        if (page == null && e.message?.contains("cannot be found") == true && isEmptyPlaylist(ctx, playlistId)) {
            ctx.log(id, "playlist $playlistId is empty; YouTube reports it as not found")
            null
        } else throw e
    }

    /**
     * Page after page, stopping at the last wanted track; the entries without the durations
     * (a removal needs only the entry id), so no quota spent on them.
     */
    override suspend fun findEntries(ctx: Env, playlistId: String, tracks: List<Track>, seen: (List<Track>) -> Unit): List<Track> {
        if (playlistId == MusicProvider.LIKED_ID) return super.findEntries(ctx, playlistId, tracks, seen)
        return MusicProvider.entriesInPages(tracks, seen) { page ->
            val j = itemsPage(ctx, playlistId, page) ?: return@entriesInPages emptyList<Track>() to null
            j["items"].arr.mapNotNull { item ->
                val vid = item["contentDetails"]["videoId"].str ?: return@mapNotNull null
                val title = item["snippet"]["title"].str ?: return@mapNotNull null
                if (title == "Private video" || title == "Deleted video") return@mapNotNull null
                val (name, artists) = TitleParser.parseYouTube(title, item["snippet"]["videoOwnerChannelTitle"].str)
                Track(id = vid, title = name, artists = artists, itemId = item["id"].str ?: return@mapNotNull null)
            } to j["nextPageToken"].str
        }
    }

    override val keepsEntryIds: Boolean get() = true
    override fun entryProof(playlistId: String) = if (MusicProvider.isLibrary(playlistId)) MusicProvider.EntryProof.NONE else MusicProvider.EntryProof.ENTRY_ID

    override val detectsUnplayable: Boolean get() = true
    override fun listsUnplayable(playlistId: String): Boolean = false

    /**
     * Entries YouTube shows as "Private video" or "Deleted video", and videos the API no longer
     * lists at all. The position counts every entry of the playlist, placeholders included. One
     * quota unit per page and one per fifty videos.
     */
    override suspend fun unplayable(ctx: Env, playlistId: String): List<UnplayableEntry> {
        if (MusicProvider.isLibrary(playlistId)) return emptyList()
        data class Raw(val index: Int, val itemId: String, val videoId: String, val title: String, val channel: String?)
        val raws = ArrayList<Raw>()
        var page: String? = null
        var index = 0
        do {
            val j = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=$playlistId" +
                (page?.let { "&pageToken=$it" } ?: "")) }
            for (item in j["items"].arr) {
                val vid = item["contentDetails"]["videoId"].str ?: continue
                raws += Raw(index++, item["id"].str ?: continue, vid, item["snippet"]["title"].str ?: "", item["snippet"]["videoOwnerChannelTitle"].str)
            }
            page = j["nextPageToken"].str
        } while (page != null)
        // Which of the videos the API still knows: a deleted one is simply missing from the answer.
        val known = HashSet<String>()
        raws.map { it.videoId }.distinct().chunked(50).forEach { ids ->
            val j = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=id&id=${ids.joinToString(",")}") }
            j["items"].arr.mapNotNullTo(known) { it["id"].str }
        }
        return raws.mapNotNull { r ->
            val reason = when {
                r.title == "Private video" -> Unplayable.REASON_PRIVATE
                r.title == "Deleted video" || r.videoId !in known -> Unplayable.REASON_DELETED
                else -> return@mapNotNull null
            }
            val (title, artists) = TitleParser.parseYouTube(r.title, r.channel)
            val named = r.title.isNotBlank() && r.title != "Private video" && r.title != "Deleted video"
            UnplayableEntry(Track(id = r.videoId, title = title, artists = artists, itemId = r.itemId, available = false), r.index, reason, named = named)
        }
    }

    /** Fifty videos a unit of quota. One that YouTube has, ready and not private, plays; one blocked in some countries may not play here: not said. */
    override suspend fun offers(ctx: Env, ids: Collection<String>): Map<String, Offer> {
        val out = HashMap<String, Offer>()
        ids.distinct().chunked(50).forEach { chunk ->
            val found = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=status,contentDetails&id=${chunk.joinToString(",") { Http.enc(it) }}") }["items"].arr.associateBy { it["id"].str }
            chunk.forEach { id ->
                val v = found[id]
                out[id] = when {
                    v == null || v["status"]["privacyStatus"].str == "private" -> Offer.UNAVAILABLE
                    v["status"]["uploadStatus"].str == "processed" && v["status"]["privacyStatus"].str != null && v["contentDetails"]["regionRestriction"].isNullish() -> Offer.PLAYABLE
                    else -> Offer.UNKNOWN
                }
            }
        }
        return out
    }

    override suspend fun track(ctx: Env, trackId: String): Track? {
        val v = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=snippet,contentDetails&id=${Http.enc(trackId)}") }
        val item = v["items"].arr.firstOrNull() ?: return null
        val (title, artists) = TitleParser.parseYouTube(item["snippet"]["title"].str ?: "", item["snippet"]["channelTitle"].str)
        return Track(id = trackId, title = title, artists = artists, durationMs = Durations.parseIso8601(item["contentDetails"]["duration"].str))
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://www.youtube.com/results?search_query=" + Http.enc(query)

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val q = (track.artists.take(2) + track.title).joinToString(" ")
        // search.list has its own bucket since 2026-06-01 (100 calls a day): no units, one search.
        val s = api(ctx, "GET", "$API/search?part=snippet&type=video&videoCategoryId=10&maxResults=5&q=${Http.enc(q)}").also { QuotaMeter.addSearch(ctx, serviceId) }
        val ids = s["items"].arr.mapNotNull { it["id"]["videoId"].str }
        if (ids.isEmpty()) return emptyList()
        val v = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=snippet,contentDetails&id=${ids.joinToString(",")}") }
        return v["items"].arr.mapNotNull { item ->
            val id = item["id"].str ?: return@mapNotNull null
            val channel = item["snippet"]["channelTitle"].str
            val (title, artists) = TitleParser.parseYouTube(item["snippet"]["title"].str ?: "", channel)
            // YouTube's own channels, "Artist - Topic", hold the songs as the records have them, with a still picture.
            Track(id = id, title = title, artists = artists, durationMs = Durations.parseIso8601(item["contentDetails"]["duration"].str))
                .also { if (channel?.trim()?.endsWith(" - Topic") == true) songs.add(id) }
        }
    }

    /** Of the videos the searches brought, those on a "- Topic" channel: the songs. */
    private val songs: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Boolean>() {
        // The latest only: many times what a day's searches bring.
        override fun removeEldestEntry(eldest: Map.Entry<String, Boolean>) = size > SONGS_KEPT
    }))
    override val hasVideos: Boolean get() = true
    /** Among what the search brought: another one would cost one of the day's hundred. */
    override suspend fun ofMedia(ctx: Env, track: Track, found: List<Track>, video: Boolean): List<Track> = found.filter { (it.id in songs) != video }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val j = counted(ctx, QuotaMeter.COST_WRITE) { api(ctx, "POST", "$API/playlists?part=snippet,status",
            jsonObj(
                "snippet" to mapOf("title" to name, "description" to description),
                "status" to mapOf("privacyStatus" to "private"),
            )) }
        return Playlist(j["id"].str ?: throw ProviderException("YouTube: playlist not created"), name, 0)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) return upToQuota(tracks) { rate(ctx, listOf(it), "like") }
        upToQuota(tracks) { t ->
            var attempt = 0
            while (true) {
                try {
                    counted(ctx, QuotaMeter.COST_WRITE) { api(ctx, "POST", "$API/playlistItems?part=snippet",
                        jsonObj("snippet" to mapOf(
                            "playlistId" to playlistId,
                            "resourceId" to mapOf("kind" to "youtube#video", "videoId" to t.id),
                        ))) }
                    break
                } catch (e: ProviderException) {
                    // A 409 "The operation was aborted" (or a 503) is YouTube refusing an insert that
                    // came too close to the one before on the same playlist: the same insert a moment
                    // later goes through.
                    if ((e.code != 409 && e.code != 503) || ++attempt > INSERT_RETRIES) throw e
                    ctx.log(id, "YouTube aborted adding a video (${e.code}): trying again, ${attempt} of $INSERT_RETRIES")
                    kotlinx.coroutines.delay(2_000L * attempt)
                }
            }
        }
    }

    private val INSERT_RETRIES = 3

    /** [add] for each of [tracks]: with the day's quota used up part way, those before it are in and only the rest is left. */
    private suspend fun upToQuota(tracks: List<Track>, add: suspend (Track) -> Unit) {
        for ((i, t) in tracks.withIndex()) try { add(t) } catch (e: ProviderException) {
            if (i == 0 || e.cause !is com.xlollx.songport.model.DailyLimit) throw e
            throw com.xlollx.songport.model.AddsLimited(tracks.drop(i).mapTo(LinkedHashSet()) { it.id }, e.message.orEmpty(), cause = e.cause)
        }
    }

    /**
     * The playlist's snippet as it is, with [title] and [description] in place of its own when given
     * (an empty [description] is sent, and takes the description away). An update replaces the whole
     * part it names: what it leaves out (the description) would be erased.
     */
    private suspend fun snippet(ctx: Env, playlistId: String, title: String? = null, description: String? = null): Map<String, Any?> {
        val s = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlists?part=snippet&id=$playlistId") }["items"][0]["snippet"]
        val current = s["title"].str ?: throw ProviderException("$displayName: playlist $playlistId not found")
        return mapOf("title" to (title ?: current), "description" to (description ?: s["description"].str), "defaultLanguage" to s["defaultLanguage"].str, "tags" to s["tags"])
            .filterValues { !it.isNullish() }
    }

    private fun Any?.isNullish(): Boolean = this == null || this is kotlinx.serialization.json.JsonNull

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        val snippet = snippet(ctx, playlistId, title = name)
        counted(ctx, QuotaMeter.COST_WRITE) {
            api(ctx, "PUT", "$API/playlists?part=snippet", jsonObj("id" to playlistId, "snippet" to snippet))
        }
    }

    override val canSetDescription: Boolean get() = canWrite

    /** YouTube refuses a description with "<" or ">" (HTTP 400) and takes 5000 bytes of it, not characters. */
    override fun takesDescription(text: String): Boolean =
        !text.contains('<') && !text.contains('>') && text.toByteArray(Charsets.UTF_8).size <= DESCRIPTION_MAX_BYTES

    /**
     * The sentence is a nicety, not worth quota the tracks need: both the read (a unit) and the write
     * (fifty) wait for another day once the day's estimate passes [DESCRIPTION_QUOTA_SHARE] percent.
     */
    private fun descriptionQuotaLeft(ctx: Env) {
        val used = QuotaMeter.used(ctx.store.data, serviceId)
        if (used + QuotaMeter.COST_LIST + QuotaMeter.COST_WRITE > QuotaMeter.YOUTUBE_DAILY * DESCRIPTION_QUOTA_SHARE / 100) {
            throw ProviderException("$displayName: description not changed, the day's quota is kept for the tracks")
        }
    }

    override suspend fun playlistDescription(ctx: Env, playlistId: String): String? {
        descriptionQuotaLeft(ctx)
        val s = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/playlists?part=snippet&id=$playlistId") }["items"][0]["snippet"]
        // No title: not the playlist (a list with no item for it), so no description to go by.
        if (s["title"].str == null) return null
        return s["description"].str.orEmpty()
    }

    override suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
        descriptionQuotaLeft(ctx)
        val snippet = snippet(ctx, playlistId, description = description)
        counted(ctx, QuotaMeter.COST_WRITE) {
            api(ctx, "PUT", "$API/playlists?part=snippet", jsonObj("id" to playlistId, "snippet" to snippet))
        }
    }

    /** An update must carry the title as well, so the current snippet is read first. */
    override val canSetVisibility: Boolean get() = true
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) = setPrivacy(ctx, playlistId, if (public) "public" else "private")
    override val canOpenByLink: Boolean get() = true
    override suspend fun openPlaylistByLink(ctx: Env, playlistId: String) = setPrivacy(ctx, playlistId, "unlisted")

    private suspend fun setPrivacy(ctx: Env, playlistId: String, privacy: String) {
        val snippet = snippet(ctx, playlistId)
        counted(ctx, QuotaMeter.COST_WRITE) {
            api(ctx, "PUT", "$API/playlists?part=snippet,status", jsonObj(
                "id" to playlistId, "snippet" to snippet, "status" to mapOf("privacyStatus" to privacy),
            ))
        }
    }

    /**
     * A playlist's picture: its "hero" image through playlistImages, the image itself in a
     * multipart upload (the scope the sign-in already has). The playlist's current one is looked
     * up first (a unit of quota), then replaced or added (fifty units, as any write). A cover is a
     * nicety: it is not set once the day's estimated quota leaves too little for the tracks.
     */
    override val canSetCover: Boolean get() = true
    override val coverIsV2: Boolean get() = true

    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) {
        val used = QuotaMeter.used(ctx.store.data, serviceId)
        if (used + QuotaMeter.COST_LIST + QuotaMeter.COST_WRITE > QuotaMeter.YOUTUBE_DAILY * COVER_QUOTA_SHARE / 100) {
            throw ProviderException("$displayName: cover not set, the day's quota is kept for the tracks")
        }
        val listed = authorized(ctx, "GET", "$API/playlistImages?part=id&parent=${Http.enc(playlistId)}", null)
        QuotaMeter.add(ctx, serviceId, QuotaMeter.COST_LIST)
        if (!listed.ok) throw ProviderException("$displayName: cover not set (HTTP ${listed.code}: ${errorMessage(listed).take(120)})")
        val current = parseJson(listed.body)["items"][0]["id"].str
        val meta = jsonObj(*listOfNotNull(current?.let { "id" to it }).toTypedArray(),
            "snippet" to mapOf("playlistId" to playlistId, "type" to "hero"))
        val body = okhttp3.MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(jpeg.toRequestBody("image/jpeg".toMediaType()))
            .build()
        val resp = authorized(ctx, if (current != null) "PUT" else "POST", "$UPLOAD/playlistImages?part=snippet&uploadType=multipart", body)
        QuotaMeter.add(ctx, serviceId, QuotaMeter.COST_WRITE)
        if (!resp.ok) throw ProviderException("$displayName: cover not set (HTTP ${resp.code}: ${errorMessage(resp).take(120)})")
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        counted(ctx, QuotaMeter.COST_WRITE) { api(ctx, "DELETE", "$API/playlists?id=$playlistId") }
    }

    /**
     * The account's liked videos (videos.list myRating=like, 1 unit a page of 50), keeping the music
     * ones: those in YouTube's Music category, which is where YouTube Music's own likes land.
     */
    private suspend fun likedTracks(ctx: Env): List<Track> {
        val out = ArrayList<Track>()
        var liked = 0
        var page: String? = null
        do {
            val j = counted(ctx, QuotaMeter.COST_LIST) { api(ctx, "GET", "$API/videos?part=snippet,contentDetails&myRating=like&maxResults=50" +
                (page?.let { "&pageToken=$it" } ?: "")) }
            out += likedFrom(j)
            liked += j["items"].arr.size
            page = j["nextPageToken"].str
        } while (page != null)
        likesLeftOut[ctx.store] = liked - out.size
        return out
    }

    private suspend fun rate(ctx: Env, tracks: List<Track>, rating: String) {
        for (t in tracks) counted(ctx, QuotaMeter.COST_WRITE) { api(ctx, "POST", "$API/videos/rate?id=${Http.enc(t.id)}&rating=$rating") }
    }

    override val removesSingleEntry: Boolean get() = true
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) return rate(ctx, tracks, "none")
        for (t in tracks) {
            val itemId = t.itemId ?: continue
            counted(ctx, QuotaMeter.COST_WRITE) { api(ctx, "DELETE", "$API/playlistItems?id=$itemId") }
        }
    }

    /** An entry is taken off by its own id: one listed without it cannot be, and is said to be still there. */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        removeTracks(ctx, playlistId, tracks)
        if (MusicProvider.isLibrary(playlistId)) return emptySet()
        return tracks.filter { it.itemId == null }.mapTo(LinkedHashSet()) { it.id }
    }

    /**
     * Puts the entries in [ordered]'s order with playlistItems.update (`snippet.position`), the
     * fewest moves ([Reorder.moves]); only where a sync keeps the source's order. Each move costs a
     * write (50 units), so the moves are counted first: when the day's quota as [QuotaMeter] counts
     * it would not cover them all, none is made and the order stays as it is ([Reorder.Skipped],
     * logged). Positions count every entry, the private and deleted videos [tracks] leaves out
     * included, so the whole playlist is read for them (one unit a page).
     */
    override val canReorder: Boolean get() = true
    override val reorderIsV2: Boolean get() = true
    override val movesCostQuota: Boolean get() = true
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        if (MusicProvider.isLibrary(playlistId)) return
        if (!MusicProvider.addsInOrder()) throw Reorder.Skipped("YouTube: moves cost quota, made only for a sync that keeps the order")
        if (current.any { it.itemId.isNullOrEmpty() } || ordered.any { it.itemId.isNullOrEmpty() }) throw Reorder.Skipped("YouTube: an entry without its item id")
        val listed = current.map { it.itemId!! }
        val wanted = ordered.map { it.itemId!! }
        if (wanted.toSet() != listed.toSet() || wanted.size != listed.size) throw Reorder.Skipped("YouTube: the order asked for is not the playlist's entries")
        if (Reorder.moves(listed, wanted).isEmpty()) return
        val all = ArrayList<Pair<String, String>>() // entry id to video id, every entry in playlist order
        var page: String? = null
        do {
            val j = itemsPage(ctx, playlistId, page) ?: break
            for (item in j["items"].arr) {
                val itemId = item["id"].str ?: continue
                all += itemId to (item["contentDetails"]["videoId"].str ?: item["snippet"]["resourceId"]["videoId"].str ?: "")
            }
            page = j["nextPageToken"].str
        } while (page != null)
        val ids = all.map { it.first }
        val shown = listed.toHashSet()
        if (ids.filter { it in shown } != listed) throw Reorder.Skipped("YouTube: the playlist changed while it was being reordered")
        // The wanted order in the places of the entries listed; the others stay where they are.
        val queue = ArrayDeque(wanted)
        val desired = ids.map { if (it in shown) queue.removeFirst() else it }
        val moves = Reorder.moves(ids, desired)
        if (moves.isEmpty()) return
        val cost = moves.size * QuotaMeter.COST_WRITE
        val used = QuotaMeter.used(ctx.store.data, serviceId)
        if (used + cost > QuotaMeter.YOUTUBE_DAILY) throw Reorder.Skipped("YouTube: ${moves.size} moves need $cost quota units, $used of ${QuotaMeter.YOUTUBE_DAILY} counted today")
        val video = all.toMap()
        val cur = ids.toMutableList()
        for ((from, to) in moves) {
            val item = cur.removeAt(from)
            cur.add(to, item)
            val videoId = video[item].orEmpty().ifEmpty { throw Reorder.Skipped("YouTube: entry $item has no video id") }
            try {
                counted(ctx, QuotaMeter.COST_WRITE) {
                    api(ctx, "PUT", "$API/playlistItems?part=snippet", jsonObj("id" to item, "snippet" to mapOf(
                        "playlistId" to playlistId, "resourceId" to mapOf("kind" to "youtube#video", "videoId" to videoId), "position" to to,
                    )))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                throw Reorder.Skipped("YouTube: ${e.message?.take(160) ?: e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        const val SERVICE = "youtube"
        internal const val SONGS_KEPT = 5_000
        private const val API = "https://www.googleapis.com/youtube/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/youtube/v3"
        /** A cover is set only while the day's estimated quota stays under this share (percent) of the limit. */
        private const val COVER_QUOTA_SHARE = 80
        /** A description is read and written only while the day's estimated quota stays under this share (percent) of the limit. */
        private const val DESCRIPTION_QUOTA_SHARE = 25
        /** What YouTube takes in a playlist's description, in UTF-8 bytes. */
        private const val DESCRIPTION_MAX_BYTES = 5000

        /** The music videos of a page of videos.list (category 10, "Music"), as tracks. */
        internal fun likedFrom(page: JsonElement): List<Track> = page["items"].arr.mapNotNull { v ->
            val id = v["id"].str ?: return@mapNotNull null
            if (v["snippet"]["categoryId"].str != "10") return@mapNotNull null
            val raw = v["snippet"]["title"].str ?: return@mapNotNull null
            val ms = Durations.parseIso8601(v["contentDetails"]["duration"].str)
            if (!looksLikeASong(raw, ms)) return@mapNotNull null
            val (title, artists) = TitleParser.parseYouTube(raw, v["snippet"]["channelTitle"].str)
            Track(id = id, title = title, artists = artists, durationMs = ms)
        }

        /** Words in a Music video's title that say it is about a song, not the song (an interview, a trailer). */
        private val NOT_A_SONG = Regex(
            """\b(interview|trailer|teaser|behind the scenes|making of|track by track|track inspiration|documentary|reaction|reacts?|podcast|livestream|live stream|unboxing|vlog|tutorial|lesson|how to play|guitar cover lesson|full album|full concert|album review|q&a)\b""",
            RegexOption.IGNORE_CASE,
        )

        /**
         * A liked Music video that is a song: not one whose title says it is something else, and between
         * 30 seconds and 15 minutes (a short is a clip; a long one a concert, an album or a mix).
         */
        internal fun looksLikeASong(title: String, durationMs: Long): Boolean {
            if (NOT_A_SONG.containsMatchIn(title)) return false
            if (durationMs in 1 until 30_000) return false
            if (durationMs > 15 * 60_000L) return false
            return true
        }
    }
}
