package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.plugins.CatalogEntry
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.Plugins
import com.xlollx.songport.providers.BuiltIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Plugin catalogue (2.4, every build): the web plugins of the Trackhop plugin registry
 * this build may list ([Plugins]: on Google Play and AppGallery only those the registry marked for
 * it), to install, turn on and off, and remove. On GitHub and F-Droid the app plugin whose
 * connectors this build carries comes first ([BuiltIn.appPlugins]); the store builds name none.
 */
@Composable
internal fun PluginCatalogSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // The signed index is read and checked off the main thread, and asked for again once a day.
    val entries by produceState<List<CatalogEntry>?>(null, reload) {
        value = withContext(Dispatchers.IO) {
            Plugins.refreshIfStale()
            Plugins.catalog()
        }
    }
    fun act(block: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching(block) }
            reload++
        }
    }
    PrefSection(stringResource(R.string.plugins_catalog_title), accent = JobColor.PINK, description = stringResource(R.string.plugins_catalog_desc)) {
        BuiltIn.appPlugins(ctx).forEach { (title, summary) -> PrefRow(Icons.Filled.Extension, title, summary, chevron = false) }
        val list = entries
        if (list != null && list.isEmpty()) {
            PrefRow(null, stringResource(if (failed) R.string.plugins_catalog_error else R.string.plugins_catalog_empty), chevron = false)
        }
        list?.forEach { e -> PluginRow(e, ::act) { Plugins.install(e.manifest.id, ctx.env) } }
        PrefRow(Icons.Filled.Refresh, stringResource(R.string.plugins_refresh), enabled = !busy, chevron = false, modifier = androidx.compose.ui.Modifier.testTag("plugins-refresh")) {
            busy = true
            scope.launch {
                failed = withContext(Dispatchers.IO) { runCatching { Plugins.refresh() }.isFailure }
                busy = false
                reload++
            }
        }
    }
}

@Composable
private fun PluginRow(e: CatalogEntry, act: (() -> Unit) -> Unit, install: () -> Unit) {
    val ctx = LocalContext.current
    val m = e.manifest
    val summary = listOfNotNull(
        "${m.author} · ${m.version}",
        m.description.takeIf { it.isNotBlank() },
        stringResource(R.string.plugins_talks_to, m.hosts.joinToString(", ")),
        stringResource(R.string.plugins_sends_metadata).takeIf { PluginManifests.TRACK_METADATA in m.permissions },
        when (e.state) {
            "review" -> stringResource(R.string.plugins_state_review)
            "delisted" -> stringResource(R.string.plugins_state_delisted)
            "incompatible" -> stringResource(R.string.plugins_needs_version, m.minTrackhop)
            else -> null
        },
    ).joinToString("\n")
    PrefRow(
        Icons.Filled.Extension, m.name, summary, chevron = false,
        modifier = androidx.compose.ui.Modifier.testTag("plugin-${m.id}"),
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (e.state) {
                    "available" -> TextButton(onClick = { act(install) }) { Text(stringResource(R.string.plugins_install)) }
                    "installed", "disabled", "review" -> {
                        TextButton(onClick = { act { Plugins.remove(m.id, ctx.env) } }) { Text(stringResource(R.string.remove)) }
                        Switch(checked = e.state == "installed", onCheckedChange = { on -> act { Plugins.setEnabled(m.id, on) } })
                    }
                    "delisted" -> TextButton(onClick = { act { Plugins.remove(m.id, ctx.env) } }) { Text(stringResource(R.string.remove)) }
                    else -> if (e.installed != null) TextButton(onClick = { act { Plugins.remove(m.id, ctx.env) } }) { Text(stringResource(R.string.remove)) }
                }
            }
        },
    )
}
