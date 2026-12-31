package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Settings as the app's: its sections and rows in the same order, switches saved when touched, every form still there. */
class SettingsRowsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture

    @Before fun start() { f = PhoneFixture(tmp.newFolder("data")).settled() }
    @After fun stop() = f.close()

    private fun page() = f.get("/settings").body()
    private fun save(form: String): String = f.post("/settings", form).let { assertEquals(303, it.statusCode()); it.headers().firstValue("Location").get() }

    @Test fun theSectionsAndTheRowsAreInTheAppsOrder() {
        fun sections() = Regex("""<h2 class="set-h[^"]*">([^<]+)</h2>""").findAll(page()).map { it.groupValues[1] }.toList()
        val all = listOf("Appearance", "Syncing", "Notifications", "Schedules", "Backup &amp; restore", "Privacy and security", "Advanced", "Help", "About")
        try {
            showPlugins(true)
            assertEquals(all, sections())
            showPlugins(false)
            assertEquals("web plugins are among the tools", all, sections())
        } finally { showPlugins(null) }
        val page = page()
        val rows = Regex("""<span class="set-t"><b>([^<]+)</b>""").findAll(page.substringBefore(">Syncing</h2>")).map { it.groupValues[1] }.toList()
        assertEquals(listOf("Theme", "Style", "Material texture", "Fill cards with sync colour", "Card style", "Favourites always on top", "Help buttons (?)", "Language", "Images in Discover", "Home page"), rows)
    }

    /** What this page could save before, it still can: no form was lost on the way. */
    @Test fun everyFormIsStillThere() {
        val page = page()
        for (action in listOf("theme", "style", "cards", "home", "language", "isrc", "signature", "signature-remove", "play-history", "ticketmaster", "setlistfm", "discogs"))
            assertTrue(action, "name=\"action\" value=\"$action\"" in page)
        for (href in listOf("/settings/schedules", "/settings/profiles", "/settings/blocklist", "/settings/notifications", "/log")) assertTrue(href, "href=\"$href\"" in page)
    }

    /** The look's three values are one form: a switch, or another style, changes its own and leaves the other two. */
    @Test fun aSwitchOfTheLookLeavesTheRestOfItAlone() {
        fun fields(id: String): String = page().substringAfter("id=\"$id\"").substringBefore("</form>").let { form ->
            Regex("""<input type="hidden" name="([^"]+)" value="([^"]*)">""").findAll(form).joinToString("&") { "${it.groupValues[1]}=${it.groupValues[2]}" }
        }
        save("action=style&style=satin&texture=on&fill=on")
        // The texture's switch, off: its box is not sent.
        save(fields("texture"))
        assertTrue(page().contains("""data-style="satin" data-material="off" data-fill="on""""))
        save(fields("fill"))
        assertTrue(page().contains("""data-style="satin" data-material="off" data-fill="off""""))
        save(fields("texture") + "&texture=on")
        save(fields("fill") + "&fill=on")
        save(fields("style") + "&style=walnut")
        assertTrue(page().contains("""data-style="walnut" data-fill="on""""))
        // Classic has no material: no switch for one, and it is as it was in the next style.
        save(fields("style") + "&style=classic")
        assertFalse("id=\"texture\"" in page())
        save(fields("style") + "&style=vinyl")
        assertTrue(page().contains("""data-style="vinyl" data-fill="on""""))
        save("action=style&style=vinyl&texture=on")
    }

    @Test fun theHelpButtonsGoWhenTurnedOff() {
        assertTrue("href=\"#help-source\"" in f.get("/syncs/new").body())
        assertTrue(save("action=help-buttons").endsWith("#help-buttons"))
        val off = f.get("/syncs/new").body()
        assertFalse("href=\"#help-" in off)
        assertFalse("class=\"qm" in off)
        assertFalse("""name="helpButtons" checked""" in page())
        save("action=help-buttons&helpButtons=on")
        assertTrue("href=\"#help-source\"" in f.get("/syncs/new").body())
    }

    @Test fun favouritesAreOnTopUnlessTurnedOff() {
        val names = { shownOrder(f.env.store.data).map { it.id } }
        val before = names()
        assertFalse(f.env.store.data.jobs.first { it.id == before.last() }.favorite)
        f.env.store.upsertJob(f.env.store.data.jobs.first { it.id == before.last() }.copy(favorite = true))
        assertEquals(before.last(), names().first())
        save("action=favorites")
        assertFalse(f.env.store.data.settings.favoritesOnTop)
        assertEquals(before.last(), names().last())
        save("action=favorites&favoritesOnTop=on")
        assertEquals(before.last(), names().first())
    }
}
