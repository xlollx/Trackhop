package java.nio.file

import com.xlollx.songport.ios.daScrivere

class Path(val file: java.io.File)
interface CopyOption
enum class StandardCopyOption : CopyOption { REPLACE_EXISTING, ATOMIC_MOVE }
class AtomicMoveNotSupportedException : java.io.IOException("atomic move not supported")
class NoSuchFileException(name: String) : java.io.IOException(name)
object Files { fun move(from: Path, to: Path, vararg how: CopyOption): Path = daScrivere("moving a file in one step (rename)") }
