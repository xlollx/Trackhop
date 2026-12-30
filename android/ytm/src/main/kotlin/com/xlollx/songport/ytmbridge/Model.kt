package com.xlollx.songport.ytmbridge

import kotlinx.serialization.Serializable

/** What crosses the process boundary to Trackhop. Field names are the contract: do not rename. */
/**
 * A channel the signed-in YouTube account can act as ([YtmClient.channels]): [id] is the brand
 * account's page id, "" for the account's own channel; [selected] as the player's switcher marks it.
 */
/**
 * A profile of a Deezer Family account the signed-in account can act as ([DeezerWebClient.profiles]):
 * [id] its Deezer user id, [picture] its avatar's address (null without one), [holder] the account
 * holder's own profile, [selected] the one the calls are made as.
 */
@Serializable
data class ProfileDto(val id: String, val name: String, val picture: String? = null, val holder: Boolean = false, val selected: Boolean = false)

@Serializable
data class ChannelDto(
    val id: String, val name: String, val byline: String? = null, val selected: Boolean = false, val hasChannel: Boolean = true,
    /** The library playlists on this channel's first page, -1 when not read ([YtmClient.channelsWithLibrary]). */
    val playlists: Int = -1,
    /** The liked songs on this channel, -1 when not read. */
    val likedSongs: Int = -1,
)

@Serializable
data class PlaylistDto(
    val id: String, val name: String, val count: Int = -1,
    /** False for a playlist followed from someone else: readable, not writable. */
    val owned: Boolean = true,
    val description: String = "",
    /**
     * The playlist's picture (an https address the service's own pages show, no sign-in needed),
     * read from the listing already made; null where the service lists none. Added in 2.3: an older
     * Trackhop ignores it, an older Bridge leaves it out.
     */
    val image: String? = null,
)

/** A folder of the library's playlists: its id on the service, and its name. */
@Serializable
data class FolderDto(val id: String, val name: String)

/** By a playlist's id, the folders it is in, the outermost first. [whole] false: the service sent a part of its list. Added in 2.6. */
@Serializable
data class FoldersDto(val of: Map<String, List<FolderDto>> = emptyMap(), val whole: Boolean = true)

/**
 * Of the sizes of one picture ([url] to its width, 0 when not given), the smallest at least [min]
 * px wide, enough for a list and for a cover copied elsewhere; else the widest. Only https addresses.
 */
fun pickImage(sizes: List<Pair<String?, Long?>>, min: Long = 300): String? {
    val ok = sizes.mapNotNull { (u, w) -> u?.takeIf { it.startsWith("https://") }?.let { it to (w ?: 0L) } }
    return (ok.filter { it.second >= min }.minByOrNull { it.second } ?: ok.maxByOrNull { it.second })?.first
}

@Serializable
data class TrackDto(
    val id: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String = "",
    val durationMs: Long = 0,
    /** Id of the entry inside the playlist: needed to remove it. */
    val setVideoId: String? = null,
    /** Native uri (Spotify), when the id alone is not what the service wants back. */
    val uri: String? = null,
    val explicit: Boolean? = null,
    val addedAt: Long? = null,
    /** "album" or "artist" for library objects; null for a track. */
    val kind: String? = null,
    val year: Int? = null,
    /** False when the service lists the entry greyed out (it no longer plays); null when it did not say. */
    val available: Boolean? = null,
    /** The recording's ISRC where the service gives it (Deezer): the matching uses it first. */
    val isrc: String? = null,
    /** Addresses of the same song on other services (Tunefind's store links): a hint for the matching. */
    val links: List<String> = emptyList(),
    /** Spotify's ids of [artists], one each in their order; empty where one of them has none. */
    val artistIds: List<String> = emptyList(),
)

/**
 * Liked songs as a web client read them: the [tracks], the service's own count of them ([total],
 * null where it gave none) and the entries it listed that could not be read ([skipped], with their
 * id where they had one: liked all the same). A whole listing is the tracks and the skipped entries
 * together; Trackhop takes a shorter one for a page left out and removes nothing on it. [missing]: how
 * many songs the service holds in the list and did not give, asked again (Anghami); null where a client does not tell.
 */
class LikedRead(val tracks: List<TrackDto>, val total: Int?, val skipped: List<TrackDto> = emptyList(), val files: List<OwnFileDto> = emptyList(), val missing: Int? = null)

/**
 * One of the account owner's own audio files in a Spotify playlist, as the player lists it: its address
 * (spotify:local:artist:album:title:seconds), what the page says of it, and how many of the listed
 * tracks come [before] it. Beside the tracks, never among them: Trackhop looks for the song elsewhere
 * and never writes one.
 */
@Serializable
data class OwnFileDto(
    val uri: String,
    val title: String = "",
    val artists: List<String> = emptyList(),
    val album: String = "",
    val durationMs: Long = 0,
    val addedAt: Long? = null,
    val before: Int = 0,
)

/** A Spotify playlist as the web client read it: its [tracks], and the owner's own [files] beside them. */
class PlaylistRead(val tracks: List<TrackDto>, val files: List<OwnFileDto>)

/**
 * Whether a listing stopped before its end, against the entries its service counts for it: the one
 * rule of the web clients. A service's count is not exact (it holds entries it never sends: a song
 * withdrawn, a file of the account's own), so a listing a little under it is a whole one, and one
 * refused for an entry would never be read again; a page that did not come is not.
 */
object ListingEnd {
    /** The entries a count may hold above what comes: a couple, or 2% (Trackhop's own measure of a source that answers short). */
    fun tolerated(total: Int): Int = maxOf(2, total / 50)

    /** [seen] entries came of the [total] counted, and the rest is more than a count is off by. */
    fun short(total: Int, seen: Int): Boolean = total - seen > tolerated(total)

    /**
     * The listing was cut: a page came back empty or unreadable at [emptyAt] (the entries asked for
     * before it; null when every page brought some) with more than a couple still counted after it,
     * which a lost page of a long list is even where it is under 2% of it; or, every page having
     * come, the [seen] entries are [short] of the [total].
     */
    fun cut(total: Int, seen: Int, emptyAt: Int? = null): Boolean = (emptyAt != null && total - emptyAt > 2) || short(total, seen)

    /**
     * A reading that reached its upper stop with [seen] of [total] entries (null: no count): whether
     * the little that is left is read all the same. A list cut at the stop goes on with its count,
     * for Trackhop to hold its removals; one cut within what it takes for whole would not be held.
     */
    fun nearlyAll(total: Int?, seen: Int): Boolean = total != null && total > seen && !short(total, seen)
}

/** What a service ranks highest for the user: the songs and the artists' names, the first ones first. No counts. */
@Serializable
data class TopDto(val tracks: List<TrackDto> = emptyList(), val artists: List<String> = emptyList())

/**
 * A concert as Spotify's player lists it ([SpotifyWebClient.concerts], [SpotifyWebClient.concert]):
 * [start] as Spotify gives it (ISO 8601, with the venue's UTC offset). The artist's list says the
 * city only: [venue] and [country] (ISO 3166, two letters) come from the concert's own page.
 */
@Serializable
data class ConcertDto(
    val uri: String,
    val title: String = "",
    val start: String,
    val city: String = "",
    val venue: String = "",
    val country: String = "",
    val festival: Boolean = false,
)

/**
 * What an artist's page on Spotify says of their own site ([SpotifyWebClient.artistSites]): the links of
 * its About section and the addresses of the merch on its shelf (the artist's shop). Trackhop looks there
 * for the official site when MusicBrainz names none.
 */
@Serializable
data class ArtistSitesDto(val uri: String, val links: List<String> = emptyList(), val merch: List<String> = emptyList())

@Serializable
data class RemoveItem(val videoId: String, val setVideoId: String? = null)
