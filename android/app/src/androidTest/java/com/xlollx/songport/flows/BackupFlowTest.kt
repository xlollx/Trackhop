package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.importTracks
import com.xlollx.songport.providers.exportText
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import com.xlollx.songport.Demo
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.playlists
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.sync.AppTasks
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.ui.AfterRestore
import com.xlollx.songport.ui.afterRestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Backup and files: the full backup of a service into dated files, a list pasted or a file
 * imported, and a file exported. The system file pickers are answered by Espresso-Intents with a
 * file in the app's cache, so nothing leaves the app.
 */
@RunWith(AndroidJUnit4::class)
class BackupFlowTest : FlowTest() {
    private val exported by lazy { File(app.cacheDir, "ui-test-export.csv") }
    private val toImport by lazy { File(app.cacheDir, "ui-test-import.txt") }

    @Before fun stubPickers() {
        exported.delete()
        Intents.init()
        intending(hasAction(Intent.ACTION_CREATE_DOCUMENT)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(exported))))
        intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(toImport))))
    }

    @After fun releaseIntents() = Intents.release()

    private fun openTool(title: Int) {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(title))
        click(s(title))
    }

    @Test
    fun backupNowWritesEveryPlaylistAndASecondRunWritesNothingNew() {
        openTool(R.string.backup_title)
        click(s(R.string.backup_now))
        // Spotify and Deezer are connected: both backed up; Spotify's Road Trip (8), Chill Evening (5), Old Favourites (5) among the files.
        waitText(s(R.string.backup_now_done, 2), ms = 30_000, substring = true)
        val files = runBlocking { LocalFilesProvider.playlists(app) }
        assertTrue(files.size >= 3)
        assertTrue(files.any { it.name.contains("Road Trip") && it.trackCount == 8 })

        click(s(R.string.backup_now))
        waitText(s(R.string.backup_now_done, 2), ms = 30_000, substring = true)
        assertEquals("nothing new written", files.size, runBlocking { LocalFilesProvider.playlists(app) }.size)
    }

    @Test
    fun backFromAToolLandsWhereTheListWas() {
        // Backup & restore is at the end of Tools: opening it scrolls the list down to it.
        openTool(R.string.backup_title)
        waitText(s(R.string.backup_now))
        back()
        waitText(s(R.string.tools_section_safety))
        compose.onNode(hasClickAction() and hasText(s(R.string.backup_title))).assertIsDisplayed()
    }

    @Test
    fun theSetUpIsSavedToAFileAndRestoredFromIt() {
        openTool(R.string.backup_title)
        // Saved: the "save as" answer is a file in the cache.
        click(s(R.string.backup_config_save))
        waitText(s(R.string.backup_config_saved))
        val text = exported.readText()
        assertTrue(text.contains("trackhop-config"))
        // Restored from that file: a summary first, then the import.
        toImport.writeText(text)
        click(s(R.string.backup_config_restore))
        waitText(s(R.string.backup_config_confirm_title))
        click(s(R.string.backup_config_restore_action))
        waitText(s(R.string.backup_config_restored, Store.get(app).data.jobs.size), substring = true)
    }

    /** What the file's syncs need and this phone does not have is listed; the sync is kept, and waits. */
    @Test
    fun aRestoreSaysWhatThisPhoneDoesNotHave() {
        openTool(R.string.backup_title)
        val now = ConfigBackup.read(ConfigBackup.export(app.env, "test"))
        val job = SyncJob(id = "gone", name = "From elsewhere", source = PlaylistRef("gone_service", "p1", "Elsewhere"), target = PlaylistRef("csv", "p2", "Here"))
        toImport.writeText(Json.encodeToString(ConfigBackup.Snapshot.serializer(), now.copy(jobs = listOf(job), groups = emptyList())))
        click(s(R.string.backup_config_restore))
        waitText(s(R.string.backup_config_confirm_title))
        click(s(R.string.backup_config_restore_action))
        waitText(s(R.string.restore_missing_title))
        waitText(s(R.string.restore_missing_service, "gone_service", 1))
        click(s(R.string.ok))
        waitGone(s(R.string.restore_missing_title))
        assertEquals(setOf("gone"), Store.get(app).data.pluginWaits)
        assertEquals("gone_service", Store.get(app).job("gone")!!.source.provider)
    }

    /** The automatic backups and the folders do not come with a file: said after the restore, each with its button, until chosen here. */
    @Test fun aRestoreSaysWhatToChooseAgainAndLetsYouChooseIt() = chooseAgain("en")
    @Test fun aRestoreSaysWhatToChooseAgainInItalian() = chooseAgain("it")

    private fun chooseAgain(language: String) {
        setLocale(language)
        val folder = Uri.fromFile(File(app.cacheDir, "ui-test-folder"))
        intending(hasAction(Intent.ACTION_OPEN_DOCUMENT_TREE)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(folder)))
        store.update { it.copy(groups = it.groups + SharedGroup("friends", "Friends", "creator", "me", "/shared")) }
        openTool(R.string.backup_title)
        waitText(s(R.string.backup_shared_stay, 1))
        snapshot("backup-$language-1-save")
        val now = ConfigBackup.read(ConfigBackup.export(app.env, "Trackhop 2.5.0 (Android)"))
        val file = now.copy(device = "another", sharedLeft = 2, folders = listOf("backups"), settings = now.settings.copy(backupSchedule = Schedule.WEEKLY))
        toImport.writeText(Json.encodeToString(ConfigBackup.Snapshot.serializer(), file))
        try {
            click(s(R.string.backup_config_restore))
            waitText(s(R.string.backup_confirm_settings), substring = true)
            snapshot("backup-$language-2-confirm")
            clickInDialog(s(R.string.backup_config_restore_action))
            val schedule = s(R.string.again_backups, s(R.string.schedule_weekly))
            waitText(schedule)
            waitText(s(R.string.again_shared, 2))
            snapshot("backup-$language-3-again")
            assertEquals(Schedule.MANUAL, store.data.settings.backupSchedule)
            clickInDialog(s(R.string.again_backups_choose))
            waitText(s(R.string.schedule_daily))
            clickInDialog(s(R.string.schedule_daily))
            waitGone(schedule)
            assertEquals(Schedule.DAILY, store.data.settings.backupSchedule)
            clickInDialog(s(R.string.backup_folder_pick))
            waitGone(s(R.string.again_backup_folder))
            assertEquals(folder.toString(), store.data.settings.backupFolder)
            clickInDialog(s(R.string.ok))
            waitGone(s(R.string.again_title))
        } finally {
            store.updateSettings { it.copy(backupSchedule = Schedule.MANUAL, backupFolder = "") }
            Scheduler.applyBackup(app)
        }
    }

    /** The past runs go in the plain file only when asked for; the encrypted one, the whole set-up, has them unless unticked. */
    @Test
    fun theRunHistoryIsSavedWhenTicked() {
        store.addReport(SyncReport("a-run", "a-sync", "A sync", 1, 1, added = 7))
        openTool(R.string.backup_title)
        fun saved(): Int {
            exported.delete()
            click(s(R.string.backup_config_save))
            waitFor("the file") { exported.exists() && runCatching { ConfigBackup.read(exported.readText()) }.isSuccess }
            return ConfigBackup.read(exported.readText()).reports.count { it.id == "a-run" }
        }
        assertEquals(0, saved())
        click(s(R.string.backup_history))
        snapshot("backup-5-history")
        assertEquals(1, saved())
        click(s(R.string.backup_full_save))
        waitText(s(R.string.backup_full_password_title))
        snapshot("backup-6-history-encrypted")
        password(R.string.backup_full_password, "a password of the test")
        password(R.string.backup_full_password_again, "a password of the test")
        clickInDialog(s(R.string.backup_full_continue))
        waitText(s(R.string.backup_full_saved, 0), ms = 90_000, substring = true)
        assertEquals(1, ConfigBackup.read(EncryptedBackup.unwrap(exported.readText(), "a password of the test".toCharArray()).plain).reports.count { it.id == "a-run" })
    }

    /** The language of the app where the file comes from is offered, and the window is still there in it. */
    @Test
    fun theLanguageOfTheOtherDeviceIsOffered() {
        setLocale("en")
        openTool(R.string.backup_title)
        val now = ConfigBackup.read(ConfigBackup.export(app.env, "Trackhop 2.6.0 (Android)"))
        toImport.writeText(Json.encodeToString(ConfigBackup.Snapshot.serializer(), now.copy(device = "another", language = "it")))
        try {
            click(s(R.string.backup_config_restore))
            waitText(s(R.string.backup_config_confirm_title))
            clickInDialog(s(R.string.backup_config_restore_action))
            waitText(s(R.string.again_language, "Italiano"))
            snapshot("backup-7-language")
            clickInDialog(s(R.string.again_language_use, "Italiano"))
            waitText("Backup e ripristino")
            waitGone("Where the file comes from, Trackhop was in Italiano.")
        } finally {
            afterRestore.value = AfterRestore()
            setLocale("en")
        }
    }

    /** A file cut short is not "another program's": what to do is not the same. */
    @Test
    fun aFileCutShortIsSaidSo() {
        setLocale("it")
        // What the file is comes from another thread, which the Compose rule's own way misses now and then (UI tests 51747796519). Not the
        // whole class: a finger held down counts on the rule's clock.
        launchAsInTheApp(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.backup_title))
        click(s(R.string.backup_title))
        toImport.writeText(ConfigBackup.export(app.env, "test").dropLast(100))
        click(s(R.string.backup_config_restore))
        waitText(s(R.string.backup_file_not_whole))
        snapshot("backup-4-not-whole")
    }

    private fun password(field: Int, text: String) = compose.onNode(hasSetTextAction() and hasText(s(field))).performTextReplacement(text)

    /** The encrypted file: a wrong password opens nothing; with its own it all comes in, although the screen is left at once. */
    @Test
    fun theEncryptedSetUpComesBackWithItsSignInsAndSchedules() {
        val job = SyncJob(id = "nightly", name = "Nightly", source = PlaylistRef("csv", "a", "A"), target = PlaylistRef("csv", "b", "B"), schedule = Schedule.DAILY)
        store.upsertJob(job)
        store.updateSettings { it.copy(clientSecrets = mapOf("youtube" to "secret-of-the-test")) }
        openTool(R.string.backup_title)
        click(s(R.string.backup_full_save))
        waitText(s(R.string.backup_full_password_title))
        password(R.string.backup_full_password, "a password of the test")
        password(R.string.backup_full_password_again, "a password of the test")
        clickInDialog(s(R.string.backup_full_continue))
        // The password's derivation takes its time on an emulator.
        waitText(s(R.string.backup_full_saved, 1), ms = 90_000, substring = true)
        val text = exported.readText()
        assertTrue(EncryptedBackup.isEncrypted(text))
        assertFalse(text.contains("Nightly") || text.contains("secret-of-the-test"))

        store.update { it.copy(jobs = emptyList(), settings = it.settings.copy(clientSecrets = emptyMap())) }
        toImport.writeText(text)
        click(s(R.string.backup_config_restore))
        waitText(s(R.string.backup_full_unlock_title))
        password(R.string.backup_full_password, "another password")
        clickInDialog(s(R.string.backup_full_unlock))
        waitText(s(R.string.backup_full_wrong_password), ms = 90_000)
        assertTrue(store.data.jobs.isEmpty())
        password(R.string.backup_full_password, "a password of the test")
        clickInDialog(s(R.string.backup_full_unlock))
        waitText(s(R.string.backup_config_confirm_title), ms = 90_000)
        assertTrue("nothing comes in before the question", store.data.jobs.isEmpty())
        try {
            clickInDialog(s(R.string.backup_config_restore_action))
            back()
            waitFor("the sync, its secret and its schedule") {
                store.job("nightly")?.enabled == true && store.data.settings.clientSecrets["youtube"] == "secret-of-the-test" &&
                    runBlocking { WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(Scheduler.name("nightly")).first() }.any { !it.state.isFinished }
            }
            waitFor("the restore's end") { !AppTasks.restoreEncrypted.running.value }
        } finally {
            Scheduler.cancel(app, "nightly")
            AppTasks.restoreEncrypted.finished.value = null
        }
    }

    @Test
    fun pasteAListThenExportItAsCsv() {
        openTool(R.string.files_title)
        click(s(R.string.paste_list))
        waitText(s(R.string.paste_list_hint))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.paste_list_name))).performTextReplacement("Pasted")
        val lines = (0 until 3).joinToString("\n") { "${Demo.SONGS[it].artist} - ${Demo.SONGS[it].title}" }
        compose.onNode(hasSetTextAction() and hasText(s(R.string.paste_list_text))).performTextReplacement(lines)
        click(s(R.string.import_action))
        waitText(s(R.string.csv_imported, 3))
        waitText(s(R.string.files_summary, 1, 3))

        // Files screen: the file's menu, Export…, CSV; the "save as" answer is a file in the cache.
        click(s(R.string.files_manage))
        waitText("Pasted")
        clickDesc(s(R.string.csv_export))
        click(s(R.string.export_menu))
        waitText(s(R.string.export_choose))
        click("CSV")
        waitText(s(R.string.csv_exported))
        val text = exported.readText()
        (0 until 3).forEach { assertTrue("export has ${Demo.SONGS[it].title}", Demo.SONGS[it].title in text) }
    }

    @Test
    fun importAFileFromThePicker() {
        toImport.writeText((3 until 7).joinToString("\n") { "${Demo.SONGS[it].artist} - ${Demo.SONGS[it].title}" })
        openTool(R.string.files_title)
        click(s(R.string.csv_import))
        waitFor("the picked file imported") { runBlocking { LocalFilesProvider.playlists(app) }.isNotEmpty() }
        waitText(s(R.string.csv_imported, 4))
        val files = runBlocking { LocalFilesProvider.playlists(app) }
        assertEquals(1, files.size)
        assertEquals(4, files.single().trackCount)
    }

    // The Files screen's selection: a long press starts it, taps add, the top bar deletes them at once.
    @Test
    fun severalFilesSelectedAndDeletedAtOnce() {
        listOf("Alpha", "Beta", "Gamma").forEach { LocalFilesProvider.importTracks(app, it, listOf(Track(id = "", title = it, artists = listOf("Band")))) }
        openTool(R.string.files_title)
        click(s(R.string.files_manage))
        waitText("Alpha")
        compose.onAllNodes(hasText("Alpha")).onFirst().performTouchInput { longClick() }
        waitText(plural(R.plurals.files_selected, 1, 1))
        click("Beta")
        waitText(plural(R.plurals.files_selected, 2, 2))
        clickDesc(s(R.string.more_actions))
        click(plural(R.plurals.files_delete_n, 2, 2))
        waitText(s(R.string.files_delete_confirm))
        click(s(R.string.delete))
        waitText(plural(R.plurals.files_deleted_n, 2, 2))
        assertEquals(listOf("Gamma"), runBlocking { LocalFilesProvider.playlists(app) }.map { it.name })
    }

    // #49: own patterns written and tried in the File card's menu, then used by the next import.
    @Test
    fun ownPatternsReadTheNextImport() {
        toImport.writeText("Music/Muse/Absolution/Muse - Absolution - 03 Hysteria.mp3\n")
        openTool(R.string.files_title)
        clickDesc(s(R.string.more_actions))
        click(s(R.string.files_names))
        click(s(R.string.files_names_custom))
        waitText(s(R.string.files_patterns_hint))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.files_patterns_title))).performTextReplacement("{artist} - {album} - {track} {title}")
        compose.onNode(hasSetTextAction() and hasText(s(R.string.files_patterns_try))).performTextReplacement("Muse - Absolution - 03 Hysteria.mp3")
        waitText(s(R.string.files_patterns_result, "Muse", "Absolution", "Hysteria"))
        click(s(R.string.save))
        waitText(s(R.string.files_names_saved))
        click(s(R.string.csv_import))
        waitText(s(R.string.csv_imported, 1))
        val t = LocalFilesProvider.exportText(app, runBlocking { LocalFilesProvider.playlists(app) }.single().id, LocalFilesProvider.Export.CSV)
        assertTrue(t, t.contains("Hysteria") && t.contains("Absolution"))
    }

    /** Pastes a list of three songs as a file playlist. */
    private fun pasteAFilePlaylist(name: String = "From the file") {
        openTool(R.string.files_title)
        click(s(R.string.paste_list))
        waitText(s(R.string.paste_list_hint))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.paste_list_name))).performTextReplacement(name)
        val lines = (0 until 3).joinToString("\n") { "${Demo.SONGS[it].artist} - ${Demo.SONGS[it].title}" }
        compose.onNode(hasSetTextAction() and hasText(s(R.string.paste_list_text))).performTextReplacement(lines)
        click(s(R.string.import_action))
        waitText(s(R.string.csv_imported, 3))
    }

    /**
     * A file playlist to a service: the way a CSV imported on the phone reaches Apple Music. The
     * editor opens with the file as the source and the first service that can be written to as the
     * target: the songs are looked up and added.
     */
    @Test
    fun aFilePlaylistIsSentToAService() {
        pasteAFilePlaylist()
        // The snackbar offers the way to a service.
        click(s(R.string.files_send_to))
        waitText(s(R.string.editor_source))
        waitText(s(R.string.editor_playlist))
        // The file is the source: its name is in the playlist field.
        waitFor("the file is the source") {
            compose.onAllNodes(hasText(s(R.string.editor_playlist)) and hasText("From the file")).fetchSemanticsNodes().isNotEmpty()
        }
        click(s(R.string.save))
        // A new sync shows what its first run would do.
        waitText(s(R.string.preview_add, 3), ms = 30_000)
        val job = store.data.jobs.single()
        assertEquals(LocalFilesProvider.id, job.source.provider)
        assertEquals("spotify", job.target.provider)
    }

    /** A new sync can read from a file: "File" is one of the sources, with the file playlists in it. */
    @Test
    fun aNewSyncCanReadFromAFilePlaylist() {
        pasteAFilePlaylist()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newSync()
        waitText(s(R.string.editor_title_new))
        // The files are a source like the services: the tile is there, in the source picker.
        openSourcePicker()
        assertTrue("the file is one of the sources", exists("File"))
        click("File")
        waitText(s(R.string.editor_playlist))
        click(s(R.string.editor_playlist))
        waitText("From the file")
        click("From the file")
        waitFor("the file chosen as source") {
            compose.onAllNodes(hasText(s(R.string.editor_playlist)) and hasText("From the file")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
