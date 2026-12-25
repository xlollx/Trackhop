package com.xlollx.songport.providers

import com.xlollx.songport.providers.ConnectorLog.logged
import android.net.Uri
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.OtherEditions
import com.xlollx.songport.sync.TrackLinks
import com.xlollx.songport.sync.WantedBuy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

/**
 * Qobuz with an account, through play.qobuz.com's web player, built into the GitHub and F-Droid
 * builds only (never Google Play): Qobuz opens its API to partners only. The user signs in on
 * Qobuz's own page inside the app; the player's session is kept encrypted by the web connectors
 * (QobuzWebClient).
 *
 * Playlists of one's own and the favourite tracks (as liked songs), read and written; playlists
 * renamed, made public or private, deleted; search through the catalogue, by ISRC first. Same
 * service id as the server's connector, so a sync means the same on both.
 *
 * Not an official route: Qobuz's terms do not allow it and it can stop working when the player
 * changes. The sign-in screen shows the notice first.
 */
class QobuzBridgeProvider(override val slot: String = "") : MusicProvider, WebAccounts.Connector, StartsOver {
    override val serviceId = SERVICE
    override val displayName = if (BridgePlugin.builtIn) "Qobuz (web)" else "Qobuz (plugin)"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web"
    override val familyName: String get() = "Qobuz"
    override val brandColor = BRAND
    override val noteName = "provider_note_qobuz_web"
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    /** Another account: where the WebView keeps profiles apart and the connectors take a slot (see [WebAccounts]). */
    override val supportsMultipleAccounts: Boolean get() = WebAccounts.allowed(STATUS)
    override val statusMethod: String get() = STATUS
    override val canSetVisibility = true
    override val searchesByIsrc = true
    override val authDomain = "qobuz.com"
    override val pluginBased = true
    override val searchParallelism = 2
    /** The connectors list one Qobuz playlist at a time. */
    override val readGate: String get() = SERVICE

    /** One answer of the connectors, read by key: their Bundle, or a test's. */
    internal interface Answer {
        fun has(key: String): Boolean
        fun string(key: String): String?
        /** Null when the answer has no [key]. */
        fun int(key: String): Int?
        /** Null when the answer has no [key]. */
        fun bool(key: String): Boolean?
    }

    /** How this provider reaches the connectors: a call with plain values in (Int, Boolean, String, string array), its answer read by key. */
    internal interface Connectors {
        fun installed(ctx: Env): Boolean
        /** [method] for the account [slot]: its answer, null when none came. */
        fun call(ctx: Env, method: String, arg: String?, extras: Map<String, Any>, slot: String): Answer?
    }

    /**
     * The connectors, built into the app or the plugin's ([BridgePlugin]); the tests answer in their
     * place (an app unit test has no real Bundle).
     */
    internal var connectors: Connectors = object : Connectors {
        override fun installed(ctx: Env): Boolean = BridgePlugin.installed(ctx)

        override fun call(ctx: Env, method: String, arg: String?, extras: Map<String, Any>, slot: String): Answer? {
            val b = BridgePlugin.call(ctx, method, arg, if (extras.isEmpty()) null else BridgePlugin.bundleOf(extras), slot) ?: return null
            // A session gone for good is told once ("sign in again"); a signed-in listing that answers ends that.
            com.xlollx.songport.sync.SessionKeepAlive.noticeAnswer(ctx, id, familyName, method, b)
            return object : Answer {
                override fun has(key: String) = b.containsKey(key)
                override fun string(key: String): String? = b.getString(key)
                override fun int(key: String): Int? = if (b.containsKey(key)) b.getInt(key) else null
                override fun bool(key: String): Boolean? = if (b.containsKey(key)) b.getBoolean(key) else null
            }
        }
    }

    /** Built in (GitHub, F-Droid), or through a connector plugin that knows it (Google Play). */
    override fun isConfigured(ctx: Env): Boolean =
        connectors.installed(ctx) && runCatching { call(ctx, "qobuz.status").has("connected") }.getOrDefault(false)
    override fun isConnected(ctx: Env): Boolean =
        connectors.installed(ctx) && runCatching { call(ctx, "qobuz.status").bool("connected") ?: false }.getOrDefault(false)
    override fun accountName(ctx: Env): String? = runCatching { call(ctx, "qobuz.status").string("account") }.getOrNull()

    override fun startAuth(ctx: Env) = BridgePlugin.startLogin(ctx, LOGIN_ACTION, slot)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the sign-in screen keeps the session itself */ }
    override fun disconnect(ctx: Env) { runCatching { call(ctx, "qobuz.disconnect") } }

    // Start over: the Bridge forgets the session and the sites' data; an older one only signs out.
    override fun startOver(ctx: Env) { runCatching { call(ctx, "qobuz.reset") }.onFailure { disconnect(ctx) } }
    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx, "qobuz.playlists") { j ->
        j.arr.mapNotNull { p ->
            p["id"].str?.let { Playlist(it, p["name"].str ?: "", p["count"]?.long?.toInt() ?: -1, ownedByMe = p["owned"].bool != false, description = p["description"].str.orEmpty(), imageUrl = BridgeImages.of(p)) }
        }.logged(ctx, this, "playlists", j.arr.size)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val liked = playlistId == MusicProvider.LIKED_ID
        val id = if (liked) LIKED else playlistId
        val out = ArrayList<Track>()
        val same = BridgePlugin.OneListing()
        var offset: Int? = 0
        while (offset != null) {
            val a = call(ctx, "qobuz.tracks", id, BridgePlugin.pageValues(offset!!, MusicProvider.readsFresh() && !same.restarted))
            if (same.changed(offset!!, a.int(BridgePlugin.LISTING))) { out.clear(); offset = 0; continue }
            // Each listing of the favourites says anew what Qobuz counts: nothing, from a Bridge before the count.
            if (liked && offset == 0) likedRead = countIn(ctx, a)
            out += parseJson(a.string("json") ?: "[]").arr.mapNotNull { toTrack(it) }
            offset = a.int("next")
        }
        out
    }

    /**
     * The favourites as Qobuz counts them, from the first page of their listing: its total
     * (`likedTotal`) and the entries the connectors could not read (`likedSkipped`), those logged as
     * the server's connector does. Null where the connectors give no total (a Bridge before the count,
     * or Qobuz did not say).
     */
    private fun countIn(ctx: Env, a: Answer): LikedCount? {
        val skipped = parseJson(a.string("likedSkipped") ?: "[]").arr.map { unreadable(it) }
        if (skipped.isNotEmpty()) ctx.log(id, "Liked songs: ${skipped.size} ${if (skipped.size == 1) "favourite" else "favourites"} not readable on Qobuz " +
            "(no id or no title), left out: " + skipped.take(10).joinToString("; ") { LikedCount.named(it) } + if (skipped.size > 10) "; …" else "")
        return a.int("likedTotal")?.let { LikedCount(it, skipped) }
    }

    /** What the last listing of the favourites counted ([tracks]); null before one, or where it gave no count. */
    @Volatile private var likedRead: LikedCount? = null

    override suspend fun likedCount(ctx: Env): LikedCount? = likedRead

    /**
     * Qobuz's word now on a favourite gone from the list, by its own lookup through the connectors'
     * `qobuz.offer`: "playable", "unavailable", or "unknown" (as is a word this app does not know).
     * A Bridge from before the lookup answers "unknown method": no lookup, the sync keeps its bound
     * ([BridgePlugin.knows]). A failure carries Qobuz's HTTP status as its code where the connectors
     * gave one: a session ended, a limit or Qobuz down ends a sync's lookups.
     */
    override suspend fun offer(ctx: Env, trackId: String): Offer? = withContext(Dispatchers.IO) {
        if (!BridgePlugin.knows(OFFER)) return@withContext null
        val a = answer(ctx, OFFER, trackId)
        a.string("error")?.let { e ->
            if (BridgePlugin.refusedAsUnknown(OFFER, e)) return@withContext null
            throw ProviderException("$displayName: $e", code = a.int("status") ?: 0)
        }
        offerOf(a.string("offer"))
    }

    /**
     * Qobuz gives an album released again new track ids and refuses the old ones when added (its
     * answer: "You must pass at least one parameter when using an IN() condition"): the ids of a
     * refused addition are looked up ([offer]), and those it no longer offers are searched again.
     */
    override val checksIdsAtWrite: Boolean get() = true

    override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? = lostByOffer(ctx, ids)

    /**
     * The other editions of [source]'s album ([OtherEditions]): albums from the connectors'
     * `qobuz.editions` (a search for artist and album, and the refused track's artist's albums),
     * each picked one read with `qobuz.album`. A Bridge from before them answers "unknown method":
     * nothing, as before.
     */
    override suspend fun otherEditions(ctx: Env, source: Track, lostId: String): OtherEditions.Found {
        val q = OtherEditions.query(source) ?: return OtherEditions.Found(emptyList(), "no album on the song")
        var said = ""
        var own: String? = null
        val albums = known(ctx, EDITIONS, q, mapOf("track" to lostId), { a -> said = a.string("said").orEmpty(); own = a.string("own") }) { j -> j.arr.mapNotNull { toAlbum(it) } }
            ?: return OtherEditions.Found(emptyList(), "the connectors cannot list editions (an older plugin)")
        return OtherEditions.songs(source, albums, said, own) { id -> albumTracks(ctx, id) }
    }

    override fun albumLink(text: String): String? = TrackLinks.qobuzAlbum(text)

    override suspend fun albumTracks(ctx: Env, albumId: String): List<Track> =
        known(ctx, ALBUM, albumId) { j -> j.arr.mapNotNull { toTrack(it) } }.orEmpty()

    /** [method]'s answer read by [map]; null when the connectors do not know the method (a Bridge from before it). */
    private suspend fun <T> known(
        ctx: Env, method: String, arg: String?, extras: Map<String, Any> = emptyMap(), seen: (Answer) -> Unit = {}, map: (JsonElement?) -> T,
    ): T? = withContext(Dispatchers.IO) {
        if (!BridgePlugin.knows(method)) return@withContext null
        val a = answer(ctx, method, arg, extras)
        a.string("error")?.let { e ->
            if (BridgePlugin.refusedAsUnknown(method, e)) return@withContext null
            throw ProviderException("$displayName: $e")
        }
        seen(a)
        map(parseJson(a.string("json") ?: ""))
    }

    /** Through the Bridge's `qobuz.find`, which reads only until the tracks turn up; an older Bridge reads the whole playlist. */
    override suspend fun findEntries(ctx: Env, playlistId: String, tracks: List<Track>, seen: (List<Track>) -> Unit): List<Track> {
        if (MusicProvider.isLibrary(playlistId)) return super.findEntries(ctx, playlistId, tracks, seen)
        return MusicProvider.entriesOrWhole(ctx, id, {
            withContext(Dispatchers.IO) {
                val a = call(ctx, "qobuz.find", playlistId, mapOf("ids" to tracks.map { it.id }.distinct().toTypedArray()))
                parseJson(a.string("json") ?: "[]").arr.mapNotNull { toTrack(it) }
            }.also(seen)
        }) { super.findEntries(ctx, playlistId, tracks, seen) }
    }

    /**
     * Qobuz's store search, in the phone's storefront: play.qobuz.com turns phones away ("at least
     * 1024 pixels"). A song found there opens in Qobuz's app, whose Share gives the link to paste.
     */
    override fun webSearchUrl(ctx: Env, query: String): String =
        java.util.Locale.getDefault().let { "https://www.qobuz.com/" + WantedBuy.qobuzLocale(it.language, it.country) + "/search?q=" + Uri.encode(query) }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val q = listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }, Matcher.searchTitle(track.title)).joinToString(" ")
        val r = io(ctx, "qobuz.search", q, listOfNotNull(track.isrcNorm?.let { "isrc" to it }).toMap()) { j -> j.arr.mapNotNull { toTrack(it) } }
        if (r.isNotEmpty()) return r
        return io(ctx, "qobuz.search", Matcher.searchTitle(track.title)) { j -> j.arr.mapNotNull { toTrack(it) } }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx, "qobuz.create", null, mapOf("name" to name, "description" to description)) { j ->
            j["id"].str?.let { Playlist(it, name, 0, description = description) } ?: throw ProviderException("Qobuz: playlist not created")
        }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        withContext(Dispatchers.IO) { call(ctx, "qobuz.rename", playlistId, mapOf("name" to name)) }
    }

    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        withContext(Dispatchers.IO) { call(ctx, "qobuz.visibility", playlistId, mapOf("public" to public)) }
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        withContext(Dispatchers.IO) { call(ctx, "qobuz.delete", playlistId) }
    }

    /** Qobuz's refusal of a track it does not offer, said in words the user reads (the review, its toast). */
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = try {
        write(ctx, "qobuz.add", playlistId, tracks)
    } catch (e: ProviderException) {
        if (OtherEditions.notOffered(e.message)) throw ProviderException(ctx.text("qobuz_not_offered"), e, e.code) else throw e
    }

    /** Entries go by a lasting id (or the track's own): one read a few minutes ago names the same entry, or none. */
    override val keepsEntryIds: Boolean get() = true
    override fun entryProof(playlistId: String) = if (MusicProvider.isLibrary(playlistId)) MusicProvider.EntryProof.NONE else MusicProvider.EntryProof.ENTRY_ID

    /** By entry where the listing gave one (Qobuz removes a playlist's entries, not tracks). */
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = write(ctx, "qobuz.remove", playlistId, tracks)

    /** In chunks, so a long list shows its progress in the log. */
    private suspend fun write(ctx: Env, method: String, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val id = if (playlistId == MusicProvider.LIKED_ID) LIKED else playlistId
        withContext(Dispatchers.IO) {
            tracks.chunked(50).forEach { chunk ->
                call(ctx, method, id, mapOf(
                    "ids" to chunk.map { it.id }.toTypedArray(),
                    "items" to chunk.map { it.itemId.orEmpty() }.toTypedArray(),
                ))
            }
        }
    }

    private fun toTrack(j: JsonElement?): Track? {
        val id = j["id"].str ?: return null
        return Track(
            id = id,
            title = j["title"].str ?: return null,
            artists = j["artists"].arr.mapNotNull { it.str },
            album = j["album"].str ?: "",
            durationMs = j["durationMs"].long ?: 0,
            isrc = j["isrc"].str,
            itemId = j["setVideoId"].str,
            explicit = j["explicit"].bool,
            year = j["year"].long?.toInt() ?: 0,
            available = j["available"].bool,
        )
    }

    /** An album row of `qobuz.editions` ([Track.kind] album): its id, title, artist, and whether Qobuz streams it. */
    private fun toAlbum(j: JsonElement?): Track? {
        val id = j["id"].str ?: return null
        return Track(
            id = id, title = j["title"].str ?: return null,
            artists = j["artists"].arr.mapNotNull { it.str },
            durationMs = j["durationMs"].long ?: 0,
            year = j["year"].long?.toInt() ?: 0,
            kind = Track.KIND_ALBUM,
            available = j["available"].bool,
        )
    }

    /** An entry the connectors listed and could not read (no id or no title), with what it came with: counted, never synced. */
    private fun unreadable(j: JsonElement?): Track = Track(
        id = j["id"].str.orEmpty(), title = j["title"].str.orEmpty(),
        artists = j["artists"].arr.mapNotNull { it.str }, album = j["album"].str.orEmpty(),
    )

    private suspend fun <T> io(ctx: Env, method: String, arg: String? = null, extras: Map<String, Any> = emptyMap(), map: (JsonElement?) -> T): T =
        withContext(Dispatchers.IO) { map(parseJson(call(ctx, method, arg, extras).string("json") ?: "")) }

    /** [method]'s answer, its error thrown. */
    private fun call(ctx: Env, method: String, arg: String? = null, extras: Map<String, Any> = emptyMap()): Answer =
        answer(ctx, method, arg, extras).also { a -> a.string("error")?.let { throw ProviderException("$displayName: $it") } }

    /** [method]'s answer as it came, an error in it included ([offer] reads that). */
    private fun answer(ctx: Env, method: String, arg: String? = null, extras: Map<String, Any> = emptyMap()): Answer {
        if (!connectors.installed(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        return try {
            connectors.call(ctx, method, arg, extras, slot)
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException("$displayName: no answer")
    }

    companion object {
        const val SERVICE = "qobuz_web"
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.QOBUZ_LOGIN"
        /** The status call of this service, which says whether the connectors take extra accounts. */
        const val STATUS = "qobuz.status"
        /** Qobuz's mark is black: near-black here, which the logo circle edges on a dark theme. */
        const val BRAND = 0xFF141414
        /** The liked songs as the connectors name them. */
        private const val LIKED = "__liked__"
        /** A track looked up by id (track/get): a Bridge from before it answers "unknown method". */
        const val OFFER = "qobuz.offer"
        /** Other editions of an album, as album rows: a Bridge from before it answers "unknown method". */
        const val EDITIONS = "qobuz.editions"
        /** One album's tracks: a Bridge from before it answers "unknown method". */
        const val ALBUM = "qobuz.album"

        /** The connectors' word for a track's lookup ([offer]); one this app does not know says nothing: unknown. */
        internal fun offerOf(word: String?): Offer = when (word) {
            "playable" -> Offer.PLAYABLE
            "unavailable" -> Offer.UNAVAILABLE
            else -> Offer.UNKNOWN
        }
    }
}
