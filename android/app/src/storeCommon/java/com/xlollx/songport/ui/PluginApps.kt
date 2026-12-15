package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.xlollx.songport.R
import com.xlollx.songport.plugins.AppPlugins
import com.xlollx.songport.plugins.PluginCatalog

/**
 * Google Play and AppGallery builds: Settings › Web plugins never lists, names or links a plugin
 * app, and never says where to get one (the store list has none). The plugin apps the user
 * installed are still checked against the registry and used as in every build (AppPlugins).
 */
internal object PluginApps {
    const val shown = false

    /** An app plugin is simply not a plugin this screen can add. */
    fun refusal(ctx: Context): String = ctx.getString(R.string.plugins24_err_not_plugin)

    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun Sections(snapshot: PluginCatalog.Snapshot, apps: List<AppPlugins.InstalledApp>, onEntry: (PluginCatalog.Entry) -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun EntryDialog(e: PluginCatalog.Entry, onDismiss: () -> Unit) {
        LaunchedEffect(e) { onDismiss() }
    }
}
