package okhttp3

import java.text.Normalizer

/**
 * An http or https address read and written as OkHttp 4.12 does, character for character: the engine compares addresses
 * as text, signs them and takes credentials out of them. `okhttp-4.12-urls.txt` holds what the real one answers.
 */
class HttpUrl internal constructor(
    val scheme: String, val encodedUsername: String, val encodedPassword: String, val host: String, val port: Int,
    /** Encoded; never empty: "/" is one empty segment. */
    val encodedPathSegments: List<String>,
    /** Names and values in turn, encoded; null: no question mark. */
    private val asked: List<String?>?,
    val encodedFragment: String?,
) {
    /** The part of the name somebody registers: the last two pieces, three under "co.uk" and the like. OkHttp has the whole list of those endings; here only the usual ones. */
    fun topPrivateDomain(): String? {
        val l = host.split('.')
        if (l.size < 2 || ':' in host || l.last().all(Char::isDigit)) return null
        return l.takeLast(if (l.size > 2 && l.last().length == 2 && l[l.size - 2] in SECOND) 3 else 2).joinToString(".")
    }
    val isHttps: Boolean get() = scheme == "https"
    val username: String get() = decoded(encodedUsername)
    val password: String get() = decoded(encodedPassword)
    val encodedPath: String get() = encodedPathSegments.joinToString("") { "/$it" }
    val pathSegments: List<String> get() = encodedPathSegments.map { decoded(it) }
    val fragment: String? get() = encodedFragment?.let { decoded(it) }
    val encodedQuery: String? get() = asked?.chunked(2)?.joinToString("&") { (n, v) -> if (v == null) n!! else "$n=$v" }
    private val pairs: List<Pair<String, String?>> get() = asked.orEmpty().chunked(2).map { (n, v) -> decoded(n!!, true) to v?.let { decoded(it, true) } }
    val query: String? get() = asked?.let { pairs.joinToString("&") { (n, v) -> if (v == null) n else "$n=$v" } }
    val queryParameterNames: Set<String> get() = pairs.mapTo(LinkedHashSet()) { it.first }
    fun queryParameterValues(name: String): List<String?> = pairs.filter { it.first == name }.map { it.second }
    val querySize: Int get() = pairs.size
    fun queryParameterName(i: Int): String = pairs[i].first
    fun queryParameterValue(i: Int): String? = pairs[i].second
    fun queryParameter(name: String): String? = pairs.firstOrNull { it.first == name }?.second
    fun resolve(link: String): HttpUrl? = read(link, this)
    fun newBuilder(): Builder = Builder().also { b ->
        b.scheme = scheme; b.user = encodedUsername; b.pass = encodedPassword; b.host = host
        b.port = port.takeIf { it != usualPort(scheme) }
        b.path.clear(); b.path += encodedPathSegments; b.query = asked?.toMutableList(); b.fragment = encodedFragment
    }
    override fun toString(): String = buildString {
        append(scheme).append("://")
        if (encodedUsername.isNotEmpty() || encodedPassword.isNotEmpty()) {
            append(encodedUsername); if (encodedPassword.isNotEmpty()) append(':').append(encodedPassword); append('@')
        }
        append(if (':' in host) "[$host]" else host)
        if (port != usualPort(scheme)) append(':').append(port)
        append(encodedPath)
        encodedQuery?.let { append('?').append(it) }
        encodedFragment?.let { append('#').append(it) }
    }
    override fun equals(other: Any?): Boolean = other is HttpUrl && other.toString() == toString()
    override fun hashCode(): Int = toString().hashCode()

    class Builder {
        internal var scheme: String? = null
        internal var user = ""
        internal var pass = ""
        internal var host: String? = null
        internal var port: Int? = null
        internal val path = arrayListOf("")
        internal var query: MutableList<String?>? = null
        internal var fragment: String? = null

        fun scheme(s: String): Builder { scheme = s.lowercase().also { require(it == "http" || it == "https") { "unexpected scheme: $s" } }; return this }
        fun host(h: String): Builder { host = requireNotNull(canonicalHost(decoded(h))) { "unexpected host: $h" }; return this }
        fun port(p: Int): Builder { require(p in 1..65535) { "unexpected port: $p" }; port = p; return this }
        fun encodedPath(p: String): Builder { require(p.startsWith("/")) { "unexpected encodedPath: $p" }; path.clear(); path += ""; p.drop(1).split('/', '\\').let { all -> all.forEachIndexed { i, s -> push(s, i < all.lastIndex, true) } }; return this }
        fun addPathSegment(s: String): Builder { push(s, false, false); return this }
        fun addPathSegments(s: String): Builder { s.split('/', '\\').let { all -> all.forEachIndexed { i, p -> push(p, i < all.lastIndex, false) } }; return this }
        fun addQueryParameter(name: String, value: String?): Builder {
            val q = query ?: ArrayList<String?>().also { query = it }
            q += component(name); q += value?.let { component(it) }
            return this
        }
        fun setQueryParameter(name: String, value: String?): Builder = removeAllQueryParameters(name).addQueryParameter(name, value)
        fun removeAllQueryParameters(name: String): Builder {
            val n = component(name)
            query = query?.chunked(2)?.filter { it[0] != n }?.flatten()?.toMutableList()?.takeIf { it.isNotEmpty() }
            return this
        }
        fun query(q: String?): Builder { query = null; q?.split('&')?.forEach { addQueryParameter(it.substringBefore('='), if ('=' in it) it.substringAfter('=') else null) }; return this }
        fun fragment(f: String?): Builder { fragment = f?.let { component(it) }; return this }
        fun build(): HttpUrl {
            val s = checkNotNull(scheme) { "scheme == null" }
            return HttpUrl(s, user, pass, checkNotNull(host) { "host == null" }, port ?: usualPort(s), path.toList(), query?.toList(), fragment)
        }

        /** One more step of the path; [slash]: another one follows. */
        internal fun push(raw: String, slash: Boolean, already: Boolean) {
            val s = encoded(raw, PATH, already)
            when (s.lowercase()) {
                ".", "%2e" -> {}
                "..", "%2e.", ".%2e", "%2e%2e" -> { if (path.removeLast().isEmpty() && path.isNotEmpty()) path[path.lastIndex] = "" else path += ""; return }
                else -> if (path.last().isEmpty()) path[path.lastIndex] = s else path += s
            }
            if (slash && path.last().isNotEmpty() || slash && s.isEmpty()) path += ""
        }
        private fun component(s: String) = encoded(s, COMPONENT, false, plusToo = true)
    }

    companion object {
        fun String.toHttpUrl(): HttpUrl = toHttpUrlOrNull() ?: throw IllegalArgumentException("not an http or https address")
        fun String.toHttpUrlOrNull(): HttpUrl? = read(this, null)

        internal fun usualPort(scheme: String) = if (scheme == "https") 443 else 80
        private const val PATH = " \"<>^`{}|/\\?#"
        private const val QUERY = " \"'<>#"
        internal const val COMPONENT = " !\"#$&'(),/:;<=>?@[]\\^`{|}~"
        private const val USER = " \"':;<=>@[]^`{}|/\\?#"
        private val SCHEME = Regex("([A-Za-z][A-Za-z0-9+.-]*):.*", RegexOption.DOT_MATCHES_ALL)
        private const val BLANK = "\t\n\u000c\r "

        internal fun read(raw: String, base: HttpUrl?): HttpUrl? {
            var rest = raw.trim { it in BLANK }
            val b = Builder()
            val named = SCHEME.matchEntire(rest)?.groupValues?.get(1)
            when {
                named == null -> b.scheme = base?.scheme ?: return null
                named.equals("http", true) || named.equals("https", true) -> { b.scheme = named.lowercase(); rest = rest.substring(named.length + 1) }
                else -> return null
            }
            val slashes = rest.takeWhile { it == '/' || it == '\\' }.length
            if (slashes >= 2 || base == null || base.scheme != b.scheme) {
                rest = rest.substring(slashes)
                val end = rest.indexOfAny(charArrayOf('/', '\\', '?', '#')).let { if (it < 0) rest.length else it }
                var place = rest.substring(0, end); rest = rest.substring(end)
                val at = place.lastIndexOf('@')
                if (at >= 0) {
                    val who = place.substring(0, at); place = place.substring(at + 1)
                    val colon = who.indexOf(':')
                    b.user = encoded(if (colon < 0) who else who.substring(0, colon), USER, true)
                    if (colon >= 0) b.pass = encoded(who.substring(colon + 1), USER, true)
                }
                val close = place.lastIndexOf(']')
                val colon = place.indexOf(':', close + 1)
                b.host = canonicalHost(decoded(if (colon < 0) place else place.substring(0, colon))) ?: return null
                if (colon >= 0 && colon + 1 < place.length) b.port = place.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else {
                b.user = base.encodedUsername; b.pass = base.encodedPassword; b.host = base.host
                b.port = base.port.takeIf { it != usualPort(base.scheme) }
                b.path.clear(); b.path += base.encodedPathSegments
                if (rest.isEmpty() || rest[0] == '#') b.query = base.asked?.toMutableList()
            }
            val pathEnd = rest.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) rest.length else it }
            var path = rest.substring(0, pathEnd); rest = rest.substring(pathEnd)
            if (path.isNotEmpty()) {
                if (path[0] == '/' || path[0] == '\\') { b.path.clear(); b.path += ""; path = path.substring(1) } else b.path[b.path.lastIndex] = ""
                if (path.isNotEmpty()) path.split('/', '\\').let { all -> all.forEachIndexed { i, p -> if (i < all.lastIndex || p.isNotEmpty()) b.push(p, i < all.lastIndex, true) } }
            }
            if (rest.startsWith('?')) {
                val hash = rest.indexOf('#').let { if (it < 0) rest.length else it }
                b.query = encoded(rest.substring(1, hash), QUERY, true).split('&').flatMapTo(ArrayList()) { p ->
                    val eq = p.indexOf('=')
                    if (eq < 0) listOf(p, null) else listOf(p.substring(0, eq), p.substring(eq + 1))
                }
                rest = rest.substring(hash)
            }
            if (rest.startsWith('#')) b.fragment = encoded(rest.substring(1), "", true, unicode = true)
            return b.build()
        }

        /** [s] with the characters of [set] as %XX; [already]: its own %XX stay, line ends and tabs go; [plusToo]: a plus is one of them. */
        internal fun encoded(s: String, set: String, already: Boolean, plusToo: Boolean = false, unicode: Boolean = false): String = buildString {
            var i = 0
            while (i < s.length) {
                val c = s[i]
                val n = if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) 2 else 1
                when {
                    already && (c == '\t' || c == '\n' || c == '\u000c' || c == '\r') -> {}
                    c < ' ' || c == '\u007f' || (c >= '\u0080' && !unicode) || c in set || (c == '%' && !already) || (c == '+' && plusToo) ->
                        for (b in s.substring(i, i + n).encodeToByteArray()) append('%').append((b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
                    else -> append(s, i, i + n)
                }
                i += n
            }
        }

        internal fun decoded(s: String, plusIsSpace: Boolean = false): String {
            if ('%' !in s && !(plusIsSpace && '+' in s)) return s
            val out = java.io.ByteArrayOutputStream(s.length); var i = 0
            while (i < s.length) {
                val hex = if (s[i] == '%' && i + 2 < s.length && s[i + 1].digitToIntOrNull(16) != null) s[i + 2].digitToIntOrNull(16) else null
                when {
                    hex != null -> { out.write(s[i + 1].digitToInt(16) * 16 + hex); i += 3 }
                    s[i] == '+' && plusIsSpace -> { out.write(' '.code); i++ }
                    else -> { val n = if (s[i].isHighSurrogate() && i + 1 < s.length) 2 else 1; out.write(s.substring(i, i + n).encodeToByteArray()); i += n }
                }
            }
            return out.toByteArray().decodeToString()
        }

        internal fun canonicalHost(h: String): String? {
            if (':' in h) return ipv6(h.removePrefix("[").removeSuffix("]"))
            val ascii = h.split('.').joinToString(".") { label ->
                if (label.all { it < '\u0080' }) label.lowercase() else "xn--" + punycode(Normalizer.normalize(label.lowercase(), Normalizer.Form.NFKC))
            }
            if (ascii.isEmpty() || ascii.length > 253 || ascii.any { it <= ' ' || it >= '\u007f' || it in "#%/:?@[\\]" }) return null
            val labels = ascii.removeSuffix(".").split('.')
            return ascii.takeIf { labels.none { it.isEmpty() || it.length > 63 } }
        }

        /** RFC 3492. */
        private fun punycode(label: String): String {
            val points = com.xlollx.songport.ios.codePointsOf(label)
            val out = StringBuilder(); points.filter { it < 0x80 }.forEach { out.append(it.toChar()) }
            val basic = out.length; if (basic > 0) out.append('-')
            var n = 128; var delta = 0; var bias = 72; var done = basic
            while (done < points.size) {
                val m = points.filter { it >= n }.min()
                delta += (m - n) * (done + 1); n = m
                for (p in points) {
                    if (p < n) delta++
                    if (p != n) continue
                    var q = delta; var k = 36
                    while (true) {
                        val t = (k - bias).coerceIn(1, 26)
                        if (q < t) break
                        out.append(digit(t + (q - t) % (36 - t))); q = (q - t) / (36 - t); k += 36
                    }
                    out.append(digit(q))
                    var d = if (done == basic) delta / 700 else delta / 2
                    d += d / (done + 1); var kk = 0
                    while (d > 455) { d /= 35; kk += 36 }
                    bias = kk + 36 * d / (d + 38); delta = 0; done++
                }
                delta++; n++
            }
            return out.toString()
        }
        private fun digit(d: Int): Char = if (d < 26) 'a' + d else '0' + (d - 26)

        private fun ipv6(h: String): String? {
            fun groups(s: String): List<Int>? = if (s.isEmpty()) emptyList() else s.split(':').flatMapIndexed { i, g ->
                if ('.' in g) {
                    val v4 = g.split('.').map { p -> p.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } && (it.length == 1 || it[0] != '0') }?.toInt()?.takeIf { it < 256 } ?: return null }
                    if (v4.size != 4 || i != s.count { it == ':' }) return null
                    listOf(v4[0] * 256 + v4[1], v4[2] * 256 + v4[3])
                } else listOf(g.takeIf { it.length in 1..4 }?.toIntOrNull(16) ?: return null)
            }
            val cut = h.indexOf("::")
            val all = if (cut < 0) groups(h) ?: return null else {
                val a = groups(h.substring(0, cut)) ?: return null; val z = groups(h.substring(cut + 2)) ?: return null
                if (a.size + z.size > 7) return null
                a + List(8 - a.size - z.size) { 0 } + z
            }
            if (all.size != 8) return null
            if (all.take(5).all { it == 0 } && all[5] == 0xFFFF) return "${all[6] shr 8}.${all[6] and 255}.${all[7] shr 8}.${all[7] and 255}"
            var from = -1; var length = 1; var i = 0
            while (i < 8) { var j = i; while (j < 8 && all[j] == 0) j++; if (j - i > length) { from = i; length = j - i }; i = maxOf(j, i + 1) }
            fun text(l: List<Int>) = l.joinToString(":") { it.toString(16) }
            return if (from < 0) text(all) else text(all.take(from)) + "::" + text(all.drop(from + length))
        }
    }
}

private val SECOND = setOf("co", "com", "org", "net", "gov", "edu", "ac", "or", "ne", "go", "gob", "nom")
