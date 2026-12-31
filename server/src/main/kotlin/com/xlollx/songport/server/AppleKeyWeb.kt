package com.xlollx.songport.server

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.server.Html.h
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/*
 * Apple Music with one's own developer token, in the iPhone app: what AppleAuthActivity does on Android. Apple has
 * no sign-in for apps: the music user token comes only from MusicKit JS, which runs in a page of ours (Android's own
 * auth.html, the same file) in a window of the app; Apple's sign-in opens above it. The native MusicKit is not used:
 * it asks a paid account of whoever signs the app.
 */

/** Installed only where a window can show the page ([BrowserEngine.own]). */
internal fun appleKeyOffered(): Boolean = Auth.appRedirect != null && BrowserEngine.own != null

private val SITE = WebSite(AppleMusicProvider.SERVICE, "Apple Music", "https://music.apple.com/", "https://music.apple.com/")

/** The page MusicKit runs in, on this computer for this one sign-in: Android's, with what it asks the app answered here. */
internal class AppleKeyPage(private val html: String) : AutoCloseable {
    private val path = "/" + java.math.BigInteger(130, java.security.SecureRandom()).toString(36)
    private val socket = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    val at: String get() = "http://127.0.0.1:${socket.localPort}$path"

    init {
        Thread({ runCatching { while (true) socket.accept().use { c -> c.soTimeout = 5_000; runCatching { serve(c) } } } }, "apple-page").apply { isDaemon = true }.start()
    }

    private fun serve(c: Socket) {
        val head = HttpHead.read(c.getInputStream()) ?: return
        val body = (if (head.method == "GET" && head.target.substringBefore('?') == path) html else "").toByteArray()
        c.getOutputStream().write(("HTTP/1.1 ${if (body.isEmpty()) "404 Not Found" else "200 OK"}\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray() + body)
        c.getOutputStream().flush()
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        /** Where MusicKit JS comes from; the tests have a made-up one. */
        @Volatile internal var musicKit = "https://js-cdn.music.apple.com"

        /** The page leaves the token at the end of its own address, where the window's owner reads it: iOS closes a listening door while the person is in another app for a code. */
        private const val TOKEN = "#token="
        fun token(address: String?): String? = address?.substringAfter(TOKEN, "")?.takeIf { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it, "UTF-8").trim() }

        /** Android's page with a few lines before it in the place of the app's JavaScript interface. */
        fun html(env: Env, language: String): String {
            val page = AppleKeyPage::class.java.getResourceAsStream("/applemusic/auth.html")!!.use { String(it.readBytes()) }
            val words = jsonOf(
                "lang" to language, "loading" to env.text("loading"), "signIn" to env.text("login_title", "Apple Music"), "connecting" to env.text("connecting"),
                "failed" to env.text("auth_failed", "%"), "unreachable" to env.text("net_unreachable"),
            ).toString().replace("<", "\\u003c")
            val bridge = """<script>var Bridge={texts:function(){return ${JsonPrimitive(words).toString().replace("<", "\\u003c")}},onError:function(){},
onToken:function(t){history.replaceState(null,'','$TOKEN'+encodeURIComponent(t))}};</script>"""
            return page.replaceFirst("<body>", "<body>\n$bridge").replace("https://js-cdn.music.apple.com", musicKit)
        }
    }
}

/** Android's steps for the token, its field, and the sign-in once it is there. */
internal fun Web.appleKeyCard(p: AppleMusicProvider): String {
    val at = "/connectors/${q(p.id)}"
    EngineSessions.signIn(env, p.id)?.takeIf { it.running }?.let { return signInCard(at, it, buttons = false) }
    val guide = p.setupGuide!!
    val steps = env.textArray(guide.stepsArrayName).mapIndexed { i, step ->
        "<li>${h(step)}" + (guide.stepUrls.getOrNull(i)?.let { """ <a href="${h(it)}" target="_blank" rel="noopener">${th("web_open")}</a>""" } ?: "") + "</li>"
    }.joinToString("")
    val own = env.store.data.settings.clientIds[p.serviceId].orEmpty()
    return (if (!p.isConfigured(env)) "" else """<div class="card">${beforeSignIn(p.displayName, env.text("connect_where_apple"), "ios_connect_token")}${Html.postButton("$at/connect", tx("connect"))}</div>""") +
        """<form method="post" action="$at/settings" class="card"><p>${h(env.text(guide.whyName))}</p><ol>$steps</ol>
<label>${h(env.text(guide.fieldLabelName))}</label><textarea name="clientId" rows="5" autocomplete="off" autocapitalize="off" spellcheck="false">${h(own)}</textarea>
<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>"""
}

/** Opens the window; the page of the connector follows it, as with the other sign-ins. */
internal fun Web.appleKeyConnect(p: AppleMusicProvider): String? {
    val developer = p.developerToken(env)
    if (developer.isBlank()) return env.text("apple_token_missing")
    val place = BrowserEngine.own ?: return tx("web_this_service_cant_sign_in_from")
    val html = AppleKeyPage.html(env, env.locale.toLanguageTag())
    EngineSessions.begin(env, p.id, SITE, { e -> if (e is BrowserException) env.text(e.text, SITE.name) else env.text("auth_failed", e.message ?: e.javaClass.simpleName) }) { s ->
        val profile = BrowserEngine.profile(env.dataDir, p.id)
        EngineSessions.locked(profile) {
            AppleKeyPage(html).use { page ->
                // A new visitor each time, so that Apple asks which account.
                place.forget(profile)
                val token = place.window(profile, WindowStart(page.at + "?dt=" + q(developer), site = SITE)).use { w ->
                    s.window = w; s.step = EngineSessions.Step.OPEN
                    val until = System.currentTimeMillis() + EngineSessions.longestMs
                    var got: String? = null
                    while (got == null) {
                        if (s.said == false || w.cancelled) throw BrowserException("browser_error_closed", "the window was closed")
                        if (!w.open) throw BrowserException(if (w.cancelled) "browser_error_closed" else "browser_error_only", "the window was closed without a token")
                        if (System.currentTimeMillis() > until) throw BrowserException("browser_error_time", "nobody signed in")
                        Thread.sleep(300)
                        got = AppleKeyPage.token(w.address)
                    }
                    got
                }
                // The token is kept with the other sign-ins, and nowhere else.
                place.forget(profile)
                s.step = EngineSessions.Step.CHECKING
                runBlocking { p.completeAuth(env, mapOf("music_user_token" to token), "") }
            }
        }
    }
    return null
}
