package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The command line's way in (Cli.kt): at each start the running Trackhop makes a key and writes it,
 * with its own address on this machine, to cli.json in the data folder, readable by its user only.
 * The API accepts that key in place of its token, from the loopback address only: so `trackhop` on
 * the same computer, or inside the same container (`docker exec`), needs nothing set up, while
 * other machines still need the API's token. The file goes when Trackhop stops.
 */
object LocalKey {
    const val FILE = "cli.json"

    @Volatile private var key: String? = null
    /** What takes the file away when the process ends; [stop] does it sooner. */
    @Volatile private var onExit: Thread? = null

    /** A new key for this run, written with the loopback address of [port] into [dataDir]. */
    fun write(dataDir: File, port: Int) {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val made = "thl_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val text = buildJsonObject { put("url", "http://127.0.0.1:$port"); put("key", made) }.toString()
        val target = File(dataDir, FILE)
        val tmp = File(dataDir, "$FILE.tmp")
        tmp.delete()
        // Owner-only from the first byte where the file system knows POSIX permissions.
        runCatching { Files.createFile(tmp.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) }
        tmp.writeText(text)
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        key = made
        onExit = Thread { if (key == made) runCatching { target.delete() } }.also { Runtime.getRuntime().addShutdownHook(it) }
    }

    /**
     * The Trackhop that wrote the key stops while the process goes on (a person's, on a shared
     * server): its file goes now, as it would at the end, the key opens nothing more, and nothing of
     * it waits for the process to end.
     */
    fun stop() {
        onExit?.let { hook -> runCatching { Runtime.getRuntime().removeShutdownHook(hook) }; hook.run() }
        onExit = null
        key = null
    }

    /** True for "Bearer <this run's key>" from the loopback address. */
    fun matches(header: String?, from: InetAddress?): Boolean {
        val current = key ?: return false
        if (from == null || !from.isLoopbackAddress) return false
        val given = header?.takeIf { it.startsWith("Bearer ") }?.substring(7)?.trim() ?: return false
        return MessageDigest.isEqual(given.toByteArray(), current.toByteArray())
    }

    /** The address and key a running Trackhop left in [dataDir], or null when none is running there. */
    fun read(dataDir: File): Pair<String, String>? = runCatching {
        val o = Json.parseToJsonElement(File(dataDir, FILE).readText()).jsonObject
        val url = o["url"]?.jsonPrimitive?.contentOrNull ?: return null
        val k = o["key"]?.jsonPrimitive?.contentOrNull ?: return null
        url to k
    }.getOrNull()

    /** For tests: forget this run's key. */
    internal fun reset() { key = null }
}

/**
 * Desktop: the browser of the person whose Trackhop this is, for the two things that hand out every
 * sign-in (the encrypted copy and a new API token). Pages on 127.0.0.1 answer every user and program
 * of the computer; only Trackhop itself opens its window or the browser, through `/unlock` with a
 * code that works once, for two minutes, and sets a cookie for this run. Another user of the computer
 * sees neither the code (inside Trackhop) nor the cookie.
 */
object LocalOwner {
    const val COOKIE = "trackhop_owner"
    const val NEEDED = "For safety this needs Trackhop's own window: other people and programs on this computer reach these pages too. Open Trackhop from its icon (or the tray's Open Trackhop) and try again there."
    private const val CODE_MS = 120_000L
    private fun random() = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also { SecureRandom().nextBytes(it) })
    @Volatile private var secret = random()
    private val codes = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** The address that opens [base]'s pages as this computer's owner: for the window and the browser Trackhop opens itself. */
    fun openUrl(base: String): String {
        val now = System.currentTimeMillis()
        codes.entries.removeIf { it.value < now }
        val code = random()
        codes[code] = now + CODE_MS
        return "$base/unlock?c=$code"
    }

    /** The Set-Cookie value for a code [openUrl] made and nobody used yet; null otherwise. */
    fun redeem(code: String?): String? =
        code?.let { codes.remove(it) }?.takeIf { it >= System.currentTimeMillis() }?.let { "$COOKIE=$secret; Path=/; HttpOnly; SameSite=Strict" }

    /** No cookie given until now opens anything any more: another program may have seen it (the iPhone app, when its port was taken while it slept). */
    fun renew() { secret = random() }

    /** True when the request carries this run's owner cookie. */
    fun isOwner(cookieHeaders: List<String>?): Boolean = cookieHeaders.orEmpty().flatMap { it.split(';') }.map { it.trim() }
        .any { it.startsWith("$COOKIE=") && MessageDigest.isEqual(it.substringAfter('=').toByteArray(), secret.toByteArray()) }
}
