package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.add
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * "Use from your phone" on Trackhop Desktop: whether it is on, on which networks, the password, the
 * pairing codes and the phones let in, kept in phone.json in the data folder (readable by its user
 * only). Codes, sessions and the password are kept as hashes: the file opens nothing. Off, which is
 * how it starts, there is no file. The sockets are PhoneDoor's; why it is so, in
 * docs-dev/phone-access.md.
 */
internal class PhoneAccess(private val dataDir: File, private val clock: () -> Long = System::currentTimeMillis, private val log: (String) -> Unit = {}) {
    /** Where a phone comes in from: the home network (http), or its owner's tailnet (https). A session is good for one of the two. */
    enum class Side { HOME, AWAY }

    class Phone(
        val id: String, val name: String, val side: Side, val created: Long,
        @Volatile var seen: Long, @Volatile var from: String,
        /** When the cookie was last sent, to renew it before the browser drops it. */
        @Volatile var cookieAt: Long,
        /** SHA-256 of each session this phone holds: its browser's, and its home-screen app's. */
        val sessions: List<String>,
    )

    class Network(val id: String, val label: String)

    /** A pairing code: [long] in the QR code, [short] to type; one use of either ends both. */
    class Code(val long: String, val short: String, val until: Long) { @Volatile var usedBy: String? = null }

    /** What a phone gets on its way in: its session (for the cookie) and the one-time code of its home-screen app. */
    class Entry(val phone: Phone, val session: String, val home: String)

    private class Password(val salt: String, val rounds: Int, val hash: String)
    private class Handoff(val hash: String, val phone: String, val until: Long)

    @Volatile var on = false; private set
    @Volatile var away = false; private set
    /** The person's Tailscale name, accepted as a Host while [away]. */
    @Volatile var awayName: String? = null; private set
    @Volatile var port = 0; private set
    @Volatile var networks: List<Network> = emptyList(); private set
    @Volatile var phones: List<Phone> = emptyList(); private set
    @Volatile private var password: Password? = null
    @Volatile private var code: Code? = null
    private var handoffs: List<Handoff> = emptyList()
    @Volatile private var savedAt = 0L
    /** The person's words when phone.json does not hold what is in force now, or null: shown on the page until a write works. */
    @Volatile var unsaved: String? = null; private set

    private val file get() = File(dataDir, FILE)
    /** Wrong passwords and typed codes, as the server's own sign-in counts them. */
    val limit = LoginLimit(clock)

    init { read() }

    val hasPassword: Boolean get() = password != null

    // ------------------------------------------------------------------ the switch

    @Synchronized fun turnOn(port: Int) { this.port = port; on = true; save(); log("use from your phone: on, port $port") }

    /** The phones stay in the list for the next time; codes not used yet are gone. */
    @Synchronized fun turnOff() { on = false; code = null; handoffs = emptyList(); saveOrClose(); log("use from your phone: off") }

    @Synchronized fun setAway(on: Boolean, name: String?) {
        awayName = name ?: awayName
        away = on && awayName != null
        if (away) save() else saveOrClose()
        log("use from your phone: away from home " + if (away) "on" else "off")
    }

    @Synchronized fun allow(id: String, label: String) {
        if (networks.none { it.id == id }) networks = (networks + Network(id, label)).takeLast(MAX_NETWORKS)
        save()
    }

    @Synchronized fun forgetNetwork(id: String) { networks = networks.filter { it.id != id }; saveOrClose() }

    // ------------------------------------------------------------------ the password

    /** Why [typed] cannot be the password, or null when it can. */
    fun passwordProblem(typed: String): String? = when {
        typed.length < MIN_PASSWORD -> "The password needs at least $MIN_PASSWORD characters."
        typed.length > 200 -> "That password is too long."
        easy(typed) -> "That password is easy to guess: use the proposed one, or a few unrelated words."
        else -> null
    }

    /** What is left of [typed] without the words, years and runs everybody tries first is too little to be a password. */
    private fun easy(typed: String): Boolean {
        if (typed.toSet().size < 6 || Regex("password|trackhop|12345678|qwerty", RegexOption.IGNORE_CASE).containsMatchIn(typed)) return true
        // As typed, and with the usual swaps read back ("l3tm31n").
        return listOf(typed.lowercase(), typed.lowercase().map { LEET[it] ?: it }.joinToString("")).any { t ->
            var rest = t
            for (w in COMMON) rest = rest.replace(w, " ")
            rest = Regex("""(?:19|20)\d\d|(\S)\1{2,}|\d{1,8}$""").replace(rest, " ")
            rest.count { it.isLetterOrDigit() } < 6 || rest.filter { !it.isWhitespace() }.toSet().size < 5
        }
    }

    fun setPassword(typed: String) = synchronized(hashing) { password = hashed(typed); save() }

    private fun hashed(typed: String): Password {
        val salt = ByteArray(16).also(random::nextBytes)
        return Password(b64(salt), ROUNDS, b64(derive(typed, salt, ROUNDS)))
    }

    /**
     * One at a time, on a lock of its own (the phones already in do not wait for it): each takes a few
     * tenths of a second on purpose. A password kept with fewer rounds, by an older version, is kept
     * again with today's now that it is known.
     */
    private fun isPassword(typed: String): Boolean = synchronized(hashing) {
        val p = password ?: return false
        if (typed.length > 200) return false
        if (!MessageDigest.isEqual(derive(typed, Base64.getUrlDecoder().decode(p.salt), p.rounds), Base64.getUrlDecoder().decode(p.hash))) return false
        if (p.rounds < ROUNDS) { password = hashed(typed); save() }
        true
    }
    private val hashing = Any()

    private fun derive(typed: String, salt: ByteArray, rounds: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(typed.toCharArray(), salt, rounds, 256)).encoded

    // ------------------------------------------------------------------ the way in

    /** A new pairing code; the one before it stops working. */
    @Synchronized fun newCode(): Code = Code(token(16), word(8), clock() + CODE_MS).also { code = it }

    /** The code on show: still good, or used a moment ago ([Code.usedBy]); null when there is none. */
    fun shownCode(): Code? = code?.takeIf { it.until > clock() }

    /** "Done": a code nobody used is good for nothing any more. */
    @Synchronized fun dropCode() { code = null }

    private fun liveCode(): Code? = shownCode()?.takeIf { it.usedBy == null }

    /** True while [long] would let a phone in; looking does not use it. */
    fun goodCode(long: String?): Boolean = long != null && liveCode()?.let { same(it.long, long) } == true

    /** The QR code's way: once. */
    @Synchronized fun pair(long: String?, name: String, side: Side, from: String): Entry? {
        val c = liveCode() ?: return null
        if (!on || long == null || !same(c.long, long)) return null
        c.usedBy = clean(name)
        return enter(name, side, from, "its code")
    }

    /** The typed way: the short code, or the password. The caller asks [limit] first. */
    fun signIn(typed: String, name: String, side: Side, from: String): Entry? {
        synchronized(this) {
            val c = liveCode()
            if (on && c != null && same(c.short, typed.uppercase().filter { it.isLetterOrDigit() })) { c.usedBy = clean(name); return enter(name, side, from, "the typed code") }
        }
        if (!on || !isPassword(typed)) return null
        return enter(name, side, from, "the password")
    }

    @Synchronized private fun enter(name: String, side: Side, from: String, how: String): Entry {
        val now = clock()
        val session = token(32)
        val p = Phone(token(9), clean(name), side, now, now, from, now, listOf(PhoneNetwork.sha256(session)))
        // Too many (somebody signing in over and over): the one not seen for longest goes.
        phones = (phones.filter { alive(it) } + p).sortedByDescending { it.seen }.take(MAX_PHONES)
        val home = token(16)
        handoffs = handoffs.filter { it.until > now }.takeLast(MAX_PHONES) + Handoff(PhoneNetwork.sha256(home), p.id, now + HANDOFF_MS)
        save()
        // The log goes into problem reports: the phone by its number, not by the name or the address a person gave it.
        log("use from your phone: phone ${p.id.take(4)} let in with $how, ${if (side == Side.HOME) "at home" else "through Tailscale"}")
        return Entry(p, session, home)
    }

    /** The home-screen app of a phone just let in, with the one-time code its icon carries: a session of its own, of the same phone. */
    @Synchronized fun handoff(home: String?, side: Side): Pair<Phone, String>? {
        val h = home?.let { PhoneNetwork.sha256(it) } ?: return null
        val found = handoffs.firstOrNull { same(it.hash, h) && it.until > clock() } ?: return null
        val p = phones.firstOrNull { it.id == found.phone && it.side == side && alive(it) } ?: return null
        handoffs = handoffs - found
        val session = token(32)
        val both = Phone(p.id, p.name, p.side, p.created, clock(), p.from, clock(), (p.sessions + PhoneNetwork.sha256(session)).takeLast(3))
        phones = phones.map { if (it.id == p.id) both else it }
        save()
        return both to session
    }

    fun goodHandoff(home: String?): Boolean = home?.let { PhoneNetwork.sha256(it) }?.let { h -> synchronized(this) { handoffs.any { same(it.hash, h) && it.until > clock() } } } == true

    /** The phone whose session this is, seen now; null for none, an old one, or one of the other side. */
    fun phone(session: String?, side: Side, from: String): Phone? {
        if (!on || session.isNullOrEmpty() || session.length > 100) return null
        val h = PhoneNetwork.sha256(session)
        val p = phones.firstOrNull { it.side == side && it.sessions.any { s -> same(s, h) } }?.takeIf { alive(it) } ?: return null
        p.seen = clock(); p.from = from
        // Written now and then: the list says when a phone was last here, to the quarter of an hour.
        if (clock() - savedAt > 15 * 60_000L) save()
        return p
    }

    /** True once a day for each phone: time to send its cookie again. */
    @Synchronized fun renews(p: Phone): Boolean = (clock() - p.cookieAt > DAY).also { if (it) { p.cookieAt = clock(); save() } }

    @Synchronized fun signOut(id: String) {
        phones.firstOrNull { it.id == id }?.let { log("use from your phone: phone ${it.id.take(4)} signed out") }
        phones = phones.filter { it.id != id }
        handoffs = handoffs.filter { it.phone != id }
        saveOrClose()
    }

    @Synchronized fun signOutAll() { phones = emptyList(); handoffs = emptyList(); code = null; saveOrClose(); log("use from your phone: every phone signed out") }

    // ------------------------------------------------------------------ the wrong tries

    /** Codes and passwords that were not good, since Trackhop started: for the page. */
    class Tries(val count: Int, val from: String, val at: Long)
    @Volatile var tries: Tries? = null; private set
    private val toldAt = HashMap<String, Long>()

    @Synchronized fun wrongTry(from: String, side: Side) {
        val now = clock()
        tries = Tries((tries?.count ?: 0) + 1, from, now)
        // One line an hour for each device: enough to see it happened, never a full log.
        if ((toldAt[from] ?: 0) + 3_600_000L > now) return
        if (toldAt.size > 200) toldAt.clear()
        toldAt[from] = now
        log("use from your phone: a wrong code or password, ${if (side == Side.HOME) "at home" else "through Tailscale"} (${tries?.count} since Trackhop started; the page says from where)")
    }

    fun livePhones(): List<Phone> = phones.filter { alive(it) }.sortedByDescending { it.seen }

    private fun alive(p: Phone): Boolean = clock().let { now -> now - p.seen < IDLE_MS && now - p.created < LIFE_MS }

    // ------------------------------------------------------------------ the file

    /** A file that cannot be read whole counts as off, with nobody in: never half on. */
    private fun read() {
        val o = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return
        runCatching {
            fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
            fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull ?: 0L
            fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }
            val pw = (o["password"] as? JsonObject)?.let { Password(it.s("salt")!!, (it["rounds"] as JsonPrimitive).intOrNull!!, it.s("hash")!!) }
            val nets = o.list("networks").map { Network(it.s("id")!!, it.s("label").orEmpty()) }
            val list = o.list("phones").map { p ->
                Phone(p.s("id")!!, p.s("name").orEmpty(), Side.valueOf(p.s("side")!!), p.l("created"), p.l("seen"), p.s("from").orEmpty(), p.l("cookieAt"),
                    (p["sessions"] as JsonArray).map { (it as JsonPrimitive).contentOrNull!! })
            }
            val p = (o["port"] as JsonPrimitive).intOrNull!!
            password = pw; networks = nets; phones = list; port = p
            awayName = Tailnet.name(o.s("awayName"))
            on = (o["on"] as? JsonPrimitive)?.booleanOrNull == true && pw != null && p in 1..65535
            away = (o["away"] as? JsonPrimitive)?.booleanOrNull == true && awayName != null
        }.onFailure { password = null; networks = emptyList(); phones = emptyList(); on = false; away = false; log("use from your phone: $FILE could not be read, so it is off") }
    }

    /** True when phone.json holds what is in force now; else [unsaved] says so. */
    @Synchronized private fun save(): Boolean {
        savedAt = clock()
        val text = buildJsonObject {
            put("on", on); put("port", port); put("away", away); awayName?.let { put("awayName", it) }
            password?.let { p -> put("password", buildJsonObject { put("salt", p.salt); put("rounds", p.rounds); put("hash", p.hash) }) }
            putJsonArray("networks") { networks.forEach { n -> addJsonObject { put("id", n.id); put("label", n.label) } } }
            putJsonArray("phones") {
                phones.forEach { p ->
                    addJsonObject {
                        put("id", p.id); put("name", p.name); put("side", p.side.name); put("created", p.created); put("seen", p.seen); put("from", p.from); put("cookieAt", p.cookieAt)
                        putJsonArray("sessions") { p.sessions.forEach { add(it) } }
                    }
                }
            }
        }.toString()
        // Something else may hold the file for a moment (an antivirus, a backup program, on Windows).
        var failure: Exception? = null
        for (attempt in 1..TRIES) {
            try { writePrivate(file, text); unsaved = null; return true } catch (e: Exception) { failure = e }
            if (attempt < TRIES) Thread.sleep(150)
        }
        log("use from your phone: $FILE could not be written: ${failure?.message}")
        unsaved = "Trackhop could not write in its data folder (is the disk full, or does another program hold $FILE?). What you changed works now, but Trackhop's next start would find it as it was before. Make room, then open this page again: it tries once more."
        return false
    }

    /**
     * What takes something away (off, a phone signed out, a network forgotten) must not come back with a
     * restart: where the file cannot be written it is deleted. Without it Trackhop starts with this off
     * and nobody in.
     */
    private fun saveOrClose() {
        if (save()) return
        if (!file.delete() && file.exists()) { log("use from your phone: $FILE could not be deleted either"); return }
        unsaved = "Trackhop could not write in its data folder (is the disk full?), so it deleted $FILE instead. What you changed works now; after Trackhop's next start “Use from your phone” is off and no phone is let in. Make room, then open this page again: it tries once more."
    }

    /** Tried again, when the person looks at the page. */
    fun saveAgain() { if (unsaved != null) save() }

    companion object {
        const val FILE = "phone.json"
        const val MIN_PASSWORD = 12
        const val CODE_MS = 5 * 60_000L
        const val HANDOFF_MS = 15 * 60_000L
        private const val DAY = 86_400_000L
        /** Without use, a phone is signed out after this; with use, after [LIFE_MS]. */
        const val IDLE_MS = 30 * DAY
        const val LIFE_MS = 180 * DAY
        private const val MAX_PHONES = 20
        private const val MAX_NETWORKS = 20
        /** OWASP's number for PBKDF2 with HMAC-SHA-256. The file says its own, so a password kept with fewer still opens. */
        const val ROUNDS = 600_000
        private const val TRIES = 4
        private val LEET = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's', '!' to 'i')
        /** What a guesser tries first, besides what is refused outright. */
        private val COMMON = listOf(
            "iloveyou", "letmein", "welcome", "monkey", "dragon", "football", "baseball", "basketball", "superman", "batman", "sunshine", "princess", "master", "shadow", "michael", "jordan",
            "admin", "administrator", "login", "secret", "changeme", "default", "guest", "internet", "computer", "iphone", "android", "samsung", "google", "spotify", "youtube", "deezer", "tidal", "music", "playlist",
            "juventus", "inter", "milan", "napoli", "barcelona", "realmadrid", "liverpool", "chelsea", "arsenal", "asdfgh", "zxcvbn", "azerty", "qazwsx", "abcdef", "abc", "hello", "summer", "winter", "spring", "autumn",
            "january", "february", "ciao", "amore", "tiamo", "passwort", "motdepasse", "contrasena", "senha", "love", "home", "house", "family", "casa",
        )
        /** No 0/O, 1/I/L, U/V: read from a screen, typed on a phone. */
        private const val LETTERS = "ABCDEFGHJKMNPQRSTWXYZ23456789"
        private val random = SecureRandom()

        private fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
        fun token(bytes: Int): String = b64(ByteArray(bytes).also(random::nextBytes))
        fun word(n: Int): String = (1..n).map { LETTERS[random.nextInt(LETTERS.length)] }.joinToString("")
        /** "k7mq-w2xp-…": twenty letters and numbers, about 97 bits. */
        fun proposedPassword(): String = (1..5).joinToString("-") { word(4).lowercase() }
        private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
        private fun clean(name: String) = name.filter { !it.isISOControl() }.trim().take(40).ifEmpty { "Phone" }
    }
}
