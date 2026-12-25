package com.xlollx.songport.plugins

import com.xlollx.songport.net.Http
import com.xlollx.songport.net.ServerAddresses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * The only way plugin code reaches the network: the registry's files and the web plugins' calls.
 * Not [Http.client]: nothing of the user's own servers (their extra headers, their two addresses)
 * and no cookies ever go with these requests.
 *
 * - [Reach.PUBLIC] (the registry, a plugin at a fixed address): https only, a domain name, and a name
 *   that resolves to a private, loopback or link-local address is refused at connect time, so a
 *   manifest cannot point Trackhop (Docker especially) at the user's home network. Over IPv4 only: with
 *   IPv6 a device of the home has an address like any other of the internet's ([outsideHome]).
 * - [Reach.HOME] (a self-hosted plugin at the address the user typed): https, or plain http when the
 *   host is a home-network or VPN address ([ServerAddresses.isLocal]).
 * - No redirects (a 3xx is a failure), answers read up to a limit and no further, one timeout for
 *   the whole call.
 */
class PluginNet internal constructor(internal val testing: Boolean, private val names: Dns = Dns.SYSTEM) {
    /** Which addresses a request may go to. */
    enum class Reach { PUBLIC, HOME }

    class Answer(val code: Int, val text: String, val headers: Headers) {
        val ok: Boolean get() = code in 200..299
    }

    /** Why a request did not get an answer, in words a person can act on ([kind]). */
    class Failure(val kind: Kind, message: String, /** Its name leads nowhere: no internet, most of the time. */ val unknownHost: Boolean = false) : IOException(message)

    enum class Kind { ADDRESS, TOO_LARGE, REDIRECT, TIMEOUT, UNREACHABLE }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain -> Http.onRequest(chain.request().url.host); chain.proceed(chain.request()) }
        .build()

    // Fixed addresses: every address the name resolves to must be on the internet. Never through the system's
    // proxy: the name checked would be the proxy's, and the plugin's own would not be checked at all.
    private val publicClient: OkHttpClient = client.newBuilder().proxy(Proxy.NO_PROXY).dns(if (testing) names else PublicDns(names)).build()

    /** Why [url] may not be asked with [reach], or null. */
    fun refusal(url: String, reach: Reach): String? {
        val u = url.toHttpUrlOrNull() ?: return "not a web address"
        if (u.username.isNotEmpty() || u.password.isNotEmpty()) return "no user or password in the address"
        if (testing && (u.host == "localhost" || u.host == "127.0.0.1")) return null
        return when (reach) {
            Reach.PUBLIC -> when {
                !u.isHttps -> "https only"
                !PluginManifests.isPublicName(u.host) -> "a domain name on the internet only"
                else -> null
            }
            Reach.HOME -> if (u.isHttps || ServerAddresses.isLocal(u.host)) null else "plain http only on the home network: use https"
        }
    }

    suspend fun get(url: String, reach: Reach, headers: Map<String, String> = emptyMap(), maxBytes: Long, timeoutMs: Long): Answer =
        send(Request.Builder().url(url).get(), url, reach, headers, maxBytes, timeoutMs)

    suspend fun post(url: String, reach: Reach, body: String, headers: Map<String, String> = emptyMap(), maxBytes: Long, timeoutMs: Long, type: String = JSON): Answer =
        send(Request.Builder().url(url).post(body.toByteArray().toRequestBody(type.toMediaType())), url, reach, headers, maxBytes, timeoutMs)

    private suspend fun send(builder: Request.Builder, url: String, reach: Reach, headers: Map<String, String>, maxBytes: Long, timeoutMs: Long): Answer =
        withContext(Dispatchers.IO) {
            refusal(url, reach)?.let { throw Failure(Kind.ADDRESS, it) }
            builder.header("User-Agent", USER_AGENT).header("Accept", "application/json")
            headers.forEach { (k, v) -> builder.header(k, v) }
            val call = (if (reach == Reach.PUBLIC) publicClient else client).newCall(builder.build())
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            val response = try {
                call.execute()
            } catch (e: Failure) {
                throw e
            } catch (e: InterruptedIOException) {
                throw Failure(Kind.TIMEOUT, "no answer within ${timeoutMs / 1000} s")
            } catch (e: UnknownHostException) {
                throw if (e.message?.startsWith(PRIVATE) == true) Failure(Kind.ADDRESS, e.message!!) else Failure(Kind.UNREACHABLE, e.message ?: "unknown host", unknownHost = true)
            } catch (e: IOException) {
                throw Failure(Kind.UNREACHABLE, e.message ?: e.javaClass.simpleName)
            }
            response.use { r ->
                if (r.code in 300..399 && r.code != 304) throw Failure(Kind.REDIRECT, "redirected (HTTP ${r.code}): plugins answer at their own address")
                val declared = r.body?.contentLength() ?: -1L
                if (declared > maxBytes) throw Failure(Kind.TOO_LARGE, "answer larger than ${maxBytes / 1024} KB")
                val text = try {
                    readCapped(r.body?.source(), maxBytes)
                } catch (e: Failure) {
                    throw e
                } catch (e: InterruptedIOException) {
                    throw Failure(Kind.TIMEOUT, "no answer within ${timeoutMs / 1000} s")
                } catch (e: IOException) {
                    throw Failure(Kind.UNREACHABLE, e.message ?: e.javaClass.simpleName)
                }
                Answer(r.code, text, r.headers)
            }
        }

    /** The body as text, refusing it as soon as it passes [maxBytes] (after decompression: what is read is what counts). */
    private fun readCapped(source: okio.BufferedSource?, maxBytes: Long): String {
        source ?: return ""
        val buffer = okio.Buffer()
        while (true) {
            val read = source.read(buffer, 8_192)
            if (read == -1L) break
            if (buffer.size > maxBytes) throw Failure(Kind.TOO_LARGE, "answer larger than ${maxBytes / 1024} KB")
        }
        return buffer.readUtf8()
    }

    companion object {
        private const val JSON = "application/json; charset=utf-8"
        private val NAT64 = listOf(0x00, 0x64, 0xff, 0x9b)
        private const val PRIVATE = "not on the internet:"

        /** What plugins see of Trackhop: its name and the plugin API level, nothing of the device or the build. */
        private const val USER_AGENT = "Trackhop (plugin API 1)"

        /** The one used by the app and the server. */
        val shared: PluginNet by lazy { PluginNet(testing = false) }

        /** Tests only: also reaches the local mock server at http://localhost. */
        internal fun forTests(): PluginNet = PluginNet(testing = true)

        /**
         * Whether [a] can be an address on the internet: not loopback, private, link-local, CGNAT, unique-local, multicast or unspecified.
         * An IPv6 one that can be may still be a device of this home: where Trackhop must not go there, [outsideHome].
         */
        fun isPublicAddress(a: InetAddress): Boolean {
            if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
            val b = a.address
            return when (a) {
                is Inet4Address -> {
                    val x = b[0].toInt() and 0xff
                    val y = b[1].toInt() and 0xff
                    !(x == 0 || x == 100 && y in 64..127 || x == 192 && y == 0 && (b[2].toInt() and 0xff) == 0 || x == 198 && y in 18..19 || x >= 240)
                }
                is Inet6Address -> {
                    val first = b[0].toInt() and 0xff
                    // fc00::/7 (unique local), IPv4-mapped (::ffff:a.b.c.d) checked as the IPv4 address it carries.
                    if (first and 0xfe == 0xfc) return false
                    fun v4(at: Int) = isPublicAddress(InetAddress.getByAddress(b.copyOfRange(at, at + 4)))
                    val prefix = b.copyOfRange(0, 12).map { it.toInt() and 0xff }
                    when {
                        prefix.take(10).all { it == 0 } && prefix[10] == 0xff && prefix[11] == 0xff -> v4(12)
                        // ::a.b.c.d (the old IPv4-compatible form) and NAT64's 64:ff9b::a.b.c.d lead to that IPv4 address too.
                        prefix.all { it == 0 } || prefix.take(4) == NAT64 && prefix.drop(4).all { it == 0 } -> v4(12)
                        // 64:ff9b:1::/48: NAT64 for local use.
                        prefix.take(6) == NAT64 + listOf(0, 1) -> false
                        // 6to4 (2002:aabb:ccdd::/48) carries its IPv4 address right after the prefix.
                        prefix[0] == 0x20 && prefix[1] == 0x02 -> v4(2)
                        else -> true
                    }
                }
                else -> false
            }
        }

        /**
         * Whether [a] is outside the home for sure. An IPv4 address that is public is. An IPv6 one is not: a printer has its own in
         * the part the provider gave the house, which nothing in it tells from anybody else's; the router closes it to the outside, not to who is at
         * home, as Trackhop is. A tunnel's (6to4, Teredo) leads into a house too. The two forms that only carry a public IPv4 address
         * are as good as that: IPv4-mapped, and 64:ff9b::/96, by which a network with IPv6 alone reaches every IPv4 server (NAT64).
         */
        internal fun outsideHome(a: InetAddress): Boolean {
            if (!isPublicAddress(a)) return false
            if (a is Inet4Address) return true
            val start = a.address.take(12).map { it.toInt() and 0xff }
            return start == NAT64 + List(8) { 0 } || start == List(10) { 0 } + listOf(0xff, 0xff)
        }

        /**
         * Resolves as the system does. A name with any address that is surely of a home network is refused; of the others, only those
         * [outsideHome] are given, and those are the ones called: a name that changes its mind after gains nothing.
         */
        internal class PublicDns(private val system: Dns = Dns.SYSTEM) : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val all = system.lookup(hostname)
                if (all.any { !isPublicAddress(it) }) throw UnknownHostException("$PRIVATE $hostname resolves to a private or local address")
                return all.filter(::outsideHome).ifEmpty { throw UnknownHostException("$PRIVATE $hostname has IPv6 addresses only, and nothing tells one of those from a device of this home: plugins are called over IPv4") }
            }
        }
    }
}
