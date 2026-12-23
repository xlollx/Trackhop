package com.xlollx.songport.data

/**
 * The app's styles by their stored key (ui/ThemeStyles has the looks themselves). Vinyl is the
 * default: the old brand theme ("default") is gone, and its key, an empty one or one this version
 * does not know read as Vinyl. Kept here so the store can fold old settings in, whatever wrote them
 * (an update, a backup or configuration file from an older version).
 */
object Looks {
    const val VINYL = "vinyl"

    /**
     * The retired brand theme's key, still the field's default in [Settings.themeStyle]: a state or a file
     * from before the styles, which has no key at all, reads as the old default and is folded in like it.
     */
    const val OLD_DEFAULT = "default"

    /** Every style's key, the default first. */
    val KEYS = listOf(VINYL, "classic", "satin", "walnut")

    /** The style a stored key means: itself if this version knows it, else Vinyl. */
    fun key(stored: String?): String = stored?.takeIf { it in KEYS } ?: VINYL

    /**
     * [s] with its style keys made current: the old default (or an unknown key) becomes Vinyl, for the
     * app and for the widgets. Whoever had the old theme's Material You switch on gets the wallpaper's
     * accents on Vinyl; the switch did nothing on the other styles, so it turns nothing on there.
     * The same instance when there is nothing to change.
     */
    fun migrated(s: Settings): Settings {
        val style = key(s.themeStyle)
        val widgets = s.widgetStyle?.let(::key)?.takeIf { it != style }
        if (style == s.themeStyle && widgets == s.widgetStyle && !s.dynamicColor) return s
        val accents = s.wallpaperAccents || (s.dynamicColor && s.themeStyle !in KEYS)
        return s.copy(themeStyle = style, widgetStyle = widgets, wallpaperAccents = accents, dynamicColor = false)
    }

    /** [d] with [migrated] settings; the same instance when they need nothing. */
    fun normalized(d: StoreData): StoreData = migrated(d.settings).let { if (it === d.settings) d else d.copy(settings = it) }
}
