package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.PlaylistFolders
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

/**
 * The services' playlists as last read, for the minutes in which someone chooses one: the page that lists them, its
 * search and the form it goes back to need not ask the service each time (hundreds of playlists are many requests).
 * What is saved is never taken from here: a form that makes or changes a sync asks the service again. Kept in memory,
 * one per person's pages, and forgotten when an account, a file or a playlist changes from these pages.
 */
internal class PlaylistShelf {
    /** [from]: what a sync can read, someone else's playlists and the library among them. [to]: what it can write to. */
    class Read(val at: Long, val from: List<Playlist>, val to: List<Playlist>)

    private val read = ConcurrentHashMap<String, Read>()
    private val links = ConcurrentHashMap<String, Playlist>()

    /** The playlists of [p], read again when those here are older than [age] ms. Throws what the service answers. */
    suspend fun lists(env: Env, p: MusicProvider, age: Long): Read {
        val now = System.currentTimeMillis()
        read[p.id]?.takeIf { now - it.at < age }?.let { return it }
        read.values.removeIf { now - it.at > KEEP }
        val all = p.playlists(env)
        return Read(now, p.libraryEntries(env, false) + all, p.libraryEntries(env, true) + all.filter { it.ownedByMe }).also { read[p.id] = it }
    }

    private val folders = ConcurrentHashMap<String, Pair<Long, Map<String, List<com.xlollx.songport.model.PlaylistFolder>>>>()

    /** [lists] of [p] with the folders they are in, asked for once in [KEEP]: only a page to choose from shows them. */
    suspend fun inFolders(env: Env, p: MusicProvider, lists: List<Playlist>): List<Playlist> {
        val now = System.currentTimeMillis()
        val of = folders[p.id]?.takeIf { now - it.first < KEEP }?.second
            ?: PlaylistFolders.inFolders(env, p, lists).filter { it.folders.isNotEmpty() }.associate { it.id to it.folders }.also { folders[p.id] = now to it }
        return if (of.isEmpty()) lists else lists.map { l -> of[l.id]?.let { l.copy(folders = it) } ?: l }
    }

    /** A playlist read a moment ago, or null: nothing is asked. */
    fun find(service: String, playlist: String?): Playlist? = playlist?.let { id -> read[service]?.takeIf { System.currentTimeMillis() - it.at < KEEP }?.let { r -> r.from.firstOrNull { it.id == id } ?: r.to.firstOrNull { it.id == id } } }

    /** What a pasted link opened. */
    fun opened(service: String, link: String): Playlist? = links["$service $link"]
    fun open(service: String, link: String, playlist: Playlist) { if (links.size > 50) links.clear(); links["$service $link"] = playlist }

    fun clear() { read.clear(); links.clear(); folders.clear() }

    companion object {
        const val KEEP = 10 * 60_000L
        /** On the page with the list: a search or another section does not read again what was read just now. */
        const val CHOOSING = 2 * 60_000L
    }
}

/** At most this many covers are fetched and made small at once: the pages have threads for other things. */
private val COVERS = Semaphore(4)
private const val COVER_SIDE = 144

/** /cover/{service}/{playlist}: a playlist's own picture, small, of the lists just read. The server fetches it: the browser asks nobody else, and no service's key is in a page. */
internal fun Web.smallCover(r: Web.Req, service: String, playlist: String) {
    val url = shelf.find(service, playlist)?.imageUrl?.takeIf { env.store.data.settings.discoverImages }
    val jpeg = url?.let {
        COVERS.acquire()
        try { runCatching { Http.open(CoverAuth.request(it)).use { res -> if (res.isSuccessful) res.body?.bytes() else null } }.getOrNull()?.let { raw -> env.squareJpeg(raw, COVER_SIDE, COVER_SIDE, 40_000) } } finally { COVERS.release() }
    } ?: return send(r.ex, 404, "Not found", "text/plain")
    sendBytes(r.ex, 200, jpeg, "image/jpeg", "private, max-age=86400")
}

/** The two colours a playlist without a picture has from its name: the app's own sum (ui/PlaylistSheet.kt), so the same playlist has the same ones there. */
internal fun tileColours(name: String): Pair<String, String> {
    val hue = ((name.hashCode() % 360) + 360) % 360
    fun hex(h: Int, s: Float, v: Float) = "#%06X".format(java.awt.Color.HSBtoRGB(h / 360f, s, v) and 0xFFFFFF)
    return hex(hue, 0.5f, 0.62f) to hex((hue + 50) % 360, 0.65f, 0.32f)
}

/** A playlist's small picture: its cover, else its name's colours with a note (a heart, a shelf). Null [name]: the dashed "+" of a choice not made yet. */
internal fun Web.playlistThumb(service: String?, id: String?, name: String?, likes: Boolean = false): String {
    if (name == null) return """<span class="th none" aria-hidden="true"></span>"""
    val (a, b) = tileColours(name)
    val kind = when { likes || id == MusicProvider.LIKED_ID -> " heart"; MusicProvider.isLibrary(id) -> " shelf"; else -> "" }
    val url = if (service == null || id == null || kind == " shelf" || id == MusicProvider.LIKED_ID) null else shelf.find(service, id)?.imageUrl?.takeIf { it.isNotBlank() && env.store.data.settings.discoverImages }
    val img = url?.let { """<img src="/cover/${q(service!!)}/${q(id!!).replace("+", "%20")}?v=${Integer.toHexString(it.hashCode())}" alt="" loading="lazy" onerror="this.remove()">""" } ?: ""
    return """<span class="th$kind" style="background:linear-gradient(135deg,$a,$b)" aria-hidden="true">$img</span>"""
}

/** The picture of a playlist that does not exist yet. */
internal const val NEW_THUMB = """<span class="th new" aria-hidden="true"></span>"""

/** A playlist's name as the app shows it: Liked songs and the library's parts by the app's names. */
internal fun playlistSaid(id: String?, name: String): String = when (id) {
    MusicProvider.LIKED_ID -> tx("liked_songs")
    MusicProvider.ALBUMS_ID -> tx("saved_albums")
    MusicProvider.ARTISTS_ID -> tx("followed_artists")
    MusicProvider.PODCASTS_ID -> tx("followed_podcasts")
    MusicProvider.RECENT_ID -> tx("recently_played")
    else -> name
}

/** "60 tracks", or nothing when the service does not say. */
internal fun tracksSaid(n: Int): String = if (n < 0) "" else tp("card_tracks", n, n)
