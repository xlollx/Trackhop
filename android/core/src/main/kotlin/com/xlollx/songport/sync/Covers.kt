package com.xlollx.songport.sync

import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A playlist cover fetched and made into what every service that takes one accepts: a square JPEG
 * of [MIN_SIDE] to [MAX_SIDE] px, at most [MAX_BYTES] bytes. YouTube Music wants at least 360 px,
 * Spotify's Web API at most 256 KB once base64-encoded; the others take anything that size.
 */
object Covers {
    const val MIN_SIDE = 360
    const val MAX_SIDE = 640
    /** 256 KB once base64-encoded (four bytes for every three), Spotify's Web API limit. */
    const val MAX_BYTES = 190_000

    /** A picture saved to put on the other service by hand ([toSave]): as large as it comes, up to this. */
    private const val SAVED_SIDE = 1500
    private const val SAVED_BYTES = 4_000_000

    /**
     * The picture of [playlistId] on [from], as a JPEG to keep: for a target that takes none from an app
     * ([com.xlollx.songport.providers.MusicProvider.canSetCover]), where the person may put it by hand. Null: it has none, or it cannot be read.
     */
    suspend fun toSave(env: Env, from: com.xlollx.songport.providers.MusicProvider, playlistId: String): ByteArray? {
        if (com.xlollx.songport.providers.MusicProvider.isLibrary(playlistId)) return null
        val url = from.playlistInfo(env, playlistId).imageUrl?.takeIf { it.isNotBlank() } ?: from.playlists(env).firstOrNull { it.id == playlistId }?.imageUrl?.takeIf { it.isNotBlank() } ?: return null
        return fetch(env, url, SAVED_SIDE, SAVED_BYTES)
    }

    /** A file's name from the playlist's, on any system. */
    fun fileName(playlist: String): String = playlist.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim(' ', '.').take(80).ifEmpty { "playlist" } + ".jpg"

    suspend fun fetchJpeg(env: Env, url: String): ByteArray? = fetch(env, url, MAX_SIDE, MAX_BYTES)

    private suspend fun fetch(env: Env, url: String, maxSide: Int, maxBytes: Int): ByteArray? = withContext(Dispatchers.IO) {
        // Redirects followed by Http.open: a signed picture's headers (CoverAuth) stay on its own server.
        val raw = Http.open(com.xlollx.songport.net.CoverAuth.request(url)).use { r ->
            if (!r.isSuccessful) return@withContext null
            r.body?.bytes() ?: return@withContext null
        }
        env.squareJpeg(raw, MIN_SIDE, maxSide, maxBytes)
    }

    /** The square cut from an image: [x], [y] and [size] in the image, drawn at [side] px. */
    data class Square(val x: Int, val y: Int, val size: Int, val side: Int)

    /**
     * The centre square of a [width] x [height] image, drawn at its own size kept within
     * [minSide]..[maxSide] (a small image is enlarged, a large one reduced).
     */
    fun square(width: Int, height: Int, minSide: Int, maxSide: Int): Square {
        val size = minOf(width, height).coerceAtLeast(1)
        return Square((width - size) / 2, (height - size) / 2, size, size.coerceIn(minSide, maxSide.coerceAtLeast(minSide)))
    }
}
