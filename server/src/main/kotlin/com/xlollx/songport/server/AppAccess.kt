package com.xlollx.songport.server

import com.xlollx.songport.sync.ServerCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * The Trackhop apps connected with a code ([ServerCode]): Settings › Connect the app shows it as a QR code, the
 * app gives it back and gets an access of its own, which is listed there and can be taken back one by one.
 *
 * The code: random (192 bits), one at a time per person, good once and for [CODE_MS]; kept in memory only, as a
 * hash. The same code a second time ends the access it gave: of two that had it, one is not the owner, and which
 * one cannot be told. The access: random too, kept as a hash, and good only for the calls the app makes
 * ([allows]): never the sign-ins, the set-up file, the log, the other tokens or a new code.
 */
internal class AppAccess(private val env: ServerEnv, private val clock: () -> Long = System::currentTimeMillis) {
    class App(val id: String, val name: String, val token: String, val created: Long, val lastUsed: Long)
    class Pending(val code: ServerCode, val until: Long)

    sealed class Given {
        class Access(val token: String, val app: App) : Given()
        /** Never made here, too old, or used before: the caller is not told which. */
        object No : Given()
        class Wait(val ms: Long) : Given()
    }

    /** What became of the last code, for the page that showed it. */
    sealed class Last(val at: Long) {
        class Connected(val id: String, at: Long) : Last(at)
        class Twice(at: Long) : Last(at)
    }

    private class Used(val id: String, val until: Long)

    private val kv get() = env.keyValues("apps")
    private val lock = Any()
    private var pending: Pending? = null
    private val spent = HashMap<String, Used>()
    private val used = ConcurrentHashMap<String, Long>()
    private val wrong = LoginLimit(clock)
    @Volatile private var last: Last? = null

    // ------------------------------------------------------------------ the code

    /** A new code for the server at [address] (as [ServerCode.address] writes it); the one before it stops working. */
    fun newCode(address: String): Pending = synchronized(lock) {
        last = null
        Pending(ServerCode(address, random(ServerCode.SECRET_PREFIX)), clock() + CODE_MS).also { pending = it }
    }

    /** The code that can be used now, or null. */
    fun waiting(): Pending? = synchronized(lock) { pending?.takeIf { it.until > clock() } ?: null.also { pending = null } }

    fun cancel(): Boolean = synchronized(lock) { (waiting() != null).also { pending = null } }

    /** For a while after a code was used, how it went; null otherwise. */
    fun outcome(): Last? = last?.takeIf { clock() - it.at < SAID_MS }

    /** [secret] is a code of this person's Trackhop, good or used a moment ago: a shared server's routing asks. */
    fun knowsCode(header: String?): Boolean {
        val s = codeOf(header) ?: return false
        return synchronized(lock) { waiting()?.let { same(hash(it.code.secret), hash(s)) } == true || forgotten().containsKey(hash(s)) }
    }

    /** The code in "Authorization: Link thc_…", or null. */
    fun codeOf(header: String?): String? = header?.takeIf { it.startsWith(ServerCode.SCHEME + " ") }?.substringAfter(' ')?.trim()

    /** [secret] from [client], an app that calls itself [name]. The right code is taken whoever guessed before from the same address. */
    fun redeem(secret: String, name: String, client: String): Given = synchronized(lock) {
        val h = hash(secret)
        val now = clock()
        val p = waiting()
        if (p != null && same(hash(p.code.secret), h)) {
            pending = null
            val token = random(ServerCode.TOKEN_PREFIX)
            val app = App(id(), cleanName(name), hash(token), now, now)
            // Over the limit the one unused for longest goes: a phone lost or changed.
            val kept = list().sortedByDescending { it.lastUsed }
            kept.drop(MAX - 1).forEach { env.log("apps", "a connected app unused for longest was taken off (more than $MAX)") }
            save(kept.take(MAX - 1) + app)
            spent[h] = Used(app.id, p.until)
            last = Last.Connected(app.id, now)
            env.log("apps", "an app was connected with the code from $client")
            return Given.Access(token, app)
        }
        forgotten().remove(h)?.let { u ->
            revoke(u.id)
            last = Last.Twice(now)
            env.log("apps", "a code already used was sent again from $client: the access it had given was taken back")
            return Given.No
        }
        val wait = wrong.waitMs(client, ACCOUNT)
        if (wait > 0) return Given.Wait(wait)
        wrong.failed(client, ACCOUNT, secret, accountExists = false)
        Given.No
    }

    /** The codes used, without those too old to matter. */
    private fun forgotten(): HashMap<String, Used> = spent.also { m -> val now = clock(); m.entries.removeIf { it.value.until <= now } }

    // ------------------------------------------------------------------ the accesses

    /** The connected apps, newest first. */
    fun list(): List<App> = synchronized(lock) { read() }.map { a -> used[a.id]?.takeIf { it > a.lastUsed }?.let { App(a.id, a.name, a.token, a.created, it) } ?: a }.sortedByDescending { it.created }

    /** The app [ask]: its id, or its name when only one has it. */
    fun find(ask: String): App? = list().let { all -> all.firstOrNull { it.id == ask } ?: all.filter { it.name.equals(ask.trim(), ignoreCase = true) }.singleOrNull() }

    /** The app whose access [header] ("Bearer thd_…") is; null when none. */
    fun of(header: String?): App? {
        val t = header?.takeIf { it.startsWith("Bearer ${ServerCode.TOKEN_PREFIX}") }?.substring(7)?.trim() ?: return null
        val h = hash(t)
        return synchronized(lock) { read() }.firstOrNull { same(it.token, h) }
    }

    /** [app] made a call: remembered, and written now and then. */
    fun touch(app: App) {
        val now = clock()
        used[app.id] = now
        if (now - app.lastUsed > TOUCH_MS) synchronized(lock) { if (read().any { it.id == app.id }) save(list()) }
    }

    fun revoke(id: String): Boolean = synchronized(lock) {
        val all = read()
        if (all.none { it.id == id }) return false
        used.remove(id)
        save(all.filter { it.id != id })
        true
    }

    /** Every access ended, and the code that waits; how many there were. */
    fun revokeAll(): Int = synchronized(lock) { pending = null; val n = read().size; used.clear(); if (n > 0) save(emptyList()); n }

    private fun read(): List<App> = runCatching {
        Json.parseToJsonElement(kv["apps"].orEmpty().ifEmpty { return emptyList() }).jsonArray.map { e ->
            val o = e.jsonObject
            fun s(k: String) = o.getValue(k).jsonPrimitive.contentOrNull.orEmpty()
            App(s("id"), s("name"), s("token"), o.getValue("created").jsonPrimitive.long, o.getValue("lastUsed").jsonPrimitive.long)
        }
    }.getOrDefault(emptyList())

    private fun save(all: List<App>) {
        kv["apps"] = buildJsonArray {
            all.forEach { a -> add(buildJsonObject { put("id", a.id); put("name", a.name); put("token", a.token); put("created", a.created); put("lastUsed", a.lastUsed) }) }
        }.toString()
    }

    companion object {
        const val CODE_MS = 5 * 60_000L
        private const val SAID_MS = 10 * 60_000L
        private const val TOUCH_MS = 5 * 60_000L
        private const val MAX = 20
        private const val MAX_NAME = 60
        /** The name [LoginLimit] counts wrong codes under, apart from any person's. */
        private const val ACCOUNT = "app code"

        private val random = SecureRandom()
        private fun random(prefix: String) = prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also { random.nextBytes(it) })
        private fun id() = ByteArray(6).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

        /** The name an app gives itself, as text to show: no control or direction marks, one line, not without end. */
        fun cleanName(name: String): String = name.filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() }
            .trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim().ifEmpty { "Trackhop" }

        /**
         * The calls an app's access opens, "{}" for any one part of the path: what the app does with its server
         * (ServerLocks, ServerSyncs, WantedToServer, LogsToServer, ServerGroups) and nothing else. A call the app
         * learns is added here.
         */
        val CALLS: Set<String> = setOf(
            "GET /status", "GET /services", "GET /settings", "GET /syncs", "GET /syncs/{}", "GET /runs/{}/review",
            "POST /syncs", "POST /syncs/{}/run", "POST /syncs/{}/decisions", "DELETE /syncs/{}", "POST /runs/{}/review",
            "POST /multi", "POST /multi/{}/run", "DELETE /multi/{}",
            "POST /locks", "PUT /locks/{}", "DELETE /locks/{}",
            "PATCH /settings", "POST /wanted/import", "POST /device-logs",
            "POST /groups", "POST /groups/{}/key", "DELETE /groups/{}",
            "DELETE /apps/self",
        )
        private val PARTS = CALLS.map { it.substringBefore(' ') to it.substringAfter(" /").split('/') }

        /** The settings the app changes there ("Missing on my server"): no other of PATCH /settings. */
        val SETTINGS = setOf("wantedFolder", "wantedFolderFormats", "wantedFolderPerSync")

        fun allows(method: String, rest: List<String>): Boolean = PARTS.any { (m, parts) ->
            m == method && parts.size == rest.size && parts.indices.all { parts[it] == "{}" || parts[it] == rest[it] }
        }
    }
}
