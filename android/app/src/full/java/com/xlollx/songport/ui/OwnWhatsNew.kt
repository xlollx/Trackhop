package com.xlollx.songport.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import com.xlollx.songport.R

/** What's new of [version] that only the GitHub and F-Droid builds have, after the items every build shows. The store builds' twin has none. */
internal fun ownWhatsNew(version: String): List<WhatsNew.Item> = when (version) {
    "2.5" -> listOf(WhatsNew.Item(Icons.Filled.LibraryMusic, JobColor.YELLOW, R.string.whats_new_25_yandex_title, R.string.whats_new_25_yandex_body))
    else -> emptyList()
}
