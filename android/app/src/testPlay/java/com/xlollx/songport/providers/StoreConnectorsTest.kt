package com.xlollx.songport.providers

import com.xlollx.songport.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Google Play's build is really made of: its class path, its connectors and its resources, without the Yandex Music connector. */
class StoreConnectorsTest {
    private val name = Regex("yandex|яндекс", RegexOption.IGNORE_CASE)

    @Test fun theConnectorIsNotInThisBuild() {
        assertEquals(emptyList<Providers.Factory>(), BuiltIn.ownConnectors())
        assertEquals(emptyList<MusicProvider>(), BuiltIn.ownLinkSources())
        for (c in listOf("YandexModule", "YandexMusicProvider")) {
            assertTrue(c, runCatching { Class.forName("com.xlollx.songport.yandex.$c") }.exceptionOrNull() is ClassNotFoundException)
        }
        installConnectors()
        val all = Providers.services()
        assertTrue(all.any { it.serviceId == KkboxProvider.SERVICE })
        for (p in all) for (s in listOf(p.serviceId, p.displayName, p.familyName, p.noteName) + p.aliases) assertFalse(s, name.containsMatchIn(s))
    }

    @Test fun noResourceNamesIt() {
        val names = R::class.java.declaredClasses.flatMap { c -> c.fields.map { it.name } }
        assertTrue(names.size > 1000)
        assertEquals(emptyList<String>(), names.filter { name.containsMatchIn(it) })
    }

    /** What's new: this build has nothing of its own to add. That no text of its strings says the name, in any language, is OwnModuleGatingTest's. */
    @Test fun whatsNewDoesNotNameIt() {
        for (r in com.xlollx.songport.ui.WhatsNew.releases) assertEquals(r.version, emptyList<Any>(), com.xlollx.songport.ui.ownWhatsNew(r.version))
        assertEquals(emptyList<Any>(), com.xlollx.songport.ui.ownWhatsNew("2.5"))
        assertEquals(emptyList<Any>(), com.xlollx.songport.ui.ownWhatsNew("2.6"))
        assertEquals(emptyList<Int>(), com.xlollx.songport.ui.ownMore("2.6"))
    }
}
