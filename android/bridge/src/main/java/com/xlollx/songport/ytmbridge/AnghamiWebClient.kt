package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Anghami through play.anghami.com's own web player: it has no public API (issue #27).
 *
 * The session is the player's `sid` (shaped `xx:xxxxxxxx:…`, about 140 characters), which every call
 * to its gateway (`coussa.anghami.com/gateway.php`) carries as a parameter, with a device fingerprint.
 * The sign-in itself is encrypted by the player, so Trackhop never signs in: the user does, on
 * Anghami's page (the app reads the session from it) or pastes the sid (Desktop and Docker).
 *
 * What the player does, seen in a signed-in session of 03/11/2026, none of it documented:
 * - GETplaylists: the account's playlists; the liked songs are the one named `$…LIKED#`, other
 *   `$…#` names are the player's own lists (downloads, podcasts) and are left out;
 * - GETplaylistdata: a playlist's songs, as JSON or as base64 protobuf "songbuffers";
 * - PUTplaylist: create (name, public, songID), append or delete a song (playlistid or the liked
 *   list's name, songid, action);
 * - UPDATEplaylist: rename (action=update, newname), delete (action=delete), visibility (action=share);
 * - GETSearchResults.view: search, without an account.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class AnghamiWebClient(private val host: WebHost, private val log: (String) -> Unit = { BridgeNet.log("anghami", it) }, private val transport: Transport? = null) {

    /**
     * How a call reaches Anghami. Its gateway refuses plain HTTP clients with a 406 (#53), so on the
     * phone the calls go through a browser engine ([WebEngine]); without one (the server, or an
     * engine that could not start) they go by plain HTTP.
     */
    fun interface Transport {
        /** [form] is the urlencoded body of a POST, null for a GET; the answer's status and body. */
        fun send(method: String, url: String, form: String?): Pair<Int, String>
    }

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()

    private fun sid(): String = host.get(SID) ?: throw BridgeException("not connected")

    private fun fingerprint(): String = host.get(FP) ?: UUID.randomUUID().toString().also { host.put(FP, it) }

    /** A GET carries its type in the address; a POST in its form, the address then naming it only as angh_type. */
    private fun gatewayUrl(type: String, params: Map<String, String> = emptyMap(), signed: Boolean = true, typeInQuery: Boolean = true): String {
        val all = (if (typeInQuery) mapOf("type" to type) else emptyMap()) + params + mapOf(
            "lang" to "en", "language" to "en", "userlanguageprod" to "en", "output" to "jsonhp", "web2" to "true",
            "fingerprint" to fingerprint(), "angh_type" to type,
        ) + (if (signed) mapOf("sid" to sid()) else emptyMap())
        return GATEWAY + "?" + all.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
    }

    private fun request(url: String): Request.Builder = Request.Builder().url(url)
        .header("User-Agent", host.userAgent).header("Origin", SITE).header("Referer", "$SITE/").header("Accept", "application/json")

    /** How long the last answer was, for the log. */
    private var answered = 0

    private fun read(req: Request): JsonElement = answer(req).also { j -> problemIn(j)?.let { throw BridgeException(it) } }

    /** What the gateway answered, a refusal of its own included ([problemIn]). */
    private fun answer(req: Request): JsonElement {
        val (code, body) = exchange(req)
        answered = body.length
        if (code == 401 || code == 403) throw BridgeException(EXPIRED)
        if (code == 406 && transport == null) throw BridgeException("Anghami HTTP 406: it refuses plain HTTP clients (no browser engine here)")
        if (code !in 200..299) throw BridgeException("Anghami HTTP $code")
        return runCatching { parseJson(body) }.getOrElse { throw BridgeException("Anghami answered something that is not JSON") }
    }

    /** The request through [transport] when there is one (method, address and form only: the browser adds its own headers), else OkHttp. */
    private fun exchange(req: Request): Pair<Int, String> {
        transport?.let { t ->
            val form = req.body?.let { b -> okio.Buffer().also { b.writeTo(it) }.readUtf8() }
            return t.send(req.method, req.url.toString(), form)
        }
        return http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
    }

    /**
     * A signed call: a session Anghami refused is renewed once from the player's own ([WebHost.renewSession],
     * a hidden page of play.anghami.com) and the call made again with it; the address is built anew,
     * with the new sid.
     */
    private fun <T> signed(call: () -> T): T =
        host.renewing("anghami", host.get(SID), EXPIRED, { it is BridgeException && it.message == EXPIRED }, call)

    private fun get(type: String, params: Map<String, String> = emptyMap(), signed: Boolean = true): JsonElement =
        if (!signed) read(request(gatewayUrl(type, params, false)).get().build())
        else signed { read(request(gatewayUrl(type, params, true)).get().build()) }

    private fun post(type: String, form: Map<String, String>): JsonElement = signed {
        val body = FormBody.Builder().apply { add("type", type); form.forEach { (k, v) -> add(k, v) } }.build()
        read(request(gatewayUrl(type, typeInQuery = false)).post(body).build())
    }

    // ---- reading

    /** The account's own playlists, the liked songs and the player's own lists left out. */
    fun playlists(): List<PlaylistDto> {
        val j = get("GETplaylists")
        val all = parsePlaylists(j)
        return all.filter { !it.id.startsWith("$") }.also { own ->
            // Whether an account has no playlist or this could not read it: by numbers, without a name.
            val sections = j["sections"].arr.groupBy { it["type"].str ?: "no type" }.map { (type, s) -> "$type ${s.sumOf { it["data"].arr.size }}" }
            val rows = j["sections"].arr.filter { it["type"].str == "playlist" }.sumOf { it["data"].arr.size }
            log("playlists: the answer holds ${sections.joinToString().ifEmpty { "no section" }} ($answered characters): " +
                "${all.size - own.size} of the player's own, ${own.size} the account's, ${rows - all.size} without an id or a name")
        }
    }

    /** The liked songs' list id ("$…LIKED#" playlist), or null when the account has none yet. */
    private fun likedListId(): String? = parseLikedId(get("GETplaylists"))

    fun tracks(playlistId: String): List<TrackDto> = counted(playlistId).tracks

    /** One reading of a list: what its answers brought, and what each was, for the log. */
    private inner class Reading(val playlistId: String) {
        val songs = LinkedHashMap<String, TrackDto>()
        val named = LinkedHashSet<String>()
        /** The songs that say another id than the one the list names them by: from that one to theirs ([otherIds]). */
        private val under = HashMap<String, String>()
        /** Anghami's own count of the list; null when it gave none. */
        var total: Int? = null
        /** Songs the list holds more than once: counted each time, listed once. */
        private var copies = 0
        private val answers = ArrayList<String>()
        /** The names of the fields that may hold a day, in any answer ([dateFields]). */
        val dates = java.util.TreeSet<String>()

        /** Asks for [page]; whether it brought a song, or the name of one, not seen before. */
        fun ask(page: Int): Boolean {
            val first = answers.isEmpty()
            val j = get("GETplaylistdata", mapOf("playlistid" to playlistId, "buffered" to "1") + if (page > 0) mapOf("page" to "$page") else emptyMap())
            val before = songs.size + named.size
            val order = orderOf(j)
            val given = parseSongs(j)
            if (first) { total = j["PlaylistCount"].str?.toIntOrNull(); copies = order.size - order.toSet().size }
            named += order
            dates += dateFields(j)
            given.forEach { songs[it.id] = it }
            under += otherIds(j)
            val buffers = j["songbuffers"].arr.size
            answers += "page $page: ${order.size} ids, ${given.size} songs" + (if (buffers > 0) " in $buffers buffers" else "") + ", $answered characters"
            return songs.size + named.size > before
        }

        /** The song the list names by [id]. */
        fun song(id: String): TrackDto? = songs[id] ?: under[id]?.let { songs[it] }

        fun unread(): List<String> = named.filter { song(it) == null }

        /** Songs sent under an id the list does not name, whose place in it is not known. */
        fun unplaced(): List<TrackDto> { val placed = named.mapNotNullTo(HashSet()) { song(it)?.id }; return songs.values.filter { it.id !in placed } }

        /** Songs Anghami counts beyond those it named or sent. */
        fun uncounted(): Int = total?.let { it - copies - named.size - unplaced().size }?.coerceAtLeast(0) ?: 0

        fun short(): Boolean = uncounted() > 0 || named.any { song(it) == null }

        /** The songs in the list's order, or with the last one [newestFirst]; those whose place is not known at the end. */
        fun inOrder(newestFirst: Boolean): List<TrackDto> =
            named.mapNotNull(::song).distinctBy { it.id }.let { if (newestFirst) it.asReversed() else it } + unplaced()

        /** For the log: how many songs were found by the other id, and how many have no known place. */
        fun places(): String = "${named.count { it !in songs && song(it) != null }} named by another id, ${unplaced().size} without a place"

        fun said(): String = answers.take(SAID).joinToString("; ") + if (answers.size > SAID) "; and ${answers.size - SAID} more" else ""
    }

    /**
     * A playlist's songs, with Anghami's own count of them (`PlaylistCount`; null when it gave none).
     *
     * An answer names every song of the list (`songorder`) and may hold the details of a part of them,
     * another part each time. So after the pages the list is asked for again while that brings songs,
     * then the ones still without details one by one. What is known of a song is kept for the next reading ([kept]).
     *
     * [LikedRead.skipped]: songs asked for by id that Anghami, which answered for others, has no more.
     * [LikedRead.missing]: songs it holds and did not give. Never one for the other: Trackhop takes a
     * list without its skipped songs for whole, and a mirror removes on a whole list.
     */
    private fun counted(playlistId: String, what: String = "a playlist", newestFirst: Boolean = false): LikedRead {
        val r = Reading(playlistId)
        r.ask(0)
        val sent = r.songs.size
        fun recall() = r.unread().forEach { id -> kept[id]?.let { r.songs[id] = it } }
        recall()
        val recalled = r.songs.size - sent
        // Without a count the pages are read until one brings nothing new, not the first alone.
        var page = 1
        while ((r.total == null || r.short()) && page < MAX_PAGES && r.ask(page)) { recall(); page++ }
        var again = 0
        // Asked for more than was needed before: a refusal here costs what it would have brought, never the list in hand.
        val stopped = try {
            while (r.short() && again < MAX_AGAIN && r.ask(0)) again++
            null
        } catch (e: Exception) {
            if (e !is BridgeException && e !is java.io.IOException) throw e
            NetWords.of(e)
        }
        val gone = byId(r)
        r.songs.values.forEach { kept[it.id] = it }

        val uncounted = r.uncounted().let { if (it > maxOf(2, (r.total ?: 0) / 50)) it else 0 }
        val missing = r.unread().count { it !in gone.ids } + uncounted
        log("$what: ${r.songs.size} of ${maxOf(r.total ?: 0, r.named.size, r.songs.size)} songs read, $missing left out (count ${r.total ?: "none"}, ${r.named.size} named; ${r.said()}" +
            "${stopped?.let { "; asked again: $it" } ?: ""}; $recalled known before; by id: ${gone.asked} asked, ${gone.read} read, ${gone.ids.size} no longer there${gone.why?.let { ", stopped: $it" } ?: ""}; ${r.places()}" +
            "; fields of a song that may be a date: ${r.dates.take(SAID).joinToString().ifEmpty { "none" }})")
        return LikedRead(r.inOrder(newestFirst), r.total, gone.ids.map { TrackDto(id = it, title = "") }, missing = missing)
    }

    /** What came of asking for songs by their id: the [ids] Anghami has no more, and [why] it was not asked for the others. */
    private class ById(val asked: Int, val read: Int, val ids: Set<String>, val why: String?)

    /**
     * The details of the songs [r] names and did not get, from the call the player makes for one song
     * (`GETsongdata`). Its answer was never recorded, so nothing is taken for granted: only a song with
     * the id asked for counts, a few answers without one end the asking, and a song is said to be gone
     * only where others were answered.
     */
    private fun byId(r: Reading): ById {
        val without = LinkedHashSet<String>()
        var asked = 0; var read = 0; var failed = 0
        var why: String? = null
        val until = System.nanoTime() + BY_ID_MS * 1_000_000
        for (id in r.unread()) {
            why = when {
                read == 0 && asked >= BY_ID_TRIES -> "no answer held the song"
                asked >= BY_ID_MOST || System.nanoTime() > until -> "enough for one reading"
                else -> null
            }
            if (why != null) break
            asked++
            try {
                val j = answer(request(gatewayUrl("GETsongdata", mapOf("songid" to id))).get().build())
                // Not [signed]: the list was just read with this session, so what one song says of it renews nothing.
                if (problemIn(j) == EXPIRED) { why = "refused"; break }
                val song = songIn(j, id)
                if (song == null) without += id else { r.songs[id] = song; read++ }
                failed = 0
            } catch (e: Exception) {
                if (e !is BridgeException && e !is java.io.IOException) throw e
                if (e.message == EXPIRED || ++failed == BY_ID_FAILS) { why = NetWords.of(e); break }
            }
        }
        return ById(asked, read, if (read > 0) without else emptySet(), why)
    }

    fun liked(): List<TrackDto> = likedCounted().tracks

    /**
     * The liked songs as [counted] reads their list; an account without one yet has none. Anghami names them from the
     * first liked to the last: turned round, newest first, as Trackhop takes every service's liked songs.
     */
    fun likedCounted(): LikedRead = likedListId()?.let { counted(it, "liked songs", newestFirst = true) } ?: LikedRead(emptyList(), 0, missing = 0)

    /** A playlist as [counted] reads it, without the count: Trackhop has the playlists' own. */
    fun read(playlistId: String): LikedRead = counted(playlistId).let { LikedRead(it.tracks, null, missing = it.missing) }

    fun search(query: String, max: Int = 10): List<TrackDto> {
        val params = mapOf(
            "query" to query, "page" to "0", "filter_type" to "top", "simple_results" to "false",
            "language" to "en", "lang" to "en", "web2" to "true", "output" to "jsonhp", "fingerprint" to fingerprint(),
        )
        val url = SEARCH + "?" + params.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        return parseSearch(read(request(url).get().build())).take(max)
    }

    /** Checks the session: reads the playlists; the account name, when the answer gives one. */
    fun probe(): String { get("GETplaylists"); return host.account() ?: "Anghami" }

    // ---- writing

    fun create(name: String, public: Boolean = false): PlaylistDto {
        val j = post("PUTplaylist", mapOf("name" to name, "public" to public.toString()))
        val id = j["playlist"]["id"].str ?: throw BridgeException("Anghami did not create the playlist")
        return PlaylistDto(id = id, name = name, count = 0)
    }

    fun add(playlistId: String, songIds: List<String>) =
        songIds.forEach { post("PUTplaylist", mapOf("playlistid" to playlistId, "action" to "append", "songID" to it)) }

    fun remove(playlistId: String, songIds: List<String>) =
        songIds.forEach { post("PUTplaylist", mapOf("playlistid" to playlistId, "action" to "delete", "songid" to it)) }

    /** Likes or unlikes: the liked list is addressed by its name, as the player does. */
    fun like(songIds: List<String>, on: Boolean) =
        songIds.forEach { post("PUTplaylist", mapOf("name" to LIKED_NAME, "action" to if (on) "append" else "delete", "songid" to it)) }

    fun rename(playlistId: String, name: String) { post("UPDATEplaylist", mapOf("playlistid" to playlistId, "action" to "update", "newname" to name)) }

    fun delete(playlistId: String) { post("UPDATEplaylist", mapOf("playlistid" to playlistId, "action" to "delete")) }

    fun setPublic(playlistId: String, public: Boolean) { post("UPDATEplaylist", mapOf("playlistid" to playlistId, "action" to "share", "public" to public.toString())) }

    companion object {
        const val SITE = "https://play.anghami.com"
        const val LOGIN_URL = "https://play.anghami.com/login"
        private const val GATEWAY = "https://coussa.anghami.com/gateway.php"
        private const val SEARCH = "https://coussa.anghami.com/rest/v2/GETSearchResults.view"
        private const val MAX_PAGES = 100
        /** How often a list is asked for again for the songs its answers leave out, while each time brings some. */
        private const val MAX_AGAIN = 10
        /** Songs asked for by id in one reading: how many, for how long, and how many answers without the song, or failures in a row, end it. */
        private const val BY_ID_MOST = 300
        private const val BY_ID_MS = 60_000L
        private const val BY_ID_TRIES = 5
        private const val BY_ID_FAILS = 3
        /** Answers of one reading told in the log. */
        private const val SAID = 12
        private const val MAX_KEPT = 5_000

        /** Songs by their id, as the catalogue gives them (nothing of an account), the least recently used going first. */
        private val kept: MutableMap<String, TrackDto> = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, TrackDto>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackDto>) = size > MAX_KEPT
        })

        /** Drops the songs kept: a sign-out, a test. */
        fun forgetSongs() = kept.clear()

        const val SID = "sid"; const val FP = "fingerprint"
        /** The liked songs' list as the player names it when it writes to it. */
        const val LIKED_NAME = "\$1234567890LIKED#"
        private val LIKED_SHAPE = Regex("""\$\d*LIKED#""")
        const val EXPIRED = "the Anghami session has ended: sign in again"

        /** A session id as the player keeps it: two characters, a colon, a few, a colon, a long token. */
        private val SID_SHAPE = Regex("""[A-Za-z0-9]{2}:[A-Za-z0-9]{4,16}:[A-Za-z0-9+/=_-]{40,}""")

        /** The sid in [text] (a pasted value, a request's address, a JSON entry), or null. */
        fun sidIn(text: String?): String? = text?.let { SID_SHAPE.find(it)?.value }

        /**
         * The sid a request of the player carries in its `sid` parameter: Anghami's known shape, or
         * (#53, after a sign-in with Google the shape was another) any long value but the anonymous
         * `emptysid-…` one sent before signing in. Whatever it is, it is tried before it is kept.
         */
        fun sidValue(value: String?): String? {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            sidIn(v)?.let { return it }
            return v.takeIf { !it.startsWith("emptysid", ignoreCase = true) && it.length >= 20 && it.none { c -> c.isWhitespace() || c == '&' || c == '"' } }
        }

        /** The sid's shape for the log, never its value: the lengths of its ':'-separated parts. */
        fun sidShape(value: String?): String = value?.let { v ->
            if (v.startsWith("emptysid", ignoreCase = true)) "anonymous" else v.split(':').joinToString(":") { it.length.toString() } + " chars"
        } ?: "none"

        /**
         * The session in [text]: the sid, with the fingerprint it was used with when [text] is a whole
         * request address of the player (`…gateway.php?…&fingerprint=…&sid=…`); null without a sid.
         */
        fun sessionIn(text: String?): Pair<String, String?>? {
            val t = text?.trim() ?: return null
            val query = t.substringAfter('?', "")
            val params = query.split('&').filter { '=' in it }.associate { kv ->
                val k = runCatching { URLDecoder.decode(kv.substringBefore('='), "UTF-8") }.getOrDefault("")
                k to runCatching { URLDecoder.decode(kv.substringAfter('='), "UTF-8") }.getOrDefault("")
            }
            val sid = sidValue(params["sid"]) ?: sidIn(t) ?: return null
            return sid to params["fingerprint"]?.takeIf { it.isNotBlank() && params["sid"] != null }
        }

        /**
         * The gateway's own refusals: `{"error":{"_attributes":{"code":"111","message":"Please login again…","logoff":"true"}}}`
         * (also without `_attributes`), or a "failed" status.
         */
        fun problemIn(j: JsonElement?): String? {
            val e = j["error"]
            if (e == null) return if ((j["status"].str ?: j["_attributes"]["status"].str) == "failed") "Anghami refused the request" else null
            val a = e["_attributes"] ?: e
            val msg = a["message"].str ?: e.str ?: "refused"
            return if (a["logoff"].str == "true" || a["code"].str == "111" || msg.contains("login", true)) EXPIRED else "Anghami: $msg"
        }

        fun parsePlaylists(j: JsonElement?): List<PlaylistDto> =
            j["sections"].arr.filter { it["type"].str == "playlist" }.flatMap { s -> s["data"].arr }.mapNotNull { p ->
                val id = p["id"].str ?: return@mapNotNull null
                val name = p["name"].str ?: p["PlaylistName"].str ?: return@mapNotNull null
                // The player's own lists ("$…LIKED#", "$…DOWNLOADED#", "$…PODCASTS#") get a "$" id so callers can tell them apart.
                if (name.startsWith("$") && name.endsWith("#")) PlaylistDto(id = "$" + name, name = name, count = p["count"].str?.toIntOrNull() ?: -1)
                // Its picture as the player's answer gives it, a full address (coverArtImage); nothing built from an id.
                else PlaylistDto(id = id, name = name, count = p["count"].str?.toIntOrNull() ?: -1,
                    image = (p["coverArtImage"].str ?: p["coverArtImageUrl"].str)?.takeIf { it.startsWith("https://") })
            }

        fun parseLikedId(j: JsonElement?): String? =
            j["sections"].arr.filter { it["type"].str == "playlist" }.flatMap { s -> s["data"].arr }
                .filter { (it["name"].str ?: "").let { n -> n.startsWith("$") && n.endsWith("LIKED#") } }
                // "$1234567890LIKED#" before a name that only ends like it.
                .let { l -> l.firstOrNull { LIKED_SHAPE.matches(it["name"].str.orEmpty()) } ?: l.firstOrNull() }?.get("id")?.str

        fun parseSong(j: JsonElement?): TrackDto? {
            val id = j["id"].str?.takeIf { it.isNotBlank() } ?: return null
            val title = j["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return TrackDto(
                id = id, title = title,
                artists = listOfNotNull(j["artist"].str?.trim()?.takeIf { it.isNotEmpty() }),
                album = j["album"].str?.trim().orEmpty(),
                durationMs = ((j["duration"].str?.toDoubleOrNull() ?: 0.0) * 1000).toLong(),
                year = j["year"].str?.toIntOrNull(),
            )
        }

        /**
         * The songs of one of the "songbuffers": {2: {1: id, 2: {1 id, 2 title, 3 album, 5 artist, 8 year, 9 duration (float s)}}},
         * which is how protobuf writes a map from id to song: field 2 comes once for each song in it.
         */
        fun parseBuffer(b64: String): List<TrackDto> {
            val bytes = runCatching { Base64.getDecoder().decode(b64) }.getOrNull() ?: return emptyList()
            return Proto.read(bytes).filter { it.field == 2 }.mapNotNull { e -> e.bytes?.let(::songOfBuffer) }
        }

        /**
         * A buffer's map has each song under an id, and the song says one too. Where the two differ, as with a song
         * Anghami holds under a newer id, the list (`songorder`) may name it by the first: from that one to the song's own.
         */
        fun otherIds(page: JsonElement?): Map<String, String> = page["songbuffers"].arr.flatMap { e ->
            val bytes = e.str?.let { b -> runCatching { Base64.getDecoder().decode(b) }.getOrNull() } ?: return@flatMap emptyList()
            Proto.read(bytes).filter { it.field == 2 }.mapNotNull { entry ->
                val of = entry.bytes ?: return@mapNotNull null
                val under = Proto.read(of).firstOrNull { it.field == 1 }?.let { it.varint?.toString() ?: it.text?.trim() }?.takeIf { it.isNotEmpty() }
                val own = songOfBuffer(of)?.id
                if (under == null || own == null || under == own) null else under to own
            }
        }.toMap()

        private fun songOfBuffer(entry: ByteArray): TrackDto? {
            val song = Proto.read(entry).firstOrNull { it.field == 2 && it.bytes != null }?.bytes ?: return null
            val f = Proto.read(song)
            fun text(n: Int) = f.firstOrNull { it.field == n && it.bytes != null }?.text?.trim()?.takeIf { it.isNotEmpty() }
            val id = text(1) ?: return null
            val title = text(2) ?: return null
            val seconds = f.firstOrNull { it.field == 9 }?.float ?: 0f
            return TrackDto(id = id, title = title, artists = listOfNotNull(text(5)), album = text(3).orEmpty(),
                durationMs = (seconds * 1000).toLong(), year = text(8)?.toIntOrNull())
        }

        /** The ids a page of a playlist names, in the playlist's order (its `songorder`). */
        fun orderOf(page: JsonElement?): List<String> = page["songorder"].str?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

        private val DATE_NAME = Regex("date|time|added|liked|created|modified|updated", RegexOption.IGNORE_CASE)
        private val DATE_VALUE = Regex("""20\d\d-\d\d-\d\d([T ].*)?""")
        private val NOT_DATES = setOf("duration", "title", "artist", "album")
        private val FIELD_NAME = Regex("[A-Za-z_]{1,40}")
        /** Seconds, or thousandths of them, of a day between 2010 and 2040. */
        private fun mayBeMoment(n: Long) = n in 1_262_304_000L..2_208_988_800L || n in 1_262_304_000_000L..2_208_988_800_000L

        /**
         * The fields of a list's songs that may say when each was put there, by name (in the player's packed songs, by
         * number): whether Anghami tells the day of a like is not known, and a log with these names answers it. Never a value.
         */
        fun dateFields(page: JsonElement?): Set<String> {
            val out = java.util.TreeSet<String>()
            for (song in page["sections"].arr.filter { it["type"].str == "song" }.flatMap { it["data"].arr }) {
                for ((name, v) in song as? kotlinx.serialization.json.JsonObject ?: continue) {
                    val value = v.str?.takeIf { it.isNotBlank() && it != "0" } ?: continue
                    if (!FIELD_NAME.matches(name) || name.endsWith("id", ignoreCase = true) || name.lowercase() in NOT_DATES) continue
                    if (DATE_NAME.containsMatchIn(name) || DATE_VALUE.matches(value) || value.toLongOrNull()?.let(::mayBeMoment) == true) out += name
                }
            }
            for (e in page["songbuffers"].arr) {
                val bytes = e.str?.let { b -> runCatching { Base64.getDecoder().decode(b) }.getOrNull() } ?: continue
                for (entry in Proto.read(bytes)) {
                    val song = entry.bytes?.let(Proto::read)?.firstOrNull { it.field == 2 }?.bytes ?: continue
                    // 1 to 9 are known: the id, the title, the album, the artist, the year, the length.
                    for (f in Proto.read(song)) if (f.field > 9 && (f.varint?.let(::mayBeMoment) == true ||
                            f.bytes?.takeIf { it.size in 10..40 }?.let { String(it, Charsets.UTF_8) }?.let { t -> DATE_VALUE.matches(t) || t.toLongOrNull()?.let(::mayBeMoment) == true } == true)) out += "number ${f.field}"
                }
            }
            return out
        }

        fun parseSongs(page: JsonElement?): List<TrackDto> {
            val listed = page["sections"].arr.filter { it["type"].str == "song" }.flatMap { s -> s["data"].arr.mapNotNull { parseSong(it) } }
            val buffered = page["songbuffers"].arr.flatMap { e -> e.str?.let { parseBuffer(it) }.orEmpty() }
            val all = (listed + buffered).distinctBy { it.id }
            val order = orderOf(page)
            if (order.isEmpty()) return all
            val byId = all.associateBy { it.id }
            return order.mapNotNull { byId[it] } + all.filter { it.id !in order }
        }

        /** The song [id] in an answer about it, as the song itself or in any of the ways a list gives one; null where it holds another, or none. */
        private fun songIn(j: JsonElement?, id: String): TrackDto? = (listOf(parseSong(j), parseSong(j["song"])) + parseSongs(j)).firstOrNull { it?.id == id }

        /** The songs of a search: the results that have an album and a duration (artists and albums have neither). */
        fun parseSearch(j: JsonElement?): List<TrackDto> =
            j["sections"].arr.flatMap { it["data"].arr }.filter { it["albumID"] != null && it["duration"] != null }.mapNotNull { parseSong(it) }
    }

    /** A minimal protobuf reader: the fields of one message, with their bytes, varint or 32-bit float. */
    internal object Proto {
        class Field(val field: Int, val bytes: ByteArray? = null, val varint: Long? = null, val float: Float? = null) {
            val text: String? get() = bytes?.let { String(it, Charsets.UTF_8) }
        }

        fun read(b: ByteArray): List<Field> {
            val out = ArrayList<Field>()
            var i = 0
            fun varint(): Long { var r = 0L; var s = 0; while (true) { val c = b[i++].toInt() and 0xff; r = r or ((c and 0x7f).toLong() shl s); s += 7; if (c < 0x80) return r } }
            try {
                while (i < b.size) {
                    val key = varint(); val field = (key ushr 3).toInt()
                    when ((key and 7).toInt()) {
                        0 -> out += Field(field, varint = varint())
                        1 -> i += 8
                        2 -> { val n = varint().toInt(); out += Field(field, bytes = b.copyOfRange(i, i + n)); i += n }
                        5 -> { out += Field(field, float = java.nio.ByteBuffer.wrap(b, i, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).float); i += 4 }
                        else -> return out
                    }
                }
            } catch (e: IndexOutOfBoundsException) { }
            return out
        }
    }
}
