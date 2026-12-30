package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.SharedProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The same playlist on other services, as a universal link carries it ([UniversalLink], #268): a
 * service of [SITES] and the playlist's id there, never an address. Who opens the link builds the
 * address from the same list (docs/assets/tools/open.js, SITES: keep the two in step), and only for
 * an id that has the shape the service gives its ids. Everything else in a link is ignored.
 *
 * Not here, on purpose: personal servers and files (their address is a home), services whose playlist
 * has no public address (Apple Music's library lists, Amazon Music) and those whose address holds the
 * account's name (SoundCloud, Audiomack, Yandex Music, JioSaavn).
 */
object LinkTwins {
    data class Twin(val service: String, val id: String) {
        /** The playlist's page on its service. */
        val url: String get() = SITES.first { it.service == service }.address + id
        val name: String get() = SITES.first { it.service == service }.name
    }

    class Site internal constructor(val service: String, val name: String, internal val address: String, id: String) {
        internal val shape = Regex(id)
    }

    private const val YOUTUBE_ID = "(?:PL[A-Za-z0-9_-]{10,60}|(?:OLAK5uy_|RDCLAK5uy_)[A-Za-z0-9_-]{20,60})"

    val SITES: List<Site> = listOf(
        Site("spotify", "Spotify", "https://open.spotify.com/playlist/", "[A-Za-z0-9]{22}"),
        Site("apple", "Apple Music", "https://music.apple.com/us/playlist/", "pl\\.[A-Za-z0-9-]{8,64}"),
        Site("ytm", "YouTube Music", "https://music.youtube.com/playlist?list=", YOUTUBE_ID),
        Site("youtube", "YouTube", "https://www.youtube.com/playlist?list=", YOUTUBE_ID),
        Site("deezer", "Deezer", "https://www.deezer.com/playlist/", "[0-9]{1,20}"),
        Site("tidal", "TIDAL", "https://tidal.com/browse/playlist/", "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"),
        Site("qobuz", "Qobuz", "https://open.qobuz.com/playlist/", "[0-9]{1,20}"),
        Site("anghami", "Anghami", "https://play.anghami.com/playlist/", "[0-9]{1,20}"),
        Site("netease", "NetEase Cloud Music", "https://music.163.com/#/playlist?id=", "[0-9]{1,20}"),
        Site("qqmusic", "QQ Music", "https://y.qq.com/n/ryqq/playlist/", "[0-9]{1,20}"),
    )

    /** At most this many travel in a link, and are read from one: one per service. */
    const val MAX = 10

    /** [playlistId] of [providerId] as a twin; null for a list with no public address. */
    fun of(providerId: String, playlistId: String?): Twin? {
        val id = playlistId ?: return null
        // The user's likes are never one, whatever id the service gives them.
        if (MusicProvider.isLibrary(id) || Providers.byId(providerId)?.isLikes(id) == true) return null
        return when (val service = providerId.substringBefore('@')) {
            "spotify_bridge" -> made("spotify", id)
            "apple_bridge" -> made("apple", id)
            "deezer_bridge" -> made("deezer", id)
            "qobuz_web" -> made("qobuz", id)
            "anghami_web" -> made("anghami", id)
            "ytm" -> made("ytm", id.removePrefix("VL"))
            "tidal" -> made("tidal", id.lowercase())
            else -> made(service, id)
        }
    }

    private fun made(service: String, id: String): Twin? =
        SITES.firstOrNull { it.service == service }?.takeIf { it.shape.matches(id) }?.let { Twin(service, id) }

    /** As the link holds them, after the part numbers of its first line. */
    internal fun write(twins: List<Twin>): String = twins.distinctBy { it.service }.take(MAX).joinToString("") { ":${it.service}=${it.id}" }

    /** The ones this Trackhop knows among the fields of a link's first line: outside text, checked one by one. */
    internal fun read(fields: List<String>): List<Twin> =
        fields.take(MAX * 2).mapNotNull { f -> made(f.substringBefore('='), f.substringAfter('=', "")) }.distinctBy { it.service }.take(MAX)

    // ------------------------------------------------------------------ which playlists are the same

    /**
     * [playlistId] of [providerId] and the playlists the user's syncs keep the same as it, on whatever
     * service: through a multi sync, a shared playlist or simple syncs, also one after the other.
     * Only syncs that are on and have run. A playlist several others are poured into is a copy of none.
     */
    fun sameAs(d: StoreData, providerId: String, playlistId: String): List<PlaylistRef> {
        fun key(r: PlaylistRef) = r.provider to r.playlistId
        val syncs = d.syncs.filter {
            it.enabled && it.lastRunEpoch > 0 && !it.starsOnly && !it.archive && it.radio == null &&
                it.source.playlistId != null && it.target.playlistId != null
        }
        val sources = syncs.groupBy({ key(it.target) }, { key(it.source) }).mapValues { it.value.toSet() }
        val next = HashMap<Pair<String, String?>, MutableList<PlaylistRef>>()
        for (j in syncs) {
            if (j.target.provider != SharedProvider.ID && sources.getValue(key(j.target)).size > 1) continue
            next.getOrPut(key(j.source)) { ArrayList() } += j.target
            next.getOrPut(key(j.target)) { ArrayList() } += j.source
        }
        val first = PlaylistRef(providerId, playlistId)
        val found = linkedMapOf(key(first) to first)
        val queue = ArrayDeque(listOf(first))
        while (queue.isNotEmpty()) for (r in next[key(queue.removeFirst())].orEmpty()) if (found.putIfAbsent(key(r), r) == null) queue += r
        return found.values.filter { it.provider != SharedProvider.ID }
    }

    // ------------------------------------------------------------------ who can open them

    /** Who can open a playlist by its address. */
    enum class Reach { EVERYONE, LINK, NOBODY, UNKNOWN;
        companion object {
            fun of(p: Playlist?): Reach = when {
                p == null -> UNKNOWN
                p.isPublic == true -> EVERYONE
                p.byLink -> LINK
                p.isPublic == false -> NOBODY
                else -> UNKNOWN
            }
        }
    }

    /**
     * A playlist that can go in the link: on [providerId], named [name] there. [canOpen]: Trackhop can
     * make it visible, if the user says so, to whoever has the link ([byLinkOnly]) or to everyone.
     */
    data class Candidate(val twin: Twin, val providerId: String, val playlistId: String, val name: String, val reach: Reach, val canOpen: Boolean, val byLinkOnly: Boolean) {
        /** In the link unless the user takes it out: never one that nobody else could open. */
        val fits: Boolean get() = reach != Reach.NOBODY
    }

    /** The first is the playlist itself where it has an address, then its twins, one per service. The services are asked who can open them; one that does not answer in time is not known. */
    suspend fun candidates(env: Env, providerId: String, playlistId: String): List<Candidate> = coroutineScope {
        sameAs(env.store.data, providerId, playlistId)
            .mapNotNull { r -> of(r.provider, r.playlistId)?.let { it to r } }
            .distinctBy { it.first.service }.take(MAX)
            .map { (twin, r) -> async { candidate(env, twin, r) } }.awaitAll()
    }

    private suspend fun candidate(env: Env, twin: Twin, r: PlaylistRef): Candidate {
        val id = r.playlistId!!
        val p = Providers.byId(r.provider)?.takeIf { !it.requiresAuth || it.isConnected(env) }
        val listed = p?.let {
            try { withTimeoutOrNull(ASK_MS) { it.playlistReach(env, id) } } catch (e: CancellationException) { throw e } catch (e: Exception) {
                env.log("link", "${it.displayName}: who can open the playlist is not known: ${e.message?.take(120)}"); null
            }
        }
        val reach = Reach.of(listed)
        val mine = listed?.ownedByMe != false
        return Candidate(
            twin, r.provider, id, listed?.name?.ifBlank { null } ?: r.playlistName, reach,
            canOpen = p?.canSetVisibility == true && mine && r.link == null && (reach == Reach.NOBODY || reach == Reach.UNKNOWN),
            byLinkOnly = p?.canOpenByLink == true,
        )
    }

    private const val ASK_MS = 20_000L

    /** The user said yes: [c] can be opened by whoever has its address from now on. Answers it as it is now. */
    suspend fun open(env: Env, c: Candidate): Candidate {
        val p = Providers.byId(c.providerId) ?: return c
        if (c.byLinkOnly) p.openPlaylistByLink(env, c.playlistId) else p.setPlaylistVisibility(env, c.playlistId, true)
        env.log("link", "${p.displayName}: the playlist can now be opened by ${if (c.byLinkOnly) "whoever has its link" else "everyone"}, as the user asked")
        return c.copy(reach = if (c.byLinkOnly) Reach.LINK else Reach.EVERYONE, canOpen = false)
    }
}
