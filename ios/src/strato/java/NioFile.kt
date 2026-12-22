@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.nio.file

import kotlinx.cinterop.toKString
import platform.posix.getenv

class Path(val file: java.io.File) { fun toFile(): java.io.File = file }
interface CopyOption
enum class StandardCopyOption : CopyOption { REPLACE_EXISTING, ATOMIC_MOVE }
class AtomicMoveNotSupportedException : java.io.IOException("atomic move not supported")
class NoSuchFileException(name: String) : java.io.IOException(name)
object Files {
    /** A new folder among the temporary ones of the app (TMPDIR). */
    fun createTempDirectory(prefix: String): Path =
        Path(java.io.File((getenv("TMPDIR")?.toKString() ?: "/tmp").trimEnd('/') + "/$prefix" + java.util.UUID.randomUUID()).apply { mkdirs() })
    /** `rename` of the system: in one step, and over the file that was there. */
    fun move(from: Path, to: Path, vararg how: CopyOption): Path {
        if (!from.file.exists()) throw NoSuchFileException(from.file.path)
        return if (from.file.renameTo(to.file)) to else throw java.io.IOException("cannot move ${from.file.name}")
    }
}
