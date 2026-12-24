// What the phone puts in the place of the server's files it does not take (elenchi/server-fuori.txt).
package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import java.io.File

/** The command line asks where Desktop's data is; on a phone nobody types it. */
internal object DesktopApp {
    const val PORT = 8642
    fun dataDir(env: Map<String, String>): File = File(".")
}

/** The song in a TikTok "original sound": its MP3 is not read here yet, so the page says what it knows without listening. */
internal object ServerAudio { val recognizer: (suspend (String) -> Track?)? = null }

/** Several people on one server: never on a phone, which has one owner. The names the pages and the command line ask about stay. */
internal object MultiUser {
    const val ADMIN = "admin"
    const val USERS_DIR = "users"
    const val REMOVED_DIR = "users-removed"
    val NAME = Regex("[a-z0-9][a-z0-9_-]{0,31}")
    val others: Pair<File, () -> Boolean>? = null
    fun normalize(name: String) = name.trim().lowercase()
    /** The same rule as the server's: a page of this app, nothing that leads elsewhere. */
    fun safeNext(next: String?): String = next?.takeIf { it.startsWith("/") && !it.startsWith("//") && !it.startsWith("/\\") && it.none { c -> c.isISOControl() } } ?: "/"
    fun serve(config: Config, env: Map<String, String>): Unit = throw IllegalStateException("one owner on a phone")
}
