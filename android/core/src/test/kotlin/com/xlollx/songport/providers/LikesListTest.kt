package com.xlollx.songport.providers

import com.xlollx.songport.sync.MemoryService
import org.junit.Assert.assertEquals
import org.junit.Test

/** The service's own list of likes and a playlist that only bears the name are never taken for each other. */
class LikesListTest {
    private val amazon = object : MemoryService("mem") {
        override val likesArePlaylist: Boolean get() = true
        override fun isLikes(playlistId: String?): Boolean = super.isLikes(playlistId) || playlistId == "hearts"
    }
    private fun of(id: String, name: String, p: MusicProvider? = amazon) = LikesList.of(p, id, name, "Brani preferiti")

    @Test fun theLikesAreToldByTheIdWhateverTheirName() {
        assertEquals(LikesList.LIKES, of("hearts", "I miei brani preferiti"))
        assertEquals(LikesList.LIKES, of("hearts", "Liked songs"))
    }

    @Test fun aPlaylistWithTheNameOfTheLikesIsAnOrdinaryOne() {
        for (name in listOf("Liked songs", "Liked Songs ", "\u2665 Liked songs", "brani preferiti")) assertEquals(name, LikesList.LOOKALIKE, of("p1", name))
        assertEquals(LikesList.OTHER, of("p1", "Road trip"))
        assertEquals(LikesList.OTHER, of("p1", "Liked songs 2025"))
    }

    @Test fun elsewhereNothingIsSaid() {
        assertEquals(LikesList.OTHER, of(MusicProvider.LIKED_ID, "Liked songs", MemoryService("other")))
        assertEquals(LikesList.OTHER, of("p1", "Liked songs", MemoryService("other")))
        assertEquals(LikesList.OTHER, of("p1", "Liked songs", null))
        assertEquals(LikesList.OTHER, of(MusicProvider.ALBUMS_ID, "Liked songs"))
    }
}
