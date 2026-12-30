package com.xlollx.songport.ui

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.xlollx.songport.diy.AppDiy
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.Finding
import com.xlollx.songport.diy.RecipeFormat
import com.xlollx.songport.diy.SavedDiy
import com.xlollx.songport.ui.DiyGuideModel.Mode
import com.xlollx.songport.ui.DiyGuideModel.Phase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** When the guide looks at a page, and whose word it takes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DiyGuideModelTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val services get() = AppDiy.services(app)

    @Before fun setUp() = clear()
    @After fun clear() = services.all().forEach { services.remove(it.number) }

    private fun model(mode: Mode = Mode.NEW, number: Int = 0) = DiyGuideModel(app, SavedStateHandle(mapOf(DiyGuideActivity.EXTRA_MODE to mode.name, DiyGuideActivity.EXTRA_NUMBER to number)))
    /** A new guide that looks at the site's page of playlists. */
    private fun looking() = model().apply { type("www.blue.example"); open(); assertEquals(Phase.SIGN_IN, phase); assertFalse(watching); signedIn(); assertTrue(watching) }

    private val list = """{"method":"GET","url":"https://api.blue.example/me/playlists?limit=50&offset=0","headers":["authorization"],"status":200,"type":"application/json","page":"https://www.blue.example/library",
        "answer":"{\"items\":[{\"id\":\"pl-1001\",\"title\":\"Summer\",\"trackCount\":7},{\"id\":\"pl-1002\",\"title\":\"Rain\",\"trackCount\":9},{\"id\":\"pl-1003\",\"title\":\"Run\",\"trackCount\":12}],\"total\":3}"}"""
    private fun DiyGuideModel.says(from: String, main: Boolean = true) { heard(Uri.parse(from), main, "<a.0"); heard(Uri.parse(from), main, ">a.0 $list") }
    /** What the guide found, once it had the time to look. */
    private fun DiyGuideModel.looked(): Finding? {
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)); Thread.sleep(25) }
        return found
    }

    @Test fun onlyAPageOfTheSiteIsHeard() {
        val m = looking()
        for (from in listOf("https://other.example", "https://blue.example.other.example", "http://www.blue.example", "null")) m.says(from)
        assertTrue("${m.looked()}", m.found.let { it == null || it is Finding.None })
        m.says("https://player.blue.example", main = false)
        assertTrue("a frame in it: ${m.looked()}", m.found.let { it == null || it is Finding.None })
        assertEquals("and none of them moves the guide", Phase.PLAYLISTS, m.apply { heard(Uri.parse("https://other.example"), true, "!") }.phase)
        m.says("https://www.blue.example")
        assertTrue("${m.looked()}", m.found is Finding.Sure || m.found is Finding.Ask)
    }

    @Test fun aSignInEndsTheLooking() {
        for (end in listOf<DiyGuideModel.() -> Unit>({ heard(Uri.parse("https://www.blue.example"), true, "!") }, { at("https://accounts.other.example/login") })) {
            val m = looking()
            m.says("https://www.blue.example"); m.looked()
            val before = m.reload
            m.end()
            assertEquals(Phase.SIGN_IN, m.phase)
            assertTrue(m.asked && !m.watching && m.reload > before)
            m.says("https://www.blue.example")
            assertNull("nothing is heard meanwhile", m.looked())
            m.signedIn()
            assertTrue(!m.asked && m.watching)
            assertTrue("what was seen before is gone", m.looked() !is Finding.Sure)
            assertTrue("and it begins on the site's own page", "blue.example" in m.address && "other" !in m.address)
        }
    }

    @Test fun teachingAgainBeginsWithTheSignIn() {
        AppDiy.transport(app).signed(DiyServices.TRIAL)
        val n = services.add(RecipeFormat.read(RECIPE)).number
        val m = model(Mode.TEACH, n)
        assertEquals(Phase.SIGN_IN, m.phase)
        assertFalse(m.watching)
        assertEquals("https://www.blue.example/library", m.start)
        m.says("https://www.blue.example")
        assertNull(m.looked())
    }

    /** Of a service that a file brought its name and its page are known: enough to begin. */
    @Test fun aServiceFromAFileIsTaughtFromItsPage() {
        services.restore(listOf(SavedDiy(1, "Blue", "https://www.blue.example/library")))
        val s = services.all().single()
        assertEquals(DiyService.State.RECEIVED, s.state)
        val m = model(Mode.TEACH, s.number)
        assertEquals(listOf(Phase.SIGN_IN, "https://www.blue.example/library", "Blue"), listOf(m.phase, m.start, m.name))
    }

    private companion object {
        val RECIPE = """
            {"format":1,"name":"Blue","site":{"start":"https://www.blue.example/library","hosts":["www.blue.example"]},"session":{"cookies":true,"headers":["authorization"]},
             "read":{"playlists":{"request":{"method":"GET","url":"https://www.blue.example/api/me/playlists?limit=50&offset={offset}"},"list":"${'$'}.items","fields":{"id":"id","name":"title","count":"trackCount"},"paging":{"kind":"offset","size":50,"total":"${'$'}.total"}},
                     "tracks":{"request":{"method":"GET","url":"https://www.blue.example/api/playlists/{playlist.id}/tracks?limit=50&offset={offset}"},"list":"${'$'}.tracks","fields":{"id":"id","title":"title","artists":"artist","album":"album","durationMs":"duration"},"paging":{"kind":"offset","size":50,"total":"${'$'}.total"}}}}""".trimIndent()
    }
}
