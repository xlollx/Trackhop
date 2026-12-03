package com.xlollx.songport.providers

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Security review 04/12, point 1: a File playlist's id is a name in the File folder, never a way out of it. */
class LocalFilesOutsideTest {
    @Test fun anIdThatLeadsOutOfTheFolderIsRefusedAndTouchesNothing() {
        val env = ContractEnv()
        val outside = File(env.dataDir, "elsewhere/Secret.csv").apply { parentFile.mkdirs(); writeText("title,artist\nPrivate,Band\n") }
        for (id in listOf("../elsewhere/Secret", "../csv/../elsewhere/Secret", "sub/../../elsewhere/Secret", outside.absolutePath.removeSuffix(".csv"))) {
            fun refused(block: suspend () -> Unit) = assertTrue(id, runCatching { runBlocking { block() } }.exceptionOrNull() is ProviderException)
            refused { LocalFilesProvider.tracks(env, id) }
            refused { LocalFilesProvider.addTracks(env, id, listOf(Track(id = "x", title = "Planted", artists = listOf("Bob")))) }
            refused { LocalFilesProvider.removeTracks(env, id, listOf(Track(id = "x", title = "Private", artists = listOf("Band")))) }
            refused { LocalFilesProvider.renamePlaylist(env, id, "Mine now") }
            refused { LocalFilesProvider.deletePlaylist(env, id) }
        }
        assertEquals("title,artist\nPrivate,Band\n", outside.readText())
        // The names that work today still do.
        val pl = runBlocking { LocalFilesProvider.createPlaylist(env, "Mix (v1.2) + more...", "") }
        runBlocking { LocalFilesProvider.addTracks(env, pl.id, listOf(Track(id = "s", title = "Song", artists = listOf("Band")))) }
        assertEquals(1, runBlocking { LocalFilesProvider.tracks(env, pl.id) }.size)
    }
}
