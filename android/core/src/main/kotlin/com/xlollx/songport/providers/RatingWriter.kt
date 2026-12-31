package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env

/**
 * A service that keeps the user's star ratings (0 = none, 1..5) on songs and albums and lets an app
 * set them (Subsonic's `setRating`: Navidrome and the other compatible servers). A sync with
 * [com.xlollx.songport.model.SyncJob.copyRatings] towards it copies the source's ratings: a song's
 * current one comes with its listing ([com.xlollx.songport.model.Track.rating]), an album's is asked.
 */
interface RatingWriter {
    /** False where the connector shares the code but its server has no ratings (Funkwhale). */
    val takesRatings: Boolean get() = true

    /** Sets the rating of the song [songId] to [stars] (1..5). False where it was left as it is: only what was written is counted. */
    suspend fun setSongRating(ctx: Env, songId: String, stars: Int): Boolean

    /** The rating the user gave the album [albumId], 0 when none. */
    suspend fun albumRating(ctx: Env, albumId: String): Int

    /** Sets the rating of the album [albumId] to [stars] (1..5); false as for a song. */
    suspend fun setAlbumRating(ctx: Env, albumId: String, stars: Int): Boolean

    /**
     * The song [songId] as the service has it now, with its album id and rating: for a target track
     * the run knows only by id (a saved match), so its album's stars need not wait for the next run.
     * Null where the service cannot say.
     */
    suspend fun song(ctx: Env, songId: String): com.xlollx.songport.model.Track? = null

    /** Stars the user gave there are kept unless they say otherwise ([replaces]): the service has its own player where they rate songs (Plex). */
    val keepsStars: Boolean get() = false

    companion object {
        /** The user lets a sync change the stars they gave on [p]: always where the service does not keep them ([keepsStars]). */
        fun replaces(d: com.xlollx.songport.data.StoreData, p: MusicProvider): Boolean = of(p)?.keepsStars != true || p.id in d.settings.starsReplace

        /** [d] with that choice for [p], which counts for every sync to it. */
        fun replaces(d: com.xlollx.songport.data.StoreData, p: MusicProvider, on: Boolean): com.xlollx.songport.data.StoreData =
            if (of(p)?.keepsStars != true || on == (p.id in d.settings.starsReplace)) d
            else d.copy(settings = d.settings.copy(starsReplace = if (on) d.settings.starsReplace + p.id else d.settings.starsReplace - p.id))

        /** The syncs besides [mine] that copy stars to [p]: that choice reaches them too, and is said when it is turned on. */
        fun others(d: com.xlollx.songport.data.StoreData, p: MusicProvider, mine: Set<String>): List<com.xlollx.songport.model.SyncJob> =
            d.jobs.filter { it.id !in mine && it.copyRatings && it.target.provider == p.id }

        /** [p] as a service that takes ratings, or null: what the engine and the editors ask. */
        fun of(p: MusicProvider?): RatingWriter? = (p as? RatingWriter)?.takeIf { it.takesRatings }

        /**
         * Whether a sync from [src] to [dst] offers "Copy star ratings": a playlist file (where an
         * iTunes library's ratings are kept) towards a service that takes them.
         */
        fun offered(src: MusicProvider?, dst: MusicProvider?): Boolean = src is LocalFilesProvider && of(dst) != null
    }
}
