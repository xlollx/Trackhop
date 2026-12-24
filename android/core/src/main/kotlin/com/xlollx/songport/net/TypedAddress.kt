package com.xlollx.songport.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.SocketException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * A personal server's address typed without http:// or https:// ("192.168.1.5:4533", as the browser's
 * bar shows it). It means https, everywhere but at home: there most servers have only http, so a home
 * address that does not speak https is taken with http ([resolve]). A public name never is: the
 * password would cross the internet in clear without the person having asked for it. An address typed
 * with its scheme is left alone.
 */
object TypedAddress {
    private val SCHEME = Regex("^(https?)://", RegexOption.IGNORE_CASE)

    fun hasScheme(typed: String): Boolean = SCHEME.containsMatchIn(typed.trim())

    /** [typed] without spaces around and slashes at the end; https:// where no scheme was typed. */
    fun withHttps(typed: String): String {
        val u = typed.trim().trimEnd('/')
        return if (hasScheme(u)) SCHEME.replace(u) { it.value.lowercase() } else "https://$u"
    }

    /** A name or an IP of the home network, a VPN or this machine, as far as the name says: [ServerAddresses.isLocal], `.internal`, a name without dots. */
    fun isHome(host: String): Boolean {
        val h = host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
        return h.isNotEmpty() && (ServerAddresses.isLocal(h) || h.endsWith(".internal") || ('.' !in h && ':' !in h))
    }

    /**
     * The address to sign in to for [typed]. Without a scheme and at home, https is tried first and http
     * only when the server there answers, but not with https; one that is off, or whose certificate is
     * refused, stays https. Nothing of the sign-in is sent to find out: no password, no extra header.
     */
    suspend fun resolve(typed: String): String = withContext(Dispatchers.IO) {
        val https = withHttps(typed)
        if (hasScheme(typed)) return@withContext https
        val url = https.toHttpUrlOrNull() ?: return@withContext https
        if (!isHome(url.host) || !leadsHome(url.host)) return@withContext https
        val why = failure(url) ?: return@withContext https
        val http = "http://" + https.removePrefix("https://")
        if (hungUp(why) && http.toHttpUrlOrNull()?.let { failure(it) == null } == true) http else https
    }

    /** Every address [host] leads to is a private one: a home name that a network answers with an address of its own on the internet is not. */
    private fun leadsHome(host: String): Boolean =
        runCatching { Http.dns.lookup(host) }.getOrNull()?.let { all -> all.isNotEmpty() && all.all { isPrivate(it) } } ?: false

    private fun isPrivate(a: InetAddress): Boolean = a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || ServerAddresses.isLocal(a.hostAddress?.substringBefore('%'))

    /** Without the interceptor that adds a server's extra headers: only a look, short, that follows no redirect. */
    private val look: OkHttpClient by lazy {
        Http.noRedirects.newBuilder().apply { networkInterceptors().clear() }.retryOnConnectionFailure(false)
            .connectTimeout(ServerAddresses.LOCAL_CONNECT_MS, TimeUnit.MILLISECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()
    }

    /** Why [url] gave no answer, or null when it gave one (any: a 404 too). */
    private fun failure(url: HttpUrl): IOException? =
        try { look.newCall(Request.Builder().url(url).build()).execute().close(); null } catch (e: IOException) { e }

    private fun causes(e: Throwable?): Sequence<Throwable> = generateSequence(e) { t -> t.cause?.takeIf { it !== t } }.take(8)

    /** The server took the connection and did not go on with https: it does not speak it. Not a certificate that is refused: that one does. */
    private fun hungUp(e: Throwable): Boolean {
        val all = causes(e).toList()
        if (all.any { it is CertificateException || it is SSLPeerUnverifiedException || it is java.security.cert.CertPathValidatorException }) return false
        return all.any { it is SSLException || it is EOFException } || all.any { it is SocketException && it !is java.net.ConnectException && it.message?.contains("reset", true) == true }
    }

    /**
     * [e] says that the server answered an https request with something else, http above all: the words of
     * the platforms' TLS (Java's, Android's). Only these: a connection cut half-way may be anything.
     */
    fun noHttps(e: Throwable?): Boolean = causes(e).any { t ->
        t is SSLException && t.message.orEmpty().let { m -> NOT_TLS.any { m.contains(it, ignoreCase = true) } }
    }

    private val NOT_TLS = listOf("Unsupported or unrecognized SSL message", "Unable to parse TLS packet header", "plaintext connection", "WRONG_VERSION_NUMBER", "HTTP_REQUEST")
}
