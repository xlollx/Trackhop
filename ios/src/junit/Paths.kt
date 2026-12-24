package kotlin.io.path

fun createTempDirectory(prefix: String? = null): java.nio.file.Path = java.nio.file.Files.createTempDirectory(prefix.orEmpty())
