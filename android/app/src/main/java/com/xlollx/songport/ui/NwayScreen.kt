package com.xlollx.songport.ui

import com.xlollx.songport.shared.NwayRun
import com.xlollx.songport.shared.NwayHistory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.Timing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.GroupLog
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayChanges
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayForm
import com.xlollx.songport.shared.NwayKind
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.toConfirm
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One playlist on several services (shared/Nway), a "multi sync": making a group, and its page. In
 * the Syncs list it is a card like any other, on the sync of its source ([Nway.anchor]); the
 * group's other syncs never show as cards: they run and are changed through it.
 */
object NwayUi {
    /** What MainActivity keeps as the group in the editor: this for a new one, else a group's id. */
    const val NEW = ""

    fun groups(d: StoreData): List<SharedGroup> = d.groups.filter { Nway.isGroup(it) }

    /**
     * The syncs the Syncs list does not show: those of a group but the one that stands for it (its
     * card, drawn as any sync's: [Nway.anchor]), and those of a collection's playlists.
     */
    fun hiddenJobIds(d: StoreData): Set<String> {
        val all = memberJobIds(d)
        return if (all.isEmpty()) all else all - Nway.anchors(d).keys
    }

    /**
     * The syncs the Syncs list shows as syncs: the classic ones and one per multi sync (the sync of its
     * source), without the syncs behind a card. What the search counts ("Search 13 syncs") and what the
     * filter's line counts ("1 of 13 syncs"): the same number.
     */
    fun listedSyncs(d: StoreData): List<SyncJob> = Nway.listedSyncs(d, memberJobIds(d))

    /** The syncs a card stands for: all the syncs of its group for a multi sync's card, else itself. */
    fun standsFor(d: StoreData): (SyncJob) -> List<SyncJob> {
        val anchors = Nway.anchors(d)
        if (anchors.isEmpty()) return { listOf(it) }
        val byGroup = anchors.values.associate { g -> g.id to Nway.jobsOf(d, g.id) }
        return { j -> anchors[j.id]?.let { byGroup[it.id] } ?: listOf(j) }
    }

    /** Every sync that belongs to a group of the user's own playlists or to a collection: one card for them all (the widgets list none of them). */
    fun memberJobIds(d: StoreData): Set<String> {
        // So are the syncs of a collection's playlists: behind the collection's one card (CollectionUi).
        val collected = CollectionUi.memberJobIds(d)
        return Nway.memberJobIds(d).let { if (it.isEmpty()) collected else it + collected }
    }

    /** [Labels.storeIndex] for a place among the syncs the list shows, as a place in the stored list, which holds the groups' syncs too. */
    fun storeIndex(d: StoreData, id: String, shownIndex: Int): Int {
        val hidden = hiddenJobIds(d)
        val shown = d.jobs.filter { it.id !in hidden }
        val rest = shown.filter { it.id != id }
        val at = Labels.storeIndex(shown, id, shownIndex, d.settings.favoritesOnTop)
        return rest.getOrNull(at)?.let { next -> d.jobs.filter { it.id != id }.indexOfFirst { it.id == next.id } } ?: d.jobs.size
    }

    /**
     * The service [job]'s songs come from, as the person knows it: for a sync of a multi sync, whose
     * source is the group's hub, the service of the group's source; for any other sync its own
     * source. Null where it is not known (a hub with no group, or no source left).
     */
    fun sourceOf(d: StoreData, job: SyncJob): String? {
        if (job.source.provider != com.xlollx.songport.shared.SharedProvider.ID) return job.source.provider
        val g = d.groups.firstOrNull { it.id == job.source.playlistId && Nway.isGroup(it) } ?: return null
        return Nway.source(g, Nway.members(d.jobs, g.id))?.playlist?.provider
    }

    /** "Sync now" on a group: its syncs in the group's order, its targets side by side (ParallelRuns); paused or not, as Sync now on a paused classic sync. */
    fun run(ctx: android.content.Context, group: SharedGroup) {
        val order = Nway.order(ctx.env, group, manual = true).map { it.id }
        // Nothing skipped in silence.
        if (order.isEmpty()) Nway.log(ctx.env, group.id, "sync now skipped: the group has no sync")
        Scheduler.runInSequence(ctx, order)
    }
}

/** A playlist of a group being made: [playlistId] null is a new one, made with the group and named after it. */
internal data class NwayDraft(
    val provider: String, val playlistId: String?, val name: String, val count: Int, val main: Boolean, val keepMine: Boolean = true,
)

/**
 * "Exact copy?" of [playlists] that exist, each named: the songs that only it has are removed at its
 * next run. Yes ([NWAY_EXACT_OK_TAG]) or Cancel. The one place the user says those songs may go
 * before a run has counted them ([NwayEdit.Item.asked]).
 */
@Composable
internal fun NwayExactConfirm(playlists: List<String>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shared_mode_exact)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (p in playlists) Column {
                    Text(p, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.nway_warn_removes))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(NWAY_EXACT_OK_TAG)) {
                Text(stringResource(R.string.shared_mode_exact), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** What a save's button does: with playlists that become exact copies ([losing]) it asks about their own songs first, and [go] gets true only after a yes; with none it goes on at once, with no yes. */
@Composable
internal fun askExactFirst(losing: List<NwayEdit.Item>, go: (Boolean) -> Unit): () -> Unit {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking && losing.isNotEmpty()) NwayExactConfirm(losing.map { nwayService(it.provider) + " · " + nwayTitle(it) }, onDismiss = { asking = false }) { asking = false; go(true) }
    return { if (losing.isEmpty()) go(false) else asking = true }
}

/** For the UI tests: the group page's schedule row, and its chooser's Save. */
internal const val GROUP_SCHEDULE_ROW_TAG = "group-schedule-row"
internal const val GROUP_SCHEDULE_SAVE_TAG = "group-schedule-save"

/** For the UI tests: why a playlist's removals wait, under its row on the group's page. */
internal const val GROUP_WAITS_TAG = "group-waits"

/** For the UI tests: the yes of "Exact copy?" on the group's page. */
internal const val NWAY_EXACT_OK_TAG = "nway-exact-ok"

/** For the UI tests: the yes of "It reaches all the others" on the group's page, and a playlist's "⋮" there. */
internal const val NWAY_EQUAL_OK_TAG = "nway-equal-ok"
internal fun groupMoreTag(provider: String) = "group-more-$provider"

/** A group's timing as its card says it ("Every Saturday at 09:00", "Every 6 hours"), after its saved schedule's name when it follows one. */
@Composable
private fun groupScheduleLabel(d: StoreData, job: SyncJob?): String {
    if (job == null) return ""
    val name = Schedules.find(d, job.scheduleId)?.name?.takeIf { it.isNotBlank() }
    return listOfNotNull(name, timingLabel(job)).joinToString(" · ")
}

/**
 * The group page's "Automatic schedule": the sync editors' own chooser ([SchedulePicker]), a saved
 * schedule or a timing by hand with its days and time, and Detach. It opens on the group's timing
 * ([timing], the sync of its card); [onSave] gets the schedule picked (null: by hand) and the timing
 * by hand, and answers whether it was saved. What is chosen is kept when Android makes the screen anew.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupScheduleDialog(timing: SyncJob, onDismiss: () -> Unit, onSave: (String?, Schedules.Spec) -> Boolean) {
    val ctx = LocalContext.current
    val data by Store.get(ctx).state.collectAsState()
    var everyM by rememberSaveable { mutableIntStateOf(Timing.interval(timing)) }
    var atStr by rememberSaveable { mutableStateOf(timing.at ?: "09:00") }
    // A weekly sync saved before days could be chosen: the day it has been running on.
    var daysCsv by rememberSaveable { mutableStateOf(timing.days.ifEmpty { listOfNotNull(legacyWeeklyDay(timing)) }.joinToString(",")) }
    var scheduleId by rememberSaveable { mutableStateOf(timing.scheduleId) }
    var scheduleSaved by rememberSaveable { mutableStateOf(timing.scheduleId != null) }
    val days = daysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
    val linkedTo = if (scheduleSaved) Schedules.find(data, scheduleId) else null
    val chosen = if (linkedTo != null) Schedules.link(timing, linkedTo) else Timing.apply(timing, everyM, atStr, days).copy(scheduleId = null)
    val changed = Schedules.specOf(chosen) != Schedules.specOf(timing) || chosen.scheduleId != timing.scheduleId
    val leave = rememberDiscardGuard(changed, onClose = onDismiss)
    Dialog(onDismissRequest = leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(R.string.editor_schedule)) },
                        navigationIcon = { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                    )
                },
                bottomBar = {
                    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = leave, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cancel)) }
                            Button(
                                onClick = { if (onSave(linkedTo?.id, Schedules.spec(everyM, atStr, days))) onDismiss() },
                                modifier = Modifier.weight(1f).height(52.dp).testTag(GROUP_SCHEDULE_SAVE_TAG),
                            ) { Text(stringResource(R.string.save)) }
                        }
                    }
                },
            ) { padding ->
                Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.nway_schedule_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SchedulePicker(
                        scheduleId, scheduleSaved, timing.id, hand = Schedules.spec(everyM, atStr, days),
                        onTab = { scheduleSaved = it }, onPick = { scheduleId = it },
                        onDetach = { t -> everyM = t.everyMinutes; atStr = t.at ?: "09:00"; daysCsv = t.days.joinToString(","); scheduleId = null; scheduleSaved = false },
                    ) {
                        TimingPicker(everyM, atStr, daysCsv, onEvery = { everyM = it }, onAt = { atStr = it }, onDays = { daysCsv = it })
                    }
                }
            }
        }
    }
}

/** For the UI tests: the head of a running group's page, and a service's row by where it stands ("group-row-now:tidal"; "pinned-" before it when it is on top). */
internal const val GROUP_RUN_HEAD_TAG = "group-run-head"
internal fun groupRowTag(phase: NwayRun.Phase?, provider: String, pinned: Boolean = false) =
    (if (pinned) "pinned-" else "") + "group-row-" + (phase?.name?.lowercase() ?: "rest") + ":" + provider

/** A playlist of a group: its service's mark, what it is, and [trailing]. */
@Composable
private fun NwayRow(
    p: MusicProvider?, title: String, summary: String, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) {
    PrefRow(
        null, title, summary, modifier, chevron = false, leading = { ServiceLogo(p, 36.dp, ring = accountRing(p?.id)) },
        trailing = trailing, onClick = onClick,
    )
}

/** What the first run would do to each playlist, counted from their listings with the sync's own matching: no search, nothing written. */
private class FirstRun(val group: Int, val plus: Map<Int, Int>, val extra: Map<Int, Int>)

private suspend fun firstRunOf(env: Env, members: List<NwayDraft>): FirstRun? = withContext(Dispatchers.IO) {
    runCatching {
        // Only the listings the figures need: the main ones, and the playlists an exact copy would take songs from.
        val read = members.mapIndexed { i, m ->
            i to if (m.playlistId != null && (m.main || !m.keepMine)) Providers.byId(m.provider)!!.tracks(env, m.playlistId) else null
        }.toMap()
        val group = ArrayList<Track>()
        members.forEachIndexed { i, m ->
            if (m.main) { val have = Matcher.TrackIndex(group.toList()); group += read[i].orEmpty().filter { have.best(it) == null } }
        }
        val all = Matcher.TrackIndex(group)
        FirstRun(
            group.size,
            members.indices.filter { members[it].main }.associateWith { i -> Matcher.TrackIndex(read[i].orEmpty()).let { own -> group.count { own.best(it) == null } } },
            members.indices.filter { !members[it].main && read[it] != null }.associateWith { i -> read[i].orEmpty().count { all.best(it) == null } },
        )
    }.getOrNull()
}

/**
 * "What happens at the first sync", service by service, before anything is made: Back, or Create and
 * sync, which is [action] (the caller's own way of making the group; what it throws is said here).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NwayFirstRunSheet(name: String, members: List<NwayDraft>, losing: List<NwayEdit.Item>, onDismiss: () -> Unit, onDone: () -> Unit, action: suspend (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val env = ctx.env
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var figures by remember { mutableStateOf<FirstRun?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(members) { figures = firstRunOf(env, members); loaded = true }
    val create = askExactFirst(losing) { yes ->
        busy = true; error = null
        scope.launch {
            val made = runCatching { action(yes) }
            busy = false
            made.onSuccess { onDone() }.onFailure { error = it.userMessage(ctx) }
        }
    }
    fun label(m: NwayDraft) = nwayMemberLabel(ctx, m.provider, m.playlistId)
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.nway_first_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
            )
            if (!loaded) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                val f = figures
                val mains = members.withIndex().filter { it.value.main }
                val one = mains.size == 1
                @Composable fun head(text: Int) = Text(
                    stringResource(text), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp).semantics { heading() },
                )
                head(if (one) R.string.nway_starts_here else R.string.nway_update_each_other)
                // Those that update each other in one line, as they merge with each other.
                val merged = when {
                    f == null -> stringResource(R.string.nway_first_unknown)
                    one -> stringResource(R.string.nway_first_main_alone, f.group)
                    else -> stringResource(R.string.nway_first_merge_all, mains.map { (i, m) -> stringResource(R.string.nway_first_plus, f.plus[i] ?: 0, label(m)) }.joinToString(", "))
                }
                NwayRow(Providers.byId(mains.first().value.provider), mains.joinToString(", ") { label(it.value) }, merged)
                if (members.any { !it.main }) head(if (one) R.string.nway_receive else R.string.nway_only_receive)
                members.forEachIndexed { i, m ->
                    if (!m.main) NwayRow(
                        Providers.byId(m.provider), label(m),
                        when {
                            f == null -> stringResource(R.string.nway_first_unknown)
                            m.playlistId == null -> stringResource(R.string.nway_first_new, f.group)
                            m.keepMine -> stringResource(R.string.nway_first_keep, f.group)
                            else -> stringResource(R.string.nway_first_exact, f.group, f.extra[i] ?: 0)
                        },
                    )
                }
            }
            Text(
                stringResource(R.string.nway_first_tip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp)) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.nav_back)) }
                Button(enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp), onClick = create) { Text(stringResource(R.string.nway_create_sync), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** [NwayStatus] of a group, and when it runs. */
private fun statusOf(d: StoreData, members: List<Nway.Member>): NwayStatus.Group = NwayStatus.group(d, members)

/** A service's name as the cards say it. */
@Composable
internal fun nwayService(provider: String): String = Providers.byId(provider)?.label(LocalContext.current.env) ?: provider

/** A playlist of a multi sync as the cards name it: its service, and "♥ Liked songs" when it is that list (2.1.3). */
internal fun nwayMemberLabel(ctx: android.content.Context, provider: String, playlistId: String?): String {
    val p = Providers.byId(provider)
    val service = p?.label(ctx.env) ?: provider
    if (!NwayEdit.isLiked(playlistId)) return service
    return service + " · \u2665 " + ctx.getString(if (p?.serviceId in com.xlollx.songport.providers.AudioscrobblerProvider.SERVICES) R.string.lastfm_loved else R.string.liked_songs)
}

@Composable
internal fun nwayMember(provider: String, playlistId: String?): String = nwayMemberLabel(LocalContext.current, provider, playlistId)

@Composable
internal fun nwayMember(m: Nway.Member): String = nwayMember(m.playlist.provider, m.playlist.playlistId)

/**
 * A group's state in a few words, as a card's pill says its own, with the service it is about when
 * it is one: "Needs attention · Qobuz", "Removals on hold · TIDAL", "1 to check · Amazon Music", "Not found: 12".
 */
@Composable
internal fun groupStatusText(g: NwayStatus.Group): String {
    val text = when (g.status) {
        CardStatus.DISABLED -> stringResource(R.string.sync_paused)
        CardStatus.NEVER -> stringResource(R.string.pill_never)
        CardStatus.ERROR -> stringResource(R.string.pill_error)
        CardStatus.OFFLINE -> stringResource(R.string.pill_stopped_offline)
        CardStatus.HELD_BACK -> stringResource(R.string.pill_held_back)
        CardStatus.TO_CONFIRM -> stringResource(R.string.nway_to_confirm)
        CardStatus.INCOMPLETE -> stringResource(R.string.pill_incomplete)
        CardStatus.GOES_ON -> stringResource(R.string.resume_pill)
        CardStatus.NOT_ADDED -> stringResource(R.string.pill_not_added, g.count)
        // The services are named after it (one) or on the group's page (several): the refused said without them.
        CardStatus.NOT_FOUND -> toFixText(g.count, g.refused, null)
        CardStatus.TO_CHECK -> toCheckText(g.count)
        else -> stringResource(R.string.pill_ok)
    }
    // Up to date but for a target's songs not found: "Updated · 1 not found (Amazon Music)", the targets named;
    // the songs a target refused when added apart from them.
    if (g.updatedButNotFound) {
        val notFound = g.count - g.refused.coerceIn(0, g.count)
        val parts = listOfNotNull(
            if (notFound > 0 || g.refused <= 0) androidx.compose.ui.res.pluralStringResource(R.plurals.group_not_found_count, notFound, notFound) else null,
            if (g.refused > 0) stringResource(R.string.pill_refused_count, g.refused) else null,
        )
        return stringResource(R.string.pill_ok) + " · " + parts.joinToString(" · ") +
            " (" + g.about.map { it.provider }.distinct().map { nwayService(it) }.joinToString(", ") + ")"
    }
    // The one service the state is about is named ("2 not found · Amazon"); several are not.
    val named = g.provider
    return if (named != null) text + " · " + nwayService(named) else text
}

internal fun groupStatusTone(s: CardStatus): Tone = when (s) {
    CardStatus.ERROR -> Tone.Error
    CardStatus.HELD_BACK, CardStatus.TO_CONFIRM, CardStatus.INCOMPLETE, CardStatus.NOT_ADDED, CardStatus.NOT_FOUND, CardStatus.TO_CHECK -> Tone.Warning
    CardStatus.OK -> Tone.Ok
    else -> Tone.Neutral
}

/** The songs the group holds now; null until read (and before its first run it holds none). */
@Composable
internal fun groupTracks(group: SharedGroup, lastRun: Long): Int? {
    val env = LocalContext.current.env
    val n by produceState<Int?>(null, group.id, lastRun) {
        value = withContext(Dispatchers.IO) { runCatching { GroupLog(group.id, group.creator).live(SharedGroups.load(env, group.id).events).size }.getOrNull() }
    }
    return n
}

/** A group's page: each playlist with what it does and how its last run went, then when it runs, pausing it, and deleting it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NwayGroupScreen(
    groupId: String, onClose: () -> Unit, onReview: (String) -> Unit, onPreview: (SyncJob) -> Unit,
    /** A service that failed, tapped: to Accounts when it is signed out, else to the log, where the run says what went wrong. */
    onAccounts: () -> Unit = {}, onOpenLog: () -> Unit = {},
    /** Edit: the multi-sync editor on this group (2.1.1). */
    onEdit: (() -> Unit)? = null,
    /** The editor on this group with a choice of a playlist open: one more, where it starts, another for one of its own ([NwayOpen]). */
    onEditAt: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val env = ctx.env
    val scope = rememberCoroutineScope()
    val data by Store.get(ctx).state.collectAsState()
    val running by com.xlollx.songport.sync.SyncState.running.collectAsState()
    val group = data.groups.firstOrNull { it.id == groupId && Nway.isGroup(it) }
    // Deleted (here, or by a file brought in): nothing to show.
    LaunchedEffect(group == null) { if (group == null) onClose() }
    ScreenBackHandler(onClose)
    if (group == null) return
    val members = remember(data.jobs, group.id) { Nway.members(env, group) }
    val status = remember(data.jobs, data.reports, data.pairStates, members) { statusOf(data, members) }
    val busy = members.any { it.down.id in running.keys || it.up?.id in running.keys }
    val batches by com.xlollx.songport.sync.SyncState.batches.collectAsState()
    // The source first, then the targets; while it runs, where each service stands.
    val source = Nway.source(group, members)
    val ordered = remember(members, source?.down?.id) { NwayRun.sourceFirst(members, source?.down?.id) }
    val kind = NwayKind.of(members)
    val canEdit = com.xlollx.songport.Features.v2(data.settings)
    val run = NwayRun.of(ordered, running, com.xlollx.songport.sync.SyncState.batchOf(group.id, batches))
    // The run of one service, live (its row tapped while it is being synced).
    var live by rememberSaveable { mutableStateOf<String?>(null) }
    var pickSchedule by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // By its sync: the playlist whose question is open, the one asked to be taken out, and the one whose answer is asked again before it is done.
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var exactFor by rememberSaveable { mutableStateOf<String?>(null) }
    var equalFor by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // The runs as the history keeps them, and the sheets that open them: a service's (by its sync), a whole run's (by its first report).
    val history = remember(data.reports, members) { NwayHistory.batches(data.reports, members) }
    var lastOf by rememberSaveable { mutableStateOf<String?>(null) }
    var runOpen by rememberSaveable { mutableStateOf<String?>(null) }
    /** A change to the group's syncs, then their schedules brought in line (those gone are cancelled). */
    fun change(block: suspend () -> List<String>) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { block() } }
                .onSuccess { gone -> gone.forEach { Scheduler.cancel(ctx, it) }; error = null }
                .onFailure { error = it.userMessage(ctx) }
            Nway.members(env, group).forEach { m -> listOfNotNull(m.down.id, m.up?.id).forEach { id -> env.store.job(id)?.let { Scheduler.apply(ctx, it) } } }
        }
    }
    fun jobsOf() = Nway.members(env, group).flatMap { listOfNotNull(it.down, it.up) }
    /** The group changed as the editor would save it (NwayForm), in one change of the store, held to what each playlist can do. */
    fun edit(what: (NwayForm) -> NwayForm) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val before = env.store.data
                    NwayEdit.change(env, before.groups.first { it.id == groupId }) { d -> what(NwayForm.of(d)).draft(d.name) }
                    Scheduler.applyChanges(ctx.applicationContext, before, env.store.data)
                }
            }.onSuccess { error = null }.onFailure { error = it.userMessage(ctx) }
        }
    }
    fun NwayForm.at(downId: String?) = items.indexOfFirst { it.downId == downId }
    /** Another way for a playlist of the page; an exact copy only after its question ([NwayExactConfirm]) got a yes. */
    fun setMode(downId: String?, to: NwayEdit.Mode) = edit { f -> f.at(downId).let { if (it < 0) f else f.withMode(it, to).let { n -> if (to == NwayEdit.Mode.EXACT) n.agreed(downId) else n } } }
    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { MultiTitle(group.name) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                // Not while it runs: its syncs are at work.
                actions = { if (onEdit != null && com.xlollx.songport.Features.v2(data.settings)) TextButton(onClick = onEdit, enabled = !busy) { Text(stringResource(R.string.edit)) } },
            )
        },
    ) { padding ->
        // The same margins and gaps as Settings, Tools and Backup: 16dp at the sides, the sections 24dp apart.
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            // What the group is, how its last run went and when the next one is, then the page's main action.
            PrefSection(nwayLine(ordered), accent = JobColor.BLUE) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (run != null && run.place > 0) Text(stringResource(R.string.nway_run_services, run.place, run.total), style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag(GROUP_RUN_HEAD_TAG))
                    else history.lastOrNull()?.let { b -> GroupLastRun(b, ordered) { runOpen = b.first().id } }
                        ?: Text(stringResource(R.string.last_run_never), style = MaterialTheme.typography.bodyMedium)
                    val anchor = Nway.anchor(data, group) ?: members.firstOrNull()?.down
                    val next = remember(anchor, data.dailyResume, busy) { anchor?.let { j -> System.currentTimeMillis().let { now -> DailyResume.nextRun(data, j, now)?.takeIf { it > now } } } }
                    if (!busy) (if (status.paused) stringResource(R.string.sync_paused) else next?.let { stringResource(R.string.tile_next_run, nextRunShort(ctx, it)) })?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // The style's main action (Satin's label, Vinyl's black and gold) while it can be pressed.
                    Button(
                        onClick = { NwayUi.run(ctx, group) }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).then(if (!busy) Modifier.themeAction(ButtonDefaults.shape) else Modifier),
                        colors = if (!busy) themedButtonColors() else ButtonDefaults.buttonColors(),
                    ) {
                        Icon(Icons.Filled.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (busy) R.string.running else R.string.shared_sync_now))
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            /** A service signed out is fixed in Accounts; anything else says what went wrong in the log. */
            fun signedOut(provider: String) = Providers.byId(provider)?.let { it.requiresAuth && !it.isConnected(env) } == true
            fun fix(provider: String) = if (signedOut(provider)) onAccounts() else onOpenLog()
            @Composable fun fixText(provider: String, reason: String?) =
                listOfNotNull(reason?.takeIf { it.isNotBlank() }, stringResource(if (signedOut(provider)) R.string.sign_in_again else R.string.settings_log)).joinToString(" › ")
            /** Where [m] stands in the run going on; null at rest. */
            fun phaseOf(m: Nway.Member) = run?.services?.firstOrNull { it.member.down.id == m.down.id }
            fun reportOf(j: SyncJob?) = j?.let { data.reports.firstOrNull { r -> r.id == it.lastReportId } }
            // The sync whose removals wait for a yes: its preview is where they are confirmed. Songs in doubt wait there until they are settled, not only until the next run.
            fun heldOf(m: Nway.Member) = Nway.waitsAt(data, m)
            // Before the first run the preview has nothing to compare: the question says what would go.
            fun settle(m: Nway.Member, held: SyncJob) = if (status.last > 0) onPreview(held) else exactFor = m.down.id
            // Songs not found or matches to check: the run that left them is where they are reviewed, as from a card.
            fun reviewOf(st: NwayStatus.Member) = st.report?.takeIf { st.status == CardStatus.NOT_FOUND || st.status == CardStatus.TO_CHECK }
                ?: st.notFoundReport
                ?: reportOf(st.member.down)?.takeIf { it.unmatchedTracks.isNotEmpty() || it.reviewTracks.isNotEmpty() }
            @Composable fun row(st: NwayStatus.Member) {
                val m = st.member
                val p = Providers.byId(m.playlist.provider)
                val held = heldOf(m)
                val state = when (st.status) {
                    CardStatus.ERROR -> stringResource(R.string.pill_error)
                    // No internet is not a failure of the service: said as on a card.
                    CardStatus.OFFLINE -> stringResource(R.string.pill_stopped_offline)
                    CardStatus.HELD_BACK -> stringResource(R.string.pill_held_back)
                    CardStatus.TO_CONFIRM -> stringResource(R.string.nway_to_confirm)
                    CardStatus.INCOMPLETE -> stringResource(R.string.pill_incomplete)
                    CardStatus.GOES_ON -> stringResource(R.string.resume_pill)
                    CardStatus.NOT_ADDED -> stringResource(R.string.pill_not_added, st.count)
                    CardStatus.NOT_FOUND -> toFixText(st.count, st.refusedCount, nwayService(m.playlist.provider))
                    CardStatus.TO_CHECK -> toCheckText(st.count)
                    CardStatus.NEVER -> stringResource(R.string.last_run_never)
                    else -> stringResource(if (held != null) R.string.pill_held_back else R.string.pill_ok)
                } + (if (st.notFound > 0 && st.status in setOf(CardStatus.OK, CardStatus.TO_CHECK, CardStatus.EMPTY_SOURCE)) " · " + toFixText(st.notFound, st.refused, nwayService(m.playlist.provider)) else "")
                // As the editor says it: one that receives keeps your additions or is an exact copy; the others' heading says it all.
                val role = if (m.main) null else nwayWay(NwayEdit.modeOf(m))
                val start = kind == NwayKind.FROM_ONE && m.main
                val phase = phaseOf(m)
                val atRest = phase == null || phase.phase == NwayRun.Phase.IDLE
                val part = remember(history, m) { NwayHistory.parts(history, m, 1).firstOrNull() }
                val changes = partWords(part)
                // While it runs each service says where it stands; at rest, its role, how its last run went and what it changed, until the next one.
                val summary = when (phase?.phase) {
                    NwayRun.Phase.NOW -> AnnotatedString(stringResource(R.string.nway_row_now, progressText(running[phase.job?.id])))
                    NwayRun.Phase.DONE -> AnnotatedString(phase.result?.takeIf { it.added > 0 || it.removed > 0 }?.let { stringResource(R.string.nway_row_done_changes, it.added, it.removed) } ?: stringResource(R.string.nway_row_done))
                    NwayRun.Phase.WAITING -> AnnotatedString(stringResource(R.string.nway_row_waiting))
                    NwayRun.Phase.FAILED -> AnnotatedString(stringResource(R.string.nway_row_failed, fixText(m.playlist.provider, userText(ctx, phase.result?.error))))
                    // Its songs after its last run, when that run read it (where the sync starts, they are in its heading).
                    else -> listOfNotNull(
                        role?.let(::AnnotatedString),
                        // "Up to date" is what its mark says already, where there are changes to say.
                        AnnotatedString(state).takeIf { changes == null || held != null || st.status != CardStatus.OK || st.notFound > 0 }, changes,
                        NwayChanges.targetSize(reportOf(m.down))?.takeIf { !start }?.let { AnnotatedString(pluralStringResource(R.plurals.setlists_songs, it, it)) },
                    ).reduce { a, b -> a + AnnotatedString(" · ") + b }
                }
                GroupServiceRow(
                    m, group.name, if (atRest) groupMark(if (st.status != CardStatus.OK) st.status else if (held != null) CardStatus.HELD_BACK else if (st.notFound > 0) CardStatus.NOT_FOUND else CardStatus.OK, part) else null, summary,
                    modifier = Modifier.testTag(groupRowTag(phase?.phase, m.playlist.provider)),
                    onClick = when {
                        phase?.phase == NwayRun.Phase.NOW -> ({ live = phase.job?.id })
                        phase?.phase == NwayRun.Phase.FAILED -> ({ fix(m.playlist.provider) })
                        !atRest -> null
                        part != null -> ({ lastOf = m.down.id })
                        held != null -> ({ settle(m, held) })
                        else -> null
                    },
                    trailing = {
                        when (phase?.phase) {
                            NwayRun.Phase.NOW -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            NwayRun.Phase.DONE -> Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Tones.onSuccessContainer())
                            NwayRun.Phase.FAILED -> Icon(Icons.Filled.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                            NwayRun.Phase.WAITING -> Spacer(Modifier.width(20.dp))
                            else -> {
                                // Where the sync starts is changed in the editor; any other playlist has its one question, here too.
                                val more = stringResource(R.string.more_actions) + " · " + (p?.label(env) ?: m.playlist.provider)
                                if (!start || (onEditAt != null && canEdit)) IconButton(onClick = { if (start) onEditAt?.invoke(NwayOpen.START) else asking = m.down.id }, enabled = !busy, modifier = Modifier.testTag(groupMoreTag(m.playlist.provider))) {
                                    Icon(if (start) Icons.Filled.ChevronRight else Icons.Filled.MoreVert, if (start) stringResource(R.string.nway_choose_start) else more)
                                }
                            }
                        }
                    },
                )
            }
            // A group saved before the rule keeps what it is; what a playlist of it cannot do is said, with the reason.
            remember(members) { NwayEdit.misfits(env, NwayEdit.draftOf(group, members)).map { it.text(env) } }.forEach { NwayNote(it) }
            val states = status.members.sortedBy { st -> ordered.indexOfFirst { it.down.id == st.member.down.id } }
            // What needs the person is above the services, at rest and while it runs: a line each, with the button that settles it.
            val needs = ArrayList<@Composable () -> Unit>()
            for (st in states) {
                val m = st.member
                val provider = m.playlist.provider
                val phase = phaseOf(m)
                if (phase?.phase == NwayRun.Phase.FAILED || (run == null && st.status == CardStatus.ERROR)) needs += {
                    val reason = userText(ctx, if (phase != null) phase.result?.error else st.report?.error)?.takeIf { it.isNotBlank() } ?: stringResource(R.string.pill_error)
                    GroupNeed(m, reason, true, emptyList(), stringResource(if (signedOut(provider)) R.string.sign_in_again else R.string.settings_log), Modifier.testTag(groupRowTag(phase?.phase, provider, pinned = true))) { fix(provider) }
                }
                if (phase != null) continue
                heldOf(m)?.let { held -> needs += {
                    // Why its removals wait and what to do about it, as its last run said it.
                    val why = Nway.waitsWhy(data, m).ifEmpty { if (m.toConfirm) listOf(stringResource(R.string.nway_to_confirm_note)) else emptyList() }
                    val asked = m.toConfirm || Nway.inDoubt(data, m) > 0
                    GroupNeed(m, stringResource(if (asked) R.string.nway_to_confirm else R.string.pill_held_back), false, why, stringResource(if (status.last > 0) R.string.preview else R.string.review_open), Modifier.testTag(groupNeedTag("held", provider))) { settle(m, held) }
                } }
                reviewOf(st)?.let { rep -> needs += {
                    val what = listOfNotNull(
                        rep.unmatchedTracks.takeIf { it.isNotEmpty() }?.let { toFixText(it.size, rep.refusedTracks.size, nwayService(provider)) },
                        rep.reviewTracks.takeIf { it.isNotEmpty() }?.let { toCheckText(it.size) },
                    ).joinToString(" · ").ifEmpty { toFixText(st.notFound, st.refused, nwayService(provider)) }
                    GroupNeed(m, what, false, emptyList(), stringResource(R.string.review_open), Modifier.testTag(groupNeedTag("review", provider))) { onReview(rep.id) }
                } }
                NwayHistory.keptOutNow(NwayHistory.parts(history, m, 2)).takeIf { it > 0 }?.let { n -> needs += {
                    GroupNeed(m, keptOutWords(n), false, emptyList(), stringResource(R.string.show_details), Modifier.testTag(groupNeedTag("kept-out", provider))) { lastOf = m.down.id }
                } }
            }
            if (needs.isNotEmpty()) PrefSection(stringResource(R.string.nway_needs_you), accent = JobColor.ORANGE) { needs.forEach { it() } }
            val (up, down) = states.partition { it.member.main }
            // The songs of the sync, as the card's figure: beside where it starts, or in the heading of those that are equal.
            val hubSongs = groupTracks(group, status.last)
            val lastRead = remember(data.reports, members) { NwayHistory.runs(data.reports, members, 1).lastOrNull()?.sourceCount?.takeIf { it > 0 } }
            // Never run: it holds none yet, and "0 songs" beside full playlists would say they are empty.
            val songs = (hubSongs ?: lastRead)?.takeIf { it > 0 || status.last > 0 }?.let { " · " + pluralStringResource(R.plurals.setlists_songs, it, it) } ?: ""
            // In the editor, as a playlist is added there: it does what is chosen there, and runs as the group does.
            @Composable fun add() { if (onEditAt != null && canEdit) PrefRow(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.nway_add), null, chevron = false, enabled = !busy) { onEditAt(NwayOpen.ADD) } }
            if (kind == NwayKind.FROM_ONE) {
                if (up.isNotEmpty()) PrefSection(stringResource(R.string.nway_starts_here) + songs, accent = JobColor.BLUE) { up.forEach { row(it) } }
                PrefSection(stringResource(R.string.nway_receive), accent = JobColor.BLUE) { down.forEach { row(it) }; add() }
            } else {
                PrefSection(stringResource(R.string.nway_update_each_other) + songs, accent = JobColor.BLUE) { up.forEach { row(it) }; add() }
                if (down.isNotEmpty()) PrefSection(stringResource(R.string.nway_only_receive), accent = JobColor.BLUE) { down.forEach { row(it) } }
            }
            val shown = remember(history) { history.takeLast(NwayHistory.PARTS).reversed() }
            if (shown.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nway_last_runs), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() })
                GroupRunChips(shown, ordered) { b -> runOpen = b.first().id }
            }
            PrefSection(stringResource(R.string.editor_schedule), accent = JobColor.TEAL) {
                // The whole timing, as a card says it, after the saved schedule's name when it follows one.
                PrefRow(Icons.Filled.Schedule, groupScheduleLabel(data, Nway.anchor(data, group) ?: members.firstOrNull()?.down), null, Modifier.testTag(GROUP_SCHEDULE_ROW_TAG)) { pickSchedule = true }
                PrefSwitch(Icons.Filled.Pause, stringResource(R.string.nway_pause), stringResource(R.string.nway_pause_desc), status.paused) { paused ->
                    change { jobsOf().forEach { env.store.upsertJob(it.copy(enabled = !paused)) }; emptyList() }
                }
                PrefRow(Icons.Filled.Delete, stringResource(R.string.nway_delete), null, danger = true, chevron = false, enabled = !busy) { confirmDelete = true }
            }
        }
    }
    members.firstOrNull { it.down.id == lastOf }?.let { m -> remember(history, m) { NwayHistory.parts(history, m) }.takeIf { it.isNotEmpty() }?.let { NwayLastSheet(m, it) { lastOf = null } } }
    history.firstOrNull { b -> b.any { it.id == runOpen } }?.let { b -> GroupRunSheet(b, ordered) { runOpen = null } }
    // One service's run, live, as a sync's card shows its own.
    members.flatMap { listOfNotNull(it.up, it.down) }.firstOrNull { it.id == live }?.let { j -> LiveSheet(j, onReview) { live = null } }
    // The schedule chooser of the sync editors: a saved schedule (linked) or a timing by hand, with its days and time.
    // Every sync of the group takes it in one change of the store, or none does; then their work is set again, as after any change here.
    if (pickSchedule) (Nway.anchor(data, group) ?: members.firstOrNull()?.down)?.let { timing ->
        GroupScheduleDialog(timing, onDismiss = { pickSchedule = false }) { scheduleId, spec ->
            val saved = ManyChange.applyOrSay(ctx) { d -> NwayEdit.scheduled(d, group.id, scheduleId, spec) }
            if (saved) jobsOf().forEach { j -> runCatching { Scheduler.apply(ctx, j) } }
            saved
        }
    }
    fun member(id: String?) = id?.let { members.firstOrNull { m -> m.down.id == it } }
    member(asking)?.let { m ->
        val now = NwayEdit.modeOf(m)
        NwayPlaylistSheet(
            m.playlist.provider, m.playlist.playlistId,
            nwayService(m.playlist.provider) + " · " + playlistDisplayName(m.playlist.playlistId, m.playlist.playlistName, Providers.byId(m.playlist.provider)?.serviceId),
            now, onDismiss = { asking = null },
            // Done at once here, so the two answers that move songs are asked again: an exact copy takes out what is only there, an equal one merges.
            onMode = { to ->
                asking = null
                // Exact already, by a script, with its own songs still waiting: the same answer leads to them, or asks where no run has read them.
                if (to == now && m.toConfirm && status.last > 0) onPreview(m.down)
                else if (to != now || m.toConfirm) when (to) { NwayEdit.Mode.EXACT -> exactFor = m.down.id; NwayEdit.Mode.TWO_WAY -> equalFor = m.down.id; NwayEdit.Mode.KEEP -> setMode(m.down.id, to) }
            },
            onChange = if (onEditAt != null && canEdit) ({ asking = null; onEditAt(NwayOpen.change(m.down.id)) }) else null,
            // The only one that gives stays in: a sync with none would never change.
            onRemove = if (m.main && members.count { it.main } == 1) null else ({ asking = null; removing = m.down.id }),
            onLast = if (NwayHistory.parts(history, m, 1).isEmpty()) null else ({ asking = null; lastOf = m.down.id }),
        )
    }
    member(exactFor)?.let { m ->
        NwayExactConfirm(listOf(nwayService(m.playlist.provider) + " · " + playlistDisplayName(m.playlist.playlistId, m.playlist.playlistName, Providers.byId(m.playlist.provider)?.serviceId)), onDismiss = { exactFor = null }) { exactFor = null; setMode(m.down.id, NwayEdit.Mode.EXACT) }
    }
    member(equalFor)?.let { m ->
        FitDialog(
            onDismissRequest = { equalFor = null },
            title = { Text(nwayService(m.playlist.provider) + " · " + stringResource(R.string.nway_answer_all)) },
            text = { Text(stringResource(R.string.nway_warn_merges)) },
            confirmButton = { TextButton(onClick = { equalFor = null; setMode(m.down.id, NwayEdit.Mode.TWO_WAY) }, modifier = Modifier.testTag(NWAY_EQUAL_OK_TAG)) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { equalFor = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    member(removing)?.let { m ->
        FitDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.nway_remove_target)) },
            text = { Text(stringResource(R.string.nway_remove_member_note)) },
            confirmButton = {
                TextButton(onClick = { removing = null; change { Nway.remove(env, group, m) } }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmDelete) FitDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.nway_delete)) },
        text = { Text(stringResource(R.string.nway_delete_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                scope.launch {
                    // Not saved: the group stays whole, with its key and its list, and the page says so.
                    withContext(Dispatchers.IO) { runCatching { Nway.delete(env, group) } }
                        .onSuccess { ids -> ids.forEach { Scheduler.cancel(ctx, it) }; onClose() }
                        .onFailure { error = it.userMessage(ctx) }
                }
            }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** In the sync editor of a new sync: the way to a group instead. */
@Composable
internal fun NwayEntryCard(onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Hub, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.nway_entry_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.nway_entry_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(1.dp))
        }
    }
}
