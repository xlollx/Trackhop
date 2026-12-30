package com.xlollx.songport.diy

import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginNet
import com.xlollx.songport.plugins.StrictJson
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.UnknownHostException

/** One row of a list: the texts its fields gave, only those it has. */
class RecipeRow(val values: Map<RowField, List<String>>) {
    operator fun get(f: RowField): String? = values[f]?.firstOrNull()
}

/**
 * A list as far as the site gave it. [total]: how many rows it says there are, null where it does not. [unreadable]: rows that came
 * and could not be read (a song withdrawn, with nothing in its place). A page of another shape is no listing: it is an error.
 */
class RecipeListing(val rows: List<RecipeRow>, val total: Int?, val unreadable: Int) {
    /** How many the site has and this list lacks. */
    val missing: Int get() = maxOf(unreadable, (total ?: 0) - rows.size)
}

/**
 * The pace of one service and what happened to it: one call at a time, [RecipeLimits.EVERY_MS] apart, so many an hour; after three errors
 * in a row, or a page that asks for a person, it is left alone for an hour. The pause outlives a restart ([kv]); a new sign-in ends it ([mended]).
 */
class RecipePace(private val service: String, private val kv: KeyValues, private val clock: () -> Long, private val pause: suspend (Long) -> Unit) {
    private val turn = Mutex()
    private var last = Long.MIN_VALUE
    private val made = ArrayDeque<Long>()

    private class State(val errors: Int, val until: Long, val why: RecipeException.Kind?)

    private fun state(): State = kv[service]?.split('|')?.let { s ->
        State(s.getOrNull(0)?.toIntOrNull() ?: 0, s.getOrNull(1)?.toLongOrNull() ?: 0, s.getOrNull(2)?.let { k -> RecipeException.Kind.entries.firstOrNull { it.name == k } })
    } ?: State(0, 0, null)

    /** Until when it is left alone; 0 when it is not. A clock put back does not make it a longer one. */
    fun pausedUntil(): Long = state().until.takeIf { it > clock() && it <= clock() + RecipeLimits.PAUSE_MS } ?: 0

    /** What the last error was, until a call works. */
    fun lastError(): RecipeException.Kind? = state().why

    /** Taught or signed in again. */
    fun mended() { kv[service] = "" }

    /** Its turn, then [call]. [perHour]: how many calls an hour at most, those of an hour ago no longer counted. */
    suspend fun <T> call(everyMs: Long, perHour: Int, call: suspend () -> T): T = turn.withLock {
        val until = pausedUntil()
        if (until > 0) state().why.let { why ->
            throw RecipeException(why?.takeIf { it in LASTING } ?: RecipeException.Kind.PAUSED, "left alone for ${(until - clock() + 59_999) / 60_000} more minutes after its last errors")
        }
        while (made.isNotEmpty() && (made.first() <= clock() - HOUR || made.first() > clock())) made.removeFirst()
        if (made.size >= perHour) throw RecipeException(RecipeException.Kind.LIMIT, "$perHour calls in an hour")
        if (last != Long.MIN_VALUE) (last + everyMs - clock()).let { if (it in 1..everyMs) pause(it) }
        try { call() } finally { last = clock(); made.addLast(last) }
    }

    internal fun worked() { if (!kv[service].isNullOrEmpty()) kv[service] = "" }

    internal fun failed(kind: RecipeException.Kind) {
        val errors = state().errors + 1
        val stop = errors >= RecipeLimits.ERRORS_IN_A_ROW || kind == RecipeException.Kind.CHECK
        // After the pause, one more error is enough for another: a site that is still broken is not asked three times an hour.
        kv[service] = "${if (stop) RecipeLimits.ERRORS_IN_A_ROW - 1 else errors}|${if (stop) clock() + RecipeLimits.PAUSE_MS else 0}|$kind"
    }

    private companion object {
        const val HOUR = 60L * 60 * 1000
        /** Said again during the pause: what the user can do about it is the same. */
        val LASTING = setOf(RecipeException.Kind.SIGN_IN, RecipeException.Kind.CHECK, RecipeException.Kind.CHANGED)
    }
}

/**
 * Carries out a [Recipe], reading only. Whatever is not as the recipe says is an error, never a shorter list: a page of another shape, a list
 * that is not there, a next page that comes twice, more pages than are read. Songs that come as codes keep their list's order, and one whose code
 * leads to no song is counted among [RecipeListing.unreadable]. [log] says what was asked and what came of it, never where or what.
 */
class RecipeRunner(
    private val service: String,
    private val recipe: Recipe,
    private val transport: RecipeTransport,
    private val pace: RecipePace,
    private val log: (String) -> Unit = {},
    private val dns: Dns = Dns.SYSTEM,
) {
    private val hosts = recipe.site.hosts.toSet()

    suspend fun playlists(): RecipeListing = read(recipe.playlists, "the playlists", songs = false, emptyMap(), null)

    /** The songs of the playlist whose row had [playlist]; [count]: how many the site said it has, null where it did not. */
    suspend fun tracks(playlist: Map<RowField, String>, count: Int? = null): RecipeListing = read(recipe.tracks, "a playlist", songs = true, playlist, count)

    suspend fun liked(): RecipeListing = read(recipe.liked ?: throw RecipeException(RecipeException.Kind.CHANGED, "no liked songs in this recipe"), "the liked songs", songs = true, emptyMap(), null)

    /** The songs behind the codes, as [d] finds them: by code, null for one that came twice as two different songs. */
    private inner class Behind(val d: Details) {
        private val songs = HashMap<String, RecipeRow?>()

        /** A row that is not a whole song by itself. */
        fun lacks(r: RecipeRow) = r[RowField.TITLE] == null || RowField.ARTISTS in d.fields && r[RowField.ARTISTS] == null

        /** Takes the songs of [answer] in, those that were [asked] for (null: whatever is there); answers how many of the codes it had. */
        fun take(answer: JsonElement, at: String, asked: Set<String>?): Int {
            val found = d.list.all(answer)
            if (found.isEmpty() || found.any { it !is JsonArray }) changed(at, answer, "no songs where they were")
            val rows = found.flatMap { it as JsonArray }.mapNotNull { row(it, d.fields, RowField.TITLE) }
            var ours = 0
            for (r in rows) {
                val id = r[RowField.ID]!!
                if (asked != null && id !in asked) continue
                ours++
                songs[id] = if (id !in songs) r else songs[id]?.takeIf { it[RowField.TITLE] == r[RowField.TITLE] }
            }
            if (asked != null && ours == 0 && rows.isNotEmpty()) failed(RecipeException.Kind.CHANGED, "$at: other songs than those asked for")
            return ours
        }

        /** The other calls: the codes of [rows] that are no whole song, in batches; those that did not come are asked for once more. */
        suspend fun ask(request: CallTemplate, rows: List<RecipeRow>, name: String, playlist: Map<RowField, String>) {
            val codes = rows.filter(::lacks).mapTo(LinkedHashSet()) { it[RowField.ID]!! }
            // Known before the first call: a list that all the calls of an hour would not read.
            if ((codes.size + d.batch - 1) / d.batch > recipe.pace.maxCallsPerRun) failed(RecipeException.Kind.TOO_LONG, "$name: ${codes.size} songs, ${d.batch} at a time, are more calls than an hour has")
            var page = 0
            repeat(2) {
                for (batch in codes.filter { it !in songs }.chunked(d.batch)) {
                    val at = "$name, songs ${++page}"
                    val values = Placeholder.Values(playlist = playlist, local = recipe.local, ids = batch, join = d.join)
                    // None of these codes is a song any more: they are counted below like any that did not come.
                    val answer = ask(request, values, at, GONE) ?: continue
                    log("$at: 200, ${take(answer, at, batch.toSet())} of ${batch.size}")
                }
            }
        }

        /** [rows] in their own order, each with what it lacked; without those that are still no song. */
        fun whole(rows: List<RecipeRow>, name: String): List<RecipeRow> {
            val out = rows.map { r -> songs[r[RowField.ID]]?.let { RecipeRow(it.values + r.values) } ?: r }.filter { it[RowField.TITLE] != null }
            if (out.size < rows.size) log("$name: ${rows.size - out.size} songs of ${rows.size} came as a code alone")
            check(name, rows.size, out, d.fields, songs = true)
            return out
        }
    }

    private suspend fun read(what: ReadCall, name: String, songs: Boolean, playlist: Map<RowField, String>, count: Int?): RecipeListing {
        val behind = what.details?.let(::Behind)
        val named = if (!songs) RowField.NAME else if (behind == null) RowField.TITLE else null
        val paging = what.map.paging
        val out = ArrayList<RecipeRow>()
        val cursors = HashSet<String>()
        var unreadable = 0
        var total: Int? = null
        var cursor = (paging as? Paging.Cursor)?.first
        var before: List<RecipeRow> = emptyList()
        var longest = 0
        var pages = 0
        // The page before was short, so it may have been the last: the one asked for now is only there to see.
        var probe = false
        while (true) {
            if (pages >= RecipeLimits.PAGES) failed(RecipeException.Kind.TOO_LONG, "$name: more than ${RecipeLimits.PAGES} pages")
            val values = Placeholder.Values(
                offset = if (paging is Paging.Offset) pages * paging.size else 0, page = if (paging is Paging.Page) paging.first + pages else 0,
                cursor = cursor, playlist = playlist, local = recipe.local,
            )
            val at = "$name, page ${pages + 1}"
            val past = when { probe -> PAST; pages > 0 && total == null && paging !is Paging.Cursor -> PAST_FULL; else -> emptySet() }
            val answer = ask(what.request, values, at, past) ?: break
            pages++
            val said = whole(paging.total?.one(answer))
            // A list that grows while it is read, or a count that comes on some pages only: the largest one said.
            if (said != null) total = maxOf(said, total ?: 0)
            val found = what.map.list.all(answer)
            if (found.isEmpty() && probe) break
            if (found.isEmpty() && (total ?: count) != 0 || found.any { it !is JsonArray }) changed(at, answer, "no list where it was")
            val rows = found.flatMap { it as JsonArray }
            if (paging.total != null && total == null && rows.isNotEmpty()) changed(at, answer, "no total where it was")
            val good = rows.mapNotNull { row(it, what.map.fields, named) }
            check(at, rows.size, good, what.map.fields, songs && behind == null)
            if (behind != null && behind.d.request == null && good.any(behind::lacks)) behind.take(answer, at, null)
            if (paging !is Paging.Cursor && good.isNotEmpty() && good.map { it.values } == before.map { it.values }) {
                // A site with no more says its last page once more. After a full one, it is a next page that never comes.
                if (!probe) failed(RecipeException.Kind.CHANGED, "$at: the same page twice")
                break
            }
            log("$at: 200, ${rows.size} rows" + if (rows.size > good.size) ", ${rows.size - good.size} of them not readable" else "")
            out += good
            unreadable += rows.size - good.size
            if (out.size > RecipeLimits.ROWS) failed(RecipeException.Kind.TOO_LONG, "$name: more than ${RecipeLimits.ROWS} rows")
            before = good
            longest = maxOf(longest, rows.size)
            when (paging) {
                Paging.None -> break
                is Paging.Cursor -> {
                    val more = paging.more?.let { p -> (p.one(answer) as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: changed(at, answer, "no word of a next page where it was") }
                    if (more == false) break
                    val next = (paging.next.one(answer) as? JsonPrimitive)?.content?.let { n -> if (paging.param == null) n else Placeholder.parameter(n, paging.param) }?.takeIf { it.isNotEmpty() }
                    if (next == null) { if (more == true) changed(at, answer, "a next page that is not said"); break }
                    if (next.length > 4_000 || !cursors.add(next)) failed(RecipeException.Kind.CHANGED, "$at: the same next page twice")
                    cursor = next
                }
                is Paging.Offset, is Paging.Page -> {
                    if (rows.isEmpty()) break
                    val seen = out.size + unreadable
                    // The site's own total, to the row. One smaller than what came, or than the playlist's own count, is the count of something else and ends nothing.
                    if (seen == total && (count ?: 0) <= seen) break
                    val size = if (paging is Paging.Offset) paging.size else (paging as Paging.Page).size
                    val counted = whole(total, count)?.let { seen >= it } == true
                    // A page short of its size ends a list, but a site may leave rows out of any page: with no count to tell, one more is asked for.
                    probe = if (size != null) rows.size < size else rows.size < longest || counted
                    if (probe && counted) break
                }
            }
        }
        if (behind?.d?.request != null) behind.ask(behind.d.request, out, name, playlist)
        val all = behind?.whole(out, name) ?: out
        pace.worked()
        val whole = whole(total, count)
        if (whole != null && whole > all.size) log("$name: ${all.size} rows read of the $whole the site counts")
        return RecipeListing(all, whole, unreadable + out.size - all.size)
    }

    /** How many there are, by the list's own answer and by its row among the playlists: the larger one, so that neither hides a page that did not come. */
    private fun whole(total: Int?, count: Int?): Int? = if (total == null) count else maxOf(total, count ?: 0)

    /** A list longer than is read is no error of the site: it stops this list alone. */
    private fun failed(kind: RecipeException.Kind, what: String): Nothing { if (kind != RecipeException.Kind.TOO_LONG) pace.failed(kind); log(what); throw RecipeException(kind, what) }

    private fun changed(at: String, answer: JsonElement, what: String): Nothing {
        // GraphQL says no with a 200, and in words.
        val errors = ((answer as? JsonObject)?.get("errors") as? JsonArray)?.toString().orEmpty()
        if (errors.isNotEmpty() && SIGN_IN.containsMatchIn(errors)) failed(RecipeException.Kind.SIGN_IN, "$at: the site asks to sign in")
        failed(RecipeException.Kind.CHANGED, "$at: $what")
    }

    /** One page's answer; null when the site says, with one of the codes [past], that there is no such page. */
    private suspend fun ask(request: CallTemplate, values: Placeholder.Values, at: String, past: Set<Int>): JsonElement? {
        val url = Placeholder.url(request.url, values)
        val host = url.toHttpUrlOrNull()?.host
        if (host == null || host !in hosts || !url.startsWith("https://$host")) failed(RecipeException.Kind.ADDRESS, "$at: a call to a host that is not the recipe's")
        val body = request.json?.let { Placeholder.json(it, values).toString() }
            ?: request.form?.let { f -> Placeholder.form(f, values).entries.joinToString("&") { (k, v) -> Placeholder.encoded(k) + "=" + Placeholder.encoded(v) } }
        // Looked at as it leaves: what a row of the site's put into the text of a query may have made another call of it.
        if (!Reads.only(request.method.name, url, body, request.json != null)) failed(RecipeException.Kind.CHANGED, "$at: a call that may change something")
        val call = RecipeCall(
            service, hosts, request.method.name, url, body, if (request.json != null) "application/json" else if (request.form != null) "application/x-www-form-urlencoded" else null,
            recipe.session.cookies, recipe.session.headers, recipe.site.desktop, start = recipe.site.start,
        )
        val a = try {
            pace.call(recipe.pace.everyMs, recipe.pace.maxCallsPerRun) {
                publicOnly(host)
                transport.send(call)
            }
        } catch (e: RecipeException) {
            // Its own pause and limits are no errors of the site.
            if (e.kind !in setOf(RecipeException.Kind.PAUSED, RecipeException.Kind.LIMIT, RecipeException.Kind.TOO_LONG) && pace.pausedUntil() == 0L) pace.failed(e.kind)
            log("$at: ${e.message}")
            throw e
        }
        fun no(kind: RecipeException.Kind, what: String): Nothing { if (kind != RecipeException.Kind.TOO_LONG) pace.failed(kind); log("$at: $what"); throw RecipeException(kind, "$at: $what", a.code) }
        // Second look, whatever the transport did: an answer from elsewhere is not this site's.
        if (a.url.toHttpUrlOrNull()?.host !in hosts) no(RecipeException.Kind.SIGN_IN, "sent to another site")
        val text = data(a.text)
        val json = text.startsWith("{") || text.startsWith("[")
        val page = if (json && a.code in 200..299) "" else text.take(200_000)
        // Before the guards: a sign-in page may well have a CAPTCHA of its own.
        if (!a.checks && PASSWORD.containsMatchIn(page)) no(RecipeException.Kind.SIGN_IN, "a page to sign in (HTTP ${a.code})")
        if (a.checks || CHECK.containsMatchIn(page)) no(RecipeException.Kind.CHECK, "the site asks for a person (HTTP ${a.code})")
        if (a.code in past) { log("$at: ${a.code}, nothing there"); return null }
        when (a.code) {
            in 200..299 -> Unit
            401, 403, in 300..399 -> no(RecipeException.Kind.SIGN_IN, "HTTP ${a.code}")
            400, 404, 405, 406, 409, 410, 415, 416, 422 -> no(RecipeException.Kind.CHANGED, "HTTP ${a.code}")
            else -> no(RecipeException.Kind.REFUSED, "HTTP ${a.code}")
        }
        if (!json) no(RecipeException.Kind.CHANGED, "a page in place of data")
        if (text.length > call.maxBytes) no(RecipeException.Kind.TOO_LONG, "an answer of more than ${call.maxBytes / 1024} KB")
        val parsed = try { withContext(Dispatchers.Default) { StrictJson.answer(text) } } catch (_: StrictJson.Invalid) { no(RecipeException.Kind.CHANGED, "data that cannot be read") }
        return parsed
    }

    /** A name of the recipe that leads home is refused before anything is sent, on every platform: a browser would not say. */
    private suspend fun publicOnly(host: String) {
        val all = withContext(Dispatchers.IO) { try { dns.lookup(host) } catch (_: UnknownHostException) { emptyList() } }
        if (all.any { !PluginNet.isPublicAddress(it) }) throw RecipeException(RecipeException.Kind.ADDRESS, "a name that leads to a private or local address")
    }

    /**
     * Rows that cannot be read are counted, and hold back what would be removed for them; a page where most of them cannot, or where no row has
     * what every row had, is a page that changed.
     */
    private fun check(at: String, rows: Int, good: List<RecipeRow>, fields: Map<RowField, JsonPath>, songs: Boolean) {
        val lost = rows - good.size
        if (lost > maxOf(2, rows / 2) || rows > 2 && good.isEmpty()) failed(RecipeException.Kind.CHANGED, "$at: $lost of $rows rows are not what they were")
        if (songs && good.size > 2 && RowField.ARTISTS in fields && good.none { it[RowField.ARTISTS] != null }) failed(RecipeException.Kind.CHANGED, "$at: no row has its artist where it was")
    }

    /** [e] as the recipe says, or null: no id, or nothing at [named] to call it by. */
    private fun row(e: JsonElement, fields: Map<RowField, JsonPath>, named: RowField?): RecipeRow? {
        if (e !is JsonObject && fields[RowField.ID] != JsonPath.ROW) return null
        val v = fields.mapValues { (f, p) -> p.all(e).mapNotNull { if (f in CODES) code(it) else text(it) }.take(if (f == RowField.ARTISTS) 20 else 1) }.filterValues { it.isNotEmpty() }
        return RecipeRow(v).takeIf { (named == null || it[named] != null) && it[RowField.ID]?.let { id -> !MusicProvider.isLibrary(id) } == true }
    }

    internal companion object {
        /** What sites answer for a page after the last: any of these where a short page came before, the plain ones after a full page. */
        private val PAST = setOf(204, 400, 404, 410, 416, 422)
        private val PAST_FULL = setOf(204, 404, 416)
        /** For songs asked by their codes: there are none of these. */
        private val GONE = setOf(204, 404, 410)
        /** Sent back as they are: never cleaned, which would make another one of them. */
        private val CODES = setOf(RowField.ID, RowField.ENTRY, RowField.X1, RowField.X2, RowField.X3)
        private val WHOLE = Regex("[0-9]{1,9}")
        /** The guards of the sites, in their own words and by the names of their files. */
        private val CHECK = Regex("""captcha|/cdn-cgi/challenge-platform|cf-challenge|cf_chl_|<title>\s*just a moment|challenges\.cloudflare\.com|datadome|_incapsula_|perimeterx|px-block|verify(?:ing)? (?:that )?you are (?:a )?human|are you a robot|unusual traffic""", RegexOption.IGNORE_CASE)
        private val PASSWORD = Regex("""<input[^>]{0,300}type\s*=\s*["']?password""", RegexOption.IGNORE_CASE)
        private val SIGN_IN = Regex("""unauthenticated|unauthori[sz]ed|not (?:logged|signed) ?in|log ?in required|authentication|token (?:has )?expired|expired token|session expired""", RegexOption.IGNORE_CASE)

        /** What some sites put before their data, so that no other page can run it as a script. */
        private val GUARD = Regex("""^(?:\)\]\}'?,?|for\s*\(;;\);|while\s*\(1\);)\s*""")
        /** Data given as a call of one of the page's own functions, sometimes after an empty comment. */
        private val CALLED = Regex("""^(?:/\*\*/)?\s*(?:typeof [\w$.]{1,100} === 'function' && )?[A-Za-z_$][\w$.]{0,99}\(\s*(?=[\[{])""")

        /** [answer] without what stands around its data. Nothing of it is ever run. */
        internal fun data(answer: String): String {
            val t = answer.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            if (t.startsWith("{") || t.startsWith("[")) return t
            GUARD.find(t)?.let { return t.substring(it.range.last + 1) }
            val call = CALLED.find(t) ?: return t
            return t.substring(call.range.last + 1).trimEnd().removeSuffix(";").trimEnd().removeSuffix(")")
        }

        private val ENTITY = Regex("""&(?:#(\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos|nbsp));""")
        private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

        /** Once, never again on what comes out: a title is a text, not a page. */
        private fun entities(t: String): String = if ('&' !in t) t else ENTITY.replace(t) { m ->
            val (dec, hex, name) = m.destructured
            NAMED[name] ?: (dec.toIntOrNull() ?: hex.toIntOrNull(16))?.takeIf { it in 0x20..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) } ?: m.value
        }

        /** A text or a number as it is written; null for anything else. */
        private fun code(e: JsonElement): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull && (it.isString || it.booleanOrNull == null) }?.content
            ?.takeIf { it.length in 1..500 && it.isNotBlank() && !PluginManifests.hasUnsafe(it) }

        private fun text(e: JsonElement): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull && (it.isString || it.booleanOrNull == null) }?.content
            ?.let { t -> PluginManifests.clean(entities(t)) { it == 0x200C || it == 0x200D }.trim().take(500).trim() }?.takeIf { it.isNotEmpty() }

        /** A count: a whole number, written as one or as a text. */
        private fun whole(e: JsonElement?): Int? = count((e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content)
        fun count(said: String?): Int? = said?.takeIf(WHOLE::matches)?.toInt()
    }
}
