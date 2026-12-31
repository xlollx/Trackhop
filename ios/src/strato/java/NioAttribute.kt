package java.nio.file.attribute

/** What a file was when it was looked at. */
class BasicFileAttributes internal constructor(val isRegularFile: Boolean, private val long: Long, private val changed: Long) {
    fun size(): Long = long
    fun lastModifiedTime(): FileTime = FileTime(changed)
}
class FileTime internal constructor(private val ms: Long) { fun toMillis(): Long = ms }
object PosixFilePermissions { fun fromString(s: String): Any = s; fun asFileAttribute(p: Any): Any = p }
