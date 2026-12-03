package com.xlollx.songport.auth

import com.xlollx.songport.providers.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Minuscolo server HTTP su 127.0.0.1 che intercetta il redirect OAuth.
 *
 * Serve per il flusso "installed app" di Google: un client OAuth di tipo *Desktop* non accetta
 * schemi personalizzati, accetta il loopback. Cosi' l'utente puo' usare le proprie credenziali
 * Google (e quindi la propria quota YouTube) senza che il redirect sia cablato nel manifest.
 *
 * Ascolta solo su loopback: nessun'altra app o dispositivo in rete puo' raggiungerlo, e resta
 * aperto un solo giro di autorizzazione.
 */
class LoopbackServer private constructor(private val socket: ServerSocket, private val texts: Texts) {

    /** The page the browser is left on: its title and line, said in the app's language. */
    class Texts(val doneTitle: String, val doneText: String, val failedTitle: String, val failedText: String)

    val port: Int get() = socket.localPort
    val redirectUri: String get() = "http://127.0.0.1:$port"

    /**
     * Attende il redirect del browser e restituisce i parametri della query (code/state/error).
     * Only the redirect itself is taken: a request to the root path carrying [expectedState]. Any
     * other connection (the browser's early or favicon request, another app, a page that probes the
     * local ports, one that sends nothing) is answered or dropped and the wait goes on. Never throws
     * for what a connection does; an empty map when the time is up or the port was closed.
     */
    suspend fun awaitRedirect(expectedState: String, timeoutMs: Int = 5 * 60 * 1000): Map<String, String> = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + timeoutMs
        socket.use { server ->
            var found: Map<String, String>? = null
            while (found == null) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                server.soTimeout = left.toInt().coerceAtLeast(1)
                // No answer within the time (Google's "Access blocked" page never sends one back), or the
                // port closed by a newer sign-in: an empty answer, never an exception, which would bring the whole app down.
                val client = try { server.accept() } catch (_: java.io.IOException) { break }
                found = try { client.use { serve(it, expectedState) } } catch (_: java.io.IOException) { null }
            }
            found ?: emptyMap()
        }
    }

    /** One connection: the redirect's parameters when it is the one awaited, null otherwise (answered 404). */
    private fun serve(conn: Socket, expectedState: String): Map<String, String>? {
        conn.soTimeout = READ_TIMEOUT_MS
        val reader = conn.getInputStream().bufferedReader()
        // Ci basta la request line: "GET /?code=...&state=... HTTP/1.1"
        val requestLine = reader.readLine() ?: return null
        val params = redirectParams(requestLine, expectedState)
        val (status, body) = when {
            params == null -> "404 Not Found" to ""
            params.containsKey("code") -> "200 OK" to page(texts.doneTitle, texts.doneText)
            else -> "200 OK" to page(texts.failedTitle, texts.failedText)
        }
        conn.getOutputStream().apply {
            write(
                ("HTTP/1.1 $status\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${body.toByteArray().size}\r\n" +
                    "Connection: close\r\n\r\n" + body).toByteArray()
            )
            flush()
        }
        return params
    }

    fun close() = runCatching { socket.close() }.let { }

    companion object {
        private const val READ_TIMEOUT_MS = 10_000

        /** Apre una porta libera sul loopback. */
        suspend fun open(texts: Texts): LoopbackServer = withContext(Dispatchers.IO) {
            LoopbackServer(ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")), texts)
        }

        /**
         * The parameters of [requestLine] when it is the redirect awaited: a GET of the root path whose
         * `state` is [expectedState] (with a code or an error). Null for anything else.
         */
        internal fun redirectParams(requestLine: String, expectedState: String): Map<String, String>? {
            val parts = requestLine.split(' ')
            if (parts.size < 2 || parts[0] != "GET") return null
            val target = parts[1]
            if (target.substringBefore('?') != "/") return null
            val params = parseQuery(target)
            if (expectedState.isEmpty() || params["state"] != expectedState) return null
            return params
        }

        private fun parseQuery(target: String): Map<String, String> {
            val query = target.substringAfter('?', "")
            if (query.isBlank()) return emptyMap()
            return query.split('&').mapNotNull { pair ->
                val i = pair.indexOf('=')
                if (i <= 0) null
                else runCatching {
                    URLDecoder.decode(pair.substring(0, i), "UTF-8") to URLDecoder.decode(pair.substring(i + 1), "UTF-8")
                }.getOrNull()
            }.toMap()
        }

        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        private fun page(title: String, text: String) = """
            <!doctype html><html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title>
            <style>body{font-family:system-ui,sans-serif;margin:0;min-height:100vh;display:flex;
            flex-direction:column;align-items:center;justify-content:center;gap:12px;text-align:center;
            padding:24px;color:#222;background:#fafafa}h1{font-size:1.2rem;margin:0}p{margin:0;opacity:.75}</style>
            </head><body><h1>${esc(title)}</h1><p>${esc(text)}</p></body></html>
        """.trimIndent()
    }
}
