package com.xlollx.songport.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.LibraryMusic
import com.xlollx.songport.R

/** What's new of [version] that only the GitHub and F-Droid builds have, after the items every build shows. The store builds' twin has none. */
internal fun ownWhatsNew(version: String): List<WhatsNew.Item> = when (version) {
    "2.6" -> listOf(
        WhatsNew.Item(Icons.Filled.LibraryMusic, JobColor.YELLOW, R.string.whats_new_26_apps_title, R.string.whats_new_26_apps_body),
        WhatsNew.Item(Icons.Filled.Devices, JobColor.GREEN, R.string.whats_new_26_browser_title, R.string.whats_new_26_browser_body),
    )
    "2.5" -> listOf(WhatsNew.Item(Icons.Filled.LibraryMusic, JobColor.YELLOW, R.string.whats_new_25_yandex_title, R.string.whats_new_25_yandex_body))
    else -> emptyList()
}

/** The lines of [version]'s "Smaller things" that only these builds have. */
internal fun ownMore(version: String): List<Int> = when (version) {
    "2.6" -> listOfNotNull(R.string.whats_new_26_more_links, R.string.whats_new_26_more_anghami, R.string.whats_new_26_more_plugins.takeIf { com.xlollx.songport.plugins.PluginsSwitch.shown })
    else -> emptyList()
}
