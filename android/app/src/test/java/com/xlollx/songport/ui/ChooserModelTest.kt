package com.xlollx.songport.ui

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.FakeProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The service chooser's rows: what they show was read once, before them, never from the connectors while drawing. */
class ChooserModelTest {
    /** A web connector behind a plugin: every question to it is a call to another app. */
    private class Plugin(private val inner: MusicProvider, private val several: Boolean) : MusicProvider by inner {
        var asked = 0
        override val supportsMultipleAccounts: Boolean get() { asked++; return several }
        override fun isConfigured(ctx: Env): Boolean { asked++; return true }
        override fun isConnected(ctx: Env): Boolean { asked++; return true }
        override fun accountName(ctx: Env): String? { asked++; return "alex" }
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun theRowsAskTheConnectorsNothing() {
        val one = Plugin(FakeProvider("one"), several = false)
        val many = Plugin(FakeProvider("many"), several = true)
        val services = listOf<MusicProvider>(one, many)
        Providers.testDoubles = services
        val env = java.lang.reflect.Proxy.newProxyInstance(Env::class.java.classLoader, arrayOf(Env::class.java)) { _, _, _ -> null } as Env
        val model = ChooserModel.read(services, listOf(one), reason = { p -> "needs a newer one".takeIf { !p.supportsMultipleAccounts } }, word = { it.accountName(env) })
        val asked = one.asked + many.asked
        // Scrolled, typed in, drawn again: the same answers, and no connector hears of it.
        repeat(50) {
            assertTrue(model.taken(one, listOf("one")))
            assertFalse("not added yet", model.taken(one, listOf("many")))
            assertFalse("takes another account", model.taken(many, listOf("many")))
            assertEquals("needs a newer one", model.reason(one))
            assertNull(model.reason(many))
            assertEquals("alex", model.word(one))
            assertEquals(2, model.families.sumOf { it.members.size })
        }
        assertEquals(asked, one.asked + many.asked)
    }
}
