package com.xlollx.songport.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Playlist pictures on the user's own servers (Jellyfin, Emby, Plex, Subsonic and the servers that
 * speak its API), which answer only a signed-in request. The connector lists a picture as a plain
 * address on the server, with no credential in it, and registers here how a request to that server
 * is signed; the picture loaders ([request]) sign it on the way out. So the token is never in the
 * address a playlist carries (the store, a backup, a log), only in the request on the wire.
 * In memory only: a connector registers again each time it lists its playlists.
 */
object CoverAuth {
    /** Signs a request to [url] (already routed, see [ServerAddresses]): headers on [req], the address it goes to returned. */
    fun interface Signer {
        fun sign(url: HttpUrl, req: Request.Builder): HttpUrl
    }

    private val signers = ConcurrentHashMap<String, Signer>()

    /** Requests to [base] (a server's address, with or without a final slash) and below it are signed by [signer]. */
    fun register(base: String, signer: Signer) {
        val b = base.trimEnd('/')
        if (b.isNotEmpty()) signers[b] = signer
    }

    /** A [Signer] that adds [headers] to each request. */
    fun headers(headers: Map<String, String>): Signer = Signer { url, req -> headers.forEach { (k, v) -> req.header(k, v) }; url }

    /** The registered address [url] is on (the longest), or null: a different host or port never matches. */
    private fun baseOf(url: String): String? = signers.keys.filter { b ->
        url.startsWith(b) && (url.length == b.length || url[b.length] == '/' || url[b.length] == '?')
    }.maxByOrNull { it.length }

    /** The GET request that reads the picture at [url]: signed when it is on a registered server, as it is otherwise. */
    fun request(url: String): Request {
        val b = Request.Builder()
        val signer = baseOf(url)?.let { signers[it] }
        val routed = (if (signer != null) ServerAddresses.route(url) else url)
        val parsed = routed.toHttpUrlOrNull() ?: return b.url(url).build()
        return b.url(signer?.sign(parsed, b) ?: parsed).build()
    }

    /** Tests only. */
    internal fun clear() = signers.clear()
}
