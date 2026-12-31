package com.xlollx.songport.shared

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * A Nextcloud's or ownCloud's folder shared by a public link that lets everyone write in it, over
 * WebDAV: no account, the link alone ([password]: the link's own, when it has one). [own]: the user
 * gave this address themself, so it may be at home; with an invite's it may not ([CloudNet]).
 *
 * Three places such a link is served at, tried in this order and remembered:
 *  - Nextcloud from 29 on: /public.php/dav/files/TOKEN/, user "anonymous";
 *  - ownCloud 10 and later: /remote.php/dav/public-files/TOKEN/, user "public";
 *  - Nextcloud and ownCloud of before: /public.php/webdav/, the token as the user.
 */
class DavFolder(link: String, private val password: String = "", own: Boolean = false) : GroupFolder {
    /** Not a link to such a folder, or one that asks for a password this member does not have, or does not let write. */
    class Closed(message: String) : IOException(message)

    private val base: HttpUrl
    private val token: String
    private val net: CloudNet
    private var names: MutableSet<String>? = null

    init {
        val (b, t) = CloudLinks.url(link)?.let(CloudLinks::shareToken) ?: throw Closed("not a Nextcloud or ownCloud link")
        base = b; token = t; net = CloudNet(if (own) b else null)
    }

    private inner class Place(val url: HttpUrl, val user: String)

    private fun at(path: String, user: String) = Place(base.newBuilder().addPathSegments(path).addPathSegment("").build(), user)
    private val places = listOf(at("public.php/dav/files/$token", "anonymous"), at("remote.php/dav/public-files/$token", "public"), at("public.php/webdav", token))
    private var place: Place? = known[base.toString() + token]?.let { places[it] }

    private fun call(p: Place, name: String?, method: String, body: RequestBody? = null, depth: String? = null): okhttp3.Response {
        val url = if (name == null) p.url else p.url.newBuilder().setPathSegment(p.url.pathSize - 1, name).build()
        val r = Request.Builder().url(url).method(method, body).header("User-Agent", CloudNet.AGENT)
            // Without it Nextcloud refuses all but reading on a public link.
            .header("X-Requested-With", "XMLHttpRequest")
        if (password.isNotEmpty() || p.user == token) r.header("Authorization", Credentials.basic(p.user, password, Charsets.UTF_8))
        depth?.let { r.header("Depth", it) }
        return net.once(r.build())
    }

    override fun list(): List<String> {
        names?.let { return it.toList() }
        var code = 0
        for (p in listOfNotNull(place) + places.filter { it !== place }) {
            call(p, null, "PROPFIND", PROPS.toRequestBody(XML), "1").use { res ->
                code = res.code
                if (res.code != 207) return@use
                val found = names(CloudNet.read(res, MAX_LIST).toString(Charsets.UTF_8), p.url)
                place = p
                known[base.toString() + token] = places.indexOf(p)
                names = found.toMutableSet()
                return found
            }
            // The server is there and says no for good or for now: the older addresses would say the same.
            if (code >= 500 || code == 429) break
        }
        if (code == 401 || code == 403 || code == 404) throw Closed("HTTP $code: the link is closed, or needs a password")
        throw IOException("HTTP $code")
    }

    private fun place(): Place = place ?: run { list(); place!! }

    override fun read(name: String, max: Int): ByteArray? = try {
        call(place(), name, "GET").use { if (it.isSuccessful) CloudNet.read(it, max) else null }
    } catch (e: IOException) {
        null
    }

    override fun write(name: String, bytes: ByteArray) {
        // Each member writes their own file alone, and the server puts it in its place only when it is whole.
        call(place(), name, "PUT", bytes.toRequestBody(BYTES)).use {
            if (it.code == 401 || it.code == 403) throw Closed("HTTP ${it.code}: the link does not let write")
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
        }
        names?.add(name)
    }

    companion object {
        private const val MAX_LIST = 2 * 1024 * 1024
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val BYTES = "application/octet-stream".toMediaType()
        private const val PROPS = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
        private val HREF = Regex("""<(?:[A-Za-z0-9_-]+:)?href[^>]*>([^<]*)</""", RegexOption.IGNORE_CASE)
        /** Which of the places answered, by link: asked once per run of the app. */
        private val known = ConcurrentHashMap<String, Int>()

        /**
         * The names of the files directly at [folder] in a PROPFIND's answer. Only the addresses are read,
         * with no XML parser: nothing in it can make this device open a file or an address.
         */
        internal fun names(xml: String, folder: HttpUrl): List<String> = HREF.findAll(xml).mapNotNull { m ->
            folder.resolve(m.groupValues[1].trim().replace("&amp;", "&"))?.pathSegments?.takeIf { it.size == folder.pathSize }?.last()
        }.filter { it.isNotEmpty() && '/' !in it }.distinct().toList()

        /** Why the folder at [link] cannot serve a group, or null: it is listed, written and read back, as every member will do. [home]: as in [CloudFiles.check]. */
        fun trouble(link: String, password: String, home: Boolean = true): IOException? = try {
            val f = DavFolder(link, password, own = home)
            f.list()
            // A name nobody can guess: never a file that is there already.
            val trial = "trackhop-can-write-${NtfyWire.newSnap()}.txt"
            f.write(trial, trial.toByteArray())
            val back = f.read(trial, 1024)?.toString(Charsets.UTF_8)
            // Taken away again where the link lets: some let write and not delete, and nothing here needs to.
            runCatching { f.call(f.place(), trial, "DELETE").close() }
            if (back == trial) null else Closed("what was written is not read back")
        } catch (e: IOException) {
            e
        }
    }
}
