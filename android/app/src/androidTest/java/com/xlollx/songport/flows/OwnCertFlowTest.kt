package com.xlollx.songport.flows

import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.auth.ServerLoginActivity
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.OwnCerts
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Collections
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.security.auth.x500.X500Principal
import kotlin.concurrent.thread

/**
 * A home server with a certificate of its own, made on this device for the test: the question before the password is
 * sent, kept when the page is made anew, the sign-in that goes on after the yes, and the way out in the account's card.
 */
@RunWith(AndroidJUnit4::class)
class OwnCertFlowTest : FlowTest() {
    override val connectedAtStart: List<String> = listOf("subsonic")

    private val requests = Collections.synchronizedList(ArrayList<String>())
    private lateinit var socket: SSLServerSocket
    private val address get() = "127.0.0.1:${socket.localPort}"
    private val url get() = "https://$address"
    private val env get() = AndroidEnv.of(app)

    /** Shows the certificate [alias] and answers as Navidrome to whoever goes on. */
    private fun serve(alias: String, port: Int = 0) {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256).setCertificateSubject(X500Principal("CN=$alias")).build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
        val all = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val chain = all.getCertificateChain(alias).map { it as java.security.cert.X509Certificate }.toTypedArray()
        val key = all.getKey(alias, null) as java.security.PrivateKey
        val keys = object : javax.net.ssl.X509ExtendedKeyManager() {
            override fun chooseServerAlias(keyType: String?, issuers: Array<out java.security.Principal>?, socket: java.net.Socket?) = alias
            override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out java.security.Principal>?, engine: javax.net.ssl.SSLEngine?) = alias
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out java.security.Principal>?, socket: java.net.Socket?): String? = null
            override fun getServerAliases(keyType: String?, issuers: Array<out java.security.Principal>?) = arrayOf(alias)
            override fun getClientAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String>? = null
            override fun getCertificateChain(a: String?) = chain
            override fun getPrivateKey(a: String?) = key
        }
        val s = SSLContext.getInstance("TLS").apply { init(arrayOf(keys), null, null) }.serverSocketFactory
            .createServerSocket(port, 20, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        socket = s
        thread(isDaemon = true) {
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        c.use {
                            it.soTimeout = 5_000
                            val r = it.getInputStream().bufferedReader()
                            val first = r.readLine() ?: return@use
                            while (!r.readLine().isNullOrEmpty()) Unit
                            requests += first
                            val body = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""
                            it.getOutputStream().run { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() }
                        }
                    }
                }
            }
        }
    }

    @Before fun aServerAtHome() {
        Http.onRequest = { host -> if (host != "127.0.0.1") throw java.io.IOException("UI test: network is closed ($host)") }
        Providers.testDoubles = listOf(SubsonicProvider())
        env.tokens.clear("subsonic"); env.tokens.clear(OwnCerts.STORE_ID)
        OwnCerts.start(env)
        serve("home-nas")
    }

    @After fun tidy() {
        runCatching { socket.close() }
        env.tokens.clear("subsonic"); env.tokens.clear(OwnCerts.STORE_ID)
        OwnCerts.start(env)
        Providers.testDoubles = emptyList()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry("home-nas"); deleteEntry("other-nas") } }
    }

    private fun waitFor(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && !what()) Thread.sleep(100)
        compose.waitForIdle()
    }

    private fun openLogin() {
        val before = resumed()
        app.startActivity(Intent(app, ServerLoginActivity::class.java).putExtra(ServerLoginActivity.EXTRA_PROVIDER, "subsonic").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        waitFor { resumed() != null && resumed() !== before && resumed() is ServerLoginActivity }
    }

    private fun recreate() {
        val before = resumed()!!
        instr.runOnMainSync { before.recreate() }
        waitFor { resumed() != null && resumed() !== before }
    }

    private fun type(label: Int, text: String) = scrollTo(compose.onNode(hasSetTextAction() and hasText(s(label)))).performTextInput(text)

    private fun fillAndSend() {
        type(R.string.login_url, url)
        type(R.string.login_user, "anna")
        type(R.string.login_password, "made-up-pw")
        click(s(R.string.login_submit))
    }

    @Test
    fun theCertificateIsAskedAboutBeforeThePasswordIsSent() {
        openLogin()
        waitText(s(R.string.login_user))
        fillAndSend()
        waitText(s(R.string.cert_title))
        waitText("home-nas")
        waitText(s(R.string.cert_self))
        snapshot("cert-new-light")
        assertEquals("nothing was sent before the yes", emptyList<String>(), requests.toList())
        recreate()
        waitText(s(R.string.cert_title))
        // No: nothing is kept, and the form says why it stopped.
        clickInDialog(s(R.string.cancel))
        waitText(s(R.string.cert_refused_here, address))
        assertNull(OwnCerts.of(url))
        // Yes: the sign-in goes on by itself, with the password that was typed.
        click(s(R.string.login_submit))
        waitText(s(R.string.cert_title))
        clickInDialog(s(R.string.cert_trust))
        waitFor { env.tokens.get("subsonic") != null && resumed() is MainActivity }
        assertEquals(url, env.tokens.get("subsonic")!!.extra["url"])
        assertNotNull(OwnCerts.of(url))
        assertTrue(requests.isNotEmpty())
    }

    @Test
    fun theAccountShowsWhatIsTrustedAndAChangedOneIsSaid() {
        store.updateSettings { it.copy(themeMode = "DARK") }
        kotlinx.coroutines.runBlocking {
            assertTrue(OwnCerts.trust(OwnCerts.look(url)!!))
            SubsonicProvider().login(env, url, "anna", "made-up-pw")
        }
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(address, substring = true)
        waitText(s(R.string.cert_forget))
        snapshot("cert-account-dark")
        // Set up again, with a new certificate, at the same address.
        val port = socket.localPort
        socket.close()
        serve("other-nas", port)
        val sent = requests.size
        click(s(R.string.cert_look))
        waitText(s(R.string.cert_changed_title))
        waitText("other-nas")
        snapshot("cert-changed-dark")
        assertEquals("nothing goes to the new one", sent, requests.size)
        clickInDialog(s(R.string.cancel))
        waitGone(s(R.string.cert_changed_title))
        click(s(R.string.cert_forget))
        waitGone(s(R.string.cert_forget))
        assertNull(OwnCerts.of(url))
    }
}
