package com.xlollx.songport.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

/** The store builds have none of this: nothing shows, nothing opens (the GitHub and F-Droid builds' twin is in src/full). */
internal object DiyEntries {
    val shown: Boolean get() = false
    fun any(): Boolean = false
    val missingText: Int? get() = null

    @Suppress("UNUSED_PARAMETER")
    @Composable fun ChooserRow(onAdded: (String) -> Unit, onKnown: (String) -> Unit) = Unit

    @Composable fun SettingsRow() = Unit

    @Suppress("UNUSED_PARAMETER")
    fun accounts(list: LazyListScope, query: String) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun signIn(ctx: Context, id: String): Intent? = null
}
