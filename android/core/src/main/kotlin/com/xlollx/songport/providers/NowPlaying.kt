package com.xlollx.songport.providers

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env

/** A song being played, as a service tells it; [who]: the listener's name, only where the service does not say whose account is asked. */
data class Playing(val track: Track, val who: String = "")

/**
 * A service that says which song its user is listening to at this moment, through its documented API and with the
 * sign-in the connector already has: Last.fm and Libre.fm (`nowplaying` in user.getRecentTracks), ListenBrainz
 * (`playing-now`), Subsonic servers (`getNowPlaying`), Jellyfin and Emby (`/Sessions`), Plex (`/status/sessions`).
 * Nobody listens to the device: a player that tells none of them is not seen.
 */
interface NowPlaying {
    /** What is playing now, the songs only; empty when nothing is. One request. */
    suspend fun nowPlaying(ctx: Env): List<Playing>
}
