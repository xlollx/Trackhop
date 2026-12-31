package com.xlollx.songport.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import com.xlollx.songport.data.Store
import com.xlollx.songport.ytmbridge.SheetLook

/** The colours of the app's sheets in the chosen style, for the dialogs the web connectors' module draws without Compose (without the wallpaper's accents). */
internal fun sheetColors(ctx: Context): SheetLook.Colors {
    val s = Store.get(ctx.applicationContext).data.settings
    val dark = when (ThemeMode.of(s.themeMode)) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    val c = ThemeStyle.of(s.themeStyle).scheme(dark)
    return SheetLook.Colors(c.surfaceContainerLow.toArgb(), c.onSurface.toArgb(), c.onSurfaceVariant.toArgb(), c.outline.toArgb(), c.primary.toArgb(), c.onPrimary.toArgb())
}
