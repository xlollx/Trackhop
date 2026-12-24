package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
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
        // The plugin list confirms it by itself, in a moment or at the next connection.
        PluginNeeds.Kind.LIST -> return@flatMap emptyList()
    }
    val names = m.names.map { if (it == PluginNeeds.UNKNOWN) ctx.getString(R.string.restore_missing_unknown) else it } + listOfNotNull("+${m.more}".takeIf { m.more > 0 })
    listOfNotNull(ctx.getString(text, names.joinToString(", "), m.syncs), ctx.getString(R.string.restore_missing_sign_ins).takeIf { webSignIns && m.kind == PluginNeeds.Kind.APP })
}

/** [lines] ([missingLines]) after a restore, until they are read; nothing when there are none. */
@Composable
internal fun RestoreMissingDialog(lines: List<String>, onClose: () -> Unit) {
    if (lines.isEmpty()) return
    FitDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.restore_missing_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { lines.forEach { Text(it) } } },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.ok)) } },
    )
}
