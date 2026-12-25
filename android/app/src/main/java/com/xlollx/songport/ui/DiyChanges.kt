package com.xlollx.songport.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Counts up when one of the user's own services was added, taught again, signed in to, allowed or removed: the lists that show them read them again. */
object DiyChanges {
    private val count = MutableStateFlow(0)
    val version: StateFlow<Int> = count.asStateFlow()
    fun changed() { count.value++ }
}
