package com.xlollx.songport.data

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.SharedGroup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A folder picked in the system's picker is given back to Android once nothing in Trackhop uses it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class PickedFoldersTest {
    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    private val held get() = ctx.contentResolver.persistedUriPermissions.map { it.uri.lastPathSegment }.toSet()
    private val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun picked(name: String, flags: Int = both): String =
        "content://com.android.externalstorage.documents/tree/$name".also { ctx.contentResolver.takePersistableUriPermission(Uri.parse(it), flags) }
    private fun set(change: (Settings) -> Settings) = PickedFolders.changing(ctx) { ctx.env.store.updateSettings { change(it) } }

    @Test fun givenBackWhenNothingUsesItAnyMore() {
        val a = picked("a"); val b = picked("b"); val c = picked("c", Intent.FLAG_GRANT_READ_URI_PERMISSION)
        set { it.copy(backupFolder = a, wantedFolder = a) }
        set { it.copy(kodiFolder = b, cloneHeroFolder = c) }
        assertEquals(setOf("a", "b", "c"), held)
        // Another folder for the backups: the lists still go to the first one.
        val d = picked("d")
        set { it.copy(backupFolder = d) }
        assertEquals(setOf("a", "b", "c", "d"), held)
        set { it.copy(wantedFolder = "") }
        assertEquals(setOf("b", "c", "d"), held)
        // Read only, as the songs' folder is.
        set { it.copy(cloneHeroFolder = "") }
        assertEquals(setOf("b", "d"), held)
        val w = picked("w", Intent.FLAG_GRANT_READ_URI_PERMISSION)
        set { it.copy(watchedFolder = w) }
        assertEquals(setOf("b", "d", "w"), held)
        set { it.copy(watchedFolder = "") }
        assertEquals(setOf("b", "d"), held)
        // The same folder picked again stays.
        set { it.copy(backupFolder = d) }
        assertEquals(setOf("b", "d"), held)
    }

    @Test fun aSharedGroupsFolderStaysWhileTheGroupIsThere() {
        val g = picked("g"); picked("chosen, not saved yet")
        ctx.env.store.update { it.copy(groups = listOf(SharedGroup(id = "x", name = "Friends", creator = "c", me = "m", folder = g))) }
        set { it.copy(gamesFolder = g) }
        set { it.copy(gamesFolder = "") }
        assertEquals(setOf("g", "chosen, not saved yet"), held)
        PickedFolders.giveBack(ctx, setOf(g))
        assertEquals(setOf("g", "chosen, not saved yet"), held)
        ctx.env.store.update { it.copy(groups = emptyList()) }
        PickedFolders.giveBack(ctx, setOf(g))
        assertEquals(setOf("chosen, not saved yet"), held)
    }
}
