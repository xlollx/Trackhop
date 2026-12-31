package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.plugins.AppPlugins
import com.xlollx.songport.community.Community
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.InstalledPlugin
import com.xlollx.songport.plugins.PluginAuth
import com.xlollx.songport.plugins.PluginCatalog
import com.xlollx.songport.plugins.PluginChange
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginManifest
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.plugins.RegistryProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tools › Web plugins: the web plugins installed here (on/off, what each may do, remove), adding
 * one from the plugin list or by its address, with the consent sheet in between. A web plugin is
 * data only: Trackhop reads its answers and never runs its code.
 *
 * The store builds show their own list only (official web plugins listed for them).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { AppPlugins.store(ctx) }
    val catalog = remember { AppPlugins.catalog(ctx) }
    val installer = remember { AppPlugins.installer() }
    var version by remember { mutableIntStateOf(0) }
    // Trackhop Community, built in, has a section of its own.
    val installed = remember(version) { store.all().filter { it.id != Community.ID } }
    var snapshot by remember { mutableStateOf(PluginCatalog.Snapshot(emptyList(), null, null)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var address by rememberSaveable { mutableStateOf("") }
    var consent by remember { mutableStateOf<PluginInstaller.Candidate?>(null) }
    var needsAddress by remember { mutableStateOf<PluginInstaller.Candidate?>(null) }
    var details by remember { mutableStateOf<String?>(null) }

    fun refresh(force: Boolean) = scope.launch {
        busy = true
        if (!force) snapshot = withContext(Dispatchers.IO) { catalog.cached() }
        snapshot = withContext(Dispatchers.IO) { AppPlugins.refreshList(ctx, force, catalog) }
        version++
        busy = false
    }
    LaunchedEffect(Unit) { refresh(false) }
    // Why something was refused is at the top: seen from wherever the page was.
    val scroll = rememberScrollState()
    LaunchedEffect(message) { if (message != null) scroll.animateScrollTo(0) }

    // Changes to what is installed: off the main thread, then the list is read again.
    fun change(block: () -> Unit) = scope.launch {
        withContext(Dispatchers.IO) { runCatching(block); com.xlollx.songport.sync.Scheduler.applyPluginList(ctx) }
        version++
    }

    fun handle(found: PluginInstaller.Found) {
        when (found) {
            is PluginInstaller.Found.Web -> if (found.candidate.needsAddress) needsAddress = found.candidate else consent = found.candidate
            is PluginInstaller.Found.Refused -> message = refusalText(ctx, found)
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(R.string.plugins24_title)) },
                        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                        actions = { IconButton(onClick = { refresh(true) }, enabled = !busy) { Icon(Icons.Filled.Refresh, stringResource(R.string.plugins24_refresh)) } },
                    )
                },
            ) { padding ->
                Column(
                    Modifier.padding(padding).fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    CommunitySection(version, offered = remember(snapshot) { installer.community(snapshot) != null }, onAdd = { consent = installer.community(snapshot) }) { version++ }
                    // What a backup brought: which were in use there, each with the sheet that turns it on.
                    val fromBackup = installed.filter { it.restored && it.wasOn && AppPlugins.policy.allows(it) }
                    if (fromBackup.isNotEmpty()) PrefSection(stringResource(R.string.plugins24_backup_title), accent = JobColor.PINK, description = stringResource(R.string.plugins24_backup_desc)) {
                        fromBackup.forEach { p ->
                            PrefRow(Icons.Filled.Extension, p.parsed?.name ?: p.id, statusOf(ctx, p), enabled = !p.delisted) { installer.fromBackup(p.id, snapshot, store)?.let(::handle) }
                        }
                    }
                    if (installed.isNotEmpty()) PrefSection(stringResource(R.string.plugins24_installed), accent = JobColor.PINK) {
                        installed.forEach { p ->
                            val m = p.parsed ?: return@forEach
                            val usable = !p.delisted && AppPlugins.policy.allows(p)
                            PrefSwitch(Icons.Filled.Extension, m.name, statusOf(ctx, p), checked = p.enabled && usable, enabled = usable) { on ->
                                // One of a backup comes on through its sheet, never by the switch alone.
                                if (on && p.restored) installer.fromBackup(p.id, snapshot, store)?.let(::handle) else change { store.setEnabled(p.id, on) }
                            }
                            PrefRow(null, stringResource(R.string.plugins24_manage)) { details = p.id }
                        }
                    }
                    PrefSection(stringResource(R.string.plugins24_add_address), description = stringResource(R.string.plugins24_add_address_desc)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                address, { address = it; message = null }, singleLine = true, modifier = Modifier.weight(1f),
                                label = { Text(stringResource(R.string.plugins24_address_hint)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            )
                            Button(onClick = {
                                val s = snapshot
                                message = null
                                scope.launch { busy = true; handle(installer.find(address, s, catalog, store)); busy = false }
                            }, enabled = address.isNotBlank() && !busy) { Text(stringResource(R.string.plugins24_add)) }
                        }
                    }
                    val s = snapshot
                    // One already here is above, with its switch: only what can still be added stays in the list.
                    val more = s.entries.filter { e -> installed.none { it.id == e.id } }
                    if (more.isNotEmpty() || s.entries.isEmpty()) PrefSection(
                        stringResource(R.string.plugins24_catalog), accent = JobColor.PINK,
                        footer = when {
                            s.entries.isEmpty() && !busy -> stringResource(
                                when (s.problem?.emptyText) {
                                    "plugins26_list_unreachable" -> R.string.plugins26_list_unreachable
                                    "plugins26_list_refused" -> R.string.plugins26_list_refused
                                    else -> R.string.plugins24_catalog_empty
                                },
                            )
                            s.problem == RegistryProblem.STALE -> stringResource(R.string.plugins24_catalog_old)
                            s.problem != null && s.entries.isNotEmpty() -> stringResource(R.string.plugins24_catalog_offline)
                            else -> null
                        },
                    ) {
                        more.forEach { e ->
                            PluginCatalogRow(e) { handle(installer.fromCatalog(e)) }
                        }
                    }
                }
            }
        }
    }

    needsAddress?.let { c ->
        var typed by rememberSaveable { mutableStateOf("") }
        SheetDialog(
            onDismissRequest = { needsAddress = null }, changed = typed.isNotBlank(),
            title = { Text(c.manifest.name) },
            intro = stringResource(R.string.plugins24_server_desc),
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        typed, { typed = it }, singleLine = true, label = { Text(stringResource(R.string.plugins24_server_address)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
            },
            confirmButton = {
                MainButton(onClick = {
                    scope.launch { needsAddress = null; busy = true; handle(installer.withAddress(c, typed)); busy = false }
                }, enabled = typed.isNotBlank()) { Text(stringResource(R.string.plugins24_continue)) }
            },
            dismissButton = { QuietButton(onClick = { needsAddress = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    consent?.takeIf { it.manifest.id == Community.ID }?.let { c ->
        CommunityConsent(onDismiss = { consent = null }) {
            consent = null
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { store.install(c, setOf(Capability.REPORT)) }.onSuccess { AppPlugins.community(ctx).refreshStatus() }
                    com.xlollx.songport.sync.Scheduler.applyPluginList(ctx)
                }
                address = ""; message = null; version++
                communityChanged()
            }
        }
    }

    consent?.takeIf { it.manifest.id != Community.ID }?.let { c ->
        ConsentDialog(c, onDismiss = { consent = null }) { granted, key ->
            scope.launch {
                val done = withContext(Dispatchers.IO) { runCatching { store.install(c, granted, key) }.isSuccess.also { com.xlollx.songport.sync.Scheduler.applyPluginList(ctx) } }
                if (done) { consent = null; address = ""; message = null } else { consent = null; message = ctx.getString(R.string.plugins24_err_install) }
                version++
            }
        }
    }

    details?.let { id ->
        val p = installed.firstOrNull { it.id == id }
        val m = p?.parsed
        if (p == null || m == null) { details = null; return@let }
        var removeAsked by remember { mutableStateOf(false) }
        SheetDialog(
            onDismissRequest = { details = null },
            title = { Text(m.name) }, intro = m.description,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.plugins24_consent_from, hostOf(p.base)), style = MaterialTheme.typography.bodySmall)
                    if (!p.listed) Text(stringResource(R.string.plugins24_unchecked), style = MaterialTheme.typography.bodySmall)
                    p.pendingParsed?.let { next ->
                        Text(stringResource(R.string.plugins24_update_pending, next.version.toString()), color = MaterialTheme.colorScheme.primary)
                        p.changes.forEach { Text(changeText(ctx, it, next.notice), style = MaterialTheme.typography.bodyMedium) }
                        if (store.hasKey(id) && p.changes.any { it.what == PluginChange.What.ADDRESS }) Text(stringResource(R.string.plugins24_change_key_again), style = MaterialTheme.typography.bodySmall)
                        // The one shown: a newer one that came meanwhile is refused, and shown when this opens again.
                        TextButton(onClick = { details = null; change { store.approve(id, p.pendingId) } }) { Text(stringResource(R.string.plugins24_approve)) }
                    }
                    // Its key again, after an update that moved it or a backup without keys.
                    (m.auth as? PluginAuth.Key)?.takeIf { store.keyMissing(p) }?.let { auth ->
                        var key by remember { mutableStateOf("") }
                        OutlinedTextField(
                            key, { key = it }, singleLine = true, label = { Text(stringResource(R.string.plugins24_key_label, auth.label)) },
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                        TextButton(onClick = { change { store.setKey(id, key) } }, enabled = PluginStore.validKey(key)) { Text(stringResource(R.string.plugins24_key_save)) }
                    }
                    m.capabilities.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(c.key in p.granted, { on ->
                                val now = p.grantedCapabilities().toMutableSet().apply { if (on) add(c) else remove(c) }
                                change { store.setGranted(id, now) }
                            })
                            Text(capabilityText(ctx, c, m), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (removeAsked) Text(stringResource(R.string.plugins24_remove_confirm, m.name), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { MainButton(onClick = { details = null }) { Text(stringResource(R.string.plugins24_done)) } },
            dismissButton = {
                QuietButton(danger = true, onClick = {
                    if (!removeAsked) removeAsked = true else { details = null; change { store.remove(id) } }
                }) { Text(stringResource(R.string.plugins24_remove)) }
            },
        )
    }
}

/** A plugin of the list that is not here yet: what it says it does, and whether it needs a newer app or is unofficial. */
@Composable
private fun PluginCatalogRow(e: PluginCatalog.Entry, onClick: () -> Unit) {
    val m = e.manifest
    val badge = when {
        e.needs != null -> stringResource(R.string.plugins24_needs_newer, e.needs.toString())
        !m.official -> stringResource(R.string.plugins24_note_badge)
        else -> null
    }
    PrefRow(Icons.Filled.Extension, m.name, listOfNotNull(m.description, badge).joinToString(" · "), onClick = onClick)
}

/** The consent sheet: who answers, what the plugin may do (each one allowed by the user), its key if it needs one. */
@Composable
private fun ConsentDialog(c: PluginInstaller.Candidate, onDismiss: () -> Unit, onAllow: (Set<Capability>, String?) -> Unit) {
    val ctx = LocalContext.current
    val m = c.manifest
    // Reading is ticked to start with (of a backup: what was allowed there); changing the user's playlists only when the user ticks it.
    var granted by remember { mutableStateOf(c.ticked) }
    var key by remember { mutableStateOf("") }
    val auth = m.auth as? PluginAuth.Key
    SheetDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plugins24_consent_title, m.name)) }, intro = m.description, changed = key.isNotBlank(),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.plugins24_consent_by, m.author, m.version.toString()), style = MaterialTheme.typography.bodySmall)
                c.host?.let { Text(stringResource(R.string.plugins24_consent_from, it), style = MaterialTheme.typography.bodySmall) }
                if (!c.listed) Text(stringResource(R.string.plugins24_unchecked), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (!m.official) m.notice?.let { Text(stringResource(R.string.plugins24_note_badge) + ": " + it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                m.capabilities.forEach { cap ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(cap in granted, { on -> granted = if (on) granted + cap else granted - cap })
                        Text(capabilityText(ctx, cap, m), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (auth != null) {
                    OutlinedTextField(
                        key, { key = it }, singleLine = true, label = { Text(stringResource(R.string.plugins24_key_label, auth.label)) },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    if (c.keyKept) Text(stringResource(R.string.plugins24_key_kept), style = MaterialTheme.typography.bodySmall)
                    auth.help?.let { help -> TextButton(onClick = { openUrl(ctx, help) }) { Text(stringResource(R.string.plugins24_key_help)) } }
                }
            }
        },
        confirmButton = {
            MainButton(onClick = { onAllow(granted, key.takeIf { auth != null && it.isNotBlank() }) }, enabled = granted.isNotEmpty() && (auth == null || PluginStore.validKey(key) || c.keyKept && key.isBlank())) {
                Text(stringResource(R.string.plugins24_allow))
            }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun hostOf(base: String): String = base.substringAfter("://").substringBefore('/')

private fun capabilityText(ctx: android.content.Context, c: Capability, m: PluginManifest): String = when (c) {
    Capability.PLAYLISTS -> ctx.getString(R.string.plugins24_cap_playlists)
    Capability.LINKS -> ctx.getString(R.string.plugins24_cap_links, m.linkSites.joinToString(", "))
    Capability.SEARCH -> ctx.getString(R.string.plugins24_cap_search)
    Capability.WRITE -> ctx.getString(R.string.plugins24_cap_write)
    Capability.REPORT -> ctx.getString(R.string.community_can_1)
}

/** One thing an update changes, the old and the new. */
private fun changeText(ctx: android.content.Context, c: PluginChange, notice: String?): String = when (c.what) {
    PluginChange.What.ADDRESS -> ctx.getString(R.string.plugins24_change_address, c.from, c.to)
    PluginChange.What.KEY -> ctx.getString(R.string.plugins24_change_key, c.from.ifEmpty { "–" }, c.to.ifEmpty { "–" })
    PluginChange.What.LINKS -> ctx.getString(R.string.plugins24_change_links, c.to)
    PluginChange.What.UNOFFICIAL -> ctx.getString(R.string.plugins24_note_badge) + ": " + notice.orEmpty()
}

private fun statusOf(ctx: android.content.Context, p: InstalledPlugin): String = listOfNotNull(
    hostOf(p.base),
    when {
        p.unconfirmed -> ctx.getString(R.string.plugins24_unconfirmed)
        p.delisted -> ctx.getString(R.string.plugins24_delisted)
        !AppPlugins.policy.allows(p) -> ctx.getString(R.string.plugins24_not_used)
        p.restored -> ctx.getString(R.string.plugins24_from_backup)
        else -> null
    },
    ctx.getString(R.string.plugins24_update_waiting).takeIf { p.pending != null },
    ctx.getString(R.string.plugins24_key_missing).takeIf { AppPlugins.store(ctx).keyMissing(p) },
    ctx.getString(R.string.plugins24_paused).takeIf { AppPlugins.web(ctx).pausedUntil(p.id) > 0 },
).joinToString(" · ")

/** A refusal in the user's words. */
private fun refusalText(ctx: android.content.Context, r: PluginInstaller.Found.Refused): String = when (r.reason) {
    PluginInstaller.Reason.NOT_AN_ADDRESS -> ctx.getString(R.string.plugins24_err_address)
    PluginInstaller.Reason.NOT_LISTED -> ctx.getString(R.string.plugins24_err_not_listed)
    PluginInstaller.Reason.NOT_A_PLUGIN -> ctx.getString(R.string.plugins24_err_not_plugin)
    PluginInstaller.Reason.INVALID -> ctx.getString(R.string.plugins24_err_invalid, r.detail.orEmpty())
    PluginInstaller.Reason.OTHER_PLATFORM -> ctx.getString(R.string.plugins24_err_platform)
    PluginInstaller.Reason.NEEDS_NEWER_APP -> if (r.detail == null) ctx.getString(R.string.plugins24_err_newer) else ctx.getString(R.string.plugins24_needs_newer, r.detail)
    PluginInstaller.Reason.WRONG_ADDRESS -> ctx.getString(R.string.plugins24_err_wrong_address)
    PluginInstaller.Reason.TAKEN -> ctx.getString(R.string.plugins24_err_taken)
    PluginInstaller.Reason.RESERVED -> ctx.getString(R.string.plugins24_err_reserved)
    PluginInstaller.Reason.OLD_LIST -> ctx.getString(R.string.plugins24_err_old_list)
    PluginInstaller.Reason.UNREACHABLE -> ctx.getString(R.string.plugins24_err_unreachable, r.detail.orEmpty())
}
