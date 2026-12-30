package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What the guide decides, whatever screen it is on: which address may be opened, the recipe that comes out of the two lists found,
 * the playlist the user opened, whether the count is right. No screen, no network, nothing kept.
 */
object DiyGuide {
    sealed interface Address {
        /** [url] may be opened: `https`, a name on the internet, no other port. */
        data class Site(val url: String, val host: String) : Address

        /** Trackhop reads it already, with the first of [services] this build has (their ids). */
        data class Known(val services: List<String>, val url: String, val host: String) : Address

        data object Wrong : Address
    }

    /** What the user typed: "music.example.com", a whole address, one with `http://` (opened with `https` all the same). */
    fun address(typed: String): Address {
        val t = typed.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return Address.Wrong
        val scheme = t.substringBefore("://", "").lowercase()
        if (scheme !in setOf("", "http", "https")) return Address.Wrong
        val u = ("https://" + if (scheme.isEmpty()) t.removePrefix("//") else t.substringAfter("://")).toHttpUrlOrNull() ?: return Address.Wrong
        if (u.port != 443 || u.username.isNotEmpty() || u.password.isNotEmpty() || !RecipeFormat.isHost(u.host)) return Address.Wrong
        (KNOWN + added).firstOrNull { it.first.matches(u.host) }?.let { return Address.Known(it.second, u.toString(), u.host) }
        return Address.Site(u.toString(), u.host)
    }

    /** The part of [host] that is the site's own: `example.com` of `music.example.com`. */
    fun siteOf(host: String): String = DiyNames.site(host)

    /** Whether [host] belongs to the site opened at [start], whose pages the guide may look at. */
    fun ofSite(host: String?, start: String): Boolean = host != null && start.toHttpUrlOrNull()?.host?.let(::siteOf)?.let { host == it || host.endsWith(".$it") } == true

    /** A name to start from: "Musicablu" for `www.musicablu.example`. */
    fun suggestedName(host: String): String = siteOf(host).substringBefore('.').split('-').filter { it.isNotEmpty() }
        .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.take(RecipeFormat.MAX_NAME).trim().takeIf(RecipeFormat::isName).orEmpty()

    // ------------------------------------------------------------------ the recipe

    /** [page]: the address the playlists were on, which a later reading opens out of sight. */
    fun recipe(name: String, page: String, playlists: FoundList, tracks: FoundList, desktop: Boolean): Recipe? {
        val lists = playlists.call ?: return null
        val songs = tracks.call ?: return null
        // Both lists number what is the user's alone from me.1 on: the same value keeps one number, another one gets its own.
        val local = LinkedHashMap(playlists.local)
        val renamed = HashMap<String, String>()
        for ((k, v) in tracks.local) renamed[k] = local.entries.firstOrNull { it.value == v }?.key ?: (1..9).map { "me.$it" }.firstOrNull { it !in local }?.also { local[it] = v } ?: return null
        val first = hostOf(page) ?: playlists.host
        val renumberedSongs = songs.copy(request = renumbered(songs.request, renamed), details = songs.details?.let { d -> d.copy(request = d.request?.let { renumbered(it, renamed) }) })
        // Every host a call goes to, the one with the songs' details too.
        val hosts = (listOf(first) + listOf(lists, renumberedSongs).flatMap { listOfNotNull(it.request, it.details?.request) }.map { hostIn(it) }).distinct().sorted()
        val headers = (playlists.headers + tracks.headers).distinct().filter(RecipeFormat::isHeader).sorted().take(RecipeLimits.MAX_HEADERS)
        fun with(start: String) = Recipe(
            name, "", Recipe.Site(start, hosts, desktop), Recipe.Session(true, headers), Recipe.Pace(),
            lists, renumberedSongs, null, local,
        ).takeIf { RecipeFormat.refusal(it) == null }
        // The page itself when it can be said in a recipe, else the site's first one.
        return with(plain(page) ?: "https://$first/") ?: with("https://$first/")
    }

    private fun hostIn(q: CallTemplate): String = q.url.substringAfter("https://").substringBefore('/').substringBefore('?')

    private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 }?.host

    /** [page] without its query, which may carry a token, nor a fragment that is more than a place on the site. Null when its path has what may be a key ([Keys]). */
    private fun plain(page: String): String? {
        val path = page.substringBefore('#').substringBefore('?')
        fun kept(t: String) = t.split('/').any { Keys.isRandom(Asked.dec(it)) }
        if (kept(path.substringAfter("://").substringAfter('/', ""))) return null
        val place = page.substringAfter('#', "").takeIf { PLACE.matches(it) && !kept(it) }
        return hostOf(page)?.let { h -> if (path == "https://$h") "$path/" else path }?.let { if (place == null) it else "$it#$place" }
    }

    private val PLACE = Regex("!?/[A-Za-z0-9/_-]{0,100}")

    private fun renumbered(q: CallTemplate, names: Map<String, String>): CallTemplate {
        if (names.all { it.key == it.value }) return q
        fun text(s: String) = ME.replace(s) { m -> names[m.groupValues[1]]?.let { "{$it${m.groupValues[2]}}" } ?: m.value }
        fun json(e: JsonElement): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.mapValues { json(it.value) })
            is JsonArray -> JsonArray(e.map(::json))
            is JsonPrimitive -> if (e.isString) JsonPrimitive(text(e.content)) else e
        }
        return q.copy(url = text(q.url), json = q.json?.let(::json), form = q.form?.mapValues { text(it.value) })
    }

    private val ME = Regex("\\{(me\\.[1-9])(#?)\\}")

    // ------------------------------------------------------------------ the playlist, and its count

    /**
     * The playlist the user opened, among [rows] as they were read again: the one whose code is in the newest of [pages] (the
     * browser's addresses), else in the newest of [requests] (addresses and bodies). Null when it is none of them.
     */
    fun opened(rows: List<RecipeRow>, pages: List<String>, requests: List<String>): RecipeRow? {
        fun of(texts: List<String>, least: Int): RecipeRow? = texts.asReversed().firstNotNullOfOrNull { t ->
            rows.filter { r -> r[RowField.ID]!!.let { it.length >= least && holds(t, it) } }.maxByOrNull { it[RowField.ID]!!.length }
        }
        return of(pages, 2) ?: of(requests, 3)
    }

    private fun holds(text: String, code: String): Boolean {
        for (c in setOf(code, Placeholder.encoded(code))) {
            var i = text.indexOf(c)
            while (i >= 0) {
                if (text.getOrNull(i - 1)?.isLetterOrDigit() != true && text.getOrNull(i + c.length)?.isLetterOrDigit() != true) return true
                i = text.indexOf(c, i + 1)
            }
        }
        return false
    }

    /** Whether what was read is what the site counts; true where it counts nothing. */
    fun countIsRight(l: RecipeListing): Boolean = l.unreadable == 0 && (l.total == null || l.total == l.rows.size)

    // ------------------------------------------------------------------ a column with the wrong name

    /** What a column of texts can be: these alone can be mixed up. */
    val TEXTS = listOf(RowField.TITLE, RowField.ARTISTS, RowField.ALBUM)

    /** The columns of texts [recipe]'s songs have, wherever they come from. */
    fun columns(recipe: Recipe): List<RowField> = TEXTS.filter { it in recipe.tracks.map.fields || recipe.tracks.details?.fields?.containsKey(it) == true }

    /**
     * [recipe] with the columns [a] and [b] of the songs changed over; null where that makes no recipe. Songs that come as codes have
     * them where the details are; where one column is in the list and the other in the details, they cannot be changed over.
     */
    fun swapped(recipe: Recipe, a: RowField, b: RowField): Recipe? {
        if (a !in TEXTS || b !in TEXTS) return null
        val map = recipe.tracks.map
        val details = recipe.tracks.details
        val both = listOfNotNull(map.fields, details?.fields).filter { a in it || b in it }
        if (both.isEmpty() || both.any { a !in it || b !in it }) return null
        fun over(fields: Map<RowField, JsonPath>) = if (a !in fields) fields else fields + mapOf(a to one(fields.getValue(b), a), b to one(fields.getValue(a), b))
        return recipe.copy(tracks = recipe.tracks.copy(map = map.copy(fields = over(map.fields)), details = details?.let { it.copy(fields = over(it.fields)) })).takeIf { RecipeFormat.refusal(it) == null }
    }

    /** Only the artists can be several: any other is the first of them. */
    private fun one(p: JsonPath, f: RowField) = if (f == RowField.ARTISTS) p else JsonPath.of(p.steps.map { if (it == JsonPath.All) JsonPath.At(0) else it }, p.fromTop) ?: p

    /** The rows already read, as [swapped] would read them. */
    fun swapped(rows: List<RecipeRow>, a: RowField, b: RowField): List<RecipeRow> = rows.map { r ->
        fun of(f: RowField, to: RowField) = r.values[f]?.let { if (to == RowField.ARTISTS) it else it.take(1) }
        RecipeRow(r.values - a - b + listOfNotNull(of(b, a)?.let { a to it }, of(a, b)?.let { b to it }))
    }

    // ------------------------------------------------------------------ what a recipe asks

    /** One call of a recipe, for the user to read: what for, where. */
    class Asks(val what: What, val host: String, val path: String) { enum class What { PLAYLISTS, SONGS, LIKED, DETAILS } }

    /** Every call [r] can make ([Recipe.calls]), in the same order. In a path "…" stands where a code goes. */
    fun asks(r: Recipe): List<Asks> = r.calls.map { q ->
        val w = when { q === r.playlists.request -> Asks.What.PLAYLISTS; q === r.tracks.request -> Asks.What.SONGS; q === r.liked?.request -> Asks.What.LIKED; else -> Asks.What.DETAILS }
        val rest = q.url.substringAfter("https://")
        Asks(w, hostIn(q), "/" + rest.substringBefore('?').substringAfter('/', "").replace(Regex("\\{[^}]*\\}"), "…"))
    }

    // ------------------------------------------------------------------ the sites Trackhop reads already

    private fun site(pattern: String, vararg services: String) = Regex("(?:[a-z0-9-]+\\.)*(?:$pattern)") to services.toList()

    /** A site's name and the services that read it, the official one first. A service this build does not have is none ([Address.Known.services]). */
    private val KNOWN = listOf(
        site("spotify\\.com", "spotify", "spotify_bridge"), site("deezer\\.com", "deezer", "deezer_bridge"), site("tidal\\.com", "tidal"),
        site("music\\.apple\\.com", "apple", "apple_bridge"), site("music\\.youtube\\.com", "ytm", "youtube"), site("youtube\\.com", "youtube", "ytm"),
        site("music\\.amazon\\.(?:com|[a-z]{2}|co\\.[a-z]{2}|com\\.[a-z]{2})", "amazon"), site("qobuz\\.com", "qobuz_web"), site("soundcloud\\.com", "soundcloud"),
        site("anghami\\.com", "anghami_web"), site("gaana\\.com", "gaana_web"), site("audiomack\\.com", "audiomack_web"), site("tunefind\\.com", "tunefind_web"),
        site("liveone\\.com", "liveone_web"), site("kkbox\\.com", "kkbox"), site("last\\.fm", "lastfm"), site("libre\\.fm", "librefm"), site("listenbrainz\\.org", "listenbrainz"),
        site("audius\\.co", "audius"), site("jamendo\\.com", "jamendo"), site("ibroadcast\\.com", "ibroadcast"),
    )

    /** The sites of connectors in modules of their own, which a build without them must not name: each such build adds them at its start ([reads]). */
    @Volatile var added: List<Pair<Regex, List<String>>> = emptyList()

    /** [host] with each of [endings], and the names under it, are read by [service]. */
    fun reads(host: String, endings: List<String>, service: String): Pair<Regex, List<String>> = site(Regex.escape(host) + "\\.(?:" + endings.joinToString("|", transform = Regex::escape) + ")", service)

    /** Every id [address] can name: a test holds them against the services there are. */
    val knownServices: Set<String> get() = (KNOWN + added).flatMapTo(LinkedHashSet()) { it.second }
}
