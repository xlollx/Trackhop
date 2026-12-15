package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.plugins.AppPlugins
import com.xlollx.songport.plugins.PluginCatalog
import com.xlollx.songport.plugins.PluginKind
import com.xlollx.songport.plugins.PluginTrust

/**
 * GitHub and F-Droid builds: Settings › Web plugins also shows the plugin apps of the plugin list
 * (each one installed by the user from its own page, never by Trackhop) and the ones installed
 * here, with what their signature check says. The store builds have their own copy of this object,
 * which shows none of it.
 */
internal object PluginApps {
    const val shown = true

    /** Why an app plugin cannot be added as a web plugin. */
    fun refusal(ctx: Context): String = ctx.getString(R.string.plugins24_err_app)

    @Composable
    fun Sections(snapshot: PluginCatalog.Snapshot, apps: List<AppPlugins.InstalledApp>, onEntry: (PluginCatalog.Entry) -> Unit) {
        val ctx = LocalContext.current
        // Trackhop's own apps keep their place in Settings › Plugins and on the welcome screens.
        val entries = snapshot.entries.filter { it.manifest.kind == PluginKind.APP && !PluginTrust.firstParty(it.manifest.android?.packageName.orEmpty()) }
        if (entries.isNotEmpty()) PrefSection(stringResource(R.string.plugins24_app_section), description = stringResource(R.string.plugins24_app_note)) {
            entries.forEach { e -> PluginCatalogRow(e, isInstalled = apps.any { it.packageName == e.manifest.android?.packageName }) { onEntry(e) } }
        }
        if (apps.isNotEmpty()) PrefSection(stringResource(R.string.plugins24_apps)) {
            apps.forEach { a -> PrefRow(Icons.Filled.Apps, a.label, verdictText(ctx, a.verdict), chevron = false) }
        }
    }

    /** An app plugin of the list: what it says about itself, and its own page. */
    @Composable
    fun EntryDialog(e: PluginCatalog.Entry, onDismiss: () -> Unit) {
        val ctx = LocalContext.current
        val m = e.manifest
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(m.name) },
            text = { Text(listOfNotNull(m.description, m.notice, ctx.getString(R.string.plugins24_app_note)).joinToString("\n\n")) },
            confirmButton = { TextButton(onClick = { onDismiss(); openUrl(ctx, m.homepage ?: m.source) }) { Text(stringResource(R.string.plugins24_app_get)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    private fun verdictText(ctx: Context, v: PluginTrust.Verdict): String = ctx.getString(
        when (v) {
            PluginTrust.Verdict.VERIFIED -> R.string.plugins24_app_verified
            PluginTrust.Verdict.NOT_LISTED -> R.string.plugins24_app_not_listed
            PluginTrust.Verdict.OTHER_SIGNATURE -> R.string.plugins24_app_other_signature
            PluginTrust.Verdict.TOO_OLD -> R.string.plugins24_app_too_old
            PluginTrust.Verdict.FIRST_PARTY, PluginTrust.Verdict.UNKNOWN -> R.string.plugins24_app_unknown
        },
    )
}
