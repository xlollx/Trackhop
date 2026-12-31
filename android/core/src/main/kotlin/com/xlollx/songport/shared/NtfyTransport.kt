package com.xlollx.songport.shared

import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * The second way a group's members reach each other: a topic on an ntfy server, ntfy.sh or the
 * group's own, end-to-end encrypted.
 *
 *  - The invite carries a 32-byte group key. The topic's name and the AES key both come from it
 *    (HMAC-SHA256 with two different labels): the topic cannot be guessed, and the server only ever
 *    sees random-looking text. Whoever holds the invite reads the group; writing still takes a
 *    curator's signature (encryption is not authorization: the log's signatures are checked as with
 *    a folder, so a key holder who is not a curator changes nothing).
 *  - What a member publishes is a packet: their [MemberFile] (a full snapshot of every event they
 *    know, or a delta of what the topic does not hold yet), gzipped, cut into pieces of [PIECE]
 *    bytes, each piece sealed on its own with AES-256-GCM (a random 96-bit nonce per message; the
 *    group, the packet and the piece's place are authenticated with it) and sent as one ntfy message
 *    under the server's 4 KB limit. A piece that does not open is dropped; a packet with a piece
 *    missing is skipped; the same piece twice, or pieces in any order, assemble the same packet.
 *  - ntfy keeps messages for a while only (ntfy.sh: about 12 hours). So every member, followers
 *    too, publishes a full snapshot of the whole signed log before the newest one on the topic
 *    goes ([NtfyTransport.refreshAfter]), and a delta in between. A member back after longer than the server
 *    keeps messages reads everything still there and catches up completely from any other member's
 *    next full snapshot. The merge is idempotent, so reading a message twice changes nothing.
 *  - A packet is at most [MAX_CHUNKS] messages (what every version reads). A log larger than that
 *    goes in several packets ([NtfyPacket.copy]), the newest songs first, each marked as a partial
 *    snapshot: versions up to 2.5.0 read each as they always did, this one also knows when it has them all.
 *  - A server takes so many messages a day (ntfy.sh: 250 for each internet connection). Once it
 *    refuses ([NtfyServer.LimitReached]) nothing more is sent to it until it says so
 *    ([NtfyLimits]): what the topic lacks stays known here ([NtfyState.waiting]) and goes with the
 *    first sync, or hourly look, after that. A whole copy that only renews an older one leaves
 *    room for the day's changes ([NtfyLimits.RENEWALS]).
 */

/** The group key's two uses, kept apart: the topic's name and the cipher's key. */
class NtfyKey(groupKey: ByteArray) {
    init { require(groupKey.size == 32) { "a group key is 32 bytes" } }

    /** 32 characters of [A-Za-z0-9_-]: a valid ntfy topic nobody guesses. */
    val topic: String = B64.encode(hmac(groupKey, "trackhop-ntfy-topic-1").copyOf(24))
    private val aes = SecretKeySpec(hmac(groupKey, "trackhop-ntfy-aes-1"), "AES")

    /** [plain] sealed: nonce (12 bytes), then the ciphertext and its 16-byte tag. */
    fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, aes, GCMParameterSpec(TAG_BITS, nonce))
        c.updateAAD(aad)
        return nonce + c.doFinal(plain)
    }

    /** What [sealed] holds, or null when it was not sealed with this key and [aad], or was changed since. */
    fun open(sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (sealed.size < NONCE + TAG_BITS / 8) return null
        return runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE))
            c.updateAAD(aad)
            c.doFinal(sealed, NONCE, sealed.size - NONCE)
        }.getOrNull()
    }

    companion object {
        const val NONCE = 12
        const val TAG_BITS = 128
        private val random = SecureRandom()

        fun of(text: String): NtfyKey? = B64.decode(text)?.takeIf { it.size == 32 }?.let { NtfyKey(it) }

        private fun hmac(key: ByteArray, label: String): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(label.toByteArray(Charsets.UTF_8))
    }
}

/** What one member publishes at once: their file, whole ([full]) or only what the topic lacks, and the other members' cards they relay. */
@Serializable
data class NtfyPacket(
    val v: Int = 1,
    val full: Boolean = false,
    /** A full snapshot cut to fit: it does not say the topic lacks what it leaves out. */
    val partial: Boolean = false,
    val file: MemberFile,
    /** Other members' signed cards, so a member who stays quiet is still listed for those who join later. */
    val cards: List<MemberCard> = emptyList(),
    /** A curator's word that the group's channel moved to another ntfy server. */
    val moved: NtfyMove? = null,
    /** A whole copy sent in several packets: its name, the same in each; blank for one packet by itself. */
    val copy: String = "",
    /** This packet's place among them, from 0. */
    val part: Int = 0,
    /** How many there are, said by the last one only (they may be sent hours apart, when the server's limit comes between). */
    val of: Int = 0,
)

/**
 * A curator's word, published on the old topic, that the group's channel moved to the ntfy server
 * at [server]: the same topic and key there, only the address changes. Signed by [by]; members
 * follow it only when [by] is a curator in their curators' list (see [SharedGroups.refresh]).
 * [signIn]: the new server needs sign-in (each member enters their own on the group's page).
 */
@Serializable
data class NtfyMove(val groupId: String, val server: String, val at: Long, val signIn: Boolean = false, val by: String = "", val sig: String = "") {
    fun signedBytes(): ByteArray = canon("trackhop-ntfy-move-1", groupId, server, at, signIn)
    fun signed(me: Identity): NtfyMove = copy(by = me.id).let { it.copy(sig = me.sign(it.signedBytes())) }
    fun wellFormed(): Boolean = KEY_TEXT.matches(by) && SIG_TEXT.matches(sig) && at > 0 && plain(server, 200) && NtfyServer.valid(server)
    fun verifies(): Boolean = signedBy(by, signedBytes(), sig)
}

/** A message as the server lists it; [expires]: when the server forgets it (s), 0 when it does not say. */
data class NtfyMessage(val id: String, val time: Long, val text: String, val expires: Long = 0)

/** Packets as ntfy messages and back. */
object NtfyWire {
    /** Plaintext bytes per message: sealed, in base64 and with its heading it is at most 4061 characters, under ntfy's 4096. */
    const val PIECE = 3000
    /** At most this many messages in one packet. */
    const val MAX_CHUNKS = 48
    /** A delta larger than this many messages goes as a full snapshot instead. */
    const val DELTA_CHUNKS = 8
    /** A log that needs several packets goes in packets of this many messages: what a refusal half way makes to send again. */
    const val PART_CHUNKS = 16
    /** A packet larger than this once unzipped is not read. */
    const val MAX_PACKET_BYTES = 8 * 1024 * 1024
    /** A message longer than this is not one of ours. */
    const val MAX_MESSAGE = 4096
    private const val TAG = "th1"
    private val SNAP = Regex("[A-Za-z0-9_-]{12}")

    val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private fun aad(groupId: String, snap: String, i: Int, n: Int) = canon("trackhop-ntfy-1", groupId, snap, i, n)

    fun newSnap(): String = B64.encode(ByteArray(9).also { SecureRandom().nextBytes(it) })

    fun pack(p: NtfyPacket): ByteArray = gzip(codec.encodeToString(NtfyPacket.serializer(), p).toByteArray(Charsets.UTF_8))

    fun unpack(b: ByteArray): NtfyPacket? = gunzip(b, MAX_PACKET_BYTES)?.let { raw ->
        runCatching { codec.decodeFromString(NtfyPacket.serializer(), raw.toString(Charsets.UTF_8)) }.getOrNull()
    }?.takeIf { it.v >= 1 && it.file.format >= 1 }

    /** [packed] as the texts of its messages, in order. */
    fun messages(key: NtfyKey, groupId: String, snap: String, packed: ByteArray): List<String> {
        val pieces = packed.toList().chunked(PIECE).map { it.toByteArray() }.ifEmpty { listOf(ByteArray(0)) }
        require(pieces.size <= MAX_CHUNKS) { "packet too large" }
        return pieces.mapIndexed { i, piece -> "$TAG.$snap.$i.${pieces.size}." + B64.encode(key.seal(piece, aad(groupId, snap, i, pieces.size))) }
    }

    /** A packet as it was assembled: the server time of its newest piece, and that piece's place among the messages read (times are whole seconds). */
    data class Assembled(val snap: String, val time: Long, val packet: NtfyPacket, val place: Int = 0)

    /**
     * The packets [messages] hold whole, oldest first. A message that is not ours, does not open
     * with [key], or contradicts another piece's count is ignored; a packet missing a piece too.
     */
    fun assemble(key: NtfyKey, groupId: String, messages: List<NtfyMessage>): List<Assembled> {
        class Parts(val n: Int) { val pieces = arrayOfNulls<ByteArray>(n); var time = 0L; var place = 0 }
        val bySnap = LinkedHashMap<String, Parts>()
        for ((place, m) in messages.withIndex()) {
            if (m.text.length > MAX_MESSAGE) continue
            val f = m.text.split('.')
            if (f.size != 5 || f[0] != TAG || !SNAP.matches(f[1])) continue
            val n = f[3].toIntOrNull()?.takeIf { it in 1..MAX_CHUNKS } ?: continue
            val i = f[2].toIntOrNull()?.takeIf { it in 0 until n } ?: continue
            val parts = bySnap.getOrPut(f[1]) { Parts(n) }
            if (parts.n != n || parts.pieces[i] != null) continue
            val plain = B64.decode(f[4])?.let { key.open(it, aad(groupId, f[1], i, n)) } ?: continue
            parts.pieces[i] = plain
            parts.time = maxOf(parts.time, m.time)
            parts.place = place
        }
        return bySnap.mapNotNull { (snap, parts) ->
            if (parts.pieces.any { it == null }) return@mapNotNull null
            val out = ByteArrayOutputStream()
            parts.pieces.forEach { out.write(it!!) }
            unpack(out.toByteArray())?.takeIf { it.file.card.groupId == groupId }?.let { Assembled(snap, parts.time, it, parts.place) }
        }.sortedWith(compareBy<Assembled> { it.time }.thenBy { it.place })
    }

    internal fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    internal fun gunzip(b: ByteArray, max: Int): ByteArray? = runCatching {
        GZIPInputStream(b.inputStream()).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > max) return null
            }
            out.toByteArray()
        }
    }.getOrNull()
}

/**
 * An ntfy server's two calls this transport makes; [auth], when the server needs sign-in, is the
 * member's own Authorization header ([authorization]), sent to that server only (no redirects).
 */
class NtfyServer(address: String, private val auth: String? = null) {
    private val base: HttpUrl = address.trim().trimEnd('/').toHttpUrlOrNull() ?: throw IOException("not an address")

    /** The server would not let this member in: no sign-in, or one it does not take (wrong, expired, without access to the topic). */
    class SignInRefused(code: Int) : IOException("HTTP $code: sign-in refused")

    /**
     * Too many messages or requests from this internet connection (HTTP 429). [passing]: only too
     * many at once, over in seconds; else a day's allowance. [retryS]: how long the server asks to wait, when it says.
     */
    class LimitReached(val passing: Boolean, val retryS: Long?, what: String) : IOException("HTTP 429: $what")

    private fun Request.Builder.signedIn(): Request.Builder = apply { auth?.let { header("Authorization", it) } }

    private fun check(res: okhttp3.Response) {
        if (res.code == 401 || res.code == 403) throw SignInRefused(res.code)
        if (res.code == 429) {
            val o = runCatching { Json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject }.getOrNull()
            val code = o?.get("code")?.jsonPrimitive?.longOrNull
            val wait = res.header("Retry-After")?.trim()?.toLongOrNull()?.takeIf { it in 0..MAX_WAIT_S }
            // Its codes: 42901 too many requests at once, 42908 the day's messages, 42905 the day's traffic.
            throw LimitReached(code == TOO_FAST || code == null && wait != null && wait <= 60, wait, "limit reached ($code)")
        }
        if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
    }

    /** [call], made again for a while when there were only too many requests at once. */
    private fun <T> patiently(call: () -> T): T {
        while (true) {
            try {
                return call()
            } catch (e: LimitReached) {
                val wait = (e.retryS ?: PAUSE_S).coerceAtLeast(1)
                if (!e.passing || waited + wait > PATIENCE_S) throw e
                waited += wait
                try { pause(wait * 1000) } catch (i: InterruptedException) { Thread.currentThread().interrupt(); throw e }
            }
        }
    }
    /** Seconds this object has waited in all: a run is not kept for ever. */
    private var waited = 0L

    /** Publishes [text] to [topic]; answers the message as the server has it, when it says. */
    fun publish(topic: String, text: String): NtfyMessage? = patiently {
        val req = Request.Builder().url(base.newBuilder().addPathSegment(topic).build()).header("User-Agent", "Trackhop")
            // Never handed on to a push service: the members poll.
            .header("X-Firebase", "no")
            .signedIn().post(text.toRequestBody(TEXT)).build()
        client.newCall(req).execute().use { res ->
            check(res)
            val o = runCatching { Json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject }.getOrNull()
            o?.get("time")?.jsonPrimitive?.longOrNull?.let { NtfyMessage("", it, "", o["expires"]?.jsonPrimitive?.longOrNull ?: 0) }
        }
    }

    /** The messages [topic] holds since [since] (seconds, or "all"), at most [MAX_POLL_BYTES] of them. */
    fun poll(topic: String, since: String): List<NtfyMessage> = patiently { read(topic, since) }

    private fun read(topic: String, since: String): List<NtfyMessage> {
        val url = base.newBuilder().addPathSegment(topic).addPathSegment("json").addQueryParameter("poll", "1").addQueryParameter("since", since).build()
        client.newCall(Request.Builder().url(url).header("User-Agent", "Trackhop").signedIn().get().build()).execute().use { res ->
            check(res)
            val source = res.body?.source() ?: return emptyList()
            val out = ArrayList<NtfyMessage>()
            var read = 0L
            // A line longer than [MAX_LINE] is skipped without being held whole.
            var skipping = false
            while (read < MAX_POLL_BYTES && !source.exhausted()) {
                val nl = source.indexOf('\n'.code.toByte(), 0, MAX_LINE)
                if (nl < 0 && source.request(MAX_LINE)) { source.skip(MAX_LINE); read += MAX_LINE; skipping = true; continue }
                val line = if (nl >= 0) source.readUtf8(nl).also { source.skip(1) } else source.readUtf8()
                read += line.length + 1
                if (skipping) { skipping = false; continue }
                val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                if (o["event"]?.jsonPrimitive?.contentOrNull != "message") continue
                val text = o["message"]?.jsonPrimitive?.contentOrNull ?: continue
                out += NtfyMessage(o["id"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["time"]?.jsonPrimitive?.longOrNull ?: 0, text, o["expires"]?.jsonPrimitive?.longOrNull ?: 0)
            }
            return out
        }
    }

    companion object {
        const val MAX_POLL_BYTES = 6L * 1024 * 1024
        /** Longer than this, a line holds no message of ours (they stay near 3 KB). */
        const val MAX_LINE = 16L * 1024
        /** ntfy's own code for "too many requests at once". */
        private const val TOO_FAST = 42901L
        /** ntfy.sh gives one request back every 5 seconds. */
        private const val PAUSE_S = 5L
        /** What one run waits in all for too many requests at once. */
        const val PATIENCE_S = 120L
        private const val MAX_WAIT_S = 48L * 3600
        /** Waits (ms); the tests move their clock instead. */
        @Volatile internal var pause: (Long) -> Unit = { Thread.sleep(it) }
        private val TEXT = "text/plain; charset=utf-8".toMediaType()

        private val client by lazy {
            OkHttpClient.Builder()
                .addInterceptor(com.xlollx.songport.net.Http.hostInterceptor)
                // The topic is the group's secret's offspring: never sent where the user did not point it.
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(40, TimeUnit.SECONDS)
                .callTimeout(90, TimeUnit.SECONDS)
                .build()
        }

        /** An address the app accepts for a server: http(s), with a host. */
        fun valid(address: String): Boolean {
            val a = address.trim()
            return a.length <= 200 && (a.startsWith("https://") || a.startsWith("http://")) && a.trimEnd('/').toHttpUrlOrNull() != null
        }

        /**
         * The Authorization header for a protected ntfy server: an access token ("tk_…") as Bearer,
         * else a user name and password as Basic; null when neither is given (or one is unusable).
         */
        fun authorization(token: String, user: String, password: String): String? {
            val t = token.trim()
            if (t.isNotEmpty()) return "Bearer $t".takeIf { validAuthorization(it) }
            val u = user.trim()
            if (u.isEmpty() || password.isEmpty() || ':' in u) return null
            return ("Basic " + java.util.Base64.getEncoder().encodeToString("$u:$password".toByteArray(Charsets.UTF_8))).takeIf { validAuthorization(it) }
        }

        /** A header value [authorization] makes: printable, one line, not too long. */
        fun validAuthorization(a: String): Boolean =
            a.length in 8..1024 && (a.startsWith("Bearer ") || a.startsWith("Basic ")) && a.substringAfter(' ').let { v -> v.isNotEmpty() && v.all { it.code in 0x21..0x7e } }

        /** The server's name as members see it ("ntfy.sh"). */
        fun hostOf(address: String): String = address.trim().trimEnd('/').toHttpUrlOrNull()?.host ?: address
    }
}

/**
 * What this device knows of the topic, kept between runs: where the next read starts, the newest
 * full snapshot on the topic, what the topic holds since then (so a delta carries only the rest),
 * and the members' cards to relay.
 */
@Serializable
data class NtfyState(
    /** The server time (s) of the newest message read; 0: read everything the server has. */
    val since: Long = 0,
    /** The server time (s) of the newest full snapshot known on the topic, and its packet. */
    val fullAt: Long = 0,
    val fullSnap: String = "",
    /** Fingerprints of the events, curators' lists and cards the topic holds since that snapshot. */
    val onTopic: Set<String> = emptySet(),
    /** The newest signed card of each member seen. */
    val cards: Map<String, MemberCard> = emptyMap(),
    /** How long the server keeps a message (s), as it says; 0: not said, ntfy's usual 12 hours. */
    val keeps: Long = 0,
    /** Something this member did has not gone out: the server took no more ([NtfyLimits] says until when). */
    val waiting: Boolean = false,
    /** A whole copy in several packets this device is sending: what went out already, to go on from there. */
    val sending: NtfyCopy? = null,
    /** The newest whole copy in several packets read from the topic, until all of it is there. */
    val reading: NtfyCopy? = null,
    /** The channel moved here, and the server it came from would not take the word yet: said again later. */
    val word: NtfyMove? = null,
    val wordFor: String = "",
)

/** A whole copy that takes several packets, as far as it is known ([NtfyPacket.copy]). */
@Serializable
data class NtfyCopy(
    val id: String,
    /** The server time (s) of its first packet, and of the newest seen. */
    val at: Long = 0,
    val last: Long = 0,
    /** The packets seen or sent, and how many there are (0: not known yet). */
    val parts: Set<Int> = emptySet(),
    val of: Int = 0,
    /** The fingerprints of what it held, and of what was sent after it began. */
    val held: Set<String> = emptySet(),
) {
    val whole: Boolean get() = of > 0 && parts.size >= of
}

/**
 * What each ntfy server still takes from this device today: how many messages it was sent (the
 * day counted in UTC, as ntfy does) and, once it refused, until when it is left alone. Per server,
 * for every group on it: the allowance is the internet connection's, not a group's.
 */
object NtfyLimits {
    /** On a server with a day's allowance, whole copies that only renew an older one stop here: the rest is for changes. ntfy.sh takes 250. */
    const val RENEWALS = 170
    /** Of what a server was seen to take in a day before it refused, the part for renewals. */
    private const val PART_FOR_RENEWALS = 0.7
    /** The servers known to have one; the tests add theirs. */
    @Volatile internal var metered: (String) -> Boolean = { it == "ntfy.sh" }

    @Serializable
    internal data class Server(
        val day: Long = 0, val sent: Int = 0, val until: Long = 0,
        /** How many it took on the day ([tookOn]) it last refused more; 0: it never did. */
        val took: Int = 0, val tookOn: Long = 0,
    )

    private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val serializer = kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), Server.serializer())
    private fun file(env: Env) = File(File(File(env.dataDir, "shared"), "ntfy"), "limits.json")
    private fun now() = SharedGroups.clock() / 1000

    private fun all(env: Env): Map<String, Server> = runCatching { codec.decodeFromString(serializer, file(env).readText()) }.getOrNull() ?: emptyMap()

    @Synchronized private fun change(env: Env, address: String, f: (Server) -> Server) {
        val host = NtfyServer.hostOf(address)
        val today = now() / DAY_S
        val s = all(env)
        val old = s[host]?.let { if (it.day == today) it else it.copy(day = today, sent = 0) } ?: Server(today)
        runCatching { com.xlollx.songport.data.AtomicFiles.write(file(env), codec.encodeToString(serializer, s + (host to f(old)))) }
    }

    fun sent(env: Env, address: String, messages: Int) { if (messages > 0) change(env, address) { s -> (s.sent + messages).let { s.copy(sent = it, took = if (it > s.took) 0 else s.took) } } }

    /** The server refused: left alone for as long as it asks, else until its new day (or ten minutes, when there were only too many requests at once). */
    fun refused(env: Env, address: String, e: NtfyServer.LimitReached) {
        val wait = e.retryS?.coerceAtLeast(60) ?: if (e.passing) 600 else (now() / DAY_S + 1) * DAY_S - now() + 60
        change(env, address) { s -> s.copy(until = now() + wait).let { if (e.passing || s.sent == 0) it else it.copy(took = s.sent, tookOn = s.day) } }
    }

    /** Until when (s) the server at [address] is left alone; null when it may be asked. */
    @Synchronized fun until(env: Env, address: String): Long? = all(env)[NtfyServer.hostOf(address)]?.until?.takeIf { it > now() }

    /** How many messages a day may go into renewals on the server at [address]. */
    @Synchronized fun forRenewals(env: Env, address: String): Int {
        val host = NtfyServer.hostOf(address)
        // One bad day is not for ever (others behind the same connection used it up): after a week it is tried whole again.
        val took = all(env)[host]?.takeIf { now() / DAY_S - it.tookOn <= TOOK_DAYS }?.took ?: 0
        return when {
            took > 0 -> minOf(RENEWALS, (took * PART_FOR_RENEWALS).toInt())
            metered(host) -> RENEWALS
            else -> Int.MAX_VALUE
        }
    }

    /** Whether [messages] more that only renew what is there fit in the day. */
    @Synchronized fun mayRenew(env: Env, address: String, messages: Int): Boolean {
        val sent = all(env)[NtfyServer.hostOf(address)]?.takeIf { it.day == now() / DAY_S }?.sent ?: 0
        // One larger than all that room goes when the day is new: it would never go otherwise.
        return messages <= forRenewals(env, address) - sent || sent == 0
    }

    private const val DAY_S = 24L * 3600
    private const val TOOK_DAYS = 7
}

/** An encrypted ntfy topic as a group's transport (see the top of this file). */
class NtfyTransport(
    private val env: Env, private val groupId: String, private val address: String, private val groupKey: String, private val auth: String? = null,
    /** The other members' cards go with this member's file; not where followers must not learn of each other. */
    private val relays: Boolean = true,
) : GroupTransport {
    private val key = NtfyKey.of(groupKey) ?: throw IOException("not a group key")
    private val server by lazy { NtfyServer(address, auth) }
    /** The last call was refused for its sign-in: said so, not as a server out of reach. */
    private var refused = false
    /** The last call was refused for the server's limit: said so, too. */
    private var limited = false

    /** The moves to another server ([NtfyMove]) the last read found, well formed and signed by their author (a curator or not: see [SharedGroups.refresh]). */
    var moves: List<NtfyMove> = emptyList()
        private set
    private var state = load(env, groupId)

    override fun readAll(first: Set<String>): List<MemberFile> {
        val since = if (state.since <= 0) "all" else (state.since - OVERLAP_S).coerceAtLeast(1).toString()
        val messages = signedIn { server.poll(key.topic, since) }
        val packets = bounded(NtfyWire.assemble(key, groupId, messages), first)
        var st = state.copy(
            since = maxOf(state.since, messages.maxOfOrNull { it.time } ?: 0),
            keeps = messages.lastOrNull { it.expires > it.time }?.let { it.expires - it.time } ?: state.keeps,
        )
        val cards = HashMap(st.cards)
        moves = packets.mapNotNull { it.packet.moved }.filter { it.groupId == groupId && it.wellFormed() && it.verifies() }.distinct()
        for (a in packets) {
            val fps = fingerprints(a.packet.file, a.packet.cards)
            // Of two in the same second, the one the server lists last.
            val newer = a.time > st.fullAt || a.time == st.fullAt && a.snap != st.fullSnap
            st = when {
                a.packet.full && a.packet.copy.isNotEmpty() -> st.with(a, fps)
                a.packet.full && !a.packet.partial && newer -> st.copy(fullAt = a.time, fullSnap = a.snap, onTopic = fps)
                // A copy cut short by a version up to 2.5.0: it says nothing of what it leaves out.
                a.packet.full && newer -> st.copy(onTopic = st.onTopic + fps, fullAt = a.time, fullSnap = a.snap)
                else -> st.copy(onTopic = st.onTopic + fps, reading = st.reading?.let { it.copy(held = it.held + fps) })
            }
            for (c in a.packet.cards + a.packet.file.card) {
                if (c.groupId != groupId || !c.wellFormed() || !SigCache.verified(c)) continue
                val old = cards[c.member]
                if (old == null || c.at > old.at || c.at == old.at && c.sig > old.sig) cards[c.member] = c
            }
        }
        if (st.onTopic.size > MAX_FINGERPRINTS) st = st.copy(onTopic = emptySet(), fullAt = 0)
        // Kept for the publish that follows: a read that is not merged and saved is read again.
        state = st.copy(cards = cards.values.sortedByDescending { it.at }.take(MAX_CARDS).associateBy { it.member })
        return packets.flatMap { a -> listOf(a.packet.file) + a.packet.cards.filter { it.groupId == groupId && it.wellFormed() }.map { MemberFile(card = it) } }
    }

    /** One packet of a whole copy sent in several: all of them here, the topic holds what they held, as after a copy in one packet. */
    private fun NtfyState.with(a: NtfyWire.Assembled, fps: Set<String>): NtfyState {
        val p = a.packet
        if (p.part < 0 || p.of < 0) return copy(onTopic = onTopic + fps)
        // Read before (each read starts a little back), and all there: nothing to count again.
        if (fullSnap == p.copy) return copy(onTopic = onTopic + fps)
        val old = reading?.takeIf { it.id == p.copy } ?: reading?.takeIf { it.last > a.time }?.let { return copy(onTopic = onTopic + fps) } ?: NtfyCopy(p.copy, a.time)
        val now = old.copy(at = minOf(old.at, a.time), last = maxOf(old.last, a.time), parts = old.parts + p.part, of = maxOf(old.of, p.of), held = old.held + fps)
        return if (now.whole && now.at >= fullAt) copy(fullAt = now.at, fullSnap = now.id, onTopic = now.held, reading = null)
        else copy(onTopic = onTopic + fps, reading = now)
    }

    /**
     * The same bounds as a folder's ([FolderTransport.readAll]): at most [FolderTransport.MAX_FILES]
     * packets, the known members' and the newest first, none with more than
     * [FolderTransport.MAX_EVENTS] events or [RELAYED_CARDS] cards, [FolderTransport.MAX_UNIQUE]
     * different events in all, an event found in several packets one object in memory. Answered
     * oldest first, the order they were sent in.
     */
    private fun bounded(packets: List<NtfyWire.Assembled>, first: Set<String>): List<NtfyWire.Assembled> {
        val one = HashMap<SharedEvent, SharedEvent>()
        val out = ArrayList<NtfyWire.Assembled>()
        val candidates = packets.filter { it.packet.file.events.size <= FolderTransport.MAX_EVENTS && it.packet.cards.size <= RELAYED_CARDS }
            .sortedWith(compareBy<NtfyWire.Assembled> { it.packet.file.card.member !in first }.thenByDescending { it.time }.thenBy { it.snap })
            .take(FolderTransport.MAX_FILES)
        for (a in candidates) {
            if (one.size > FolderTransport.MAX_UNIQUE) break
            out += a.copy(packet = a.packet.copy(file = a.packet.file.copy(events = a.packet.file.events.map { e -> one.getOrPut(e) { e } })))
        }
        return out.sortedWith(compareBy<NtfyWire.Assembled> { it.time }.thenBy { it.place })
    }

    override fun publish(member: String, file: MemberFile, written: Int): Int {
        val now = clock() / 1000
        val missing = file.events.filter { fp(it.sig) !in state.onTopic }
        val relayed = if (relays) state.cards.values.filter { it.member != member }.sortedByDescending { it.at }.take(RELAYED_CARDS) else emptyList()
        val missingCards = relayed.filter { fp(it.sig) !in state.onTopic }
        val news = missing.isNotEmpty() || missingCards.isNotEmpty() || listOfNotNull(file.card.sig, file.roster?.sig).any { fp(it) !in state.onTopic }
        val due = now - state.fullAt >= refreshAfter(env, groupId, state) && state.reading?.takeIf { it.id != state.sending?.id && now - it.last < OTHERS_S } == null
        // Someone else's whole copy came meanwhile: this one is not needed any more.
        if (!due && state.sending != null) state = state.copy(sending = null)
        try {
            if (news || due) {
                NtfyLimits.until(env, address)?.let { throw NtfyServer.LimitReached(false, it - now, "left alone until then") }
                val delta = if (missing.size == file.events.size) null else NtfyWire.pack(NtfyPacket(file = file.copy(events = missing), cards = missingCards))
                val small = delta != null && (delta.size <= NtfyWire.DELTA_CHUNKS * NtfyWire.PIECE || missing.size * 2 <= file.events.size)
                val whole by lazy { NtfyWire.pack(NtfyPacket(full = true, file = file, cards = relayed)) }
                val length by lazy { whole.size / NtfyWire.PIECE + 1 }
                // Larger than what a day takes: a few packets a day, for as many days as it needs.
                val days = due && length > minOf(NtfyLimits.RENEWALS, NtfyLimits.forRenewals(env, address))
                // Begun so long ago that its first packets are going from the server: begun again, when a day is enough for it.
                if (due && !days && (state.sending?.at ?: 0) > 0 && now - state.sending!!.at >= refreshAfter(env, groupId, state)) state = state.copy(sending = null)
                val renew = due && (state.fullAt == 0L || NtfyLimits.mayRenew(env, address, if (days) NtfyWire.PART_CHUNKS else length))
                when {
                    !renew && !news -> {}
                    renew || !small && (missing.isNotEmpty() || delta == null) -> {
                        // What the topic lacks goes before a copy in several packets: the day's allowance may end half way.
                        if (news && small && whole.size > NtfyWire.MAX_CHUNKS * NtfyWire.PIECE) changes(file, missing, missingCards)
                        whole(file, relayed, whole, days)
                    }
                    else -> changes(file, missing, missingCards)
                }
            }
            state = state.copy(waiting = false)
        } catch (e: NtfyServer.LimitReached) {
            // Nothing is lost: what the topic lacks is known, and goes when the server takes messages again.
            if (NtfyLimits.until(env, address) == null) NtfyLimits.refused(env, address, e)
            val out = file.events.all { fp(it.sig) in state.onTopic } && fp(file.card.sig) in state.onTopic && (file.roster == null || fp(file.roster.sig) in state.onTopic)
            state = state.copy(waiting = !out)
            env.log("shared", "${NtfyServer.hostOf(address)} takes no more for now (${e.message}): ${if (out) "the whole copy" else "the changes"} of the group wait")
        }
        sayWord(file.card)
        save(env, groupId, state)
        return written
    }

    /** Everything this member knows: [packed] in one packet when it fits, else in several, going on from where a refusal stopped it; [days]: larger than a day's allowance. */
    private fun whole(file: MemberFile, relayed: List<MemberCard>, packed: ByteArray, days: Boolean) {
        if (state.sending == null && packed.size <= NtfyWire.MAX_CHUNKS * NtfyWire.PIECE) {
            val snap = NtfyWire.newSnap()
            val time = send(packed, snap)
            // Where the next read starts does not move: what others sent since the last read is still to read.
            state = state.copy(fullAt = time, fullSnap = snap, onTopic = fingerprints(file, relayed), reading = null)
            return
        }
        var copy = state.sending ?: NtfyCopy(NtfyWire.newSnap())
        // The newest songs first, what was taken out last: whoever joins half way sees the most.
        var rest = file.events.filter { fp(it.sig) !in copy.held }.sortedWith(compareBy<SharedEvent> { if (it.adds) 0 else 1 }.thenByDescending { it.at }.thenBy { it.id })
        do {
            val i = copy.parts.size
            val cards = if (i == 0) relayed else emptyList()
            val (n, bytes) = fitting(rest) { events, last ->
                NtfyPacket(full = true, partial = true, file = file.copy(events = events), cards = cards, copy = copy.id, part = i, of = if (last) i + 1 else 0)
            }
            val time = send(bytes)
            val fps = fingerprints(file.copy(events = rest.take(n)), cards)
            copy = copy.copy(at = if (copy.at == 0L) time else copy.at, last = time, parts = copy.parts + i, of = if (n == rest.size) i + 1 else 0, held = copy.held + fps)
            rest = rest.drop(n)
            state = state.copy(onTopic = state.onTopic + fps, sending = copy)
            save(env, groupId, state)
            // A renewal of many days: the rest of today's allowance is for changes. Songs nobody has been sent yet are changes: they go now.
            if (rest.isNotEmpty() && days && state.fullAt > 0 && rest.all { fp(it.sig) in state.onTopic } && !NtfyLimits.mayRenew(env, address, NtfyWire.PART_CHUNKS)) return
        } while (rest.isNotEmpty())
        state = state.copy(fullAt = copy.at, fullSnap = copy.id, onTopic = copy.held, sending = null, reading = null)
    }

    /** What the topic lacks, in as many packets as it takes; each kept as sent at once. */
    private fun changes(file: MemberFile, missing: List<SharedEvent>, cards: List<MemberCard>) {
        var rest = missing
        var first = cards
        do {
            val (n, bytes) = fitting(rest) { events, _ -> NtfyPacket(file = file.copy(events = events), cards = first) }
            send(bytes)
            val fps = fingerprints(file.copy(events = rest.take(n)), first)
            state = state.copy(onTopic = state.onTopic + fps, sending = state.sending?.let { it.copy(held = it.held + fps) })
            save(env, groupId, state)
            rest = rest.drop(n)
            first = emptyList()
        } while (rest.isNotEmpty())
    }

    /** How many of [events] fit in one packet of [NtfyWire.PART_CHUNKS] messages, and that packet; [packet] is told whether they are the last. */
    private fun fitting(events: List<SharedEvent>, packet: (List<SharedEvent>, Boolean) -> NtfyPacket): Pair<Int, ByteArray> {
        val room = NtfyWire.PART_CHUNKS * NtfyWire.PIECE
        var n = events.size
        while (true) {
            val bytes = NtfyWire.pack(packet(events.take(n), n == events.size))
            if (bytes.size <= room || n <= 1) return n to bytes
            n = minOf(n - 1, (n * 0.97 * room / bytes.size).toInt()).coerceAtLeast(1)
        }
    }

    /** The word of a move the old server would not take ([NtfyState.word]), said there again; a week, then the old topic has no one left. */
    private fun sayWord(card: MemberCard) {
        val word = state.word ?: return
        val done = clock() - word.at > WORD_MS || NtfyLimits.until(env, state.wordFor) == null &&
            runCatching { NtfyTransport(env, groupId, state.wordFor, groupKey).announce(card, word) }.isSuccess
        if (done) state = state.copy(word = null, wordFor = "")
    }
    /** The card alone in a small packet: never the snapshot [publish] would send on a quiet topic. */
    override fun introduce(card: MemberCard) {
        send(NtfyWire.pack(NtfyPacket(file = MemberFile(card = card))))
        keep()
    }

    override fun keep() = save(env, groupId, state)

    override fun unreachable(env: Env, group: SharedGroup): String =
        env.text(if (refused) "shared_error_ntfy_signin" else if (limited) "shared_error_ntfy_limit" else "shared_error_server", group.folderName.ifBlank { NtfyServer.hostOf(address) })

    private fun <T> signedIn(call: () -> T): T = try {
        call().also { refused = false; limited = false }
    } catch (e: NtfyServer.SignInRefused) {
        refused = true
        throw e
    } catch (e: NtfyServer.LimitReached) {
        limited = true
        throw e
    }

    /** [move], said on this topic by [card]'s member: the members still reading here follow it. */
    fun announce(card: MemberCard, move: NtfyMove) {
        send(NtfyWire.pack(NtfyPacket(file = MemberFile(card = card), moved = move)))
    }

    /** [packed] as messages on the topic; answers the server time of the last. */
    private fun send(packed: ByteArray, snap: String = NtfyWire.newSnap()): Long {
        var time = clock() / 1000
        var sent = 0
        try {
            for (m in NtfyWire.messages(key, groupId, snap, packed)) {
                signedIn { server.publish(key.topic, m) }?.let {
                    time = it.time
                    if (it.expires > it.time) state = state.copy(keeps = it.expires - it.time)
                }
                sent++
            }
        } catch (e: NtfyServer.LimitReached) {
            // Counted before it is said: how many it took today is what it takes in a day.
            NtfyLimits.sent(env, address, sent); sent = 0
            NtfyLimits.refused(env, address, e)
            throw e
        } finally {
            NtfyLimits.sent(env, address, sent)
        }
        return time
    }

    companion object {
        /** ntfy's usual time for a message. */
        private const val KEPT_S = 12L * 3600
        /** Renewed by the usual runs, one every 6 hours: this long before the server forgets it. */
        private const val RUNS_S = 7L * 3600
        /** Another member is sending a whole copy: this long after its last packet it is left to them. */
        private const val OTHERS_S = 30L * 60
        private const val WORD_MS = 7L * 24 * 3600 * 1000

        /**
         * A full snapshot older than this (s) is published again before the server forgets it: after 5 hours
         * of ntfy.sh's 12 with a run every 6; after 9 when the hourly look ([GroupNews]) can do it too.
         * Whoever joins says who they are, one message, and leaves a copy younger than that alone.
         */
        internal fun refreshAfter(env: Env, groupId: String, s: NtfyState): Long {
            val kept = s.keeps.takeIf { it > 0 } ?: KEPT_S
            val runs = maxOf(kept * 5 / 12, kept - RUNS_S)
            val looked = GroupNews.comesBack(env.store.data, groupId, clock())
            return if (looked) maxOf(runs, kept * 3 / 4) else runs
        }

        /** Something of [group] can go out now: a change that waited for the server's limit, or a whole copy to renew. */
        fun wantsOut(env: Env, group: SharedGroup): Boolean {
            if (group.transport != Invite.NTFY || NtfyLimits.until(env, group.folder) != null) return false
            val s = load(env, group.id)
            return s.waiting || s.sending != null || s.word != null || s.fullAt > 0 && clock() / 1000 - s.fullAt >= refreshAfter(env, group.id, s)
        }

        /** Changes of this member that wait for the server's limit: when (ms) they can go; null when nothing waits. */
        fun waitsUntil(env: Env, group: SharedGroup): Long? =
            if (group.transport != Invite.NTFY || !load(env, group.id).waiting) null
            else (NtfyLimits.until(env, group.folder) ?: (clock() / 1000)) * 1000

        /** The word of [move], which the server at [old] would not take now, said there again by the next syncs. */
        internal fun sayLater(env: Env, groupId: String, old: String, move: NtfyMove) =
            save(env, groupId, load(env, groupId).copy(word = move, wordFor = old))

        /** Each read starts this much before the newest message seen: a packet sent while the last read ran is read whole. */
        const val OVERLAP_S = 15L * 60
        const val MAX_FINGERPRINTS = 100_000
        const val MAX_CARDS = 200
        const val RELAYED_CARDS = 50

        /** The clock (ms); the group's, so tests move both. */
        internal val clock: () -> Long get() = SharedGroups.clock

        private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        private fun fp(sig: String) = sig.take(22)

        private fun fingerprints(file: MemberFile, cards: List<MemberCard>): Set<String> =
            (file.events.map { it.sig } + listOfNotNull(file.card.sig, file.roster?.sig) + cards.map { it.sig }).filter { it.isNotEmpty() }.mapTo(HashSet()) { fp(it) }

        private fun file(env: Env, groupId: String) = File(File(File(env.dataDir, "shared"), "ntfy"), "$groupId.json")

        fun load(env: Env, groupId: String): NtfyState =
            runCatching { codec.decodeFromString(NtfyState.serializer(), file(env, groupId).readText()) }.getOrNull() ?: NtfyState()

        private fun save(env: Env, groupId: String, s: NtfyState) {
            com.xlollx.songport.data.AtomicFiles.write(file(env, groupId), codec.encodeToString(NtfyState.serializer(), s))
        }

        fun forget(env: Env, groupId: String) { file(env, groupId).delete() }

        /** [s] kept again (a move undone). */
        fun restore(env: Env, groupId: String, s: NtfyState) = save(env, groupId, s)
    }
}
