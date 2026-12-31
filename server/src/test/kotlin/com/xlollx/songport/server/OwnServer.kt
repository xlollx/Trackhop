package com.xlollx.songport.server

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Collections
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

/** A certificate made for a test, with its key: [cn] its name, [san] what it is for ("dns:nas.lan"), [days] how long from [start]. */
class OwnCert(cn: String = "nas", san: String? = "dns:nas.lan", start: String = "-1d", days: Int = 365) {
    private val store: KeyStore
    init {
        val dir = Files.createTempDirectory("songport-cert").toFile()
        try {
            val f = File(dir, "k.p12")
            val p = ProcessBuilder(listOf("${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", "t", "-keyalg", "EC", "-dname", "CN=$cn", "-startdate", start,
                "-validity", "$days", "-storetype", "PKCS12", "-keystore", f.path, "-storepass", PASS) + (san?.let { listOf("-ext", "san=$it") } ?: emptyList())).redirectErrorStream(true).start()
            val said = p.inputStream.bufferedReader().readText()
            check(p.waitFor() == 0) { said }
            store = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, PASS.toCharArray()) } }
        } finally { dir.deleteRecursively() }
    }
    val certificate get() = store.getCertificate("t") as X509Certificate
    val sha256: String get() = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }
    fun context(): SSLContext = SSLContext.getInstance("TLS").apply {
        init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, PASS.toCharArray()) }.keyManagers, null, null)
    }

    private companion object { const val PASS = "only-a-test" }
}

/** A https server on this machine that shows [cert], which can change; [requests] is everything that came through as a request. */
class OwnServer(@Volatile var cert: OwnCert, private val answer: (RecordedRequest) -> MockResponse = { MockResponse().setBody("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}""") }) : AutoCloseable {
    val requests: MutableList<RecordedRequest> = Collections.synchronizedList(ArrayList())
    private val web = MockWebServer().apply {
        useHttps(object : SSLSocketFactory() {
            private val now get() = cert.context().socketFactory
            override fun createSocket(s: Socket, host: String?, port: Int, autoClose: Boolean): Socket = now.createSocket(s, host, port, autoClose)
            override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: String?, port: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress?, port: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
            override fun getDefaultCipherSuites() = now.defaultCipherSuites
            override fun getSupportedCipherSuites() = now.supportedCipherSuites
        }, false)
        dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { requests += request; return answer(request) } }
        start(InetAddress.getByName("127.0.0.1"), 0)
    }
    val port: Int get() = web.port
    override fun close() = web.shutdown()
}
