package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.Settings
import com.xlollx.songport.plugins.PluginNeeds

/**
 * What a restored set-up needs and this phone does not have, a line each with what to do. The plugin app
 * is never named, only the services it is for: just the store builds can lack it, and none of their texts names it.
 * [webSignIns]: the file had web sign-ins that found no plugin to go to.
 */
internal fun missingLines(ctx: Context, missing: List<PluginNeeds.Missing>, webSignIns: Boolean = false): List<String> = missing.flatMap { m ->
    val text = when (m.kind) {
        PluginNeeds.Kind.APP -> R.string.restore_missing_app
        PluginNeeds.Kind.WEB -> R.string.restore_missing_web
        PluginNeeds.Kind.OFF -> R.string.restore_missing_off
        PluginNeeds.Kind.KEY -> R.string.restore_missing_key
        PluginNeeds.Kind.SERVICE -> R.string.restore_missing_service
        PluginNeeds.Kind.BUILT_IN -> R.string.restore_missing_community
        PluginNeeds.Kind.SIGN_IN -> DiyEntries.missingText ?: return@flatMap emptyList()
        // The plugin list confirms it by itself, in a moment or at the next connection.
        PluginNeeds.Kind.LIST -> return@flatMap emptyList()
    }
    val names = m.names.map { if (it == PluginNeeds.UNKNOWN) ctx.getString(R.string.restore_missing_unknown) else it } + listOfNotNull("+${m.more}".takeIf { m.more > 0 })
    listOfNotNull(ctx.getString(text, names.joinToString(", "), m.syncs), ctx.getString(R.string.restore_missing_sign_ins).takeIf { webSignIns && m.kind == PluginNeeds.Kind.APP })
}

/** What is left to do after a restore: what is [missing] here ([missingLines]) and what is to be chosen [again]. */
internal class AfterRestore(val missing: List<String> = emptyList(), val again: ConfigBackup.Again = ConfigBackup.Again())

/**
 * [after] a restore, until it is read; nothing when there is nothing to do. What gets chosen from its
 * buttons ([onSchedule], [onFolder]) leaves the list, and with the last one the window closes.
 */
@Composable
internal fun RestoreMissingDialog(after: AfterRestore, settings: Settings, onSchedule: () -> Unit, onFolder: () -> Unit, onClose: () -> Unit) {
    val again = after.again.left(settings)
    if (after.missing.isEmpty() && !again.any) return
    FitDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (again.any) R.string.again_title else R.string.restore_missing_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                after.missing.forEach { Text(it) }
                again.backups?.let { AgainRow(stringResource(R.string.again_backups, scheduleLabel(it)), stringResource(R.string.again_backups_choose), onSchedule) }
                if (ConfigBackup.Folder.BACKUPS in again.folders) AgainRow(stringResource(R.string.again_backup_folder), stringResource(R.string.backup_folder_pick), onFolder)
                val others = again.folders.mapNotNull { folderPage(it) }
                if (others.isNotEmpty()) Text(stringResource(R.string.again_folders, others.joinToString(", ")))
                if (again.shared > 0) Text(stringResource(R.string.again_shared, again.shared))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.ok)) } },
    )
}

@Composable
private fun AgainRow(text: String, action: String, onClick: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(text)
    OutlinedButton(onClick = onClick) { Text(action) }
}

/** The page a folder is chosen on, as it is titled; null for the backups' own, on this screen. */
@Composable
private fun folderPage(f: ConfigBackup.Folder): String? = when (f) {
    ConfigBackup.Folder.BACKUPS -> null
    ConfigBackup.Folder.MISSING_SONGS -> stringResource(R.string.tools_wanted_title)
    ConfigBackup.Folder.GAMES -> "osu!, Beat Saber"
    ConfigBackup.Folder.CLONE_HERO -> "Clone Hero"
    ConfigBackup.Folder.KODI -> "Kodi"
}

/** Why a set-up file cannot be read, in the person's language. */
internal fun unreadable(ctx: Context, e: Throwable): String = ctx.getString(when {
    e is EncryptedBackup.Newer -> R.string.backup_full_newer
    // The file itself did not fit, before anything looked into it.
    e is OutOfMemoryError -> R.string.backup_file_too_large
    else -> when ((e as? ConfigBackup.Unreadable)?.why) {
        ConfigBackup.Unread.NOT_WHOLE -> R.string.backup_file_not_whole
        ConfigBackup.Unread.NEWER -> R.string.backup_file_newer
        ConfigBackup.Unread.TOO_LARGE -> R.string.backup_file_too_large
        else -> R.string.backup_config_invalid
    }
})
