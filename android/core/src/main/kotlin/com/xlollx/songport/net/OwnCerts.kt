package com.xlollx.songport.net

import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.CredentialsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * A home server with a certificate of its own, which no authority of the system vouches for. The person looks at it
 * once ([look]) and says yes ([trust]); from then on that certificate, and no other, is accepted for that host and port.
 *
 * Trackhop's clients keep the system's check: a request to a trusted host and port goes out through a client made for
 * that one trust ([client]), whose TLS context, name check and connections are nobody else's. Nothing here accepts a
 * certificate it was not told of. A public service ([ServiceHosts]) is never trusted this way, whatever is kept.
 *
 * Kept on this device only, in the token vault under [STORE_ID]: no backup carries it, none brings one in.
 */
object OwnCerts {
    const val STORE_ID = "__own_certs__"

    /** The certificate ([sha256] of the whole of it, hex) the person trusted for [host] and [port]. */
    data class Trust(val host: String, val port: Int, val sha256: String, val name: String, val from: Long, val until: Long, val at: Long) {
        val expired: Boolean get() = until in 1 until System.currentTimeMillis()
    }

    enum class Kind {
        /** No authority of the system vouches for it, or it is another name's; nothing was trusted there before. */
        NEW,
        /** Not the one that was trusted there. */
        CHANGED,
        /** Not the one that was trusted there, and the system accepts it by itself: the trust is no longer needed. */
        NOW_GOOD,
    }

    /** The certificate a server showed to [look]. The texts come from it: anyone may have written them. */
    class Seen(
        val host: String, val port: Int, val kind: Kind, val sha256: String, val name: String,
        /** Who signed it; null when it did itself. */
        val issuer: String?,
        val from: Long, val until: Long,
        /** It is for [host]. */
        val matches: Boolean,
        /** The one trusted before, for [Kind.CHANGED] and [Kind.NOW_GOOD]. */
        val before: Trust?,
    ) {
        val address: String get() = address(host, port)
        val expired: Boolean get() = until < System.currentTimeMillis()
        /** An address on the internet: there a certificate of one's own is rare, and somebody in between is not. */
        val away: Boolean get() = !TypedAddress.isHome(host)
    }

    /** A server's certificate was refused. [message] is already in the person's language. */
    class Refused(message: String, cause: Throwable) : SSLHandshakeException(message) {
        init { initCause(cause) }
    }

    @Volatile private var env: Env? = null
    @Volatile private var read: Map<String, Trust>? = null
    private val pins = ConcurrentHashMap<Trust, Pin>()

    /** Whose trusts these are: at the start, before any request. They are read when the first one goes out. */
    fun start(env: Env) {
        this.env = env
        read = null
        pins.clear()
    }

    private fun key(host: String, port: Int) = "${host.lowercase()}:$port"

    /** "nas.lan", "nas.lan:8443": as an address shows it. */
    fun address(host: String, port: Int): String = (if (':' in host) "[$host]" else host) + if (port == 443) "" else ":$port"

    // ------------------------------------------------------------------ what is kept

    private fun trusts(): Map<String, Trust> = read ?: synchronized(this) {
        read ?: load().also { read = it }
    }

    private fun load(): Map<String, Trust> {
        val e = env ?: return emptyMap()
        val kept = runCatching { e.tokens.get(STORE_ID) }.getOrNull()?.extra.orEmpty().mapNotNull { (k, v) -> parse(k, v)?.let { k to it } }.toMap()
        // One whose sign-in was never finished has no account it could be seen or taken away on.
        val used = (if (kept.isEmpty()) null else used(e.tokens)) ?: return kept
        return kept.filterKeys { it in used }.also { if (it.size != kept.size) write(e.tokens, it) }
    }

    private fun parse(key: String, value: String): Trust? {
        val at = key.lastIndexOf(':')
        val v = value.split('|', limit = 5)
        if (at <= 0 || v.size != 5 || !HEX.matches(v[0])) return null
        val host = key.substring(0, at)
        if (ServiceHosts.known(host)) return null
        return Trust(host, key.substring(at + 1).toIntOrNull() ?: return null, v[0], v[4], v[1].toLongOrNull() ?: 0, v[2].toLongOrNull() ?: 0, v[3].toLongOrNull() ?: 0)
    }

    private fun write(vault: TokenVault, all: Map<String, Trust>) {
        if (all.isEmpty()) vault.clear(STORE_ID)
        else vault.set(STORE_ID, Tokens("", extra = all.mapValues { (_, t) -> "${t.sha256}|${t.from}|${t.until}|${t.at}|${t.name}" }))
    }

    @Synchronized private fun change(f: (Map<String, Trust>) -> Map<String, Trust>) {
        val e = env ?: return
        val before = trusts()
        val after = f(before)
        if (after == before) return
        write(e.tokens, after)
        read = after
        pins.keys.retainAll(after.values.toSet())
        // The connections made with a trust that is gone, those at rest: none is used again in any case, its client is gone.
        runCatching { Http.client.connectionPool.evictAll() }
        e.log("server", if (after.size > before.size) "a server's own certificate was trusted" else "the trusted certificates of servers changed")
    }

    /** The addresses (host:port) an account or the user's own Trackhop server is at; null when the vault cannot say. */
    private fun used(vault: TokenVault): Set<String>? {
        val ids = runCatching { vault.ids() }.getOrNull()?.takeIf { STORE_ID in it } ?: return null
        return runCatching { (ids - STORE_ID).flatMap { id -> vault.get(id)?.extra.orEmpty().let { x -> ADDRESSES.mapNotNull { x[it] } }.mapNotNull(::keyOf) }.toSet() }.getOrNull()
    }

    private val ADDRESSES = listOf("url", CredentialsProvider.AWAY_URL, "address", "away")
    private val HEX = Regex("[0-9a-f]{64}")

    private fun keyOf(url: String): String? = url.toHttpUrlOrNull()?.takeIf { it.isHttps }?.let { key(it.host, it.port) }

    /** The certificate trusted for the https address [url], or null. */
    fun of(url: String?): Trust? = url?.let(::keyOf)?.let { trusts()[it] }

    /** The certificates trusted for [urls], one for each address. */
    fun of(urls: Collection<String?>): List<Trust> = urls.mapNotNull(::of).distinct()

    /** The hosts there is a trust for: what a report hides. */
    fun hosts(): Set<String> = trusts().values.map { it.host }.toSet()

    /** The person said yes to [seen]: to what was shown, not to what the server shows now. False for a public service. */
    fun trust(seen: Seen): Boolean {
        if (ServiceHosts.known(seen.host) || env == null) return false
        val k = key(seen.host, seen.port)
        change { all ->
            if (seen.kind == Kind.NOW_GOOD) all - k
            else all + (k to Trust(seen.host.lowercase(), seen.port, seen.sha256, seen.name, seen.from, seen.until, System.currentTimeMillis()))
        }
        return true
    }

    /**
     * The yes of a caller that only has the fingerprint it was shown (a form, the API): the certificate at [url] is looked
     * at again and taken if it is still that one. False when it is another: what it is now has to be shown first.
     */
    suspend fun trust(url: String, sha256: String): Boolean {
        val asked = sha256.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
        val seen = look(url) ?: return true
        return seen.sha256 == asked && trust(seen)
    }

    /** No longer trusted: the next request to it asks again. */
    fun forget(host: String, port: Int) = change { it - key(host, port) }

    /** Takes away the trusts of the addresses no account is at any more: called when one is signed out or its address changes. */
    fun tidy() {
        val e = env ?: return
        if (trusts().isEmpty()) return
        val used = used(e.tokens) ?: return
        change { all -> all.filterKeys { it in used } }
    }

    // ------------------------------------------------------------------ the requests

    /** [base], or the client of the one certificate trusted for [url]'s host and port. */
    fun client(base: OkHttpClient, url: HttpUrl): OkHttpClient {
        if (!url.isHttps) return base
        val t = trusts()[key(url.host, url.port)] ?: return base
        if (ServiceHosts.known(url.host)) return base
        val pin = pins.getOrPut(t) { Pin(t) }
        return base.newBuilder().sslSocketFactory(pin.sockets, pin).hostnameVerifier(pin).addNetworkInterceptor(pin).build()
    }

    /** Accepts one certificate, for one host and port. */
    private class Pin(private val trust: Trust) : X509TrustManager, HostnameVerifier, Interceptor {
        // A context of its own: a TLS session made with this certificate is never resumed by another client.
        val sockets: SSLSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@Pin), null) }.socketFactory

        private fun isIt(c: java.security.cert.Certificate?) = c != null && MessageDigest.isEqual(fingerprint(c).toByteArray(), trust.sha256.toByteArray())

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (!isIt(chain?.firstOrNull())) throw CertificateException("not the certificate that was trusted for this server")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("no clients here")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

        override fun verify(hostname: String?, session: SSLSession?): Boolean =
            hostname.equals(trust.host, ignoreCase = true) && isIt(runCatching { session?.peerCertificates?.firstOrNull() }.getOrNull())

        /** The last look before a request leaves: a client that follows redirects itself does not take the trust along. */
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val u = chain.request().url
            if (!u.isHttps || u.port != trust.port || !u.host.equals(trust.host, ignoreCase = true)) throw IOException("a redirect to another address")
            return chain.proceed(chain.request())
        }
    }

    // ------------------------------------------------------------------ the question

    private fun causes(e: Throwable?): Sequence<Throwable> = sequence {
        var t = e; var n = 0
        while (t != null && n++ < 8) { yield(t); t.suppressed.forEach { s -> yield(s); s.cause?.let { yield(it) } }; t = t.cause?.takeIf { it !== t } }
    }

    /** [e] says that a server's certificate was refused: by the system, or for not being the trusted one. */
    fun refused(e: Throwable?): Boolean = causes(e).any { it is CertificateException || it is CertPathValidatorException || it is SSLPeerUnverifiedException }

    /** [e] of a request to [url] with words a person can act on, when it is a personal server's certificate that was refused. */
    fun said(e: IOException, url: HttpUrl): IOException {
        val env = env ?: return e
        if (e is Refused || !refused(e) || ServiceHosts.known(url.host)) return e
        return Refused(runCatching { env.text("cert_refused", address(url.host, url.port)) }.getOrNull() ?: return e, e)
    }

    /**
     * The certificate the https address [url] shows, when Trackhop does not accept it as things are; null when it does, when
     * nothing answers there, or for a public service. The handshake is given up as soon as the certificate is there: no
     * request is made, so nothing of the sign-in is sent.
     */
    suspend fun look(url: String): Seen? = withContext(Dispatchers.IO) {
        val u = TypedAddress.withHttps(url).toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return@withContext null
        if (ServiceHosts.known(u.host)) return@withContext null
        val eye = Eye()
        val c = Http.noRedirects.newBuilder().apply { networkInterceptors().clear() }.retryOnConnectionFailure(false).followRedirects(false)
            .connectTimeout(ServerAddresses.connectTimeoutMs(u.toString()) ?: ServerAddresses.PROBE_REMOTE_CONNECT_MS, TimeUnit.MILLISECONDS).callTimeout(15, TimeUnit.SECONDS)
            .connectionPool(okhttp3.ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
            .sslSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(eye), null) }.socketFactory, eye).build()
        runCatching { c.newCall(Request.Builder().url(u.newBuilder().encodedPath("/").query(null).username("").password("").build()).build()).execute().close() }
        val chain = eye.chain ?: return@withContext null
        val cert = chain[0]
        val sha = fingerprint(cert)
        val before = trusts()[key(u.host, u.port)]
        if (before?.sha256 == sha) return@withContext null
        val matches = okhttp3.internal.tls.OkHostnameVerifier.verify(u.host, cert)
        val good = matches && runCatching { system().checkServerTrusted(chain, eye.authType ?: "RSA") }.isSuccess
        if (good && before == null) return@withContext null
        val issuer = cert.issuerX500Principal
        Seen(
            u.host, u.port, if (good) Kind.NOW_GOOD else if (before != null) Kind.CHANGED else Kind.NEW, sha,
            nameOf(cert.subjectX500Principal.name).ifEmpty { names(cert).firstOrNull().orEmpty() }.ifEmpty { "?" },
            if (issuer == cert.subjectX500Principal) null else nameOf(issuer.name).ifEmpty { "?" },
            cert.notBefore.time, cert.notAfter.time, matches, before,
        )
    }

    /** [look] at each of [urls] (home and away) after a sign-in failed with [e]; the first that needs a word. */
    suspend fun ask(e: Throwable?, urls: List<String?>): Seen? {
        if (!refused(e)) return null
        for (u in urls) if (!u.isNullOrBlank()) look(u)?.let { return it }
        return null
    }

    /** Sees the certificate and gives up: a connection with it is never made. */
    private class Eye : X509TrustManager {
        @Volatile var chain: Array<X509Certificate>? = null
        @Volatile var authType: String? = null
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (!chain.isNullOrEmpty()) { this.authType = authType; this.chain = Array(chain.size) { chain[it] } }
            throw CertificateException("only looked at")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("no clients here")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** The system's own check. A test has an authority of its own. */
    @Volatile internal var system: () -> X509TrustManager = { TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        .trustManagers.filterIsInstance<X509TrustManager>().first() }

    private fun fingerprint(c: java.security.cert.Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }

    /** "3F:0A:…", as browsers, NAS pages and openssl show it. */
    fun shown(sha256: String): String = sha256.uppercase(java.util.Locale.ROOT).chunked(2).joinToString(":")

    private fun nameOf(dn: String): String =
        Regex("""(?:^|[,+])CN=((?:\\.|[^,+\\])*)""").find(dn)?.groupValues?.get(1)?.replace(Regex("""\\(.)"""), "$1").orEmpty().let(::clean)

    /** The names it is for: DNS names and IP addresses. */
    private fun names(c: X509Certificate): List<String> = runCatching { c.subjectAlternativeNames }.getOrNull().orEmpty()
        .filter { it[0] == 2 || it[0] == 7 }.mapNotNull { (it[1] as? String)?.let(::clean) }.filter { it.isNotEmpty() }

    /** What a certificate says is a stranger's text: one line, short, no signs that turn or hide the words around it. */
    private fun clean(s: String): String = s.filter { !it.isISOControl() && it.category != CharCategory.FORMAT && it != '|' && it != '\u2028' && it != '\u2029' }.trim().take(80)
}
