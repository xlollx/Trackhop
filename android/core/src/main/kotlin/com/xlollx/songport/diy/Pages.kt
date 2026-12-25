package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

/** The single values of an answer that are not in its long lists: where a next page's cursor and a total are. */
internal class Singles(root: JsonElement) {
    val all = LinkedHashMap<JsonPath, JsonPrimitive>()

    init { walk(root, emptyList(), 0) }

    private fun walk(e: JsonElement, at: List<JsonPath.Step>, depth: Int) {
        if (depth > 14 || all.size >= MOST) return
        when (e) {
            is JsonObject -> for ((k, v) in e) if (JsonPath.names(k)) walk(v, at + JsonPath.Name(k), depth + 1)
            is JsonArray -> if (e.size <= 12) e.take(6).forEachIndexed { i, v -> walk(v, at + JsonPath.At(i), depth + 1) }
            is JsonNull -> {}
            is JsonPrimitive -> if (e.content.length <= 6_000) JsonPath.of(at, true)?.let { all[it] = e }
        }
    }

    private companion object { const val MOST = 1_500 }
}

/** One page of a list as it was seen: what was asked, how many rows came, and their values. */
internal class PageSeen(val asked: Asked, val rows: Int, val list: JsonPath, val singles: Singles, val last: Map<JsonPath, String>, val first: String?)

/** How a list goes on. [put]: which value of the request is the place in the list. [base]: the page whose request is the one to write down. */
internal class Paged(val paging: Paging, val put: Map<String, String>, val base: Asked, val seen: Boolean, val problem: NotFound? = null, val varying: Set<String> = emptySet())

internal object Pages {
    private val offsetName = Regex("(?i)^(.*[_-])?(offset|start|skip|from|begin|startindex|start_index|firstresult|index|position|pos)$")
    private val pageName = Regex("(?i)^(.*[_-])?(page|p|pg|pageno|page_no|pagenum|page_num|pagenumber|page_number|pageindex|currentpage)$|^page$")
    private val sizeName = Regex("(?i)^(.*[_-])?(limit|count|size|pagesize|page_size|per_page|perpage|nb|num|n|first|rows|max|maxresults|length|take|pagelen)$")
    private val cursorWord = Regex("(?i)cursor|after|before|since|continuation|next|marker|token|page|offset|scroll|last|max_?id|min_?id|start|from")
    private val signName = Regex("(?i)(^|[_-])(sign|sig|signature|hmac|nonce|checksum|hash|digest|mac)$|^sig[_-]|signature")
    private val totalNo = Regex("(?i)page|limit|offset|like|fan|follow|play|listen|view|comment|share|duration|time|version|status|code|size|width|height|year|unread|favorite|favourite|id$")

    /** [pages] in the order they were asked for, all of one list. */
    fun of(pages: List<PageSeen>, wanted: Int?): Paged {
        // The same page asked twice says nothing.
        val seen = ArrayList<PageSeen>()
        for (p in pages) {
            // Begun again, with longer pages: a few rows for a corner of the page, then the list itself.
            if (seen.isNotEmpty() && p.first != null && p.first == seen[0].first && p.rows > seen[0].rows) seen.clear()
            if (seen.none { it.first != null && it.first == p.first }) seen += p
        }
        signed(seen)?.let { return Paged(Paging.None, emptyMap(), seen.last().asked, false, it) }
        if (seen.size < 2) return alone(seen[0], wanted)
        return followed(seen, wanted)?.let { p -> Paged(p.paging, p.put, p.base.with(seen[0].asked, sizeName), p.seen, p.problem, p.varying) } ?: Paged(Paging.None, emptyMap(), seen[0].asked, false, NotFound.PAGES)
    }

    /** A request that carries a new signature each time cannot be asked again by a recipe. */
    private fun signed(pages: List<PageSeen>): NotFound? {
        for (p in pages) {
            if (p.asked.body == Asked.Body.UNREADABLE) return NotFound.SIGNED
            if (p.asked.parts.values.any { signName.containsMatchIn(it.name) && !it.name.contains("sha256", true) && it.value.length >= 8 && it.value.any { c -> c.isDigit() } &&
                    (it.name.contains("signature", true) || it.name.equals("sign", true) || it.name.equals("sig", true) || pages.any { o -> o !== p && o.asked.parts[it.key]?.value.let { v -> v != null && v != it.value } }) }) return NotFound.SIGNED
        }
        return null
    }

    /** The names alone: `sign=`, `signature=` with a value like one. */
    fun isSigned(a: Asked): Boolean = a.parts.values.any { signName.containsMatchIn(it.name) && !it.name.contains("sha256", true) && it.value.length >= 8 && it.value.any { c -> c.isDigit() } }

    private fun followed(pages: List<PageSeen>, wanted: Int?): Paged? {
        val last = pages.last()
        val pairs = pages.zipWithNext()
        // What changes from one page to the next; a part only the later pages have changes too.
        val keys = last.asked.parts.keys.filter { k -> pairs.any { (a, b) -> a.asked.parts[k]?.value != b.asked.parts[k]?.value } }.toSet()
        if (keys.isEmpty()) return null
        val total = total(pages, wanted)

        address(pairs, keys)?.let { (path, key) ->
            val part = last.asked.parts.getValue(key)
            return Paged(Paging.Cursor(path, more(pages), total, param = part.name), mapOf(key to "{cursor}"), last.asked, true, varying = keys - key)
        }
        for (k in keys.sortedByDescending { offsetName.matches(last.asked.parts.getValue(it).name) }) {
            // From nothing (or 0) up by as many as the rows that came, each time.
            val steps = pairs.map { (a, b) -> val x = a.asked.parts[k]?.value.orEmpty().ifEmpty { "0" }.toLongOrNull(); val y = b.asked.parts[k]?.value?.toLongOrNull(); if (x == null || y == null) return@map null else Triple(y - x, a.rows, x) }
            if (steps.any { it == null }) continue
            val s = steps.filterNotNull()
            val size = s[0].first
            // The last step may be as long as the last rows that came, to a page with nothing on it.
            val steady = if (s.size > 1 && s.last().let { it.first == it.second.toLong() && it.first < size } && last.rows == 0) s.dropLast(1) else s
            if (size < 2 || steady.any { it.first != size } || s.any { it.second > size } || s[0].third != 0L) continue
            // Fewer rows than the step is a page with a hole in it; many fewer is another number altogether.
            if (steady.count { it.second >= size * 0.8 } < steady.size) continue
            if (others(keys - k, pages)) return null
            return Paged(Paging.Offset(size.toInt(), total), mapOf(k to "{offset}"), last.asked, true, varying = keys - k)
        }
        for (k in keys.sortedByDescending { cursorWord.containsMatchIn(last.asked.parts.getValue(it).name) }) {
            if (pageName.matches(last.asked.parts.getValue(k).name) && last.asked.parts.getValue(k).value.length < 5) continue
            val path = cursor(pairs, k) ?: continue
            if (others(keys - k, pages)) return null
            val first = pages[0].asked.parts[k]?.value?.takeIf { it.isNotEmpty() }
            return Paged(Paging.Cursor(path, more(pages), total, first = first), mapOf(k to "{cursor}"), last.asked, true, varying = keys - k)
        }
        for (k in keys.sortedByDescending { pageName.matches(last.asked.parts.getValue(it).name) || it.startsWith("P/") }) {
            val numbers = pages.map { it.asked.parts[k]?.value?.toIntOrNull() }
            val second = numbers[1] ?: continue
            val first = numbers[0] ?: second - 1
            if (first !in 0..1 || numbers.drop(1).withIndex().any { (i, n) -> n != first + 1 + i }) continue
            if (others(keys - k, pages)) return null
            val full = pages.dropLast(1).map { it.rows }.toSet().singleOrNull()
            return Paged(Paging.Page(first, full, total), mapOf(k to "{page}"), last.asked, true, varying = keys - k)
        }
        return null
    }

    /** Whether something else goes on with the pages (an `end` beside a `start`): a recipe has one place only. Clocks and random numbers do not count. */
    private fun others(keys: Set<String>, pages: List<PageSeen>): Boolean = keys.any { k ->
        val v = pages.map { it.asked.parts[k]?.value.orEmpty() }
        val n = v.map { it.toLongOrNull() }
        val name = pages.last().asked.parts[k]?.name.orEmpty()
        n.all { it != null && it in 1..999_999 } && n.toSet().size > 1 && (offsetName.matches(name) || pageName.matches(name) || sizeName.matches(name) || Regex("(?i)end|to|last|until").containsMatchIn(name)) && !sameAfterFirst(v)
    }

    private fun sameAfterFirst(v: List<String>) = v.size > 2 && v.drop(1).toSet().size == 1

    /** A whole address in the answer that is where the next page came from: its place, and the one parameter that goes on. */
    private fun address(pairs: List<Pair<PageSeen, PageSeen>>, keys: Set<String>): Pair<JsonPath, String>? {
        val (a, b) = pairs.first()
        for ((path, v) in a.singles.all) {
            if (!v.isString || v.content.length < 8 || '?' !in v.content && '/' !in v.content) continue
            val whole = resolved(a.asked.call.url, v.content) ?: continue
            val next = Asked(Captured("GET", whole))
            if (next.host != b.asked.host || next.parts.keys.none { it in keys }) continue
            if (next.parts.any { (k, p) -> b.asked.parts[k]?.value != p.value }) continue
            // Always at this place, on every page that had a next one.
            if (pairs.any { (x, y) -> resolved(x.asked.call.url, x.singles.all[path]?.content.orEmpty())?.let { Asked(Captured("GET", it)) }?.let { n -> n.parts.all { (k, p) -> y.asked.parts[k]?.value == p.value } } != true }) continue
            val moving = keys.filter { k -> k.startsWith("Q/") && '>' !in k && next.parts[k] != null && (pairs.size == 1 || pairs.drop(1).any { (x, y) -> x.asked.parts[k]?.value != y.asked.parts[k]?.value }) }
            val key = moving.singleOrNull() ?: moving.filter { cursorWord.containsMatchIn(b.asked.parts.getValue(it).name) || offsetName.matches(b.asked.parts.getValue(it).name) }.singleOrNull() ?: continue
            return path to key
        }
        return null
    }

    private fun resolved(base: String, next: String): String? = if (next.startsWith("http")) next else if (next.startsWith("/") || next.startsWith("?")) runCatching { URI(base.replace(Regex("[{}|\"<> ]"), "_")).resolve(next.replace(Regex("[{}|\"<> ]"), "_")).toString() }.getOrNull() else null

    /** Where in each answer the next request's value at [k] was. */
    private fun cursor(pairs: List<Pair<PageSeen, PageSeen>>, k: String): JsonPath? {
        val (a, b) = pairs.first()
        // Some pages may not have it at all (`offset`, from the third on).
        val name = b.asked.parts[k]?.name ?: return null
        val value = b.asked.parts[k]?.value.orEmpty()
        if (value.isEmpty()) return null
        val told = value.length >= 6 || cursorWord.containsMatchIn(name)
        if (!told) return null
        fun here(p: PageSeen, path: JsonPath, v: String) = p.singles.all[path]?.content?.let { it == v || Asked.dec(it) == v } == true
        a.singles.all.keys.filter { here(a, it, value) && pairs.all { (x, y) -> here(x, it, y.asked.parts[k]?.value.orEmpty()) } }
            .maxByOrNull { p -> val w = (p.steps.lastOrNull() as? JsonPath.Name)?.name.orEmpty(); (if (cursorWord.containsMatchIn(w)) 4 else 0) + (if (w.contains("next", true) || w.contains("end", true)) 2 else 0) }
            ?.let { return it }
        // The last row's own value, where every page but the last is as long as the others.
        val size = pairs.map { it.first.rows }.toSet().singleOrNull()?.takeIf { it in 1..100 } ?: return null
        val field = a.last.entries.firstOrNull { (f, v) -> v == value && pairs.all { (x, y) -> x.last[f] == y.asked.parts[k]?.value } }?.key ?: return null
        return JsonPath.of(a.list.steps + JsonPath.At(size - 1) + field.steps, true)
    }

    /** `hasNextPage`: true wherever a page followed. */
    private fun more(pages: List<PageSeen>): JsonPath? = pages[0].singles.all.entries.filter { (p, v) ->
        !v.isString && v.content == "true" && Regex("(?i)more|next").containsMatchIn((p.steps.lastOrNull() as? JsonPath.Name)?.name.orEmpty()) && pages.dropLast(1).all { it.singles.all[p]?.content == "true" }
    }.minByOrNull { (p, _) -> if (pages.last().singles.all[p]?.content == "false") 0 else 1 }?.key

    /** How many rows the site says there are: the same on every page, never fewer than those that came; the one that says exactly those first. */
    fun total(pages: List<PageSeen>, wanted: Int?): JsonPath? {
        val read = pages.sumOf { it.rows }
        val holder = pages[0].list.steps.dropLast(1)
        return pages[0].singles.all.entries.mapNotNull { (p, v) ->
            val n = v.content.takeIf { it.length < 9 }?.toIntOrNull() ?: return@mapNotNull null
            val name = (p.steps.lastOrNull() as? JsonPath.Name)?.name ?: return@mapNotNull null
            // A number inside the rows counts something of theirs.
            if (p.steps.size > pages[0].list.steps.size && p.steps.subList(0, pages[0].list.steps.size) == pages[0].list.steps) return@mapNotNull null
            if (n < read || n > 100_000 || Meaning.of(p).attribute != Meaning.Attribute.COUNT && Meaning.of(p).of != Meaning.Thing.SONG || totalNo.containsMatchIn(name)) return@mapNotNull null
            if (pages.any { it.singles.all[p]?.content != v.content }) return@mapNotNull null
            // What the page was asked for is no total.
            if (n != read && pages[0].asked.parts.values.any { it.value == v.content && sizeName.matches(it.name) }) return@mapNotNull null
            val near = p.steps.zip(holder).takeWhile { (a, b) -> a == b }.size
            p to (if (n == wanted) 8 else 0) + (if (n == read) 6 else 0) + minOf(near, 5) + (if (name.contains("total", true)) 3 else 0)
        }.maxByOrNull { it.second }?.first
    }

    /** One page only: the request's own names say how a longer list would go on. */
    private fun alone(p: PageSeen, wanted: Int?): Paged {
        val total = total(listOf(p), wanted)
        val parts = p.asked.parts.values
        val size = parts.firstOrNull { sizeName.matches(it.name) && it.value.toIntOrNull().let { n -> n != null && n in 2..5_000 && n >= p.rows } }?.value?.toInt()
        parts.firstOrNull { offsetName.matches(it.name) && it.value == "0" }?.let { if (size != null) return Paged(Paging.Offset(size, total), mapOf(it.key to "{offset}"), p.asked, false) }
        val next = p.singles.all.entries.firstOrNull { (k, v) -> v.isString && v.content.length >= 4 && Regex("(?i)^(next|next_?cursor|end_?cursor|cursor|next_?page_?token|continuation|after)$").matches((k.steps.lastOrNull() as? JsonPath.Name)?.name.orEmpty()) && !v.content.startsWith("http") }
        parts.firstOrNull { it.value.isEmpty() && cursorWord.containsMatchIn(it.name) }?.let { if (next != null) return Paged(Paging.Cursor(next.key, more = moreAny(p), total = total), mapOf(it.key to "{cursor}"), p.asked, false) }
        parts.firstOrNull { pageName.matches(it.name) && (it.value == "1" || it.value == "0") }?.let { return Paged(Paging.Page(it.value.toInt(), size, total), mapOf(it.key to "{page}"), p.asked, false) }
        return Paged(Paging.None, emptyMap(), p.asked, false)
    }

    private fun moreAny(p: PageSeen): JsonPath? = p.singles.all.entries.firstOrNull { (k, v) -> !v.isString && (v.content == "true" || v.content == "false") && Regex("(?i)has_?(more|next)").containsMatchIn((k.steps.lastOrNull() as? JsonPath.Name)?.name.orEmpty()) }?.key
}
