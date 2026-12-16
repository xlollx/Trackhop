package com.xlollx.songport.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Vinyl is the default style: the old brand theme's settings fold into it, wherever they come from. */
class LooksTest {
    @Test fun keys() {
        for (old in listOf("default", "", null, "no-such-style", "Vinyl")) assertEquals("$old", "vinyl", Looks.key(old))
        for (k in listOf("vinyl", "classic", "satin", "walnut")) assertEquals(k, Looks.key(k))
    }

    @Test fun theOldDefaultBecomesVinyl() {
        val s = Looks.migrated(Settings(themeStyle = "default"))
        assertEquals("vinyl", s.themeStyle)
        assertFalse(s.wallpaperAccents)
        assertEquals("vinyl", Looks.migrated(Settings(themeStyle = "gone-in-a-later-version")).themeStyle)
        assertEquals("vinyl", Looks.migrated(Settings()).themeStyle)
    }

    @Test fun theOtherStylesStayAsTheyAre() {
        for (k in listOf("vinyl", "classic", "satin", "walnut")) {
            val s = Settings(themeStyle = k)
            assertSame(k, s, Looks.migrated(s))
        }
    }

    /** Material You was the old default's only: on there, it becomes the wallpaper's accents on Vinyl; elsewhere it did nothing and turns nothing on. */
    @Test fun materialYouOnTheOldDefaultBecomesTheAccents() {
        Looks.migrated(Settings(themeStyle = "default", dynamicColor = true)).let { assertEquals("vinyl", it.themeStyle); assertTrue(it.wallpaperAccents); assertFalse(it.dynamicColor) }
        Looks.migrated(Settings(themeStyle = "walnut", dynamicColor = true)).let { assertEquals("walnut", it.themeStyle); assertFalse(it.wallpaperAccents); assertFalse(it.dynamicColor) }
        Looks.migrated(Settings(themeStyle = "vinyl", dynamicColor = true)).let { assertFalse(it.wallpaperAccents); assertFalse(it.dynamicColor) }
        // Already on, it stays on.
        Looks.migrated(Settings(themeStyle = "default", wallpaperAccents = true)).let { assertTrue(it.wallpaperAccents) }
        // Done once: the migrated settings need nothing more.
        Looks.migrated(Settings(themeStyle = "default", dynamicColor = true)).let { assertSame(it, Looks.migrated(it)) }
    }

    /** The widgets' own style: the old default is Vinyl, which is no longer an own style when the app wears Vinyl too. */
    @Test fun theWidgetsStyle() {
        assertNull(Looks.migrated(Settings(themeStyle = "default", widgetStyle = "default")).widgetStyle)
        assertNull(Looks.migrated(Settings(themeStyle = "vinyl", widgetStyle = "nope")).widgetStyle)
        assertEquals("vinyl", Looks.migrated(Settings(themeStyle = "walnut", widgetStyle = "default")).widgetStyle)
        assertEquals("classic", Looks.migrated(Settings(themeStyle = "default", widgetStyle = "classic")).widgetStyle)
    }

    private fun dir(): File = Files.createTempDirectory("looks").toFile()

    /** A state saved by an older version: read as Vinyl, with the accents when Material You was on. */
    @Test fun anOlderStateIsFoldedInOnLoad() {
        val d = dir()
        File(d, "store.json").writeText("""{"settings":{"themeStyle":"default","dynamicColor":true,"widgetStyle":"default"}}""")
        FileStore(d).data.settings.let { assertEquals("vinyl", it.themeStyle); assertTrue(it.wallpaperAccents); assertNull(it.widgetStyle); assertFalse(it.dynamicColor) }
        // From before the styles: no key at all.
        val e = dir()
        File(e, "store.json").writeText("""{"settings":{"dynamicColor":true}}""")
        FileStore(e).data.settings.let { assertEquals("vinyl", it.themeStyle); assertTrue(it.wallpaperAccents) }
        val f = dir()
        File(f, "store.json").writeText("""{"settings":{"themeStyle":"satin","dynamicColor":true}}""")
        FileStore(f).data.settings.let { assertEquals("satin", it.themeStyle); assertFalse(it.wallpaperAccents) }
        // A new install.
        assertEquals("vinyl", FileStore(dir()).data.settings.themeStyle)
    }

    /** Whatever writes the settings (a backup, a configuration file from an older version), the store keeps current keys. */
    @Test fun anOlderBackupIsFoldedInOnRestore() {
        val store = FileStore(dir())
        store.updateSettings { it.copy(themeStyle = "default", dynamicColor = true) }
        store.data.settings.let { assertEquals("vinyl", it.themeStyle); assertTrue(it.wallpaperAccents); assertFalse(it.dynamicColor) }
        val env = com.xlollx.songport.contract.ContractEnv()
        val old = """{"settings":{"themeStyle":"default","dynamicColor":true}}"""
        env.store.update { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(StoreData.serializer(), old) }
        env.store.data.settings.let { assertEquals("vinyl", it.themeStyle); assertTrue(it.wallpaperAccents) }
    }
}
