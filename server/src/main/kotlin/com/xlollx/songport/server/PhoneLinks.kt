package com.xlollx.songport.server

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.net.PublicOnly
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.InetAddress

/**
 * The links phones send to Trackhop Desktop. This computer opens them (a playlist file online, a short
 * link), so a phone could have it read its own 127.0.0.1 pages, the router's or the NAS's. Two locks:
 * every link in a phone's request is looked at before anything runs ([refuse]); and the addresses phones
 * sent are remembered in phone-links.json, so whatever opens them later, a sync at night too, may only
 * reach the internet ([PublicOnly]), where the name leads then and at each redirect. The links the
 * computer's own window added are its owner's and are not touched.
 */
internal class PhoneLinks(
    dataDir: File,
    /** The playlist addresses the syncs read now: a phone may go on with those the owner chose. */
    private val owners: () -> Set<String>,
    private val lookUp: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
) {
    private val file = File(dataDir, FILE)
    @Volatile private var sent: Set<String> = emptySet()
    /** A file that is there and cannot be read: every link is held to the rule. */
    @Volatile private var broken = false

    init {
        if (file.exists()) runCatching { sent = (Json.parseToJsonElement(file.readText()) as JsonArray).map { (it as JsonPrimitive).content }.toSet() }.onFailure { broken = true }
    }

    /** For [PublicOnly.applies]. */
    fun held(url: HttpUrl): Boolean = broken || key(url) in sent

    /** Why a phone's request holding [values] is refused, or null; its links are remembered as a phone's. */
    fun refuse(values: Sequence<String>): String? {
        val links = values.flatMap { found(it) }.toSet()
        if (links.isEmpty()) return null
        val mine = owners()
        val theirs = links.filter { (text, url) -> text !in mine || held(url) }.map { it.second }.distinctBy { key(it) }
        if (theirs.size > MAX_IN_ONE) return "Too many different links at once: send fewer of them."
        for (u in theirs) if (!leadsOutside(u.host)) return INSIDE
        return if (remember(theirs.map { key(it) })) null else "The link could not be noted down on the computer (is its disk full?), so it was not used."
    }

    /** False when any address it has now is the home's or this computer's. One that is not found now is judged when it is opened. */
    private fun leadsOutside(host: String): Boolean {
        PublicOnly.literal(host)?.let { return PublicOnly.outside(it) }
        // An address in an old spelling (0x7f.1, 127.1): some systems read it as one, and no real name ends like that.
        if (Regex("""\d+|0x[0-9a-f]*""").matches(host.trimEnd('.').substringAfterLast('.'))) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return false
        return runCatching { lookUp(host) }.getOrDefault(emptyList()).all { PublicOnly.outside(it) }
    }

    @Synchronized private fun remember(keys: List<String>): Boolean {
        val all = sent + keys
        if (all.size == sent.size) return true
        if (all.size > MAX) return false
        // On the disk first: a link forgotten by a restart would be opened as the owner's.
        runCatching { AtomicFiles.write(file, JsonArray(all.map { JsonPrimitive(it) }).toString()) }.onFailure { return false }
        sent = all
        return true
    }

    companion object {
        const val FILE = "phone-links.json"
        const val INSIDE = "That link leads to your home network or to the computer itself. From a phone only links to the internet are taken: add this one on the computer."
        private const val MAX = 5_000
        private const val MAX_IN_ONE = 50
        /** "http://", plainly or percent-encoded once or twice (an address inside another). */
        private val START = Regex("""https?(:|%3A|%253A)([/\\]|%2F|%5C|%252F|%255C)+""", RegexOption.IGNORE_CASE)
        private val END = Regex("""[\s<>"'\u0000-\u0020]""")
        private val HOST_END = charArrayOf('/', '\\', '?', '#')

        fun key(u: HttpUrl) = "${u.host}:${u.port}"

        private fun upTo(s: String, end: Int) = if (end < 0) s else s.substring(0, end)
        private fun decode(s: String) = Regex("%([0-9a-fA-F]{2})").replace(s) { it.groupValues[1].toInt(16).toChar().toString() }

        /** Every web address in [value], as written and as read. */
        fun found(value: String): List<Pair<String, HttpUrl>> = START.findAll(value).mapNotNull { m ->
            val times = if ("%25" in m.value) 2 else if ('%' in m.value) 1 else 0
            var piece = upTo(value.substring(m.range.first), END.find(value, m.range.first)?.range?.first?.minus(m.range.first) ?: -1)
            repeat(times) { piece = decode(piece) }
            if (times > 0) piece = upTo(piece, END.find(piece)?.range?.first ?: -1)
            // One with a tail nothing can read is still judged by the host in front of it.
            val hostAt = piece.indexOf(':').let { i -> (i + 1 until piece.length).firstOrNull { piece[it] != '/' && piece[it] != '\\' } ?: piece.length }
            (piece.toHttpUrlOrNull() ?: upTo(piece, piece.indexOfAny(HOST_END, hostAt)).toHttpUrlOrNull())?.let { piece to it }
        }.toList()
    }
}
