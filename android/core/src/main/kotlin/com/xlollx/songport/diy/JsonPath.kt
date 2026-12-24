package com.xlollx.songport.diy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Where a value is in an answer: `$.data.items`, `node.artists[*].name`, `images[0]`. Names, `[*]` (all of a list) and
 * `[n]` (one of it), nothing else: no search, no condition, no expression. One that starts with `$` goes from the
 * top of the answer, the others from a row; `.` is the row itself.
 */
class JsonPath private constructor(val steps: List<Step>, val fromTop: Boolean) {
    sealed interface Step
    data class Name(val name: String) : Step
    data class At(val index: Int) : Step
    data object All : Step

    /** The values there, in order; empty where the answer has none, a null counts as none. */
    fun all(from: JsonElement): List<JsonElement> {
        var now = listOf(from)
        for (s in steps) {
            now = when (s) {
                is Name -> now.mapNotNull { (it as? JsonObject)?.get(s.name) }
                is At -> now.mapNotNull { (it as? JsonArray)?.getOrNull(s.index) }
                All -> now.flatMap { it as? JsonArray ?: emptyList() }
            }
            if (now.isEmpty()) return now
        }
        return now.filter { it !is JsonNull }
    }

    fun one(from: JsonElement): JsonElement? = all(from).firstOrNull()

    override fun toString(): String {
        if (this == ROW) return "."
        val out = StringBuilder(if (fromTop) "$" else "")
        for (s in steps) when (s) {
            is Name -> { if (out.isNotEmpty()) out.append('.'); out.append(s.name) }
            is At -> out.append('[').append(s.index).append(']')
            All -> out.append("[*]")
        }
        return out.toString()
    }

    override fun equals(other: Any?) = other is JsonPath && other.steps == steps && other.fromTop == fromTop
    override fun hashCode() = 31 * steps.hashCode() + fromTop.hashCode()

    companion object {
        /** The row itself: a list of codes has nothing else. */
        val ROW = JsonPath(emptyList(), fromTop = false)
        const val MAX_STEPS = 16
        private const val MAX_INDEX = 99
        private val name = Regex("[A-Za-z0-9_@-]{1,64}")
        private val token = Regex("""([A-Za-z0-9_@-]{1,64})|\[(\*|0|[1-9]\d?)]""")

        /** Whether a recipe can name a field called [key]: one with a dot or a space in it, it cannot. */
        fun names(key: String): Boolean = name.matches(key)

        /** From [steps]; null when a recipe cannot write them. */
        fun of(steps: List<Step>, fromTop: Boolean): JsonPath? =
            JsonPath(steps.toList(), fromTop).takeIf {
                steps.size <= MAX_STEPS && (fromTop || steps.firstOrNull() is Name) && steps.count { it == All } <= 2 &&
                    steps.all { s -> when (s) { is Name -> names(s.name); is At -> s.index in 0..MAX_INDEX; All -> true } }
            }

        /** As a recipe writes it; null when it is not one. */
        fun parse(text: String): JsonPath? {
            if (text.length > 400) return null
            if (text == ".") return ROW
            val fromTop = text.startsWith("$")
            var i = if (fromTop) 1 else 0
            val steps = ArrayList<Step>()
            while (i < text.length) {
                val dot = text[i] == '.'
                if (dot) i++
                val m = token.matchAt(text, i) ?: return null
                // A name after a dot, or first in a row's path; a bracket never after a dot.
                if (m.groups[1] != null != (dot || i == 0)) return null
                steps += m.groups[1]?.let { Name(it.value) } ?: if (m.groupValues[2] == "*") All else At(m.groupValues[2].toInt())
                i = m.range.last + 1
            }
            return of(steps, fromTop)?.takeIf { it.toString() == text }
        }
    }
}
