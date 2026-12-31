// The folders a person chose in Files: iOS gives an app a folder of others only through its own window, and lets it in again
// at the next start only with what it handed over then.
package com.xlollx.songport.server

interface PhoneFolders {
    /** iOS's window to choose a folder, over the app. [done]: its path, open from now on; null when the window was closed. */
    fun choose(done: (String?) -> Unit)
    /** At a start: the folders of [paths] chosen before are open again. A folder that moved, or was renamed: its old path and the new one. */
    fun reopen(paths: Set<String>): Map<String, String>
}

fun phoneChoosesFolders(env: ServerEnv, folders: PhoneFolders) {
    FolderPick.chooser = folders::choose
    val s = env.store.data.settings
    val moved = runCatching { folders.reopen(setOf(s.gamesFolder, s.kodiFolder, s.cloneHeroFolder, s.wantedFolder, s.backupFolder, s.watchedFolder).filter { it.isNotBlank() }.toSet()) }
        .onFailure { env.log("folders", "the chosen folders could not be opened again: ${it.message}") }.getOrNull().orEmpty()
    if (moved.isEmpty()) return
    fun now(path: String) = moved[path] ?: path
    moved[s.watchedFolder]?.let { com.xlollx.songport.sync.FolderWatch.moved(env, it) }
    env.store.updateSettings { it.copy(gamesFolder = now(it.gamesFolder), kodiFolder = now(it.kodiFolder), cloneHeroFolder = now(it.cloneHeroFolder), wantedFolder = now(it.wantedFolder), backupFolder = now(it.backupFolder)) }
}
