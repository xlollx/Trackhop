package com.xlollx.songport.widget

import com.xlollx.songport.data.Settings
import com.xlollx.songport.ui.ThemeStyle
import org.junit.Assert.assertSame
import org.junit.Test

class WidgetStyleTest {
    /** The widgets follow the style applied to them, else the app's; Vinyl for the old default or an unknown key. */
    @Test fun theWidgetsWearTheirStyle() {
        if (!WIDGETS_FOLLOW_STYLE) {
            // 2.3: Vinyl, the default, whatever the styles.
            assertSame(ThemeStyle.Vinyl, widgetSpec(Settings(themeStyle = "walnut", widgetStyle = "classic")))
            assertSame(ThemeStyle.Vinyl, widgetSpec(Settings()))
            return
        }
        assertSame(ThemeStyle.Walnut, widgetSpec(Settings(themeStyle = "walnut")))
        assertSame(ThemeStyle.Vinyl, widgetSpec(Settings(themeStyle = "walnut", widgetStyle = "vinyl")))
        assertSame(ThemeStyle.Vinyl, widgetSpec(Settings()))
        assertSame(ThemeStyle.Vinyl, widgetSpec(Settings(themeStyle = "walnut", widgetStyle = "default")))
    }
}
