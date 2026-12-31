@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.nio.file

import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.toKString
import platform.posix.getenv

class Path(val file: java.io.File) : Comparable<Path>, Iterable<Path> {
    private val steps: List<String> get() = file.path.split('/').filter { it.isNotEmpty() }
    override fun iterator(): Iterator<Path> = steps.map { Path(java.io.File(it)) }.iterator()
    fun relativize(to: Path): Path {
        val a = steps; val b = to.steps; var same = 0
        while (same < a.size && same < b.size && a[same] == b[same]) same++
        return Path(java.io.File((List(a.size - same) { ".." } + b.drop(same)).joinToString("/")))
    }
    fun toFile(): java.io.File = file
    val parent: Path? get() = if (file.path == "/" || '/' !in file.path) null else Path(file.parentFile)
    val fileName: Path get() = Path(java.io.File(file.name))
    val root: Path? get() = if (file.path.startsWith("/")) Path(java.io.File("/")) else null
    val nameCount: Int get() = file.path.split('/').count { it.isNotEmpty() }
    val fileSystem: FileSystem get() = FileSystem
    fun startsWith(other: Path): Boolean = file.startsWith(other.file)
    fun resolve(child: String): Path = Path(file.resolve(child))
    fun normalize(): Path {
        val out = ArrayList<String>()
        for (s in file.path.split('/')) when (s) { "", "." -> Unit; ".." -> if (out.isNotEmpty() && out.last() != "..") out.removeLast() else if (root == null) out += s; else -> out += s }
        return Path(java.io.File((if (root != null) "/" else "") + out.joinToString("/")))
    }
    fun toAbsolutePath(): Path = this
    fun toRealPath(): Path = Path(file.canonicalFile)
    override fun compareTo(other: Path): Int = file.compareTo(other.file)
    override fun equals(other: Any?): Boolean = other is Path && other.file == file
    override fun hashCode(): Int = file.hashCode()
    override fun toString(): String = file.path
}
object FileSystem { fun getPath(p: String): Path = Path(java.io.File(p)) }
object Paths { fun get(p: String): Path = Path(java.io.File(p)) }
interface OpenOption
enum class StandardOpenOption : OpenOption { CREATE, CREATE_NEW, WRITE, APPEND, TRUNCATE_EXISTING, READ }
enum class LinkOption : OpenOption { NOFOLLOW_LINKS }
enum class FileVisitResult { CONTINUE, TERMINATE, SKIP_SUBTREE }
abstract class SimpleFileVisitor<T> {
    open fun visitFile(file: T, attrs: java.nio.file.attribute.BasicFileAttributes): FileVisitResult = FileVisitResult.CONTINUE
    open fun visitFileFailed(file: T, exc: java.io.IOException): FileVisitResult = throw exc
    open fun postVisitDirectory(d: T, exc: java.io.IOException?): FileVisitResult = FileVisitResult.CONTINUE
}
interface CopyOption
class DirectoryStream(private val all: List<Path>) : java.io.Closeable, Iterable<Path> { override fun iterator() = all.iterator(); override fun close() {} }
enum class StandardCopyOption : CopyOption { REPLACE_EXISTING, ATOMIC_MOVE }
class AtomicMoveNotSupportedException : java.io.IOException("atomic move not supported")
class NoSuchFileException(name: String) : java.io.IOException(name)
class FileAlreadyExistsException(name: String) : java.io.IOException(name)
object Files {
    val temporary: java.io.File get() = java.io.File((getenv("TMPDIR")?.toKString() ?: "/tmp").trimEnd('/'))
    fun exists(p: Path, vararg how: LinkOption): Boolean = p.file.exists()
    fun isWritable(p: Path): Boolean = p.file.canWrite()
    /** By the paths without their links: another name of the same data (a hard link) is not known as such. */
    fun isSameFile(a: Path, b: Path): Boolean = listOf(a, b).map { p -> if (p.file.exists()) p.file.canonicalFile.path else throw NoSuchFileException(p.toString()) }.let { (x, y) -> x == y }
    fun isDirectory(p: Path, vararg how: LinkOption): Boolean = p.file.isDirectory
    fun isRegularFile(p: Path, vararg how: LinkOption): Boolean = p.file.isFile
    /** `remove` of the system: a link goes as a link, a folder only when it is empty. */
    fun deleteIfExists(p: Path): Boolean { if (!p.file.exists() && !link(p)) return false; if (!p.file.delete()) throw java.io.IOException("cannot delete $p"); return true }
    fun delete(p: Path) { if (!deleteIfExists(p)) throw NoSuchFileException(p.toString()) }
    fun createDirectories(p: Path): Path { p.file.mkdirs(); return p }
    fun createFile(p: Path, vararg how: Any?): Path { if (!p.file.createNewFile()) throw FileAlreadyExistsException(p.toString()); return p }
    fun size(p: Path): Long = p.file.length()
    private fun seen(p: Path, plain: Boolean) = java.nio.file.attribute.BasicFileAttributes(p.file.isFile && !(plain && link(p)), p.file.length(), p.file.lastModified())
    fun readAttributes(p: Path, kind: com.xlollx.songport.ios.JvmClass<java.nio.file.attribute.BasicFileAttributes>, vararg how: LinkOption): java.nio.file.attribute.BasicFileAttributes {
        if (!p.file.exists()) throw NoSuchFileException(p.toString())
        return seen(p, LinkOption.NOFOLLOW_LINKS in how)
    }
    fun newDirectoryStream(p: Path): DirectoryStream = DirectoryStream((p.file.listFiles() ?: throw NoSuchFileException(p.toString())).map { Path(it) })
    fun newInputStream(p: Path, vararg how: OpenOption): java.io.InputStream {
        if (LinkOption.NOFOLLOW_LINKS in how && link(p)) throw java.io.IOException("a link: $p")
        return java.io.FileInputStream(p.file)
    }
    fun readAllBytes(p: Path): ByteArray = p.file.readBytes()
    fun write(p: Path, bytes: ByteArray, vararg how: OpenOption): Path {
        if (StandardOpenOption.CREATE_NEW in how && p.file.exists()) throw FileAlreadyExistsException(p.toString())
        java.io.FileOutputStream(p.file, StandardOpenOption.APPEND in how).use { it.write(bytes) }; return p
    }
    /** An iPhone's app has its own folder, that no other app sees: there is nobody else to keep out. */
    fun setPosixFilePermissions(p: Path, who: Any?): Path = p
    fun isSymbolicLink(p: Path): Boolean = link(p)
    private fun link(p: Path): Boolean { val b = ByteArray(1024); return kotlinx.cinterop.memScoped { platform.posix.readlink(p.file.path, b.refTo(0), 1024u.convert()) } >= 0 }
    fun walkFileTree(root: Path, v: SimpleFileVisitor<Path>): Path {
        fun go(d: Path) {
            for (f in d.file.listFiles().orEmpty()) { val p = Path(f); if (f.isDirectory && !link(p)) go(p) else v.visitFile(p, seen(p, false)) }
            v.postVisitDirectory(d, null)
        }
        go(root); return root
    }
    /** A new folder among the temporary ones of the app (TMPDIR). */
    fun createTempDirectory(prefix: String): Path =
        Path(java.io.File((getenv("TMPDIR")?.toKString() ?: "/tmp").trimEnd('/') + "/$prefix" + java.util.UUID.randomUUID()).apply { mkdirs() })
    fun createTempDirectory(inside: Path, prefix: String): Path = Path(java.io.File(inside.file, prefix + java.util.UUID.randomUUID()).apply { mkdirs() })
    /** `rename` of the system: in one step, and over the file that was there. */
    fun move(from: Path, to: Path, vararg how: CopyOption): Path {
        if (!from.file.exists()) throw NoSuchFileException(from.file.path)
        return if (from.file.renameTo(to.file)) to else throw java.io.IOException("cannot move ${from.file.name}")
    }
}
