package com.xlollx.songport.shared

import com.xlollx.songport.net.Http
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginNet
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * The links people share a file or a folder of their cloud with, and the address each gives the
 * file itself at (no page around it, no account).
 */
object CloudLinks {
    const val MAX = 600
    private val ID = Regex("[A-Za-z0-9_-]{10,200}")
    private val TOKEN = Regex("[A-Za-z0-9_-]{3,64}")

    /** An address Trackhop takes from the user or an invite: https, a name on the internet, no user or password in it. */
    fun valid(link: String): Boolean = link.length <= MAX && plain(link, MAX) && url(link)?.let { CloudNet.refusal(it) == null } == true

    fun url(link: String): HttpUrl? = link.trim().toHttpUrlOrNull()

    /** Whose link it is, as the user knows it ("Google Drive", or the address's name). */
    fun service(link: String): String {
        val host = url(link)?.host ?: return link.take(60)
        return when {
            host == "drive.google.com" || host == "docs.google.com" || host == "drive.usercontent.google.com" -> "Google Drive"
            under(host, "dropbox.com") || under(host, "dropboxusercontent.com") -> "Dropbox"
            isOneDrive(host) -> "OneDrive"
            else -> host
        }
    }

    fun isOneDrive(host: String) = host == "1drv.ms" || under(host, "onedrive.live.com") || under(host, "sharepoint.com") || under(host, "onedrive.com")

    private fun under(host: String, domain: String) = host == domain || host.endsWith(".$domain")

    /** Where the file behind [link] is read: a known cloud's page address turned into the file's, any other as it is. */
    fun direct(link: String): HttpUrl? {
        val u = url(link) ?: return null
        val path = u.pathSegments.filter { it.isNotEmpty() }
        return when {
            u.host == "drive.google.com" || u.host == "docs.google.com" -> {
                val id = (path.indexOf("d").takeIf { it >= 0 }?.let { path.getOrNull(it + 1) } ?: u.queryParameter("id"))?.takeIf { ID.matches(it) } ?: return u
                HttpUrl.Builder().scheme("https").host("drive.google.com").addPathSegment("uc")
                    .addQueryParameter("export", "download").addQueryParameter("id", id)
                    // Links from before 2021 open only with it.
                    .apply { u.queryParameter("resourcekey")?.let { addQueryParameter("resourcekey", it) } }.build()
            }
            under(u.host, "dropbox.com") -> u.newBuilder().removeAllQueryParameters("raw").setQueryParameter("dl", "1").build()
            isOneDrive(u.host) -> u.newBuilder().setQueryParameter("download", "1").build()
            else -> shareToken(u)?.let { (base, token) -> base.newBuilder().addPathSegment("s").addPathSegment(token).addPathSegment("download").build() } ?: u
        }
    }

    /**
     * A Nextcloud's or ownCloud's public link (".../s/TOKEN", with or without "index.php"): the
     * cloud's own address and the token; null for any other address.
     */
    fun shareToken(u: HttpUrl): Pair<HttpUrl, String>? {
        val path = u.pathSegments.filter { it.isNotEmpty() }
        val s = path.lastIndexOf("s")
        val token = path.getOrNull(s + 1)?.takeIf { s >= 0 && s + 1 == path.lastIndex && TOKEN.matches(it) } ?: return null
        val base = path.take(s).let { if (it.lastOrNull() == "index.php") it.dropLast(1) else it }
        return u.newBuilder().encodedPath("/").query(null).fragment(null).apply { base.forEach { addPathSegment(it) } }.build() to token
    }
}

/**
 * The calls to an address that came with an invite, or from another member. That address is not the
 * user's own choice, so, as with plugins ([PluginNet]): https only, a name on the internet that leads
 * outside the home (checked where the connection is made), again at each redirect, and answers read up
 * to a limit. [own]: the user gave this address themself, so it may be at home (their Nextcloud).
 */
class CloudNet(private val own: HttpUrl? = null) {
    class Refused(message: String) : IOException(message)
    class Status(val code: Int) : IOException("HTTP $code")

    private fun client(u: HttpUrl) = if (own != null && u.host == own.host && u.port == own.port) ownClient else publicClient

    /** The answer to [request], which goes to one address and is not sent on anywhere. The caller closes it. */
    fun once(request: Request): Response {
        refusal(request.url)?.let { throw Refused(it) }
        return client(request.url).newCall(request).execute()
    }

    /** The file at [url], at most [max] bytes, through at most [MAX_REDIRECTS] redirects. */
    fun get(url: HttpUrl, max: Int): ByteArray {
        var at = url
        repeat(MAX_REDIRECTS + 1) {
            // A cache on the way is asked to look again: the file changes with every sync.
            val res = once(Request.Builder().url(at).header("User-Agent", AGENT).header("Cache-Control", "no-cache").build())
            res.use {
                if (it.code in REDIRECTS) {
                    at = it.header("Location")?.let(at::resolve) ?: throw IOException("a redirect to nowhere")
                    return@repeat
                }
                if (!it.isSuccessful) throw Status(it.code)
                return read(it, max)
            }
        }
        throw IOException("too many redirects")
    }

    companion object {
        const val MAX_REDIRECTS = 5
        const val AGENT = "Trackhop"
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        /** Tests only: the mock servers on this machine, over http. */
        @Volatile internal var testing = false

        fun refusal(u: HttpUrl): String? = when {
            u.username.isNotEmpty() || u.password.isNotEmpty() -> "no user or password in the address"
            testing && (u.host == "localhost" || u.host == "127.0.0.1") -> null
            !u.isHttps -> "https only"
            !PluginManifests.isPublicName(u.host) -> "a name on the internet only"
            else -> null
        }

        /** The body, refused as soon as it passes [max] bytes. */
        fun read(res: Response, max: Int): ByteArray {
            val source = res.body?.source() ?: return ByteArray(0)
            if (source.request(max + 1L)) throw IOException("larger than ${max / 1024} KB")
            return source.readByteArray()
        }

        private fun client(dns: (Dns) -> Dns) = lazy {
            OkHttpClient.Builder()
                .addInterceptor { chain -> Http.onRequest(chain.request().url.host); chain.proceed(chain.request()) }
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS)
                .dns(dns(Dns.SYSTEM)).build()
        }

        private val ownClient by client { it }
        // Never through a proxy: the name checked would be the proxy's.
        private val publicClient by lazy {
            ownClient.newBuilder().proxy(Proxy.NO_PROXY).dns(object : Dns {
                private val checked = PluginNet.Companion.PublicDns()
                override fun lookup(hostname: String) =
                    if (testing && hostname == "localhost") Dns.SYSTEM.lookup(hostname) else try { checked.lookup(hostname) } catch (e: UnknownHostException) {
                        throw if (e.message?.startsWith("not on the internet") == true) UnknownHostException("$hostname is not on the internet") else e
                    }
            }).build()
        }
    }
}
