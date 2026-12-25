package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.Wrapped
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Hopback as a story on the web page (Tools › Hopback › one Hopback): the cards of the site's /hopback
 * (hopback-cards.js and hopback-story.js, kept here in resources/hopback/, the same bytes as docs/assets/tools/),
 * fed with a Hopback kept here as a model (JSON in the page). Without scripts the page is a plain list.
 *
 * The covers go through this server ([cover]): the browser then reads their colours for each card's ground and
 * can put them in a saved PNG, which pictures of another address would forbid. Only the addresses a Hopback
 * keeps are fetched, by their number in it: nothing else can be asked for.
 */
internal object HopbackStory {
    /** The files of the story, served under /hopback/. */
    val ASSETS = mapOf(
        "hopback-story.css" to "text/css; charset=utf-8",
        "hopback-story.js" to "text/javascript; charset=utf-8",
        "hopback-cards.js" to "text/javascript; charset=utf-8",
        "hopback-wordmark.js" to "text/javascript; charset=utf-8",
        "hopback-server.js" to "text/javascript; charset=utf-8",
        "hopback-make.js" to "text/javascript; charset=utf-8",
        "hopback-outfit.woff2" to "font/woff2",
        "hopback-outfit-OFL.txt" to "text/plain; charset=utf-8",
        // The cassette's hand-written card (Caveat).
        "hopback-caveat.woff2" to "font/woff2",
        "hopback-caveat-OFL.txt" to "text/plain; charset=utf-8",
    )

    fun asset(name: String): ByteArray? =
        if (name !in ASSETS) null else HopbackStory::class.java.getResourceAsStream("/hopback/$name")?.use { it.readBytes() }

    // ------------------------------------------------------------------ the covers

    /** Every picture address a Hopback keeps, each once: its artists' (when kept), its songs', then the year's covers. */
    fun coverUrls(w: Wrapped.Saved): List<String> =
        (w.topArtists.mapNotNull { it.cover } + w.topTracks.map { it.cover } + w.covers).filter { it.startsWith("https://") || it.startsWith("http://") }.distinct()

    class Picture(val bytes: ByteArray, val type: String)

    /** Fetches a picture (tests replace it). */
    @Volatile internal var fetch: (String) -> Picture? = ::download

    private const val MAX = 5_000_000
    private val http: HttpClient by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build() }

    private fun download(url: String): Picture? = runCatching {
        val res = http.send(HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(10)).header("User-Agent", "Trackhop").GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        val bytes = res.body().use { it.readNBytes(MAX + 1) }
        val type = res.headers().firstValue("Content-Type").orElse("").substringBefore(';').trim().lowercase()
        if (res.statusCode() !in 200..299 || bytes.size > MAX || !type.startsWith("image/") || type.contains("svg")) null else Picture(bytes, type)
    }.getOrNull()

    /** The last pictures asked for, kept in memory: a story asks for the same ones again and again. */
    private val cache = object : LinkedHashMap<String, Picture>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Picture>?) = size > 60
    }

    /** Picture [n] of [w], or null (no such number, or it could not be had). */
    fun cover(w: Wrapped.Saved, n: Int): Picture? {
        val url = coverUrls(w).getOrNull(n) ?: return null
        synchronized(cache) { cache[url] }?.let { return it }
        val p = fetch(url) ?: return null
        synchronized(cache) { cache[url] = p }
        return p
    }

    // ------------------------------------------------------------------ the model

    private fun hex(c: Long): String? = if (c == 0L) null else "#%06X".format(c and 0xFFFFFF)

    private fun periodPhrase(w: Wrapped.Saved): String? = when (Listening.Period.of(w.period)) {
        Listening.Period.MONTH -> "last month"
        Listening.Period.HALF_YEAR -> "last six months"
        Listening.Period.YEAR -> "last 12 months"
        Listening.Period.RECENT -> "latest plays"
        Listening.Period.ALL -> "all time"
        null -> null
    }

    private fun days(w: Wrapped.Saved): Int = when (Listening.Period.of(w.period)) {
        Listening.Period.MONTH -> 30; Listening.Period.HALF_YEAR -> 182; Listening.Period.YEAR -> 365
        else -> 0
    }

    /** "The last 12 months of your plays on Last.fm": what the Hopback is made of, as the first card says it. */
    fun what(w: Wrapped.Saved): String {
        playedSince(w)?.let { return "Your plays on ${w.services.firstOrNull()?.name ?: "your services"} $it" }
        val name = w.services.firstOrNull()?.name ?: "your services"
        if (!w.listening) return if (w.services.size > 1 || w.libraries.isNotEmpty()) ServerWrapped.sourceLine(w) else "Your playlists and liked songs on $name"
        return when (Listening.Period.of(w.period)) {
            Listening.Period.MONTH -> "The last month of your plays on $name"
            Listening.Period.HALF_YEAR -> "The last six months of your plays on $name"
            Listening.Period.YEAR -> "The last 12 months of your plays on $name"
            Listening.Period.RECENT -> "Your latest plays on $name"
            Listening.Period.ALL -> "All your plays on $name"
            null -> "Your plays on $name"
        }
    }

    /** The story's model (see hopback-story.js): covers as addresses under this Hopback's page ("cover/3"). */
    fun model(saved: Wrapped.Saved, subtitle: String, allTime: String = ServerWrapped.periodLabel(Listening.Period.ALL)): JsonObject {
        // Its songs and artists as the cards say them: video titles made plain (HopbackDeck.tidy).
        val w = HopbackDeck.tidy(saved)
        val urls = coverUrls(w)
        fun ref(url: String?): JsonElement = url?.let { u -> urls.indexOf(u).takeIf { it >= 0 } }?.let { JsonPrimitive("cover/$it") } ?: JsonPrimitive(null as String?)
        val service = w.services.firstOrNull()
        val norm = { s: String -> Matcher.normalizeArtist(s) }
        return buildJsonObject {
            put("id", w.id)
            put("year", w.year)
            // Printed where the year would be, as on the app's label.
            if (HopbackDeck.allTime(w)) put("span", allTime)
            // "Drop the needle"'s picks in the deck's order (HopbackDeck.needlePicks), as indexes of the top artists.
            put("needle", JsonArray(HopbackDeck.needlePicks(w).map { p -> JsonPrimitive(w.topArtists.indexOfFirst { it === p }) }))
            put("listening", w.listening)
            put("what", what(w))
            // Several libraries, or some playlists only: each named, as the app's first card says it ("Spotify · 4 playlists + YouTube Music").
            val libraries = !w.listening && (w.services.size > 1 || w.libraries.isNotEmpty())
            put("from", if (w.listening) ServerWrapped.sourceLine(w) else if (libraries) ServerWrapped.sourceLine(w) else "From your library on ${service?.name ?: "your services"}")
            put("periodLine", if (libraries) ServerWrapped.sourceLine(w) else listOfNotNull(service?.name, if (w.listening) periodPhrase(w) else "playlists and liked songs").joinToString(" · "))
            put("source", buildJsonObject {
                put("name", service?.name ?: "")
                put("mark", (service?.name ?: "?").take(1).uppercase())
                put("color", service?.let { hex(it.color) } ?: "#55525A")
            })
            put("plays", w.plays)
            // The different songs and artists only when they are counts, never a ranking's length (HopbackDeck.countsReal).
            put("songs", if (HopbackDeck.countsReal(w)) w.trackCount else 0)
            put("artists", if (HopbackDeck.countsReal(w)) w.artistCount else 0)
            put("hours", if (w.listening) 0 else Math.round(w.durationMs / 3_600_000.0).toInt())
            // Plays a day, and the No. 1's share, only when the plays are every play of the period (HopbackDeck's guard).
            put("days", if (HopbackDeck.perDay(w) != null) days(w) else 0)
            w.topArtists.firstOrNull()?.let { HopbackDeck.oneIn(w, it) }?.let { put("share", 1.0 / it) }
            w.age?.let { put("age", it) }
            w.bornIn?.let { put("bornIn", it) }
            put("topArtists", JsonArray(w.topArtists.mapIndexed { i, a ->
                // The artist's own cover (kept since the cards), else that of their most played song among the top songs.
                val cover = a.cover?.takeIf { it.isNotBlank() } ?: w.topTracks.firstOrNull { it.cover.isNotBlank() && norm(it.artist) == norm(a.name) }?.cover
                buildJsonObject {
                    put("name", a.name)
                    when {
                        a.plays > 0 -> { put("count", a.plays); put("unit", "plays") }
                        !w.listening && a.tracks > 0 -> { put("count", a.tracks); put("unit", "songs") }
                        else -> { put("count", 0) }
                    }
                    put("cover", ref(cover))
                }
            }))
            put("topSongs", JsonArray(w.topTracks.map { s ->
                buildJsonObject { put("title", s.title); put("artist", s.artist); put("plays", s.plays); put("cover", ref(s.cover.takeIf { it.isNotBlank() })) }
            }))
            put("decades", JsonArray(w.decades.map { d -> buildJsonObject { put("decade", d.decade); put("percent", d.percent) } }))
            // The discoveries: the list when the Hopback keeps one (newer), else its one discovery.
            put("discoveries", JsonArray(w.allDiscoveries.take(Wrapped.TOP_DISCOVERIES).map { JsonPrimitive(it) }))
            w.newest?.let { s -> put("newest", buildJsonObject { put("title", s.title); put("artist", s.artist); put("year", s.year) }) }
            w.oldest?.let { s -> put("oldest", buildJsonObject { put("title", s.title); put("artist", s.artist); put("year", s.year) }) }
            put("covers", JsonArray(w.covers.take(Wrapped.MAX_COVERS).map { ref(it) }))
            put("strings", buildJsonObject { put("subtitle", subtitle) })
        }
    }

    /** JSON inside a <script> element: nothing in it can close the element. */
    fun scriptJson(o: JsonObject): String = o.toString().replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")

    /**
     * One Hopback's page: "Make a new one" and the others pinned at the top, the story (with scripts), the plain
     * list (without), Delete at the bottom.
     */
    fun page(w: Wrapped.Saved, subtitle: String, allTime: String, list: String, more: String): String = buildString {
        val id = java.net.URLEncoder.encode(w.id, Charsets.UTF_8).replace("+", "%20")
        append("""<link rel="stylesheet" href="/hopback/hopback-story.css">""")
        append("""<style>.hb-pin{position:sticky;top:0;z-index:20;display:flex;flex-wrap:wrap;gap:8px;align-items:center;justify-content:center;padding:10px 0;margin:-6px 0 10px;background:var(--page-tex,var(--bg,transparent));-webkit-backdrop-filter:blur(8px);backdrop-filter:blur(8px)}.hb-pin .button,.hb-pin button{margin:0}.hb-js #hb-list{display:none}#hb-story:empty{display:none}#hb-story{margin:4px 0 24px}@media (pointer:coarse){.hb.hb button.hb-btn{min-height:44px}}</style>""")
        append("""<div class="hb-pin"><a class="button" href="/tools/hopback#make">Make a new one</a> <a class="button secondary" href="/tools/hopback">All your Hopbacks</a></div>""")
        append("""<a id="hb-base" href="/tools/hopback/$id/" hidden></a>""")
        append("""<div id="hb-story" aria-label="${h(subtitle)}"></div>""")
        append("""<div id="hb-list">$list</div>""")
        append(more)
        append("""<script type="application/json" id="hb-model">${scriptJson(model(w, subtitle, allTime))}</script>""")
        append("""<script type="module" src="/hopback/hopback-server.js"></script>""")
    }

    fun sendAsset(web: Web, ex: HttpExchange, name: String) {
        val bytes = asset(name) ?: return web.send(ex, 404, "Not found", "text/plain")
        ex.responseHeaders.set("Content-Type", ASSETS.getValue(name))
        // Asked again on each page (a new version replaces them), answered from the cache when unchanged.
        ex.responseHeaders.set("Cache-Control", "no-cache")
        ex.responseHeaders.set("X-Content-Type-Options", "nosniff")
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    fun sendPicture(ex: HttpExchange, p: Picture) {
        ex.responseHeaders.set("Content-Type", p.type)
        ex.responseHeaders.set("Cache-Control", "private, max-age=86400")
        ex.responseHeaders.set("X-Content-Type-Options", "nosniff")
        ex.sendResponseHeaders(200, p.bytes.size.toLong())
        ex.responseBody.use { it.write(p.bytes) }
    }
}
