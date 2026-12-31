package com.xlollx.songport.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.brand
import com.xlollx.songport.sync.HopbackLibrary
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.PlaylistSearch
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat

/*
 * What a new Hopback is made from (the sheet "Make a new Hopback from"): the plays of ONE listening service, with
 * its period, or the libraries of SEVERAL music services, each with the playlists picked. The two never mix: plays
 * and saved songs are counted differently, and the cards say them differently.
 */

/** The value of [Settings.wrappedSource] for a Hopback of the libraries kept in [Settings.hopbackLibraries]. */
internal const val WRAPPED_FROM_LIBRARIES = "libraries"

/** What a new Hopback is made from: one listening [source], or the [libraries] picked (one or more), never both. */
internal data class HopbackSelection(val source: Listening.Source? = null, val libraries: List<Wrapped.LibraryPick> = emptyList()) {
    val isEmpty: Boolean get() = source == null && libraries.isEmpty()

    fun ticked(connector: String): Boolean = libraries.any { it.connector == connector }
    fun pick(connector: String): Wrapped.LibraryPick? = libraries.firstOrNull { it.connector == connector }

    /** [s] alone: picking a listening source clears the libraries. */
    fun listen(s: Listening.Source): HopbackSelection = HopbackSelection(source = s)

    /** [connector]'s library ticked (all of it) or unticked; ticking one clears the listening source. */
    fun toggle(connector: String): HopbackSelection =
        if (ticked(connector)) copy(libraries = libraries.filterNot { it.connector == connector })
        else HopbackSelection(libraries = libraries + Wrapped.LibraryPick(connector))

    /** [p] in place of what was picked on its service (ticked if it was not). */
    fun with(p: Wrapped.LibraryPick): HopbackSelection =
        HopbackSelection(libraries = if (ticked(p.connector)) libraries.map { if (it.connector == p.connector) p else it } else libraries + p)

    /**
     * [st] keeping this choice (and [period] for a listening source that tells it). The libraries picked last stay
     * kept while a listening source is chosen: ticking libraries again brings them back as they were.
     */
    fun saved(st: Settings, period: Listening.Period?): Settings =
        if (source != null) st.copy(wrappedSource = source.serviceId, wrappedPeriod = period?.takeIf { it in source.periods || source.server }?.key ?: st.wrappedPeriod)
        else st.copy(wrappedSource = WRAPPED_FROM_LIBRARIES, hopbackLibraries = libraries)
}

/**
 * The choice kept in the settings ([source], [picks], [skipped]), among what is offered now: the [listening] sources
 * and the [libraries] (connector ids). A library choice whose services are gone falls back to the best listening
 * source; the choices of older versions ("playlists": every service not [skipped]; "library:<id>": one service) are
 * read as libraries, every playlist of each. Nothing chosen: the best listening source, else every library.
 */
internal fun hopbackSelection(
    source: String, picks: List<Wrapped.LibraryPick>, skipped: Set<String>,
    listening: List<Listening.Source>, libraries: List<String>,
): HopbackSelection {
    val offered = libraries.toSet()
    fun whole(ids: List<String>) = HopbackSelection(libraries = ids.map { Wrapped.LibraryPick(it) })
    when {
        source == WRAPPED_FROM_LIBRARIES ->
            picks.filter { it.connector in offered && it.reads }.distinctBy { it.connector }.takeIf { it.isNotEmpty() }?.let { return HopbackSelection(libraries = it) }
        source.startsWith(WRAPPED_FROM_LIBRARY) ->
            source.removePrefix(WRAPPED_FROM_LIBRARY).takeIf { it in offered }?.let { return whole(listOf(it)) }
        source == WRAPPED_FROM_PLAYLISTS -> if (libraries.isNotEmpty()) return whole(Wrapped.chosen(libraries, skipped))
    }
    Listening.choose(listening, Listening.Source.of(source))?.let { return HopbackSelection(source = it) }
    return whole(Wrapped.chosen(libraries, skipped))
}

internal fun hopbackSelection(st: Settings, listening: List<Listening.Source>, libraries: List<String>): HopbackSelection =
    hopbackSelection(st.wrappedSource, st.hopbackLibraries, st.wrappedSkipped, listening, libraries)

// ---------------------------------------------------------------------------------------- words

/**
 * The words that say what a Hopback is made from, in the phone's language ([of]); tests give their own. Its
 * [fromLine] (the first card's eyebrow, the page) and [labelLine] (the label's foot) name each service, and say
 * how many playlists where not all of them were read, and the liked songs only when they were left out.
 */
internal class HopbackWords(
    /** "From your playlists and liked songs on Spotify": one service, all of it. */
    val wholeLibrary: (String) -> String,
    /** "4 playlists". */
    val playlists: (Int) -> String,
    /** "4 playlists, without liked songs". */
    val playlistsNoLiked: (Int) -> String,
    /** "without liked songs": every playlist, no liked songs. */
    val noLiked: String,
    /** "liked songs only". */
    val likedOnly: String,
    /** "Spotify + YouTube Music". */
    val two: (String, String) -> String,
    /** "Spotify + 2 other services". */
    val more: (String, Int) -> String,
    /** "From Spotify". */
    val labelOne: (String) -> String,
    /** "From Spotify and YouTube Music". */
    val labelTwo: (String, String) -> String,
    /** "From Spotify and 2 other services". */
    val labelMore: (String, Int) -> String,
    /** "Spotify (4 playlists)". */
    val labelDetail: (String, String) -> String,
) {
    /** What was read of [p], said after its name; null when all of it was. */
    fun detail(p: Wrapped.Library): String? = when {
        p.whole -> null
        p.playlists == Wrapped.ALL_PLAYLISTS -> noLiked
        p.playlists == 0 && p.liked -> likedOnly
        p.liked -> playlists(p.playlists)
        else -> playlistsNoLiked(p.playlists)
    }

    /** "Spotify · 4 playlists + YouTube Music", or one whole service as always; null for none. */
    fun fromLine(parts: List<Wrapped.Library>): String? {
        if (parts.isEmpty()) return null
        if (parts.size == 1 && parts[0].whole) return wholeLibrary(parts[0].name)
        val f = parts.map { p -> detail(p)?.let { p.name + " · " + it } ?: p.name }
        return when (f.size) { 1 -> f[0]; 2 -> two(f[0], f[1]); else -> more(f[0], f.size - 1) }
    }

    /** "From Spotify (4 playlists) and YouTube Music"; null for none. */
    fun labelLine(parts: List<Wrapped.Library>): String? {
        if (parts.isEmpty()) return null
        val f = parts.map { p -> detail(p)?.let { labelDetail(p.name, it) } ?: p.name }
        return when (f.size) { 1 -> labelOne(f[0]); 2 -> labelTwo(f[0], f[1]); else -> labelMore(f[0], f.size - 1) }
    }

    companion object {
        fun of(ctx: Context): HopbackWords {
            val res = ctx.resources
            return HopbackWords(
                wholeLibrary = { ctx.getString(R.string.discover_wrapped_from_library, it) },
                playlists = { res.getQuantityString(R.plurals.hopback_from_playlists, it, it) },
                playlistsNoLiked = { res.getQuantityString(R.plurals.hopback_from_playlists_no_liked, it, it) },
                noLiked = ctx.getString(R.string.hopback_from_no_liked),
                likedOnly = ctx.getString(R.string.hopback_from_liked_only),
                two = { a, b -> ctx.getString(R.string.hopback_from_two, a, b) },
                more = { a, n -> res.getQuantityString(R.plurals.hopback_from_more, n, a, n) },
                labelOne = { ctx.getString(R.string.hopback_label_from, it) },
                labelTwo = { a, b -> ctx.getString(R.string.hopback_label_from_two, a, b) },
                labelMore = { a, n -> res.getQuantityString(R.plurals.hopback_label_from_more, n, a, n) },
                labelDetail = { a, d -> ctx.getString(R.string.hopback_label_from_detail, a, d) },
            )
        }
    }
}

/** The first card's line for a Hopback of libraries ([Wrapped.parts]); null for one of listening, or with no service. */
internal fun hopbackFromLine(ctx: Context, w: Wrapped.Saved): String? = HopbackWords.of(ctx).fromLine(Wrapped.parts(w))

/** The label's foot line ("From Spotify (4 playlists) and YouTube Music"); null for a Hopback of listening. */
internal fun hopbackLabelLine(ctx: Context, w: Wrapped.Saved): String? = HopbackWords.of(ctx).labelLine(Wrapped.parts(w))

/** A selection's libraries as the lines say them: each service under its [names] label, the playlists picked counted. */
internal fun selectionParts(sel: HopbackSelection, names: Map<String, String>): List<Wrapped.Library> = sel.libraries.map { p ->
    Wrapped.Library(names[p.connector] ?: p.connector, if (p.all) Wrapped.ALL_PLAYLISTS else p.playlists.size, p.liked)
}

/**
 * What a ticked library reads, as its row says it ("all (12) + liked songs", "4 of 23 + liked songs"): [shelf] is what
 * the service offers, null until it is read (then without counts).
 */
internal fun playlistsValue(
    pick: Wrapped.LibraryPick, shelf: HopbackLibrary.Shelf?,
    all: String, allN: (Int) -> String, some: (Int, Int) -> String, none: String, withLiked: (String) -> String, likedOnly: String,
): String {
    val ids = pick.playlists.toHashSet()
    val n = if (pick.all) -1 else shelf?.playlists?.count { it.id in ids } ?: pick.playlists.size
    val base = when {
        pick.all -> shelf?.let { allN(it.playlists.size) } ?: all
        n == 0 -> none
        shelf != null -> some(n, shelf.playlists.size)
        else -> n.toString()
    }
    val liked = pick.liked && (shelf == null || shelf.liked != null)
    return when {
        !liked -> base
        n == 0 -> likedOnly
        else -> withLiked(base)
    }
}

// ---------------------------------------------------------------------------------------- the sheet

/**
 * "Make a new Hopback from": the listening sources (one, with the period) and the libraries (several, each with its
 * playlists' filter), the one choice made last ticked. "Make Hopback" makes it; nothing chosen, it stays grey.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun HopbackSourceSheet(
    listening: List<Pair<Listening.Source, MusicProvider>>,
    libraries: List<MusicProvider>,
    names: Map<String, String>,
    initial: HopbackSelection,
    period: Listening.Period,
    shelf: suspend (MusicProvider) -> HopbackLibrary.Shelf,
    /** What each listening source can tell ([periodsOffered]). */
    offered: Map<Listening.Source, List<Listening.Period>> = emptyMap(),
    onMake: (HopbackSelection, Listening.Period) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var sel by remember { mutableStateOf(initial) }
    var chosen by remember { mutableStateOf(period) }
    var filtering by remember { mutableStateOf<MusicProvider?>(null) }
    val shelves = remember { mutableStateMapOf<String, Result<HopbackLibrary.Shelf>>() }
    var retry by remember { mutableStateOf(0) }
    val ticked = sel.libraries.map { it.connector }
    // What each ticked service offers (its playlists and their counts), read once while the sheet is open.
    LaunchedEffect(ticked, retry) {
        for (id in ticked) {
            if (id in shelves) continue
            val p = libraries.firstOrNull { it.id == id } ?: continue
            launch {
                shelves[id] = try { Result.success(shelf(p)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
            }
        }
    }
    fun told(s: Listening.Source) = Listening.period(s, chosen, offered[s] ?: s.periods)
    val periods = listening.flatMap { offered[it.first] ?: it.first.periods }.filter { it.days > 0 }.distinct().sortedBy { it.days } +
        // All time is a choice too, once a server can tell more than that.
        listOfNotNull(Listening.Period.ALL.takeIf { offered.any { (s, l) -> s.server && l.size > 1 } })
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Text(stringResource(R.string.hopback_new_sheet_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.hopback_new_sheet_sub), style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                if (listening.isNotEmpty()) {
                    SheetHeading(stringResource(R.string.hopback_src_listening), stringResource(R.string.hopback_src_one_at_a_time))
                    // The period counts for the plays only: quiet while libraries are picked.
                    if (periods.size > 1) ToolSegmented(
                        periods.map { periodLabel(ctx, it) }, periods.indexOf(chosen).coerceAtLeast(0),
                        Modifier.fillMaxWidth().padding(bottom = 4.dp).alpha(if (sel.source != null) 1f else 0.55f), quiet = true,
                    ) { chosen = periods[it] }
                    Column(Modifier.selectableGroup()) {
                        listening.forEach { (s, p) ->
                            val on = sel.source == s
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                                    .selectable(selected = on, role = Role.RadioButton) { sel = sel.listen(s) }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ServiceLogo(p, size = 36.dp)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.brand, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(periodLabel(ctx, told(s)), style = MaterialTheme.typography.bodySmall, color = muted)
                                }
                                RadioButton(selected = on, onClick = null)
                            }
                        }
                    }
                    // A personal server keeps a total only: its monthly copies are switched on and off here.
                    if (listening.any { it.first.server }) PlayHistoryChoice()
                    if (libraries.isNotEmpty()) {
                        ToolNote(stringResource(R.string.hopback_src_no_mix), Modifier.padding(top = 4.dp, bottom = 12.dp))
                        HorizontalDivider()
                        Spacer(Modifier.size(12.dp))
                    }
                }
                if (libraries.isNotEmpty()) {
                    SheetHeading(stringResource(R.string.hopback_src_library), stringResource(R.string.hopback_src_several))
                    libraries.forEach { p ->
                        val on = sel.ticked(p.id)
                        val name = names[p.id] ?: p.brand
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                                .toggleable(on, role = Role.Checkbox) { sel = sel.toggle(p.id) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ServiceLogo(p, size = 36.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(stringResource(R.string.hopback_new_from_library), style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                            Checkbox(checked = on, onCheckedChange = null)
                        }
                        val pick = sel.pick(p.id)
                        if (pick != null) {
                            val loaded = shelves[p.id]?.getOrNull()
                            val value = playlistsValueOf(pick, loaded)
                            val label = stringResource(R.string.hopback_src_playlists_label)
                            Row(
                                Modifier.padding(start = 50.dp, bottom = 6.dp).fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable(onClickLabel = label) { filtering = p }.padding(start = 14.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = muted)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                                    color = if (pick.whole) MaterialTheme.colorScheme.onSurface else accent,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted)
                            }
                        }
                    }
                }
            }
            // The summary and the button, always in sight.
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val summary = when {
                    sel.source != null -> listening.firstOrNull { it.first == sel.source }?.second?.brand.orEmpty() + " · " + periodLabel(ctx, told(sel.source!!))
                    sel.libraries.isNotEmpty() -> pluralStringResource(R.plurals.hopback_src_summary, sel.libraries.size, sel.libraries.size)
                    else -> null
                }
                if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = muted)
                ToolPrimaryButton(
                    stringResource(R.string.hopback_src_make), enabled = !sel.isEmpty,
                    onClick = { onMake(sel, sel.source?.let(::told) ?: chosen) },
                )
            }
        }
    }
    filtering?.let { p ->
        val pick = sel.pick(p.id) ?: Wrapped.LibraryPick(p.id)
        PlaylistFilter(
            p.brand, pick, shelves[p.id],
            onRetry = { shelves.remove(p.id); retry++ },
            onDone = { sel = sel.with(it); filtering = null },
            onDismiss = { filtering = null },
        )
    }
}

@Composable
private fun SheetHeading(title: String, hint: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).semantics { heading() })
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun playlistsValueOf(pick: Wrapped.LibraryPick, shelf: HopbackLibrary.Shelf?): String {
    val ctx = LocalContext.current
    return playlistsValue(
        pick, shelf,
        all = ctx.getString(R.string.hopback_src_value_all),
        allN = { ctx.getString(R.string.hopback_src_value_all_n, it) },
        some = { n, of -> ctx.getString(R.string.hopback_src_value_some, n, of) },
        none = ctx.getString(R.string.hopback_src_value_none),
        withLiked = { ctx.getString(R.string.hopback_src_with_liked, it) },
        likedOnly = ctx.getString(R.string.hopback_from_liked_only),
    )
}

// ---------------------------------------------------------------------------------------- the playlists' filter

/**
 * "<Service> playlists", full screen: the liked songs on top as an entry of their own, then the playlists the user
 * made (never those they follow), each with its songs; "All" keeps every playlist as a flag (new ones join by
 * themselves), a playlist unticked turns it into the list of those kept. [state]: what the service offers, null
 * while it is read.
 */
@Composable
private fun PlaylistFilter(
    service: String, pick: Wrapped.LibraryPick, state: Result<HopbackLibrary.Shelf>?,
    onRetry: () -> Unit, onDone: (Wrapped.LibraryPick) -> Unit, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val nf = remember { NumberFormat.getIntegerInstance(discoverLocale(ctx)) }
    var liked by remember { mutableStateOf(pick.liked) }
    var all by remember { mutableStateOf(pick.all) }
    var ids by remember { mutableStateOf(pick.playlists.toSet()) }
    var query by remember { mutableStateOf("") }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shelf = state?.getOrNull()
    val lists = shelf?.playlists.orEmpty().once()
    fun isOn(pl: Playlist) = all || pl.id in ids
    fun current(): Wrapped.LibraryPick {
        val kept = lists.filter { it.id in ids }.map { it.id }
        // Every playlist ticked one by one is "all": a new one joins by itself.
        val everyOne = !all && lists.isNotEmpty() && kept.size == lists.size
        return if (all || everyOne) Wrapped.LibraryPick(pick.connector, true, emptyList(), liked)
        else Wrapped.LibraryPick(pick.connector, false, kept, liked)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) }
                    Text(stringResource(R.string.hopback_filter_title, service), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when {
                    state == null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
                    shelf == null -> Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp)) {
                        ToolError(discoverErrorText(ctx, state.exceptionOrNull() as? Exception ?: Exception()), onRetry = onRetry)
                    }
                    else -> {
                        OutlinedTextField(
                            query, { query = it }, singleLine = true, shape = CircleShape,
                            placeholder = { Text(stringResource(R.string.hopback_filter_search)) },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        )
                        val n = if (all) lists.size else lists.count { it.id in ids }
                        val count = pluralStringResource(R.plurals.hopback_filter_count, n, n, lists.size)
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (liked && shelf.liked != null) stringResource(R.string.hopback_src_with_liked, count) else count,
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { all = true; ids = emptySet() }) { Text(stringResource(R.string.hopback_filter_all)) }
                            TextButton(onClick = { all = false; ids = emptySet() }) { Text(stringResource(R.string.hopback_filter_none)) }
                        }
                        val q = query.trim()
                        val shown = PlaylistSearch.filter(lists, q, { it.ownedByMe }) { it.name }
                        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                            shelf.liked?.takeIf { q.isEmpty() }?.let { l ->
                                item("liked-head") { FilterHeading(stringResource(R.string.hopback_filter_favourites), null) }
                                item("liked") {
                                    FilterRow(l.name, countText(l, nf), liked, cover = { LikedTile() }) { liked = !liked }
                                }
                            }
                            item("lists-head") { FilterHeading(stringResource(R.string.hopback_filter_yours), lists.size.toString()) }
                            items(shown, key = { it.id }) { pl ->
                                FilterRow(pl.name, countText(pl, nf), isOn(pl), cover = { PlaylistTile(pl) }) {
                                    if (all) { all = false; ids = lists.map { it.id }.toSet() - pl.id }
                                    else ids = if (pl.id in ids) ids - pl.id else ids + pl.id
                                }
                            }
                            item("note") { ToolNote(stringResource(R.string.hopback_filter_own_only), Modifier.padding(16.dp)) }
                        }
                        HorizontalDivider()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val total = HopbackLibrary.upTo(shelf, current())
                            val once = stringResource(R.string.hopback_filter_once)
                            val line = total?.let { t ->
                                val res = if (t.plusLiked) R.plurals.hopback_filter_up_to_liked else R.plurals.hopback_filter_up_to
                                pluralStringResource(res, t.songs, nf.format(t.songs)) + " · " + once
                            } ?: once
                            Text(line, style = MaterialTheme.typography.bodySmall, color = muted)
                            ToolPrimaryButton(stringResource(R.string.hopback_filter_done), enabled = current().reads && (liked && shelf.liked != null || n > 0), onClick = { onDone(current()) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun countText(p: Playlist, nf: NumberFormat): String =
    if (p.trackCount >= 0) pluralStringResource(R.plurals.card_tracks, p.trackCount, p.trackCount).replace(p.trackCount.toString(), nf.format(p.trackCount))
    else stringResource(R.string.hopback_filter_no_count)

@Composable
private fun FilterHeading(title: String, trailing: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).semantics { heading() })
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FilterRow(name: String, sub: String, on: Boolean, cover: @Composable () -> Unit, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(on, role = Role.Checkbox) { onToggle() }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cover()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Checkbox(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun LikedTile() {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** A playlist's cover where the service lists one, else a tile. */
@Composable
private fun PlaylistTile(p: Playlist) {
    var bmp by remember(p.imageUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(p.imageUrl) { p.imageUrl?.takeIf { it.isNotBlank() }?.let { bmp = Cards.bitmap(it, 144) } }
    val b = bmp
    if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
    else Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
