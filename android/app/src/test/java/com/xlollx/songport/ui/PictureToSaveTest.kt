package com.xlollx.songport.ui

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.SpotifyProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the sync's editor offers the source's picture to save (#32): only where the target takes none from an app and has playlists to put it on. */
class PictureToSaveTest {
    private val list = Playlist("p1", "Mix", 3, imageUrl = "https://example.com/p.jpg")

    @Test fun offeredWhereTheTargetTakesNoPicture() {
        assertTrue(pictureToSave(list, DeezerProvider(), null))
        assertTrue(pictureToSave(list, DeezerProvider(), "123"))
        assertFalse("Spotify takes it by itself", pictureToSave(list, SpotifyProvider(), null))
        assertFalse("a file has none", pictureToSave(list, LocalFilesProvider, null))
        assertFalse("Liked songs have none", pictureToSave(list, DeezerProvider(), MusicProvider.LIKED_ID))
        assertFalse("nothing to save", pictureToSave(list.copy(imageUrl = null), DeezerProvider(), null))
        assertFalse(pictureToSave(null, DeezerProvider(), null))
    }
}
