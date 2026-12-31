package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import java.net.URLDecoder

/**
 * Somebody's public profile on a service: the playlists of theirs that anyone can see. On the pages it is a folder of
 * its own with their name ([shelf]), and it is kept in sync as one is ([FolderSyncs], [KeptKind.PROFILE]). A [name] that
 * the service did not say is the [id].
 */
data class PublicProfile(val id: String, val name: String, val playlists: List<Playlist>) {
    val shelf: List<PlaylistFolder> get() = listOf(PlaylistFolder(id, name))
    fun onShelf(): PublicProfile = copy(playlists = playlists.map { it.copy(ownedByMe = false, folders = shelf) })
}

/** The links of profiles, next to those of playlists ([PlaylistLinks]): pasted in the same places, tried where the text names no playlist. */
object PublicProfiles {
    /** [service] as [PlaylistLinks] names it; [id]: as its link says it, which for YouTube may be the @name. */
    data class Ref(val service: String, val id: String)

    /** The services whose profiles can be read, for a caller that pasted something else. */
    const val SERVICES = "Deezer, YouTube, TIDAL, SoundCloud, Audius, ListenBrainz"

    private const val END = """(?=[/?#\s<>"']|$)"""
    private const val HOST = """(?<![\w.-])(?:(?:www|m)\.)?"""
    private val SPOTIFY = Regex("""(?:$HOST(?:open\.)spotify\.com/(?:intl-[a-z-]+/)?user/|spotify:user:)([A-Za-z0-9._%~-]+)(?![\w%]|[/:]playlist)""")
    private val DEEZER = Regex("""${HOST}deezer\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?profile/(\d+)$END""")
    private val TIDAL = Regex("""(?<![\w.-])(?:(?:www|listen)\.)?tidal\.com/(?:browse/)?user/(\d+)$END""")
    private val YOUTUBE = Regex("""(?<![\w.-])(?:(?:www|m|music)\.)?youtube\.com/(?:channel/(UC[A-Za-z0-9_-]{22})|(@[^\s/?#<>"']{3,100}))$END""")
    private val LISTENBRAINZ = Regex("""${HOST}listenbrainz\.org/user/([^\s/?#<>"']+)$END""")
    // Their own page only: what follows a name there is a song, a set or a list. "Sets" is the tab of the playlists.
    private val SOUNDCLOUD = Regex("""${HOST}soundcloud\.com/([A-Za-z0-9_-]+)(?:/sets)?/?(?=[?#\s<>"']|$)""")
    private val AUDIUS = Regex("""${HOST}audius\.co/([A-Za-z0-9_.]+)(?:/playlists)?/?(?=[?#\s<>"']|$)""")

    /** Pages of the sites' own, where a name would be. */
    private val NOT_NAMES = setOf(
        "about", "account", "artists", "charts", "discover", "download", "explore", "favorites", "feed", "go", "history", "home", "imprint", "jobs",
        "legal", "library", "likes", "logout", "messages", "mobile", "notifications", "pages", "people", "playlists", "popular", "premium", "press",
        "pro", "saved", "search", "sets", "settings", "signin", "signup", "stations", "stream", "tags", "terms-of-use", "trending", "upload", "you",
    )

    /** A name as a link writes it ("%C3%A9"), read back. */
    private fun plain(id: String): String = runCatching { URLDecoder.decode(id.replace("+", "%2B"), "UTF-8") }.getOrDefault(id)

    /** The profile the link in [text] belongs to; null where there is none, or where it is the link of a playlist. */
    fun parse(text: String): Ref? {
        if (PlaylistLinks.parse(text) != null) return null
        fun id(r: Regex) = r.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
        id(SPOTIFY)?.let { return Ref("spotify", plain(it)) }
        id(DEEZER)?.let { return Ref("deezer", it) }
        id(TIDAL)?.let { return Ref("tidal", it) }
        id(YOUTUBE)?.let { return Ref("youtube", plain(it)) }
        id(LISTENBRAINZ)?.let { return Ref("listenbrainz", plain(it)) }
        for ((rule, service) in listOf(SOUNDCLOUD to SoundCloudPublic.SERVICE, AUDIUS to "audius")) id(rule)?.takeIf { it.lowercase() !in NOT_NAMES }?.let { return Ref(service, it) }
        return null
    }

    /** As [parse], a share button's short link followed to where it lands. */
    suspend fun find(text: String): Ref? {
        parse(text)?.let { return it }
        val url = Regex("""https?://[^\s<>"']+""").find(text)?.value?.takeIf { PlaylistLinks.parse(it) == null } ?: return null
        return runCatching { Http.follow(url) }.getOrNull()?.let { parse(it.url) }
    }

    /** The connector that lists the profiles of [service] now, one the user added first; null where none does. */
    fun reader(env: Env, service: String): MusicProvider? =
        (Providers.connectors() + Providers.all()).filter { it.id == service || WrongSource.linkId(it.serviceId) == service }.firstOrNull { it.readsProfiles(env) }

    /** As [reader]; why there is none is said in words. */
    fun readerOf(env: Env, ref: Ref): MusicProvider = reader(env, ref.service) ?: throw ProviderException(
        // No call for it that a personal key may make (its schema of February 2026 has none), and none seen in the web player yet.
        if (ref.service == "spotify") env.text("profile_spotify")
        else env.text("link_not_connected", Providers.all().firstOrNull { it.serviceId == ref.service }?.displayName ?: WrongSource.fallbackName(ref.service)),
    )

    /** The profile behind [ref] and who reads it. What cannot be read is said in words. */
    suspend fun open(env: Env, ref: Ref): Pair<MusicProvider, PublicProfile> = readerOf(env, ref).let { it to read(env, it, ref.id) }

    suspend fun read(env: Env, p: MusicProvider, id: String): PublicProfile {
        val profile = p.publicProfile(env, id)
        if (profile.playlists.isEmpty()) throw ProviderException(env.text("profile_empty", profile.name))
        return profile.onShelf()
    }
}
