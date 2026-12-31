package com.xlollx.songport.diy

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.plugins.PluginNet
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

/** Desktop and Docker's own way to make a recipe's calls, against a server on this machine. */
class HttpRecipeTransportTest {
    private val env = ContractEnv()
    private val server = MockWebServer().apply { start() }
    private val host = server.hostName
    private val transport = HttpRecipeTransport(env.tokens, PluginNet.forTests())
    private val session = RecipeSession(mapOf(host to "sid=abc", "other.example" to "sid=other"), mapOf(host to mapOf("Authorization" to "Bearer k1", "x-extra" to "1"), "other.example" to mapOf("authorization" to "Bearer k2")), "Mozilla/5.0 Test")

    init { env.tokens.set("custom.1", session.toTokens()) }
    @After fun tearDown() { server.shutdown(); env.dataDir.deleteRecursively() }

    private fun call(url: String = server.url("/x").toString(), body: String? = null, hosts: Set<String> = setOf(host), headers: List<String> = listOf("authorization"), max: Long = 1_000, cookies: Boolean = true) =
        RecipeCall("custom.1", hosts, if (body == null) "GET" else "POST", url, body, "application/x-www-form-urlencoded".takeIf { body != null }, cookies, headers, maxBytes = max, timeoutMs = 5_000)

    private fun fails(kind: RecipeException.Kind, c: RecipeCall, t: RecipeTransport = transport) {
        try { runBlocking { t.send(c) } } catch (e: RecipeException) { assertEquals(kind, e.kind); assertFalse(e.message, host in e.message!!); return }
        fail("expected $kind")
    }

    @Test fun sendsThisHostsSignInAndOnlyTheHeadersTheRecipeNames() = runBlocking {
        server.enqueue(MockResponse().setBody("{}")); server.enqueue(MockResponse().setBody("{}"))
        assertEquals("{}", transport.send(call()).text)
        server.takeRequest().let { r ->
            assertEquals(listOf("sid=abc", "Bearer k1", null, "Mozilla/5.0 Test"), listOf(r.getHeader("Cookie"), r.getHeader("Authorization"), r.getHeader("x-extra"), r.getHeader("User-Agent")))
        }
        transport.send(call(body = "a=1&b=%20", headers = emptyList(), cookies = false))
        server.takeRequest().let { r ->
            assertEquals(listOf("POST", "a=1&b=%20", "application/x-www-form-urlencoded", null, null), listOf(r.method, r.body.readUtf8(), r.getHeader("Content-Type"), r.getHeader("Cookie"), r.getHeader("Authorization")))
        }
    }

    @Test fun anErrorOfTheSiteIsAnAnswer() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setHeader("cf-mitigated", "challenge").setBody("<html>"))
        val a = transport.send(call())
        assertEquals(403, a.code)
        assertTrue(a.checks)
    }

    @Test fun neverSentAnywhereElse() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://evil.example/"))
        fails(RecipeException.Kind.SIGN_IN, call())
        assertEquals(1, server.requestCount)
        fails(RecipeException.Kind.ADDRESS, call(hosts = setOf("api.musicablu.example")))
        fails(RecipeException.Kind.ADDRESS, call(url = "ftp://$host/x"))
        assertEquals("not even asked", 1, server.requestCount)
    }

    @Test fun aLongAnswerIsNotRead() {
        server.enqueue(MockResponse().setBody("x".repeat(5_000)))
        server.enqueue(MockResponse().setChunkedBody("x".repeat(5_000), 100))
        repeat(2) { fails(RecipeException.Kind.TOO_LONG, call()) }
    }

    @Test fun aPublicNameThatLeadsHomeIsRefusedWhenItConnects() {
        for (a in listOf("127.0.0.1", "192.168.1.20", "::1")) {
            val home = PluginNet(testing = false, names = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByName(a)) })
            env.tokens.set("custom.1", RecipeSession(mapOf("api.musicablu.example" to "sid=abc")).toTokens())
            fails(RecipeException.Kind.ADDRESS, call(url = "https://api.musicablu.example/x", hosts = setOf("api.musicablu.example")), HttpRecipeTransport(env.tokens, home))
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun noConnectionIsSaidWithoutTheSitesName() {
        val gone = object : Dns { override fun lookup(hostname: String): List<InetAddress> = throw java.net.UnknownHostException("$hostname: no address") }
        val e = runCatching { runBlocking { HttpRecipeTransport(env.tokens, PluginNet(testing = false, names = gone)).send(call(url = "https://api.musicablu.example/x", hosts = setOf("api.musicablu.example"))) } }.exceptionOrNull()!!
        assertTrue("$e", e is IOException)
        assertFalse("$e", "musicablu" in "$e")
        server.shutdown()
        val closed = runCatching { runBlocking { transport.send(call()) } }.exceptionOrNull()!!
        assertTrue("$closed", closed is IOException && host !in closed.message!!)
    }

    @Test fun aSignInWithAnotherHeaderInsideIsNotSent() {
        env.tokens.set("custom.1", RecipeSession(headers = mapOf(host to mapOf("authorization" to "x\r\nHost: evil"))).toTokens())
        fails(RecipeException.Kind.SIGN_IN, call())
        assertEquals(0, server.requestCount)
    }

    @Test fun theSignInStaysInTheVaultUnderItsService() {
        assertTrue(transport.signedIn("custom.1"))
        assertEquals(session.copy(headers = session.headers.mapValues { h -> h.value.mapKeys { it.key.lowercase() } }), RecipeSession.of(env.tokens.get("custom.1")!!))
        transport.move("custom.1", "custom.2")
        assertEquals(setOf("custom.2"), env.tokens.ids())
        transport.forget("custom.2")
        assertNull(env.tokens.get("custom.2"))
        fails(RecipeException.Kind.SIGN_IN, call())
        assertEquals(RecipeSession(), RecipeSession.of(Tokens(accessToken = "x", extra = mapOf("cookie" to "a", "header x" to "b"))))
    }
}
