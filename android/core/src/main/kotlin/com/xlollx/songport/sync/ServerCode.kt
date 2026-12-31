package com.xlollx.songport.sync

import com.xlollx.songport.net.Http
import com.xlollx.songport.net.TypedAddress
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * The code that connects the app to the user's own Trackhop server (2.6): the server's page shows it as
 * a QR code and as text, `https://trackhop.org/connect#a=<the server's address>&c=<thc_…>`. What follows
 * the "#" is never sent to trackhop.org. [secret] is random, good once and for a few minutes; it holds no
 * password and no lasting key. The app gives it to the server at [address] and gets an access of its own
 * back ([redeem]), which the server lists and can take back.
 *
 * Anyone can make such a code, one that leads to a server of theirs included: whoever reads one shows
 * [address] and asks before the first call.
 */
data class ServerCode(val address: String, val secret: String) {
    /** Travels without encryption: at home only ([check]), and said to the person. */
    val inClear: Boolean get() = address.startsWith("http://")

    /** The address as people read it, without its scheme: what the question shows. */
    val place: String get() = address.substringAfter("://")

    fun link(): String = "$PAGE#a=${URLEncoder.encode(address, "UTF-8")}&c=$secret"

    enum class Problem {
        /** Not an address of a web server. */
        ADDRESS,
        /** http on a name that is not of a home network: the access would cross the internet in clear. */
        CLEAR,
        /** This very device's own (localhost): from the phone it would be the phone. */
        THIS_DEVICE,
    }

    sealed class Answer {
        /** [token] is this app's own access; [id] is its name on the server's list. */
        class Linked(val token: String, val id: String) : Answer()
        /** Used already, too old, or never made there. */
        object Expired : Answer()
        /** Too many wrong codes from here: wait. */
        object Wait : Answer()
        /** No server there, or one that does not know these codes (an older version). */
        object Old : Answer()
        class Refused(val why: String) : Answer()
        class Unreachable(val why: String) : Answer()
    }

    companion object {
        const val PAGE = "https://trackhop.org/connect"
        /** The site page's button, for browsers that do not hand the link over. */
        const val APP_PAGE = "songport://connect"
        const val SECRET_PREFIX = "thc_"
        const val TOKEN_PREFIX = "thd_"
        /** The word before the code in the Authorization header: never in an address, which a proxy writes in its log. */
        const val SCHEME = "Link"
        /** The call that takes the code, after /api/v1/. */
        const val CALL = "apps/link"
        private const val MAX_TEXT = 1024
        private const val MAX_ADDRESS = 300
        private val SECRET = Regex("$SECRET_PREFIX[A-Za-z0-9_-]{32}")
        private val TOKEN = Regex("$TOKEN_PREFIX[A-Za-z0-9_-]{32}")
        private val JSON = "application/json".toMediaType()

        /** The code in [text] (a link opened, or pasted with words around it), its address checked; null when there is none that is whole. */
        fun parse(text: String): ServerCode? {
            if (text.length > MAX_TEXT) return null
            val word = text.split(Regex("\\s+")).firstOrNull { isLink(it) } ?: return null
            val fields = word.substringAfter('#', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val secret = fields["c"]?.takeIf { SECRET.matches(it) } ?: return null
            val address = runCatching { URLDecoder.decode(fields["a"].orEmpty(), "UTF-8") }.getOrNull() ?: return null
            // As it stands: an address that would be read as another one is damaged or made to deceive.
            return address(address)?.takeIf { it == address && check(it) == null }?.let { ServerCode(it, secret) }
        }

        /** One of the two pages with something after "#": not /connected, not another host. */
        fun isLink(data: String): Boolean = listOf(PAGE, APP_PAGE).any { data.startsWith(it) && (data.length == it.length || data[it.length] == '#') }

        /**
         * [typed] as the code writes it: http or https, the host (the name a browser would really open: a look-alike
         * in another alphabet shows as xn--…), the port when it is not the usual one, the path without its last slash.
         * Null when it is no such address, or holds a sign-in, a query or a fragment. Without a scheme it is http at home, else https.
         */
        fun address(typed: String): String? {
            val t = typed.trim()
            if (t.isEmpty() || t.length > MAX_ADDRESS || t.any { it.isWhitespace() || it.isISOControl() }) return null
            val full = if (TypedAddress.hasScheme(t)) t else "https://$t".toHttpUrlOrNull()?.let { (if (TypedAddress.isHome(it.host)) "http://" else "https://") + t } ?: return null
            val u = full.toHttpUrlOrNull() ?: return null
            if (u.username.isNotEmpty() || u.password.isNotEmpty() || u.query != null || u.fragment != null) return null
            val path = u.encodedPath.trimEnd('/').removeSuffix("/api/v1").trimEnd('/')
            return u.scheme + "://" + hostOf(u) + (if (u.port == HttpUrl.defaultPort(u.scheme)) "" else ":${u.port}") + path
        }

        private fun hostOf(u: HttpUrl) = if (':' in u.host) "[${u.host}]" else u.host

        /** What is wrong with [address] (as [address] gives it) for a code; null when nothing is. */
        fun check(address: String): Problem? {
            val u = address.toHttpUrlOrNull() ?: return Problem.ADDRESS
            val h = u.host.trimEnd('.')
            if (h == "localhost" || h.endsWith(".localhost") || h == "::1" || h == "::" || h == "0.0.0.0" || h.startsWith("127.") && h.all { it.isDigit() || it == '.' }) return Problem.THIS_DEVICE
            return if (!u.isHttps && !TypedAddress.isHome(h)) Problem.CLEAR else null
        }

        /**
         * Follows no redirect (the code goes to the address that was shown and nowhere else), and sends it once:
         * a second try of the same code would read as somebody else's.
         */
        private val client: OkHttpClient by lazy {
            Http.noRedirects.newBuilder().retryOnConnectionFailure(false).connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
        }

        /** Gives [code] to its server; [device] is how this phone calls itself there ("Pixel 8"). Only after the person said yes to [address]. */
        suspend fun redeem(code: ServerCode, device: String): Answer = withContext(Dispatchers.IO) {
            val req = Request.Builder().url("${code.address}/api/v1/$CALL").header("Authorization", "$SCHEME ${code.secret}").header("Accept", "application/json")
                .post(buildJsonObject { put("name", device.trim().take(80)) }.toString().toRequestBody(JSON)).build()
            try {
                client.newCall(req).execute().use { r ->
                    // A short answer: what a server that is not ours sends is not read whole.
                    val text = r.body?.source()?.let { s -> s.request(MAX_ANSWER); s.buffer.readUtf8(minOf(s.buffer.size, MAX_ANSWER)) }.orEmpty()
                    val body = runCatching { parseJson(text) }.getOrDefault(JsonNull)
                    val token = body["token"].str?.takeIf { TOKEN.matches(it) }
                    val said = body["error"].str?.filter { !it.isISOControl() }?.take(300)
                    when {
                        r.isSuccessful && token != null -> Answer.Linked(token, body["id"].str.orEmpty().take(40))
                        r.code == 410 -> Answer.Expired
                        r.code == 429 -> Answer.Wait
                        r.code == 401 || r.code == 404 || r.isSuccessful || r.isRedirect || said == null -> Answer.Old
                        else -> Answer.Refused(said)
                    }
                }
            } catch (e: IOException) { Answer.Unreachable(e.message ?: e.javaClass.simpleName) }
        }

        /** What to keep once [code] gave [token], [old] being the server until now: the same server keeps its other address. */
        fun config(code: ServerCode, token: String, old: ServerLocks.Config?): ServerLocks.Config = when (code.address) {
            old?.address -> old!!.copy(token = token)
            old?.away -> old!!.copy(token = token)
            else -> ServerLocks.Config(code.address, token)
        }

        /** This app's own access given back to the server, when it has one of those ([TOKEN_PREFIX]); a token typed by hand is left alone. Never throws. */
        suspend fun giveBack(c: ServerLocks.Config): Boolean = withContext(Dispatchers.IO) {
            if (!c.token.startsWith(TOKEN_PREFIX)) return@withContext false
            // Both its addresses, one after the other: the pair may have been forgotten already.
            listOfNotNull(ServerLocks.normalize(c.address), ServerLocks.awayOf(c)).any { base ->
                runCatching {
                    client.newCall(Request.Builder().url("$base/api/v1/apps/self").header("Authorization", "Bearer ${c.token}").delete().build()).execute().use { it.isSuccessful }
                }.getOrDefault(false)
            }
        }

        private const val MAX_ANSWER = 16_384L
    }
}
