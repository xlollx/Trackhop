package com.xlollx.songport.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.xlollx.songport.platform.env

/**
 * The folders picked in the system's picker: Android lets the app into each for good, until the app gives
 * it back. A folder changed for another, or taken away, is given back as soon as nothing in Trackhop uses it.
 */
object PickedFolders {
    /** The folders something in [d] still writes to or reads: the backups', the lists', the games', Kodi's, the watched one, the groups' (and the file of the user's cloud). */
    internal fun inUse(d: StoreData): Set<String> = d.settings.run { listOf(backupFolder, wantedFolder, gamesFolder, cloneHeroFolder, kodiFolder, watchedFolder) }
        .plus((d.groups + d.collections.map { it.list }).flatMap { listOf(it.folder, it.cloudFile) }).filter { it.startsWith("content://") }.toSet()

    /** Runs [change], which saves another folder or none, and gives back those it leaves unused. */
    fun <T> changing(ctx: Context, change: () -> T): T {
        val before = inUse(ctx.env.store.data)
        return change().also { giveBack(ctx, before - inUse(ctx.env.store.data)) }
    }

    /** Gives back [folders], but for those in use. */
    fun giveBack(ctx: Context, folders: Set<String>) {
        val kept = inUse(ctx.env.store.data)
        val held = runCatching { ctx.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        for (f in folders) if (f !in kept) held.filter { it.uri.toString() == f }.forEach { p ->
            val flags = (if (p.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or (if (p.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f), flags) }
        }
    }
}
