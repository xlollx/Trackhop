package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup.Folder
import com.xlollx.songport.data.ConfigBackup.Unread
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedCollection
import com.xlollx.songport.shared.SharedGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a set-up file cannot bring is said, and so is why a file cannot be read. */
class BackupToldTest {
    private fun env(state: (StoreData) -> StoreData = { it }) = ContractEnv().apply { store.update(state) }
    private fun group(id: String, transport: String = Invite.FOLDER, collection: String = "") = SharedGroup(id, id, "creator", "me", "/its/own/place", transport = transport, collectionId = collection)
    private fun file(from: ContractEnv) = ConfigBackup.export(from, "Trackhop 2.5.0 (Android)")

    private val phone = env {
        it.copy(
            groups = listOf(group("friends"), group("own", Invite.LOCAL), group("in-one", collection = "c")),
            // One with a playlist taken up, one joined and not taken up yet.
            collections = listOf(SharedCollection("c", group("c-list")), SharedCollection("d", group("d-list"))),
            settings = it.settings.copy(backupSchedule = Schedule.WEEKLY, backupFolder = "/secret/backups", kodiFolder = "/secret/kodi", wantedFolder = "/secret/missing"),
        )
    }

    @Test fun whatDoesNotComeWithTheFileIsSaidWhereItIsRestored() {
        val text = file(phone)
        assertFalse("which folders, never where", "/secret" in text)
        val here = env()
        val again = ConfigBackup.import(here, ConfigBackup.read(text)).again
        assertEquals(ConfigBackup.Again(Schedule.WEEKLY, setOf(Folder.BACKUPS, Folder.MISSING_SONGS, Folder.KODI), 3), again)
        assertEquals("a file does not turn them on", Schedule.MANUAL, here.store.data.settings.backupSchedule)
        // What gets chosen leaves the list.
        here.store.updateSettings { it.copy(backupSchedule = Schedule.DAILY, backupFolder = "/here") }
        assertEquals(ConfigBackup.Again(null, setOf(Folder.MISSING_SONGS, Folder.KODI), 3), again.left(here.store.data.settings))
        // Restored again, only what is still to do.
        assertEquals(again.left(here.store.data.settings), ConfigBackup.import(here, ConfigBackup.read(text)).again)
    }

    @Test fun nothingIsSaidWhereNothingIsMissing() {
        assertFalse("the device that wrote it", ConfigBackup.import(phone, ConfigBackup.read(file(phone))).again.any)
        val plain = file(env())
        assertFalse(ConfigBackup.import(env(), ConfigBackup.read(plain)).again.any)
        assertFalse("sharedLeft" in plain || "\"folders\"" in plain)
    }

    /** A file of 2.4.6 or older does not name its folders, but the schedule was always in it. */
    @Test fun anOlderFileStillTellsItsSchedule() {
        val old = ConfigBackup.Snapshot(settings = Settings(backupSchedule = Schedule.DAILY), device = "other")
        assertEquals(ConfigBackup.Again(Schedule.DAILY), ConfigBackup.import(env(), old).again)
    }

    @Test fun onlyTheMatchesAPersonChoseAreCountedAsChosen() {
        val e = env()
        e.store.putMatches(mapOf("a:1>b" to "chosen"))
        e.store.putMatches(mapOf("a:2>b" to "guess", "a:3>b" to "guess"), auto = true)
        val s = ConfigBackup.summary(ConfigBackup.read(file(e)))
        assertEquals(3 to 1, s.matches to s.chosen)
        // An older file does not tell them apart.
        assertEquals(2, ConfigBackup.summary(ConfigBackup.Snapshot(matchCache = mapOf("a" to "b", "c" to "d"))).chosen)
    }

    private fun why(text: String): Unread? = runCatching { ConfigBackup.read(text) }.exceptionOrNull()?.let { (it as ConfigBackup.Unreadable).why }

    @Test fun whyAFileCannotBeReadIsSaid() {
        val text = file(phone)
        assertEquals(null, why(text))
        assertEquals(Unread.NOT_OURS, why("Title,Artist\nA,B"))
        assertEquals(Unread.NOT_OURS, why("""{"playlists": []}"""))
        assertEquals("a page that names the format", Unread.NOT_OURS, why("<p>trackhop-config</p>"))
        assertEquals("a save that failed", Unread.NOT_WHOLE, why(""))
        for (n in listOf(text.length / 4, text.length / 2, text.length - 2)) assertEquals("cut at $n", Unread.NOT_WHOLE, why(text.take(n)))
        assertEquals(Unread.NEWER, why(text.replace("\"version\": 1", "\"version\": 2")))
        assertEquals("a value of a later version", Unread.NEWER, why(text.replace("\"WEEKLY\"", "\"FORTNIGHTLY\"")))
        assertEquals(Unread.TOO_LARGE, ConfigBackup.unreadable(text, OutOfMemoryError()).why)
    }

    @Test fun anEncryptedFileCutShortIsSaidSo() {
        val password = "correct-horse-1".toCharArray()
        val sealed = EncryptedBackup.wrap(file(phone), EncryptedBackup.Secrets(), password)
        assertTrue(EncryptedBackup.isEncrypted(sealed))
        val cut = sealed.take(sealed.length / 2)
        assertFalse(EncryptedBackup.isEncrypted(cut))
        assertEquals(Unread.NOT_WHOLE, why(cut))
        // Changed inside, and still JSON: the password is what does not open it, as before.
        val at = sealed.indexOf("\"ciphertext\": \"") + 40
        val changed = sealed.replaceRange(at, at + 1, if (sealed[at] == 'A') "B" else "A")
        assertTrue(runCatching { EncryptedBackup.unwrap(changed, password) }.exceptionOrNull() is EncryptedBackup.WrongPassword)
    }
}
