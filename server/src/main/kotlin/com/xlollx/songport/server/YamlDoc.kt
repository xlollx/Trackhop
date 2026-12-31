package com.xlollx.songport.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.api.lowlevel.Compose
import org.snakeyaml.engine.v2.common.ScalarStyle
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException
import org.snakeyaml.engine.v2.exceptions.YamlEngineException
import org.snakeyaml.engine.v2.nodes.MappingNode
import org.snakeyaml.engine.v2.nodes.Node
import org.snakeyaml.engine.v2.nodes.ScalarNode
import org.snakeyaml.engine.v2.nodes.SequenceNode
import java.util.Collections
import java.util.IdentityHashMap

/**
 * A YAML (or JSON) text read with the line of every part of it, so that what is wrong in a file a
 * person wrote can be said where it is ([Apply]). Only text, lists and maps: a value stays the text
 * that was written (the reader of a field knows whether it wants a number), nothing is ever made into
 * an object of the program, and anchors (&, *) are refused.
 */
internal object YamlDoc {
    /** A file larger than this is no set-up. */
    const val MAX = 1_000_000

    /** Something wrong in the file: its line from 1 (0: the whole file) and why, in plain words. */
    class Wrong(val line: Int, val why: String) : Exception(why)

    /** One part of the file. [json]: the same as the API would get it. */
    class Part(val line: Int, val text: String?, val items: List<Part>?, val fields: Map<String, Part>?) {
        /** The line each key is on, where its value may be further down. */
        var keys: Map<String, Int> = emptyMap()
        val empty: Boolean get() = text == null && items == null && fields == null
        val json: JsonElement by lazy {
            when {
                fields != null -> JsonObject(fields.mapValues { it.value.json })
                items != null -> JsonArray(items.map { it.json })
                else -> text?.let { JsonPrimitive(it) } ?: JsonNull
            }
        }
    }

    fun read(text: String): Part {
        if (text.length > MAX) throw Wrong(0, "The file is too large: at most ${MAX / 1000} KB.")
        val clean = text.removePrefix("\uFEFF")
        val root = try {
            Compose(LoadSettings.builder().setLabel("the file").setCodePointLimit(MAX * 2).build()).composeString(clean).orElse(null)
        } catch (e: MarkedYamlEngineException) {
            throw Wrong((e.problemMark.map { it.line }.orElse(-1)) + 1, "This is not YAML: ${e.problem ?: "it could not be read"}. Look at the spaces at the start of the line, and at quotes and brackets left open.")
        } catch (e: YamlEngineException) {
            throw Wrong(0, "This is not YAML: ${e.message}")
        } catch (e: StackOverflowError) {
            throw Wrong(0, "This is not a set-up: too many lists inside one another.")
        } ?: throw Wrong(0, "The file is empty.")
        return part(root, Collections.newSetFromMap(IdentityHashMap()), 0)
    }

    private fun line(n: Node) = n.startMark.map { it.line + 1 }.orElse(0)
    private val NOTHING = setOf("", "~", "null", "Null", "NULL")

    private fun part(n: Node, seen: MutableSet<Node>, depth: Int): Part {
        val at = line(n)
        if (depth > 20) throw Wrong(at, "Too many lists inside one another.")
        if (n !is ScalarNode && !seen.add(n) || n.anchor.isPresent) throw Wrong(at, "Anchors (& and *) are not read here: write the values again.")
        return when (n) {
            is ScalarNode -> Part(at, n.value.takeUnless { n.scalarStyle == ScalarStyle.PLAIN && it in NOTHING }, null, null)
            is SequenceNode -> Part(at, null, n.value.map { part(it, seen, depth + 1) }, null)
            is MappingNode -> {
                val fields = LinkedHashMap<String, Part>()
                val keys = HashMap<String, Int>()
                for (t in n.value) {
                    val k = (t.keyNode as? ScalarNode)?.value ?: throw Wrong(line(t.keyNode), "A name is needed before the colon.")
                    if (k in fields) throw Wrong(line(t.keyNode), "\"$k\" is here twice (the first is on line ${keys[k]}).")
                    keys[k] = line(t.keyNode)
                    fields[k] = part(t.valueNode, seen, depth + 1)
                }
                Part(at, null, null, fields).also { it.keys = keys }
            }
            else -> throw Wrong(at, "This is not read here.")
        }
    }

    // ------------------------------------------------------------------ writing

    /** [s] as YAML: bare when every reader takes it for the text it is, else in double quotes. */
    fun scalar(s: String): String {
        val bare = Regex("[A-Za-z][A-Za-z0-9_./-]*( [A-Za-z0-9_./-]+)*").matches(s) && s.lowercase() !in RESERVED
        return if (bare || Regex("[1-9][0-9]{0,8}|0").matches(s)) s else quoted(s)
    }

    private val RESERVED = setOf("true", "false", "yes", "no", "on", "off", "null", "y", "n")

    fun quoted(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\""); c == '\\' -> append("\\\\"); c == '\n' -> append("\\n"); c == '\t' -> append("\\t"); c == '\r' -> append("\\r")
            // Control characters, and those YAML reads as an end of line or does not print.
            c < ' ' || c in '\u007f'..'\u009f' || c == '\u2028' || c == '\u2029' || c == '\uFEFF' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }

    /** [e] as YAML lines, [indent] spaces in; short lists of plain values on one line. */
    fun write(out: StringBuilder, key: String?, e: JsonElement, indent: Int, dash: Boolean = false) {
        val lead = " ".repeat(indent) + if (dash) "- " else ""
        val head = lead + (key?.let { scalar(it) + ":" } ?: "")
        when (e) {
            is JsonNull -> out.append(head).append(if (key == null) "null" else " null").append('\n')
            // A yes or no is written as one; a text that reads like one is quoted.
            is JsonPrimitive -> out.append(head).append(if (key != null) " " else "").append(if (e.isString) scalar(e.content) else e.content).append('\n')
            is JsonArray -> if (e.all { it is JsonPrimitive }) out.append(head).append(if (key != null) " " else "").append(e.joinToString(", ", "[", "]") { flow(it as JsonPrimitive) }).append('\n')
                else { out.append(head).append('\n'); e.forEach { write(out, null, it, indent + 2, dash = true) } }
            is JsonObject -> when {
                e.isEmpty() -> out.append(head).append(if (key != null) " {}" else "{}").append('\n')
                key != null -> { out.append(head).append('\n'); e.forEach { (k, v) -> write(out, k, v, indent + 2) } }
                else -> e.entries.forEachIndexed { i, (k, v) -> if (i == 0 && dash) firstOfItem(out, k, v, indent) else write(out, k, v, indent + if (dash) 2 else 0) }
            }
        }
    }

    /** The first field of a list's item, on the line of its dash. */
    private fun firstOfItem(out: StringBuilder, k: String, v: JsonElement, indent: Int) {
        val at = out.length
        write(out, k, v, indent + 2)
        out.setCharAt(at + indent, '-')
    }

    private fun flow(p: JsonPrimitive) = if (!p.isString) p.content else scalar(p.content)
}
