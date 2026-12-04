package com.xlollx.songport.update

import android.content.Context

/** The F-Droid build: F-Droid updates it, so Trackhop never installs anything itself (see src/selfupdate). */
object SelfUpdate {
    const val supported = false
    fun found(ctx: Context, releaseJson: String) = Unit
    fun open(ctx: Context): Boolean = false
    fun settingTexts(ctx: Context): Pair<String, String>? = null
    fun autoInstall(ctx: Context): Boolean = false
    fun setAutoInstall(ctx: Context, on: Boolean) = Unit
    fun installPermissionMissing(ctx: Context): Boolean = false
    fun openInstallSetting(ctx: Context) = Unit
    fun permissionTexts(ctx: Context): Pair<String, String>? = null
}
