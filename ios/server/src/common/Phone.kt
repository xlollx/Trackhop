// What the phone puts in the place of the server's files it does not take (elenchi/server-fuori.txt).
package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import java.io.File

/** The command line asks where Desktop's data is; on a phone nobody types it. */
internal object DesktopApp {
    const val PORT = 8642
    fun dataDir(env: Map<String, String>): File = File(".")
}

/** [seconds] of an MP3 around its middle, as 16 kHz mono: read by iOS ([phoneHears]). */
internal object Mp3 {
    @kotlin.concurrent.Volatile var reader: ((ByteArray, Int) -> ShortArray)? = null
    fun decodeMiddle(mp3: ByteArray, seconds: Int): ShortArray = (reader ?: throw IllegalStateException("no reader of MP3 here"))(mp3, seconds)
}
fun phoneHears(reader: (mp3: ByteArray, seconds: Int) -> ShortArray) { Mp3.reader = reader }

/** Several people on one server: never on a phone, which has one owner. The names the pages and the command line ask about stay. */
internal object MultiUser {
    const val ADMIN = "admin"
    const val USERS_DIR = "users"
    const val REMOVED_DIR = "users-removed"
    val NAME = Regex("[a-z0-9][a-z0-9_-]{0,31}")
    val others: Pair<File, () -> Boolean>? = null
    fun normalize(name: String) = name.trim().lowercase()
    /** The server's own words. */
    fun waitText(ms: Long): String = when {
        ms <= 1_000 -> "a second"
        ms < 60_000 -> "${(ms + 999) / 1000} seconds"
        ms <= 60_000 -> "a minute"
        else -> "${(ms + 59_999) / 60_000} minutes"
    }
    /** The same rule as the server's: a page of this app, nothing that leads elsewhere. */
    fun safeNext(next: String?): String = next?.takeIf { it.startsWith("/") && !it.startsWith("//") && !it.startsWith("/\\") && it.none { c -> c.isISOControl() } } ?: "/"
    fun serve(config: Config, env: Map<String, String>): Unit = throw IllegalStateException("one owner on a phone")
}

/** Desktop's start with the computer; the command line asks which shop the program came from. */
internal object Autostart { fun storePackage(path: String): Boolean = false }

/** The screen of the browser that Trackhop for Docker drives: never on a phone, whose sign-ins open in a window of the app (SiteSignIn.swift). */
internal class Rfb private constructor() : AutoCloseable {
    class Frame(val version: Long, val x: Int, val y: Int, val width: Int, val height: Int, val jpeg: ByteArray)
    val width = 0; val height = 0; val closed = true
    fun next(seen: Long, waitMs: Long): Frame? = null
    fun pointer(x: Int, y: Int, buttons: Int) = Unit
    fun key(symbol: Int, down: Boolean) = Unit
    fun tap(symbol: Int) = Unit
    fun type(text: String) = Unit
    override fun close() = Unit
}

/** That browser's container: no phone has one, so nothing here is ever asked. */
internal class RemoteBrowser(address: String, key: String) : BrowserPlace {
    private fun none(): Nothing = throw BrowserException("browser_error_start", "no browser container on a phone")
    override val name: String get() = "browser container"
    override val shown: Boolean get() = false
    override fun version(): String? = null
    override fun window(profile: String, start: WindowStart): PlainWindow = none()
    override fun read(profile: String): BrowserSession = none()
    override fun driven(profile: String, start: WindowStart): BrowserSession = none()
    override fun forget(profile: String) = Unit
    override fun startPage(next: String?): StartPage = none()
    fun greet(say: (String) -> Unit) = Unit
    companion object { var ownNames: Set<String> = emptySet(); fun keyIn(dir: File, given: String?): String = given.orEmpty() }
}

/** One person on a phone: what they speak is what every thread speaks ([PhoneSettings.speak]). */
fun phoneSpeaks() { PhoneSettings.everywhere = { said -> Texts.speaking.elsewhere = said } }
