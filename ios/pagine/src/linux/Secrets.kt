@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.phone

import com.xlollx.songport.ios.Secrets
import com.xlollx.songport.net.json
import java.io.File
import kotlinx.cinterop.toKString

/** In the Keychain's place on this machine: a file beside the app's folder, not in it, so it outlives the app as the Keychain does. */
internal fun secrets(dir: File): Secrets = object : Secrets {
    private val file = File(dir.path + ".keychain")
    private fun all(): Map<String, String> = if (file.exists()) json.decodeFromString<Map<String, String>>(file.readText()) else emptyMap()
    private fun keep(m: Map<String, String>) = com.xlollx.songport.data.AtomicFiles.write(file, json.encodeToString<Map<String, String>>(m))
    override fun read(name: String) = all()[name]
    override fun write(name: String, text: String) = keep(all() + (name to text))
    override fun delete(name: String) = keep(all() - name)
    override fun names() = all().keys
}

/** In the place of iOS's window to choose a folder: the folder named in the file TRACKHOP_FOLDER, when there is one ("" closes it). */
internal fun folders(): com.xlollx.songport.server.PhoneFolders? = platform.posix.getenv("TRACKHOP_FOLDER")?.toKString()?.let { asked ->
    object : com.xlollx.songport.server.PhoneFolders {
        override fun choose(done: (String?) -> Unit) = done(File(asked).readText().trim().ifEmpty { null })
        override fun reopen(paths: Set<String>): Map<String, String> = paths.filter { File("$it.moved").isDirectory }.associateWith { "$it.moved" }
    }
}

/** No reader of sounds on this machine. */
internal fun hears() = Unit
