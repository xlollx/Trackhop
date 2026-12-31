package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PublicProfile
import kotlinx.serialization.json.JsonElement

/**
 * ListenBrainz (https://listenbrainz.readthedocs.io): API aperta senza chiave. Espone le playlist
 * dell'utente (formato JSPF) e i brani "amati" (feedback +1). With the user token (2.2) it is also a
 * destination: playlists made, renamed, deleted, filled and emptied by MusicBrainz recording id
 * (the metadata lookup finds it, the matcher's usual threshold decides), and loved tracks written.
 */
class ListenBrainzProvider(override val slot: String = "") : CredentialsProvider(), NowPlaying {
    override val serviceId = SERVICE
    override val displayName = "ListenBrainz"
    override val brandColor = 0xFFEB743B
    override val noteName = "provider_note_listenbrainz"
    override val beta = true
    /** Writes need the user token: loved tracks, and (2.2) the user's own playlists. */
    override val canWrite = true
    override val canCreatePlaylists = true
    /** A removal names the entry by its position, checked again against the playlist just before. */
    override val removesSingleEntry: Boolean get() = true
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsRecent = true
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = true, needsSecret = true, secretLabelName = "login_token_optional",
        hintName = "login_hint_listenbrainz", secretOptional = true,
    )

    private suspend fun api(ctx: Env, path: String, method: String = "GET", body: JsonElement? = null, token: String? = null): JsonElement {
        val headers = HashMap<String, String>()
        headers["Accept"] = "application/json"
        token?.let { headers["Authorization"] = "Token $it" }
        // Several syncs (or this one's search and writes) share the user's window: a 429 is waited out
        // a few times over, each wait as long as the window still has to run.
        val resp = Http.send(method, "$API$path", headers, body?.let { Http.jsonBody(it.toString()) }, maxRateLimitRetries = 8)
        // ListenBrainz paces by window (X-RateLimit-*): the last call of a window waits for the next one,
        // so a long search never meets a 429.
        if (resp.header("X-RateLimit-Remaining") == "0") {
            val wait = resp.header("X-RateLimit-Reset-In")?.toLongOrNull()?.coerceIn(1, 60) ?: 5
            Http.pause(wait * 1000 + 250)
        }
        if (!resp.ok) {
            val why = runCatching { parseJson(resp.body)["error"].str ?: "" }.getOrElse { resp.body.take(160) }
            throw ProviderException("$displayName API ${resp.code}: $why")
        }
        // 204: statistics not computed yet (a new account): nothing, rather than a parse error.
        if (resp.code == 204 || resp.body.isBlank()) return kotlinx.serialization.json.JsonNull
        return parseJson(resp.body)
    }

    /**
     * What the user played most in [period], for the Wrapped: ListenBrainz's statistics of the
     * recordings and the artists, with their listens. Statistics not ready yet read as none.
     */
    suspend fun listening(ctx: Env, period: Listening.Period): Listening.Report {
        val range = Listening.listenBrainzRange(period) ?: unsupported(ctx)
        val user = Http.enc(creds(ctx).userName)
        val (tracks, totalTracks) = Listening.listenBrainzTracks(api(ctx, "/1/stats/user/$user/recordings?range=$range&count=${Listening.TOP}"))
        val (artists, totalArtists) = Listening.listenBrainzArtists(api(ctx, "/1/stats/user/$user/artists?range=$range&count=${Listening.TOP}"))
        // The month's plays and those of the month before, for the comparison: an extra, the Hopback stands without.
        val months = if (period != Listening.Period.MONTH || tracks.isEmpty()) null
            else try { Listening.listenBrainzMonths(api(ctx, "/1/stats/user/$user/listening-activity?range=$range")) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        val plays = months?.first ?: 0
        return Listening.Report(
            tracks, artists, totalTracks, totalArtists, totalPlays = plays, playsExact = plays > 0, countsExact = totalTracks > 0 && totalArtists > 0,
            playsBefore = months?.second ?: 0,
        )
    }

    private fun token(ctx: Env): String? = creds(ctx).extra["token"]?.takeIf { it.isNotBlank() }

    /** The user token given at sign-in, if any: the keyless playlist generator sends it to ListenBrainz's popularity API. */
    fun userToken(ctx: Env): String? = token(ctx)

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val name = user.trim()
        api(ctx, "/1/user/${Http.enc(name)}/playlists?count=1")
        val token = secret.trim()
        if (token.isNotEmpty()) {
            val v = api(ctx, "/1/validate-token", token = token)
            if (v["valid"].bool != true) throw ProviderException(ctx.text("listenbrainz_token_invalid"))
        }
        save(ctx, Tokens(accessToken = name, userName = name, extra = if (token.isEmpty()) emptyMap() else mapOf("token" to token)))
    }

    private fun mbidOf(identifier: String?): String? = identifier?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }

    override fun readsProfiles(ctx: Env): Boolean = isConnected(ctx)

    /** The playlists of any user, without the token: what anyone is shown. */
    override suspend fun publicProfile(ctx: Env, id: String): PublicProfile = PublicProfile(id, id, listed(ctx, id, null).filter { it.ownedByMe })

    /** The playlists of the user [name]; [Playlist.ownedByMe] says which are that user's own. */
    private suspend fun listed(ctx: Env, name: String, token: String?): List<Playlist> {
        val user = Http.enc(name)
        val out = ArrayList<Playlist>()
        var offset = 0
        do {
            val j = api(ctx, "/1/user/$user/playlists?count=50&offset=$offset", token = token)
            val items = j["playlists"].arr
            for (p in items) {
                val pl = p["playlist"]
                val id = mbidOf(pl["identifier"].str) ?: continue
                val count = pl["extension"]["https://musicbrainz.org/doc/jspf#playlist"]["track_count"].int ?: pl["track"].arr.size
                // A playlist the user only collaborates on is written to as well, but it is not theirs.
                val creator = pl["creator"].str ?: pl["extension"][JSPF_PLAYLIST]["creator"].str
                out += Playlist(id, pl["title"].str ?: id, count, ownedByMe = creator == null || creator.equals(name, ignoreCase = true))
            }
            offset += items.size
        } while (items.size == 50 && offset < 1000)
        return out
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        // With the token the private playlists are listed too.
        val out = ArrayList(listed(ctx, creds(ctx).userName, token(ctx)))
        // The playlists ListenBrainz makes for the user (Weekly Jams, Weekly Exploration…): one entry
        // each, always the latest. Not answering leaves the list as it was, with a line in the log.
        // Offered from Trackhop 1.18 ([com.xlollx.songport.Features]); a sync that reads one goes on reading it.
        if (com.xlollx.songport.Features.v2) try {
            out += createdFor(ctx).map { (key, p) -> Playlist(CREATED_FOR + key, createdForName(p), -1, ownedByMe = false, description = MusicProvider.plainDescription(p["annotation"].str)) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            ctx.log(id, "playlists created for the user not read: ${e.message?.take(160) ?: e.javaClass.simpleName}")
        }
        return out
    }

    /**
     * The playlists created for the user (GET /1/user/{user}/playlists/createdfor, public, no token),
     * the latest of each kind (`algorithm_metadata.source_patch`, else the title before " for "),
     * those not expired yet, the latest first. Each kind is a source that renews itself: its id
     * ([CREATED_FOR] + kind) always reads the latest playlist of the kind.
     */
    private suspend fun createdFor(ctx: Env, expired: Boolean = false): List<Pair<String, JsonElement>> {
        val user = Http.enc(creds(ctx).userName)
        val all = ArrayList<JsonElement>()
        var offset = 0
        do {
            val items = api(ctx, "/1/user/$user/playlists/createdfor?count=100&offset=$offset")["playlists"].arr
            items.mapNotNullTo(all) { it["playlist"].takeIf { p -> mbidOf(p["identifier"].str) != null } }
            offset += items.size
        } while (items.size == 100 && offset < 300)
        val now = java.time.Instant.ofEpochMilli(System.currentTimeMillis())
        return all.groupBy { createdForKind(it) }.mapNotNull { (kind, list) ->
            val latest = list.maxByOrNull { it["date"].str.orEmpty() } ?: return@mapNotNull null
            val ends = com.xlollx.songport.sync.Durations.parseInstant(latest["extension"][JSPF_PLAYLIST]["additional_metadata"]["expires_at"].str)
            if (!expired && ends > 0 && ends < now.toEpochMilli()) null else kind to latest
        }.sortedByDescending { it.second["date"].str.orEmpty() }
    }

    private fun createdForKind(p: JsonElement?): String =
        p["extension"][JSPF_PLAYLIST]["additional_metadata"]["algorithm_metadata"]["source_patch"].str?.takeIf { it.isNotBlank() }
            ?: createdForName(p).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** "Weekly Jams for rob, week of 2026-11-10 Mon" is "Weekly Jams": the kind's name, the same every week. */
    private fun createdForName(p: JsonElement?): String {
        val title = p["title"].str.orEmpty().trim()
        return title.substringBefore(" for ").trim().ifEmpty { title }
    }

    /** The latest playlist of [kind] made for the user; null when there is none. */
    private suspend fun latestCreatedFor(ctx: Env, kind: String): JsonElement? =
        createdFor(ctx, expired = true).firstOrNull { it.first == kind }?.second

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        if (!playlistId.startsWith(CREATED_FOR)) return super.playlistInfo(ctx, playlistId)
        val p = latestCreatedFor(ctx, playlistId.removePrefix(CREATED_FOR)) ?: return super.playlistInfo(ctx, playlistId)
        return Playlist(playlistId, createdForName(p), ownedByMe = false, description = MusicProvider.plainDescription(p["annotation"].str))
    }

    /** The count of the loved tracks when the last reading of them stopped before their end (see [tracks]); null for a whole list. */
    @Volatile private var lovedCut: LikedCount? = null

    /** Only for a list cut at the most that are read: a whole one is not held to ListenBrainz's count, which no sync was until now. */
    override suspend fun likedCount(ctx: Env): LikedCount? = lovedCut

    /** A track's id here is its MusicBrainz recording id, when ListenBrainz knows it: a personal server then matches the tagged file. */
    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        read(ctx, playlistId).map { t -> com.xlollx.songport.sync.MusicBrainz.mbid(t.id)?.let { t.copy(mbids = listOf(it)) } ?: t }

    override suspend fun nowPlaying(ctx: Env): List<Playing> =
        listens(api(ctx, "/1/user/${Http.enc(creds(ctx).userName)}/playing-now")).map { Playing(it) }

    private fun listens(j: JsonElement): List<Track> = j["payload"]["listens"].arr.mapNotNull { l ->
        val md = l["track_metadata"]
        val title = md["track_name"].str ?: return@mapNotNull null
        Track(
            id = md["additional_info"]["recording_mbid"].str ?: md["mbid_mapping"]["recording_mbid"].str ?: "$title|${md["artist_name"].str}",
            title = title, artists = listOfNotNull(md["artist_name"].str), album = md["release_name"].str ?: "",
            durationMs = md["additional_info"]["duration_ms"].long ?: 0,
            addedAt = (l["listened_at"].long ?: 0) * 1000,
        )
    }

    private suspend fun read(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.RECENT_ID) {
            val user = Http.enc(creds(ctx).userName)
            val j = api(ctx, "/1/user/$user/listens?count=100")
            return listens(j).distinctBy { it.id }
        }
        if (playlistId == MusicProvider.LIKED_ID) {
            val user = Http.enc(creds(ctx).userName)
            val out = ArrayList<Track>()
            var offset = 0
            var full: Boolean
            var total: Long? = null
            lovedCut = null
            do {
                val j = api(ctx, "/1/feedback/user/$user/get-feedback?score=1&metadata=true&count=100&offset=$offset")
                // An empty answer ([api] reads it as nothing) is not the end of the loved tracks.
                if (j !is kotlinx.serialization.json.JsonObject) throw ProviderException("$displayName: the loved tracks came back empty at $offset: try again in a while")
                val items = j["feedback"].arr
                full = items.size == 100
                total = j["total_count"].long ?: total
                for (f in items) {
                    val md = f["track_metadata"]
                    val title = md["track_name"].str ?: continue
                    out += Track(
                        id = f["recording_mbid"].str ?: "$title|${md["artist_name"].str}",
                        title = title,
                        artists = listOfNotNull(md["artist_name"].str),
                        album = md["release_name"].str ?: "",
                        durationMs = md["additional_info"]["duration_ms"].long ?: 0,
                        addedAt = (f["created"].long ?: 0) * 1000,
                    )
                }
                offset += items.size
            } while (full && (offset < maxLoved || nearlyAll(total?.toInt(), out.size)))
            // More loved tracks than are read (a full last page, and no count that says it was the end): the
            // ones read go on with the count of them all ([likedCount]), so a sync adds from them and removes
            // nothing for the ones past the stop. With no count that says so, a list cut here would pass for
            // the whole one: not synced.
            if (full && total?.let { offset < it } != false) {
                val all = total?.toInt()
                if (all == null || !com.xlollx.songport.sync.answeredShort(all, out.size)) throw ProviderException("$displayName: more than $maxLoved loved tracks, and only that many can be read: a list cut there is not synced")
                ctx.log(id, "Loved tracks: ${out.size} of $all read, the most that are: nothing is removed for the rest")
                lovedCut = LikedCount(all)
            }
            return out
        }
        val mbid = if (!playlistId.startsWith(CREATED_FOR)) playlistId else {
            val kind = playlistId.removePrefix(CREATED_FOR)
            mbidOf(latestCreatedFor(ctx, kind)?.get("identifier").str)
                ?: throw ProviderException("$displayName: no playlist \"$kind\" made for ${creds(ctx).userName} now")
        }
        val pl = api(ctx, "/1/playlist/$mbid", token = token(ctx))["playlist"]
        return pl["track"].arr.withIndex().mapNotNull { (index, t) ->
            val title = t["title"].str ?: return@mapNotNull null
            val artists = t["extension"]["https://musicbrainz.org/doc/jspf#track"]["additional_metadata"]["artists"].arr
                .mapNotNull { it["artist_credit_name"].str }.ifEmpty { listOfNotNull(t["creator"].str) }
            Track(
                id = mbidOf(t["identifier"].arr.firstOrNull()?.str ?: t["identifier"].str) ?: "$title|${t["creator"].str}",
                title = title,
                artists = artists,
                album = t["album"].str ?: "",
                durationMs = t["duration"].long ?: 0,
                // The entry's position: what a removal names (see [removeTracks]).
                itemId = index.toString(),
            )
        }
    }

    /** MusicBrainz knows the recording: its MBID is what feedback is written against. */
    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val artist = track.artists.firstOrNull() ?: return emptyList()
        // The lookup wants the user token (since 2026) and its path ends with a slash (without, a 308).
        // Only a ListenBrainz target is searched, and writing its loved tracks needs the token anyway.
        val token = token(ctx) ?: throw ProviderException(ctx.text("listenbrainz_token_needed"))
        // The lookup matches names closely: the title as written first, then without its decorations
        // ("- Remastered 2011", "(feat. X)", "(with X)"), keeping case and apostrophes.
        var j: JsonElement? = null
        for (title in listOf(track.title, Matcher.plainTitle(track.title)).distinct()) {
            j = api(ctx, "/1/metadata/lookup/?artist_name=${Http.enc(artist)}&recording_name=${Http.enc(title)}", token = token)
            if (j["recording_mbid"].str != null) break
        }
        if (j == null) return emptyList()
        val mbid = j["recording_mbid"].str ?: return emptyList()
        return listOf(Track(
            id = mbid, title = j["recording_name"].str ?: track.title,
            artists = listOfNotNull(j["artist_credit_name"].str ?: artist), album = j["release_name"].str ?: "",
        ))
    }

    private fun needToken(ctx: Env): String = token(ctx) ?: throw ProviderException(ctx.text("listenbrainz_token_needed"))

    /** A private playlist (JSPF, POST /1/playlist/create): the user makes it public on ListenBrainz if they want. */
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val token = needToken(ctx)
        val jspf = mapOf(
            "title" to name,
            "annotation" to description.takeIf { it.isNotBlank() },
            "extension" to mapOf(JSPF_PLAYLIST to mapOf("public" to false)),
            "track" to emptyList<Any>(),
        ).filterValues { it != null }
        val j = api(ctx, "/1/playlist/create", "POST", jsonObj("playlist" to jspf), token)
        val id = j["playlist_mbid"].str ?: throw ProviderException("$displayName: playlist not created")
        return Playlist(id, name, 0)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        if (playlistId.startsWith(CREATED_FOR)) unsupported(ctx)
        val token = needToken(ctx)
        // An edit saves the collaborators it is sent ([] when none): a rename sends those the playlist has.
        val collaborators = api(ctx, "/1/playlist/$playlistId?fetch_metadata=false", token = token)["playlist"]["extension"][JSPF_PLAYLIST]["collaborators"]
            .arr.mapNotNull { it.str }
        val edit = if (collaborators.isEmpty()) mapOf("title" to name)
        else mapOf("title" to name, "extension" to mapOf(JSPF_PLAYLIST to mapOf("collaborators" to collaborators)))
        api(ctx, "/1/playlist/edit/$playlistId", "POST", jsonObj("playlist" to edit), token)
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        if (playlistId.startsWith(CREATED_FOR)) unsupported(ctx)
        api(ctx, "/1/playlist/$playlistId/delete", "POST", null, needToken(ctx))
    }

    /**
     * Recordings by MBID, [ADD_BATCH] a request (ListenBrainz's most); anything without an MBID cannot
     * go in, and is said so ([notRecordings]) once the others are in.
     */
    private suspend fun addToPlaylist(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId.startsWith(CREATED_FOR)) unsupported(ctx)
        val token = needToken(ctx)
        tracks.filter { MBID.matches(it.id) }.chunked(ADD_BATCH).forEach { chunk ->
            val items = chunk.map { mapOf("identifier" to "$RECORDING${it.id}") }
            api(ctx, "/1/playlist/$playlistId/item/add", "POST", jsonObj("playlist" to mapOf("track" to items)), token)
        }
        notRecordings(tracks)
    }

    /**
     * The tracks of an add that have no MusicBrainz recording id (a listen or a loved track
     * ListenBrainz never matched to one, taken as it is in a sync within the account) were left out:
     * refused, by id, so the sync lists them as not added instead of counting them in at every run.
     */
    private fun notRecordings(tracks: List<Track>) {
        val left = tracks.filterNot { MBID.matches(it.id) }
        if (left.isNotEmpty()) throw TracksRefused(left.associate { it.id to "$displayName has no MusicBrainz recording for it" })
    }

    /**
     * Removes the entries [tracks] name by position ([Track.itemId]), each checked against the playlist
     * as it is now: one that moved is found by its recording, one that is gone is left alone. The last
     * first, so the positions before it stay where they are.
     */
    private suspend fun removeFromPlaylist(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId.startsWith(CREATED_FOR)) unsupported(ctx)
        val token = needToken(ctx)
        val positions = entryPositions(serverOrder(read(ctx, playlistId)), tracks)
        for (i in positions.sortedDescending()) {
            api(ctx, "/1/playlist/$playlistId/item/delete", "POST", jsonObj("index" to i, "count" to 1), token)
        }
    }

    private suspend fun feedback(ctx: Env, tracks: List<Track>, score: Int) {
        val token = token(ctx) ?: throw ProviderException(ctx.text("listenbrainz_token_needed"))
        for (t in tracks) {
            if (!MBID.matches(t.id)) continue
            api(ctx, "/1/feedback/recording-feedback", "POST", jsonObj("recording_mbid" to t.id, "score" to score), token)
        }
        if (score > 0) notRecordings(tracks)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) return feedback(ctx, tracks, 1)
        if (MusicProvider.isLibrary(playlistId) || playlistId == MusicProvider.RECENT_ID) unsupported(ctx)
        addToPlaylist(ctx, playlistId, tracks)
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) return feedback(ctx, tracks, 0)
        if (MusicProvider.isLibrary(playlistId) || playlistId == MusicProvider.RECENT_ID) unsupported(ctx)
        removeFromPlaylist(ctx, playlistId, tracks)
    }

    /** Without the user token everything is only read. */
    override fun limits(ctx: Env, playlistId: String?): PlaylistLimits =
        if (token(ctx) == null) PlaylistLimits(write = Why.NEEDS_SIGN_IN) else PlaylistLimits.NONE

    /** Listens can be submitted: the user token was given at sign-in. */
    fun canSubmit(ctx: Env) = token(ctx) != null

    /**
     * Mark as listened (1.18): [listens] sent as an import (submit-listens, listen_type "import"),
     * [com.xlollx.songport.sync.Scrobbles.LISTENBRAINZ_BATCH] at a time. Answers how many were sent.
     */
    suspend fun submit(ctx: Env, listens: List<com.xlollx.songport.sync.Scrobbles.Listen>): Int {
        val token = token(ctx) ?: throw ProviderException(ctx.text("listenbrainz_token_needed"))
        listens.chunked(com.xlollx.songport.sync.Scrobbles.LISTENBRAINZ_BATCH).forEach { chunk ->
            val payload = chunk.map { l ->
                val info = mapOf(
                    "duration_ms" to l.track.durationMs.takeIf { it > 0 },
                    "recording_mbid" to l.track.mbids.firstOrNull(),
                    "submission_client" to "Trackhop",
                ).filterValues { it != null }
                mapOf(
                    "listened_at" to l.at / 1000,
                    "track_metadata" to mapOf("artist_name" to l.track.artistLine, "track_name" to l.track.title, "release_name" to l.track.album.ifBlank { null }, "additional_info" to info).filterValues { it != null },
                )
            }
            api(ctx, "/1/submit-listens", "POST", jsonObj("listen_type" to "import", "payload" to payload), token)
        }
        return listens.size
    }

    companion object {
        const val SERVICE = "listenbrainz"
        private const val API = "https://api.listenbrainz.org"
        /** The id of a kind of playlist made for the user ("createdfor:weekly-jams"): it reads the latest of that kind. */
        const val CREATED_FOR = "createdfor:"
        private const val JSPF_PLAYLIST = "https://musicbrainz.org/doc/jspf#playlist"
        private const val RECORDING = "https://musicbrainz.org/recording/"
        /** Recordings one add takes (ListenBrainz's MAX_RECORDINGS_PER_ADD). */
        private const val ADD_BATCH = 100
        /** The loved tracks read at most, a hundred a page: far above a real list, so that a reading always ends. */
        @Volatile internal var maxLoved = 50_000

        /**
         * The positions in [now] (the playlist's recording ids, in order) of the entries [wanted] name:
         * its own position ([Track.itemId]) when that still holds the same recording, else the first
         * other entry with it not taken yet; none when the recording is no longer there.
         */
        /**
         * The playlist's entries by their place on the server ([Track.itemId]): an entry [read] left out
         * (one without a title) keeps its place, as an empty one no removal names.
         */
        internal fun serverOrder(read: List<Track>): List<String> {
            val size = (read.maxOfOrNull { it.itemId?.toIntOrNull() ?: -1 } ?: -1) + 1
            val out = MutableList(maxOf(size, 0)) { "" }
            read.forEach { t -> t.itemId?.toIntOrNull()?.takeIf { it >= 0 }?.let { out[it] = t.id } }
            return out
        }

        internal fun entryPositions(now: List<String>, wanted: List<Track>): List<Int> {
            val taken = HashSet<Int>()
            for (t in wanted) {
                val at = t.itemId?.toIntOrNull()?.takeIf { it in now.indices && now[it] == t.id && it !in taken }
                    ?: now.indices.firstOrNull { now[it] == t.id && it !in taken }
                    ?: continue
                taken += at
            }
            return taken.toList()
        }
        private val MBID = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")
    }
}
