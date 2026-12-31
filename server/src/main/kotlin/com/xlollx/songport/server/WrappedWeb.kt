package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json as coreJson
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.CoverArt
import com.xlollx.songport.sync.DeezerCatalog
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.HopbackLibrary
import com.xlollx.songport.sync.HopbackLeftOut
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.PlayHistory
import com.xlollx.songport.sync.PosterPalette
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Calendar
import javax.imageio.ImageIO

/**
 * "Your Wrapped, whenever you want", from what was really listened to (Features.v2), on the
 * server as in the app: a listening service connected here (Last.fm, ListenBrainz, a personal
 * server's play counts, Spotify, Spotify (web), Deezer, TIDAL, YouTube Music's recent plays), a
 * period, and the top artists and songs, the musical age and the decades, made by :core's
 * [Wrapped.fromListening]. Kept in the user's own history (the app's, [Wrapped.remember]).
 *
 * The page (Tools › Hopback), the API (GET and POST /api/v1/hopback, the card as a PNG), the
 * command line (`trackhop hopback`) and MCP (get_hopback, make_hopback). The card is drawn here
 * with Java's own 2D drawing (the app's renderer is Android's Canvas): a plainer one, the same
 * figures; the page also shows it as HTML, with the covers.
 */
internal object ServerWrapped {
    /** Hopback: the feature's name, a brand (never translated). Its page, its task, its card. */
    const val NAME = "Hopback"
    const val TITLE = NAME
    val NO_SOURCE get() = tx("web_connect_a_listening_service_first")

    /** The start of a library's key where the service also has a listening source ("library:spotify"): its playlists, not its plays. */
    const val LIBRARY = "library:"

    /** Said to the person: the source, the period or the service refused. */
    class Refused(message: String, val code: Int = 400) : Exception(message)

    /**
     * Tests: stands in for the connected listening services and what they say, and for the music
     * services whose own library makes their Hopback ([libraries], the songs [library] gives for each;
     * or, where [shelf] tells one, its lists, each list's songs from [list]).
     */
    internal class Fake(
        val sources: List<Pair<Listening.Source, MusicProvider>>,
        val libraries: List<MusicProvider> = emptyList(),
        val library: (MusicProvider) -> List<Track> = { emptyList() },
        val shelf: (MusicProvider) -> HopbackLibrary.Shelf? = { null },
        val list: (MusicProvider, String) -> List<Track> = { _, _ -> emptyList() },
        val report: (Listening.Source, Listening.Period) -> Listening.Report,
    )
    @Volatile internal var fake: Fake? = null

    /** The year and cover of a song the service did not date (DeezerCatalog, as the app); tests replace it. */
    @Volatile internal var details: suspend (Track) -> Listening.Details? = { DeezerCatalog.details(it) }

    /** The listening sources a Hopback can be made from: every one connected, one Spotify ([ServerListening.choices]). */
    fun sources(env: Env): List<Pair<Listening.Source, MusicProvider>> = fake?.sources ?: ServerListening.choices(ServerListening.sources(env))

    /** The music services connected whose libraries (playlists and liked songs) a Hopback can be made from, several together. */
    fun libraries(env: Env): List<MusicProvider> = fake?.let { it.libraries } ?: ServerListening.libraries(env)

    /** What [p] offers a Hopback: its liked songs and the playlists the user made there. */
    suspend fun shelf(env: Env, p: MusicProvider): HopbackLibrary.Shelf? {
        fake?.let { return it.shelf(p) }
        return HopbackLibrary.shelf(env, p)
    }

    /** Some lists could not be read, so their songs are missing: the app's words; null when all were. */
    fun unreadLine(unread: Int): String? = if (unread > 0) Texts.plural("discover_lists_unread", unread, unread) else null

    /** [unreadLine] on a page, with the way to try again at [again]; empty when every list was read. */
    fun unreadNote(unread: Int, again: String): String =
        unreadLine(unread)?.let { """<p class="warn">${h(it)} <a href="${h(again)}">${h(Texts.t("artists_retry"))}</a></p>""" }.orEmpty()

    /** [p]'s songs that [pick] reads (all of its library when null), and what is kept of the choice; nothing of another service. */
    private suspend fun readLibrary(env: Env, p: MusicProvider, pick: Wrapped.LibraryPick?, progress: (String) -> Unit): Pair<HopbackLibrary.Read, Wrapped.Library> {
        val name = connector(p).name
        val shelf = shelf(env, p)
        // A test's whole library, without lists to pick from.
        if (shelf == null) return HopbackLibrary.Read(fake?.library?.invoke(p) ?: emptyList()) to Wrapped.Library(name)
        val got = HopbackLibrary.read(
            HopbackLibrary.toRead(shelf, pick),
            { done, total -> if (done < total) progress(tx("web_reading_playlist_of_2", ServerListening.brand(p), done + 1, total)) },
        ) { pl -> fake?.list?.invoke(p, pl.id) ?: p.tracks(env, pl.id) }
        return got to HopbackLibrary.kept(name, shelf, pick)
    }

    /**
     * A Hopback of the libraries of [picks] (each service with what it reads; all of it where null), the same song on
     * two of them counted once; its top artists by how many songs they have. [artists] (TIDAL's, with their streams)
     * in their place. The lists that could not be read are counted ([Wrapped.Saved.unread]). Null with no songs; when
     * that is because they could not be read, and there are no [artists] to tell instead, the service's refusal.
     */
    private suspend fun fromLibraries(
        env: Env, picks: List<Pair<MusicProvider, Wrapped.LibraryPick?>>, progress: (String) -> Unit,
        artists: List<Listening.ArtistPlays> = emptyList(),
    ): Wrapped.Saved? {
        val tracks = ArrayList<Track>()
        val used = ArrayList<MusicProvider>()
        val kept = ArrayList<Wrapped.Library>()
        var unread = 0
        var refusal: Refused? = null
        val leftOut = HopbackLeftOut.rule(env)
        fun refused(p: MusicProvider, e: Exception) = Refused("${p.label(env)}: ${e.message ?: e.javaClass.simpleName}", 502)
        for ((p, pick) in picks) {
            progress(tx("web_reading", ServerListening.brand(p)))
            val (read, library) = try { readLibrary(env, p, pick, progress) } catch (e: CancellationException) { throw e } catch (e: Exception) { throw refused(p, e) }
            unread += read.unread
            if (refusal == null) refusal = read.error?.let { refused(p, it) }
            val songs = read.tracks.filterNot(leftOut::song)
            if (songs.isNotEmpty()) { tracks += songs; used += p; kept += library }
        }
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val s = Wrapped.compute(tracks, year)
        if (s.trackCount == 0) return if (artists.isEmpty() && refusal != null) throw refusal else null
        val services = Wrapped.services(used.map { Wrapped.Connector(it.id, it.serviceId, it.displayName, it.familyName, it.brandColor) })
        val w = Wrapped.save(s, services, year, System.currentTimeMillis(), libraries = kept, unread = unread)
        return if (artists.isNotEmpty() && used.size == 1) Wrapped.withArtists(w, artists, connector(used.first())) else w
    }

    /** A Hopback of [p]'s whole library alone; [artists] (TIDAL's, with their streams) as its top artists. */
    private suspend fun fromLibrary(env: Env, p: MusicProvider, progress: (String) -> Unit, artists: List<Listening.ArtistPlays> = emptyList()): Wrapped.Saved? =
        fromLibraries(env, listOf(p to null), progress, artists)

    private suspend fun read(env: Env, s: Listening.Source, p: MusicProvider, period: Listening.Period, onSongs: (Int) -> Unit = {}): Listening.Report =
        fake?.report?.invoke(s, period) ?: ServerListening.read(env, s, p, period, onSongs = onSongs)

    fun history(env: ServerEnv): List<Wrapped.Saved> = env.store.data.wrapped

    /** A Wrapped kept: by its id, or "latest". */
    fun find(env: ServerEnv, id: String): Wrapped.Saved? =
        history(env).let { h -> if (id == "latest") h.firstOrNull() else h.firstOrNull { it.id == id } }

    fun period(asked: String?): Listening.Period? = asked?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { a ->
        Listening.Period.of(a.replace('-', '_')) ?: throw Refused("\"period\" is one of ${Listening.Period.entries.joinToString(", ") { it.key }}.")
    }

    /** The libraries among [libs] that [key] names: its connector id or service id, "library:" before it or not. */
    private fun library(libs: List<MusicProvider>, key: String): MusicProvider? {
        val k = key.trim().lowercase().removePrefix(LIBRARY)
        return libs.firstOrNull { it.id.lowercase() == k } ?: libs.firstOrNull { it.serviceId.lowercase() == k }
    }

    private fun unknown(asked: String, all: List<Pair<Listening.Source, MusicProvider>>, libs: List<MusicProvider>) =
        Refused("\"$asked\" is not a service connected here: " + (all.map { ServerListening.key(it.first) } + libs.map { libraryKey(it, all) }).distinct().joinToString(", ") + ".")

    /** A library's key in the lists of sources: its service id, "library:" before it where that service's plays are a source too. */
    fun libraryKey(p: MusicProvider, listening: List<Pair<Listening.Source, MusicProvider>>): String =
        if (listening.any { (s, l) -> ServerListening.key(s) == p.serviceId.lowercase() || s.serviceId == p.serviceId || l.id == p.id }) LIBRARY + p.serviceId else p.serviceId

    /**
     * A Wrapped of what was played on [asked] (a source's key, its service or connector id; the
     * best one connected when null) over [period] (the nearest the service can tell), kept in the
     * history; or of the libraries of several services: [libraries] (each with the playlists it reads), or
     * [asked] naming them split by commas ("spotify,ytmusic", every playlist of each). A service with both is its
     * plays under its own key, its library under "library:" and its key. Throws [Refused] with words for the person.
     */
    suspend fun make(
        env: ServerEnv, asked: String?, period: Listening.Period?, progress: (String) -> Unit = {},
        libraries: List<Wrapped.LibraryPick> = emptyList(),
    ): Wrapped.Saved {
        val all = sources(env)
        val libs = libraries(env)
        if (all.isEmpty() && libs.isEmpty()) throw Refused(NO_SOURCE, 409)
        val k = asked?.trim()?.lowercase().orEmpty()
        val keys = k.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        // Several libraries: from [libraries], or named in [asked].
        val picks: List<Pair<MusicProvider, Wrapped.LibraryPick?>>? = when {
            libraries.isNotEmpty() -> libraries.map { pick ->
                val p = library(libs, pick.connector) ?: throw unknown(pick.connector, all, libs)
                p to pick.copy(connector = p.id)
            }
            keys.size > 1 -> keys.map { key -> (library(libs, key) ?: throw unknown(key, all, libs)) to null }
            else -> null
        }
        if (picks != null) {
            if (picks.none { (_, pick) -> pick?.reads != false }) throw Refused(tx("web_pick_at_least_a_playlist_or"))
            return keep(env, fromLibraries(env, picks.distinctBy { it.first.id }, progress)
                ?: throw Refused(tx("web_no_songs_in_the_playlists_or"), 404))
        }
        val listening = if (k.startsWith(LIBRARY)) null else if (k.isEmpty()) all.firstOrNull() else all.firstOrNull { (s, p) -> sourceMatches(s, p, k) }
        // Every music service: a Hopback of its own playlists and liked songs.
        val library = if (listening != null) null else if (k.isEmpty()) libs.firstOrNull() else library(libs, k)
        if (listening == null && library == null) throw unknown(asked.orEmpty(), all, libs)
        if (library != null) {
            val saved = fromLibrary(env, library, progress)
                ?: throw Refused(tx("web_has_no_songs_in_your_playlists", ServerListening.brand(library)), 404)
            return keep(env, saved)
        }
        val (s, p) = listening!!
        val per = Listening.period(s, period, PlayHistory.periods(env, s, p))
        progress(tx("web_reading", ServerListening.brand(p)))
        var report: Listening.Report? = null
        val saved = try {
            if (s.artistsOnly) fromArtists(env, s, p, per, progress)
            else listened(env, s, p, per, read(env, s, p, per) { n -> progress(tx("web_reading_songs_played", ServerListening.brand(p), n)) }, progress, filled = { report = it })
        } catch (e: CancellationException) { throw e } catch (e: Refused) { throw e } catch (_: Listening.MissingScope) {
            throw Refused(tx("web_the_sign_in_predates_reading_your_2", ServerListening.brand(p)), 409)
        } catch (e: Exception) {
            throw Refused("${p.label(env)}: ${e.message ?: e.javaClass.simpleName}", 502)
        }
        env.store.update { d -> d.copy(wrapped = Wrapped.remember(d.wrapped, saved)) }
        // Its songs too, to save as a playlist: those of plays only, never a library's.
        report?.takeIf { saved.listening }?.let { HopbackMonth.keep(env, saved, it) }
        env.log("hopback", "made from ${p.displayName} (${per.key}): ${saved.topTracks.size} songs, ${saved.topArtists.size} artists")
        return saved
    }

    /** A Hopback of libraries, kept in the history. */
    private fun keep(env: ServerEnv, saved: Wrapped.Saved): Wrapped.Saved {
        env.store.update { d -> d.copy(wrapped = Wrapped.remember(d.wrapped, saved)) }
        env.log("hopback", "made from the playlists and liked songs of ${saved.services.joinToString(", ") { it.name }}: ${saved.topArtists.size} artists")
        return saved
    }

    private fun sourceMatches(s: Listening.Source, p: MusicProvider, asked: String): Boolean {
        val k = asked.trim().lowercase()
        return ServerListening.key(s) == k || s.serviceId == k || p.id.lowercase() == k
    }

    private fun connector(p: MusicProvider) = Wrapped.services(listOf(Wrapped.Connector(p.id, p.serviceId, p.displayName, p.familyName, p.brandColor))).first()

    private suspend fun listened(
        env: Env, s: Listening.Source, p: MusicProvider, period: Listening.Period, report: Listening.Report, progress: (String) -> Unit,
        artists: List<Listening.ArtistPlays> = emptyList(), artistsFrom: MusicProvider? = null, filled: (Listening.Report) -> Unit = {},
    ): Wrapped.Saved {
        // An artists-only report (TIDAL with no other service to tell the songs) is a Hopback of its artists.
        if (report.tracks.isEmpty() && report.artists.isEmpty() && artists.isEmpty()) throw Refused(tx("web_has_no_plays_to_tell_for", ServerListening.brand(p)), 404)
        val all = Listening.fill(report, onProgress = { done, total -> if (total > 0) progress(tx("web_looking_up_years_and_covers_of", minOf(done + 1, total), total)) }) { details(it) }
        filled(all)
        val w = Wrapped.fromListening(HopbackLeftOut.report(all, HopbackLeftOut.rule(env)), connector(p), period, Calendar.getInstance().get(Calendar.YEAR), System.currentTimeMillis())
        return if (artistsFrom != null && artists.isNotEmpty()) Wrapped.withArtists(w, artists, connector(artistsFrom)) else w
    }

    /**
     * A TIDAL Hopback, TIDAL alone: the top artists (and their streams) from its activity, the songs
     * from its own playlists and liked songs, never from another service. With no songs there, the
     * Hopback has the artists alone; with no artists either, there is nothing to tell.
     */
    private suspend fun fromArtists(
        env: Env, s: Listening.Source, p: MusicProvider, period: Listening.Period, progress: (String) -> Unit,
    ): Wrapped.Saved {
        val heard = try { read(env, s, p, period).artists } catch (e: CancellationException) { throw e } catch (_: Listening.Unavailable) { emptyList() }
        val leftOut = HopbackLeftOut.rule(env)
        val artists = heard.filterNot { leftOut.artist(it.name) }
        fromLibrary(env, p, progress, artists)?.let { return it }
        if (artists.isEmpty()) throw Refused(tx("web_has_no_plays_to_tell_for_2", ServerListening.brand(p)), 404)
        return listened(env, s, p, period, Listening.Report(emptyList(), artists), progress)
    }

    // ------------------------------------------------------------------ words

    fun eyebrow(w: Wrapped.Saved): String = when (Listening.Period.of(w.period)) {
        Listening.Period.MONTH -> tx("discover_wrapped_eyebrow_month")
        Listening.Period.HALF_YEAR -> tx("web_my_last_six_months")
        Listening.Period.YEAR -> tx("web_my_last_twelve_months")
        Listening.Period.RECENT -> tx("discover_wrapped_eyebrow_recent")
        Listening.Period.ALL -> tx("discover_wrapped_eyebrow_all")
        null -> tx("web_my_so_far", w.year)
    }

    /**
     * Where a Hopback comes from, as the app says it: "From your listening on Last.fm"; one library whole, "From your
     * playlists and liked songs on Spotify"; else each library named, with the playlists read where not all were
     * ("Spotify · 4 playlists + YouTube Music", "Spotify + 2 other services").
     */
    fun sourceLine(w: Wrapped.Saved): String {
        w.services.firstOrNull()?.takeIf { w.listening }?.let { return tx("discover_wrapped_from_listening", it.name) + playedSince(w)?.let { d -> " · $d" }.orEmpty() }
        val parts = Wrapped.parts(w)
        if (parts.isEmpty()) return tx("discover_wrapped_from_playlists")
        if (parts.size == 1 && parts[0].whole) return tx("discover_wrapped_from_library", parts[0].name)
        val f = parts.map { p -> detail(p)?.let { "${p.name} · $it" } ?: p.name }
        return when (f.size) { 1 -> f[0]; 2 -> "${f[0]} + ${f[1]}"; else -> tx("web_other_services_2", f[0], f.size - 1) }
    }

    /** The card's foot for a Hopback of libraries, as the app's label says it: "From Spotify (4 playlists) and YouTube Music"; null for one of listening. */
    fun labelLine(w: Wrapped.Saved): String? {
        val parts = Wrapped.parts(w).ifEmpty { return null }
        val f = parts.map { p -> detail(p)?.let { "${p.name} ($it)" } ?: p.name }
        return when (f.size) { 1 -> tx("to_fix_from", f[0]); 2 -> tx("hopback_label_from_two", f[0], f[1]); else -> tx("web_from_and_other_services", f[0], f.size - 1) }
    }

    /** What was read of [p], said after its name; null when all of it was. */
    private fun detail(p: Wrapped.Library): String? = when {
        p.whole -> null
        p.playlists == Wrapped.ALL_PLAYLISTS -> tx("hopback_from_no_liked")
        p.playlists == 0 && p.liked -> tx("hopback_from_liked_only")
        else -> tp("hopback_from_playlists", p.playlists, p.playlists) + if (p.liked) "" else ", ${tx("hopback_from_no_liked")}"
    }

    fun periodLabel(p: Listening.Period): String = when (p) {
        Listening.Period.MONTH -> tx("discover_wrapped_period_month"); Listening.Period.HALF_YEAR -> tx("web_six_months"); Listening.Period.YEAR -> tx("web_twelve_months")
        Listening.Period.RECENT -> tx("web_latest_plays_2"); Listening.Period.ALL -> tx("discover_wrapped_period_all")
    }

    fun headline(w: Wrapped.Saved): String = w.age?.let { tx("web_musical_age", it) } ?: w.topArtist ?: eyebrow(w)

    fun json(w: Wrapped.Saved): JsonObject = buildJsonObject {
        coreJson.encodeToJsonElement(Wrapped.Saved.serializer(), w).jsonObject.forEach { (k, v) -> put(k, v) }
        put("eyebrow", eyebrow(w))
        put("from", sourceLine(w))
        put("card", "/api/v1/hopback/${w.id}/card")
        put("change", ServerHopbackMonth.changeJson(w))
        put("covered", ServerHopbackMonth.covers(w)?.let { JsonPrimitive(it) } ?: JsonNull)
    }

    /**
     * The libraries asked in an API call or a form: `[{"service": "spotify", "playlists": ["id", …], "liked": true}, …]`,
     * "playlists" left out for every one of them (new ones join by themselves). Empty when not asked.
     */
    /**
     * The libraries named by the command line's and the MCP's --playlists entries, each "service" (all of its library),
     * "service:all" (every playlist), "service:liked" (its liked songs) or "service:<playlist id>"; split by commas too.
     * A service with only some named reads only those.
     */
    fun picksOf(entries: List<String>): List<Wrapped.LibraryPick> {
        val by = LinkedHashMap<String, MutableList<String?>>()
        for (e in entries.flatMap { it.split(',') }.map { it.trim().removePrefix(LIBRARY) }.filter { it.isNotEmpty() }) {
            val service = e.substringBefore(':').trim()
            if (service.isEmpty()) throw Refused("\"$e\": name the service before the playlist (spotify:<playlist id>).")
            by.getOrPut(service) { ArrayList() } += e.substringAfter(':', "").trim().takeIf { it.isNotEmpty() }
        }
        return by.map { (service, parts) ->
            if (parts.all { it == null }) Wrapped.LibraryPick(service)
            else {
                val named = parts.filterNotNull()
                Wrapped.LibraryPick(service, all = "all" in named, playlists = named.filter { it != "all" && it != "liked" }.distinct(), liked = "liked" in named)
            }
        }
    }

    /** [picks] as the API's "libraries". */
    fun picksJson(picks: List<Wrapped.LibraryPick>): JsonArray = JsonArray(picks.map { k ->
        buildJsonObject {
            put("service", k.connector)
            if (!k.all) put("playlists", JsonArray(k.playlists.map { JsonPrimitive(it) }))
            put("liked", k.liked)
        }
    })

    fun picks(e: JsonElement?): List<Wrapped.LibraryPick> {
        val list = e as? JsonArray ?: return emptyList()
        return list.map { item ->
            val o = item as? JsonObject ?: throw Refused("\"libraries\" is a list of {\"service\", \"playlists\", \"liked\"}.")
            val service = o.text("service") ?: o.text("connector") ?: throw Refused("Each of \"libraries\" names its \"service\".")
            val ids = (o["playlists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            val liked = (o["liked"] as? JsonPrimitive)?.booleanOrNull ?: true
            Wrapped.LibraryPick(service, all = ids == null, playlists = ids.orEmpty(), liked = liked)
        }
    }

    /** What the library [asked] offers ([shelf]), as JSON: its liked songs (or null) and its playlists with their songs (-1: not told). */
    fun shelfJson(env: ServerEnv, asked: String): Pair<Int, JsonObject> {
        val p = library(libraries(env), asked) ?: return 404 to buildJsonObject { put("error", "\"$asked\" is not a music service connected here.") }
        val shelf = try { runBlocking { shelf(env, p) } } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return 502 to buildJsonObject { put("error", "${p.label(env)}: ${e.message ?: e.javaClass.simpleName}") }
        } ?: HopbackLibrary.Shelf(null, emptyList())
        fun list(pl: com.xlollx.songport.model.Playlist) = buildJsonObject { put("id", pl.id); put("name", pl.name); put("tracks", pl.trackCount); pl.imageUrl?.let { put("image", it) } }
        return 200 to buildJsonObject {
            put("service", ServerListening.brand(p)); put("connector", p.id); put("max", HopbackLibrary.MAX_PLAYLISTS)
            put("liked", shelf.liked?.let { list(it) } ?: JsonNull)
            put("playlists", JsonArray(shelf.playlists.map { list(it) }))
        }
    }

    fun sourcesJson(env: Env, list: List<Pair<Listening.Source, MusicProvider>>, libraries: List<MusicProvider> = emptyList()): JsonArray = JsonArray(list.map { (s, p) ->
        buildJsonObject {
            put("source", ServerListening.key(s)); put("service", ServerListening.brand(p)); put("connector", p.id)
            put("periods", JsonArray(PlayHistory.periods(env, s, p).map { JsonPrimitive(it.key) })); put("countsPlays", s.counts)
        }
    } + libraries.map { p ->
        // A music service's library (playlists and liked songs): several can make one Hopback together.
        buildJsonObject {
            put("source", libraryKey(p, list)); put("service", ServerListening.brand(p)); put("connector", p.id)
            put("periods", JsonArray(emptyList())); put("countsPlays", false); put("library", true)
        }
    })

    // ------------------------------------------------------------------ the page's choice

    /** [com.xlollx.songport.data.Settings.wrappedSource] for a Hopback of the libraries in its hopbackLibraries (as the app). */
    const val FROM_LIBRARIES = "libraries"

    /**
     * The libraries ticked on the page's form ([raw]: every field, repeated ones too): "library" once per connector,
     * with "playlists:<connector>" ("all", or a JSON list of playlist ids) and "liked:<connector>" ("0" leaves the
     * liked songs out). Without scripts the hidden fields keep "all" and "1": the whole library.
     */
    /** A list of playlist ids, as the form's hidden fields carry it. */
    private val IDS = kotlinx.serialization.builtins.ListSerializer(String.serializer())

    fun formPicks(raw: List<Pair<String, String>>): List<Wrapped.LibraryPick> {
        val fields = raw.toMap()
        return raw.filter { it.first == "library" }.map { it.second.trim() }.filter { it.isNotEmpty() }.distinct().map { c ->
            val lists = fields["playlists:$c"]?.trim().orEmpty()
            val ids = if (lists.isEmpty() || lists == "all") null
                else runCatching { coreJson.decodeFromString(IDS, lists) }.getOrNull()
            Wrapped.LibraryPick(c, all = ids == null, playlists = ids.orEmpty(), liked = fields["liked:$c"] != "0")
        }
    }

    /**
     * The page's form, as the app's sheet "Make a new Hopback from": ONE listening source (a radio, with the period),
     * or SEVERAL libraries (checkboxes), each with "Playlists: all + liked songs" that opens the playlists' filter
     * (hopback-make.js). The two never mix. The last choice comes back ticked.
     */
    fun form(env: ServerEnv, sources: List<Pair<Listening.Source, MusicProvider>>, libraries: List<MusicProvider>): String {
        val st = env.store.data.settings
        val kept = if (st.wrappedSource == FROM_LIBRARIES) st.hopbackLibraries.filter { k -> libraries.any { it.id == k.connector } } else emptyList()
        val oldLibrary = libraries.firstOrNull { st.wrappedSource.isNotEmpty() && (it.id == st.wrappedSource || LIBRARY + it.serviceId == st.wrappedSource) }
        val picks = kept.ifEmpty { listOfNotNull(oldLibrary?.let { Wrapped.LibraryPick(it.id) }) }
        val chosen = if (picks.isNotEmpty()) null
            else sources.firstOrNull { (s, _) -> ServerListening.key(s) == st.wrappedSource || s.serviceId == st.wrappedSource } ?: sources.firstOrNull()
        // What each source can tell; the periods offered are those one of them has, as in the app's sheet.
        val told = sources.associate { (s, p) -> s to PlayHistory.periods(env, s, p) }
        val servers = told.filter { (s, l) -> s.server && l.size > 1 }.keys
        // All time is a choice too, once a server can tell more than that.
        val periods = told.values.flatten().filter { it.days > 0 }.distinct().sortedBy { it.days } + listOfNotNull(Listening.Period.ALL.takeIf { servers.isNotEmpty() })
        val period = Listening.Period.of(st.wrappedPeriod)?.takeIf { it.days > 0 || (it == Listening.Period.ALL && servers.isNotEmpty()) } ?: Listening.Period.HALF_YEAR
        fun row(mark: String, name: String, sub: String, input: String, data: String = "") =
            """<label class="hb-row"$data>$mark<span class="hb-txt"><b>${h(name)}</b><small>${h(sub)}</small></span>$input</label>"""
        return buildString {
            append(STYLE)
            append("""<form method="post" action="/tools/hopback" class="card hb-make" id="make">""")
            append("""<h2 class="hb-title">${th("hopback_new_sheet_title")}</h2><p class="muted hb-lead">${th("hopback_new_sheet_sub")}</p>""")
            if (sources.isNotEmpty()) {
                append("""<div class="hb-sec"><h3>${th("hopback_src_listening")}</h3><span>${th("hopback_src_one_at_a_time")}</span></div>""")
                if (periods.size > 1) append("""<div class="hb-periods" role="radiogroup" aria-label="${th("web_stats_period")}">""")
                // The one ticked is always one of them: Spotify's or Last.fm's, or what a server tells first.
                val ticked = period.takeIf { it in periods } ?: periods.firstOrNull()
                if (periods.size > 1) periods.forEach { p ->
                    append("""<label><input type="radio" name="period" value="${p.key}"${if (p == ticked) " checked" else ""}><span>${h(periodLabel(p))}</span></label>""")
                }
                if (periods.size > 1) append("</div>")
                sources.forEach { (s, p) ->
                    val sub = when {
                        s.server -> (if (s in servers) tx("web_plays_counted_over_the_period") else tx("web_play_counts_all_time")) + playHistorySince(env, p)?.let { ". $it" }.orEmpty()
                        Listening.Period.RECENT in s.periods -> tx("web_your_latest_plays")
                        s.periods.size == 1 -> tx("web_your_top_songs")
                        s.counts -> tx("web_plays_counted_over_the_period")
                        else -> tx("web_its_chart_of_your_most_played")
                    }
                    append(row(Html.logo(p.serviceId, p.brandColor, ServerListening.brand(p), 36), ServerListening.brand(p), sub,
                        """<input type="radio" name="source" value="${ServerListening.key(s)}"${if (chosen?.first == s) " checked" else ""}>""",
                        // Its periods, for the summary under the form: the one chosen, or the first it can tell.
                        """ data-periods="${told.getValue(s).joinToString(" ") { it.key }}" data-first="${h(periodLabel(told.getValue(s).first()))}""""))
                }
                if (libraries.isNotEmpty()) append("""<p class="hb-note">${th("hopback_src_no_mix")}</p><hr class="hb-hr">""")
            }
            if (libraries.isNotEmpty()) {
                append("""<div class="hb-sec"><h3>${th("hopback_src_library")}</h3><span>${th("hopback_src_several")}</span></div>""")
                libraries.forEach { p ->
                    val pick = picks.firstOrNull { it.connector == p.id }
                    val c = h(p.id)
                    val lists = if (pick == null || pick.all) "all" else coreJson.encodeToString(IDS, pick.playlists)
                    append("""<div class="hb-lib" data-connector="$c" data-name="${h(ServerListening.brand(p))}">""")
                    append(row(Html.logo(p.serviceId, p.brandColor, ServerListening.brand(p), 36), ServerListening.brand(p), tx("hopback_new_from_library"),
                        """<input type="checkbox" name="library" value="$c"${if (pick != null) " checked" else ""}>"""))
                    append("""<button type="button" class="hb-pl" hidden><span>${th("hopback_src_playlists_label")}</span> <b></b><i aria-hidden="true">›</i></button>""")
                    append("""<input type="hidden" name="playlists:$c" value="${h(lists)}"><input type="hidden" name="liked:$c" value="${if (pick?.liked == false) "0" else "1"}">""")
                    append("</div>")
                }
            }
            append("""<div class="hb-foot"><p class="muted" id="hb-summary" aria-live="polite"></p><button id="hb-go">${th("hopback_src_make")}</button></div></form>""")
            append("""<dialog id="hb-filter" aria-labelledby="hb-filter-title"></dialog>""")
            append(HopbackStory.makeWords())
            append("""<script type="module" src="/hopback/hopback-make.js"></script>""")
        }
    }

    /** The form's look: rows as the app's sheet, on the page's own colours (Html.CSS's variables). */
    private const val STYLE = """<style>
.hb-make{max-width:560px}.hb-title{margin:0}.hb-lead{margin:.2em 0 1em}
.hb-sec{display:flex;align-items:baseline;justify-content:space-between;margin:14px 0 6px}.hb-sec h3{margin:0;font-size:1em;color:var(--accent)}.hb-sec span{font-size:.85em;opacity:.7}
.hb-periods{display:flex;border:1px solid var(--line);border-radius:999px;overflow:hidden;margin:4px 0 6px}
.hb-periods label{flex:1;text-align:center;cursor:pointer}.hb-periods input{position:absolute;opacity:0;pointer-events:none}
.hb-periods span{display:block;padding:9px 6px;border-radius:999px}.hb-periods input:checked+span{background:var(--accent);color:var(--accent-ink);font-weight:600}
.hb-periods input:focus-visible+span{outline:2px solid var(--accent);outline-offset:-3px}
.hb-make.hb-libs .hb-periods{opacity:.5}
.hb-row{display:flex;align-items:center;gap:14px;padding:8px 2px;cursor:pointer;font-weight:400}.hb-txt{flex:1;display:flex;flex-direction:column;min-width:0}
.hb-txt small{opacity:.7}.hb-row input{width:22px;height:22px;margin:0;accent-color:var(--accent)}
.hb-make .hb-pl,html[data-style][data-style] .hb-make .hb-pl{display:flex;align-items:center;gap:6px;width:calc(100% - 50px);margin:0 0 8px 50px;padding:10px 14px;border-radius:12px;border:0;background:var(--surface-2);color:var(--ink);box-shadow:none;font:inherit;text-align:left;cursor:pointer}
.hb-make .hb-pl[hidden],html[data-style][data-style] .hb-make .hb-pl[hidden]{display:none}
.hb-pl span{opacity:.7}.hb-pl b{flex:1;font-weight:600}.hb-pl b.hb-some{color:var(--link)}.hb-pl i{font-style:normal;opacity:.7}
.hb-note{font-size:.88em;opacity:.75;margin:6px 0 12px}.hb-note::before{content:"ⓘ  "}.hb-hr{border:0;border-top:1px solid var(--line);margin:8px 0}
.hb-foot{border-top:1px solid var(--line);margin-top:14px;padding-top:12px}.hb-foot p{margin:0 0 10px}.hb-foot button{width:100%}
#hb-filter{width:min(560px,100vw);max-width:100vw;height:min(760px,100vh);height:min(760px,100dvh);max-height:100vh;max-height:100dvh;padding:0;border:0;border-radius:18px;background:var(--surface);color:inherit}
#hb-filter::backdrop{background:rgba(0,0,0,.45)}
@media (max-width:600px){#hb-filter{width:100vw;height:100vh;height:100dvh;border-radius:0;margin:0}}
#hb-filter .hf{display:flex;flex-direction:column;height:100%}#hb-filter header{display:flex;align-items:center;gap:8px;padding:12px 16px}
#hb-filter header h2{margin:0;font-size:1.25em;flex:1}#hb-filter .hf-x{background:none;border:0;font-size:1.4em;color:inherit;cursor:pointer;padding:4px 10px}
#hb-filter input[type=search]{margin:0 16px;width:calc(100% - 32px);border-radius:999px;padding:10px 16px}
#hb-filter .hf-bar{display:flex;align-items:center;gap:6px;padding:8px 16px}#hb-filter .hf-bar span{flex:1;font-weight:600}
#hb-filter .hf-bar button{background:none;border:0;color:var(--accent);font:inherit;font-weight:600;cursor:pointer;padding:6px 8px}@media (pointer:coarse){#hb-filter .hf-bar button{min-height:44px}}
#hb-filter .hf-list{flex:1;overflow:auto;padding:0 16px}#hb-filter h3{font-size:.95em;color:var(--accent);margin:14px 0 4px;display:flex;justify-content:space-between}
#hb-filter h3 small{opacity:.7;color:inherit;font-weight:400}
#hb-filter .hf-tile{width:44px;height:44px;border-radius:8px;background:var(--surface-2);display:grid;place-items:center;flex:none;object-fit:cover}
#hb-filter .hf-heart{background:var(--accent);color:var(--accent-ink)}
#hb-filter footer{border-top:1px solid var(--line);padding:12px 16px;margin:0;max-width:none;color:inherit;font-size:inherit;line-height:normal}#hb-filter footer p{margin:0 0 10px;font-size:.9em;opacity:.8}#hb-filter footer button{width:100%}
</style>"""

    // ------------------------------------------------------------------ the card

    /** Hopback's subtitle ("Year Rewind"), the app's one string (hopback_subtitle): the card's top line, after the wordmark. */
    fun subtitle(env: ServerEnv): String = env.text("hopback_subtitle")

    /** The card in the page's language where this system has its letters (a small container has none for Japanese), else in English. */
    fun page(env: ServerEnv, w: Wrapped.Saved): ByteArray? = inItsLetters { png(w, subtitle(env)) }

    /** [draw]'s picture in the page's language, or in English where this system has no letters for it. */
    internal fun <T> inItsLetters(draw: () -> T): T {
        val said = Texts.speaking.get()
        if (said != null && Font(Font.SANS_SERIF, Font.PLAIN, 28).canDisplayUpTo(tx("web_top_songs")) >= 0) Texts.speaking.set(Strings.english)
        try { return draw() } finally { Texts.speaking.set(said) }
    }

    /**
     * The card as a PNG, drawn with Java's 2D drawing, Hopback's wordmark and [subtitle] on top ("[hopback] · Year
     * Rewind"); null where it cannot be drawn (a system without fonts).
     */
    fun png(w: Wrapped.Saved, subtitle: String? = null): ByteArray? = try {
        draw(HopbackDeck.tidy(w), subtitle)
    } catch (e: Throwable) {
        if (e is VirtualMachineError) throw e
        null
    }

    private const val W = 1080
    /** The card's foot: where Hopback lives (the cards' trackhop.org/hopback). */
    const val SITE = "trackhop.org/hopback"
    private const val H = 1350
    private const val M = 84f

    private fun color(c: Int, alpha: Int = 255) = Color((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, alpha)

    /** What a card says: rows of (name, the line under it, how much), [mark]: Hopback's wordmark on top with these words after it. */
    internal class Sheet(
        val seed: String, val mark: String?, val eyebrow: String, val headline: String, val sub: String?,
        val artistsTitle: String, val artists: List<Pair<String, String?>>, val songs: List<Triple<String, String, String?>>,
        val facts: String, val foot: String, val site: String,
    )

    private fun draw(w: Wrapped.Saved, subtitle: String?): ByteArray = draw(Sheet(
        seed = w.topArtist ?: w.id, mark = subtitle, eyebrow = eyebrow(w), headline = headline(w),
        sub = w.bornIn?.let { tx("web_you_listen_like_someone_born_in", it) } ?: w.topArtist?.takeIf { w.age != null }?.let { tx("web_top_artist", it) },
        artistsTitle = artistsTitle(w), artists = w.topArtists.map { it.name to artistCount(w, it) },
        songs = w.topTracks.map { s -> Triple(s.title, s.artist, s.plays.takeIf { it > 0 }?.let { plays(it) }) },
        facts = listOfNotNull(
            w.plays.takeIf { it > 0 }?.let { plays(it) },
            w.artistCount.takeIf { it > 0 && HopbackDeck.countsReal(w) }?.let { tx("web_different_artists", it) },
            w.discovery?.let { tx("web_discovery", it) },
        ).joinToString("  ·  "),
        foot = labelLine(w) ?: sourceLine(w), site = SITE,
    ))

    internal fun draw(s: Sheet): ByteArray {
        val tones = PosterPalette.tones(IntArray(0), s.seed, PosterPalette.Layout.CLASSIC)
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.paint = GradientPaint(0f, 0f, color(tones.ground), 0f, H.toFloat(), color(tones.groundEnd))
            g.fillRect(0, 0, W, H)
            val ink = color(tones.ink)
            val soft = color(tones.ink, 170)
            val accent = color(tones.accent)
            val width = W - 2 * M
            var y = M + 40f
            if (s.mark != null) {
                // Hopback's wordmark, 40 px tall (its baseline at 0.8 of it), then " · Year Rewind" on that baseline.
                val markH = 40f
                val top = y - 30f
                val at = java.awt.geom.AffineTransform(markH / HopbackMark.HEIGHT, 0f, 0f, markH / HopbackMark.HEIGHT, M, top)
                g.color = ink
                g.fill(at.createTransformedShape(HopbackMark.path()))
                val font = Font(Font.SANS_SERIF, Font.PLAIN, 28)
                g.font = font; g.color = soft
                val baseline = top + markH * (171.56f / HopbackMark.HEIGHT)
                g.drawString(" · ${s.mark}", M + markH * HopbackMark.WIDTH / HopbackMark.HEIGHT + 4f, baseline)
                y = top + markH + 14f
            }
            y = text(g, s.eyebrow.uppercase(), M, y, width, Font(Font.SANS_SERIF, Font.BOLD, 36), accent) + 30f
            val headFont = Font(Font.SANS_SERIF, Font.BOLD, 92)
            g.font = headFont
            CoverArt.wrap(s.headline, width) { g.fontMetrics.stringWidth(it).toFloat() }.take(2).forEach { line ->
                y = text(g, line, M, y, width, headFont, ink) + 8f
            }
            if (s.sub != null) y = text(g, s.sub, M, y + 6f, width, Font(Font.SANS_SERIF, Font.PLAIN, 38), soft) + 24f
            g.color = color(tones.ink, 60); g.stroke = BasicStroke(2f); g.drawLine(M.toInt(), y.toInt(), (W - M).toInt(), y.toInt())
            y += 56f
            if (s.artists.isNotEmpty()) {
                y = text(g, s.artistsTitle.uppercase(), M, y, width, Font(Font.SANS_SERIF, Font.BOLD, 30), accent) + 16f
                s.artists.take(5).forEachIndexed { i, (name, count) -> y = row(g, "${i + 1}", name, count, M, y, width, 44, ink, soft) + 10f }
                y += 30f
            }
            if (s.songs.isNotEmpty()) {
                y = text(g, tx("discover_wrapped_top_tracks").uppercase(Language.locale), M, y, width, Font(Font.SANS_SERIF, Font.BOLD, 30), accent) + 16f
                s.songs.take(5).forEachIndexed { i, (title, artist, count) ->
                    if (y > H - 220) return@forEachIndexed
                    y = row(g, "${i + 1}", title, count, M, y, width, 40, ink, soft)
                    if (artist.isNotBlank()) y = text(g, artist, M + 64f, y + 2f, width - 64f, Font(Font.SANS_SERIF, Font.PLAIN, 28), soft)
                    y += 14f
                }
            }
            if (s.facts.isNotEmpty()) text(g, s.facts, M, H - M - 70f, width, Font(Font.SANS_SERIF, Font.PLAIN, 30), soft)
            // Where Hopback lives, as on the app's and the site's cards; what it was made from has the rest of the line.
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 30)
            val brandW = g.fontMetrics.stringWidth(s.site)
            text(g, s.foot, M, H - M, width - brandW - 32f, Font(Font.SANS_SERIF, Font.PLAIN, 30), soft)
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 30)
            g.color = accent
            g.drawString(s.site, W - M - brandW, H - M)
        } finally {
            g.dispose()
        }
        val out = ByteArrayOutputStream()
        if (!ImageIO.write(img, "png", out)) throw IllegalStateException("no PNG writer")
        return out.toByteArray()
    }

    internal fun plays(n: Int) = tp("web_n_plays", n, n)

    /**
     * The top artists' title, as the app's card says it: by plays ("Top artists"), or, where no plays
     * were told (a service's playlists and liked songs), by how many of their songs are there.
     */
    internal fun artistsTitle(w: Wrapped.Saved): String = if (w.artistsBySongs) tx("discover_wrapped_top_artists_library") else tx("discover_wrapped_top_artists")

    /**
     * An artist's number, as the app's card says it: its plays where the service counted them; in a
     * Hopback of playlists, how many of its songs there are; none for a ranking without counts.
     */
    internal fun artistCount(w: Wrapped.Saved, a: Wrapped.Artist): String? = when {
        a.plays > 0 -> plays(a.plays)
        !w.listening && a.tracks > 0 -> tp("diy_n_songs", a.tracks, a.tracks)
        else -> null
    }

    /** One line of [s] at [y] (its baseline), cut at [width]; the next line's top. */
    private fun text(g: Graphics2D, s: String, x: Float, y: Float, width: Float, font: Font, c: Color): Float {
        g.font = font; g.color = c
        val fm = g.fontMetrics
        val line = CoverArt.cutAtWord(s, width, force = true) { fm.stringWidth(it).toFloat() }
        g.drawString(line, x, y + fm.ascent)
        return y + fm.height
    }

    /** "1  Name ……… 120 plays". */
    private fun row(g: Graphics2D, n: String, name: String, right: String?, x: Float, y: Float, width: Float, size: Int, ink: Color, soft: Color): Float {
        val small = Font(Font.SANS_SERIF, Font.PLAIN, (size * 0.7).toInt())
        g.font = small
        val rightWidth = right?.let { g.fontMetrics.stringWidth(it) + 24 } ?: 0
        text(g, n, x, y + size * 0.15f, 60f, Font(Font.SANS_SERIF, Font.BOLD, (size * 0.8).toInt()), soft)
        if (right != null) {
            g.font = small; g.color = soft
            g.drawString(right, x + width - g.fontMetrics.stringWidth(right), y + size * 0.15f + g.fontMetrics.ascent)
        }
        return text(g, name, x + 64f, y, width - 64f - rightWidth, Font(Font.SANS_SERIF, Font.BOLD, size), ink)
    }

    /**
     * The same figures as plain HTML: the page without scripts (with them, the story of HopbackStory), with the
     * covers through this server ([coverBase], the Hopback's page address + "cover/<n>") or none.
     */
    fun html(saved: Wrapped.Saved, png: String?, coverBase: String? = null): String {
        // Video titles made plain, as the cards say them.
        val w = HopbackDeck.tidy(saved)
        val t = PosterPalette.tones(IntArray(0), w.topArtist ?: w.id, PosterPalette.Layout.CLASSIC)
        fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
        val ink = hex(t.ink); val accent = hex(t.accent)
        return buildString {
            append("""<div class="card" style="max-width:540px;background:linear-gradient(${hex(t.ground)},${hex(t.groundEnd)});color:$ink;padding:28px;border:0">""")
            append("""<div style="color:$accent;font-weight:700;letter-spacing:.08em;text-transform:uppercase;font-size:.85em">${h(eyebrow(w))}</div>""")
            append("""<h2 style="color:$ink;margin:.3em 0 .2em;font-size:2em">${h(headline(w))}</h2>""")
            w.bornIn?.let { append("""<p style="opacity:.75;margin:0 0 1em">${th("web_you_listen_like_someone_born_in", it)}</p>""") }
            val urls = HopbackStory.coverUrls(w)
            if (coverBase != null && w.covers.isNotEmpty()) {
                append("""<div style="display:grid;grid-template-columns:repeat(3,1fr);gap:6px;margin:12px 0">""")
                w.covers.take(Wrapped.MAX_COVERS).forEach { c ->
                    val n = urls.indexOf(c)
                    if (n >= 0) append("""<img src="${h(coverBase)}cover/$n" alt="" loading="lazy" style="width:100%;aspect-ratio:1;object-fit:cover;border-radius:6px">""")
                }
                append("</div>")
            }
            if (w.topArtists.isNotEmpty()) {
                append("""<div style="color:$accent;font-weight:700;margin-top:1em">${h(artistsTitle(w).uppercase())}</div><ol style="margin:.4em 0 0;padding-left:1.4em">""")
                w.topArtists.forEach { a -> append("<li><b>${h(a.name)}</b>${artistCount(w, a)?.let { """ <span style="opacity:.7">$it</span>""" } ?: ""}</li>") }
                append("</ol>")
            }
            if (w.topTracks.isNotEmpty()) {
                append("""<div style="color:$accent;font-weight:700;margin-top:1em">${th("web_top_songs")}</div><ol style="margin:.4em 0 0;padding-left:1.4em">""")
                w.topTracks.forEach { s -> append("<li><b>${h(s.title)}</b> <span style=\"opacity:.75\">${h(s.artist)}${if (s.plays > 0) " · ${plays(s.plays)}" else ""}</span></li>") }
                append("</ol>")
            }
            if (w.decades.isNotEmpty()) append("""<p style="opacity:.8;margin-top:1em">${w.decades.joinToString(" · ") { "${it.decade}s ${it.percent}%" }}</p>""")
            val facts = listOfNotNull(w.plays.takeIf { it > 0 }?.let { plays(it) }, w.artistCount.takeIf { it > 0 && HopbackDeck.countsReal(w) }?.let { tx("web_different_artists", it) }, w.allDiscoveries.takeIf { it.isNotEmpty() }?.let { (if (it.size == 1) "${tx("web_discovery_2")} " else "${tx("web_discoveries")} ") + h(it.joinToString(", ")) })
            ServerHopbackMonth.lines(w).firstOrNull()?.let { append("""<p style="opacity:.8">${h(it)}</p>""") }
            if (facts.isNotEmpty()) append("""<p style="opacity:.8">${facts.joinToString(" · ")}</p>""")
            append("""<p style="opacity:.7;margin-bottom:0">${h(sourceLine(w))} · Trackhop</p></div>""")
            if (png != null) append("""<p><a class="button" href="${h(png)}" download="hopback-${h(w.id)}.png">${th("web_download_the_card_png")}</a></p>""")
        }
    }
}

// ------------------------------------------------------------------ the page

/** Tools › Wrapped: the source and the period, the Wrapped made as a task, the history, one Wrapped and its card. */
internal fun Web.wrappedPage(r: Web.Req, rest: List<String>) {
    val title = ServerWrapped.NAME
    // The subtitle under the page's title (the app's string, so it changes in one place).
    val sub = """<p class="muted"><b>${h(env.text("hopback_subtitle"))}</b></p>"""
    // What a library offers, for the page's playlist filter (hopback-make.js).
    if (rest.size == 2 && rest[0] == "playlists" && r.method == "GET") {
        val (code, body) = ServerWrapped.shelfJson(env, rest[1])
        return send(r.ex, code, body.toString(), "application/json; charset=utf-8")
    }
    if (rest == listOf("left-out") && r.method == "POST") return leftOutAction(r)
    if (rest == listOf("notice") && r.method == "POST") {
        com.xlollx.songport.sync.HopbackNotice.turn(env, r.form["notice"] == "on")
        return redirect(r.ex, "/tools/hopback?ok=${q(tx("web_lidarr_saved"))}#hb-notice")
    }
    rest.firstOrNull()?.let { id ->
        val w = ServerWrapped.find(env, id) ?: return send(r.ex, 404, page(title, """<div class="card">${th("web_no_such_hopback_hopback", """<a href="/tools/hopback">""")}</div>"""))
        val at = "/tools/hopback/${q(w.id)}/"
        when {
            rest.getOrNull(1) == "card.png" -> {
                val png = ServerWrapped.page(env, w) ?: return send(r.ex, 503, page(title, """<div class="card err">${th("web_the_card_cannot_be_drawn_on")}</div>"""))
                return sendBytes(r.ex, 200, png, "image/png")
            }
            // A cover of this Hopback, by its number (HopbackStory.coverUrls): fetched here, so the page can read it.
            rest.size == 3 && rest[1] == "cover" -> {
                val p = rest[2].toIntOrNull()?.let { HopbackStory.cover(w, it) } ?: return send(r.ex, 404, "No such picture", "text/plain")
                return HopbackStory.sendPicture(r.ex, p)
            }
            rest.size == 2 && rest[1] == "delete" && r.method == "POST" -> {
                env.store.update { d -> d.copy(wrapped = d.wrapped.filterNot { it.id == w.id }) }
                HopbackMonth.prune(env)
                env.log("hopback", "deleted ${w.id}")
                return redirect(r.ex, "/tools/hopback?ok=${q(tx("web_hopback_deleted"))}")
            }
            // Its songs as a playlist, on the service picked under the story.
            rest.size == 2 && rest[1] == "playlist" && r.method == "POST" -> {
                val (file, job) = try { hopbackPlaylist(w, r.form["to"].orEmpty()) }
                    catch (e: IllegalArgumentException) { return redirect(r.ex, "/tools/hopback/${q(w.id)}?err=${q(e.message ?: tx("web_error"))}") }
                return if (job != null) redirect(r.ex, "/tools/transfers?ok=${q(tx("web_sending_it_it_shows_below_when"))}")
                    else redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_as_the_file_playlist", file))}")
            }
            rest.size > 1 -> return send(r.ex, 404, errorPage(404))
        }
        val subtitle = env.text("hopback_subtitle")
        val delete = Html.postButton("${at}delete", tx("discover_wrapped_delete"), "secondary", confirm = tx("web_delete_this_hopback_this_cannot_be"))
        val list = ServerWrapped.html(w, "${at}card.png", at)
        return send(r.ex, 200, page(title, sub + notice(r) + ServerWrapped.unreadNote(w.unread, "/tools/hopback") + HopbackStory.page(w, subtitle, env.text("discover_wrapped_period_all"), list, hopbackMore(w) + """<p class="muted" style="text-align:center">$delete</p>"""), wide = true, heading = HopbackMark.svg()))
    }
    if (r.method == "POST") {
        val period = runCatching { ServerWrapped.period(r.form["period"]) }.getOrNull()
        // The libraries ticked (several), each with its playlists: those win over a listening source.
        val picks = ServerWrapped.formPicks(r.rawForm)
        val source = r.form["source"]?.takeIf { it.isNotBlank() && picks.isEmpty() }
        if (source == null && picks.isEmpty()) return redirect(r.ex, "/tools/hopback?err=${q(tx("web_pick_a_listening_service_or_at"))}")
        // The choice comes back next time, as in the app.
        env.store.updateSettings { st ->
            if (source != null) st.copy(wrappedSource = source, wrappedPeriod = period?.key ?: st.wrappedPeriod)
            else st.copy(wrappedSource = ServerWrapped.FROM_LIBRARIES, hopbackLibraries = picks)
        }
        if (Tasks.all(env.owner).any { it.title == ServerWrapped.TITLE && !it.done }) return redirect(r.ex, "/tools/hopback?err=${q(tx("web_a_hopback_is_already_being_made"))}")
        val task = Tasks.start(ServerWrapped.TITLE, "/tools/hopback", { env.log("hopback", it) }, env.owner, env.marks) { t ->
            val w = try { ServerWrapped.make(env, source, period, { t.progress = it }, picks) } catch (e: ServerWrapped.Refused) { throw IllegalStateException(e.message) }
            // Done: straight to its story (the link for a browser without scripts).
            """<div class="card ok"><p>${th("web_your_hopback_is_ready")}</p><p><a class="button" id="hb-open" href="/tools/hopback/${q(w.id)}">${th("web_open_your_hopback")}</a></p></div>""" +
                """<script>location.replace(document.getElementById('hb-open').href)</script>"""
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(sub).append(notice(r))
    val sources = ServerWrapped.sources(env)
    val libraries = ServerWrapped.libraries(env)
    body.append("""<p class="muted">${th("web_your_top_artists_and_songs_your_2")}</p>""")
    if (sources.isEmpty() && libraries.isEmpty()) body.append("""<div class="card">${h(ServerWrapped.NO_SOURCE)} <a href="/connectors">${th("discover_wrapped_services")}</a></div>""")
    else body.append(ServerWrapped.form(env, sources, libraries)).append(hopbackNoticeCard())
    val history = ServerWrapped.history(env)
    if (history.isNotEmpty()) {
        body.append("""<h2>${th("web_made_before")}</h2><div class="card"><ul>""")
        history.forEach { w ->
            body.append("""<li><a href="/tools/hopback/${q(w.id)}">${h(ServerWrapped.eyebrow(w))}</a> <span class="muted">${h(Html.date(w.madeAt))} · ${h(w.services.joinToString(" + ") { it.name }.ifEmpty { "playlists" })}${w.topArtist?.let { " · " + h(it) } ?: ""}</span> """ +
                Html.postButton("/tools/hopback/${q(w.id)}/delete", tx("delete"), "secondary", confirm = tx("web_delete_this_hopback_this_cannot_be")) + "</li>")
        }
        body.append("</ul></div>")
    }
    send(r.ex, 200, page(title, body.toString(), heading = HopbackMark.svg()))
}

// ------------------------------------------------------------------ the API

/**
 * GET /api/v1/hopback, POST /api/v1/hopback, GET and DELETE /api/v1/hopback/{hopback}, GET /api/v1/hopback/{hopback}/card,
 * GET /api/v1/hopback/{hopback}/songs, POST /api/v1/hopback/{hopback}/playlist.
 * /api/v1/wrapped, their name until 2.4, says where they went.
 */
internal fun Web.apiWrapped(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit, bytes: (ByteArray, String) -> Unit): Boolean {
    if (rest.firstOrNull() == "wrapped") return true.also { error(410, "This call has a new name: /api/v1/hopback.") }
    if (rest.firstOrNull() != "hopback") return false
    when {
        rest.size == 1 && method == "GET" -> json(200, buildJsonObject {
            put("sources", ServerWrapped.sourcesJson(env, ServerWrapped.sources(env), ServerWrapped.libraries(env)))
            put("hopback", JsonArray(ServerWrapped.history(env).map { ServerWrapped.json(it) }))
        })
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: JsonObject(emptyMap())
            val w = try {
                val period = ServerWrapped.period(b.text("period"))
                runBlocking { ServerWrapped.make(env, b.text("source"), period, libraries = ServerWrapped.picks(b["libraries"])) }
            } catch (e: ServerWrapped.Refused) {
                return true.also { error(e.code, e.message ?: "Refused.") }
            }
            json(200, ServerWrapped.json(w))
        }
        // What a library offers: its liked songs and the playlists the user made there, for picking some.
        rest.size == 3 && rest[1] == "libraries" && method == "GET" -> {
            val (code, body) = ServerWrapped.shelfJson(env, rest[2])
            if (code != 200) error(code, body.text("error") ?: "Refused.") else json(200, body)
        }
        rest.getOrNull(1) == "left-out" -> return apiLeftOut(method, rest.drop(2), body, json, error)
        rest.size == 2 && method == "DELETE" -> {
            val w = ServerWrapped.find(env, rest[1]) ?: return true.also { error(404, "No Hopback with that id: see GET /api/v1/hopback.") }
            env.store.update { d -> d.copy(wrapped = d.wrapped.filterNot { it.id == w.id }) }
            HopbackMonth.prune(env)
            json(200, buildJsonObject { put("deleted", w.id) })
        }
        rest.size == 2 && method == "GET" -> {
            val w = ServerWrapped.find(env, rest[1]) ?: return true.also { error(404, "No Hopback with that id: see GET /api/v1/hopback.") }
            json(200, ServerWrapped.json(w))
        }
        rest.size == 3 && rest[2] == "card" && method == "GET" -> {
            val w = ServerWrapped.find(env, rest[1]) ?: return true.also { error(404, "No Hopback with that id: see GET /api/v1/hopback.") }
            val png = ServerWrapped.png(w, ServerWrapped.subtitle(env)) ?: return true.also { error(503, "The card cannot be drawn on this system (no fonts): GET /api/v1/hopback/${w.id} has its figures.") }
            bytes(png, "image/png")
        }
        rest.size == 3 && (rest[2] == "songs" || rest[2] == "playlist") -> {
            val w = ServerWrapped.find(env, rest[1]) ?: return true.also { error(404, "No Hopback with that id: see GET /api/v1/hopback.") }
            return apiHopbackSongs(method, w, rest[2], body, json, error)
        }
        else -> return false
    }
    return true
}
