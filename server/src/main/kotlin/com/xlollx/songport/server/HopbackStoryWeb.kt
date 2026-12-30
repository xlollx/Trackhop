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
        Listening.Period.MONTH -> tx("web_last_month")
        Listening.Period.HALF_YEAR -> tx("web_last_six_months")
        Listening.Period.YEAR -> tx("web_last_12_months")
        Listening.Period.RECENT -> tx("web_latest_plays")
        Listening.Period.ALL -> tx("web_all_time")
        null -> null
    }

    private fun days(w: Wrapped.Saved): Int = when (Listening.Period.of(w.period)) {
        Listening.Period.MONTH -> 30; Listening.Period.HALF_YEAR -> 182; Listening.Period.YEAR -> 365
        else -> 0
    }

    /** "The last 12 months of your plays on Last.fm": what the Hopback is made of, as the first card says it. */
    fun what(w: Wrapped.Saved): String {
        playedSince(w)?.let { return tx("web_your_plays_on", w.services.firstOrNull()?.name ?: tx("web_your_services"), it) }
        val name = w.services.firstOrNull()?.name ?: tx("web_your_services")
        if (!w.listening) return if (w.services.size > 1 || w.libraries.isNotEmpty()) ServerWrapped.sourceLine(w) else tx("web_your_playlists_and_liked_songs_on", name)
        return when (Listening.Period.of(w.period)) {
            Listening.Period.MONTH -> tx("web_the_last_month_of_your_plays", name)
            Listening.Period.HALF_YEAR -> tx("web_the_last_six_months_of_your", name)
            Listening.Period.YEAR -> tx("web_the_last_12_months_of_your", name)
            Listening.Period.RECENT -> tx("web_your_latest_plays_on", name)
            Listening.Period.ALL -> tx("web_all_your_plays_on", name)
            null -> tx("web_your_plays_on_2", name)
        }
    }

    /**
     * The story's words (EN in hopback-cards.js) by the name of the text that says the same, most of them the app's own
     * cards'; after "|" the names its arguments have in the script. [strings] hands them over in the page's language.
     */
    private const val WORDS = """subtitle=hopback_subtitle tap=hopback_card_rewind_next needle_eb=hopback_card_needle_eyebrow needle_t=hopback_card_needle_title
needle_sub=hopback_card_needle_sub_listening needle_sub_lib=hopback_card_needle_sub_library needle_hint=hopback_card_needle_hint
needle_right=hopback_card_needle_right|name needle_right_rank=hopback_card_needle_right|name needle_wrong=hopback_card_needle_wrong|name needle_wrong_rank=hopback_card_needle_wrong|name
heavy_eb=hopback_card_rotation_eyebrow heavy_share=hopback_card_rotation_one_in|count,n heavy_most=web_story_most|count heavy_rank=hopback_card_rotation_ranked|service
heavy_no1=hopback_card_no1 heavy_song=hopback_card_rotation_song songs_t=hopback_card_top_songs_title songs_sub=hopback_card_top_songs_sub
artists_t=hopback_card_top_artists_played artists_sub=hopback_card_top_artists_played_sub present_t=hopback_card_top_artists_present present_sub=hopback_card_top_artists_present_sub
counter_t=hopback_card_counter_title counter_sub=hopback_card_counter_sub counter_sub_lib=hopback_card_counter_sub_library
c_songs=lifetime_songs c_artists=diary_stat_artists c_hours=lifetime_hours c_hours_small=hopback_card_counter_hours_note
grooves_eb=hopback_card_grooves_eyebrow grooves_t=hopback_card_grooves_title grooves_sub=hopback_card_grooves_sub grooves_sub_lib=hopback_card_grooves_sub_library
grooves_other=hopback_card_grooves_other|p grooves_now=hopback_card_grooves_now grooves_now_lib=hopback_card_grooves_now_library
grooves_mostly=hopback_card_grooves_mostly|d grooves_mostly_lib=hopback_card_grooves_mostly_library|d decade=discover_wrapped_decade_label|d
speed_eb=hopback_card_speed_eyebrow speed_t=hopback_card_speed_title speed_age=hopback_card_speed_age|age speed_born=hopback_card_speed_born|year speed_decade=hopback_card_speed_decade|p
speed_no_age=discover_wrapped_no_age speed_78=hopback_card_speed_78 speed_45=hopback_card_speed_45 speed_33=hopback_card_speed_33
side_a=hopback_card_sides_a side_a_sub=hopback_card_sides_a_sub side_a_lib=hopback_card_sides_a_sub_library side_b=hopback_card_sides_b side_b_sub=hopback_card_sides_b_new
side_b_lib=hopback_card_sides_b_ends side_b_played=hopback_card_sides_b_played discovery=hopback_card_sides_discovery added_last=hopback_card_sides_added_last released=hopback_card_sides_released|year
label_age=hopback_card_speed_age|age label_dark=hopback_card_label_dark label_light=hopback_card_label_light label_ink=hopback_card_label_colour|i,n label_inks=web_story_inks
pick_label=hopback_card_pick_label pick_artists=hopback_card_pick_artists pick_songs=hopback_card_pick_songs tape_styles=hopback_card_tape_styles
tape_cassette=hopback_card_tape_cassette tape_case=hopback_card_tape_case tape_player=hopback_card_tape_player tape_alt=web_story_tape_alt|text label_alt=web_story_label_alt|text
see_all=web_story_see_all story=card_format_story save=card_save share=hopback_card_share prev=web_story_prev next=web_story_next pos=hopback_card_progress|i,n
making=web_story_making failed=web_story_failed hold=web_story_hold close=hopback_card_close download=bell_update_download video=hopback_card_video
video_making=hopback_card_video_making cancel=cancel video_webm=web_story_webm video_failed=web_story_video_failed video_hold=web_story_video_hold"""

    /** The words of the form that makes a Hopback, for its script (hopback-make.js); nothing in English, whose are its own. */
    fun makeWords(): String = if (Language.tag == "en") "" else buildJsonObject {
        for ((name, key) in listOf(
            "all" to "web_make_all", "none" to "web_make_none", "of" to "web_hits_of", "onlyLiked" to "hopback_from_liked_only", "liked" to "web_make_liked", "ended" to "web_make_ended",
            "duplicates" to "web_make_duplicates", "close" to "hopback_card_close", "title" to "hopback_filter_title", "reading" to "web_make_reading", "noCount" to "hopback_filter_no_count",
            "once" to "hopback_filter_once", "search" to "hopback_filter_search", "allButton" to "hopback_filter_all", "noneButton" to "hopback_filter_none", "favourites" to "hopback_filter_favourites",
            "likedSongs" to "liked_songs", "yours" to "hopback_filter_yours", "own" to "hopback_filter_own_only", "done" to "hopback_filter_done",
        )) put(name, tx(key))
        for ((name, key) in listOf("songs" to "hopback_card_n_songs", "services" to "sched_services", "count" to "hopback_filter_count", "upTo" to "hopback_filter_up_to", "upToLiked" to "hopback_filter_up_to_liked"))
            put(name, buildJsonObject { Texts.page(key, true).forms(key).forEach { (form, text) -> put(form, text) } })
    }.let { """<script type="application/json" id="hb-make-words">${scriptJson(it)}</script>""" }

    /** The story's words in the page's language; null in English, whose are the script's own. */
    private fun strings(): JsonObject? {
        if (Language.tag == "en") return null
        fun named(raw: String, names: List<String>) = Regex("%(?:(\\d)\\$)?[sd]|%%").replace(raw) { m ->
            if (m.value == "%%") "%" else names.getOrNull((m.groupValues[1].toIntOrNull() ?: 1) - 1)?.let { "{$it}" }.orEmpty()
        }
        fun text(name: String, vararg names: String) = named(tx(name), names.toList())
        fun both(name: String, vararg names: String) = JsonArray(listOf(1, 5).map { JsonPrimitive(named(tp(name, it), names.toList())) })
        return buildJsonObject {
            WORDS.split(' ', '\n').forEach { w ->
                put(w.substringBefore('='), text(w.substringAfter('=').substringBefore('|'), *w.substringAfter('|', "").split(',').toTypedArray()))
            }
            put("lead", both("web_story_lead", "what", "n")); put("day_plays", both("web_story_day", "n"))
            put("c_plays", tp("hopback_card_unit_plays", 5))
            put("label_decade", tx("hopback_card_label_decade", text("discover_wrapped_decade_label", "d")))
            put("save_story", tx("card_save") + " 9:16"); put("save_square", tx("card_save") + " 1:1")
            put("units", buildJsonObject { for (u in listOf("plays", "songs")) put(u, both("hopback_card_unit_$u")) })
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
            strings()?.let { put("strings", it) }
            put("year", w.year)
            // Printed where the year would be, as on the app's label.
            if (HopbackDeck.allTime(w)) put("span", allTime)
            // "Drop the needle"'s picks in the deck's order (HopbackDeck.needlePicks), as indexes of the top artists.
            put("needle", JsonArray(HopbackDeck.needlePicks(w).map { p -> JsonPrimitive(w.topArtists.indexOfFirst { it === p }) }))
            put("listening", w.listening)
            put("what", what(w))
            // Several libraries, or some playlists only: each named, as the app's first card says it ("Spotify · 4 playlists + YouTube Music").
            val libraries = !w.listening && (w.services.size > 1 || w.libraries.isNotEmpty())
            put("from", if (w.listening) ServerWrapped.sourceLine(w) else if (libraries) ServerWrapped.sourceLine(w) else tx("web_from_your_library_on", service?.name ?: tx("web_your_services")))
            put("periodLine", if (libraries) ServerWrapped.sourceLine(w) else listOfNotNull(service?.name, if (w.listening) periodPhrase(w) else tx("web_playlists_and_liked_songs")).joinToString(" · "))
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
        append("""<div class="hb-pin"><a class="button" href="/tools/hopback#make">${th("discover_wrapped_new")}</a> <a class="button secondary" href="/tools/hopback">${th("web_all_your_hopbacks")}</a></div>""")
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
