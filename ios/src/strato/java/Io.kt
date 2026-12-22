@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.io

import java.nio.charset.Charset
import java.nio.charset.Charsets
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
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
    fun readBytes(): ByteArray = ByteArrayOutputStream().also { copyTo(it) }.toByteArray()
    fun copyTo(out: OutputStream): Long {
        val buf = ByteArray(8192); var all = 0L
        while (true) { val n = read(buf); if (n < 0) return all; out.write(buf, 0, n); all += n }
    }
}

class ByteArrayInputStream(private val bytes: ByteArray) : InputStream() {
    private var at = 0
    private var marked = 0
    override fun read(): Int = if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1
    override fun markSupported() = true
    override fun mark(limit: Int) { marked = at }
    override fun reset() { at = marked }
}

/** Reads through [input], and can go back as far as the mark set last. */
class BufferedInputStream(private val input: InputStream) : InputStream() {
    private var kept: ByteArrayOutputStream? = null
    private var again: ByteArrayInputStream? = null
    override fun read(): Int {
        again?.read()?.let { if (it >= 0) return it; again = null }
        return input.read().also { if (it >= 0) kept?.write(it) }
    }
    override fun markSupported() = true
    override fun mark(limit: Int) { kept = ByteArrayOutputStream() }
    override fun reset() { again = ByteArrayInputStream(kept?.toByteArray() ?: ByteArray(0)); kept = null }
    override fun close() = input.close()
}

abstract class OutputStream : AutoCloseable {
    abstract fun write(b: Int)
    open fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)
    open fun write(bytes: ByteArray, at: Int, length: Int) { for (i in at until at + length) write(bytes[i].toInt()) }
    open fun flush() {}
    override fun close() {}
}

class ByteArrayOutputStream(size: Int = 32) : OutputStream() {
    private var buf = ByteArray(size.coerceAtLeast(16))
    private var n = 0
    private fun room(more: Int) { if (n + more > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + more)) }
    override fun write(b: Int) { room(1); buf[n++] = b.toByte() }
    override fun write(bytes: ByteArray, at: Int, length: Int) { room(length); bytes.copyInto(buf, n, at, at + length); n += length }
    fun size(): Int = n
    fun toByteArray(): ByteArray = buf.copyOf(n)
}

abstract class Reader : AutoCloseable {
    abstract fun read(into: CharArray, at: Int, length: Int): Int
    open fun read(into: CharArray): Int = read(into, 0, into.size)
    open fun read(): Int { val c = CharArray(1); return if (read(c, 0, 1) < 0) -1 else c[0].code }
    override fun close() {}
    fun readText(): String = buildString { val b = CharArray(8192); while (true) { val n = read(b); if (n < 0) break; append(b.concatToString(0, n)) } }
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
    constructor(parent: File?, child: String) : this(if (parent == null) child else parent.path.trimEnd('/') + "/" + child)
    val path: String = path.trimEnd('/').ifEmpty { "/" }
    val name: String get() = path.substringAfterLast('/')
    /** Never null (Java says null of a name without folders): the engine uses it both ways. */
    val parentFile: File get() = File(if ('/' in path) path.substringBeforeLast('/').ifEmpty { "/" } else ".")
    val extension: String get() = name.substringAfterLast('.', "")
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val invariantSeparatorsPath: String get() = path
    val absolutePath: String get() = path
    val canonicalFile: File get() = platform.posix.realpath(path, null)?.let { p -> File(p.toKString()).also { platform.posix.free(p) } } ?: if (name.isEmpty() || path == "." || path == "/") throw IOException(path) else File(parentFile.canonicalFile, name) // Not there (yet): the real folder and the name, as on the JVM.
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
    fun walkTopDown(): Sequence<File> = sequence { yield(this@File); if (isDirectory) listFiles()?.forEach { yieldAll(it.walkTopDown()) } }
    override fun compareTo(other: File): Int = path.compareTo(other.path)
    override fun equals(other: Any?): Boolean = other is File && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path
}
