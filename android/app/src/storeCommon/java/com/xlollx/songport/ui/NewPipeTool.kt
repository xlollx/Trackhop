package com.xlollx.songport.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import com.xlollx.songport.providers.MusicProvider

/** The store builds have no such tool, no text of it and no row for it (the other builds: src/full). */
internal object NewPipeTool {
    const val here = false
    val title: Int get() = 0
    val row: Int get() = 0
    val grayjayTitle: Int get() = 0
    val grayjayRow: Int get() = 0
    val backups: Int get() = 0

    @Suppress("UNUSED_PARAMETER")
    fun named(query: String) = false

    @Suppress("UNUSED_PARAMETER")
    @Composable fun ChooserRow(query: String, onOpen: (Boolean) -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    @Composable fun OtherApps(onOpen: (Boolean) -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    @Composable fun Page(connected: List<MusicProvider>, snackbar: SnackbarHostState, grayjay: Boolean = false) = Unit
}
