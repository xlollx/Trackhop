package com.xlollx.songport.ytmbridge

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Android 12 and older, a language chosen inside the Bridge: the phone turns dark, or on its side, while one of its screens is open.
 * Its screens keep these changes for themselves (configChanges in the manifest), so nothing makes them again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], manifest = Config.NONE, application = Application::class, qualifiers = "en-port-notnight")
class AppLocaleNightTest {
    class Screen : Activity() {
        override fun attachBaseContext(newBase: Context) { super.attachBaseContext(AppLocale.wrap(newBase)) }
    }

    /** What Android does with every open screen's resources when the phone changes; Robolectric alone only sets those it is given. */
    private fun phoneTurns(change: Configuration.() -> Unit) {
        val manager = Class.forName("android.app.ResourcesManager")
        val now = Configuration(RuntimeEnvironment.getApplication().resources.configuration).apply(change)
        ReflectionHelpers.callInstanceMethod<Any?>(
            ReflectionHelpers.callStaticMethod<Any>(manager, "getInstance"), "applyConfigurationToResources",
            ClassParameter.from(Configuration::class.java, now), ClassParameter(Class.forName("android.content.res.CompatibilityInfo") as Class<Any>, null),
        )
    }

    private fun looks(c: Context) = c.resources.configuration.let {
        listOf(it.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES, it.orientation == Configuration.ORIENTATION_LANDSCAPE, it.fontScale, it.locales[0].language)
    }

    @Test fun anOpenScreenFollowsThePhoneAndKeepsTheLanguage() {
        RuntimeEnvironment.getApplication().getSharedPreferences("app_locale", Context.MODE_PRIVATE).edit().putString("tag", "it").commit()
        val screen = Robolectric.buildActivity(Screen::class.java).setup().get()
        val app = AppLocale.wrap(RuntimeEnvironment.getApplication())
        for (c in listOf(screen, app)) assertEquals(listOf(false, false, 1f, "it"), looks(c))
        phoneTurns {
            uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or Configuration.UI_MODE_NIGHT_YES
            orientation = Configuration.ORIENTATION_LANDSCAPE
            fontScale = 1.3f
        }
        for (c in listOf(screen, app)) assertEquals(listOf(true, true, 1.3f, "it"), looks(c))
    }
}
