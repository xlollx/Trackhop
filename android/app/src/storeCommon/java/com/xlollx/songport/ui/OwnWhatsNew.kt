package com.xlollx.songport.ui

/** The store builds have nothing of their own to say (see src/full's twin): every item of theirs is in [WhatsNew.releases]. */
@Suppress("UNUSED_PARAMETER")
internal fun ownWhatsNew(version: String): List<WhatsNew.Item> = emptyList()

@Suppress("UNUSED_PARAMETER")
internal fun ownMore(version: String): List<Int> = emptyList()
