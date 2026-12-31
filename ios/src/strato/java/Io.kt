@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.io

import java.nio.charset.Charset
import java.nio.charset.Charsets
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.convert
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.F_OK
import platform.posix.SEEK_END
import platform.posix.access
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.mkdir
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.remove

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message) {
    private var why: Throwable? = cause
    override val cause: Throwable? get() = why
    fun initCause(t: Throwable?): Throwable { why = t; return this }
}
open class InterruptedIOException(message: String? = null) : IOException(message)
open class FileNotFoundException(message: String? = null) : IOException(message)
open class EOFException(message: String? = null) : IOException(message)

typealias Closeable = AutoCloseable

abstract class InputStream : AutoCloseable {
    abstract fun read(): Int
    open fun read(into: ByteArray): Int = read(into, 0, into.size)
    open fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        var n = 0
        while (n < length) { val b = read(); if (b < 0) break; into[at + n++] = b.toByte() }
        return if (n == 0) -1 else n
    }
    open fun markSupported(): Boolean = false
    open fun mark(limit: Int) {}
    open fun reset() { throw IOException("mark not supported") }
    override fun close() {}
    open fun skip(n: Long): Long { val b = ByteArray(minOf(n, 8192L).toInt().coerceAtLeast(1)); return read(b, 0, b.size).coerceAtLeast(0).toLong() }
    open fun available(): Int = 0
    fun readAllBytes(): ByteArray = readBytes()
    fun transferTo(out: OutputStream): Long = copyTo(out)
    fun readNBytes(most: Int): ByteArray { val o = ByteArrayOutputStream(); val b = ByteArray(8192); while (o.size() < most) { val n = read(b, 0, minOf(b.size, most - o.size())); if (n < 0) break; o.write(b, 0, n) }; return o.toByteArray() }
    fun buffered(size: Int = 8192): InputStream = this
    fun bufferedReader(charset: Charset = Charsets.UTF_8): BufferedReader = reader(charset).buffered()
    fun reader(charset: Charset = Charsets.UTF_8): Reader = InputStreamReader(this, charset)
    fun readBytes(): ByteArray = ByteArrayOutputStream().also { copyTo(it) }.toByteArray()
    fun copyTo(out: OutputStream, bufferSize: Int = 8192): Long {
        val buf = ByteArray(bufferSize); var all = 0L
        while (true) { val n = read(buf); if (n < 0) return all; out.write(buf, 0, n); all += n }
    }
}

open class FilterInputStream(protected val input: InputStream) : InputStream() {
    override fun read(): Int = input.read()
    override fun read(into: ByteArray, at: Int, length: Int): Int = input.read(into, at, length)
    override fun skip(n: Long): Long = input.skip(n)
    override fun close() = input.close()
}
open class FilterOutputStream(protected val out: OutputStream) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun flush() = out.flush()
    override fun close() { try { flush() } finally { out.close() } }
}
/** One after the other. */
class SequenceInputStream(all: java.util.Enumeration<out InputStream>) : InputStream() {
    constructor(first: InputStream, second: InputStream) : this(java.util.Collections.enumeration(listOf(first, second)))
    private val rest = all.of
    private var now: InputStream? = if (rest.hasNext()) rest.next() else null
    private fun next() { now?.close(); now = if (rest.hasNext()) rest.next() else null }
    override fun read(): Int { while (true) { val b = (now ?: return -1).read(); if (b >= 0) return b; next() } }
    override fun read(into: ByteArray, at: Int, length: Int): Int { if (length == 0) return 0; while (true) { val n = (now ?: return -1).read(into, at, length); if (n >= 0) return n; next() } }
    override fun close() { while (now != null) next() }
}
interface Serializable
open class BufferedOutputStream(private val out: OutputStream, size: Int = 8192) : OutputStream() {
    private val held = ByteArray(size); private var n = 0
    private fun push() { if (n > 0) { out.write(held, 0, n); n = 0 } }
    override fun write(b: Int) { if (n == held.size) push(); held[n++] = b.toByte() }
    override fun write(bytes: ByteArray, at: Int, length: Int) { if (length > held.size - n) push(); if (length >= held.size) out.write(bytes, at, length) else { bytes.copyInto(held, n, at, at + length); n += length } }
    override fun flush() { push(); out.flush() }
    override fun close() { try { push() } finally { out.close() } }
}

class ByteArrayInputStream(private val bytes: ByteArray, private var at: Int = 0, length: Int = bytes.size) : InputStream() {
    private val bytesEnd = minOf(bytes.size, at + length)
    private var marked = 0
    override fun read(): Int = if (at < bytesEnd) bytes[at++].toInt() and 0xFF else -1
    override fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        if (this.at >= bytesEnd) return -1
        val n = minOf(length, bytesEnd - this.at); bytes.copyInto(into, at, this.at, this.at + n); this.at += n; return n
    }
    override fun available(): Int = bytesEnd - at
    override fun markSupported() = true
    override fun mark(limit: Int) { marked = at }
    override fun reset() { at = marked }
}

/** Reads ahead, a piece at a time, and can go back as far as the mark set last. */
class BufferedInputStream(private val input: InputStream, size: Int = 8192) : InputStream() {
    private var held = ByteArray(size.coerceAtLeast(16)); private var at = 0; private var end = 0; private var marked = -1; private var most = 0
    private fun more(): Boolean {
        if (at < end) return true
        if (marked >= 0 && end - marked > most) marked = -1 // Past what was asked to be kept.
        if (marked < 0) { at = 0; end = 0 }
        else if (end == held.size) {
            if (marked > 0) { held.copyInto(held, 0, marked, end); at -= marked; end -= marked; marked = 0 } else held = held.copyOf(held.size * 2)
        }
        val n = input.read(held, end, held.size - end)
        if (n > 0) end += n
        return n > 0
    }
    override fun read(): Int = if (more()) held[at++].toInt() and 0xFF else -1
    override fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        // A large piece with nothing held goes straight to who asked.
        if (this.at == end && marked < 0 && length >= held.size) return input.read(into, at, length)
        if (!more()) return -1
        val n = minOf(length, end - this.at); held.copyInto(into, at, this.at, this.at + n); this.at += n; return n
    }
    override fun available(): Int = end - at + input.available()
    override fun markSupported() = true
    override fun mark(limit: Int) { marked = at; most = limit }
    override fun reset() { if (marked < 0) throw IOException("Resetting to invalid mark"); at = marked }
    override fun close() = input.close()
}

abstract class OutputStream : AutoCloseable {
    companion object { fun nullOutputStream(): OutputStream = object : OutputStream() { override fun write(b: Int) = Unit; override fun write(bytes: ByteArray, at: Int, length: Int) = Unit } }
    abstract fun write(b: Int)
    open fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)
    open fun write(bytes: ByteArray, at: Int, length: Int) { for (i in at until at + length) write(bytes[i].toInt()) }
    open fun flush() {}
    override fun close() {}
    fun writer(charset: Charset = Charsets.UTF_8): Writer = object : Writer() {
        override fun write(s: String) = this@OutputStream.write(charset.encode(s))
        override fun flush() = this@OutputStream.flush()
        override fun close() = this@OutputStream.close()
    }
    fun bufferedWriter(charset: Charset = Charsets.UTF_8): Writer = BufferedOutputStream(this).writer(charset)
    fun buffered(size: Int = 8192): OutputStream = this as? BufferedOutputStream ?: BufferedOutputStream(this, size)
}
abstract class Writer : AutoCloseable, Appendable {
    abstract fun write(s: String)
    open fun flush() {}
    override fun close() {}
    fun buffered(): Writer = this
    override fun append(value: Char): Writer { write(value.toString()); return this }
    override fun append(value: CharSequence?): Writer { write(value.toString()); return this }
    override fun append(value: CharSequence?, startIndex: Int, endIndex: Int): Writer { write(value.toString().substring(startIndex, endIndex)); return this }
}
class PrintWriter(private val out: Writer) : Writer() {
    override fun write(s: String) = out.write(s)
    override fun flush() = out.flush()
    override fun close() = out.close()
    fun println(s: Any?) = write("$s\n")
}
class StringWriter : Writer() { private val b = StringBuilder(); override fun write(s: String) { b.append(s) }; override fun toString() = b.toString() }
class PrintStream(private val out: OutputStream, private val flushes: Boolean = false, charset: Any? = null) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(bytes: ByteArray, at: Int, length: Int) = out.write(bytes, at, length)
    fun print(s: Any?) { out.write(s.toString().encodeToByteArray()); if (flushes) out.flush() }
    fun println(s: Any?) = print("$s\n")
    fun println() = print("\n")
}
/** What the app prints: on a Mac it shows in Xcode, on a phone nobody reads it. */
object Printed : OutputStream() {
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(bytes: ByteArray, at: Int, length: Int) = kotlin.io.print(bytes.decodeToString(at, at + length))
}
class Console private constructor() { fun readPassword(vararg ask: Any?): CharArray? = null; fun readLine(vararg ask: Any?): String? = null }

open class ByteArrayOutputStream(size: Int = 32) : OutputStream() {
    private var buf = ByteArray(size.coerceAtLeast(16))
    private var n = 0
    private fun room(more: Int) { if (n + more > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + more)) }
    override fun write(b: Int) { room(1); buf[n++] = b.toByte() }
    override fun write(bytes: ByteArray, at: Int, length: Int) { room(length); bytes.copyInto(buf, n, at, at + length); n += length }
    fun size(): Int = n
    fun reset() { n = 0 }
    fun writeTo(out: OutputStream) = out.write(buf, 0, n)
    override fun toString(): String = buf.decodeToString(0, n)
    fun toByteArray(): ByteArray = buf.copyOf(n)
}

abstract class Reader : AutoCloseable {
    abstract fun read(into: CharArray, at: Int, length: Int): Int
    open fun read(into: CharArray): Int = read(into, 0, into.size)
    open fun read(): Int { val c = CharArray(1); return if (read(c, 0, 1) < 0) -1 else c[0].code }
    override fun close() {}
    fun buffered(size: Int = 8192): BufferedReader = this as? BufferedReader ?: BufferedReader(this, size)
    fun readLines(): List<String> = buffered().lineSequence().toList()
    inline fun <T> useLines(block: (Sequence<String>) -> T): T = use { block(buffered().lineSequence()) }
    fun forEachLine(each: (String) -> Unit) = useLines { it.forEach(each) }
    fun readText(): String = buildString { val b = CharArray(8192); while (true) { val n = read(b); if (n < 0) break; append(b.concatToString(0, n)) } }
}

/** The text of a stream, decoded as it is asked for. */
class InputStreamReader(private val input: InputStream, charset: Charset = Charsets.UTF_8) : Reader() {
    private val decoder = charset.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
    private val raw = java.nio.ByteBuffer.allocate(8192).limit(0)
    private val held = CharArray(8192); private var from = 0; private var to = 0
    private var ended = false
    private fun more(): Boolean {
        while (from == to) {
            if (ended && !raw.hasRemaining()) return false
            if (!ended) {
                raw.compact()
                val n = input.read(raw.array(), raw.position(), raw.remaining())
                if (n < 0) ended = true else raw.position(raw.position() + n)
                raw.flip()
            }
            val out = java.nio.CharBuffer.wrap(held, 0, held.size)
            decoder.decode(raw, out, ended); from = 0; to = out.position()
        }
        return true
    }
    override fun read(into: CharArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        if (!more()) return -1
        val n = minOf(length, to - from); held.copyInto(into, at, from, from + n); from += n; return n
    }
    override fun close() = input.close()
}
class BufferedReader(private val from: Reader, size: Int = 8192) : Reader() {
    private val held = CharArray(size); private var at = 0; private var end = 0
    private fun more(): Boolean { if (at < end) return true; at = 0; end = from.read(held, 0, held.size).coerceAtLeast(0); return end > 0 }
    override fun read(into: CharArray, at: Int, length: Int): Int { if (!more()) return -1; val n = minOf(length, end - this.at); held.copyInto(into, at, this.at, this.at + n); this.at += n; return n }
    private var marked = 0
    /** Within what is held: enough for a look at the first letter, the only use here. */
    fun mark(limit: Int) { more(); marked = this.at }
    fun reset() { this.at = marked }
    fun readLine(): String? {
        if (!more()) return null
        return buildString { while (more()) { val c = held[at++]; if (c == '\n') break; if (c == '\r') { if (more() && held[at] == '\n') at++; break }; append(c) } }
    }
    fun lineSequence(): Sequence<String> = generateSequence { readLine() }
    override fun close() = from.close()
}
class StringReader(private val text: String) : Reader() {
    private var at = 0
    override fun read(into: CharArray, at: Int, length: Int): Int {
        if (this.at >= text.length) return -1
        val n = minOf(length, text.length - this.at)
        for (i in 0 until n) into[at + i] = text[this.at + i]
        this.at += n
        return n
    }
}

fun interface FileFilter { fun accept(file: File): Boolean }
class FileDescriptor internal constructor(private val f: CPointer<platform.posix.FILE>) { fun sync() { fflush(f); com.xlollx.songport.ios.toDisk(fileno(f)) } }

class FileInputStream(file: File) : InputStream() {
    private val f = (if (file.isDirectory) null else fopen(file.path, "rb")) ?: throw FileNotFoundException(file.path)
    private var open = true
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
    override fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        val n = into.usePinned { fread(it.addressOf(at), 1.convert(), length.convert(), f) }.toInt()
        return if (n == 0) -1 else n
    }
    override fun close() { if (open) { open = false; fclose(f) } }
}
class FileOutputStream(file: File, append: Boolean = false) : OutputStream() {
    private val f = fopen(file.path, if (append) "ab" else "wb") ?: throw FileNotFoundException(file.path)
    private var open = true
    val fd: FileDescriptor = FileDescriptor(f)
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(bytes: ByteArray, at: Int, length: Int) {
        if (length > 0 && bytes.usePinned { fwrite(it.addressOf(at), 1.convert(), length.convert(), f) }.toInt() != length) throw IOException("write failed")
    }
    override fun flush() { if (fflush(f) != 0) throw IOException("write failed") }
    override fun close() { if (open) { open = false; if (fclose(f) != 0) throw IOException("write failed") } }
}

/** A path of the app's own folder. */
class File(path: String) : Comparable<File> {
    constructor(parent: String, child: String) : this(File(parent), child)
    constructor(at: java.net.URI) : this(at.path.orEmpty())
    constructor(parent: File?, child: String) : this(if (parent == null) child else parent.path.trimEnd('/') + "/" + child)
    /** "" is where the program is, as on the JVM: not the root of the disk. */
    val path: String = if (path.isEmpty()) "" else path.trimEnd('/').ifEmpty { "/" }
    val name: String get() = path.substringAfterLast('/')
    fun getName(): String = name
    /** Never null (Java says null of a name without folders): the engine uses it both ways. */
    val parentFile: File get() = File(if ('/' in path) path.substringBeforeLast('/').ifEmpty { "/" } else ".")
    val extension: String get() = name.substringAfterLast('.', "")
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val invariantSeparatorsPath: String get() = path
    val absolutePath: String get() = path
    fun normalize(): File = toPath().normalize().file
    val isAbsolute: Boolean get() = path.startsWith("/")
    val absoluteFile: File get() = if (isAbsolute) this else canonicalFile
    val canonicalFile: File get() = platform.posix.realpath(path.ifEmpty { "." }, null)?.let { p -> File(p.toKString()).also { platform.posix.free(p) } } ?: if (name.isEmpty() || path == "." || path == "/") throw IOException(path) else File(parentFile.canonicalFile, name) // Not there (yet): the real folder and the name, as on the JVM.
    val canonicalPath: String get() = canonicalFile.path
    val isFile: Boolean get() = exists() && !isDirectory
    val isDirectory: Boolean get() = opendir(path)?.let { closedir(it); true } ?: false
    fun exists(): Boolean = access(path, F_OK) == 0
    fun length(): Long = if (!isFile) 0 else fopen(path, "rb")?.let { f -> fseek(f, 0, SEEK_END); ftell(f).toLong().also { fclose(f) } } ?: 0
    fun lastModified(): Long = com.xlollx.songport.ios.changedAt(path)
    fun deleteRecursively(): Boolean { if (isDirectory) listFiles().orEmpty().forEach { it.deleteRecursively() }; return delete() }
    fun createNewFile(): Boolean = if (exists()) false else { FileOutputStream(this).close(); true }
    fun delete(): Boolean = remove(path) == 0
    fun mkdirs(): Boolean = if (exists()) false else { if (path != "/" && path != ".") parentFile.mkdirs(); mkdir(path, 0b111_000_000.convert()) == 0 }
    fun renameTo(to: File): Boolean = platform.posix.rename(path, to.path) == 0
    fun list(): Array<String>? {
        val d = opendir(path) ?: return null
        val names = ArrayList<String>()
        while (true) names += (readdir(d) ?: break).pointed.d_name.toKString()
        closedir(d)
        return names.filter { it != "." && it != ".." }.toTypedArray()
    }
    fun listFiles(): Array<File>? = list()?.map { File(this, it) }?.toTypedArray()
    fun deleteOnExit() {}
    fun listFiles(filter: FileFilter): Array<File>? = listFiles()?.filter { filter.accept(it) }?.toTypedArray()
    fun toURI(): java.net.URI = java.net.URI("file://" + path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") })
    fun canWrite(): Boolean = access(path, platform.posix.W_OK) == 0
    fun canRead(): Boolean = access(path, platform.posix.R_OK) == 0
    fun mkdir(): Boolean = mkdir(path, 0b111_000_000.convert()) == 0
    fun setLastModified(ms: Long): Boolean = kotlinx.cinterop.memScoped {
        val t = allocArray<platform.posix.timeval>(2)
        for (i in 0..1) { t[i].tv_sec = (ms / 1000).convert(); t[i].tv_usec = (ms % 1000 * 1000).convert() }
        platform.posix.utimes(path, t) == 0
    }
    val parent: String? get() = if ('/' in path) path.substringBeforeLast('/').ifEmpty { "/" } else null
    val freeSpace: Long get() = Long.MAX_VALUE
    val usableSpace: Long get() = Long.MAX_VALUE
    fun startsWith(other: File): Boolean = path == other.path || path.startsWith(other.path.trimEnd('/') + "/")
    fun resolve(child: String): File = if (child.startsWith("/")) File(child) else File(this, child)
    fun walkBottomUp(): Sequence<File> = sequence { if (isDirectory) listFiles()?.forEach { yieldAll(it.walkBottomUp()) }; yield(this@File) }
    fun copyRecursively(to: File, overwrite: Boolean = false): Boolean { if (isDirectory) { to.mkdirs(); listFiles().orEmpty().forEach { it.copyRecursively(File(to, it.name), overwrite) } } else copyTo(to, overwrite); return true }
    fun reader(charset: Charset = Charsets.UTF_8): Reader = inputStream().reader(charset)
    fun bufferedReader(charset: Charset = Charsets.UTF_8): BufferedReader = inputStream().bufferedReader(charset)
    fun bufferedWriter(charset: Charset = Charsets.UTF_8): Writer = outputStream().bufferedWriter(charset)
    inline fun <T> useLines(charset: Charset = Charsets.UTF_8, block: (Sequence<String>) -> T): T = bufferedReader(charset).useLines(block)
    fun printWriter(charset: Charset = Charsets.UTF_8): PrintWriter = PrintWriter(bufferedWriter(charset))
    fun forEachLine(charset: Charset = Charsets.UTF_8, each: (String) -> Unit) = useLines(charset) { it.forEach(each) }
    fun toPath(): java.nio.file.Path = java.nio.file.Path(this)
    fun inputStream(): InputStream = FileInputStream(this)
    fun outputStream(): OutputStream = FileOutputStream(this)
    fun readBytes(): ByteArray = inputStream().use { it.readBytes() }
    fun readText(charset: Charset = Charsets.UTF_8): String = charset.decode(readBytes())
    fun readLines(charset: Charset = Charsets.UTF_8): List<String> = readText(charset).lines()
    fun writeBytes(bytes: ByteArray) = outputStream().use { it.write(bytes) }
    fun writeText(text: String, charset: Charset = Charsets.UTF_8) = writeBytes(charset.encode(text))
    fun appendText(text: String, charset: Charset = Charsets.UTF_8) = FileOutputStream(this, true).use { it.write(charset.encode(text)) }
    fun copyTo(to: File, overwrite: Boolean = false): File = to.also { it.writeBytes(readBytes()) }
    fun relativeTo(base: File): File = File(path.removePrefix(base.path).trimStart('/'))
    fun walk(): FileTreeWalk = walkTopDown()
    fun walkTopDown(): FileTreeWalk = FileTreeWalk(this) { true }
    companion object {
        const val separator = "/"; const val separatorChar = '/'
        fun createTempFile(prefix: String, suffix: String?, dir: File? = null): File =
            File(dir ?: java.nio.file.Files.temporary, prefix + java.util.UUID.randomUUID() + (suffix ?: ".tmp")).also { FileOutputStream(it).close() }
    }
    override fun compareTo(other: File): Int = path.compareTo(other.path)
    override fun equals(other: Any?): Boolean = other is File && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path
}

class FileTreeWalk internal constructor(private val root: File, private val enters: (File) -> Boolean) : Sequence<File> {
    fun onEnter(enter: (File) -> Boolean) = FileTreeWalk(root, enter)
    private fun of(f: File): Sequence<File> = sequence { if (!f.isDirectory) yield(f) else if (enters(f)) { yield(f); f.listFiles()?.forEach { yieldAll(of(it)) } } }
    override fun iterator(): Iterator<File> = of(root).iterator()
}
