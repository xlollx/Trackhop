package com.xlollx.songport.ios.app

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.ios.FileValues
import com.xlollx.songport.ios.Formats
import com.xlollx.songport.ios.Secrets
import com.xlollx.songport.ios.Vault
import com.xlollx.songport.ios.Monitor
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.MusicProvider
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The engine's platform on an iPhone: a folder of the app, the Keychain, the texts of the Android app by name. */
internal class PhoneEnv(override val dataDir: File, secrets: Secrets, private val texts: Map<String, String>) : Env {
    override val store = FileStore(dataDir)
    override val tokens = Vault(secrets)
    override val redirectUri = ""

    override fun text(name: String, vararg args: Any): String {
        val raw = texts[name] ?: return name
        return if (args.isEmpty()) raw else runCatching { Formats.format(raw, args) }.getOrDefault(raw)
    }

    private val values = ConcurrentHashMap<String, KeyValues>()
    override fun keyValues(name: String): KeyValues = values.computeIfAbsent(name) { FileValues(File(File(dataDir, "kv").apply { mkdirs() }, "$it.json")) }

    override fun startAuth(provider: MusicProvider, mode: AuthMode) = Unit
    /** No covers in the alpha: Subsonic takes none from apps. */
    override fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray? = null

    // The log: two files at most, the older one thrown away. Cleaned of private data when it is read (Engine.report), not here.
    private val logFile = File(dataDir, "log.txt")
    private val olderLog = File(dataDir, "log.old.txt")
    override fun log(tag: String, message: String) {
        val line = "${java.time.Instant.now()} [$tag] $message\n"
        // A log that cannot be written never stops what it is about.
        Monitor.alone(this) { runCatching {
            if (logFile.length() > MAX_LOG) logFile.renameTo(olderLog)
            logFile.appendText(line)
        } }
    }
    fun logText(): String = listOf(olderLog, logFile).filter { it.exists() }.joinToString("") { f -> runCatching { f.readText() }.getOrDefault("") }

    private companion object { const val MAX_LOG = 256 * 1024L }
}

/** engine-texts.json: a text by its name in the Android app's strings.xml. */
internal fun readTexts(text: String): Map<String, String> =
    runCatching { kotlinx.serialization.json.Json.decodeFromString<Map<String, String>>(text) }.getOrDefault(emptyMap())
