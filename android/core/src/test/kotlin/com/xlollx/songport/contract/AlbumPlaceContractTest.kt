package com.xlollx.songport.contract

import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.FunkwhaleProvider
import com.xlollx.songport.providers.IBroadcastProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.KkboxProvider
import com.xlollx.songport.providers.KoelProvider
import com.xlollx.songport.providers.LyrionProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.providers.SynologyProvider
import com.xlollx.songport.net.parseJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Track number, disc number and the album's artist, as each service's answer to the calls made anyway has
 * them, and one request as before. The personal servers' answers are those of real ones (Jellyfin 12.4,
 * Emby 4.10, Navidrome 0.66, Gonic 0.23, Plex 1.43, Lyrion 9.1, December 2026) with invented songs: disc 2,
 * track 3 of a compilation, and a file with no disc in its tags.
 */
class AlbumPlaceContractTest : ContractTest() {
    private fun place(t: Track) = Triple(t.trackNo, t.discNo, t.albumArtist)

    private fun connect(id: String) =
        env.tokens.set(id, Tokens(accessToken = "server-token", userId = "u1", userName = "me", extra = mapOf("url" to "https://music.example")))

    private fun read(p: MusicProvider, body: String, playlist: String = "7"): List<Track> = runBlocking {
        connect(p.id)
        json(body)
        p.tracks(env, playlist).also { next(); noMoreRequests() }
    }

    private val jellyfin = """{"Items":[
        {"Name":"Bugie e cortesia","Id":"a","Path":"/music/Forbice Mixtape/2-03 Bugie.mp3","RunTimeTicks":80000000,"IndexNumber":3,"ParentIndexNumber":2,"Type":"Audio","Artists":["Veltro"],"Album":"Forbice Mixtape","AlbumArtist":"Forbice Crew","AlbumArtists":[]},
        {"Name":"Salt Road","Id":"b","RunTimeTicks":80000000,"IndexNumber":1,"Type":"Audio","Artists":["Marrowbrook"],"Album":"Thin Weather","AlbumArtist":"Marrowbrook"},
        {"Name":"01 Kestrels","Id":"c","RunTimeTicks":80000000,"Type":"Audio","Artists":[],"AlbumArtists":[]}],"TotalRecordCount":3}"""

    private val there = listOf(Triple(3, 2, "Forbice Crew"), Triple(1, 0, "Marrowbrook"))

    @Test fun jellyfinAndEmby() {
        for (p in listOf(JellyfinProvider(), EmbyProvider())) {
            val ts = read(p, jellyfin)
            assertEquals(p.id, there + Triple(0, 0, ""), ts.map(::place))
            assertEquals(listOf("Veltro"), ts[0].artists)
        }
    }

    private fun subsonic(entries: String) = """{"subsonic-response":{"status":"ok","version":"1.16.1","playlist":{"id":"7","name":"t","entry":[$entries]}}}"""

    @Test fun subsonicServers() {
        val song = """"id":"a","title":"Bugie e cortesia","album":"Forbice Mixtape","artist":"Veltro","track":3,"discNumber":2,"duration":8"""
        assertEquals("Navidrome", there, read(SubsonicProvider(), subsonic("""{$song,"albumArtists":[{"id":"x","name":"Forbice Crew"}],"displayAlbumArtist":"Forbice Crew"},
            {"id":"b","title":"Salt Road","album":"Thin Weather","artist":"Marrowbrook","track":1,"duration":8,"displayAlbumArtist":"Marrowbrook"}""")).map(::place))
        assertEquals("Gonic's playlist", listOf(Triple(3, 2, "")), read(SubsonicProvider(), subsonic("""{$song,"albumArtists":[],"displayAlbumArtist":""}""")).map(::place))
        assertEquals("a server that says none", listOf(Triple(0, 0, "")), read(SubsonicProvider(), subsonic("""{"id":"a","title":"Bugie e cortesia","artist":"Veltro"}""")).map(::place))
        // Koel and Funkwhale, as their own tests have their answers.
        assertEquals(Triple(2, 1, ""), place(KoelProvider().toTrack(parseJson("""{"id":"k","title":"Salt Road","artist":"Marrowbrook","track":2,"discNumber":1}"""))!!))
        assertEquals(Triple(3, 0, ""), place(FunkwhaleProvider().toTrack(parseJson("""{"id":4411,"title":"Salt Road","artist":"Marrowbrook","track":3}"""))!!))
    }

    @Test fun plex() {
        assertEquals(listOf(Triple(3, 2, "Forbice Crew"), Triple(1, 1, "Marrowbrook")), read(PlexProvider(), """{"MediaContainer":{"size":2,"Metadata":[
            {"ratingKey":"23","type":"track","title":"Bugie e cortesia","grandparentTitle":"Forbice Crew","parentTitle":"Forbice Mixtape","originalTitle":"Veltro","index":3,"parentIndex":2,"playlistItemID":1,"duration":8046},
            {"ratingKey":"24","type":"track","title":"Salt Road","grandparentTitle":"Marrowbrook","parentTitle":"Thin Weather","index":1,"parentIndex":1,"playlistItemID":2,"duration":8046}]}}""").map(::place))
    }

    /** Asked for with two more letters. Its "artist" is the album's on a compilation, and whose album it is is not asked. */
    @Test fun lyrion() = runBlocking {
        connect("lyrion")
        json("""{"result":{"count":2,"playlisttracks_loop":[
            {"id":4,"title":"Bugie e cortesia","artist":"Forbice Crew","album":"Forbice Mixtape","duration":8.045,"year":"2021","url":"file:///a","tracknum":"3","disc":2,"playlist index":0},
            {"id":9,"title":"Salt Road","artist":"Marrowbrook","album":"Thin Weather","duration":8.045,"url":"file:///b","tracknum":"1","playlist index":1}]}}""")
        assertEquals(listOf(Triple(3, 2, ""), Triple(1, 0, "")), LyrionProvider().tracks(env, "7").map(::place))
        assertTrue(next().bodyText().contains("tags:aldyuti"))
        noMoreRequests()
    }

    @Test fun synologyKkboxAndIbroadcast() {
        assertEquals(Triple(3, 2, "Forbice Crew"), place(SynologyProvider().toTrack(parseJson(
            """{"id":"music_1","title":"Bugie e cortesia","additional":{"song_audio":{"duration":8},"song_tag":{"album":"Forbice Mixtape","album_artist":"Forbice Crew","artist":"Veltro","disc":2,"track":3}}}"""))!!))
        assertEquals(Triple(3, 0, "Forbice Crew"), place(KkboxProvider.track(parseJson(
            """{"id":"k","name":"Bugie e cortesia","duration":8000,"track_number":3,"album":{"id":"a","name":"Forbice Mixtape","artist":{"id":"x","name":"Forbice Crew"}}}"""))!!))
        val lib = IBroadcastProvider().parseLibrary(parseJson("""{"library":{
            "artists":{"1":["Veltro"],"2":["Forbice Crew"],"map":{"name":0}},
            "albums":{"5":["Forbice Mixtape",2,2],"map":{"name":0,"artist_id":1,"disc":2}},
            "tracks":{"9":[3,"Bugie e cortesia",8,5,1],"10":[0,"Salt Road",8,6,1],"map":{"track":0,"title":1,"length":2,"album_id":3,"artist_id":4}}}}"""))
        assertEquals(listOf(Triple(3, 2, "Forbice Crew"), Triple(0, 0, "")), listOf("9", "10").map { place(lib.tracks.getValue(it)) })
    }

    /** The library says the track number alone, the catalogue the disc too. Neither says whose album it is. */
    @Test fun appleMusic() = runBlocking {
        BuildDefaults.values = mapOf("APPLE_DEVELOPER_TOKEN" to "DEVJWT")
        env.tokens.set("apple", Tokens("MUT", userName = "Apple Music", extra = mapOf("storefront" to "it")))
        json("""{"data":[{"id":"i.1","type":"library-songs","attributes":{"name":"Salt Road","artistName":"Marrowbrook","albumName":"Thin Weather","durationInMillis":200000,"trackNumber":8,"playParams":{"id":"i.1","catalogId":"61"}}}],"meta":{"total":1}}""")
        json("""{"data":[{"id":"62","type":"songs","attributes":{"name":"Salt Road","artistName":"Marrowbrook","albumName":"Thin Weather","durationInMillis":200000,"trackNumber":8,"discNumber":2}}]}""")
        assertEquals(listOf(Triple(8, 0, "")), AppleMusicProvider().tracks(env, "p.X").map(::place))
        assertEquals(listOf(Triple(8, 2, "")), AppleMusicProvider().tracks(env, "pl.u-abc").map(::place))
        next(); next(); noMoreRequests()
    }

    /** In the same page as before, by its fields; the answer grows by some 80 bytes a song before compression. */
    @Test fun spotify() = runBlocking {
        env.tokens.set("spotify", Tokens(accessToken = "AT1", refreshToken = "RT1", userId = "me_user", userName = "Me"))
        json("""{"items":[{"added_at":"2024-03-01T10:00:00Z","item":{"id":"trk1","name":"Bugie & Cortesia","uri":"spotify:track:trk1","duration_ms":224000,"is_local":false,"artists":[{"name":"Veltro"}],
            "disc_number":2,"track_number":3,"album":{"name":"Forbice Mixtape","artists":[{"name":"Forbice Crew"}]}}},
            {"added_at":"2024-03-01T10:00:00Z","item":{"id":"trk2","name":"Salt Road","uri":"spotify:track:trk2","duration_ms":224000,"is_local":false,"artists":[{"name":"Marrowbrook"}],"album":{"name":"Thin Weather"}}}],"next":null,"total":2}""")
        assertEquals(listOf(Triple(3, 2, "Forbice Crew"), Triple(0, 0, "")), SpotifyProvider().tracks(env, "PL").map(::place))
        val fields = next().query("fields")!!
        for (k in listOf("item(", "track(")) assertTrue(fields, fields.substringAfter(k).startsWith("id,name,uri,duration_ms,is_local,external_ids(isrc),artists(name),disc_number,track_number,album(name,artists(name)))"))
        noMoreRequests()
    }
}
