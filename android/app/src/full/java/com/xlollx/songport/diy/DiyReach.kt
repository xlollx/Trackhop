package com.xlollx.songport.diy

import android.webkit.WebResourceResponse
import com.xlollx.songport.plugins.PluginNet
import okhttp3.Dns
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a hidden page of a do-it-yourself service may go: the internet, never an address at home, of a private network, of this phone or of its link. By name
 * and by what the name leads to; a name nobody knows leads nowhere, and the browser says so.
 */
internal class DiyReach(private val dns: Dns = Dns.SYSTEM, private val clock: () -> Long = System::currentTimeMillis) {
    private val known = ConcurrentHashMap<String, Pair<Long, Boolean>>()

    /** An address written as numbers, or a name kept for networks at home: whatever it leads to. */
    fun literal(host: String): Boolean = !RecipeFormat.isHost(host.lowercase())

    /** Never on the main thread: it may ask who the name is. */
    fun allows(scheme: String?, host: String?): Boolean {
        // What a page carries within itself goes nowhere.
        if (scheme == "data" || scheme == "blob" || scheme == "about") return true
        if (scheme != "https" || host == null || literal(host)) return false
        val now = clock()
        known[host]?.let { (at, fine) -> if (now - at in 0 until LASTS_MS) return fine }
        val fine = try { dns.lookup(host).all(PluginNet::isPublicAddress) } catch (_: UnknownHostException) { return true }
        known[host] = now to fine
        return fine
    }

    companion object {
        /** As long as one call: a name that begins to lead elsewhere is seen at the next. */
        private const val LASTS_MS = 1_000L

        /** In place of what may not be asked. */
        fun nothing() = WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), "".byteInputStream())
    }
}
