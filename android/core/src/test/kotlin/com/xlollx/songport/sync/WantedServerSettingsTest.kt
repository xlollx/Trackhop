package com.xlollx.songport.sync

import com.xlollx.songport.net.parseJson
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class WantedServerSettingsTest {
    @Test fun readsTheAnswer() {
        val s = WantedServerSettings.parse(parseJson("""{"wantedFolder":"/lists","wantedFolderFormats":["csv","lidarr"],"wantedFolderPerSync":true,"lidarrUrl":"http://l:8686","lidarrApiKeySet":true,"lidarrAutoSend":true}"""))!!
        assertEquals("/lists", s.folder)
        assertEquals(setOf(Wanted.Format.CSV, Wanted.Format.LIDARR), s.formats)
        assertTrue(s.perSync); assertTrue(s.lidarrAddressSet); assertTrue(s.lidarrAuto)
    }

    @Test fun noFolderIsStillAnAnswer() {
        val s = WantedServerSettings.parse(parseJson("""{"wantedFolder":"","wantedFolderFormats":[],"wantedFolderPerSync":false,"lidarrUrl":"","lidarrAutoSend":false}"""))!!
        assertEquals("", s.folder); assertTrue(s.formats.isEmpty()); assertFalse(s.perSync); assertFalse(s.lidarrAddressSet); assertFalse(s.lidarrAuto)
    }

    @Test fun anOldServerOrOneThatHidesFoldersGivesNull() {
        assertNull(WantedServerSettings.parse(parseJson("""{"theme":"dark"}""")))
        assertNull(WantedServerSettings.parse(parseJson("[]")))
        assertNull(WantedServerSettings.parse(null))
    }

    @Test fun unknownFormatsAreDropped() {
        val s = WantedServerSettings.parse(parseJson("""{"wantedFolder":"x","wantedFolderFormats":["json","nope"]}"""))!!
        assertEquals(setOf(Wanted.Format.JSON), s.formats)
    }

    @Test fun patchBodyKeepsTheOrderAndTrims() {
        val b = WantedServerSettings.patchBody(" /lists ", setOf(Wanted.Format.LIDARR, Wanted.Format.CSV), true)
        assertEquals("""{"wantedFolder":"/lists","wantedFolderFormats":["csv","lidarr"],"wantedFolderPerSync":true}""", b.toString())
    }
}
