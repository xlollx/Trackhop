package com.xlollx.songport.diy

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Whose sign-in is in which of the browser's profiles, and when what is in one goes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DiyProfilesTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val wiped = mutableListOf<Pair<String, Set<String>>>()
    private fun profiles(apart: Boolean = true) = DiyProfiles(ctx, { apart }) { _, n, hosts -> wiped += n to hosts }

    @Before fun clean() { ctx.getSharedPreferences("diy_web", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun aTrialThatBecomesAServiceKeepsItsSignIn() {
        val p = profiles()
        val trial = p.of(DiyServices.TRIAL)
        assertFalse(p.signedIn(DiyServices.TRIAL))
        p.signed(DiyServices.TRIAL)
        p.move(DiyServices.TRIAL, "custom.1")
        assertEquals(trial, p.of("custom.1"))
        assertTrue(profiles().signedIn("custom.1"))
        assertFalse(p.signedIn(DiyServices.TRIAL))
        assertTrue("nothing went", wiped.isEmpty())
        assertNotEquals("the next guide has a jar of its own", trial, p.of(DiyServices.TRIAL))
    }

    @Test fun whatIsForgottenGoes() {
        val p = profiles()
        p.signed("custom.1"); p.seen("custom.1", listOf("a.example"))
        val before = p.of("custom.1")
        p.forget("custom.1")
        assertFalse(p.signedIn("custom.1"))
        assertEquals(listOf(before.second to setOf("a.example")), wiped)
        assertNotEquals("a number is never given twice", before, p.of("custom.1"))
    }

    @Test fun aLentSignInStaysTheServices() {
        val p = profiles()
        p.signed("custom.1")
        p.lend("custom.1", DiyServices.TRIAL)
        assertEquals(p.of("custom.1"), p.of(DiyServices.TRIAL))
        assertTrue(p.signedIn(DiyServices.TRIAL))
        p.forget(DiyServices.TRIAL)
        assertTrue("the guide was left: the service goes on", p.signedIn("custom.1") && wiped.isEmpty())
        p.lend("custom.1", DiyServices.TRIAL)
        p.move(DiyServices.TRIAL, "custom.1")
        assertTrue("taught again", p.signedIn("custom.1") && wiped.isEmpty())
    }

    @Test fun aNewSignInTakesThePlaceOfTheOldOne() {
        val p = profiles()
        p.signed("custom.1"); val old = p.of("custom.1").second
        p.signed(DiyServices.TRIAL)
        p.move(DiyServices.TRIAL, "custom.1")
        assertEquals(listOf(old), wiped.map { it.first })
    }

    @Test fun withoutProfilesTheDefaultJar() {
        assertEquals("diy" to "1", profiles().of("custom.1"))
        assertEquals("diy-1" to "", profiles(apart = false).of("custom.1"))
    }

    @Test fun whatThePageSends() {
        val c = DiyBrowser.captured("""{"method":"POST","url":"https://a.example/q","headers":["Authorization"],"body":"{}","status":200,"type":"application/json","answer":"[1]","page":"https://a.example/x"}""")!!
        assertEquals(listOf("POST", "https://a.example/q", setOf("Authorization"), "{}", "[1]", "https://a.example/x"), listOf(c.method, c.url, c.headerNames, c.body, c.answer, c.page))
        assertNull("an answer that is no text", DiyBrowser.captured("""{"method":"GET","url":"https://a.example/q","headers":[],"body":null,"answer":null}""")!!.answer)
        for (none in listOf("", "x", "{}", """{"url":"http://a.example/"}""")) assertNull(DiyBrowser.captured(none))
    }

    @Test fun everyServiceNamedForASiteIsOneOfThisBuild() {
        com.xlollx.songport.providers.installConnectors()
        val here = com.xlollx.songport.providers.Providers.services().map { it.id }.toSet()
        AppDiy.install(ctx)
        try {
            assertEquals(emptySet<String>(), DiyGuide.knownServices - here)
            assertEquals(listOf("yandex_music"), (DiyGuide.address("music.yandex.ru") as DiyGuide.Address.Known).services)
        } finally { com.xlollx.songport.providers.Providers.diyServices = null; DiyGuide.added = emptyList() }
    }

    @Test fun theBrowserSaysWhatItIs() {
        val own = "Mozilla/5.0 (Linux; Android 14; Pixel 7 Build/UQ1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36"
        assertEquals("the same one, without the word that asks for the phone's pages", own.replace(" Mobile", ""), DiyBrowser.wideAgent(own))
    }
}
