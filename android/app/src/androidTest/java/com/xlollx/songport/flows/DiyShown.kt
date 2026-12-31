package com.xlollx.songport.flows

import com.xlollx.songport.diy.DiySwitch

/** The do-it-yourself connector shown, hidden, or (null) as the build has it: no main code can do this. */
internal fun diyShown(on: Boolean?) = DiySwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)
