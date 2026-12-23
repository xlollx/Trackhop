package com.xlollx.songport.providers

import com.xlollx.songport.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The GitHub and F-Droid builds offer the Yandex Music connector: experimental, a source only, with its texts. */
class OwnModuleFullTest {
    @Test fun yandexMusicIsOfferedAsAnExperimentalSource() {
        installConnectors()
        val p = Providers.services().single { it.serviceId == "yandex_music" }
        assertTrue(p.experimental)
        assertFalse(p.canWrite || p.canCreatePlaylists || p.canRemoveTracks || p.supportsMultipleAccounts)
        assertEquals("chooser_cannot_target", ServiceCatalog.reason(p, ServiceCatalog.Role.TARGET))
        assertEquals(ServiceCatalog.Category.REGIONAL, p.category)
        val row = ServiceCatalog.families(listOf(p)).single()
        assertTrue(ServiceCatalog.isLocal(row, "KZ", "en") && ServiceCatalog.isLocal(row, "DE", "ru") && !ServiceCatalog.isLocal(row, "IT", "it"))
        assertTrue(ServiceCatalog.matches(row, "яндекс"))
        val form = (p as CredentialsProvider).loginForm
        for (s in listOf(p.noteName, p.experimentalNoteName, form.secretLabelName, form.hintName)) R.string::class.java.getField(s)
    }
}
