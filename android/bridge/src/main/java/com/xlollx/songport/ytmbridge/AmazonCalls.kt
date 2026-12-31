package com.xlollx.songport.ytmbridge

/**
 * What Trackhop asks of Amazon Music, on whichever of its two APIs the account's player uses
 * ([AmazonRoute]): GraphQL for most, the older skill API for the players still on it (issue #35).
 * Shared with Desktop and Docker; the app's `amazon.*` methods ([BridgeCore]) hand these to Trackhop.
 */
class AmazonCalls(private val host: AmazonHost) {
    private fun <T> run(gql: (AmazonClient) -> T, skill: (AmazonSkillClient) -> T): T = AmazonRoute.run(host, gql, skill)

    fun playlists(): List<PlaylistDto> = run({ it.libraryPlaylists() }, { it.libraryPlaylists() })

    /** [ALBUMS], [ARTISTS]: the saved albums, the followed artists; [PURCHASED]: the purchased music, read only (GraphQL only). */
    fun tracks(id: String): List<TrackDto> = when (id) {
        ALBUMS -> run({ it.savedAlbums() }, { throw BridgeException(NO_LIBRARY) })
        ARTISTS -> run({ it.followedArtists() }, { throw BridgeException(NO_LIBRARY) })
        PURCHASED -> run({ it.purchasedTracks() }, { throw BridgeException(NO_PURCHASED) })
        else -> run({ it.playlistTracks(id) }, { it.playlistTracks(id) })
    }

    /**
     * Albums ([kind] "album", for saved albums) from the albums search, artists (kind "artist", for
     * followed artists) from the artists search; the skill API has neither mapped: nothing rather than
     * songs that share their name.
     */
    fun search(query: String, kind: String?): List<TrackDto> = when (kind) {
        "album" -> run({ it.searchAlbums(query) }, { emptyList() })
        "artist" -> run({ it.searchArtists(query) }, { emptyList() })
        else -> run({ it.searchTracks(query) }, { it.searchTracks(query) })
    }

    fun create(name: String): PlaylistDto = run({ it.createPlaylist(name) }, { it.createPlaylist(name) })

    /** Whether the purchased music can be read here: the tracks on its first page (0: nothing bought). */
    fun purchasedCount(): Int = run({ it.purchasedFirstPage() }, { throw BridgeException(NO_PURCHASED) })

    /**
     * Adds to a playlist; what the answer says of each: [AmazonClient.Likes.present] already there.
     *
     * [ALBUMS], [ARTISTS]: each album saved ("liked"), each artist followed; one Amazon does not
     * confirm fails the call, so it is never counted as added. Amazon's own playlist of liked songs
     * takes a song by its heart only: the songs refused, and those left once Amazon limited the requests.
     */
    fun add(id: String, ids: List<String>, titles: List<String>): AmazonClient.Likes {
        if (id == ALBUMS || id == ARTISTS) {
            val refused = library(id, ids, on = true)
            val what = if (id == ALBUMS) "save ${refused.size} of ${ids.size} albums" else "follow ${refused.size} of ${ids.size} artists"
            if (refused.isNotEmpty()) throw BridgeException("Amazon Music did not $what (${refused.take(5).joinToString()})")
            return AmazonClient.Likes()
        }
        fun present(add: (String, String) -> Boolean) = AmazonClient.Likes(present = ids.filterIndexed { i, one -> !add(one, titles.getOrNull(i) ?: "").also { Thread.sleep(PAUSE_MS) } })
        if (AmazonClient.isMyLikes(id)) return run({ it.likeTracks(id, ids, on = true, titles = titles) }, { c -> present { one, title -> c.addTrack(id, one, title) } })
        return run({ c -> present { one, title -> c.addTrack(id, one, title) } }, { c -> present { one, title -> c.addTrack(id, one, title) } })
    }

    /**
     * Removes from a playlist; [AmazonClient.Likes.refused] are the ones it still lists: albums and
     * artists Amazon did not confirm, hearts it refused to take off, entries still there when the
     * playlist is read again (GraphQL removes by cursor, highest index first; the skill API by
     * trackEntryId). What a limit left was never refused.
     */
    fun remove(id: String, ids: List<String>, entries: List<String>): AmazonClient.Likes {
        fun kept(ids: Collection<String>) = AmazonClient.Likes(refused = ids.associateWith { "" })
        if (id == ALBUMS || id == ARTISTS) return kept(library(id, ids, on = false))
        if (AmazonClient.isMyLikes(id)) return run({ it.likeTracks(id, ids, on = false) }, { kept(it.removeEntries(id, ids, entries)) })
        return kept(run({ it.removeEntries(id, ids, entries) }, { it.removeEntries(id, ids, entries) }))
    }

    /**
     * The skill API's rename where the account is on it; on GraphQL (and where the skill API fails and
     * GraphQL was seen) the GraphQL player's updatePlaylistDetails.
     */
    fun rename(id: String, name: String) { own(id); run({ it.renamePlaylist(id, name) }, { it.renamePlaylist(id, name) }) }
    fun delete(id: String) { own(id); run({ it.removePlaylist(id) }, { it.removePlaylist(id) }) }
    fun setPublic(id: String, public: Boolean) {
        own(id)
        if (host.api() != AmazonRoute.SKILL) throw BridgeException("Amazon Music: visibility cannot be changed from the current web player")
        AmazonSkillClient(host).setVisibility(id, public)
    }

    /** The playlist of liked songs is Amazon's own. */
    private fun own(id: String) { if (AmazonClient.isMyLikes(id)) throw BridgeException("Amazon Music keeps this playlist for your liked songs: it cannot be renamed, deleted or shared") }

    /** Saves or un-saves albums, follows or unfollows artists; the ones Amazon did not confirm. */
    private fun library(kind: String, ids: List<String>, on: Boolean): List<String> = run({ c ->
        ids.filterNot { id -> (if (kind == ALBUMS) c.setAlbumSaved(id, saved = on) else c.setArtistFollowed(id, follow = on)).also { Thread.sleep(PAUSE_MS) } }
    }, { throw BridgeException(NO_LIBRARY) })

    companion object {
        const val ALBUMS = "__albums__"
        const val ARTISTS = "__artists__"
        const val PURCHASED = "__purchased__"
        private const val PAUSE_MS = 150L
        private const val NO_PURCHASED = "Amazon Music: purchased music is not available for this account's player (the older skill API)"
        private const val NO_LIBRARY = "Amazon Music: saved albums and followed artists are not available for this account's player (the older skill API)"
    }
}
