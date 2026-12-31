package com.xlollx.songport.ui

import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.PickedFolders
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.BackupExport
import com.xlollx.songport.sync.AppTasks
import com.xlollx.songport.sync.FullBackup
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Backup & restore, one place for both kinds (from Settings and from Tools): the set-up as one
 * .trackhop file (ConfigBackup: syncs, settings, chosen matches, File playlists; never sign-ins), to
 * keep or to take to another phone, Docker or Trackhop Desktop; the playlists themselves as dated
 * files, now or on a schedule; and a folder outside the phone where both are copied.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val settings = data.settings
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    ScreenBackHandler(onClose)

    // ---- the set-up as a file
    var history by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { saveConfigBackup(ctx, uri, history) }
            snackbar.showSnackbar(ctx.getString(if (ok) R.string.backup_config_saved else R.string.export_not_saved))
        }
    }
    var pending by remember { mutableStateOf<ConfigBackup.Snapshot?>(null) }
    // The notification channels the file holds (without secrets): brought in with the rest.
    var pendingChannels by remember { mutableStateOf<List<com.xlollx.songport.notify.Notify.Channel>>(emptyList()) }
    // An encrypted full backup (1.18): its sealed bytes, in a file of the cache until the password opens it.
    var pendingLocked by remember { mutableStateOf<EncryptedBackup.Locked?>(null) }
    DisposableEffect(Unit) { onDispose { pendingLocked?.close() } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { FullBackup.read(ctx, uri) } }.onSuccess { read ->
                when (read) {
                    is EncryptedBackup.Plain -> { pendingChannels = read.channels; pending = read.snapshot }
                    // Behind the release switch: off, an encrypted file is said to be a newer feature's, never misread.
                    is EncryptedBackup.Locked -> if (com.xlollx.songport.Features.v2(store.data.settings)) pendingLocked = read else {
                        read.close()
                        snackbar.showSnackbar(ctx.getString(R.string.backup_full_newer), duration = androidx.compose.material3.SnackbarDuration.Long)
                    }
                }
            }.onFailure { snackbar.showSnackbar(unreadable(ctx, it), duration = androidx.compose.material3.SnackbarDuration.Long) }
        }
    }
    // What a restored set-up needs and this phone does not have, and what is to be chosen again (RestoreMissing.kt).
    var after by afterRestore
    var scheduleOpen by rememberSaveable { mutableStateOf(false) }
    // A restore started here ends whenever this screen is showing: its outcome is said once.
    val restoreDone by AppTasks.restore.finished.collectAsState()
    LaunchedEffect(restoreDone) {
        val done = restoreDone ?: return@LaunchedEffect
        AppTasks.restore.finished.value = null
        // In the screen's scope: clearing [finished] restarts this effect, which would cancel the snackbar.
        scope.launch {
            done.onSuccess { r ->
                after = AfterRestore(missingLines(ctx, r.missing), r.again)
                // Scheduled syncs from another device arrive turned off: said here, and on their cards.
                val paused = if (r.paused > 0) "\n" + ctx.getString(R.string.backup_config_paused, r.paused, r.from.ifBlank { ctx.getString(R.string.backup_device_other) }) else ""
                snackbar.showSnackbar(
                    ctx.getString(R.string.backup_config_restored, r.syncs) + paused + (if (r.plugins > 0) "\n" + ctx.getString(R.string.plugins24_restored, r.plugins) else ""),
                    duration = if (r.paused > 0) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short,
                )
            }.onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }
    FullBackupDialogs(
        snackbar = snackbar,
        locked = pendingLocked,
        onLockedDone = { pendingLocked?.close(); pendingLocked = null },
        onAfter = { after = it },
    )
    pending?.let { snap ->
        val s = ConfigBackup.summary(snap)
        FitDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_config_confirm_title)) },
            text = {
                val channels = pendingChannels.size
                Text(
                    stringResource(R.string.backup_config_confirm_body, s.syncs, s.chosen, s.files, s.writtenBy.ifBlank { "Trackhop" }) +
                        "\n\n" + stringResource(R.string.backup_confirm_settings) +
                        // Channels that came with the file stay off until turned on here: a shared file must not send anywhere by itself.
                        if (channels > 0) "\n\n" + androidx.compose.ui.res.pluralStringResource(R.plurals.backup_config_channels, channels, channels) else "",
                )
            },
            confirmButton = {
                MainButton(onClick = {
                    pending = null
                    // In the app's own scope (AppTasks): leaving this screen right away neither loses the
                    // outcome nor leaves the imported syncs without their schedules until the next start.
                    AppTasks.restore(ctx, snap, pendingChannels)
                }) { Text(stringResource(R.string.backup_config_restore_action)) }
            },
            dismissButton = { QuietButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    // ---- the folder outside the phone
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // The watched one (#267): the copies would be taken for playlists.
            if (com.xlollx.songport.sync.FolderWatch.isWatched(store.data.settings, uri.toString())) {
                scope.launch { snackbar.showSnackbar(ctx.getString(R.string.fwatch_is_watched)) }
                return@rememberLauncherForActivityResult
            }
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            PickedFolders.changing(ctx) { store.updateSettings { it.copy(backupFolder = uri.toString()) } }
            Scheduler.applyBackup(ctx)
        }
    }
    val running by BackupExport.running.collectAsState()
    val step by BackupExport.step.collectAsState()
    var stateVersion by remember { mutableIntStateOf(0) }
    val state = remember(stateVersion, settings.backupFolder) { BackupExport.state(ctx) }
    // A run started here (or by the schedule) ends whenever the screen is showing: its outcome once.
    val done by BackupExport.finished.collectAsState()
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        BackupExport.finished.value = null
        stateVersion++
        // In the screen's scope: clearing [finished] restarts this effect, which would cancel the
        // snackbar the moment it appeared.
        scope.launch { snackbar.showSnackbar(
            if (r.folderMissing) r.failed.first()
            else ctx.getString(R.string.backup_now_done, r.services) +
                (if (r.copied > 0) " · " + ctx.getString(R.string.backup_folder_copied, r.copied) else "") +
                (if (r.failed.isNotEmpty()) " · " + r.failed.first() else ""),
        ) }
    }
    RestoreMissingDialog(after, settings, onSchedule = { scheduleOpen = true }, onFolder = { pickFolder.launch(null) }) { after = AfterRestore() }
    // After the window above, to open over it.
    if (scheduleOpen) ChoiceDialog(
        stringResource(R.string.editor_schedule),
        listOf(Schedule.MANUAL, Schedule.DAILY, Schedule.WEEKLY).map { it to scheduleLabel(it) },
        settings.backupSchedule,
        onDismiss = { scheduleOpen = false },
    ) { s ->
        scheduleOpen = false
        store.updateSettings { it.copy(backupSchedule = s) }; Scheduler.applyBackup(ctx)
    }

    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { Text(stringResource(R.string.backup_title)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // The same margins and gaps as Settings and Tools: the sections stand apart, off the screen's edges.
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            PrefSection(stringResource(R.string.backup_config_section), accent = JobColor.BLUE, description = stringResource(R.string.backup_config_desc) + " " + stringResource(R.string.backup_play_counts)) {
                PrefRow(Icons.Filled.Save, stringResource(R.string.backup_config_save), null, chevron = false) { save.launch(ConfigBackup.fileName()) }
                PrefSwitch(null, stringResource(R.string.backup_history), stringResource(R.string.backup_history_desc), history) { history = it }
                // 1.18, behind the release switch: the same file with the sign-ins, locked with a password.
                if (com.xlollx.songport.Features.v2(settings)) FullBackupSaveRow(snackbar)
                val shared = remember(data.groups, data.collections) { ConfigBackup.sharedLeft(data) }
                if (shared > 0) PrefBlock { Text(stringResource(R.string.backup_shared_stay, shared), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                PrefRow(Icons.Filled.Restore, stringResource(R.string.backup_config_restore), null, chevron = false) { open.launch(arrayOf("*/*")) }
            }
            PrefSection(stringResource(R.string.backup_playlists_section), accent = JobColor.GREEN, description = stringResource(R.string.tools_backup_desc, LocalFilesProvider.KEEP_VERSIONS)) {
                state.lastError?.let { PrefBlock { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
                    ?: state.lastOk.takeIf { it > 0 }?.let { PrefBlock { Text(stringResource(R.string.backup_last_run, formatDate(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                PrefRow(
                    Icons.Filled.Backup, stringResource(R.string.backup_now),
                    if (running && step.isNotBlank()) step else stringResource(R.string.backup_now_desc),
                    enabled = !running, chevron = false,
                    trailing = if (running) { { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) } } else null,
                ) { BackupExport.start(ctx) }
            }
            // The copies made before big syncs (sync/DestinationCopies), each to restore.
            DestinationCopiesSection(snackbar)
            val folder = settings.backupFolder
            PrefSection(stringResource(R.string.backup_auto_section), accent = JobColor.TEAL, description = stringResource(R.string.backup_auto_desc), help = { HelpButton(Helps.backups) }) {
                PrefRow(Icons.Filled.Schedule, stringResource(R.string.editor_schedule), scheduleLabel(settings.backupSchedule)) { scheduleOpen = true }
                PrefRow(
                    Icons.Filled.Folder, stringResource(R.string.backup_folder_title),
                    if (folder.isBlank()) stringResource(R.string.backup_folder_none) else BackupExport.folderLabel(folder),
                    trailing = if (folder.isBlank()) { { TextButton(onClick = { pickFolder.launch(null) }) { Text(stringResource(R.string.backup_folder_pick)) } } } else null,
                ) { pickFolder.launch(null) }
                if (folder.isNotBlank()) {
                    PrefRow(Icons.Filled.LinkOff, stringResource(R.string.backup_folder_stop), null, enabled = !running, danger = true, chevron = false) {
                        PickedFolders.changing(ctx) { store.updateSettings { it.copy(backupFolder = "") } }; Scheduler.applyBackup(ctx)
                    }
                }
            }
        }
    }
}


/**
 * "Include sign-ins and schedules (encrypted)": the password asked twice, with what losing it means,
 * then where to save; the file is written off the main thread ([FullBackup.export]).
 */
@Composable
private fun FullBackupSaveRow(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by rememberSaveable { mutableStateOf(false) }
    var first by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var history by rememberSaveable { mutableStateOf(true) }
    // The password between the dialog and the file picker's answer; cleared once used.
    var chosen by remember { mutableStateOf<CharArray?>(null) }
    val saveFull = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val password = chosen
        if (password == null) {
            // Android closed the app behind the picker and the password went with it (it is never
            // saved): the file the picker already made would be an empty "backup". Removed, and said.
            if (uri != null) {
                runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
                scope.launch {
                    val again = snackbar.showSnackbar(ctx.getString(R.string.error_generic), actionLabel = ctx.getString(R.string.net_try_again))
                    if (again == androidx.compose.material3.SnackbarResult.ActionPerformed) asking = true
                }
            }
            return@rememberLauncherForActivityResult
        }
        chosen = null
        if (uri == null) { password.fill('\u0000'); return@rememberLauncherForActivityResult }
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    var written: FullBackup.Exported? = null
                    com.xlollx.songport.data.DocumentWrite.to(ctx, uri) { written = FullBackup.export(ctx, password, history, it) }
                    written!!
                }.also { password.fill('\u0000') }
            }
            done.onSuccess { out ->
                snackbar.showSnackbar(
                    ctx.getString(R.string.backup_full_saved, out.signIns + out.web) + when (out.webGap) {
                        FullBackup.WebGap.NONE -> ""
                        FullBackup.WebGap.NOT_HANDED -> "\n" + ctx.getString(R.string.backup_full_web_missing)
                        FullBackup.WebGap.TOO_LARGE -> "\n" + ctx.getString(R.string.backup_full_web_too_large)
                    },
                    duration = if (out.webGap != FullBackup.WebGap.NONE) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short,
                )
            }.onFailure { snackbar.showSnackbar(if (it is com.xlollx.songport.data.DocumentWrite.NotSaved) it.message.orEmpty() else ctx.getString(R.string.error_generic)) }
        }
    }
    PrefRow(Icons.Filled.Lock, stringResource(R.string.backup_full_save), stringResource(R.string.backup_full_save_desc), chevron = false) { first = ""; again = ""; asking = true }
    if (asking) {
        val problem = EncryptedBackup.passwordProblem(first.toCharArray(), again.toCharArray())
        SheetDialog(
            onDismissRequest = { asking = false; first = ""; again = "" }, changed = first.isNotEmpty() || again.isNotEmpty(),
            title = { Text(stringResource(R.string.backup_full_password_title)) },
            intro = stringResource(R.string.backup_full_password_warning, EncryptedBackup.MIN_PASSWORD),
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_full_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PasswordField(first, { first = it }, stringResource(R.string.backup_full_password))
                    PasswordField(again, { again = it }, stringResource(R.string.backup_full_password_again))
                    val hint = when {
                        first.isEmpty() -> null
                        problem == EncryptedBackup.PasswordProblem.SHORT -> stringResource(R.string.backup_full_password_short, EncryptedBackup.MIN_PASSWORD)
                        problem == EncryptedBackup.PasswordProblem.MISMATCH && again.isNotEmpty() -> stringResource(R.string.backup_full_password_mismatch)
                        else -> null
                    }
                    hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(history, role = Role.Checkbox) { history = it },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = history, onCheckedChange = null)
                        Text(stringResource(R.string.backup_history))
                    }
                }
            },
            confirmButton = {
                MainButton(enabled = problem == null, onClick = {
                    chosen?.fill('\u0000')
                    chosen = first.toCharArray()
                    first = ""; again = ""; asking = false
                    saveFull.launch(ConfigBackup.fileName())
                }) { Text(stringResource(R.string.backup_full_continue)) }
            },
            dismissButton = { QuietButton(onClick = { asking = false; first = ""; again = "" }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label) }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * The import of an encrypted full backup ([locked]): the password, then what it holds with
 * the two choices (this device replaces the other one; replace the sign-ins already here), both off
 * until ticked, then the import ([ConfigBackup.import], the channels, [EncryptedBackup.restore], the
 * web sessions through the connectors).
 */
@Composable
private fun FullBackupDialogs(snackbar: SnackbarHostState, locked: EncryptedBackup.Locked?, onLockedDone: () -> Unit, onAfter: (AfterRestore) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf<AppTasks.Encrypted?>(null) }
    val restoreDone by AppTasks.restoreEncrypted.finished.collectAsState()
    LaunchedEffect(restoreDone) {
        val done = restoreDone ?: return@LaunchedEffect
        AppTasks.restoreEncrypted.finished.value = null
        // In the screen's scope, as the plain file's outcome above.
        scope.launch {
            done.onSuccess { d ->
                val r = d.summary
                onAfter(AfterRestore(missingLines(ctx, r.missing, webSignIns = d.restored.web != null && !d.webOk), r.again))
                val lines = buildList {
                    add(ctx.getString(R.string.backup_config_restored, r.syncs))
                    if (r.plugins > 0) add(ctx.getString(R.string.plugins24_restored, r.plugins))
                    add(ctx.getString(R.string.backup_full_restored, d.restored.signIns))
                    if (d.restored.kept.isNotEmpty()) add(ctx.getString(R.string.backup_full_kept, d.restored.kept.size))
                    if (d.restored.webSkipped) add(ctx.getString(R.string.backup_full_web_skipped))
                    if (!d.webOk) add(ctx.getString(R.string.backup_full_web_failed))
                    if (r.paused > 0) add(ctx.getString(R.string.backup_config_paused, r.paused, r.from.ifBlank { ctx.getString(R.string.backup_device_other) }))
                    if (d.replacedDevice) add(ctx.getString(R.string.backup_full_reminder))
                }
                snackbar.showSnackbar(lines.joinToString("\n"), duration = androidx.compose.material3.SnackbarDuration.Long, withDismissAction = true)
            }.onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }
    if (locked != null) {
        FitDialog(
            onDismissRequest = { password = ""; wrong = false; onLockedDone() },
            title = { Text(stringResource(R.string.backup_full_unlock_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_full_unlock_body))
                    PasswordField(password, { password = it; wrong = false }, stringResource(R.string.backup_full_password))
                    if (wrong) Text(stringResource(R.string.backup_full_wrong_password), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                MainButton(enabled = password.isNotEmpty() && !opening, onClick = {
                    val pw = password.toCharArray()
                    password = ""
                    opening = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching {
                                val opened = locked.contents(pw)
                                val web = opened.secrets.web
                                // Nothing is sent to the connectors before the person confirms: the web services are named as the file has them.
                                val webHere = if (web?.platform == EncryptedBackup.WEB_BRIDGE) FullBackup.webServices(web) else emptyList()
                                AppTasks.Encrypted(
                                    opened.snapshot, opened.channels, opened.secrets,
                                    EncryptedBackup.conflicts(ctx.env, opened.secrets, EncryptedBackup.WEB_BRIDGE).map { FullBackup.signInName(ctx, it) } + webHere,
                                )
                            }.also { pw.fill('\u0000') }
                        }
                        opening = false
                        r.onSuccess { full = it; wrong = false; onLockedDone() }
                            .onFailure { e ->
                                if (e is EncryptedBackup.WrongPassword) wrong = true
                                else { onLockedDone(); snackbar.showSnackbar(unreadable(ctx, e), duration = androidx.compose.material3.SnackbarDuration.Long) }
                            }
                    }
                }) { Text(stringResource(R.string.backup_full_unlock)) }
            },
            dismissButton = { QuietButton(onClick = { password = ""; wrong = false; onLockedDone() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    full?.let { f ->
        val s = ConfigBackup.summary(f.snapshot)
        var replacesDevice by remember(f) { mutableStateOf(false) }
        var replaceSignIns by remember(f) { mutableStateOf(false) }
        val webCount = f.secrets.web?.accounts?.size ?: 0
        SheetDialog(
            onDismissRequest = { full = null },
            title = { Text(stringResource(R.string.backup_config_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_full_confirm_body, s.syncs, s.chosen, s.files, s.writtenBy.ifBlank { "Trackhop" }))
                    Text(stringResource(R.string.backup_confirm_settings))
                    Text(stringResource(R.string.backup_full_contents, f.secrets.count, webCount))
                    Text(stringResource(R.string.backup_full_adds))
                    if (f.channels.isNotEmpty()) Text(androidx.compose.ui.res.pluralStringResource(R.plurals.backup_config_channels, f.channels.size, f.channels.size))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replacesDevice, onCheckedChange = { replacesDevice = it })
                        Text(stringResource(R.string.backup_full_replaces_device), modifier = Modifier.weight(1f))
                    }
                    Text(stringResource(R.string.backup_full_replaces_device_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (f.conflicts.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replaceSignIns, onCheckedChange = { replaceSignIns = it })
                        Text(stringResource(R.string.backup_full_replace_signins, f.conflicts.joinToString(", ")), modifier = Modifier.weight(1f))
                    }
                    Text(stringResource(R.string.backup_full_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                MainButton(onClick = {
                    full = null
                    // As the plain file's: in the app's own scope, whatever becomes of this screen.
                    AppTasks.restoreEncrypted(ctx, f, replacesDevice, replaceSignIns)
                }) { Text(stringResource(R.string.backup_config_restore_action)) }
            },
            dismissButton = { QuietButton(onClick = { full = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The set-up as a .trackhop file at [uri] (with the notification channels, never their secrets); false when it could not be written. Off the main thread. */
internal fun saveConfigBackup(ctx: android.content.Context, uri: android.net.Uri, history: Boolean = false): Boolean = runCatching {
    com.xlollx.songport.data.DocumentWrite.to(ctx, uri) { ConfigBackup.write(ctx.env, it, "Trackhop ${BuildConfig.VERSION_NAME} (Android)", history, deviceName = android.os.Build.MODEL.orEmpty(), language = AppLocale.current(ctx)) }
}.isSuccess
