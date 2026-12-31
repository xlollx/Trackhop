package com.xlollx.songport.sync

import android.app.Application
import androidx.work.NetworkType
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The daily look for a copy of the play counts: only with its switch on and a server that really counts plays connected. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class PlayHistoryWorkTest {
    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    private var connected = false
    private val home = object : SubsonicProvider() { override fun isConnected(ctx: Env) = connected }

    @After fun tearDown() {
        Providers.configure(emptyMap(), emptyMap(), emptyList())
        Providers.install(emptyList())
    }

    /** The connectors in Accounts, as the settings keep them. */
    private fun added(vararg ids: String) {
        Store.get(ctx).updateSettings { it.copy(connectors = ids.toList(), connectorsInit = true) }
        Providers.configure(emptyMap(), emptyMap(), ids.toList())
    }

    @Test fun wantedOnlyWithTheSwitchOnAndSuchAServerConnected() {
        Providers.install(emptyList(), singletons = listOf(home))
        added(home.id)
        assertTrue("on unless turned off", Store.get(ctx).data.settings.playHistory)
        assertFalse("nothing connected", PlayHistory.wanted(ctx.env))
        connected = true
        assertTrue(PlayHistory.wanted(ctx.env))
        Store.get(ctx).updateSettings { it.copy(playHistory = false) }
        assertFalse(PlayHistory.wanted(ctx.env))
        Store.get(ctx).updateSettings { it.copy(playHistory = true) }
        // Taken out of Accounts, its sign-in still there: not looked at.
        added()
        assertFalse(PlayHistory.wanted(ctx.env))
        val c = Scheduler.keepAliveConstraints()
        assertEquals(NetworkType.CONNECTED, c.requiredNetworkType)
        assertTrue(c.requiresBatteryNotLow())
    }
}
