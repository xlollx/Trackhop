package com.xlollx.songport.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import com.xlollx.songport.sync.RuleRecipes
import com.xlollx.songport.sync.RulesFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Tools › Playlists by rules (sync/RuleList): the ones made, each sent to a service as the source of
 * a sync, and the form of one: the lists it takes from and leaves out, the rules, and what they give now.
 */
@Composable
internal fun RulesPage(snackbar: SnackbarHostState, onNewSync: (SyncJob.() -> SyncJob) -> Unit, asked: String? = null, onAsked: () -> Unit = {}) {
    val ctx = LocalContext.current
    val lists = remember { Store.get(ctx) }.state.collectAsState().value.settings.ruleLists
    // The form open, as it is typed: kept through a rotation, saved nowhere until Save.
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    // A ready-made one (RuleRecipes) being filled in; then its form, which shows what comes out without being asked.
    var recipe by rememberSaveable { mutableStateOf<String?>(null) }
    var fromRecipe by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(asked) { if (asked != null) { recipe = asked; draft = null; onAsked() } }
    fun open(l: RuleList) { draft = Json.encodeToString(RuleList.serializer(), l) }
    // Rules from a file (RulesFile): they fill the form in, and are kept only by its Save.
    val scope = rememberCoroutineScope()
    var fromFile by rememberSaveable { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            try {
                val l = withContext(Dispatchers.IO) { RulesFile.read(ctx.env, rulesFileBytes(ctx, uri), ruleServices(ctx, "")) }
                fromFile = true; open(l)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) } } finally { reading = false }
        }
    }
    val editing = remember(draft) { draft?.let { runCatching { Json.decodeFromString(RuleList.serializer(), it) }.getOrNull() } }
    if (editing != null) return RuleForm(editing, lists.firstOrNull { it.id == editing.id }, snackbar, onChange = ::open, onClose = { draft = null; fromRecipe = false; fromFile = false }, onNewSync, showAtOnce = fromRecipe, fromFile = fromFile)
    recipe?.let { return RecipePage(it, snackbar, onClose = { recipe = null }) { l -> recipe = null; fromRecipe = true; open(l) } }

    Text(stringResource(R.string.rules_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (lists.isEmpty()) ToolEmpty(stringResource(R.string.rules_none), icon = Icons.Filled.FilterList)
    else PrefSection(stringResource(R.string.rules_label), accent = JobColor.BLUE) {
        lists.forEach { l ->
            PrefRow(Icons.Filled.FilterList, l.name, l.from.joinToString(", ") { it.name } + if (l.minus.isEmpty()) "" else " − " + l.minus.joinToString(", ") { it.name }) { open(l) }
        }
    }
    RecipeSection { recipe = it }
    Button(onClick = { open(RuleList(java.util.UUID.randomUUID().toString(), "")) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.rules_new)) }
    // Some phones call a file saved here "octet-stream": every kind can be picked, and what it holds decides.
    OutlinedButton(enabled = !reading, onClick = { pick.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.rules_file_open)) }
    if (reading) ToolLoading(stringResource(R.string.loading))
}

/** The file's bytes, one more than a file of rules can have at most. */
private fun rulesFileBytes(ctx: Context, uri: Uri): ByteArray = (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("empty")).use { from ->
    val out = java.io.ByteArrayOutputStream()
    val piece = ByteArray(16 * 1024)
    while (out.size() <= RulesFile.MAX_BYTES) { val n = from.read(piece); if (n < 0) break; out.write(piece, 0, n) }
    out.toByteArray()
}

@Composable
private fun RuleForm(l: RuleList, kept: RuleList?, snackbar: SnackbarHostState, onChange: (RuleList) -> Unit, onClose: () -> Unit, onNewSync: (SyncJob.() -> SyncJob) -> Unit, showAtOnce: Boolean, fromFile: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = kept != null
    // Which side a list is being added to: "from" or "minus".
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    // The list of a file that is not here and is being chosen, by its place in the rules.
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // What the rules gave when last asked, for the rules as they were then.
    var shown by remember { mutableStateOf<Pair<RuleList, RulesProvider.Outcome>?>(null) }
    // Back with something typed and not saved asks first.
    val leave = rememberDiscardGuard(l != (kept ?: RuleList(l.id, "")), onClose = onClose)
    ToolInside(if (saved) l.name else stringResource(R.string.rules_new), leave)

    fun say(e: Throwable) { scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) } }
    fun save(): RuleList? = runCatching { RulesProvider.save(ctx.env, l) }.onFailure(::say).getOrNull()
    fun preview() {
        val now = l.clean()
        now.problem()?.let { say(IllegalArgumentException(ctx.env.text(it))); return }
        busy = true
        scope.launch {
            try { shown = l to withContext(Dispatchers.IO) { RulesProvider.evaluate(ctx.env, now) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { say(e) } finally { busy = false }
        }
    }
    LaunchedEffect(l.id) { if (showAtOnce && shown == null) preview() }
    adding?.let { side ->
        ListPicker(l.id, onDismiss = { adding = null }) { input ->
            adding = null
            onChange(if (side == "from") l.copy(from = (l.from + input).distinct()) else l.copy(minus = (l.minus + input).distinct()))
        }
    }
    replacing?.let { key ->
        val old = l.lists.firstOrNull { RulesFile.toChoose(it) != null && it.playlistId == key }
        if (old == null) replacing = null
        else ListPicker(l.id, onDismiss = { replacing = null }, wanted = old) { input ->
            replacing = null
            fun List<RuleInput>.put() = map { if (it == old) input else it }.distinct()
            onChange(l.copy(from = l.from.put(), minus = l.minus.put()))
        }
    }
    // What is on the screen, as a file.
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(RulesFile.MIME)) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { com.xlollx.songport.data.DocumentWrite.text(ctx, uri, RulesFile.write(ctx.env, l)) }
                snackbar.showSnackbar(ctx.getString(R.string.csv_exported))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { say(e) }
        }
    }
    if (deleting) FitDialog(
        onDismissRequest = { deleting = false },
        text = { Text(stringResource(R.string.rules_delete_ask, l.name)) },
        confirmButton = { MainButton(danger = true, onClick = { deleting = false; runCatching { RulesProvider.delete(ctx.env, l.id) }.onSuccess { onClose() }.onFailure(::say) }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { QuietButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
    )
    val christmas = listOf<Pair<Boolean?, String>>(null to stringResource(R.string.policy_explicit_any), true to stringResource(R.string.rules_christmas_only), false to stringResource(R.string.rules_christmas_none))
    val explicit = listOf<Pair<Boolean?, String>>(null to stringResource(R.string.policy_explicit_any), true to stringResource(R.string.rules_explicit_only), false to stringResource(R.string.rules_explicit_none))
    val unjudged = listOf(false to stringResource(R.string.rules_unjudged_leave), true to stringResource(R.string.rules_unjudged_keep))
    val orders = RuleList.Order.entries.map { it to stringResource(orderLabel(it)) }
    val match = listOf(false to stringResource(R.string.rules_in_any), true to stringResource(R.string.rules_in_all))
    val shut = { choosing = null }
    when (choosing) {
        "in" -> ChoiceDialog(stringResource(R.string.rules_from), match, l.inAll, shut) { onChange(l.copy(inAll = it)); shut() }
        "explicit" -> ChoiceDialog(stringResource(R.string.policy_explicit), explicit, l.explicit, shut) { onChange(l.copy(explicit = it)); shut() }
        "christmas" -> ChoiceDialog(stringResource(R.string.rules_christmas), christmas, l.christmas, shut) { onChange(l.copy(christmas = it)); shut() }
        "unjudged" -> ChoiceDialog(stringResource(R.string.rules_unjudged), unjudged, l.keepUnjudged, shut) { onChange(l.copy(keepUnjudged = it)); shut() }
        "order" -> ChoiceDialog(stringResource(R.string.rules_order), orders, l.order, shut) { onChange(l.copy(order = it)); shut() }
    }

    if (fromFile) ToolNote(stringResource(R.string.rules_file_opened))
    if (l.lists.any { RulesFile.toChoose(it) != null }) ToolNote(stringResource(R.string.rules_error_choose))
    OutlinedTextField(l.name, { onChange(l.copy(name = it.take(RuleList.MAX_NAME))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.editor_name)) }, singleLine = true)
    // From a recipe the rules are written already: what they give comes first, and they open with a tap.
    var open by rememberSaveable(l.id) { mutableStateOf(!showAtOnce || RuleRecipes.unwritten(l)) }
    val next = @Composable {
        PrefSection(stringResource(R.string.tools_section_move), accent = JobColor.TEAL) {
            // Saved first: the sync reads what is kept, not what is on the screen.
            PrefRow(Icons.Filled.Sync, stringResource(R.string.rules_sync), stringResource(R.string.rules_send_note)) {
                save()?.let { s -> onNewSync { copy(name = s.name, source = PlaylistRef(RulesProvider.SERVICE, s.id, s.name), schedule = Schedule.DAILY, mirrorRemovals = true, followsChanges = RuleRecipes.renews(s)) } }
            }
            PrefRow(Icons.Filled.SaveAlt, stringResource(R.string.rules_file_save), stringResource(R.string.rules_file_note), chevron = false) {
                runCatching { RulesFile.write(ctx.env, l) }.onSuccess { runCatching { saveFile.launch(RulesFile.fileName(l)) }.onFailure(::say) }.onFailure(::say)
            }
            if (!open) PrefRow(Icons.Filled.FilterList, stringResource(R.string.recipe_change_rules), l.from.joinToString(", ") { it.name } + if (l.minus.isEmpty()) "" else " − " + l.minus.joinToString(", ") { it.name }) { open = true }
        }
    }
    if (open) {
        PrefSection(stringResource(R.string.rules_from), accent = JobColor.BLUE) {
            l.from.forEach { i -> InputRow(i, onChoose = { replacing = i.playlistId }) { onChange(l.copy(from = l.from - i)) } }
            PrefRow(Icons.Filled.Add, stringResource(R.string.rules_add_list), chevron = false) { adding = "from" }
            if (l.from.size > 1) PrefRow(Icons.Filled.FilterList, match.first { it.first == l.inAll }.second) { choosing = "in" }
        }
        PrefSection(stringResource(R.string.rules_minus), accent = JobColor.ORANGE) {
            l.minus.forEach { i -> InputRow(i, onChoose = { replacing = i.playlistId }) { onChange(l.copy(minus = l.minus - i)) } }
            PrefRow(Icons.Filled.Remove, stringResource(R.string.rules_add_list), chevron = false) { adding = "minus" }
        }
        PrefSection(stringResource(R.string.rules_only), accent = JobColor.TEAL) {
            PrefBlock(indent = false) {
                Words(R.string.rules_artists, l.artists) { onChange(l.copy(artists = it)) }
                Words(R.string.rules_not_artists, l.notArtists) { onChange(l.copy(notArtists = it)) }
                Words(R.string.library_filter_genre, l.genres) { onChange(l.copy(genres = it)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val year = stringResource(R.string.library_filter_year)
                    Whole("$year: " + stringResource(R.string.library_filter_from), l.yearFrom, 4, Modifier.weight(1f)) { onChange(l.copy(yearFrom = it)) }
                    Whole("$year: " + stringResource(R.string.library_filter_to), l.yearTo, 4, Modifier.weight(1f)) { onChange(l.copy(yearTo = it)) }
                }
                Whole(stringResource(R.string.rules_days), l.addedDays, 4, Modifier.fillMaxWidth()) { onChange(l.copy(addedDays = it)) }
            }
            PrefRow(null, stringResource(R.string.policy_explicit), explicit.first { it.first == l.explicit }.second) { choosing = "explicit" }
            PrefRow(null, stringResource(R.string.rules_christmas), christmas.first { it.first == l.christmas }.second + (if (l.christmas != null) "\n" + stringResource(R.string.rules_christmas_note) else "")) { choosing = "christmas" }
            PrefRow(null, stringResource(R.string.rules_unjudged), unjudged.first { it.first == l.keepUnjudged }.second) { choosing = "unjudged" }
        }
        PrefSection(stringResource(R.string.rules_order), accent = JobColor.PURPLE) {
            PrefRow(null, stringResource(R.string.rules_order), orders.first { it.first == l.order }.second + (if (l.order in RuleList.Order.TEMPOS) "\n" + stringResource(R.string.rules_tempo_note) else "")) { choosing = "order" }
            PrefBlock(indent = false) { Whole(stringResource(R.string.rules_limit), l.limit, 5, Modifier.fillMaxWidth()) { onChange(l.copy(limit = it)) } }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp), onClick = ::preview) { Text(stringResource(R.string.preview)) }
        Button(enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp), onClick = { if (save() != null) onClose() }) { Text(stringResource(R.string.save)) }
    }
    if (!open) next()
    if (busy) ToolLoading(stringResource(R.string.loading))
    shown?.takeIf { it.first == l }?.second?.let { o ->
        val r = o.result
        RulesProvider.notes(ctx.env, o).forEach { ToolNote(it) }
        if (r.tracks.isEmpty()) ToolNote(stringResource(R.string.time_machine_songs, 0))
        androidx.compose.foundation.layout.Box(Modifier.testTag("rules_songs")) { SongList(stringResource(R.string.time_machine_songs, r.tracks.size), r.tracks, JobColor.BLUE) }
        SongList(stringResource(R.string.rules_open, r.unjudged.size), r.unjudged.map { it.track }, JobColor.ORANGE)
    }
    if (open) next()
    if (saved) TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
}

private fun orderLabel(o: RuleList.Order): Int = when (o) {
    RuleList.Order.LISTED -> R.string.rules_order_listed
    RuleList.Order.ADDED_NEW -> R.string.rules_order_added_new
    RuleList.Order.ADDED_OLD -> R.string.rules_order_added_old
    RuleList.Order.YEAR_NEW -> R.string.rules_order_year_new
    RuleList.Order.YEAR_OLD -> R.string.rules_order_year_old
    RuleList.Order.ARTIST -> R.string.rules_order_artist
    RuleList.Order.TITLE -> R.string.rules_order_title
    RuleList.Order.TEMPO_SLOW -> R.string.rules_order_tempo_slow
    RuleList.Order.TEMPO_FAST -> R.string.rules_order_tempo_fast
}

@Composable
private fun InputRow(i: RuleInput, onChoose: () -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    // One a file names and this phone does not have: its service is said when it is here, and a tap chooses.
    val missing = RulesFile.toChoose(i) != null
    val p = if (missing) remember(i) { RulesFile.serviceFor(i, ruleServices(ctx, "")) } else Providers.byId(i.provider)
    val service = p?.label(ctx.env) ?: if (missing) null else i.provider
    PrefRow(null, i.name, if (missing) listOfNotNull(stringResource(R.string.rules_to_choose), service).joinToString(" · ") else service, leading = { if (missing && p == null) Icon(Icons.Filled.FileOpen, null) else ProviderBadge(p, 32.dp) }, trailing = {
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, stringResource(R.string.delete) + ": " + i.name) }
    }, chevron = false, onClick = if (missing) onChoose else null)
}

/** Names separated by commas; what is typed stays as typed, a comma just written included. */
@Composable
private fun Words(label: Int, words: List<String>, onChange: (List<String>) -> Unit) {
    var text by rememberSaveable { mutableStateOf(words.joinToString(", ")) }
    OutlinedTextField(
        text, { text = it; onChange(it.split(',').map { w -> w.trim() }.filter { w -> w.isNotEmpty() }) }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) }, placeholder = { Text(stringResource(R.string.rules_commas)) }, singleLine = true,
    )
}

/** A whole number, empty for "any". */
@Composable
private fun Whole(label: String, n: Int, digits: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    OutlinedTextField(
        if (n > 0) n.toString() else "", { t -> onChange(t.filter { it.isDigit() }.take(digits).toIntOrNull() ?: 0) }, modifier,
        label = { Text(label, maxLines = 1) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

/** A service, then one of its lists a rule can read. [self]: the rules being written, which cannot read themselves. [wanted]: the list of a file this one stands for, whose service comes first. */
@Composable
internal fun ListPicker(self: String, onDismiss: () -> Unit, wanted: RuleInput? = null, onPick: (RuleInput) -> Unit) {
    val ctx = LocalContext.current
    val services = remember { ruleServices(ctx, self) }
    var service by rememberSaveable { mutableStateOf((wanted?.let { RulesFile.serviceFor(it, services) } ?: services.firstOrNull())?.id) }
    var lists by remember(service) { mutableStateOf<List<Playlist>?>(null) }
    var error by remember(service) { mutableStateOf<String?>(null) }
    LaunchedEffect(service) {
        val p = service?.let { Providers.byId(it) } ?: return@LaunchedEffect
        try {
            lists = withContext(Dispatchers.IO) { p.libraryEntries(ctx.env, asTarget = false) + p.playlists(ctx.env) }
                .filter { it.id != self && RuleList("x", "x", listOf(RuleInput(p.id, it.id))).problem() == null }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    SheetDialog(
        onDismissRequest = onDismiss,
        title = { Text(wanted?.let { stringResource(R.string.rules_to_choose) + ": " + it.name } ?: stringResource(R.string.rules_add_list)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ServicePicker(services, service, { service = it })
                val l = lists
                when {
                    error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    l == null -> ToolLoading(stringResource(R.string.loading))
                    else -> l.forEach { pl -> PrefRow(null, pl.name, chevron = false) { onPick(RuleInput(service.orEmpty(), pl.id, pl.name)) } }
                }
            }
        },
        confirmButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
