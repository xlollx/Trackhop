package kotlinx.serialization.json

import kotlinx.serialization.DeserializationStrategy

/** The library has this only on the JVM: the objects of an array one at a time, never the whole text in memory. */
fun <T> Json.decodeToSequence(input: java.io.InputStream, kind: DeserializationStrategy<T>, how: DecodeSequenceMode = DecodeSequenceMode.AUTO_DETECT): Sequence<T> = sequence {
    val r = input.buffered()
    fun next(): Int { while (true) { val b = r.read(); if (b != 0x20 && b != 0x0A && b != 0x0D && b != 0x09 && b != 0xEF && b != 0xBB && b != 0xBF) return b } }
    if (next() != '['.code) throw kotlinx.serialization.SerializationException("not an array")
    var b = next()
    while (b != ']'.code) {
        if (b < 0) throw kotlinx.serialization.SerializationException("the array is cut short")
        val one = java.io.ByteArrayOutputStream(); var deep = 0; var text = false; var after = false
        while (true) {
            if (b < 0) throw kotlinx.serialization.SerializationException("the array is cut short")
            one.write(b)
            val c = b.toChar()
            if (after) after = false else if (text) { if (c == '\\') after = true else if (c == '"') text = false }
            else if (c == '"') text = true else if (c == '{' || c == '[') deep++ else if (c == '}' || c == ']') deep--
            b = r.read()
            if (deep == 0 && !text && (b == ','.code || b == ']'.code || b < 0)) break
        }
        yield(decodeFromString(kind, one.toByteArray().decodeToString()))
        if (b == ','.code) b = next()
    }
}

/** On the JVM a piece at a time; here the whole text is in memory for as long as it takes. */
fun <T> Json.decodeFromStream(kind: DeserializationStrategy<T>, input: java.io.InputStream): T = decodeFromString(kind, input.readBytes().decodeToString())
fun <T> Json.encodeToStream(kind: kotlinx.serialization.SerializationStrategy<T>, value: T, to: java.io.OutputStream) = to.write(encodeToString(kind, value).encodeToByteArray())
