package com.xlollx.songport.data

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The encrypted full backup (Trackhop 1.18, behind the release switch): the `.trackhop` file of
 * [ConfigBackup] with what that one leaves out, the sign-ins of the token vault, the client secrets
 * and the web sign-ins (the Bridge's sessions on a phone, the pasted cookies on a server), sealed
 * with a password nobody else knows.
 *
 * The file is a small JSON envelope ([Envelope]): AES-256-GCM, its key from the password with
 * PBKDF2WithHmacSHA256 ([ITERATIONS] rounds), a random salt and nonce. Inside is the plain backup's
 * own JSON with one more field, `secrets` ([Secrets]): once opened it reads as a plain file does.
 * A lost password cannot be recovered: there is no other key.
 *
 * Everything here is from the JDK (javax.crypto). Secrets are never logged.
 */
object EncryptedBackup {
    const val FORMAT = "trackhop-config-encrypted"
    const val VERSION = 1
    const val KDF = "PBKDF2WithHmacSHA256"
    const val CIPHER = "AES-256-GCM"
    const val ITERATIONS = 600_000
    const val MIN_PASSWORD = 10
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BITS = 256
    /** A file asking for more rounds than this (or fewer than the floor) is refused: it would only hang the import. */
    private const val MAX_ITERATIONS = 2_000_000
    private const val MIN_ITERATIONS = 100_000

    /** The web sign-ins of a phone: the Bridge's sessions, as its `sessions.export` hands them. */
    const val WEB_BRIDGE = "android-bridge"
    /** The web sign-ins of a server: the cookies pasted for its web connectors, as kept in its vault. */
    const val WEB_SERVER = "server-cookies"

    @Serializable
    data class Kdf(val name: String = KDF, val iterations: Int = ITERATIONS, val keyBits: Int = KEY_BITS)

    @Serializable
    data class Envelope(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val cipher: String = CIPHER,
        val kdf: Kdf = Kdf(),
        val salt: String,
        val nonce: String,
        val ciphertext: String,
    )

    /**
     * The web sign-ins, as only the platform that wrote them can put back: [platform] is [WEB_BRIDGE]
     * or [WEB_SERVER], [data] their own JSON, [accounts] their names for the screens.
     */
    @Serializable
    data class WebSessions(val platform: String, val data: String, val accounts: List<String> = emptyList())

    /** What the plain file leaves out. */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class Secrets(
        val vault: Map<String, Tokens> = emptyMap(),
        val clientSecrets: Map<String, String> = emptyMap(),
        val web: WebSessions? = null,
        /** The web plugins' keys, beside the vault: an older version would take an entry of the vault for a sign-in. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val pluginKeys: Map<String, com.xlollx.songport.plugins.SavedKey>? = null,
        /** A server's webhook (its address is a secret too) and, when asked for, its API token, hashed as it is kept: a phone has neither. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val server: Map<String, String>? = null,
    ) {
        /** How many sign-ins it holds, the web ones apart. */
        val count: Int get() = vault.size + clientSecrets.size + pluginKeys.orEmpty().size
    }

    /** The file opened: [plain] reads as a plain `.trackhop` file ([ConfigBackup.read], the channels...). */
    class Opened(val plain: String, val secrets: Secrets)

    /** A file this Trackhop is too old to open: the app says so in the person's language. */
    class Newer(message: String) : IllegalArgumentException(message)

    /** The password is not the file's, or the file was changed: nothing was read. */
    class WrongPassword : IllegalArgumentException("Wrong password, or the file was changed: nothing was imported.")

    /** An encrypted file where only a plain one is read (the release switch off, an older path). */
    class EncryptedFile : IllegalArgumentException(
        "This file is an encrypted backup, made by a newer Trackhop feature: this Trackhop cannot read it yet. Use a backup without sign-ins, or update Trackhop.",
    )

    /** What is wrong with a password chosen for a new file: [SHORT], [MISMATCH], or null when it will do. */
    enum class PasswordProblem { SHORT, MISMATCH }

    fun passwordProblem(password: CharArray, again: CharArray): PasswordProblem? = when {
        password.size < MIN_PASSWORD -> PasswordProblem.SHORT
        !password.contentEquals(again) -> PasswordProblem.MISMATCH
        else -> null
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val pretty = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    /** [text] is an encrypted backup (whatever its version). Never throws. */
    fun isEncrypted(text: String): Boolean {
        if (!text.contains(FORMAT)) return false
        return runCatching { Json.parseToJsonElement(text.removePrefix("﻿")).jsonObject["format"]?.jsonPrimitive?.contentOrNull == FORMAT }
            // Too large to look into: its first lines tell, as this and every version so far wrote them.
            .getOrElse { it is OutOfMemoryError && text.take(200).contains(FORMAT) }
    }

    // ------------------------------------------------------------------ the envelope

    /** What [plain] writes, sealed with [password], to [out], a piece at a time ([EncryptedPieces]). The caller clears [password] afterwards. */
    fun seal(out: OutputStream, password: CharArray, random: SecureRandom = SecureRandom(), plain: (OutputStream) -> Unit) {
        require(password.size >= MIN_PASSWORD) { "The password needs at least $MIN_PASSWORD characters." }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val kdf = Kdf()
        val b64 = Base64.getEncoder()
        // The envelope with nothing in it, its last field: what goes in is written between its two quotes.
        val envelope = pretty.encodeToString(Envelope.serializer(), Envelope(kdf = kdf, salt = b64.encodeToString(salt), nonce = b64.encodeToString(nonce), ciphertext = ""))
        val at = envelope.lastIndexOf('"')
        val key = derive(password, salt, kdf.iterations)
        try {
            out.write(envelope.substring(0, at).toByteArray(Charsets.UTF_8))
            EncryptedPieces.seal(out, key, nonce, aad(VERSION, kdf), plain)
            out.write(envelope.substring(at).toByteArray(Charsets.UTF_8))
            out.flush()
        } finally {
            key.fill(0)
        }
    }

    /** [plain] sealed with [password], for a short text. */
    fun seal(plain: String, password: CharArray): String = ByteArrayOutputStream().also { out -> seal(out, password) { it.write(plain.toByteArray(Charsets.UTF_8)) } }.toString("UTF-8")

    /** What a .trackhop file turned out to be: [Plain], or [Locked]. */
    sealed interface Read

    class Plain(val snapshot: ConfigBackup.Snapshot, val channels: List<Notify.Channel>) : Read

    /** The .trackhop file [file], which is no longer needed afterwards; the sealed bytes of an encrypted one go to [dir]. Throws as [ConfigBackup.read] does. */
    fun read(file: File, dir: File): Read = file.inputStream().use { locked(it, dir) } ?: ConfigBackup.read(file).let { (s, channels) -> Plain(s, channels) }

    /** An encrypted file whose password is awaited: its sealed bytes wait on disk until [close]. */
    class Locked internal constructor(private val envelope: Envelope, private val sealed: EncryptedPieces.Bytes) : Read, Closeable {
        /**
         * What [read] makes of the text inside, which it can go through more than once. Throws [WrongPassword]
         * when the password is not the file's (or the file was changed), before [read] sees anything.
         */
        fun <T> open(password: CharArray, read: (() -> InputStream) -> T): T = opened(envelope, sealed, password, read)

        /** The set-up inside with its channels and secrets. */
        fun contents(password: CharArray): Contents = open(password) { plain ->
            val snapshot = plain().use { ConfigBackup.readWhole(it) }
            val beside = plain().use { ConfigBackup.beside(it) }
            Contents(snapshot, beside.channels(), beside.secrets?.let { s -> runCatching { json.decodeFromJsonElement(Secrets.serializer(), s) }.getOrNull() } ?: Secrets())
        }

        override fun close() = sealed.close()
    }

    /** An encrypted file opened: the set-up, as a plain file has it, and the rest. */
    class Contents(val snapshot: ConfigBackup.Snapshot, val channels: List<Notify.Channel>, val secrets: Secrets)

    /**
     * The encrypted file [input] gives, its sealed bytes put in [dir] (in memory without one) and not yet opened;
     * null when it is another kind of file, a plain set-up too. One cut short throws [ConfigBackup.Unreadable].
     */
    fun locked(input: InputStream, dir: File?): Locked? {
        val sealed = EncryptedPieces.Bytes(dir)
        var kept = false
        try {
            var head: String? = null
            sealed.write { out -> head = EncryptedPieces.split(input, "ciphertext", out) { name, text -> name == "format" && text != FORMAT } }
            val text = head?.takeIf { isEncrypted(it) } ?: return null
            // Whole, and ours: what is missing or odd in it is of a later version.
            val e = runCatching { json.decodeFromString(Envelope.serializer(), text.removePrefix("\uFEFF")) }.getOrElse { throw ConfigBackup.Unreadable(ConfigBackup.Unread.NEWER) }
            return Locked(e, sealed).also { kept = true }
        } catch (e: EncryptedPieces.NotWhole) {
            throw ConfigBackup.Unreadable(if (FORMAT in e.head) ConfigBackup.Unread.NOT_WHOLE else ConfigBackup.Unread.NOT_OURS)
        } finally {
            if (!kept) sealed.close()
        }
    }

    /**
     * The text sealed in [text]. Throws [WrongPassword] when the password is not its own (or the file
     * was changed), and an [IllegalArgumentException] with a readable message when it is not one.
     */
    fun open(text: String, password: CharArray): String =
        (locked(text.byteInputStream(), null) ?: throw ConfigBackup.Unreadable(ConfigBackup.Unread.NOT_OURS)).open(password) { plain -> plain().use { String(it.readBytes(), Charsets.UTF_8) } }

    private fun <T> opened(e: Envelope, bytes: EncryptedPieces.Bytes, password: CharArray, read: (() -> InputStream) -> T): T {
        if (e.version > VERSION) throw Newer("This file comes from a newer Trackhop: update this one first.")
        if (!(e.cipher == CIPHER && e.kdf.name == KDF && e.kdf.keyBits == KEY_BITS && e.kdf.iterations in MIN_ITERATIONS..MAX_ITERATIONS)) throw Newer("This encrypted file uses settings this Trackhop does not know.")
        val b64 = Base64.getDecoder()
        val salt: ByteArray
        val nonce: ByteArray
        try {
            salt = b64.decode(e.salt); nonce = b64.decode(e.nonce)
        } catch (x: IllegalArgumentException) {
            throw ConfigBackup.Unreadable(ConfigBackup.Unread.NOT_WHOLE)
        }
        if (!(salt.size >= SALT_BYTES && nonce.size == NONCE_BYTES && bytes.size > EncryptedPieces.TAG_BYTES)) throw ConfigBackup.Unreadable(ConfigBackup.Unread.NOT_WHOLE)
        val key = derive(password, salt, e.kdf.iterations)
        try {
            if (!EncryptedPieces.matches(bytes::open, bytes.size, key, nonce, aad(e.version, e.kdf))) throw WrongPassword()
            return read { EncryptedPieces.text(bytes::open, bytes.size, key, nonce) }
        } catch (x: OutOfMemoryError) {
            throw ConfigBackup.Unreadable(ConfigBackup.Unread.TOO_LARGE)
        } finally {
            key.fill(0)
        }
    }

    /** The envelope's own settings are authenticated with the text: changing one makes the file unreadable. */
    private fun aad(version: Int, kdf: Kdf): ByteArray = "$FORMAT/$version/$CIPHER/${kdf.name}/${kdf.iterations}/${kdf.keyBits}".toByteArray(Charsets.UTF_8)

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // ------------------------------------------------------------------ the file

    /** This Trackhop's set-up with its channels and [secrets], sealed with [password], to [out]: each File playlist is read when its turn comes. */
    fun write(env: Env, out: OutputStream, writtenBy: String, secrets: Secrets, password: CharArray, history: Boolean = false, deviceName: String = "", language: String = "") =
        seal(out, password) { plain ->
            val beside = listOfNotNull(Notify.forBackup(env)?.let { "notifications" to it }, "secrets" to json.encodeToJsonElement(Secrets.serializer(), secrets))
            ConfigBackup.write(env, plain, writtenBy, history, deviceName, language, beside.toMap())
        }

    /** [plain] (a plain backup's text, channels and all) with [secrets], sealed with [password]; for a short one. */
    fun wrap(plain: String, secrets: Secrets, password: CharArray): String {
        val o = runCatching { Json.parseToJsonElement(plain.removePrefix("﻿")).jsonObject }
            .getOrElse { throw IllegalArgumentException("Not a Trackhop configuration file.") }
        val inner = JsonObject(o + ("secrets" to json.encodeToJsonElement(Secrets.serializer(), secrets)))
        return seal(inner.toString(), password)
    }

    /** [text] opened with [password]: the plain backup and its secrets, for a short one. Throws as [open] does. */
    fun unwrap(text: String, password: CharArray): Opened {
        val inner = open(text, password)
        val o = runCatching { Json.parseToJsonElement(inner).jsonObject }.getOrElse { throw ConfigBackup.unreadable(inner, it) }
        val secrets = o["secrets"]?.let { runCatching { json.decodeFromJsonElement(Secrets.serializer(), it) }.getOrNull() } ?: Secrets()
        return Opened(JsonObject(o - "secrets").toString(), secrets)
    }

    // ------------------------------------------------------------------ the secrets of this Trackhop

    /** An entry with nothing in it (a notification channel's secrets not entered yet): not a sign-in to keep. */
    private fun blank(t: Tokens?): Boolean = t == null || (t.accessToken.isBlank() && t.refreshToken.isNullOrBlank() && t.extra.values.all { it.isBlank() })

    /**
     * Vault entries that never travel: a shared playlist's key is this device's own (its group stays
     * here too), a web plugin's key goes with its address ([Secrets.pluginKeys]), the sign-in of a do-it-yourself service is made again,
     * and a home server's own certificate is looked at again on each device ([com.xlollx.songport.net.OwnCerts]).
     */
    private fun local(id: String): Boolean = id.startsWith(com.xlollx.songport.shared.SharedGroups.tokenKey("")) ||
        id == com.xlollx.songport.net.OwnCerts.STORE_ID || id.startsWith(com.xlollx.songport.plugins.PluginStore.vaultId("")) || id.startsWith(com.xlollx.songport.diy.DiyServices.PREFIX)

    /**
     * This Trackhop's secrets: the vault (without what [isWeb] says is a web sign-in, and without the
     * shared playlists' keys), the client secrets, and [web].
     */
    fun collect(env: Env, web: WebSessions? = null, isWeb: (String) -> Boolean = { false }): Secrets {
        // The notification channels' secrets by their own way: a server does not keep them in its vault.
        val vault = env.tokens.ids().filterNot { local(it) || isWeb(it) || Notify.isSecrets(it) }.sorted()
            .mapNotNull { id -> env.tokens.get(id)?.let { id to it } }.toMap() + Notify.secrets(env)
        return Secrets(vault, env.store.data.settings.clientSecrets.filterValues { it.isNotBlank() }, web, Providers.plugins()?.savedKeys())
    }

    /** What this Trackhop has under [id]: a sign-in, or a notification channel's secrets. */
    private fun held(env: Env, id: String): Tokens? = if (Notify.isSecrets(id)) Notify.secrets(env)[id] else env.tokens.get(id)

    private val vaultMap = MapSerializer(String.serializer(), Tokens.serializer())

    /** A server's web sign-ins: the vault entries [isWeb] picks, as [WEB_SERVER]; null when there are none. */
    fun serverWeb(env: Env, isWeb: (String) -> Boolean, name: (String) -> String = { it }): WebSessions? {
        val entries = env.tokens.ids().filter { !local(it) && isWeb(it) }.sorted().mapNotNull { id -> env.tokens.get(id)?.let { id to it } }.toMap()
        if (entries.isEmpty()) return null
        return WebSessions(WEB_SERVER, json.encodeToString(vaultMap, entries), entries.keys.map(name))
    }

    private fun serverEntries(w: WebSessions): Map<String, Tokens> =
        runCatching { json.decodeFromString(vaultMap, w.data) }.getOrDefault(emptyMap())

    /**
     * What [s] would replace here: vault ids this Trackhop holds otherwise, client secrets it has
     * with another value, and, when this platform takes [s]'s web sign-ins ([webHere]) as a server,
     * those it has too. A phone asks its Bridge for its own (see the app's FullBackup).
     */
    fun conflicts(env: Env, s: Secrets, webHere: String?): List<String> {
        val out = ArrayList<String>()
        s.vault.forEach { (id, t) -> if (!local(id)) held(env, id)?.takeUnless { blank(it) }?.let { if (it != t) out += id } }
        val here = env.store.data.settings.clientSecrets
        s.clientSecrets.forEach { (k, v) -> if (here[k].orEmpty().isNotBlank() && here[k] != v) out += "$CLIENT_SECRET$k" }
        s.pluginKeys?.let { keys -> out += Providers.plugins()?.keyConflicts(keys).orEmpty() }
        val w = s.web
        if (w != null && w.platform == WEB_SERVER && webHere == WEB_SERVER) {
            serverEntries(w).forEach { (id, t) -> if (!local(id)) env.tokens.get(id)?.takeUnless { blank(it) }?.let { if (it != t && id !in out) out += id } }
        }
        return out
    }

    /** The prefix of a client secret's name in [conflicts]' answer. */
    const val CLIENT_SECRET = "client-secret:"

    /**
     * [signIns] written to the vault and client secrets taken; [kept]: this Trackhop's own, left as
     * they were (not [restore]'s `replace`); [webSkipped]: the file's web sign-ins belong to another
     * kind of Trackhop (a phone's Bridge on a server, a server's cookies on a phone); [web]: those
     * this platform puts back itself (a phone's Bridge sessions).
     */
    class Restored(val signIns: Int, val kept: List<String>, val webSkipped: Boolean, val web: WebSessions?)

    /**
     * Puts [s] in: each vault entry and client secret is written, those this Trackhop holds with
     * another value only when [replace] (the person said so). [webHere] is the kind of web sign-ins
     * this platform takes ([WEB_SERVER] or [WEB_BRIDGE]); a server's are written here, a phone's are
     * handed back in [Restored.web] for the app to give its Bridge.
     */
    fun restore(env: Env, s: Secrets, replace: Boolean, webHere: String?): Restored {
        val kept = ArrayList<String>()
        var written = 0
        fun put(id: String, t: Tokens) {
            if (local(id)) return
            val old = held(env, id)
            when {
                old == t -> Unit
                !blank(old) && !replace -> kept += id
                // Its channel came in with the plain part of the file ([Notify.restore]), before this.
                Notify.isSecrets(id) -> if (Notify.putSecrets(env, id, t)) written++
                else -> { env.tokens.set(id, t); written++ }
            }
        }
        s.vault.forEach { (id, t) -> put(id, t) }
        if (s.clientSecrets.isNotEmpty()) {
            env.store.updateSettings { st ->
                val next = st.clientSecrets.toMutableMap()
                s.clientSecrets.forEach { (k, v) ->
                    val old = next[k].orEmpty()
                    when {
                        v.isBlank() || old == v -> Unit
                        old.isNotBlank() && !replace -> kept += "$CLIENT_SECRET$k"
                        else -> { next[k] = v; written++ }
                    }
                }
                st.copy(clientSecrets = next)
            }
            env.store.flush()
        }
        s.pluginKeys?.let { keys -> Providers.plugins()?.restoreKeys(keys, replace) }?.let { (n, same) -> written += n; kept += same }
        val w = s.web
        var skipped = false
        var forPlatform: WebSessions? = null
        when {
            w == null -> Unit
            w.platform != webHere -> skipped = true
            w.platform == WEB_SERVER -> serverEntries(w).forEach { (id, t) -> put(id, t) }
            else -> forPlatform = w
        }
        return Restored(written, kept, skipped, forPlatform)
    }
}
