package com.xlollx.songport.server

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/**
 * What Desktop's updates ([DesktopUpdater], [DesktopUpdateHelper]) need of the disk: folders no other
 * user of the computer can write to, a fingerprint of an unpacked version, a copy of the data to go
 * back to, and the system's own tools by their full path.
 */
internal object UpdateFiles {
    private val posix: Boolean get() = File.separatorChar == '/'

    /**
     * [dir], made if needed, that only this user can open (0700); throws when it, or a folder above it,
     * is another user's or open to everyone. On Windows the folder is under %LOCALAPPDATA%, which
     * Windows itself keeps to its user.
     */
    fun privateDir(dir: File): File {
        if (!posix) {
            dir.mkdirs()
            if (!dir.isDirectory) throw IOException("${dir.path} could not be made")
            return dir
        }
        val path = dir.absoluteFile.toPath()
        if (Files.isSymbolicLink(path)) throw IOException("$path is a link")
        val only = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
        if (!Files.isDirectory(path)) Files.createDirectories(path, only)
        val me = me(path)
        if (Files.getOwner(path, LinkOption.NOFOLLOW_LINKS) != me) throw IOException("$path belongs to someone else")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        // Above it: a folder of someone else's (but the system's), or one everyone may rename things in, could be swapped under us.
        var up: Path? = path.toRealPath().parent
        while (up != null) {
            val owner = Files.getOwner(up)
            val uid = runCatching { Files.getAttribute(up, "unix:uid") as Int }.getOrNull()
            if (owner != me && uid != 0) throw IOException("$up belongs to someone else")
            val mode = runCatching { Files.getAttribute(up, "unix:mode") as Int }.getOrDefault(0)
            if (PosixFilePermission.OTHERS_WRITE in Files.getPosixFilePermissions(up) && mode and STICKY == 0) throw IOException("everyone may write to $up")
            up = up.parent
        }
        return dir
    }

    /** This user, told by a file made in [dir]: "user.name" may not be the name the disk knows. */
    fun me(dir: Path): java.nio.file.attribute.UserPrincipal {
        val probe = Files.createTempFile(dir, ".owner", "")
        return try { Files.getOwner(probe, LinkOption.NOFOLLOW_LINKS) } finally { Files.deleteIfExists(probe) }
    }

    /** The sticky bit: in such a folder (/tmp) only its owner renames or deletes a file. */
    private const val STICKY = 0x200

    /** A new, empty folder at [dir] that only this user can open; what was there goes. */
    fun freshDir(dir: File): File {
        if (!deleteTree(dir)) throw IOException("${dir.path} is in the way and could not be removed")
        if (posix) Files.createDirectory(dir.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        else Files.createDirectory(dir.toPath())
        return dir
    }

    /**
     * True for a Windows junction (or another reparse point): Java calls it a directory, not a link, and
     * would walk into the folder it leads to.
     */
    fun junction(attrs: BasicFileAttributes) = attrs.isDirectory && attrs.isOther

    /** [dir] and all it holds, links and junctions taken off but never followed; true when it is gone. */
    fun deleteTree(dir: File): Boolean {
        if (!Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return true
        runCatching {
            Files.walkFileTree(dir.toPath(), object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(d: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!junction(attrs)) return FileVisitResult.CONTINUE
                    delete(d)
                    return FileVisitResult.SKIP_SUBTREE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult { delete(file); return FileVisitResult.CONTINUE }
                override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE
                override fun postVisitDirectory(d: Path, exc: IOException?): FileVisitResult { delete(d); return FileVisitResult.CONTINUE }
                private fun delete(p: Path) {
                    // A read-only file (the runtime's, unpacked): Windows wants the mark off first.
                    if (runCatching { Files.deleteIfExists(p) }.isFailure) runCatching { p.toFile().setWritable(true); Files.deleteIfExists(p) }
                }
            })
        }
        return !Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)
    }

    /**
     * The fingerprint of the folder [dir]: the SHA-256 of the sorted list of all it holds, each file with
     * its size and its own SHA-256, each link with where it points. The helper swaps in only a folder
     * that still has the fingerprint it had when it came out of the checked package.
     */
    fun fingerprint(dir: File): String {
        val base = dir.toPath()
        val lines = ArrayList<String>()
        Files.walk(base).use { s ->
            s.forEach { p ->
                val name = base.relativize(p).toString().replace(File.separatorChar, '/')
                lines += when {
                    junction(Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)) -> "J $name"
                    Files.isSymbolicLink(p) -> "L $name\u0000${Files.readSymbolicLink(p)}"
                    Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) -> "D $name"
                    else -> "F $name\u0000${Files.size(p)} ${DesktopUpdateSigning.sha256(p.toFile())}${if (posix && Files.isExecutable(p)) " x" else ""}"
                }
            }
        }
        val md = MessageDigest.getInstance("SHA-256")
        lines.sorted().forEach { md.update(it.toByteArray(Charsets.UTF_8)); md.update('\n'.code.toByte()) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Every file of [dir] pushed to the disk: after a power cut, a version put in place is never made of empty files. */
    fun sync(dir: File) {
        // Windows flushes only a file open for writing.
        val how = if (posix) StandardOpenOption.READ else StandardOpenOption.WRITE
        Files.walk(dir.toPath()).use { s ->
            s.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) || (posix && Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS)) }
                .forEach { p -> runCatching { FileChannel.open(p, how).use { it.force(true) } } }
        }
    }

    /** The bytes of all the files in [dir]. */
    fun size(dir: File): Long = Files.walk(dir.toPath()).use { s -> s.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.mapToLong { Files.size(it) }.sum() }

    /** [launcher] (another copy or version of Trackhop) with [args], its output nowhere, its environment [ownEnvironment]. */
    fun trackhop(launcher: File, args: List<String>): ProcessBuilder =
        ProcessBuilder(listOf(launcher.path) + args).directory(launcher.parentFile)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .apply { ownEnvironment(environment()) }

    /**
     * Without what this Trackhop's own launcher put in [env]. On Linux jpackage's launcher starts itself
     * a second time, marked by _JPACKAGE_LAUNCHER: another launcher that inherits the mark skips its own
     * preparation, takes its first argument for a class name and ends. And the folder it adds to
     * LD_LIBRARY_PATH (after an empty entry, which means the current folder) is this version's.
     */
    fun ownEnvironment(env: MutableMap<String, String>) {
        if (env.remove("_JPACKAGE_LAUNCHER") == null) return
        val paths = env["LD_LIBRARY_PATH"].orEmpty().split(':').filter { it.isNotEmpty() && !File(it, "Trackhop.cfg").isFile }
        if (paths.isEmpty()) env.remove("LD_LIBRARY_PATH") else env["LD_LIBRARY_PATH"] = paths.joinToString(":")
    }

    /**
     * A program of the system, by its full path: never looked for on the PATH or, as Windows does, in
     * the program's own folder first. Throws when the system has none.
     */
    fun tool(name: String): String {
        if (posix) return listOf("/usr/bin", "/bin", "/usr/sbin", "/sbin").map { File(it, name) }.firstOrNull { it.canExecute() }?.path
            ?: throw IOException("this system has no $name")
        val windows = System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
        return File(windows, "System32\\$name.exe").takeIf { it.isFile }?.path ?: throw IOException("this system has no $name")
    }

    /** Takes [file] for this process until [FileLock.release] or its end, even a sudden one; null when another process holds it. */
    fun lock(file: File): FileLock? {
        file.parentFile?.mkdirs()
        val channel = FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val lock = try { channel.tryLock() } catch (e: OverlappingFileLockException) { null }
        if (lock == null) channel.close()
        return lock
    }

    /** True while some process holds [file] ([lock]). */
    fun locked(file: File): Boolean {
        if (!file.isFile) return false
        val lock = runCatching { lock(file) }.getOrElse { return false } ?: return true
        runCatching { lock.release(); lock.acquiredBy().close() }
        return false
    }
}

/**
 * The folders an update makes beside the app: the new version unpacked, the current one while the new
 * one proves itself, one that did not start. Their paths are written in [work], which is this user's
 * alone, before they are made, and only what is written there is ever removed: a folder of that name
 * that someone else made, a link, or one that has become somebody else's stays where it is.
 */
internal class Beside(private val work: File, private val log: (String) -> Unit) {
    private val file = File(work, "beside.list")

    fun recorded(): Set<File> = synchronized(LOCK) { runCatching { file.takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().filter { it.isNotBlank() }.map { File(it) }.toSet() }

    private fun write(all: Set<File>) = com.xlollx.songport.data.AtomicFiles.write(file, all.joinToString("") { it.path + "\n" })

    /** Room at [dir] for a folder of ours (what an earlier update left there goes), by its real path; throws when something else is there. */
    fun claim(dir: File): File = synchronized(LOCK) {
        val real = File(dir.absoluteFile.parentFile.toPath().toRealPath().toFile(), dir.name)
        require(ours(real.name) && '\n' !in real.path) { "not a folder of an update: $real" }
        if (!remove(real)) throw IOException("${real.path} is in the way, and is not an update's")
        write(recorded() + real)
        real
    }

    /** Removes [dir], if it is one of ours still; true when nothing is there any more. */
    fun remove(dir: File): Boolean = synchronized(LOCK) {
        val path = dir.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return true
        val why = when {
            dir !in recorded() || !ours(dir.name) -> "no update made it"
            !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || UpdateFiles.junction(Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)) -> "it is a link"
            path.toRealPath() != path.toAbsolutePath() -> "it is reached through a link"
            Files.getOwner(path, LinkOption.NOFOLLOW_LINKS) != UpdateFiles.me(work.toPath()) -> "it belongs to someone else"
            else -> null
        }
        if (why != null) return false.also { log("${dir.path} is left where it is: $why") }
        return UpdateFiles.deleteTree(dir)
    }

    /** Removes what earlier updates left, but for [keep]; forgets what is gone. */
    fun clean(keep: Set<File>) = synchronized(LOCK) {
        val all = recorded()
        val left = all.filter { it in keep || !runCatching { remove(it) }.getOrDefault(false) }.toSet()
        if (left != all) write(left)
    }

    private fun ours(name: String) = NAMES.any { name.startsWith(it) }

    companion object {
        const val STAGED = ".trackhop-update-"
        const val PREVIOUS = ".trackhop-previous-"
        const val FAILED = ".trackhop-failed-"
        private val NAMES = listOf(STAGED, PREVIOUS, FAILED)
        private val LOCK = Any()
    }
}

/**
 * The data folder as it was before an update, in `desktop-update/before` inside it: a new version that
 * never answered may have rewritten the data its own way first, and the version put back must find what
 * it left. Kept only while an update is under way (it holds the sign-ins, like the folder itself).
 */
internal class DataCopy(private val dataDir: File, private val log: (String) -> Unit) {
    private val base: Path get() = dataDir.toPath().let { runCatching { it.toRealPath() }.getOrDefault(it) }
    private val home = File(dataDir, "desktop-update")
    val copy = File(home, "before")
    private val whole = File(home, "before.whole")
    /** What a version that did not start had written, put aside when the data went back. */
    val aside = File(home, "after")

    /** Not the data: the updates' own folder, the lock, the log, the running Trackhop's key. */
    private fun skipped(name: String) = name == "desktop-update" || name == "trackhop.lock" || name.startsWith("songport.log") || name.startsWith(FILE_KEY)

    /** The data's files (links left out), by their path in the folder. */
    private fun files(root: Path): Map<String, Path> {
        if (!Files.isDirectory(root)) return emptyMap()
        val out = LinkedHashMap<String, Path>()
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(d: Path, attrs: BasicFileAttributes) =
                if (d != root && (UpdateFiles.junction(attrs) || d.parent == root && skipped(d.fileName.toString()))) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
            override fun visitFile(f: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isRegularFile && !(f.parent == root && skipped(f.fileName.toString()))) out[root.relativize(f).toString().replace(File.separatorChar, '/')] = f
                return FileVisitResult.CONTINUE
            }
        })
        return out
    }

    /** The bytes a copy takes. */
    fun size(): Long = files(base).values.sumOf { Files.size(it) }

    /** Copies the data; false, with nothing left behind, when it could not all be copied. */
    fun take(): Boolean {
        drop()
        return runCatching {
            Files.createDirectories(home.toPath())
            UpdateFiles.freshDir(copy)
            val all = files(base)
            all.forEach { (name, from) -> put(from, File(copy, name).toPath(), sync = false) }
            whole.writeText(all.size.toString())
            log("helper: the data copied (${all.size} files)")
            true
        }.getOrElse {
            log("helper: the data could not be copied: ${it.javaClass.simpleName}: ${it.message}")
            drop()
            false
        }
    }

    /** The data as [take] found it: what changed since goes aside first. False when some of it could not be put back. */
    fun restore(): Boolean {
        if (!whole.isFile) return false.also { log("helper: there is no whole copy of the data") }
        return runCatching {
            val before = files(copy.toPath())
            val now = files(base)
            val changed = before.filter { (name, f) -> now[name]?.let { Files.mismatch(it, f) != -1L } ?: true }
            val added = now.keys - before.keys
            if (changed.isEmpty() && added.isEmpty()) return true
            UpdateFiles.freshDir(aside)
            (changed.keys.filter { it in now } + added).forEach { put(now.getValue(it), File(aside, it).toPath()) }
            changed.forEach { (name, f) -> put(f, base.resolve(name)) }
            added.forEach { Files.deleteIfExists(now.getValue(it)) }
            log("helper: the data is as it was before the update (${changed.size} files put back, ${added.size} new ones put aside in ${aside.path})")
            true
        }.getOrElse {
            log("helper: the data could not all be put back: ${it.javaClass.simpleName}: ${it.message} (the copy stays in ${copy.path})")
            false
        }
    }

    /** The copy is no longer needed. */
    fun drop() {
        whole.delete()
        UpdateFiles.deleteTree(copy)
    }

    /** [from] at [to], whole or not at all, with its date and its permissions. */
    private fun put(from: Path, to: Path, sync: Boolean = true) {
        Files.createDirectories(to.parent)
        val tmp = to.resolveSibling(".${to.fileName}.update")
        try {
            Files.copy(from, tmp, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            if (sync) runCatching { FileChannel.open(tmp, StandardOpenOption.WRITE).use { it.force(true) } }
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private companion object {
        /** LocalKey's file: made at each start, gone at its end. */
        const val FILE_KEY = LocalKey.FILE
    }
}
