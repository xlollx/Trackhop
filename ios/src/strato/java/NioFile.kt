package java.nio.file

class Path(val file: java.io.File)
interface CopyOption
enum class StandardCopyOption : CopyOption { REPLACE_EXISTING, ATOMIC_MOVE }
class AtomicMoveNotSupportedException : java.io.IOException("atomic move not supported")
class NoSuchFileException(name: String) : java.io.IOException(name)
object Files {
    /** `rename` of the system: in one step, and over the file that was there. */
    fun move(from: Path, to: Path, vararg how: CopyOption): Path {
        if (!from.file.exists()) throw NoSuchFileException(from.file.path)
        return if (from.file.renameTo(to.file)) to else throw java.io.IOException("cannot move ${from.file.name}")
    }
}
