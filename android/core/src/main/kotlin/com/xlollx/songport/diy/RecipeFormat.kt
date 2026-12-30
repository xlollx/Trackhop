package com.xlollx.songport.diy

import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.StrictJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Format 1 of a recipe, read and written. The grammar is closed: a field it does not know, a value of another kind, a
 * host or a header that is not allowed refuses the whole recipe, with the reason and the place. [write] gives the one canonical
 * text: the same fields always in the same order, the lists of names sorted, what is at its default left out.
 */
object RecipeFormat {
    /** [where]: the field, as `read.tracks.paging.size`. [message]: for the log and the tests, without anything the recipe says. */
    class Refused(val reason: Reason, val where: String) : IllegalArgumentException("recipe refused: ${reason.said}" + if (where.isEmpty()) "" else " ($where)")

    enum class Reason(internal val said: String) {
        TOO_LONG("too long"),
        NOT_JSON("not valid JSON, or too deep"),
        /** Made by a later Trackhop: that one runs it. */
        NEWER("made by a newer Trackhop"),
        UNKNOWN_FIELD("a field this format does not have"),
        MISSING("a field is missing"),
        /** Another kind (a number written as a text), or out of its bounds. */
        VALUE("not a value allowed here"),
        ADDRESS("not an address of this site"),
        /** Or of another site than the page's: a recipe has one ([DiyNames.site]). */
        HOST("not the name of a site on the internet, or another site's"),
        HEADER("a header no recipe may name"),
        PLACEHOLDER("a placeholder that does not exist or has nothing to put there"),
        PATH("not a path in an answer"),
        /** Only what reads is ever sent ([Reads]). */
        WRITES("a call that may change something"),
    }

    fun read(text: String): Recipe {
        if (text.length > RecipeLimits.MAX_CHARS) refuse(Reason.TOO_LONG, "")
        val root = try { StrictJson.parse(text) } catch (_: StrictJson.Invalid) { refuse(Reason.NOT_JSON, "") }
        val o = Fields(root, "")
        // First of all: a later format's fields are unknown here, and that is not what is wrong with it.
        val format = o.int("format", 1..Int.MAX_VALUE)
        if (format > Recipe.FORMAT) refuse(Reason.NEWER, "format")
        val name = o.text("name", 1..MAX_NAME)
        if (!isName(name)) refuse(Reason.VALUE, "name")
        val country = if (o.opt("country") == null) "" else o.text("country", 2..2)
        if (!country.all { it in 'A'..'Z' }) refuse(Reason.VALUE, "country")
        val site = o.part("site").let { s ->
            val hosts = s.texts("hosts", 1..RecipeLimits.MAX_HOSTS)
            hosts.forEachIndexed { i, h -> if (!isHost(h)) refuse(Reason.HOST, "site.hosts[$i]") }
            Recipe.Site(s.text("start", 1..500), hosts.sorted(), s.flag("desktop", false)).also { s.end() }
        }
        checkAddress(site.start, site.hosts, "site.start")
        // One site, the page's: what it answers goes into the next call, and the sign-in with it.
        val own = DiyNames.site(site.start.toHttpUrlOrNull()!!.host)
        site.hosts.forEachIndexed { i, h -> if (DiyNames.site(h) != own) refuse(Reason.HOST, "site.hosts[$i]") }
        val session = if (o.opt("session") == null) Recipe.Session() else o.part("session").let { s ->
            val headers = if (s.opt("headers") == null) emptyList() else s.texts("headers", 0..RecipeLimits.MAX_HEADERS)
            headers.forEachIndexed { i, h -> if (!isHeader(h)) refuse(Reason.HEADER, "session.headers[$i]") }
            Recipe.Session(s.flag("cookies", true), headers.sorted()).also { s.end() }
        }
        val pace = if (o.opt("pace") == null) Recipe.Pace() else o.part("pace").let { p ->
            Recipe.Pace(
                if (p.opt("everyMs") == null) RecipeLimits.EVERY_MS else p.int("everyMs", RecipeLimits.EVERY_MS.toInt()..60_000).toLong(),
                if (p.opt("maxCallsPerRun") == null) RecipeLimits.CALLS_PER_RUN else p.int("maxCallsPerRun", 1..RecipeLimits.CALLS_PER_RUN),
            ).also { p.end() }
        }
        val local = if (o.opt("local") == null) emptyMap() else o.part("local").let { l ->
            l.keys.sorted().associateWith { k -> if (Placeholder.ME.matches(k)) l.text(k, 1..200) else refuse(Reason.UNKNOWN_FIELD, "local") }
        }
        // Writing comes with a later format: an empty place for it, nothing in it.
        o.opt("write")?.let { if (it !is JsonObject) refuse(Reason.VALUE, "write") else if (it.isNotEmpty()) refuse(Reason.NEWER, "write") }
        val read = o.part("read")
        val playlists = call(read.part("playlists"), site.hosts, local, null)
        val tracks = call(read.part("tracks"), site.hosts, local, playlists.map)
        val liked = if (read.opt("liked") == null) null else call(read.part("liked"), site.hosts, local, null, songs = true)
        read.end()
        o.end()
        return Recipe(name, country, site, session, pace, playlists, tracks, liked, local)
    }

    /** [r] as its canonical text; [Refused] when [read] would not take it. */
    fun write(r: Recipe): String = text(r).also { read(it) }

    /** Why [r] cannot be a recipe, or null. */
    fun refusal(r: Recipe): Refused? = try { write(r); null } catch (e: Refused) { e }

    /** Whether [name] can be a service's: letters, digits and single spaces, of any alphabet. */
    fun isName(name: String): Boolean = name.length in 1..MAX_NAME && name.any { it.isLetterOrDigit() } && !PluginManifests.hasUnsafe(name) && "  " !in name && name == name.trim() &&
        generateSequence(0) { i -> i + Character.charCount(name.codePointAt(i)) }.takeWhile { it < name.length }.map(name::codePointAt)
            .all { it == ' '.code || Character.isLetterOrDigit(it) || Character.getType(it).toByte().let { t -> t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK } }

    /** A whole name on the internet, as it is written in an address: small letters, an international one in its `xn--` form, no dot at the end. */
    fun isHost(host: String): Boolean = host.length <= 253 && PluginManifests.isPublicName(host) &&
        host.split('.').all { l -> l.length in 1..63 && l.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } && !l.startsWith('-') && !l.endsWith('-') } &&
        HOME_ENDS.none { host == it || host.endsWith(".$it") }

    /** Whether [url] can be the page a guide opens: an address of a site on the internet, and nothing else in it. */
    fun isStart(url: String): Boolean = url.length <= 500 && url.toHttpUrlOrNull()?.host?.let { h -> isHost(h) && runCatching { checkAddress(url, listOf(h), "") }.isSuccess } == true

    /** Whether a recipe may ask for the value of the header [name]: never one that is the connection's own, or the cookies' (they have their own place). */
    fun isHeader(name: String): Boolean = HEADER.matches(name) && name !in OWN_HEADERS && OWN_STARTS.none { name.startsWith(it) }

    const val MAX_NAME = 40
    private val HEADER = Regex("[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?")
    private val OWN_STARTS = listOf("sec-", "proxy-", "x-forwarded-", "access-control-", "cf-", "if-")
    private val OWN_HEADERS = ("cookie cookie2 set-cookie host connection content-length content-type content-encoding transfer-encoding accept-encoding te trailer upgrade expect via forwarded " +
        "origin referer user-agent date dnt keep-alive range x-real-ip x-http-method x-http-method-override x-method-override").split(' ').toSet()
    /** Names kept for networks at home or at work, besides [com.xlollx.songport.net.ServerAddresses.isLocal]'s. */
    private val HOME_ENDS = listOf("internal", "intranet", "corp", "home", "private", "arpa", "localdomain", "onion", "fritz.box")

    private fun refuse(reason: Reason, where: String): Nothing = throw Refused(reason, where)

    /**
     * [url] goes to one of [hosts] and nowhere else, whoever reads it: `https://`, then the name exactly as in [hosts], then its path. No user,
     * no port, no other spelling of a name.
     */
    private fun checkAddress(url: String, hosts: List<String>, where: String) {
        if (!url.startsWith("https://") || url.any { it.code <= 0x20 || it.code >= 0x7F || it == '\\' || it == '"' || it == '<' || it == '>' }) refuse(Reason.ADDRESS, where)
        val name = url.substring(8).let { rest -> rest.substring(0, rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }) }
        if (name !in hosts) refuse(Reason.ADDRESS, where)
        val u = url.toHttpUrlOrNull()
        if (u == null || u.host != name || !Placeholder.plainPath(url)) refuse(Reason.ADDRESS, where)
    }

    /** [playlists]: for the songs of a playlist, where its row is read. */
    private fun call(o: Fields, hosts: List<String>, local: Map<String, String>, playlists: ListMap?, songs: Boolean = playlists != null): ReadCall {
        val at = o.where
        val request = request(o.part("request"), hosts)

        if (o.opt("answer") != null && o.text("answer", 1..40) != AnswerKind.JSON.key) refuse(Reason.NEWER, "$at.answer")
        val list = list(o)
        val fields = fields(o.part("fields")) { if (songs) it.ofTrack else it.ofPlaylist }
        val details = if (!songs || o.opt("details") == null) null else details(o.part("details"), hosts, local, playlists)
        fun need(field: RowField) { if (field !in fields) refuse(Reason.MISSING, "$at.fields.${field.key}") }
        need(RowField.ID)
        if (!songs) need(RowField.NAME) else if (details == null) checkSong(fields, "$at.fields")
        fields.keys.filter { it in LENGTHS }.let { if (it.size > 1) refuse(Reason.VALUE, "$at.fields.${it[1].key}") }
        // A list of bare codes says nothing without the songs behind them.
        if (fields[RowField.ID] == JsonPath.ROW && details == null) refuse(Reason.PATH, "$at.fields.id")

        val paging = if (o.opt("paging") == null) Paging.None else o.part("paging").let { p ->
            val total = if (p.opt("total") == null) null else p.path("total", fromTop = true, many = false)
            when (p.text("kind", 1..20)) {
                "offset" -> Paging.Offset(p.int("size", 1..1_000), total)
                "page" -> Paging.Page(if (p.opt("first") == null) 1 else p.int("first", 0..1), if (p.opt("size") == null) null else p.int("size", 1..1_000), total)
                "cursor" -> Paging.Cursor(
                    p.path("next", fromTop = true, many = false), if (p.opt("more") == null) null else p.path("more", fromTop = true, many = false), total,
                    param = if (p.opt("param") == null) null else p.text("param", 1..64).also { if (!PARAM.matches(it)) refuse(Reason.VALUE, "$at.paging.param") },
                    first = if (p.opt("first") == null) null else p.text("first", 1..64).also { if (!PARAM.matches(it) && it != "*") refuse(Reason.VALUE, "$at.paging.first") },
                )
                else -> refuse(Reason.NEWER, "$at.paging.kind")
            }.also { p.end() }
        }
        o.end()
        checkPlaceholders(request, paging, local, playlists, "$at.request")
        return ReadCall(request, ListMap(list, fields, paging), details)
    }

    /** A call as it is written, to one of [hosts]. */
    private fun request(q: Fields, hosts: List<String>): CallTemplate {
        val at = q.where
        val method = when (q.text("method", 3..4)) { "GET" -> CallTemplate.Method.GET; "POST" -> CallTemplate.Method.POST; else -> refuse(Reason.VALUE, "$at.method") }
        val url = q.text("url", 1..4_000)
        val json = q.opt("json")
        if (json != null && json !is JsonObject && json !is JsonArray) refuse(Reason.VALUE, "$at.json")
        val form = if (q.opt("form") == null) null else q.part("form").let { f ->
            if (f.keys.size !in 1..40) refuse(Reason.VALUE, "$at.form")
            f.keys.associateWith { k -> if (k.length > 100 || Placeholder.any(k)) refuse(Reason.VALUE, "$at.form") else f.text(k, 0..4_000) }.also { f.end() }
        }
        if (method == CallTemplate.Method.GET && (json != null || form != null) || json != null && form != null) refuse(Reason.VALUE, at)
        q.end()
        // A placeholder in the name of the site would let an answer choose where the next call goes.
        checkAddress(Placeholder.outlined(url) ?: refuse(Reason.PLACEHOLDER, "$at.url"), hosts, "$at.url")
        if ('#' in url) refuse(Reason.ADDRESS, "$at.url")
        return CallTemplate(method, url, json, form).also { if (!Reads.only(it)) refuse(Reason.WRITES, at) }
    }

    /** The list itself, not its rows. */
    private fun list(o: Fields) = o.path("list", fromTop = true, many = true).also {
        if (it.steps.lastOrNull() == JsonPath.All) refuse(Reason.PATH, "${o.where}.list")
        if (!Reads.only(it)) refuse(Reason.WRITES, "${o.where}.list")
    }

    private fun fields(f: Fields, allowed: (RowField) -> Boolean): Map<RowField, JsonPath> = f.keys.associate { k ->
        val field = RowField.of(k)?.takeIf(allowed) ?: refuse(Reason.UNKNOWN_FIELD, f.where)
        val path = f.path(k, fromTop = false, many = field == RowField.ARTISTS)
        if (path == JsonPath.ROW && field != RowField.ID) refuse(Reason.PATH, "${f.where}.$k")
        field to path
    }.toSortedMap().toMap().also { f.end() }

    /** What a song is told by, wherever its fields come from: an artist or a length besides its title. */
    private fun checkSong(fields: Map<RowField, JsonPath>, where: String) {
        fun need(field: RowField) { if (field !in fields) refuse(Reason.MISSING, "$where.${field.key}") }
        need(RowField.ID)
        need(RowField.TITLE)
        val lengths = fields.keys.filter { it in LENGTHS }
        if (lengths.isEmpty()) need(RowField.ARTISTS)
        if (lengths.size > 1) refuse(Reason.VALUE, "$where.${lengths[1].key}")
    }

    private fun details(o: Fields, hosts: List<String>, local: Map<String, String>, playlists: ListMap?): Details {
        val at = o.where
        val fields = fields(o.part("fields")) { it in DETAILS }
        checkSong(fields, "$at.fields")
        if (fields[RowField.ID] == JsonPath.ROW) refuse(Reason.PATH, "$at.fields.id")
        val list = list(o)
        if (o.opt("request") == null) return Details(list, fields).also { o.end() }
        val request = request(o.part("request"), hosts)
        val batch = o.int("batch", 1..Details.MAX_BATCH)
        val join = if (o.opt("join") == null) Details.Join.COMMA else o.text("join", 1..10).let { j -> Details.Join.entries.firstOrNull { it.key == j } ?: refuse(Reason.VALUE, "$at.join") }
        if (join == Details.Join.REPEAT && !(Placeholder.repeats(request) && Placeholder.used(request.copy(url = ""))?.none { it.placeholder == Placeholder.Ids } == true)) refuse(Reason.VALUE, "$at.join")
        o.end()
        checkPlaceholders(request, null, local, playlists, "$at.request")
        return Details(list, fields, request, batch, join)
    }

    /** Every placeholder has something to put there, and what changes from a page or a playlist to the next is in the request. [paging]: null for the call of the [Details]. */
    private fun checkPlaceholders(q: CallTemplate, paging: Paging?, local: Map<String, String>, playlists: ListMap?, where: String) {
        val used = Placeholder.used(q) ?: refuse(Reason.PLACEHOLDER, where)
        for (u in used) {
            val fine = when (val p = u.placeholder) {
                Placeholder.Offset -> paging is Paging.Offset
                Placeholder.Page -> paging is Paging.Page
                // In the middle of a text, a first page without one would send half of it.
                Placeholder.Cursor -> paging is Paging.Cursor && (u.alone || paging.first != null)
                Placeholder.Ids -> paging == null
                is Placeholder.OfPlaylist -> playlists != null && p.field in playlists.fields
                is Placeholder.Me -> "me.${p.number}" in local
            }
            if (!fine) refuse(Reason.PLACEHOLDER, where)
        }
        val moves = when (paging) { null -> Placeholder.Ids; Paging.None -> null; is Paging.Offset -> Placeholder.Offset; is Paging.Page -> Placeholder.Page; is Paging.Cursor -> Placeholder.Cursor }
        if (moves != null && used.none { it.placeholder == moves }) refuse(Reason.PLACEHOLDER, where)
        if (paging != null && playlists != null && used.none { it.placeholder is Placeholder.OfPlaylist }) refuse(Reason.PLACEHOLDER, where)
    }

    private val PARAM = Regex("[A-Za-z0-9_.-]{1,64}")
    internal val LENGTHS = setOf(RowField.DURATION_MS, RowField.DURATION_SEC, RowField.DURATION_TEXT)
    /** What the songs behind the codes can give; the row's own code and what a later request needs are the first list's. */
    private val DETAILS = LENGTHS + setOf(RowField.ID, RowField.TITLE, RowField.ARTISTS, RowField.ALBUM, RowField.ISRC)

    /** The fields of one object, each asked for by name: what is left at the [end] is a field this format does not have. */
    private class Fields(e: JsonElement, val where: String) {
        private val o = e as? JsonObject ?: refuse(Reason.VALUE, where)
        private val asked = HashSet<String>()
        val keys: Set<String> get() = o.keys

        private fun at(key: String) = if (where.isEmpty()) key else "$where.$key"
        fun opt(key: String): JsonElement? { asked += key; return o[key] }
        private fun need(key: String): JsonElement = opt(key) ?: refuse(Reason.MISSING, at(key))
        fun part(key: String) = Fields(need(key), at(key))

        fun text(key: String, length: IntRange): String = text(need(key), at(key), length)
        private fun text(e: JsonElement, at: String, length: IntRange): String =
            (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.length in length && !PluginManifests.hasUnsafe(it) } ?: refuse(Reason.VALUE, at)

        fun texts(key: String, count: IntRange): List<String> {
            val l = need(key) as? JsonArray ?: refuse(Reason.VALUE, at(key))
            if (l.size !in count) refuse(Reason.VALUE, at(key))
            return l.mapIndexed { i, e -> text(e, "${at(key)}[$i]", 1..300) }.also { if (it.distinct().size != it.size) refuse(Reason.VALUE, at(key)) }
        }

        /** A whole number written as one: neither "50" nor 5e1 nor 50.0. */
        fun int(key: String, within: IntRange): Int =
            (need(key) as? JsonPrimitive)?.takeIf { !it.isString && INT.matches(it.content) }?.content?.toIntOrNull()?.takeIf { it in within } ?: refuse(Reason.VALUE, at(key))

        fun flag(key: String, default: Boolean): Boolean =
            opt(key)?.let { e -> (e as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: refuse(Reason.VALUE, at(key)) } ?: default

        /** [many]: `[*]` has a meaning there. */
        fun path(key: String, fromTop: Boolean, many: Boolean): JsonPath =
            JsonPath.parse(text(key, 1..400))?.takeIf { it.fromTop == fromTop && (many || JsonPath.All !in it.steps) } ?: refuse(Reason.PATH, at(key))

        /** The place alone: a field's name could say anything. */
        fun end() { if (o.keys.any { it !in asked }) refuse(Reason.UNKNOWN_FIELD, where) }

        private companion object { val INT = Regex("0|[1-9][0-9]{0,8}") }
    }

    private fun text(r: Recipe): String = buildJsonObject {
        put("format", Recipe.FORMAT)
        put("name", r.name)
        if (r.country.isNotEmpty()) put("country", r.country)
        put("site", buildJsonObject {
            put("start", r.site.start)
            put("hosts", texts(r.site.hosts.sorted()))
            if (r.site.desktop) put("desktop", true)
        })
        put("session", buildJsonObject {
            put("cookies", r.session.cookies)
            if (r.session.headers.isNotEmpty()) put("headers", texts(r.session.headers.sorted()))
        })
        put("pace", buildJsonObject { put("everyMs", r.pace.everyMs); put("maxCallsPerRun", r.pace.maxCallsPerRun) })
        put("read", buildJsonObject {
            put("playlists", call(r.playlists))
            put("tracks", call(r.tracks))
            r.liked?.let { put("liked", call(it)) }
        })
        put("write", JsonObject(emptyMap()))
        if (r.local.isNotEmpty()) put("local", buildJsonObject { r.local.toSortedMap().forEach { (k, v) -> put(k, v) } })
    }.toString()

    private fun texts(l: List<String>) = buildJsonArray { l.forEach { add(JsonPrimitive(it)) } }

    private fun request(q: CallTemplate) = buildJsonObject {
        put("method", q.method.name)
        put("url", q.url)
        q.json?.let { put("json", it) }
        q.form?.let { f -> put("form", buildJsonObject { f.forEach { (k, v) -> put(k, v) } }) }
    }

    private fun fields(f: Map<RowField, JsonPath>) = buildJsonObject { f.toSortedMap().forEach { (k, p) -> put(k.key, p.toString()) } }

    private fun call(c: ReadCall) = buildJsonObject {
        put("request", request(c.request))
        if (c.map.answer != AnswerKind.JSON) put("answer", c.map.answer.key)
        put("list", c.map.list.toString())
        put("fields", fields(c.map.fields))
        val p = c.map.paging
        if (p != Paging.None) put("paging", buildJsonObject {
            fun path(key: String, path: JsonPath?) { if (path != null) put(key, path.toString()) }
            when (p) {
                Paging.None -> Unit
                is Paging.Offset -> { put("kind", "offset"); put("size", p.size) }
                is Paging.Page -> { put("kind", "page"); if (p.first != 1) put("first", p.first); p.size?.let { put("size", it) } }
                is Paging.Cursor -> { put("kind", "cursor"); path("next", p.next); path("more", p.more); p.param?.let { put("param", it) }; p.first?.let { put("first", it) } }
            }
            path("total", p.total)
        })
        c.details?.let { d ->
            put("details", buildJsonObject {
                d.request?.let { put("request", request(it)); put("batch", d.batch); if (d.join != Details.Join.COMMA) put("join", d.join.key) }
                put("list", d.list.toString())
                put("fields", fields(d.fields))
            })
        }
    }
}
