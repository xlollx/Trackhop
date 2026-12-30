package com.xlollx.songport.server

import java.nio.charset.StandardCharsets

/** The small part of multipart/form-data the pages use: text fields and uploaded files. */
object Multipart {
    class File(val name: String, val bytes: ByteArray)
    class Parts(val fields: Map<String, String>, val files: Map<String, File>)

    fun parse(contentType: String, body: ByteArray): Parts {
        val boundary = contentType.substringAfter("boundary=", "").trim().trim('"').ifEmpty { return Parts(emptyMap(), emptyMap()) }
        // ISO-8859-1 maps every byte to one char and back: splitting the text splits the bytes.
        val text = String(body, StandardCharsets.ISO_8859_1)
        val fields = HashMap<String, String>()
        val files = HashMap<String, File>()
        for (raw in text.split("--$boundary")) {
            val part = raw.removePrefix("\r\n")
            if (part.isBlank() || part.startsWith("--")) continue
            val headerEnd = part.indexOf("\r\n\r\n").takeIf { it >= 0 } ?: continue
            val headers = part.substring(0, headerEnd)
            val content = part.substring(headerEnd + 4).removeSuffix("\r\n")
            val disposition = headers.lineSequence().firstOrNull { it.startsWith("Content-Disposition", ignoreCase = true) } ?: continue
            val name = attr(disposition, "name") ?: continue
            val fileName = attr(disposition, "filename")
            val bytes = content.toByteArray(StandardCharsets.ISO_8859_1)
            if (fileName != null) {
                if (bytes.isNotEmpty()) files[name] = File(String(fileName.toByteArray(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8), bytes)
            } else fields[name] = String(bytes, StandardCharsets.UTF_8)
        }
        return Parts(fields, files)
    }

    private fun attr(header: String, key: String): String? =
        Regex("""(?:^|;)\s*$key="([^"]*)"""").find(header)?.groupValues?.get(1)
}

/**
 * A multipart form read straight from the request onto disk (#67): a file part goes to a file in
 * [dir] as it arrives, so its size costs disk, not memory. Fields stay small: [MAX_FIELD] for all of them together.
 */
object MultipartToDisk {
    class DiskFile(val name: String, val file: java.io.File)
    /** [empty]: the names of the files that were chosen and have nothing in them. */
    class Parts(val fields: Map<String, String>, val files: Map<String, DiskFile>, val empty: Map<String, String> = emptyMap())
    class TooLarge : Exception("too large")
    class Incomplete : Exception("the upload was cut short")

    const val MAX_FIELD = 1_000_000

    fun read(contentType: String, input: java.io.InputStream, dir: java.io.File, maxBytes: Long): Parts {
        val boundary = contentType.substringAfter("boundary=", "").substringBefore(';').trim().trim('"')
        require(boundary.isNotEmpty()) { "no boundary" }
        val inp = java.io.BufferedInputStream(input, 64 * 1024)
        val fields = HashMap<String, String>()
        val files = HashMap<String, DiskFile>()
        val empty = HashMap<String, String>()
        val first = "--$boundary"
        // The preamble, up to the first boundary line.
        while (true) {
            val line = readLine(inp) ?: return Parts(fields, files, empty)
            if (line == first) break
        }
        val delimiter = "\r\n--$boundary".toByteArray(StandardCharsets.ISO_8859_1)
        val fail = failure(delimiter)
        var budget = maxBytes
        // All text fields together, not each: many small fields cannot add up past MAX_FIELD.
        var fieldBytes = 0L
        try {
            while (true) {
                val headers = ArrayList<String>()
                while (true) {
                    val line = readLine(inp) ?: return Parts(fields, files, empty)
                    if (line.isEmpty()) break
                    if (headers.size < 20) headers += line
                }
                val disposition = headers.firstOrNull { it.startsWith("Content-Disposition", ignoreCase = true) }.orEmpty()
                val name = attr(disposition, "name")
                val fileName = attr(disposition, "filename")
                val found: Boolean
                if (name != null && fileName != null) {
                    dir.mkdirs()
                    val f = java.io.File.createTempFile("upload-", ".part", dir)
                    val counted = Limited(java.io.BufferedOutputStream(java.io.FileOutputStream(f), 64 * 1024), budget)
                    found = try { counted.use { copyUntil(inp, delimiter, fail, it) } } catch (e: Exception) { f.delete(); throw e }
                    budget -= counted.written
                    // The request ended inside the file: the upload was cut short, nothing of it is used.
                    if (!found) { f.delete(); throw Incomplete() }
                    val called = String(fileName.toByteArray(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8)
                    if (f.length() > 0) files[name] = DiskFile(called, f) else { f.delete(); if (called.isNotBlank()) empty[name] = called }
                } else {
                    val buf = Limited(java.io.ByteArrayOutputStream(), MAX_FIELD - fieldBytes)
                    found = copyUntil(inp, delimiter, fail, buf)
                    fieldBytes += buf.written
                    if (name != null) fields[name] = String((buf.out as java.io.ByteArrayOutputStream).toByteArray(), StandardCharsets.UTF_8)
                }
                if (!found) return Parts(fields, files, empty)
                // After a boundary: "--" closes the form, a line break opens the next part.
                val a = inp.read(); val b = inp.read()
                if (a == '-'.code && b == '-'.code) return Parts(fields, files, empty)
            }
        } catch (e: Exception) {
            files.values.forEach { it.file.delete() }
            throw e
        }
    }

    /**
     * The first file of the form as a stream, straight from the request: nothing of it is kept here, on disk or in
     * memory. Null when the form has none. Reading ends where the file does, and fails ([Incomplete]) when the
     * upload was cut before that.
     */
    fun firstFile(contentType: String, input: java.io.InputStream): java.io.InputStream? {
        val boundary = contentType.substringAfter("boundary=", "").substringBefore(';').trim().trim('"')
        if (boundary.isEmpty()) return null
        val inp = java.io.BufferedInputStream(input, 64 * 1024)
        while (readLine(inp) != "--$boundary") if (ended(inp)) return null
        val delimiter = "\r\n--$boundary".toByteArray(StandardCharsets.ISO_8859_1)
        val fail = failure(delimiter)
        while (true) {
            var file = false
            while (true) {
                val line = readLine(inp) ?: return null
                if (line.isEmpty()) break
                if (line.startsWith("Content-Disposition", ignoreCase = true) && attr(line, "filename") != null) file = true
            }
            if (file) return UpTo(inp, delimiter, fail)
            if (!copyUntil(inp, delimiter, fail, Limited(java.io.OutputStream.nullOutputStream(), MAX_FIELD.toLong()))) return null
            if (readLine(inp)?.startsWith("--") != false) return null
        }
    }

    private fun ended(inp: java.io.BufferedInputStream): Boolean { inp.mark(1); return (inp.read() < 0).also { if (!it) inp.reset() } }

    /** [inp] up to [d], which is not given. */
    private class UpTo(private val inp: java.io.InputStream, private val d: ByteArray, private val fail: IntArray) : java.io.InputStream() {
        private val out = java.io.ByteArrayOutputStream(80 * 1024); private var ready = ByteArray(0); private var at = 0
        private var k = 0; private var done = false
        private fun fill(): Boolean {
            out.reset()
            while (!done && out.size() < 64 * 1024) {
                val c = inp.read()
                if (c < 0) throw Incomplete()
                val b = c.toByte()
                while (k > 0 && b != d[k]) { val nk = fail[k - 1]; out.write(d, 0, k - nk); k = nk }
                if (b == d[k]) { if (++k == d.size) done = true } else out.write(c)
            }
            ready = out.toByteArray(); at = 0
            return ready.isNotEmpty()
        }
        override fun read(): Int = if (at < ready.size || fill()) ready[at++].toInt() and 255 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (at >= ready.size && !fill()) return -1
            val n = minOf(len, ready.size - at); System.arraycopy(ready, at, b, off, n); at += n
            return n
        }
    }

    private class Limited(val out: java.io.OutputStream, private val max: Long) : java.io.OutputStream() {
        var written = 0L
        override fun write(b: Int) { if (++written > max) throw TooLarge(); out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { written += len; if (written > max) throw TooLarge(); out.write(b, off, len) }
        override fun close() = out.close()
    }

    /** Copies [inp] to [out] up to [d] (not written); false when the stream ends first. */
    private fun copyUntil(inp: java.io.InputStream, d: ByteArray, fail: IntArray, out: java.io.OutputStream): Boolean {
        var k = 0
        while (true) {
            val c = inp.read()
            if (c < 0) { out.write(d, 0, k); return false }
            val b = c.toByte()
            while (k > 0 && b != d[k]) { val nk = fail[k - 1]; out.write(d, 0, k - nk); k = nk }
            if (b == d[k]) { k++; if (k == d.size) return true } else out.write(c)
        }
    }

    internal fun failure(d: ByteArray): IntArray {
        val f = IntArray(d.size); var k = 0
        for (i in 1 until d.size) {
            while (k > 0 && d[i] != d[k]) k = f[k - 1]
            if (d[i] == d[k]) k++
            f[i] = k
        }
        return f
    }

    /** A header line (CRLF dropped), at most 8 KB; null at the end of the stream. */
    internal fun readLine(inp: java.io.InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().removeSuffix("\r")
            if (sb.length < 8192) sb.append(c.toChar())
        }
    }

    internal fun attr(header: String, key: String): String? =
        Regex("""(?:^|;)\s*$key="([^"]*)"""").find(header)?.groupValues?.get(1)
}

/**
 * A multipart form with one file that must not touch the disk (a browser's recording, which holds a sign-in): the file part is
 * handed over as it arrives, and nothing of it is kept here.
 */
internal object MultipartStream {
    /** What is still read of a form after its file was refused, so that the browser gets the answer and not a broken connection. */
    private const val DRAIN = 200_000_000L

    /** What [onFile] made of the first file of the form; null when the form has none. [MultipartToDisk.Incomplete] when the request ended inside it. */
    fun <T : Any> file(contentType: String, input: java.io.InputStream, onFile: (java.io.InputStream) -> T): T? {
        val boundary = contentType.substringAfter("boundary=", "").substringBefore(';').trim().trim('"')
        require(boundary.isNotEmpty()) { "no boundary" }
        val inp = java.io.BufferedInputStream(input, 64 * 1024)
        try {
            while (true) { if ((MultipartToDisk.readLine(inp) ?: return null) == "--$boundary") break }
            while (true) {
                val headers = ArrayList<String>()
                while (true) {
                    val line = MultipartToDisk.readLine(inp) ?: return null
                    if (line.isEmpty()) break
                    if (headers.size < 20) headers += line
                }
                val part = Part(inp, "\r\n--$boundary".toByteArray(StandardCharsets.ISO_8859_1))
                val disposition = headers.firstOrNull { it.startsWith("Content-Disposition", ignoreCase = true) }.orEmpty()
                // A browser sends a part with an empty name when no file was chosen.
                if (!MultipartToDisk.attr(disposition, "filename").isNullOrEmpty()) return onFile(part)
                while (part.read() >= 0) Unit
                val a = inp.read(); val b = inp.read()
                if (a < 0 || a == '-'.code && b == '-'.code) return null
            }
        } finally {
            runCatching { val b = ByteArray(64 * 1024); var n = 0L; while (n < DRAIN) { val r = inp.read(b); if (r < 0) break; n += r } }
        }
    }

    /** The bytes of one part, up to its boundary [d]. */
    private class Part(private val inp: java.io.InputStream, private val d: ByteArray) : java.io.InputStream() {
        private val fail = MultipartToDisk.failure(d)
        private val out = ByteArray(d.size + 1)
        private var at = 0; private var end = 0; private var k = 0; private var over = false

        override fun read(): Int {
            while (true) {
                if (at < end) return out[at++].toInt() and 0xFF
                if (over) return -1
                val c = inp.read()
                if (c < 0) throw MultipartToDisk.Incomplete()
                val b = c.toByte()
                at = 0; end = 0
                while (k > 0 && b != d[k]) { val nk = fail[k - 1]; d.copyInto(out, end, 0, k - nk); end += k - nk; k = nk }
                if (b == d[k]) { if (++k == d.size) over = true } else out[end++] = b
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            var n = 0
            while (n < len) { val c = read(); if (c < 0) break; b[off + n++] = c.toByte() }
            return if (n == 0) -1 else n
        }
    }
}
