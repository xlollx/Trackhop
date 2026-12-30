@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
package com.xlollx.songport.server

import com.xlollx.songport.data.ConfigBackup
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A settings file somebody else wrote: whatever is in its fields is a text on every page, never a tag, a script or an address that runs one. */
class FileTextTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Fields left out in the round: a radio sync has no page of matches, an archive no removals. */
    private var without = emptySet<String>()

    /** A value of [d] with [text] in every field that takes a text, one entry in every list and map. */
    private fun full(d: SerialDescriptor, text: String, name: String = "", depth: Int = 0): JsonElement = when (val k = d.kind) {
        PrimitiveKind.STRING -> JsonPrimitive(when (name) { "at" -> "09:00"; "format" -> "trackhop-config"; else -> text })
        PrimitiveKind.BOOLEAN -> JsonPrimitive(name == "enabled" || name !in without && depth > 2)
        PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> JsonPrimitive(0.5)
        PrimitiveKind.LONG -> JsonPrimitive(if ("poch" in name || "At" in name) 1_798_200_000_000L else 1L)
        is PrimitiveKind -> JsonPrimitive(1)
        SerialKind.ENUM -> JsonPrimitive(d.getElementName(0))
        StructureKind.LIST -> if (depth > 9) JsonArray(emptyList()) else JsonArray(List(if (name == "reviewTracks" || name == "unmatchedTracks") 2 else 1) { full(d.getElementDescriptor(0), text, name, depth + 1) })
        StructureKind.MAP -> if (depth > 9) JsonObject(emptyMap()) else JsonObject(mapOf((full(d.getElementDescriptor(0), text, "", depth + 1) as JsonPrimitive).content to full(d.getElementDescriptor(1), text, name, depth + 1)))
        StructureKind.CLASS, StructureKind.OBJECT -> if (name in without) JsonNull else if (d.isInline) full(d.getElementDescriptor(0), text, name, depth) else
            JsonObject((0 until d.elementsCount).associate { d.getElementName(it) to full(d.getElementDescriptor(it), text, d.getElementName(it), depth + 1) })
        else -> JsonNull.also { println("no value for $name ($k)") }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun look(text: String, bad: Regex): String = listOf(emptySet(), setOf("radio", "shazam", "archive", "partial", "stopped", "sourceEmpty", "noTarget"), setOf("radio", "shazam", "error", "mirrorRemovals")).joinToString("") { without = it; round(text, bad) }

    private fun round(text: String, bad: Regex): String {
        val serializer = ConfigBackup.Snapshot.serializer().descriptor
        var file = full(serializer, text).jsonObject.let { JsonObject(it + ("version" to JsonPrimitive(1)) + ("plugins" to JsonNull)) }
        val format = Json.parseToJsonElement(PhoneFixture(tmp.newFolder()).use { ConfigBackup.export(it.env, "test") }).jsonObject["format"]!!
        file = JsonObject(file + ("format" to format))
        val wrong = LinkedHashMap<String, String>()
        PhoneFixture(tmp.newFolder()).use { f ->
            val s = ConfigBackup.read(file.toString())
            assertTrue(s.jobs.size == 1 && s.reports.size == 1 && s.wrapped.size == 1)
            println("import: " + runCatching { ConfigBackup.import(f.env, s) })
            // Sync's own services stay reachable, with the file's sync beside them.
            val id = java.net.URLEncoder.encode(s.jobs[0].id, "UTF-8").replace("+", "%20")
            val run = java.net.URLEncoder.encode(s.reports[0].id, "UTF-8").replace("+", "%20")
            val own = f.pages()
            val pages = (own + own.filter { "/syncs/road" in it }.map { it.replace("/r1", "/$run").replace("/syncs/road", "/syncs/$id") } + listOf("matches", "removals", "preview", "copies", "radio", "review/$run", "review/$run/why?track=${enc(text)}", "review/$run/search?track=${enc(text)}").map { "/syncs/$id/$it" }).distinct()
            println("${pages.size} pages, with it: " + pages.count { "zq" in f.get(it).body() })
            for (at in pages) { val html = f.get(at).body(); bad.findAll(html).forEach { m -> wrong.putIfAbsent(html.substring((m.range.first - 90).coerceAtLeast(0), (m.range.last + 12).coerceAtMost(html.length)), at) } }
        }
        return wrong.entries.joinToString("\n") { (w, at) -> "$at: $w" }
    }

    @Test fun aTag() = assertEquals("", look("a\"'<zq>&y", Regex("<zq|(?<!\\\\)\"'(?:<|&lt;|.x3c|.u003c)zq")))

    /** In a button's question: the backslash before the quote must not free it. */
    @Test fun aQuestion() = assertEquals("", look("a\\');zq(", Regex("\\bon\\w+=\"[^\"]*[^\\\\\"](?:\\\\\\\\)+(?:&#39;|')\\);zq")))

    @Test fun anAddress() = assertEquals("", look("javascript:zq()", Regex("(?:href|src|action|formaction)=\"?\\s*javascript:zq|url\\(\\W{0,3}javascript")))
}
