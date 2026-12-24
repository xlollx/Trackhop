package com.xlollx.songport.providers

/**
 * Which of a service's playlists holds the songs its user likes, where the service keeps them as a
 * playlist among the others ([MusicProvider.likesArePlaylist], Amazon Music). A playlist a person or a
 * sync named "Liked songs" there is an ordinary one, and the two are easily taken for each other: the
 * lists say which is which.
 */
enum class LikesList {
    /** Nothing to say. */
    OTHER,
    /** The songs the user likes on the service. */
    LIKES,
    /** An ordinary playlist with the name of the liked songs. */
    LOOKALIKE;

    companion object {
        /** [likedName]: "Liked songs" in the app's language; the English name counts in every language. */
        fun of(provider: MusicProvider?, playlistId: String?, name: String, likedName: String): LikesList = when {
            provider == null || !provider.likesArePlaylist || MusicProvider.isLibrary(playlistId) -> OTHER
            provider.isLikes(playlistId) -> LIKES
            plain(name).let { it == plain(likedName) || it == ENGLISH } -> LOOKALIKE
            else -> OTHER
        }

        private const val ENGLISH = "liked songs"
        private fun plain(name: String) = name.trim().trimStart('\u2665', '\u2764', '\uFE0F', ' ').lowercase()
    }
}
