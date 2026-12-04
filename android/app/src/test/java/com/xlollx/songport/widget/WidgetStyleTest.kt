package com.xlollx.songport.widget

import com.xlollx.songport.data.Settings
import com.xlollx.songport.ui.ThemeStyle
import org.junit.Assert.assertSame
import org.junit.Test

class WidgetStyleTest {
    /** The widgets follow the style applied to them, else the app's. */
    @Test fun theWidgetsWearTheirStyle() {
        if (!WIDGETS_FOLLOW_STYLE) {
            // 2.3: the default look whatever the styles.
            assertSame(ThemeStyle.Default, widgetSpec(Settings(themeStyle = "walnut", widgetStyle = "vinyl")))
            return
        }
        assertSame(ThemeStyle.Walnut, widgetSpec(Settings(themeStyle = "walnut")))
        assertSame(ThemeStyle.Vinyl, widgetSpec(Settings(themeStyle = "walnut", widgetStyle = "vinyl")))
        assertSame(ThemeStyle.Default, widgetSpec(Settings()))
    }
}
