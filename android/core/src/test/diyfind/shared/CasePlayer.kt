package com.xlollx.songport.diycases

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.io.File

/**
 * Plays a case of the do-it-yourself connector's bench to the connector we wrote by hand: it answers only what the case has, and [check] says
 * what the connector read otherwise than the case's truth. One source for the tests of the three modules that have connectors.
 */
class CasePlayer(name: String, private val hostHeader: String, /** Parameters whose value is the session's or the moment's. */ private val any: Set<String> = emptySet()) {
    private val case = Json.parseToJsonElement(File("../core/src/test/resources/diyfind/cases/$name.json").let { if (it.exists()) it else File("src/test/resources/diyfind/cases/$name.json") }.readText()).jsonObject
    private val calls = case["calls"]!!.jsonArray.map { it.jsonObject }
    val opened = case["opened"]!!.jsonPrimitive.content
    /** What the connector asked and the case does not have. */
    val unknown = java.util.Collections.synchronizedList(ArrayList<String>())
    private val asked = java.util.Collections.synchronizedSet(HashSet<Int>())

    fun answer(r: RecordedRequest): MockResponse {
        val u = r.requestUrl!!
        val body = r.body.clone().readUtf8()
        val i = calls.indices.firstOrNull { i ->
            val c = calls[i]; val url = okhttp3.HttpUrl.Companion.run { c.s("url").toHttpUrl() }
            c.s("connector") == "true" && c.s("method") == r.method && url.host == r.getHeader(hostHeader) && url.encodedPath == u.encodedPath &&
                url.queryParameterNames.filter { it !in any } .toSet() == u.queryParameterNames.filter { it !in any }.toSet() && url.queryParameterNames.all { n -> n in any || url.queryParameterValues(n) == u.queryParameterValues(n) } && same(c["body"].takeIf { it !is JsonNull }?.jsonPrimitive?.content.orEmpty(), body)
        }
        if (i == null) { unknown += "${r.method} ${r.getHeader(hostHeader)}${u.encodedPath}?${u.encodedQuery} ${body.take(300)}"; return MockResponse().setResponseCode(404).setBody("{}") }
        asked += i
        return MockResponse().setHeader("Content-Type", calls[i].s("type")).setBody(calls[i].s("answer"))
    }

    private fun same(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return a == b
        fun read(t: String) = runCatching { Json.parseToJsonElement(t) }.getOrNull()
        val x = read(a) ?: return a == b; val y = read(b) ?: return false
        return within(x, y) && within(y, x)
    }
    /** What [a] says, [b] says too, but for what is the session's. */
    private fun within(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonObject && b is JsonObject -> a.all { (k, v) -> k in any || within(v, b[k] ?: JsonNull) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.zip(b).all { (x, y) -> within(x, y) }
        a is JsonPrimitive && b is JsonPrimitive -> a.content == b.content
        else -> a == b
    }

    class Read(val id: String, val title: String, val artists: List<String> = emptyList(), val ms: Long? = null, val count: Int? = null)

    /** Empty when the connector read just the case's truth. */
    fun check(playlists: List<Read>?, tracks: List<Read>): List<String> {
        val out = unknown.distinct().map { "asked for what the case does not have: $it" }.toMutableList()
        calls.indices.filter { calls[it].s("connector") == "true" && it !in asked }.forEach { out += "never asked for ${calls[it].s("url").take(160)} ${calls[it].s("body").take(100)}" }
        playlists?.let { compare("playlists", it, case["playlists"]!!.jsonArray, "name", out) }
        compare("songs", tracks, case["tracks"]!!.jsonArray, "title", out)
        return out
    }

    private fun compare(what: String, read: List<Read>, truth: JsonArray, title: String, out: MutableList<String>) {
        if (read.size != truth.size) { out += "$what: read ${read.size}, the case says ${truth.size}"; return }
        read.zip(truth.map { it.jsonObject }).forEachIndexed { i, (r, t) ->
            val said = when {
                t.s("id").isNotEmpty() && r.id != t.s("id") -> "id ${r.id}, not ${t.s("id")}"
                r.title != t.s(title) -> "'${r.title}', not '${t.s(title)}'"
                r.artists.isNotEmpty() && t["artists"]?.jsonArray?.let { a -> a.isNotEmpty() && a[0].jsonPrimitive.content !in r.artists.joinToString(" & ") } == true -> "by ${r.artists}, not ${t["artists"]}"
                r.ms != null && t.s("sec").toLongOrNull()?.let { Math.abs(it * 1000 - r.ms) > 1_500 } == true -> "${r.ms} ms, not ${t.s("sec")} s"
                r.count != null && r.count >= 0 && t.s("count").toIntOrNull()?.let { it != r.count } == true -> "${r.count} songs, not ${t.s("count")}"
                else -> null
            }
            if (said != null && out.size < 12) out += "$what $i: $said"
        }
    }

    private fun JsonObject.s(k: String) = this[k]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content.orEmpty()
}
