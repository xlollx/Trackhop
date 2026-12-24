package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** One password for the whole server: after too many wrong ones the right one waits too, and the page says so. */
class PasswordWaitWebTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theWaitAfterWrongPasswordsIsSaidTheSameToTheRightOne() {
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("one"), Strings(emptyMap()), "http://127.0.0.1")
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        try {
            fun ask(password: String?, accept: String? = null): HttpResponse<String> = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}/")).apply {
                    accept?.let { header("Accept", it) }
                    password?.let { header("Authorization", "Basic " + Base64.getEncoder().encodeToString("admin:$it".toByteArray())) }
                }.build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            repeat(LoginLimit.FREE) { assertEquals(401, ask("guess$it").statusCode()) }
            val answers = listOf("sekret", "guess9").map { ask(it, "text/html") }
            for (r in answers) {
                assertEquals(429, r.statusCode())
                assertEquals("1", r.headers().firstValue("Retry-After").get())
                // No new question: the browser would show its password box in place of the reason.
                assertTrue(r.headers().firstValue("WWW-Authenticate").isEmpty)
                assertTrue(r.body(), "Too many wrong passwords: wait a second" in r.body())
            }
            assertEquals("Too many wrong passwords: wait a second", ask("sekret").body())
            // A visit without a password is asked for one, as ever.
            assertEquals(401, ask(null).statusCode())
            Thread.sleep(1_100)
            assertEquals(200, ask("sekret").statusCode())
        } finally { server.stop(0) }
    }
}
