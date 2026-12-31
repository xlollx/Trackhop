package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Open music links on…": the person picks their own service once, and a music link that arrives in Trackhop
 * (shared, tapped, pasted) opens there. Not the page trackhop.org/open ([UniversalLink]), where whoever receives a
 * link chooses. Off until a service is picked.
 *
 * The song is the very same where song.link or the person's own account knows it there; else the service's search
 * page opens with its artist and title, and what opened is said ([How]). A playlist opens on the service only when
 * the person's syncs keep it there too ([LinkTwins.sameAs]): two playlists with the same name are not the same one.
 */
object OpenOn {
    enum class How {
        /** The link was already of that service. */
        SAME,
        /** The same song there. */
        SONG,
        /** The search page, with the song's artist and title. */
        SEARCH,
        /** The playlist the syncs keep the same. */
        PLAYLIST,
    }

    data class Place(val url: String, val how: How, val song: Track? = null)

    data class Choice(val id: String, val name: String)

    /** The services to pick from: those with a public search page, as "Search it on…" lists them. */
    val CHOICES: List<Choice> = ServiceSearch.SITES.map { Choice(it.serviceId, it.name) }

    fun choice(id: String?): Choice? = CHOICES.firstOrNull { it.id == id }

    /** The colour of the service [id] of [CHOICES], from its connector; null when this build has none for it. */
    fun color(id: String): Long? = Providers.all().firstOrNull { isOf(id, it.serviceId) }?.brandColor

    /** Whether the connector [serviceId] is a route to the service [id] of [CHOICES]. */
    private fun isOf(id: String, serviceId: String) = FileStore.service(serviceId).removeSuffix("_web") == FileStore.service(id)

    /** Whether the link in [text] is worth looking for on [service]: a song's, a short one still to follow, or a playlist's the syncs keep there. */
    fun takes(d: StoreData, text: String, service: String): Boolean = choice(service) != null && when {
        TrackLinks.parse(text) != null -> true
        else -> PlaylistLinks.parse(text)?.let { playlist(d, address(text), it, service) != null } ?: (TrackLinks.short(text) != null)
    }

    private fun address(text: String) = Regex("""https?://\S+""").find(text)?.value ?: text.trim()

    /**
     * Where the link in [text] opens on [service]; null when there is no such place (a playlist that is not there too,
     * a page that does not say its song), and the caller goes on as without a choice. [describe] reads the song of a
     * link whose service [TrackLookup] does not know (a Shazam or a TikTok).
     */
    suspend fun find(env: Env, text: String, service: String, describe: (suspend (TrackLinks.Ref, String) -> Track?)? = null): Place? {
        if (choice(service) == null) return null
        return withTimeoutOrNull(TIMEOUT_MS) {
            val whole = attempt { TrackLinks.followShort(text) } ?: text
            val link = address(whole)
            val song = TrackLinks.parse(whole)
            if (song != null) song(env, whole, link, song, service, describe) else PlaylistLinks.parse(whole)?.let { playlist(env.store.data, link, it, service) }
        }
    }

    private suspend fun song(env: Env, text: String, link: String, ref: TrackLinks.Ref, service: String, describe: (suspend (TrackLinks.Ref, String) -> Track?)?): Place? {
        if (TrackLinks.matches(ref.service, service)) return (own(link, service) ?: TrackLinks.url(service, ref.trackId))?.let { Place(it, How.SAME) }
        val catalogue = ref.service in TrackLinks.SERVICES
        if (catalogue) attempt { TrackLinks.viaOdesli(link, service) }?.takeIf { TrackLinks.matches(it.service, service) }
            ?.let { TrackLinks.url(service, it.trackId) }?.let { return Place(it, How.SONG) }
        val track = (if (catalogue || describe == null) TrackLookup.ofLink(env, ref, link) else describe(ref, text))?.takeIf { it.title.isNotBlank() } ?: return null
        Providers.all().firstOrNull { it.requiresAuth && isOf(service, it.serviceId) && it.isConnected(env) }?.let { p ->
            attempt { p.search(env, track) }.orEmpty().map { it to Matcher.score(track, it) }.maxByOrNull { it.second }
                ?.takeIf { it.second >= Matcher.DEFAULT_THRESHOLD }?.let { (t, _) -> p.trackUrl(env, t.id)?.let { return Place(it, How.SONG, track) } }
        }
        return Place(ServiceSearch.SITES.first { it.serviceId == service }.url(ServiceSearch.query(track.title, track.artistLine)), How.SEARCH, track)
    }

    /** No request: only what the syncs say. */
    internal fun playlist(d: StoreData, link: String, ref: PlaylistLinks.Ref, service: String): Place? {
        if (TrackLinks.matches(ref.providerId, service) || isOf(service, ref.providerId))
            return (own(link, service) ?: LinkTwins.of(service, ref.playlistId)?.url)?.let { Place(it, How.SAME) }
        val mine = d.syncs.flatMap { listOf(it.source, it.target) }.filter { it.playlistId == ref.playlistId && FileStore.service(it.provider) == FileStore.service(ref.providerId) }.distinctBy { it.provider }
        return mine.asSequence().flatMap { LinkTwins.sameAs(d, it.provider, ref.playlistId) }.mapNotNull { LinkTwins.of(it.provider, it.playlistId) }
            .firstOrNull { it.service == service }?.let { Place(it.url, How.PLAYLIST) }
    }

    /**
     * [link] itself, when it is an address of [service]: one that only mentions the service in it is not opened, the
     * address is made from the id. One id, two sites: a YouTube link opens on YouTube Music for who picked that.
     */
    private fun own(link: String, service: String): String? {
        fun host(url: String) = runCatching { java.net.URI(url) }.getOrNull()?.takeIf { it.scheme == "https" }?.host?.lowercase()?.removePrefix("www.")
        val its = listOfNotNull(ServiceSearch.SITES.first { it.serviceId == service }.url("x"), TrackLinks.url(service, "x"), LinkTwins.SITES.firstOrNull { it.service == service }?.address).map(::host)
        return link.takeIf { u -> host(u)?.let { it in its } == true || (service == "amazon" && TrackLookup.amazonMusicPage(u)) }
    }

    private inline fun <T> attempt(block: () -> T?): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    /** A service that does not answer must not keep the person waiting: the sheet of before opens. */
    private const val TIMEOUT_MS = 20_000L
}
