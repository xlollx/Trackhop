package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.isNullish
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.PublicProfile
import kotlinx.serialization.json.JsonElement

/**
 * Deezer's public profiles, from its public API and without an account (`/user/{id}`, `/user/{id}/playlists`, as
 * [ChartsProvider] reads the charts' own): the ids are the same on every route to Deezer.
 */
object DeezerProfiles {
    private const val API = "https://api.deezer.com"

    suspend fun read(ctx: Env, id: String): PublicProfile {
        val name = get(ctx, "$API/user/$id", id)["name"].str?.takeIf { it.isNotBlank() } ?: id
        val out = ArrayList<Playlist>()
        var url: String? = "$API/user/$id/playlists?limit=100"
        var pages = 0
        while (url != null && pages++ < 40) {
            val j = get(ctx, url, id)
            out += listsOf(j, id, name)
            url = j["next"].str
        }
        return PublicProfile(id, name, out.distinctBy { it.id })
    }

    /** The playlists of one page that [id] made. The favourites are a playlist like the others there, called the same on every profile: named after whose they are. */
    fun listsOf(page: JsonElement, id: String, name: String): List<Playlist> = page["data"].arr.mapNotNull { p ->
        if (p["public"].bool == false || p["creator"]["id"].long?.toString().let { it != null && it != id }) return@mapNotNull null
        val title = p["title"].str ?: ""
        Playlist(
            id = p["id"].long?.toString() ?: return@mapNotNull null,
            name = if (p["is_loved_track"].bool == true) "$name · $title" else title,
            trackCount = p["nb_tracks"].int ?: -1, ownedByMe = false,
            imageUrl = p["picture_xl"].str ?: p["picture_big"].str, isPublic = true,
        )
    }

    private suspend fun get(ctx: Env, url: String, id: String): JsonElement {
        repeat(4) {
            val r = Http.send("GET", url, mapOf("Accept" to "application/json"))
            if (!r.ok) throw ProviderException("Deezer API ${r.code}", code = r.code)
            val j = parseJson(r.body)
            val e = j["error"]
            if (e.isNullish) return j
            when (e["code"].int) {
                // Fifty requests every five seconds.
                4 -> Http.pause(5_000)
                800 -> throw ProviderException(ctx.text("profile_empty", id), code = 404)
                else -> throw ProviderException("Deezer: ${e["message"].str ?: e.toString()}")
            }
        }
        throw ProviderException("Deezer API: too many requests", code = 429)
    }
}
