package com.xlollx.songport.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.net.json
import com.xlollx.songport.sync.BulkEdit
import com.xlollx.songport.sync.ProfileChanges
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
import com.xlollx.songport.sync.Timing

/*
 * Profiles for syncs (sync/SyncProfiles): their library (Settings › Schedules and profiles), the editor of
 * one, the sheet that gives one to the selected syncs, and the choice in a new sync's options. Giving one is
 * a copy; whatever lets a sync remove songs is said in words and has a tick of its own, off to begin with.
 */

/** A profile being written, across a rotation. */
private val ProfileSaver = Saver<SyncProfile, String>(
    save = { json.encodeToString(SyncProfile.serializer(), it) },
    restore = { runCatching { json.decodeFromString(SyncProfile.serializer(), it) }.getOrNull() },
)

/** For the UI tests: a profile in a list, and the tick that lets syncs remove songs. */
const val PROFILE_ROW_TAG = "profile-row"
const val PROFILE_REMOVALS_TAG = "profile-removals"

@Composable
private fun onOff(v: Boolean) = stringResource(if (v) R.string.bulk_on else R.string.bulk_off)

@Composable
private fun filterName(m: FilterMode) = stringResource(when (m) { FilterMode.FOLLOW -> R.string.filter_follow; FilterMode.ON -> R.string.filter_always; FilterMode.OFF -> R.string.filter_never })

@Composable
private fun changesName(c: ProfileChanges) = stringResource(when (c) { ProfileChanges.ADD -> R.string.bulk_add_only; ProfileChanges.MIRROR -> R.string.editor_mirror; ProfileChanges.ARCHIVE -> R.string.editor_changes_archive })

@Composable
private fun ratingsName(r: BulkEdit.Ratings) = stringResource(when (r) { BulkEdit.Ratings.OFF -> R.string.bulk_off; BulkEdit.Ratings.OWN -> R.string.bulk_ratings_own; BulkEdit.Ratings.ALL -> R.string.editor_copy_computed_ratings })

/** The name of a part, as the sync editor calls that option. */
@Composable
private fun partName(part: SyncProfiles.Part): String = stringResource(when (part) {
    SyncProfiles.Part.TIMING -> R.string.bulk_schedule
    SyncProfiles.Part.WIFI -> R.string.editor_wifi_only
    SyncProfiles.Part.CHANGES -> R.string.bulk_removals
    SyncProfiles.Part.RENEWS -> R.string.prof_renews
    SyncProfiles.Part.ORDER -> R.string.editor_keep_order
    SyncProfiles.Part.MATCHING -> R.string.policy_title
    SyncProfiles.Part.BLOCKLIST -> R.string.filter_blocklist
    SyncProfiles.Part.AI -> R.string.filter_ai
    SyncProfiles.Part.COVER -> R.string.editor_copy_cover
    SyncProfiles.Part.RATINGS -> R.string.editor_copy_ratings
})

/** Why a sync keeps its own for a part. */
@Composable
private fun whyName(why: SyncProfiles.Why): String = stringResource(when (why) {
    SyncProfiles.Why.MULTI -> R.string.prof_why_multi
    SyncProfiles.Why.RADIO -> R.string.prof_why_radio
    SyncProfiles.Why.TWO_WAY -> R.string.prof_why_two_way
    SyncProfiles.Why.ARCHIVE -> R.string.prof_why_archive
    SyncProfiles.Why.NO_MIRROR -> R.string.prof_why_no_mirror
    SyncProfiles.Why.ORDER -> R.string.prof_why_order
    SyncProfiles.Why.COVER -> R.string.prof_why_cover
    SyncProfiles.Why.STARS -> R.string.prof_why_stars
})

/** What [p] has for a part: "Daily at 07:30", "Mirror removals", "Strict, Prefer explicit". */
@Composable
private fun partValue(data: StoreData, p: SyncProfile, part: SyncProfiles.Part): String = when (part) {
    SyncProfiles.Part.TIMING -> SyncProfiles.schedule(data, p)?.let { s -> if (s.name.isBlank()) scheduleSummary(s) else s.name + " (" + scheduleSummary(s) + ")" }
        ?: SyncProfiles.timing(data, p)!!.let { t -> timingLabel(remember(t) { Timing.apply(SyncJob("", "", com.xlollx.songport.model.PlaylistRef(""), com.xlollx.songport.model.PlaylistRef("")), t.everyMinutes, t.at, t.days) }) }
    SyncProfiles.Part.WIFI -> onOff(p.wifiOnly == true)
    SyncProfiles.Part.CHANGES -> changesName(p.changes!!)
    SyncProfiles.Part.RENEWS -> onOff(p.renews == true)
    SyncProfiles.Part.ORDER -> onOff(p.keepOrder == true)
    SyncProfiles.Part.MATCHING -> buildList {
        p.strictness?.let { add(stringResource(if (it < 0) R.string.policy_loose else if (it > 0) R.string.policy_strict else R.string.policy_normal)) }
        p.explicit?.let {
            add(stringResource(R.string.policy_explicit) + ": " + stringResource(if (it > 0) R.string.policy_explicit_yes else if (it < 0) R.string.policy_explicit_clean else R.string.policy_explicit_any))
            if (p.explicitOnly) add(stringResource(R.string.policy_explicit_only))
        }
        p.sameAlbum?.let { add(stringResource(R.string.policy_same_album) + ": " + onOff(it)) }
        p.studioOnly?.let { add(stringResource(R.string.policy_studio) + ": " + onOff(it)) }
        p.artistsMayDiffer?.let { add(stringResource(R.string.policy_artists_differ) + ": " + onOff(it)) }
    }.joinToString(", ")
    SyncProfiles.Part.BLOCKLIST -> filterName(p.blocklist!!)
    SyncProfiles.Part.AI -> filterName(p.aiFilter!!)
    SyncProfiles.Part.COVER -> onOff(p.copyCover == true)
    SyncProfiles.Part.RATINGS -> ratingsName(p.ratings!!)
}

/** A profile in a list: its name and, in one or two lines, what it holds. With [selected] it is one choice of several. */
@Composable
fun ProfileRow(data: StoreData, p: SyncProfile, selected: Boolean? = null, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.medium,
        color = if (selected == true) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected == true) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().testTag(PROFILE_ROW_TAG).then(if (selected != null) Modifier.semantics { this.selected = selected; role = Role.RadioButton } else Modifier),
    ) {
        Row(Modifier.padding(start = if (selected != null) 4.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val parts = SyncProfiles.parts(p)
                val shown = parts.take(3).map { partName(it) + ": " + partValue(data, p, it) }
                Text(
                    shown.joinToString(" · ") + if (parts.size > shown.size) " · " + stringResource(R.string.prof_more, parts.size - shown.size) else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (p.removes) Text(stringResource(R.string.prof_can_remove), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** The library's and the sheet's "new profile". */
private const val NEW = "+"

/** Settings › Sync profiles, and "Manage" where one is chosen: every profile; a tap edits it, and changes no sync. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncProfilesDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val data by Store.get(ctx).state.collectAsState()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(R.string.prof_title)) },
                        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                    )
                },
            ) { padding ->
                Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.prof_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (data.settings.syncProfiles.isEmpty()) Text(stringResource(R.string.prof_empty), style = MaterialTheme.typography.bodyMedium)
                    data.settings.syncProfiles.forEach { p -> ProfileRow(data, p) { editing = p.id } }
                    OutlinedButton(onClick = { editing = NEW }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("profile_new")) {
                        Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.prof_new))
                    }
                }
            }
        }
    }
    editing?.let { id ->
        val p = SyncProfiles.find(data, id)
        if (p == null && id != NEW) editing = null else ProfileEditorDialog(p, onClose = { editing = null })
    }
}

/** One option of a profile: "Leave as is" (null) or a value. The tags are [tag]_leave and [tag]_<n>. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : Any> Option(label: String, value: T?, choices: List<Pair<T, String>>, tag: String, desc: String? = null, onPick: (T?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = value == null, onClick = { onPick(null) }, label = { Text(stringResource(R.string.bulk_leave)) }, modifier = Modifier.testTag("${tag}_leave"))
            choices.forEachIndexed { i, (v, name) -> FilterChip(selected = value == v, onClick = { onPick(v) }, label = { Text(name) }, modifier = Modifier.testTag("${tag}_$i")) }
        }
        if (desc != null) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OnOff(label: String, value: Boolean?, tag: String, desc: String? = null, onPick: (Boolean?) -> Unit) =
    Option(label, value, listOf(true to stringResource(R.string.bulk_on), false to stringResource(R.string.bulk_off)), tag, desc, onPick)

/** A part of the editor, folded as the sync's own are: its name and how many of its options are set. */
@Composable
private fun Fold(title: String, set: Int, tag: String, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }.testTag(tag)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (set > 0) Text(stringResource(R.string.prof_n_set, set), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) content()
    }
}

/**
 * A profile being made ([profile] null; [start]: the options of the sync it is made from) or edited. Every option starts at
 * "Leave as is", which leaves it out of the profile. Saving changes the profile alone, never a sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorDialog(profile: SyncProfile?, onClose: () -> Unit, start: SyncProfile? = null, onSaved: (SyncProfile) -> Unit = {}) {
    val ctx = LocalContext.current
    val data by Store.get(ctx).state.collectAsState()
    val from = rememberSaveable(saver = ProfileSaver) { profile ?: start ?: SyncProfile(SyncProfiles.newId()) }
    var p by rememberSaveable(stateSaver = ProfileSaver) { mutableStateOf(from) }
    // Which of "Saved schedules | Set by hand" is shown, and whether the profile says when at all: a saved schedule may still have to be picked.
    var timed by rememberSaveable { mutableStateOf(from.everyMinutes != null) }
    var saved by rememberSaveable { mutableStateOf(from.scheduleId != null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val made = SyncProfiles.clean(p)
    val taken = SyncProfiles.taken(data, made)
    val leave = rememberDiscardGuard(p != from || profile == null && start != null, onClose = onClose)
    fun save() { if (ManyChange.applyOrSay(ctx) { SyncProfiles.save(it, made) }) { onSaved(made); onClose() } }
    Dialog(onDismissRequest = leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(if (profile == null) R.string.prof_new else R.string.prof_edit)) },
                        navigationIcon = { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                        actions = { if (profile != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.prof_delete)) } },
                    )
                },
                bottomBar = {
                    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = leave, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cancel)) }
                            Button(onClick = { save() }, enabled = SyncProfiles.valid(made) && !taken, modifier = Modifier.weight(1f).height(52.dp).testTag("profile_save")) {
                                Text(stringResource(R.string.save), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                },
            ) { padding ->
                Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedTextField(
                        value = p.name, onValueChange = { p = p.copy(name = it.take(SyncProfiles.MAX_NAME)) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("profile_name"),
                        label = { Text(stringResource(R.string.prof_name)) }, isError = taken,
                        supportingText = if (taken) ({ Text(stringResource(R.string.prof_name_taken)) }) else null,
                    )
                    Text(stringResource(R.string.prof_editor_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    Option(stringResource(R.string.bulk_schedule), true.takeIf { timed }, listOf(true to stringResource(R.string.prof_set)), "profile_timing") { on ->
                        timed = on == true
                        p = if (timed) p.copy(everyMinutes = 1440, at = "09:00", days = emptyList()) else p.copy(everyMinutes = null, at = null, days = emptyList(), scheduleId = null)
                    }
                    if (timed) SchedulePicker(
                        p.scheduleId, saved, jobId = "", hand = Schedules.spec(p.everyMinutes ?: 1440, p.at, p.days),
                        onTab = { saved = it; if (!it) p = p.copy(scheduleId = null) },
                        onPick = { id -> Schedules.find(Store.get(ctx).data, id)?.let { s -> p = p.copy(scheduleId = s.id, everyMinutes = s.everyMinutes, at = s.at, days = s.days) } },
                        onDetach = { t -> saved = false; p = p.copy(scheduleId = null, everyMinutes = t.everyMinutes, at = t.at, days = t.days) },
                    ) {
                        TimingPicker(p.everyMinutes ?: 1440, p.at ?: "09:00", p.days.joinToString(","),
                            onEvery = { p = p.copy(everyMinutes = it, at = p.at ?: "09:00") }, onAt = { p = p.copy(at = it) },
                            onDays = { d -> p = p.copy(days = d.split(",").mapNotNull { it.trim().toIntOrNull() }, at = p.at ?: "09:00") })
                    }
                    OnOff(stringResource(R.string.editor_wifi_only), p.wifiOnly, "profile_wifi") { p = p.copy(wifiOnly = it) }
                    Option(
                        stringResource(R.string.bulk_removals), p.changes, ProfileChanges.entries.map { it to changesName(it) }, "profile_changes",
                        desc = when (p.changes) {
                            null -> null
                            ProfileChanges.ADD -> stringResource(R.string.bulk_add_only_desc)
                            ProfileChanges.MIRROR -> stringResource(R.string.editor_mirror_desc) + " " + stringResource(R.string.prof_removes_later)
                            ProfileChanges.ARCHIVE -> stringResource(R.string.editor_archive_desc)
                        },
                    ) { p = p.copy(changes = it) }
                    if (p.changes == null || p.changes == ProfileChanges.MIRROR) OnOff(stringResource(R.string.prof_renews), p.renews, "profile_renews", stringResource(R.string.editor_follows_desc)) { p = p.copy(renews = it) }
                    if (p.changes != ProfileChanges.ARCHIVE) OnOff(stringResource(R.string.editor_keep_order), p.keepOrder, "profile_order") { p = p.copy(keepOrder = it) }

                    Fold(stringResource(R.string.policy_title), p.matchingSet, "profile_fold_matching") {
                        Option(stringResource(R.string.policy_strictness), p.strictness, listOf(-1 to stringResource(R.string.policy_loose), 0 to stringResource(R.string.policy_normal), 1 to stringResource(R.string.policy_strict)), "profile_strictness") { p = p.copy(strictness = it) }
                        Option(stringResource(R.string.policy_explicit), p.explicit, listOf(0 to stringResource(R.string.policy_explicit_any), 1 to stringResource(R.string.policy_explicit_yes), -1 to stringResource(R.string.policy_explicit_clean)), "profile_explicit") { p = p.copy(explicit = it) }
                        if ((p.explicit ?: 0) != 0) SwitchRow(stringResource(R.string.policy_explicit_only), stringResource(R.string.policy_explicit_only_desc), p.explicitOnly) { p = p.copy(explicitOnly = it) }
                        OnOff(stringResource(R.string.policy_same_album), p.sameAlbum, "profile_album") { p = p.copy(sameAlbum = it) }
                        OnOff(stringResource(R.string.policy_studio), p.studioOnly, "profile_studio") { p = p.copy(studioOnly = it) }
                        OnOff(stringResource(R.string.policy_artists_differ), p.artistsMayDiffer, "profile_artists") { p = p.copy(artistsMayDiffer = it) }
                    }

                    Fold(stringResource(R.string.filters_title), p.filtersSet, "profile_fold_filters") {
                        val filters = FilterMode.entries.map { it to filterName(it) }
                        Option(stringResource(R.string.filter_blocklist), p.blocklist, filters, "profile_blocklist") { p = p.copy(blocklist = it) }
                        Option(stringResource(R.string.filter_ai), p.aiFilter, filters, "profile_ai") { p = p.copy(aiFilter = it) }
                    }

                    Fold(stringResource(R.string.prof_where_taken), p.targetSet, "profile_fold_target") {
                        OnOff(stringResource(R.string.editor_copy_cover), p.copyCover, "profile_cover") { p = p.copy(copyCover = it) }
                        Option(stringResource(R.string.editor_copy_ratings), p.ratings, BulkEdit.Ratings.entries.map { it to ratingsName(it) }, "profile_ratings", stringResource(R.string.bulk_ratings_skipped)) { p = p.copy(ratings = it) }
                    }
                }
            }
        }
    }
    if (confirmDelete && profile != null) FitDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.sched_delete_title, profile.name)) },
        text = { Text(stringResource(R.string.prof_delete_keep)) },
        confirmButton = {
            MainButton(danger = true, onClick = {
                confirmDelete = false
                if (ManyChange.applyOrSay(ctx) { SyncProfiles.delete(it, profile.id) }) onClose()
            }) { Text(stringResource(R.string.prof_delete)) }
        },
        dismissButton = { QuietButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The names of [jobs], five at most: "Road songs, Rainy evening and 3 more". */
@Composable
internal fun syncNames(jobs: List<SyncJob>): String {
    val shown = jobs.take(5).joinToString(", ") { it.name.ifBlank { it.source.playlistName } }
    return if (jobs.size > 5) shown + " " + stringResource(R.string.prof_more, jobs.size - 5) else shown
}

/**
 * What lets syncs remove songs, by the syncs' names, and the tick without which it is not done. Shown only
 * when there is something to say yes to.
 */
@Composable
private fun RemovalsAsk(plan: SyncProfiles.Plan, yes: Boolean, onYes: (Boolean) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val ink = MaterialTheme.colorScheme.onErrorContainer
            plan.startRemoving.takeIf { it.isNotEmpty() }?.let { s ->
                Text(pluralStringResource(R.plurals.prof_start_removing, s.size, s.size, syncNames(s)), style = MaterialTheme.typography.bodyMedium, color = ink)
            }
            plan.removeFreely.takeIf { it.isNotEmpty() }?.let { s ->
                Text(pluralStringResource(R.plurals.prof_remove_freely, s.size, s.size, syncNames(s)), style = MaterialTheme.typography.bodyMedium, color = ink)
            }
            RemovalsTick(yes, onYes)
            if (!yes) Text(stringResource(R.string.prof_without_yes), style = MaterialTheme.typography.bodySmall, color = ink)
        }
    }
}

@Composable
private fun RemovalsTick(yes: Boolean, onYes: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = yes, role = Role.Checkbox, onValueChange = onYes).testTag(PROFILE_REMOVALS_TAG),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Checkbox(checked = yes, onCheckedChange = null)
    Text(stringResource(R.string.prof_removals_yes), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
}

/**
 * A profile for the selected syncs [jobs]: which one, then what it changes on how many of them, worked out before anything is
 * saved. [onApply] gets the profile and the yes to the removals. With one sync selected its options can be saved as a profile.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileSheet(data: StoreData, jobs: List<SyncJob>, onDismiss: () -> Unit, onApply: (SyncProfile, Boolean) -> Unit) {
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    var yes by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var making by rememberSaveable { mutableStateOf(false) }
    val p = SyncProfiles.find(data, id)
    val plan = remember(data, jobs, p, yes) { p?.let { SyncProfiles.plan(data, jobs.mapTo(HashSet()) { j -> j.id }, it, yes, java.time.LocalDate.now().dayOfWeek.value) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetHead(stringResource(R.string.prof_apply), jobs.size)
            if (data.settings.syncProfiles.isEmpty()) Text(stringResource(R.string.prof_empty), style = MaterialTheme.typography.bodyMedium)
            data.settings.syncProfiles.forEach { q -> ProfileRow(data, q, selected = q.id == id) { if (id != q.id) { id = q.id; yes = false } } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (jobs.size == 1) TextButton(onClick = { making = true }, modifier = Modifier.testTag("profile_from_sync")) { Text(stringResource(R.string.prof_from_sync)) }
                TextButton(onClick = { manage = true }) { Text(stringResource(R.string.sched_manage)) }
            }
            if (p != null && plan != null) {
                Text(stringResource(R.string.prof_what_changes), style = MaterialTheme.typography.titleSmall)
                plan.rows.forEach { r ->
                    Column {
                        Text(partName(r.part) + ": " + partValue(data, p, r.part), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            buildList {
                                if (r.changes > 0) add(pluralStringResource(R.plurals.prof_row_changes, r.changes, r.changes))
                                if (r.waits > 0) add(pluralStringResource(R.plurals.prof_row_waits, r.waits, r.waits))
                                if (r.same > 0) add(pluralStringResource(R.plurals.prof_row_same, r.same, r.same))
                                r.why.forEach { (why, n) -> add(pluralStringResource(R.plurals.prof_row_keeps, n, n, whyName(why))) }
                            }.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("profile_row_" + r.part.name),
                        )
                    }
                }
                if (p.ratings != null && p.ratings != BulkEdit.Ratings.OFF) starKeepers(jobs).forEach { StarsLovedNote(it) }
                if (plan.asks) RemovalsAsk(plan, yes) { yes = it }
                Text(
                    if (plan.changed.isEmpty()) stringResource(if (plan.asks) R.string.prof_nothing_else else R.string.prof_nothing) else stringResource(R.string.prof_copy_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SheetButtons(plan?.changed?.size?.takeIf { it > 0 } ?: jobs.size, enabled = plan?.changed?.isNotEmpty() == true, onCancel = onDismiss, one = stringResource(R.string.style_apply)) { if (p != null) onApply(p, yes) }
        }
    }
    if (manage) SyncProfilesDialog { manage = false }
    if (making) jobs.singleOrNull()?.let { j -> ProfileEditorDialog(null, onClose = { making = false }, start = remember(j) { SyncProfiles.from(j, "") }, onSaved = { id = it.id; yes = false }) }
}

/**
 * In a new sync's options: the profiles, to start from one. [onUse] fills the editor in, without the removals; they
 * come with their own tick ([onRemovals]). [mirrors]: the sync being made removes already, as the person set it.
 * Nothing is shown while there is no profile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileChooser(data: StoreData, chosen: String?, removals: Boolean, mirrors: Boolean, onUse: (SyncProfile) -> Unit, onRemovals: (SyncProfile, Boolean) -> Unit) {
    val all = data.settings.syncProfiles
    if (all.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.prof_start_from), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            all.forEach { p -> FilterChip(selected = p.id == chosen, onClick = { onUse(p) }, label = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.testTag("profile_use_" + p.id)) }
        }
        val p = all.firstOrNull { it.id == chosen } ?: return@Column
        Text(stringResource(R.string.prof_used), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (p.changes == ProfileChanges.MIRROR || p.renews == true && (mirrors || removals)) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    listOfNotNull(
                        stringResource(R.string.prof_new_removes).takeIf { p.changes == ProfileChanges.MIRROR },
                        stringResource(R.string.prof_new_removes_freely).takeIf { p.renews == true },
                    ).joinToString(" "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer,
                )
                RemovalsTick(removals) { onRemovals(p, it) }
            }
        }
    }
}
