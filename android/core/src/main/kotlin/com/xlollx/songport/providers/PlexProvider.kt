package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MusicBrainz
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Plex Media Server. Si accede con l'indirizzo del server e il proprio X-Plex-Token (Plex
 * documenta come trovarlo). A new playlist is made empty, pointed at the server's library
 * (checked on Plex 1.43): the engine then adds the tracks as on any other target.
 */
class PlexProvider(override val slot: String = "") : CredentialsProvider(), PlayCounts, RatingWriter, SongMarks {
    override val serviceId = SERVICE
    override val displayName = "Plex"
    override val routeNoteName: String? get() = "route_note_server"
    override val brandColor = 0xFFE5A00D
    override val noteName = "provider_note_plex"
    // Out of beta (01/11/2026): used against real servers and accounts, and passing LiveServersIT.
    override val beta = false
    override val matchesByMbid = true
    override val searchesTitleOnly: Boolean get() = true
    override val matchesByPath = true
    override val loginForm = LoginForm(needsUrl = true, needsUser = false, needsSecret = true, secretLabelName = "login_token", hintName = "login_hint_plex")

    // Behind an authenticating proxy (#135): any header but the token it signs in with.
    override val offersExtraHeaders: Boolean get() = true
    override val ownHeaders: Set<String> get() = setOf("X-Plex-Token")

    /**
     * Liked songs (2.2): Plex has none, so a song rated five stars is one, as Plexist does it. Trackhop
     * keeps a register of the songs it rated ([LOVED]): taking a like away clears only those, never
     * a five-star rating the user gave by hand.
     */
    override val supportsLikedSongs: Boolean get() = true
    override val supportsLikedTarget: Boolean get() = true
    override val likesComeWhole = true

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val base = normalizeUrl(url)
        val t = Tokens(accessToken = secret.trim(), extra = mapOf("url" to base))
        val id = api(ctx, "GET", "/identity", t)["MediaContainer"]["machineIdentifier"].str
            ?: throw ProviderException("$displayName: server not recognised")
        save(ctx, t.copy(extra = mapOf("url" to base, "machine" to id), userName = base.removePrefix("https://").removePrefix("http://")))
    }

    /**
     * Signs in to a server of the account that "Sign in with Plex" listed ([PlexSignIn]): its local and remote
     * connections are the home and away addresses, and the token is the server's own (a shared server has one) or the account's.
     * [headers]: the extra ones of a server behind an authenticating proxy (#135); null: those the account has.
     */
    suspend fun loginWithServer(ctx: Env, server: PlexSignIn.Server, accountToken: String, headers: String? = null) {
        val (home, away) = PlexSignIn.addressesOf(server) ?: throw ProviderException("$displayName: no address for ${server.name}")
        loginWithAddresses(ctx, home, away, "", server.token ?: accountToken, headers = headers)
    }

    private suspend fun api(ctx: Env, method: String, path: String, t: Tokens = creds(ctx)): JsonElement {
        // Only reads are tried again after a 502/503/504: adding to a playlist (PUT .../items) appends,
        // and a write the server applied before the error would land twice.
        val resp = Http.send(method, "${t.extra["url"]}$path", mapOf("X-Plex-Token" to t.accessToken, "Accept" to "application/json"), retryServerErrors = method == "GET")
        checkProxy(ctx, resp)
        // The account's own token refused: a session gone. A token being signed in with: only a wrong one.
        if (resp.code == 401 && t.accessToken == ctx.tokens.get(id)?.accessToken) throw sessionRefused(displayName)
        if (!resp.ok) throw ProviderException("$displayName API ${resp.code}: ${resp.body.take(200)}")
        return parseJson(resp.body)
    }

    /** Its session renewed the way "Reconnect" and the keep-alive ask: one signed-in call, a 401 being a session gone. */
    override suspend fun keepAlive(ctx: Env): KeepAlive = KeepAlive.probe(ctx, this) { playlists(ctx) }

    private fun toTrack(m: JsonElement?): Track? {
        val id = m["ratingKey"].str ?: return null
        return Track(
            id = id,
            title = m["title"].str ?: "",
            artists = listOfNotNull(m["originalTitle"].str ?: m["grandparentTitle"].str),
            album = m["parentTitle"].str ?: "",
            durationMs = m["duration"].long ?: 0,
            itemId = m["playlistItemID"].str ?: m["playlistItemID"].long?.toString(),
            // The ids Plex matched the track to, when asked for (includeGuids): "mbid://<id>" is MusicBrainz's.
            mbids = m["Guid"].arr.mapNotNull { g -> g["id"].str?.takeIf { it.startsWith("mbid://") }?.let { MusicBrainz.mbid(it.removePrefix("mbid://")) } },
            // The file (Media.Part.file), which Plex lists with a track: the same file as a library's song is that song (#103).
            path = fileOf(m),
            // Plex files a song under the album's artist (grandparentTitle); another one of the song's own is originalTitle.
            trackNo = m["index"].int ?: 0,
            discNo = m["parentIndex"].int ?: 0,
            albumArtist = m["grandparentTitle"].str.orEmpty(),
            rating = starsOf(ratingOf(m)),
            albumId = m["parentRatingKey"].str,
        )
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val listed = api(ctx, "GET", "/playlists?playlistType=audio")["MediaContainer"]["Metadata"].arr
        val base = coverBase(ctx)
        return listed.mapNotNull { p ->
            Playlist(p["ratingKey"].str ?: return@mapNotNull null, p["title"].str ?: "", p["leafCount"].int ?: -1, imageUrl = coverUrl(base, p))
        }
    }

    /** Where this server's pictures are read, with its token registered as the header every call sends ([CoverAuth]), never in the address. */
    private fun coverBase(ctx: Env): String {
        val t = creds(ctx)
        val base = t.extra["url"] ?: ""
        CoverAuth.register(base, CoverAuth.headers(mapOf("X-Plex-Token" to t.accessToken)))
        return base
    }

    /** A playlist's picture: its own poster (`thumb`) where one was set, else the collage Plex makes of its albums (`composite`). */
    internal fun coverUrl(base: String, p: JsonElement?): String? =
        (p["thumb"].str ?: p["composite"].str)?.takeIf { it.startsWith("/") }?.let { "$base$it" }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.LIKED_ID) return fiveStars(ctx)
        return api(ctx, "GET", "/playlists/$playlistId/items?includeGuids=1")["MediaContainer"]["Metadata"].arr.mapNotNull { toTrack(it) }
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        if (MusicProvider.isLibrary(playlistId)) return super.playlistInfo(ctx, playlistId)
        val m = api(ctx, "GET", "/playlists/${Http.enc(playlistId)}")["MediaContainer"]["Metadata"][0]
        return Playlist(playlistId, m["title"].str ?: playlistId, m["leafCount"].int ?: -1, description = m["summary"].str.orEmpty(), imageUrl = coverUrl(coverBase(ctx), m))
    }

    private suspend fun musicSections(ctx: Env, t: Tokens = creds(ctx)): List<String> =
        api(ctx, "GET", "/library/sections", t)["MediaContainer"]["Directory"].arr.filter { it["type"].str == "artist" }.mapNotNull { it["key"].str }

    /**
     * Every song rated five stars (userRating 10) in the music libraries, a page at a time. Where the
     * server says how many there are (`totalSize`), a page shorter than asked is not the last while
     * it counts more, and a listing that ends before them is an error, not a list with the rest
     * unrated; one a couple of entries under the count goes through ([listingCut]).
     */
    private suspend fun fiveStars(ctx: Env): List<Track> {
        val out = ArrayList<Track>()
        for (section in musicSections(ctx)) {
            var offset = 0
            val seen = HashSet<String>()
            while (true) {
                val c = api(ctx, "GET", "/library/sections/$section/all?type=10&userRating=$FIVE_STARS&includeGuids=1&X-Plex-Container-Start=$offset&X-Plex-Container-Size=$LIBRARY_PAGE")["MediaContainer"]
                val page = c["Metadata"].arr
                val total = c["totalSize"].int
                // A server that ignored the start sends the first page again: stop there.
                val again = page.isNotEmpty() && !seen.add(page.first()["ratingKey"].str ?: "")
                if (!again) {
                    out += page.mapNotNull { m -> toTrack(m)?.takeIf { (m["userRating"].str?.toDoubleOrNull() ?: FIVE_STARS.toDouble()) >= FIVE_STARS } }
                    offset += page.size
                    if (page.isNotEmpty() && (page.size >= LIBRARY_PAGE || (total != null && offset < total))) continue
                }
                // Ended on an empty page (or the first one again) before the server's count.
                if (total != null && offset < total && listingCut(total, offset, emptyAt = offset)) throw ProviderException("$displayName listed $offset of the $total five-star songs it counts: try again in a while")
                break
            }
        }
        return out
    }

    // ---- star ratings (RatingWriter, #80)

    /** `userRating`, 0 to 10 with halves of a star as odd numbers: the rating of the account that signed in. 0 = none. */
    private fun ratingOf(m: JsonElement?): Double = m["userRating"].str?.toDoubleOrNull()?.takeIf { it > 0 } ?: 0.0

    /** Whole stars, 1 to 5, a half one up; 0 = none. */
    private fun starsOf(rating: Double): Int = if (rating <= 0) 0 else Math.round(rating / 2).toInt().coerceIn(1, 5)

    private suspend fun metadata(ctx: Env, key: String): JsonElement =
        api(ctx, "GET", "/library/metadata/${Http.enc(key)}")["MediaContainer"]["Metadata"][0] ?: throw ProviderException("$displayName: $key is not in the library")

    override val keepsStars: Boolean get() = true
    override suspend fun setSongRating(ctx: Env, songId: String, stars: Int): Boolean = setStars(ctx, songId, stars)
    override suspend fun albumRating(ctx: Env, albumId: String): Int = starsOf(ratingOf(metadata(ctx, albumId)))
    override suspend fun setAlbumRating(ctx: Env, albumId: String, stars: Int): Boolean = setStars(ctx, albumId, stars)
    override suspend fun song(ctx: Env, songId: String): Track? = toTrack(metadata(ctx, songId))

    /**
     * A song's or an album's stars (both are rated by their ratingKey). The rating there is read just
     * before: one the user gave is left as it is, unless they chose otherwise for this account
     * ([RatingWriter.replaces]); one Trackhop set and nobody changed since ([STARS]) follows the source.
     */
    private suspend fun setStars(ctx: Env, key: String, stars: Int): Boolean {
        val wanted = stars.coerceIn(1, 5) * 2
        val now = ratingOf(metadata(ctx, key))
        if (now == wanted.toDouble()) return false
        if (now > 0 && given(ctx)[key]?.toDoubleOrNull() != now && !RatingWriter.replaces(ctx.store.data, this)) return false
        giveStars(ctx, key, wanted)
        return true
    }

    /** What [STARS] is kept by: the account on this server. */
    private fun starsKey(ctx: Env) = "$id|${creds(ctx).extra["machine"].orEmpty()}"
    private fun given(ctx: Env): MutableMap<String, String> = ctx.keyValues(STARS)[starsKey(ctx)].orEmpty().lines().filter { '=' in it }.associateTo(LinkedHashMap()) { it.substringBefore('=') to it.substringAfter('=') }

    /** Rates, and remembers the rating as Trackhop's. */
    private suspend fun giveStars(ctx: Env, key: String, wanted: Int) {
        val given = given(ctx)
        rate(ctx, key, wanted)
        given[key] = "$wanted"
        ctx.keyValues(STARS)[starsKey(ctx)] = given.entries.joinToString("\n") { "${it.key}=${it.value}" }
        // No longer a like of Trackhop's: taking the like away must not clear these stars.
        loved(ctx).let { if (it.remove(key) != null) saveLoved(ctx, it) }
    }

    // ---- stars and plays carried from or to another server (SongMarks): a play count can only be read here

    override val setsStars: Boolean get() = true

    private fun marked(m: JsonElement?, album: Boolean): SongMarks.Marked? =
        (if (album) toAlbum(m) else toTrack(m))?.let { SongMarks.Marked(it, starsOf(ratingOf(m)), m["viewCount"].int ?: 0) }

    private fun toAlbum(m: JsonElement?): Track? =
        m["ratingKey"].str?.let { Track(id = it, title = m["title"].str ?: "", artists = listOfNotNull(m["parentTitle"].str), kind = Track.KIND_ALBUM) }

    private suspend fun markedOf(ctx: Env, type: Int, onProgress: (Int) -> Unit): List<SongMarks.Marked> {
        val out = ArrayList<SongMarks.Marked>()
        for (s in musicSections(ctx)) {
            val before = out.size
            out += SongMarks.paged(LIBRARY_PAGE, { onProgress(before + it) }) { start ->
                api(ctx, "GET", "/library/sections/$s/all?type=$type&includeGuids=1&X-Plex-Container-Start=$start&X-Plex-Container-Size=$LIBRARY_PAGE")["MediaContainer"]["Metadata"].arr.map { marked(it, type == ALBUMS) }
            }
        }
        return out
    }

    override suspend fun markedSongs(ctx: Env, onProgress: (Int) -> Unit): List<SongMarks.Marked> = markedOf(ctx, SONGS, onProgress)
    override suspend fun markedAlbums(ctx: Env): List<SongMarks.Marked> = markedOf(ctx, ALBUMS) {}
    override suspend fun marked(ctx: Env, id: String, album: Boolean): SongMarks.Marked =
        marked(metadata(ctx, id), album) ?: throw ProviderException("$displayName: $id is not in the library")
    override suspend fun markStars(ctx: Env, id: String, stars: Int) = giveStars(ctx, id, stars.coerceIn(1, 5) * 2)

    /** The songs Trackhop liked, each with the rating it had before ("" = none, or not known). */
    private fun loved(ctx: Env): MutableMap<String, String> = ctx.keyValues(LOVED)[id].orEmpty().split('\n').filter { it.isNotBlank() }
        .associateTo(LinkedHashMap()) { it.substringBefore('=') to it.substringAfter('=', "") }
    private fun saveLoved(ctx: Env, songs: Map<String, String>) { ctx.keyValues(LOVED)[id] = songs.entries.joinToString("\n") { if (it.value.isEmpty()) it.key else "${it.key}=${it.value}" } }

    /** A song's rating, 0 to 10 (10 = five stars), -1 to clear it: PUT /:/rate, as Plex's own apps do. */
    private suspend fun rate(ctx: Env, ratingKey: String, rating: Int) = rate(ctx, ratingKey, rating.toString())
    private suspend fun rate(ctx: Env, ratingKey: String, rating: String) {
        api(ctx, "PUT", "/:/rate?key=${Http.enc(ratingKey)}&identifier=com.plexapp.plugins.library&rating=$rating")
    }

    /**
     * A playlist's last change, size and length, from its own metadata (one light call): a scheduled
     * sync skips one that did not change. None for a smart playlist, whose songs change with the library.
     */
    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? {
        if (MusicProvider.isLibrary(playlistId)) return null
        val p = api(ctx, "GET", "/playlists/$playlistId")["MediaContainer"]["Metadata"][0] ?: return null
        val smart = p["smart"].let { it.bool ?: (it.str == "1") || (it.int == 1) }
        if (smart) return null
        val updated = (p["updatedAt"].long ?: return null).toString()
        return "$updated|${p["leafCount"].long ?: -1}|${p["duration"].long ?: -1}"
    }

    /** Each song of the playlist with its `viewCount`: the plays of the account whose token signed in. */
    override suspend fun playlistPlays(ctx: Env, playlistId: String): List<Listening.Play> {
        if (MusicProvider.isLibrary(playlistId)) return emptyList()
        return api(ctx, "GET", "/playlists/$playlistId/items")["MediaContainer"]["Metadata"].arr.mapNotNull { m -> toTrack(m)?.let { Listening.plexPlay(m, it) } }
    }

    /** The songs played of each music library, sorted by the server itself (viewCount), a page at a time, then together. */
    override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit): Listening.Counted {
        val out = ArrayList<Listening.Play>()
        var all = true
        for (s in musicSections(ctx)) {
            val before = out.size
            val read = playedPages(n, LIBRARY_PAGE, { onProgress(before + it) }) { start, size ->
                api(ctx, "GET", "/library/sections/$s/all?type=10&sort=viewCount:desc&X-Plex-Container-Start=$start&X-Plex-Container-Size=$size")["MediaContainer"]["Metadata"].arr
                    .map { m -> toTrack(m)?.let { Listening.plexPlay(m, it) } }
            }
            out += read.plays
            all = all && read.all
        }
        return Listening.Counted(out.sortedByDescending { it.plays }.take(n), all && out.size <= n)
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        // Plex matches the query against one name at a time ("metallica battery" finds nothing): the
        // title alone (folded, as written, bare while nothing close is found), the artist's songs and the closest first.
        suspend fun find(q: String) = api(ctx, "GET", "/hubs/search?query=${Http.enc(q)}&limit=20&includeGuids=1")["MediaContainer"]["Hub"].arr
            .filter { it["type"].str == "track" }.flatMap { it["Metadata"].arr }.mapNotNull { toTrack(it) }
        var found = Matcher.searchByTitles(track) { find(it) }
        // Plex finds a word only as the title writes it (its apostrophe too), and gives a few songs of the
        // many a common word has. Nothing close, then: the libraries' own list, filtered by the title's
        // plainest word, and the titles compared here. It finds the song on a compilation too (#220).
        if (found.none { Matcher.score(track, it, Matcher.SERVER_POLICY) >= Matcher.REVIEW_THRESHOLD }) {
            val ids = found.mapTo(HashSet()) { it.id }
            found = found + titled(ctx, track.title).filter { ids.add(it.id) }
        }
        found = Matcher.byArtist(track, found).sortedByDescending { Matcher.score(track, it, Matcher.SERVER_POLICY) }.take(20)
        if (track.mbids.isEmpty() || found.isEmpty()) return found
        // Looking for a MusicBrainz recording: where the search left the ids out, the candidates are
        // read once more with them. The one tagged with the recording goes first.
        if (found.none { it.mbids.isNotEmpty() }) {
            val ids = try {
                api(ctx, "GET", "/library/metadata/${found.joinToString(",") { it.id }}?includeGuids=1")["MediaContainer"]["Metadata"].arr
                    .mapNotNull { toTrack(it) }.associate { it.id to it.mbids }
            } catch (e: ProviderException) { emptyMap() }
            found = found.map { c -> ids[c.id]?.takeIf { it.isNotEmpty() }?.let { c.copy(mbids = it) } ?: c }
        }
        return found.sortedByDescending { c -> c.mbids.any { it in track.mbids } }
    }

    /** The entries of a listing (its filters in [query]), a page at a time, up to [max]. */
    private suspend fun listing(ctx: Env, query: String, max: Int): List<JsonElement> {
        val out = ArrayList<JsonElement>()
        while (out.size < max) {
            val size = minOf(LIBRARY_PAGE, max - out.size)
            val page = api(ctx, "GET", "$query&X-Plex-Container-Start=${out.size}&X-Plex-Container-Size=$size")["MediaContainer"]["Metadata"].arr
            // A server that ignores the start sends the first page again.
            if (page.isEmpty() || page.first()["ratingKey"].str == out.firstOrNull()["ratingKey"].str) break
            out += page
            if (page.size < size) break
        }
        return out
    }

    /**
     * The songs whose title holds [title]'s plainest word, those [title] could mean
     * ([Matcher.wouldFind]). `title=` on a library's list is Plex's "contains" filter (python-plexapi's
     * `search(title=)`). None when the server refuses it: a nicety on top of the search.
     */
    private suspend fun titled(ctx: Env, title: String): List<Track> {
        val word = Matcher.plainWord(Matcher.plainTitle(title))?.takeIf { it.length >= 2 } ?: return emptyList()
        return try {
            searchSections(ctx).flatMap { listing(ctx, "/library/sections/$it/all?type=10&title=${Http.enc(word)}&includeGuids=1", LIBRARY_PAGE) }
                .mapNotNull { toTrack(it) }.filter(Matcher.wouldFind(title))
        } catch (e: ProviderException) { emptyList() }
    }

    /** The artist found by the plainest word of the name, whatever its apostrophes, then all their songs (`allLeaves`). */
    override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> {
        val word = Matcher.plainWord(names.firstOrNull() ?: return emptyList()) ?: return emptyList()
        val artists = searchSections(ctx).flatMap { listing(ctx, "/library/sections/$it/all?type=8&title=${Http.enc(word)}", ARTIST_SONGS) }
            .filter { Matcher.isBy(names, Track(id = "", title = "", artists = listOfNotNull(it["title"].str))) }.mapNotNull { it["ratingKey"].str }
        val out = ArrayList<Track>()
        for (a in artists) out += listing(ctx, "/library/metadata/$a/allLeaves?includeGuids=1", ARTIST_SONGS - out.size).mapNotNull { toTrack(it) }
        return out
    }

    /** The music libraries, for the searches of a run: listed again after [SECTIONS_MS], or for another account. */
    private var sectionsRead: Triple<Tokens, Long, List<String>>? = null
    private val sectionsLock = Mutex()
    private suspend fun searchSections(ctx: Env): List<String> = sectionsLock.withLock {
        val t = creds(ctx)
        sectionsRead?.takeIf { it.first == t && System.currentTimeMillis() - it.second < SECTIONS_MS }?.third
            ?: musicSections(ctx, t).also { sectionsRead = Triple(t, System.currentTimeMillis(), it) }
    }

    /** Every track of the server's music libraries, a page at a time. */
    override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit): List<Track> {
        val out = ArrayList<Track>()
        val sections = api(ctx, "GET", "/library/sections")["MediaContainer"]["Directory"].arr.filter { it["type"].str == "artist" }.mapNotNull { it["key"].str }
        for (section in sections) {
            var offset = 0
            while (true) {
                val page = api(ctx, "GET", "/library/sections/$section/all?type=10&includeGuids=1&X-Plex-Container-Start=$offset&X-Plex-Container-Size=$LIBRARY_PAGE")["MediaContainer"]["Metadata"].arr
                out += page.mapNotNull { toTrack(it) }
                offset += page.size
                onProgress(out.size)
                if (page.size < LIBRARY_PAGE) break
            }
        }
        return out
    }

    /**
     * Plex reads lyrics from a `.lrc` (timed) or `.txt` (plain) file named like the track, in its folder
     * (support.plex.tv, Adding local lyrics; the Local Media Assets agent). Its API has no call that adds
     * them. A track's lyrics are its streams of type 4.
     */
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.SIDECAR

    /**
     * Every track of the music libraries with its file (`Media.Part.file`), then their details read
     * [LYRICS_BATCH] at a time (`/library/metadata/{ids}`), whose streams say whether there are lyrics.
     */
    override suspend fun lyricsSongs(ctx: Env, onProgress: (Int) -> Unit): List<LyricsSong> {
        val listed = ArrayList<Pair<Track, String?>>()
        val sections = api(ctx, "GET", "/library/sections")["MediaContainer"]["Directory"].arr.filter { it["type"].str == "artist" }.mapNotNull { it["key"].str }
        for (section in sections) {
            var offset = 0
            while (true) {
                val page = api(ctx, "GET", "/library/sections/$section/all?type=10&X-Plex-Container-Start=$offset&X-Plex-Container-Size=$LIBRARY_PAGE")["MediaContainer"]["Metadata"].arr
                page.forEach { m -> toTrack(m)?.let { listed += it to fileOf(m) } }
                offset += page.size
                if (page.size < LIBRARY_PAGE) break
            }
        }
        val out = ArrayList<LyricsSong>()
        for (chunk in listed.chunked(LYRICS_BATCH)) {
            val details = api(ctx, "GET", "/library/metadata/${chunk.joinToString(",") { it.first.id }}")["MediaContainer"]["Metadata"].arr
                .associateBy { it["ratingKey"].str }
            for ((t, file) in chunk) {
                val m = details[t.id]
                val has = m["Media"].arr.any { media -> media["Part"].arr.any { part -> part["Stream"].arr.any { it["streamType"].int == LYRICS_STREAM } } }
                out += LyricsSong(t, has, file ?: fileOf(m))
            }
            onProgress(out.size)
        }
        return out
    }

    private fun fileOf(m: JsonElement?): String? = m["Media"].arr.firstNotNullOfOrNull { media -> media["Part"].arr.firstNotNullOfOrNull { it["file"].str } }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = createWith(ctx, creds(ctx), name, description)

    private suspend fun createWith(ctx: Env, t: Tokens, name: String, description: String): Playlist {
        val machine = t.extra["machine"] ?: throw ProviderException("$displayName: reconnect")
        // An empty audio playlist: the uri names the library only, no item (Plex wants a uri even then).
        val uri = "server://$machine/com.plexapp.plugins.library"
        val made = api(ctx, "POST", "/playlists?type=audio&title=${Http.enc(name)}&smart=0&uri=${Http.enc(uri)}", t)
        val id = made["MediaContainer"]["Metadata"][0]["ratingKey"].str
            ?: throw ProviderException("$displayName: playlist not created")
        // The description is Plex's "summary": a nicety, never a reason to fail the new playlist.
        if (description.isNotBlank()) runCatching { api(ctx, "PUT", "/playlists/$id?summary=${Http.enc(description)}", t) }
        return Playlist(id, name, 0)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        api(ctx, "PUT", "/playlists/$playlistId?title=${Http.enc(name)}")
    }

    override val canSetDescription: Boolean get() = canWrite

    /** Plex calls the description "summary". A reply with no title is not the playlist's: no description to go by (null). */
    override suspend fun playlistDescription(ctx: Env, playlistId: String): String? {
        if (MusicProvider.isLibrary(playlistId)) return null
        val m = api(ctx, "GET", "/playlists/${Http.enc(playlistId)}")["MediaContainer"]["Metadata"][0]
        if (m["title"].str == null) return null
        return m["summary"].str.orEmpty()
    }

    override suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
        api(ctx, "PUT", "/playlists/${Http.enc(playlistId)}?summary=${Http.enc(description)}")
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        api(ctx, "DELETE", "/playlists/$playlistId")
    }

    override val canSetCover: Boolean get() = true
    override val coverIsV2: Boolean get() = true

    /**
     * The playlist's poster: the JPEG as the body of `POST /library/metadata/{ratingKey}/posters`, the
     * upload Plex's web app makes (a playlist is a metadata item like any other); Plex then selects it.
     */
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) {
        val t = creds(ctx)
        val resp = Http.send(
            "POST", "${t.extra["url"]}/library/metadata/$playlistId/posters",
            mapOf("X-Plex-Token" to t.accessToken, "Accept" to "application/json"),
            jpeg.toRequestBody("image/jpeg".toMediaType()),
        )
        if (!resp.ok) throw ProviderException("$displayName: cover not set (HTTP ${resp.code})")
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            val register = loved(ctx)
            // The stars the user gave them, to be given back when the like goes; not told, it goes as before.
            val before = HashMap<String, String>()
            for (some in tracks.filter { it.id !in register }.chunked(LYRICS_BATCH)) try {
                api(ctx, "GET", "/library/metadata/${some.joinToString(",") { Http.enc(it.id) }}")["MediaContainer"]["Metadata"].arr
                    .forEach { m -> val key = m["ratingKey"].str; val r = ratingOf(m); if (key != null && r > 0) before[key] = r.toBigDecimal().stripTrailingZeros().toPlainString() }
            } catch (e: ProviderException) { ctx.log(id, "ratings before the likes not read: ${e.message?.take(120)}") }
            for (t in tracks) {
                // Five stars of the user's own already: a like as it is, and theirs to take away.
                if (before[t.id] == "$FIVE_STARS") continue
                rate(ctx, t.id, FIVE_STARS)
                register.putIfAbsent(t.id, before[t.id].orEmpty())
                saveLoved(ctx, register)
            }
            return
        }
        addItems(ctx, creds(ctx), playlistId, tracks)
    }

    private suspend fun addItems(ctx: Env, t: Tokens, playlistId: String, tracks: List<Track>) {
        val machine = t.extra["machine"] ?: throw ProviderException("$displayName: reconnect")
        tracks.chunked(50).forEach { chunk ->
            val uri = "server://$machine/com.plexapp.plugins.library/library/metadata/${chunk.joinToString(",") { it.id }}"
            api(ctx, "PUT", "/playlists/$playlistId/items?uri=${Http.enc(uri)}", t)
        }
    }

    override val losesIds: Boolean get() = true

    /** The music libraries' `scannedAt` (`GET /library/sections`, epoch seconds): the latest one. */
    override suspend fun lastScan(ctx: Env): Long? =
        api(ctx, "GET", "/library/sections")["MediaContainer"]["Directory"].arr.filter { it["type"].str == "artist" }
            .mapNotNull { it["scannedAt"].long }.maxOrNull()?.takeIf { it > 0 }?.let { it * 1000 }

    override val canStartScan: Boolean get() = true

    /** `GET /library/sections/{id}/refresh` on each music library: the server's owner only. */
    override suspend fun startScan(ctx: Env): Boolean {
        for (section in musicSections(ctx)) {
            val t = creds(ctx)
            val resp = Http.send("GET", "${t.extra["url"]}/library/sections/$section/refresh", mapOf("X-Plex-Token" to t.accessToken))
            checkProxy(ctx, resp)
            if (resp.code == 401 || resp.code == 403) return false
            if (!resp.ok) throw ProviderException("$displayName API ${resp.code}")
        }
        return true
    }

    /** A library being read says `refreshing` in the list of the libraries. */
    override suspend fun scanRunning(ctx: Env): Boolean? =
        api(ctx, "GET", "/library/sections")["MediaContainer"]["Directory"].arr.filter { it["type"].str == "artist" }
            .any { it["refreshing"].bool == true || it["refreshing"].str == "1" }

    /**
     * The items Plex still has among [ids], asked in one call (404 when it has none of them): the others
     * are gone. A 404 may also be the word of a proxy whose Plex is restarting, and every saved match and
     * choice would go with it: it counts only when Plex itself answers, and says the same once more.
     */
    override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        val t = creds(ctx)
        suspend fun ask() = Http.send("GET", "${t.extra["url"]}/library/metadata/${ids.joinToString(",") { Http.enc(it) }}", mapOf("X-Plex-Token" to t.accessToken, "Accept" to "application/json"))
        var resp = ask()
        if (resp.code == 404) {
            container(api(ctx, "GET", "/library/sections"))
            resp = ask()
            if (resp.code == 404) return ids.toCollection(LinkedHashSet())
        }
        if (!resp.ok) throw ProviderException("$displayName API ${resp.code}: ${resp.body.take(200)}")
        val known = container(parseJson(resp.body))["Metadata"].arr.mapNotNullTo(HashSet()) { it["ratingKey"].str }
        return ids.filterTo(LinkedHashSet()) { it !in known }
    }

    /** What every answer of Plex is in; anything else did not come from it. */
    private fun container(answer: JsonElement): JsonElement =
        answer["MediaContainer"] as? kotlinx.serialization.json.JsonObject ?: throw ProviderException("$displayName: unexpected answer (not a Plex one)")

    override val removesSingleEntry: Boolean get() = true
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) { removeTracksReportingKept(ctx, playlistId, tracks); return }
        tracks.mapNotNull { it.itemId }.forEach { api(ctx, "DELETE", "/playlists/$playlistId/items/$it") }
    }

    /** A like taken away clears the five stars Trackhop gave, or gives back those the user had given before; five of the user's stay, said as kept. */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        if (playlistId != MusicProvider.LIKED_ID) return super.removeTracksReportingKept(ctx, playlistId, tracks)
        val register = loved(ctx)
        val kept = HashSet<String>()
        for (t in tracks) {
            if (t.id !in register) { kept += t.id; continue }
            rate(ctx, t.id, register.remove(t.id)!!.ifEmpty { "-1" })
            saveLoved(ctx, register)
        }
        if (kept.isNotEmpty()) ctx.log(id, "${kept.size} five-star rating(s) given outside Trackhop left as they are")
        return kept
    }

    // ---- 2.2: sonic analysis (Plex Pass) and Plex Home

    /** Songs of the library matching [query] by title, for picking a song to start from. */
    suspend fun findSongs(ctx: Env, query: String): List<Track> =
        api(ctx, "GET", "/hubs/search?query=${Http.enc(query)}&limit=20")["MediaContainer"]["Hub"].arr
            .filter { it["type"].str == "track" }.flatMap { it["Metadata"].arr }.mapNotNull { toTrack(it) }

    /**
     * Songs that sound like [trackId], the closest first (`/library/metadata/{id}/nearest`, Plex's sonic
     * analysis: a Plex Pass server that analysed its music). Empty where the server has no analysis.
     */
    suspend fun soundsLike(ctx: Env, trackId: String, limit: Int = 25, maxDistance: Double = 0.25): List<Track> =
        api(ctx, "GET", "/library/metadata/${Http.enc(trackId)}/nearest?limit=${limit.coerceIn(1, 100)}&maxDistance=$maxDistance")["MediaContainer"]["Metadata"].arr
            .mapNotNull { toTrack(it) }.filter { it.id != trackId }

    /** A journey from [fromId] to [toId] through songs that sound alike (Plex's Sonic adventure, `computePath`), both ends included. */
    suspend fun sonicAdventure(ctx: Env, fromId: String, toId: String): List<Track> {
        val section = api(ctx, "GET", "/library/metadata/${Http.enc(fromId)}")["MediaContainer"]["Metadata"][0]["librarySectionID"].let { it.str ?: it.long?.toString() }
            ?: throw ProviderException("$displayName: song not found")
        return api(ctx, "GET", "/library/sections/$section/computePath?startID=${Http.enc(fromId)}&endID=${Http.enc(toId)}")["MediaContainer"]["Metadata"].arr.mapNotNull { toTrack(it) }
    }

    /** A user of the server's Plex Home (or a friend it is shared with): their id, their name, and the token that acts as them on this server. */
    data class HomeUser(val id: String, val name: String, internal val token: String)

    /**
     * The users this server is shared with, managed Home users among them, from plex.tv
     * (`/api/servers/{machine}/shared_servers`, the server owner's token): each with the token that
     * reaches this server as them, so no PIN is asked.
     */
    suspend fun homeUsers(ctx: Env): List<HomeUser> {
        val t = creds(ctx)
        val machine = t.extra["machine"] ?: throw ProviderException("$displayName: reconnect")
        val resp = Http.send("GET", "$PLEX_TV/api/servers/$machine/shared_servers", mapOf("X-Plex-Token" to t.accessToken, "Accept" to "application/xml"))
        if (resp.code == 401 || resp.code == 403) throw ProviderException(ctx.text("plex_home_owner_only"))
        if (!resp.ok) throw ProviderException("plex.tv ${resp.code}: ${resp.body.take(160)}")
        return sharedServers(resp.body)
    }

    /** Copies playlist [playlistId] into [userId]'s library on this server, under the same name; answers the new playlist. */
    suspend fun copyToUser(ctx: Env, playlistId: String, userId: String): Playlist {
        val user = homeUsers(ctx).firstOrNull { it.id == userId } ?: throw ProviderException(ctx.text("plex_home_user_unknown"))
        val info = playlistInfo(ctx, playlistId)
        val tracks = tracks(ctx, playlistId)
        val asUser = creds(ctx).let { it.copy(accessToken = user.token) }
        val made = createWith(ctx, asUser, info.name, info.description)
        if (tracks.isNotEmpty()) addItems(ctx, asUser, made.id, tracks.distinctBy { it.id })
        ctx.log(id, "playlist ${info.name} copied to a home user (${tracks.size} songs)")
        return made.copy(trackCount = tracks.size)
    }

    companion object {
        const val SERVICE = "plex"
        private const val PLEX_TV = "https://plex.tv"
        /** Plex rates 0 to 10: 10 is five stars. */
        private const val FIVE_STARS = 10
        /** The library's item types: albums and songs. */
        private const val ALBUMS = 9
        private const val SONGS = 10
        /** The songs each Plex account had rated five stars by Trackhop (ratingKeys, one a line). */
        private const val LOVED = "plex_loved"
        /** The ratings Trackhop copied to each Plex account, by server ("ratingKey=0 to 10", one a line): another one there now is the user's. */
        private const val STARS = "plex_stars"

        /** The users of plex.tv's shared_servers answer (XML): `<SharedServer userID name|username accessToken …/>`. */
        internal fun sharedServers(xml: String): List<HomeUser> =
            Regex("""<SharedServer\b([^>]*)>""").findAll(xml).mapNotNull { m ->
                val attrs = Regex("""(\w+)="([^"]*)"""").findAll(m.groupValues[1]).associate { it.groupValues[1] to xmlUnescape(it.groupValues[2]) }
                val token = attrs["accessToken"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val id = attrs["userID"] ?: attrs["id"] ?: return@mapNotNull null
                val name = listOf("name", "username", "email").firstNotNullOfOrNull { attrs[it]?.takeIf { v -> v.isNotBlank() } } ?: id
                HomeUser(id, name, token)
            }.distinctBy { it.id }.toList()

        private fun xmlUnescape(s: String) = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        private const val LIBRARY_PAGE = 500
        /** An artist's songs looked through at most, as on Jellyfin. */
        private const val ARTIST_SONGS = 2000
        private const val SECTIONS_MS = 10 * 60_000L
        /** Tracks whose details one request reads for the lyrics report. */
        private const val LYRICS_BATCH = 50
        /** Plex's stream type for lyrics (1 video, 2 audio, 3 subtitles, 4 lyrics). */
        private const val LYRICS_STREAM = 4
    }
}
