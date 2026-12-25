package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.NewSyncShared
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayChanges
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayForm
import com.xlollx.songport.shared.pair
import com.xlollx.songport.shared.withPair
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.Timing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** For the UI tests: the multi-sync editor's Wi-Fi only switch. */
const val NWAY_WIFI_TAG = "nway-wifi"

/** For the UI tests: a playlist's row in the editor by its place in the list, "Add a playlist", and the row where the sync starts while none is chosen. */
fun nwayRowTag(index: Int) = "nway-row-$index"
const val NWAY_ADD_TAG = "nway-add"
const val NWAY_START_TAG = "nway-start"

private const val FS = "\u001f"

private fun encode(i: NwayEdit.Item) = listOf(i.provider, i.playlistId.orEmpty(), i.name, i.count.toString(), i.mode.name, i.downId.orEmpty(), i.owned?.toString().orEmpty()).joinToString(FS)
private fun decode(s: String): NwayEdit.Item? = s.split(FS).takeIf { it.size >= 6 }?.let { f ->
    NwayEdit.Item(f[0], f[1].ifEmpty { null }, f[2], f[3].toIntOrNull() ?: -1, runCatching { NwayEdit.Mode.valueOf(f[4]) }.getOrDefault(NwayEdit.Mode.KEEP), f[5].ifEmpty { null }, f.getOrNull(6)?.toBooleanStrictOrNull())
}

/** This draft without what is no change of the user's: whose its playlists are, found out meanwhile, and that the source is only read, which the group knows and the form does not. */
private fun NwayEdit.Draft.unasked() = copy(copyOnly = false, source = source?.copy(owned = null), targets = targets.map { it.copy(owned = null) })

private val ItemsSaver = listSaver<List<NwayEdit.Item>, String>(save = { it.map(::encode) }, restore = { it.mapNotNull(::decode) })

/**
 * New sync › Multi sync, and Edit on a multi sync (2.5.0): at the top "Copy from one" or "Keep them
 * equal" (NwayForm), then the playlists in groups by what happens to them, each with its one question
 * in its sheet, then the options (name, colour, tags, schedule). Preview at the bottom says what saving
 * does. Nothing is changed until then, and then all of it is, as one change.
 *
 * [groupId] null: a new one. [open]: what the group's page asked for, open at once: [NwayOpen.ADD],
 * [NwayOpen.START] or another playlist for one of its own ([NwayOpen.change]). [kind]: the page of a
 * new sync, with the switch to the classic kind at its top ([NewSyncScreen]); null for a saved one,
 * which stays the kind it is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NwayEditorScreen(
    groupId: String?, open: String? = null,
    onClose: () -> Unit, onDone: () -> Unit,
    kind: NewSyncKind? = null,
) {
    val ctx = LocalContext.current
    val env = ctx.env
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val isNew = groupId == null
    // The group as it was when the editor opened: what the draft starts from, and what "changed" is told by.
    val opened = remember(groupId) {
        store.data.groups.firstOrNull { it.id == groupId && Nway.isGroup(it) }?.let { g -> Triple(g, NwayEdit.draftOf(g, Nway.members(env, g)), Nway.anchor(store.data, g)) }
    }
    val group = data.groups.firstOrNull { it.id == groupId && Nway.isGroup(it) }
    val card = opened?.third

    var name by rememberSaveable { mutableStateOf(opened?.second?.name.orEmpty()) }
    val first = remember(groupId) { opened?.second?.let { NwayForm.of(it) } ?: NwayForm.new() }
    var items by rememberSaveable(stateSaver = ItemsSaver) { mutableStateOf(first.items) }
    var equal by rememberSaveable { mutableStateOf(first.equal) }
    // The list as the other choice had it: going there and back changes nothing.
    var others by rememberSaveable(stateSaver = ItemsSaver) { mutableStateOf(emptyList()) }
    fun set(f: NwayForm) { items = f.items; equal = f.equal; others = emptyList() }
    // Options, as the classic editor holds them: the card's colour or label, its tags, and when it runs.
    var color by rememberSaveable { mutableStateOf(card?.label ?: card?.color) }
    var tagDraft by rememberSaveable(stateSaver = TagDraftSaver) { mutableStateOf(TagDraft(card?.tags.orEmpty().toList())) }
    var everyM by rememberSaveable { mutableIntStateOf(card?.let { Timing.interval(it) } ?: 60) }
    var atStr by rememberSaveable { mutableStateOf(card?.at ?: "09:00") }
    var daysCsv by rememberSaveable { mutableStateOf(card?.days.orEmpty().joinToString(",")) }
    var scheduleId by rememberSaveable { mutableStateOf(card?.scheduleId) }
    var scheduleSaved by rememberSaveable { mutableStateOf(card?.scheduleId != null || (isNew && store.data.settings.savedSchedules.isNotEmpty())) }
    // Wi-Fi only, as the classic editor offers it: each sync's own, the same on every sync of the group.
    var wifi by rememberSaveable { mutableStateOf(card?.wifiOnly ?: false) }
    // A new sync's two kinds: what the classic one had, taken over before anything is read below.
    fun shared() = NwayForm(items, equal).pair().let { (from, to) ->
        NewSyncShared(name, color, tagDraft.carried(), NewSyncShared.Timing(everyM, atStr, daysCsv, scheduleId, scheduleSaved), wifi, from?.let(NewSyncShared::of), to?.let(NewSyncShared::of))
    }
    KindForm(kind, NewSyncShared(timing = NewSyncShared.Timing(every = 60, saved = store.data.settings.savedSchedules.isNotEmpty())), ::shared, take = { s ->
        name = s.name.take(Invite.MAX_NAME); color = s.color; tagDraft = tagDraftOf(s.tags); wifi = s.wifiOnly
        s.timing.let { everyM = it.every; atStr = it.at; daysCsv = it.days; scheduleId = it.scheduleId; scheduleSaved = it.saved }
        val now = NwayForm(items, equal)
        now.withPair(s.source?.item, s.target?.item, env).let { if (it !== now) set(it) }
    }, unsaved = { items.isNotEmpty() || name.isNotBlank() || kind?.unsaved == true })
    val form = NwayForm(items, equal)
    fun choose(to: Boolean) {
        if (to == equal) return
        val back = others.takeIf { o -> o.size == items.size && o.map { it.provider to it.playlistId }.toSet() == items.map { it.provider to it.playlistId }.toSet() }
        val next = back?.let { NwayForm(it, to) } ?: NwayForm(items, equal).withEqual(to, env)
        val left = items
        set(next); others = left
    }

    // What is open: the choice of a playlist ("add", "start" or "change:<place>"), a playlist's sheet, the preview.
    var picking by rememberSaveable { mutableStateOf(open?.let { o -> NwayOpen.changed(o)?.let { id -> items.indexOfFirst { it.downId == id }.takeIf { it >= 0 }?.let { "change:$it" } } ?: o.takeIf { !it.startsWith("change:") } }) }
    var sheetFor by rememberSaveable { mutableIntStateOf(-1) }
    var preview by rememberSaveable { mutableStateOf(false) }

    val named = (form.start ?: form.updating.firstOrNull { it.playlistId != null } ?: items.firstOrNull())?.name.orEmpty()
    val draft = form.draft(name.trim().ifEmpty { named }.take(Invite.MAX_NAME))
    val days = daysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
    val linkedTo = if (scheduleSaved) Schedules.find(data, scheduleId) else null
    /** The timing chosen, given to a sync of the group, with Wi-Fi only. */
    fun timed(j: SyncJob): SyncJob = (if (linkedTo != null) Schedules.link(j, linkedTo) else Timing.apply(j, everyM, atStr, days).copy(scheduleId = null)).copy(wifiOnly = wifi)
    fun styled(j: SyncJob): SyncJob = j.copy(color = pickedColor(color, data.settings.labels), label = pickedLabel(color), tags = tagDraft.all)
    // Only what was touched is written: a group opened and saved as it is stays the very same.
    val timingTouched = card == null || timed(card).let { Schedules.specOf(it) != Schedules.specOf(card) || it.scheduleId != card.scheduleId || it.wifiOnly != card.wifiOnly }
    val lookTouched = card == null || (card.label ?: card.color) != color || card.tags != tagDraft.all
    val changed = if (opened == null) items.isNotEmpty() || name.isNotBlank() else draft.unasked() != opened.second.unasked() || timingTouched || lookTouched

    // Whose a playlist of a saved sync is, asked as soon as it is given a place that depends on it: said here, not after Save.
    androidx.compose.runtime.LaunchedEffect(items, equal, picking == NwayOpen.START) {
        val known = withContext(Dispatchers.IO) {
            runCatching { NwayEdit.looked(env, draft, opened?.second).items + (if (picking == NwayOpen.START) form.lookedStart(env).items else emptyList()) }.getOrDefault(emptyList())
        }
        if (items.any { i -> i.owned == null && known.any { it.owned != null && it.same(i) } })
            items = items.map { i -> if (i.owned != null) i else known.firstOrNull { it.owned != null && it.same(i) }?.let { i.copy(owned = it.owned) } ?: i }
    }

    val close = rememberDiscardGuard(changed, also = { kind?.unsaved == true }, onClose = onClose)
    ScreenBackHandler { close() }
    // The group deleted meanwhile (a file brought in): nothing to edit.
    if (!isNew && group == null) { androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }; return }

    // While any of its syncs runs (or a run of the whole group is under way) the group is not changed:
    // its page and its card's menu keep Edit off then too; an editor already open waits, and says why.
    val runningNow by com.xlollx.songport.sync.SyncState.running.collectAsState()
    val batchesNow by com.xlollx.songport.sync.SyncState.batches.collectAsState()
    val busy = group != null && (com.xlollx.songport.sync.SyncState.batchOf(group.id, batchesNow) != null ||
        Nway.jobsOf(data, group.id).any { it.id in runningNow })
    val missing = when {
        form.needsEquals -> stringResource(R.string.nway_need_equals)
        else -> when (NwayEdit.missing(draft)) {
            NwayEdit.Missing.SOURCE -> stringResource(R.string.nway_need_start)
            NwayEdit.Missing.NEW_SOURCE -> stringResource(R.string.nway_need_existing)
            NwayEdit.Missing.TARGET -> stringResource(R.string.nway_need_receiver)
            NwayEdit.Missing.TWICE -> stringResource(R.string.nway_need_distinct)
            // Whole: a playlist that cannot do what is asked of it here, and why.
            null -> remember(draft, opened) { NwayEdit.problem(env, draft, opened?.second)?.text(env) }
        }
    }
    // What saving this changes in a multi sync that exists: said by the preview, and what it brings under the choice already.
    val changes = if (group == null) emptyList() else form.changes(group, Nway.members(data.jobs, group.id), draft.name)

    /**
     * Saving, all of it or nothing. The playlists to make are made first, each kept in the draft as
     * soon as it exists (tried again after a failure, none is made twice); then the group and its
     * syncs are written as one change. Not cut short by the screen going away. [yes]: the user was
     * asked about the songs that only the new exact copies have, and lets them go.
     */
    suspend fun save(yes: Boolean) {
        val description = com.xlollx.songport.sync.Signature.forNew(env)
        val app = ctx.applicationContext
        withContext(NonCancellable + Dispatchers.IO) {
            // Checked again at the moment of saving: a run may have started since the button was tapped.
            if (group != null && (com.xlollx.songport.sync.SyncState.batchOf(group.id) != null ||
                    Nway.jobsOf(store.data, group.id).any { it.id in com.xlollx.songport.sync.SyncState.running.value }))
                throw IllegalStateException(app.getString(R.string.nway_edit_busy))
            // Whose the playlists are is asked before anything is made: what cannot be saved makes no playlist.
            NwayEdit.checked(env, draft, opened?.second)
            var made = form.answered(yes, changes.takeIf { group != null })
            for ((i, t) in made.items.withIndex()) if (t.playlistId == null) {
                val p = Providers.byId(t.provider) ?: throw IllegalStateException(t.provider)
                val list = p.createPlaylist(env, draft.name, description).also { com.xlollx.songport.sync.Signature.noteCreated(env, p, it.id, description) }
                val item = t.made(list)
                made = made.copy(items = made.items.toMutableList().also { it[i] = item })
                onMain { items = items.toMutableList().also { l -> if (l.getOrNull(i) == t) l[i] = item } }
            }
            val ready = made.draft(draft.name)
            val time: (SyncJob) -> SyncJob = { j -> if (timingTouched) timed(j) else j }
            val look: (SyncJob) -> SyncJob = { j -> if (lookTouched) styled(j) else j }
            if (group == null) {
                val g = NwayEdit.create(env, ready, time, look)
                Nway.jobsOf(store.data, g.id).forEach { Scheduler.apply(app, it) }
                // The first sync, as "Create and sync" always did.
                NwayUi.run(app, g)
            } else {
                val before = store.data
                val done = NwayEdit.changes(group, Nway.members(before.jobs, group.id), ready)
                if (!store.commit { d -> NwayEdit.applied(d, group.id, ready, time, look) }) throw IllegalStateException(app.getString(R.string.bulk_not_saved))
                // The store is the truth: what could not be scheduled now is at the next start (Scheduler.applyAll).
                Scheduler.applyChanges(app, before, store.data)
                Nway.log(env, group.id, NwayEdit.logLine(done))
            }
        }
    }

    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { MultiTitle(stringResource(if (isNew) R.string.nway_editor_new else R.string.nway_editor_edit)) },
                navigationIcon = { IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cancel)) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (busy) stringResource(R.string.nway_edit_busy) else missing)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        // Less margin than usual: with large text "Предпросмотр" needs it.
                        OutlinedButton(onClick = close, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { WholeWord(stringResource(R.string.cancel)) }
                        Button(onClick = { preview = true }, enabled = missing == null && !busy, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { WholeWord(stringResource(R.string.preview)) }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(kind?.scroll ?: rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (kind != null) KindChoice(multi = true) { kind.other() }
            NwayChoice(equal) { choose(it) }
            // A multi sync that exists: what the change brings, before Preview and not only in it.
            if (changes.isNotEmpty() && missing == null) nwayWarnings(NwayForm.consequences(changes)).forEach { NwayNote(it, Modifier.testTag(NWAY_WARNING_TAG)) }
            // A playlist that is in already: its songs after the last run that read it.
            val songs = remember(data.reports, data.jobs) { if (group == null) emptyMap() else Nway.jobsOf(data, group.id).associate { j -> j.id to NwayChanges.targetSize(data.reports.firstOrNull { it.id == j.lastReportId }) } }
            val (up, down) = items.withIndex().partition { it.value.mode == NwayEdit.Mode.TWO_WAY }
            @Composable fun rows(list: List<IndexedValue<NwayEdit.Item>>) = list.forEach { (i, t) ->
                // Among those that update each other every one does the same: the row says its songs, else what it does.
                ItemRow(t, songs[t.downId], if (t.mode == NwayEdit.Mode.TWO_WAY) null else nwayWay(t.mode), Modifier.testTag(nwayRowTag(i)), more = true) { sheetFor = i }
            }
            @Composable fun add() = PrefRow(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.nway_add), null, Modifier.testTag(NWAY_ADD_TAG), chevron = false) { picking = NwayOpen.ADD }
            Built(kind, 2) { if (!equal) {
                NwayBlock(stringResource(R.string.nway_starts_here)) {
                    val s = up.firstOrNull()
                    if (s == null) PrefRow(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.nway_choose_start), null, Modifier.testTag(NWAY_START_TAG)) { picking = NwayOpen.START }
                    else ItemRow(s.value, songs[s.value.downId], null, Modifier.testTag(NWAY_START_TAG)) { picking = NwayOpen.START }
                }
                DownArrow()
                NwayBlock(stringResource(R.string.nway_receive)) { rows(down); add() }
            } else {
                NwayBlock(stringResource(R.string.nway_update_each_other), count = up.size, edge = true) { rows(up); add() }
                if (down.isNotEmpty()) {
                    DownArrow()
                    NwayBlock(stringResource(R.string.nway_only_receive), count = down.size) { rows(down) }
                }
                if (group == null) NwayFirstNote()
            } }
            Built(kind, 3) { NwayBlock(stringResource(R.string.editor_step_options)) {
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(Invite.MAX_NAME) }, label = { Text(stringResource(R.string.editor_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text(named) },
                )
                Text(stringResource(R.string.job_color), style = MaterialTheme.typography.labelLarge)
                Built(kind, 4) { JobColorPicker(color, data.settings.labels) { color = it } }
                Built(kind, 5) { TagsEditor(tagDraft, data.syncs) { tagDraft = it } }
                Built(kind, 6) {
                Text(stringResource(R.string.editor_schedule), style = MaterialTheme.typography.labelLarge)
                // A saved schedule picked from the library (every sync of the group is linked to it), or the timing set by hand.
                SchedulePicker(
                    scheduleId, scheduleSaved, card?.id.orEmpty(), hand = Schedules.spec(everyM, atStr, days),
                    onTab = { scheduleSaved = it }, onPick = { scheduleId = it },
                    onDetach = { t -> everyM = t.everyMinutes; atStr = t.at ?: "09:00"; daysCsv = t.days.joinToString(","); scheduleId = null; scheduleSaved = false },
                ) {
                    TimingPicker(everyM, atStr, daysCsv, onEvery = { everyM = it }, onAt = { atStr = it }, onDays = { daysCsv = it })
                }
                SwitchRow(stringResource(R.string.editor_wifi_only), stringResource(R.string.editor_wifi_only_desc), wifi, modifier = Modifier.testTag(NWAY_WIFI_TAG)) { wifi = it }
                }
                }
            } }
        }
    }

    // ---- a playlist: one more, where the sync starts, or another in the place of one
    picking?.let { what ->
        val changing = NwayOpen.changed(what)?.toIntOrNull()?.takeIf { it in items.indices }
        val starting = what == NwayOpen.START
        val start = form.start
        NwayPicker(
            stringResource(if (starting) R.string.nway_choose_start else if (changing != null) R.string.nway_change_playlist else R.string.nway_add),
            starting = starting, equal = equal,
            // The playlists already in, but the one being replaced (where it starts, those come first by themselves).
            taken = items.filterIndexed { i, it -> if (starting) it.playlistId != null else i != changing }, newName = draft.name,
            onDismiss = { picking = null },
            inSync = if (starting) items.withIndex().filter { (_, t) -> t !== start && t.playlistId != null && NwayEdit.canBeSource(t.provider, t.playlistId, env, t.owned, equal = false) } else emptyList(),
            startNow = start?.takeIf { NwayEdit.Mode.KEEP in NwayEdit.modes(it, env) }, onInSync = { i -> items.getOrNull(i)?.let { set(form.startingFrom(it, env)) }; picking = null },
        ) { item ->
            set(if (starting) form.startingFrom(item, env) else if (changing != null) form.replaced(changing, item, env) else form.plus(item, env))
            picking = null
        }
    }

    // ---- a playlist's sheet: the one question, another playlist, out of the sync
    items.getOrNull(sheetFor)?.let { t ->
        val index = sheetFor
        NwayPlaylistSheet(
            t.provider, t.playlistId, nwayService(t.provider) + " · " + nwayTitle(t), t.mode, t.owned, onDismiss = { sheetFor = -1 },
            onMode = { set(form.withMode(index, it)) },
            onChange = { sheetFor = -1; picking = "change:$index" },
            onRemove = { set(form.without(index)); sheetFor = -1 },
        )
    }

    // ---- Preview: what saving does, then the save itself
    if (preview && missing == null) {
        if (group == null) NwayFirstRunSheet(
            draft.name,
            form.items.map { NwayDraft(it.provider, it.playlistId, it.name, it.count, main = it.mode == NwayEdit.Mode.TWO_WAY, keepMine = it.mode != NwayEdit.Mode.EXACT) },
            form.losing(), onDismiss = { preview = false }, onDone = { preview = false; onDone() },
        ) { save(it) }
        else NwayChangesSheet(
            changes, group.name.takeIf { it != draft.name }?.let { draft.name },
            form.losing(changes), onDismiss = { preview = false }, onDone = { preview = false; onDone() },
        ) { save(it) }
    }
}

/** What the group's page opens the editor on. */
object NwayOpen {
    const val ADD = "add"
    const val START = "start"
    /** Another playlist in the place of the one whose sync is [downId]. */
    fun change(downId: String) = "change:$downId"
    fun changed(open: String): String? = open.takeIf { it.startsWith("change:") }?.removePrefix("change:")
}

/** For the UI tests: what a change of a saved multi sync brings. */
const val NWAY_WARNING_TAG = "nway-warning"

/** From the playlists that give to those that receive: a picture of what the two titles say. */
@Composable
private fun DownArrow() = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Icon(Icons.Filled.ArrowDownward, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
}

/** For the UI tests: the two rows of "New sync"'s sheet. */
const val NEW_SYNC_CLASSIC_TAG = "new-sync-classic"
const val NEW_SYNC_MULTI_TAG = "new-sync-multi"

/**
 * "New sync" (2.1.1): which kind, before its editor. A classic sync, one playlist to another, or a
 * multi sync, the same playlist on several services. Each row opens the page on its kind, and the
 * switch at the page's top leads to the other and back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewSyncChooser(onDismiss: () -> Unit, onClassic: () -> Unit, onMulti: (() -> Unit)?, onAlexa: (() -> Unit)? = null) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.new_sync), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            )
            PrefRow(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.new_sync_classic), stringResource(R.string.new_sync_classic_desc), Modifier.testTag(NEW_SYNC_CLASSIC_TAG), onClick = onClassic)
            if (onMulti != null) PrefRow(Icons.Filled.Hub, stringResource(R.string.new_sync_multi), stringResource(R.string.new_sync_multi_desc), Modifier.testTag(NEW_SYNC_MULTI_TAG), onClick = onMulti)
            if (onAlexa != null) PrefRow(Icons.Filled.Speaker, stringResource(R.string.new_sync_alexa), stringResource(R.string.new_sync_alexa_desc), Modifier.testTag(NEW_SYNC_ALEXA_TAG), onClick = onAlexa)
        }
    }
}

/** A playlist in the editor: its service's mark, its name, and under it the service with its songs or [way], what it does. */
@Composable
private fun ItemRow(item: NwayEdit.Item, had: Int?, way: String?, modifier: Modifier = Modifier, more: Boolean = false, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = Providers.byId(item.provider)
    // Signed out since it was chosen: said here, or its row would look like any other.
    val out = remember(item.provider) { p == null || (p.requiresAuth && !Connections.isConnected(ctx.env, p)) }
    val songs = (had ?: item.count.takeIf { it >= 0 && item.playlistId != null })?.let { stringResource(R.string.tracks_count, it) }
    PrefRow(
        null, nwayTitle(item), listOfNotNull(nwayService(item.provider), if (out) stringResource(R.string.not_connected) else null, way ?: songs).joinToString(" · "),
        modifier, chevron = !more, leading = { NwayLogo(p) },
        trailing = if (more) ({ Icon(Icons.Filled.MoreVert, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }) else null, onClick = onClick,
    )
}

/** For the UI tests: the save preview's line about a playlist becoming an exact copy. */
const val NWAY_EXACT_WARNING_TAG = "nway-exact-warning"

/** Preview of an edited multi sync: what saving changes, playlist by playlist, before anything is; Back, or Save, which asks first about the songs of [losing]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NwayChangesSheet(changes: List<NwayEdit.Change>, newName: String?, losing: List<NwayEdit.Item>, onDismiss: () -> Unit, onDone: () -> Unit, action: suspend (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val save = askExactFirst(losing) { yes ->
        busy = true; error = null
        scope.launch {
            val r = runCatching { action(yes) }
            busy = false
            r.onSuccess { onDone() }.onFailure { error = it.userMessage(ctx) }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.nway_changes_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
            )
            newName?.let { PrefRow(null, stringResource(R.string.editor_name), it, chevron = false) }
            for (c in changes) PrefRow(
                null, nwayService(c.item.provider) + " · " + nwayTitle(c.item),
                when (c.kind) {
                    NwayEdit.Change.Kind.ADDED -> stringResource(R.string.nway_change_added) + " · " + nwayWay(c.item.mode)
                    NwayEdit.Change.Kind.REMOVED -> stringResource(R.string.nway_change_removed)
                    NwayEdit.Change.Kind.SOURCE -> stringResource(R.string.nway_change_start)
                    NwayEdit.Change.Kind.MODE -> (c.was?.let { nwayWay(it) + "  →  " } ?: "") + nwayWay(c.item.mode)
                },
                chevron = false, leading = { ServiceLogo(Providers.byId(c.item.provider), 36.dp, ring = accountRing(c.item.provider)) },
            )
            // Playlists that start to update each other, or no longer do: what the next sync does because of it.
            for (w in nwayWarnings(NwayForm.consequences(changes))) NwayNote(w, Modifier.padding(horizontal = 16.dp))
            // A playlist that becomes an exact copy loses what the user added there at the next run: said before saving.
            for (c in changes.filter { NwayForm.takesSongs(it) }) Text(
                nwayService(c.item.provider) + " · " + nwayTitle(c.item) + ": " + stringResource(R.string.nway_warn_removes),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp).testTag(NWAY_EXACT_WARNING_TAG),
            )
            if (changes.isEmpty()) Text(
                stringResource(R.string.nway_change_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp)) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.nav_back)) }
                Button(enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp), onClick = save) { Text(stringResource(R.string.save)) }
            }
            Spacer(Modifier.height(1.dp))
        }
    }
}

/** A multi sync's screen title, on one line however long the name is. */
@Composable
internal fun MultiTitle(title: String) {
    // Long in some languages: on two smaller lines where one does not hold it, smaller again where the bar is too low for them (large text).
    var step by remember(title) { mutableIntStateOf(0) }
    val style = when (step) { 0 -> LocalTextStyle.current; 1 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall.let { it.copy(fontSize = it.fontSize * (1f - 0.08f * (step - 2)), lineHeight = it.lineHeight * (1f - 0.08f * (step - 2))) } }
    Text(
        title, style = style, maxLines = if (step == 0) 1 else 2, overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (step < 6 && it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1)) step++ },
    )
}

/** A button's word on one line, a little smaller where large text would cut it ("Предпросмотр"). */
@Composable
private fun WholeWord(text: String) {
    var scale by remember(text) { mutableFloatStateOf(1f) }
    val style = LocalTextStyle.current
    Text(
        text, style = style.copy(fontSize = style.fontSize * scale), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (scale > 0.6f && it.lineCount > 0 && it.isLineEllipsized(0)) scale -= 0.08f },
    )
}
