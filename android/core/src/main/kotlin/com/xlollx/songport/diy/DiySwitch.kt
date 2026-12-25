package com.xlollx.songport.diy

/**
 * Whether people see anything of the do-it-yourself connector: the one switch for every platform. Off, no page, row, command or text of it
 * exists, no id is one of its services' and no file is written. The Google Play and AppGallery builds never set [com.xlollx.songport.providers.Providers.diyServices]
 * either, so there [ON] changes nothing.
 */
object DiySwitch {
    const val ON = false

    /** Tests only (the app's and the server's set it by reflection): shown or hidden whatever the build; null: as the build has it. */
    @Volatile internal var force: Boolean? = null

    val shown: Boolean get() = force ?: ON
}
