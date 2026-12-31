package com.xlollx.songport.server

import com.xlollx.songport.diy.Captured
import com.xlollx.songport.diy.GuideCapture
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.RecipeFormat
import com.xlollx.songport.diy.RecipeLimits
import com.xlollx.songport.diy.RecipeSession
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.InputStream
import java.io.Reader

/**
 * A HAR file, what a browser recorded of a site ("Save all as HAR"), read as it arrives: one call at a time, never the file as a
 * whole, never on disk, nothing of it in the log or in an error. It holds the user's whole sign-in: what is kept is in [SignIns], in memory.
 */
internal object HarFile {
    const val MAX_BYTES = 50L * 1024 * 1024

    /** No HAR file, or one cut short. Without a word of what is in it. */
    class NotOne : Exception("not a HAR file")
    class TooLarge : Exception("more than ${MAX_BYTES / 1024 / 1024} MB")

    /** What the browser sent to each host to say who is there, as last seen in a call that worked. */
    class SignIns {
        private class Sent(var cookies: String = "", val headers: LinkedHashMap<String, String> = LinkedHashMap(), var agent: String = "")
        private val hosts = LinkedHashMap<String, Sent>()

        internal fun add(host: String, worked: Boolean, cookies: String, headers: List<Pair<String, String>>) {
            val s = hosts[host] ?: Sent().also { if (hosts.size < MOST_HOSTS) hosts[host] = it }
            if (cookies.length in 1..MAX_VALUE && sendable(cookies) && (worked || s.cookies.isEmpty())) s.cookies = cookies
            for ((n, v) in headers) {
                if (v.isEmpty() || v.length > MAX_VALUE || !sendable(v)) continue
                if (n == "user-agent") s.agent = v
                else if (RecipeFormat.isHeader(n) && (n in s.headers || s.headers.size < MOST_HEADERS) && (worked || n !in s.headers)) s.headers[n] = v
            }
        }

        /** What goes to [to] alone, and of the headers those the recipe names: everything else the file had is left behind. */
        fun of(to: Collection<String>, names: Collection<String>): RecipeSession {
            val ours = hosts.filterKeys { it in to }
            return RecipeSession(
                ours.filterValues { it.cookies.isNotEmpty() }.mapValues { it.value.cookies },
                ours.mapValues { (_, s) -> s.headers.filterKeys { it in names }.toMap() }.filterValues { it.isNotEmpty() },
                ours.values.firstOrNull { it.agent.isNotEmpty() }?.agent.orEmpty(),
            )
        }

        /** Lets go of every host but [to]. */
        fun keepOnly(to: Collection<String>) { hosts.keys.retainAll(to.toSet()) }
        fun clear() = hosts.clear()

        private fun sendable(v: String) = v.none { it.code < 0x20 && it != '\t' || it.code >= 0x7F }
    }

    /** [pages]: by the host of a call, the page of the site it was made from. */
    class Read(val signIns: SignIns, val pages: Map<String, String>, val calls: Int)

    /**
     * Reads [input] to its end. Each call goes to [capture], when there is one, for both of the guide's steps: a file does not say where
     * the playlists end and the one playlist begins.
     */
    fun read(input: InputStream, capture: GuideCapture?): Read {
        val signIns = SignIns()
        val pages = LinkedHashMap<String, String>()
        val titles = HashMap<String, String>()
        var calls = 0
        var found = false
        val j = Json(Limited(input).reader(Charsets.UTF_8).buffered(64 * 1024))
        j.obj { root ->
            if (root != "log") j.skip() else j.obj { name ->
                when (name) {
                    // Chrome writes the page's address as its title.
                    "pages" -> j.arr { var id = ""; var title = ""; j.obj { when (it) { "id" -> id = j.text(200).orEmpty(); "title" -> title = j.text(4_000).orEmpty(); else -> j.skip() } }; if (titles.size < 1_000 && title.startsWith("https://")) titles[id] = title }
                    "entries" -> {
                        found = true
                        j.arr {
                            val e = Entry(j)
                            val host = e.url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 }?.host
                            if (host != null && e.method != "OPTIONS") {
                                calls++
                                signIns.add(host, e.status in 200..399, e.cookies, e.headers)
                                val page = e.page(titles)
                                if (page != null && (pages.size < MOST_HOSTS || host in pages)) pages[host] = page
                                if (capture != null && !e.isMedia) {
                                    val c = Captured(e.method, e.url, e.headers.mapTo(HashSet()) { it.first }, e.body, e.status, e.type, e.answer, page)
                                    for (s in GuideStep.entries) { val key = "$calls $s"; capture.left(key, s); capture.came(key, c) }
                                }
                            }
                        }
                    }
                    else -> j.skip()
                }
            }
        }
        if (!found) throw NotOne()
        return Read(signIns, pages, calls)
    }

    private const val MOST_HOSTS = 300
    private const val MOST_HEADERS = 60
    private const val MAX_VALUE = 16_000

    /** One call of the file. */
    private class Entry(j: Json) {
        var method = "GET"; var url = ""; var status = 0; var type: String? = null; var body: String? = null; var answer: String? = null
        val headers = ArrayList<Pair<String, String>>()
        private var jar = ""
        private var ref = ""
        private var kind = ""

        init {
            j.obj { n ->
                when (n) {
                    "pageref" -> ref = j.text(200).orEmpty()
                    "_resourceType" -> kind = j.text(40).orEmpty()
                    "request" -> j.obj { request(j, it) }
                    "response" -> j.obj { if (it == "status") status = j.text(10)?.toDoubleOrNull()?.toInt() ?: 0 else if (it == "content") content(j) else j.skip() }
                    else -> j.skip()
                }
            }
        }

        private fun request(j: Json, n: String) {
            when (n) {
                "method" -> method = j.text(20).orEmpty().uppercase()
                "url" -> url = j.text(60_000).orEmpty()
                "headers" -> pairs(j, headers) { it.lowercase() }
                "cookies" -> jar = ArrayList<Pair<String, String>>().also { pairs(j, it) { n -> n } }.joinToString("; ") { "${it.first}=${it.second}" }
                "postData" -> {
                    val form = ArrayList<Pair<String, String>>()
                    j.obj { if (it == "text") body = j.text(2_000_000) else if (it == "params") pairs(j, form) { n -> n } else j.skip() }
                    if (body.isNullOrEmpty() && form.isNotEmpty()) body = form.joinToString("&") { (k, v) -> java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8") }
                }
                else -> j.skip()
            }
        }

        private fun content(j: Json) {
            var base64 = false
            j.obj {
                when (it) {
                    "mimeType" -> type = j.text(200)
                    // Longer than is read by some, so that the search says "too big" and not "nothing there".
                    "text" -> answer = if (isMedia) { j.skip(); null } else j.text((RecipeLimits.ANSWER_BYTES * 4 / 3 + 8).toInt())
                    "encoding" -> base64 = j.text(20) == "base64"
                    else -> j.skip()
                }
            }
            if (base64) answer = answer?.let { t -> runCatching { String(java.util.Base64.getMimeDecoder().decode(t), Charsets.UTF_8) }.getOrNull() }?.takeIf { '\u0000' !in it }
        }

        private fun pairs(j: Json, to: MutableList<Pair<String, String>>, name: (String) -> String) = j.arr {
            var k = ""; var v = ""
            j.obj { when (it) { "name" -> k = j.text(500).orEmpty(); "value" -> v = j.text(200_000).orEmpty(); else -> j.skip() } }
            if (k.isNotEmpty() && to.size < 500) to += name(k) to v
        }

        val cookies: String get() = headers.lastOrNull { it.first == "cookie" }?.second?.takeIf { it.isNotBlank() } ?: jar

        /** Pictures, sound, styles, scripts: never a list. */
        val isMedia: Boolean get() = kind in MEDIA_KINDS || type.orEmpty().lowercase().let { t -> MEDIA.any { t.startsWith(it) } }

        fun page(titles: Map<String, String>): String? {
            // The page's own document is its own page.
            if (kind == "document" || type.orEmpty().startsWith("text/html")) return url
            val from = headers.lastOrNull { it.first == "referer" }?.second?.takeIf { it.startsWith("https://") }
            // Often cut to the site's name alone, for a call to another host.
            return from?.takeIf { it.substringAfter("://").substringAfter('/', "").isNotEmpty() } ?: titles[ref] ?: from
        }
    }

    private val MEDIA_KINDS = setOf("image", "font", "media", "stylesheet", "script", "manifest", "websocket", "preflight", "ping")
    private val MEDIA = listOf("image/", "audio/", "video/", "font/", "text/css", "application/font", "application/x-font", "application/wasm")

    private class Limited(private val inp: InputStream) : InputStream() {
        private var n = 0L
        private fun count(r: Int): Int { if (r > 0) { n += r; if (n > MAX_BYTES) throw TooLarge() }; return r }
        override fun read(): Int = inp.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(inp.read(b, off, len))
    }

    /** JSON read forward once: what is not asked for goes by without being held, however long. */
    private class Json(private val r: Reader) {
        private var c = -2

        private fun peek(): Int { if (c == -2) c = r.read(); return c }
        private fun next(): Int = peek().also { if (it < 0) throw NotOne(); c = -2 }
        private fun token(): Int { while (peek().let { it == ' '.code || it == '\n'.code || it == '\r'.code || it == '\t'.code || it == 0xFEFF }) c = -2; return peek() }
        private fun expect(what: Char) { if (token() != what.code) throw NotOne(); c = -2 }

        /** Each name of an object; [on] reads its value. A value of another kind is passed over. */
        fun obj(on: (String) -> Unit) {
            if (token() != '{'.code) return skip()
            c = -2
            if (token() == '}'.code) { c = -2; return }
            while (true) {
                token()
                val name = string(1_000); expect(':'); on(name)
                when (token()) { ','.code -> c = -2; '}'.code -> { c = -2; return }; else -> throw NotOne() }
            }
        }

        fun arr(on: () -> Unit) {
            if (token() != '['.code) return skip()
            c = -2
            if (token() == ']'.code) { c = -2; return }
            while (true) {
                on()
                when (token()) { ','.code -> c = -2; ']'.code -> { c = -2; return }; else -> throw NotOne() }
            }
        }

        /** A text or a number, no more than [max] characters of it; null for anything else. */
        fun text(max: Int): String? = when (token()) {
            '"'.code -> string(max)
            '{'.code, '['.code -> { skip(); null }
            else -> bare().takeIf { it != "null" }
        }

        private fun bare(): String {
            val s = StringBuilder()
            while (peek().let { it >= 0 && it.toChar().let { ch -> ch.isLetterOrDigit() || ch in "+-." } }) { if (s.length < 60) s.append(peek().toChar()); c = -2 }
            if (s.isEmpty()) throw NotOne()
            return s.toString()
        }

        fun skip() {
            var depth = 0
            do {
                when (token()) {
                    '"'.code -> string(0)
                    '{'.code, '['.code -> { depth++; c = -2 }
                    '}'.code, ']'.code -> { if (--depth < 0) throw NotOne(); c = -2 }
                    ','.code, ':'.code -> { if (depth == 0) throw NotOne(); c = -2 }
                    else -> bare()
                }
            } while (depth > 0)
        }

        private fun string(max: Int): String {
            if (next() != '"'.code) throw NotOne()
            val s = StringBuilder()
            while (true) {
                var x = next()
                if (x == '"'.code) return s.toString()
                if (x == '\\'.code) x = when (val e = next()) {
                    'n'.code -> 10; 't'.code -> 9; 'r'.code -> 13; 'b'.code -> 8; 'f'.code -> 12
                    'u'.code -> { var u = 0; repeat(4) { u = u * 16 + Character.digit(next(), 16).also { d -> if (d < 0) throw NotOne() } }; u }
                    else -> e
                }
                if (s.length < max) s.append(x.toChar())
            }
        }
    }
}
