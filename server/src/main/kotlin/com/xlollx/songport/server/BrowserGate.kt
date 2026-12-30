package com.xlollx.songport.server

import com.xlollx.songport.plugins.PluginNet
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.atomic.AtomicLong

/**
 * The only way out of the browser container: an HTTP proxy that lets the browser reach the internet
 * and nothing else. A page shown there cannot open the home network, this server, Trackhop's own
 * pages, another container or a cloud's metadata address, by name or by number: the gate resolves the
 * name itself, refuses it when any of its addresses is not a public one, and connects to the very
 * address it checked, so a name that changes its mind in between gains nothing. The web's two ports
 * and IPv4 only. No address is ever written anywhere.
 */
internal class BrowserGate(
    /** Trackhop's own names (SONGPORT_URL's host, SONGPORT_HOSTS): refused also where they are public. */
    private val own: Set<String>,
    private val start: () -> StartPage?,
    private val resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    /** Tests serve their made-up sites on this computer. */
    private val allowed: (InetAddress, Int) -> Boolean = { a, port -> PluginNet.isPublicAddress(a) && port in PORTS },
    private val connect: (InetSocketAddress) -> Socket = { a -> Socket(java.net.Proxy.NO_PROXY).apply { connect(a, 10_000); tcpNoDelay = true } },
) {
    /** What one opening may bring in: a sign-in is a few MB, a film is not one. */
    private val left = AtomicLong(MAX_BYTES)
    @Volatile var refused = 0
        private set

    /** One connection of the browser, answered to its end. The streams are the caller's to close. */
    fun serve(input: InputStream, output: OutputStream) {
        val head = HttpHead.read(input) ?: return
        if (head.method == "CONNECT") {
            val host = head.target.substringBeforeLast(':')
            val port = head.target.substringAfterLast(':', "").toIntOrNull() ?: return answer(output, 400)
            val to = open(host, port) ?: return refuse(output)
            to.use {
                output.write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray()); output.flush()
                relay(input, output, it)
            }
            return
        }
        val url = runCatching { URI(head.target) }.getOrNull()?.takeIf { it.scheme.equals("http", ignoreCase = true) && it.host != null } ?: return refuse(output)
        val target = (url.rawPath?.ifEmpty { "/" } ?: "/") + (url.rawQuery?.let { "?$it" } ?: "")
        if (url.host.equals(StartPage.GATE_HOST, ignoreCase = true)) {
            val page = start() ?: return refuse(output)
            output.write(page.answer(HttpHead(head.method, target, head.headers))); output.flush()
            return
        }
        val port = if (url.port > 0) url.port else 80
        val to = open(url.host!!, port) ?: return refuse(output)
        to.use {
            // One request per connection: the next one is checked anew.
            val drop = setOf("connection", "proxy-connection", "proxy-authorization", "keep-alive", "host")
            val lines = head.headers.filter { h -> h.first.lowercase() !in drop }.joinToString("") { h -> "${h.first}: ${h.second}\r\n" }
            it.getOutputStream().write("${head.method} $target HTTP/1.1\r\nHost: ${url.host}${if (port == 80) "" else ":$port"}\r\n${lines}Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            relay(input, output, it)
        }
    }

    /** A connection to [host] when it is on the internet and not Trackhop's own; null otherwise. */
    private fun open(host: String, port: Int): Socket? {
        val name = host.trim('[', ']').trimEnd('.').lowercase()
        if (name.isEmpty() || name in own || name == "localhost" || name.endsWith(".localhost")) return null
        val all = runCatching { resolve(name) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        if (all.any { !allowed(it, port) }) return null
        // The address of Trackhop's own name, under another one.
        if (own.isNotEmpty() && all.any { it in ownAddresses }) return null
        // By IPv4 only: with IPv6 a printer or a router of the home has an address like any other of the
        // internet's, closed to the outside by the router and not to who is at home, as this gate is.
        return all.filterIsInstance<java.net.Inet4Address>().take(4).firstNotNullOfOrNull { a -> runCatching { connect(InetSocketAddress(a, port)) }.getOrNull() }
    }

    private val ownAddresses: Set<InetAddress> by lazy { own.flatMap { n -> runCatching { resolve(n) }.getOrDefault(emptyList()) }.toSet() }

    private fun relay(input: InputStream, output: OutputStream, to: Socket) {
        to.soTimeout = IDLE_MS
        val up = Thread({ runCatching { HttpHead.copy(input, to.getOutputStream()) }; runCatching { to.shutdownOutput() } }, "browser-gate-up").apply { isDaemon = true; start() }
        runCatching {
            val from = to.getInputStream()
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = from.read(buf)
                if (n < 0 || left.addAndGet(-n.toLong()) < 0) break
                output.write(buf, 0, n); output.flush()
            }
        }
        runCatching { to.close() }
        // The browser's end is closed by the caller, which ends the other direction.
        up.interrupt()
    }

    private fun refuse(output: OutputStream) { refused++; answer(output, 403) }
    private fun answer(output: OutputStream, code: Int) {
        runCatching { output.write("HTTP/1.1 $code ${if (code == 403) "Forbidden" else "Bad Request"}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); output.flush() }
    }

    companion object {
        private val PORTS = setOf(80, 443)
        private const val IDLE_MS = 5 * 60_000
        private const val MAX_BYTES = 1L shl 30
    }
}
