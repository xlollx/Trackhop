package org.junit.rules

/** A folder of its own for a test, made when it is first asked for and left to the build folder, which is emptied at each run. */
class TemporaryFolder {
    val root: java.io.File by lazy { java.nio.file.Files.createTempDirectory("junit").toFile() }
    fun newFolder(): java.io.File = java.nio.file.Files.createTempDirectory(root.toPath(), "junit").toFile()
    fun newFolder(name: String): java.io.File = root.resolve(name).also { it.mkdirs() }
    fun newFile(): java.io.File = root.resolve("f" + java.lang.System.nanoTime()).also { it.createNewFile() }
    fun newFile(name: String): java.io.File = root.resolve(name).also { it.createNewFile() }
}
