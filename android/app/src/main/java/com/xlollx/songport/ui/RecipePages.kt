package com.xlollx.songport.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import com.xlollx.songport.sync.RuleRecipes
import com.xlollx.songport.sync.SearchText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The services a rule can read lists from: the connected ones, the files here, and the other rules when there are any. */
internal fun ruleServices(ctx: android.content.Context, self: String) =
    (Providers.connectors().filter { (!it.requiresAuth || it.isConnected(ctx.env)) && !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM } +
        listOf(LocalFilesProvider) + listOfNotNull(RulesProvider.takeIf { r -> r.lists(ctx.env).any { it.id != self } })).distinctBy { it.id }

internal fun recipeIcon(kind: RuleRecipes.Kind): ImageVector = when (kind) {
    RuleRecipes.Kind.WEEKLY_NEW -> Icons.Filled.AutoAwesome
    RuleRecipes.Kind.TOGETHER -> Icons.Filled.LibraryMusic
    RuleRecipes.Kind.LAST_DAYS -> Icons.Filled.Favorite
    RuleRecipes.Kind.NOT_ARTISTS -> Icons.Filled.Block
    RuleRecipes.Kind.CLEAN -> Icons.Filled.ChildCare
    RuleRecipes.Kind.ALL_LIKES -> Icons.Filled.CalendarMonth
}

/** From this many on, a list of playlists to choose from has a search field over it. */
private const val FIND_FROM = 20

/** Of the playlists of [service], those with what is typed in the field over them, capitals and accents aside; all of them, and no field, while they are few. */
@Composable
internal fun foundAmong(all: List<Playlist>, service: String?): List<Playlist> {
    var typed by rememberSaveable(service) { mutableStateOf("") }
    if (all.size < FIND_FROM) return all
    OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth().testTag("lists_find"), singleLine = true, label = { Text(stringResource(R.string.library_search)) }, leadingIcon = { Icon(Icons.Filled.Search, null) })
    return remember(all, typed) { SearchText.filter(all, typed) { it.name } }
}

/** What a recipe does, or why it cannot be used here and, where this phone has one, the way that can. */
internal fun recipeLine(ctx: android.content.Context, r: RuleRecipes.Recipe): String =
    RuleRecipes.line(ctx.env, r) + if (r.problem != null && ServiceIdeas.quickRouteForSpotify(ctx)) " " + ctx.getString(R.string.spotify_own_playlists_quick) else ""

/** Tools › Playlists by rules: the ready-made ones. One that cannot be used with what is connected says why, and opens nothing. */
@Composable
internal fun RecipeSection(onRecipe: (String) -> Unit) {
    val ctx = LocalContext.current
    val recipes by produceState(emptyList<RuleRecipes.Recipe>()) { value = withContext(Dispatchers.IO) { RuleRecipes.offered(ctx.env) } }
    if (recipes.isEmpty()) return
    // The same recipe for two services is told apart by the service's name.
    val twice = recipes.groupingBy { it.kind }.eachCount()
    PrefSection(stringResource(R.string.recipes_title), Modifier.testTag("recipes"), description = stringResource(R.string.recipes_body), accent = JobColor.TEAL) {
        recipes.forEach { r ->
            val service = r.provider?.takeIf { twice.getValue(r.kind) > 1 }?.let { Providers.byId(it)?.label(ctx.env) }
            PrefRow(recipeIcon(r.kind), RuleRecipes.title(ctx.env, r) + service?.let { " · $it" }.orEmpty(), recipeLine(ctx, r), Modifier.testTag("recipe_" + r.id), enabled = r.problem == null, chevron = r.problem == null) { onRecipe(r.id) }
        }
    }
}

/**
 * One recipe: the lists to choose, on any service, then the rules filled in ([onRules]), which show what
 * comes out and are saved by hand. With nothing to choose the rules open at once.
 */
@Composable
internal fun RecipePage(id: String, snackbar: SnackbarHostState, onClose: () -> Unit, onRules: (RuleList) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val recipe by produceState<RuleRecipes.Recipe?>(null, id) { value = withContext(Dispatchers.IO) { RuleRecipes.find(ctx.env, id) } ?: run { onClose(); null } }
    val r = recipe ?: return ToolLoading(stringResource(R.string.loading))
    ToolInside(RuleRecipes.title(ctx.env, r), onClose)
    val inputs = ListSerializer(RuleInput.serializer())
    // What is ticked, over every service: kept through a rotation.
    var ticked by rememberSaveable(id) { mutableStateOf(Json.encodeToString(inputs, RuleRecipes.suggested(ctx.env, r))) }
    val chosen = remember(ticked) { Json.decodeFromString(inputs, ticked) }
    fun choose(l: List<RuleInput>) { ticked = Json.encodeToString(inputs, l) }
    var busy by remember { mutableStateOf(r.ready && r.problem == null) }
    suspend fun fill() {
        busy = true
        try { onRules(withContext(Dispatchers.IO) { RuleRecipes.rules(ctx.env, r, chosen, java.util.UUID.randomUUID().toString()) }) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) }; if (r.ready) onClose() } finally { busy = false }
    }
    // Never past what cannot be done: said here, before anything is chosen.
    r.problem?.let { return ToolNote(recipeLine(ctx, r)) }
    if (r.ready) { LaunchedEffect(id) { fill() }; return ToolLoading(stringResource(R.string.loading)) }

    Text(RuleRecipes.ask(ctx.env, r), style = MaterialTheme.typography.bodyLarge)
    val services = remember { ruleServices(ctx, "") }
    var service by rememberSaveable { mutableStateOf((r.provider?.takeIf { p -> services.any { it.id == p } } ?: services.firstOrNull()?.id)) }
    var lists by remember(service) { mutableStateOf<List<Playlist>?>(null) }
    var error by remember(service) { mutableStateOf<String?>(null) }
    LaunchedEffect(service) {
        val p = service?.let { Providers.byId(it) } ?: return@LaunchedEffect
        try {
            lists = withContext(Dispatchers.IO) { p.libraryEntries(ctx.env, asTarget = false) + p.playlists(ctx.env) }
                .filter { RuleList("x", "x", listOf(RuleInput(p.id, it.id))).problem() == null && !(r.leavesOut && com.xlollx.songport.sync.ChangingPlaylists.isWeekly(p.serviceId, it.name)) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    val single = r.kind == RuleRecipes.Kind.NOT_ARTISTS || r.kind == RuleRecipes.Kind.CLEAN
    ServicePicker(services, service, { service = it })
    val l = lists?.let { foundAmong(it, service) }
    when {
        error != null -> ToolError(error.orEmpty())
        l == null -> ToolLoading(stringResource(R.string.loading))
        else -> PrefSection(Providers.byId(service.orEmpty())?.label(ctx.env).orEmpty(), Modifier.testTag("recipe_lists"), accent = if (r.leavesOut) JobColor.ORANGE else JobColor.BLUE) {
            l.forEach { pl ->
                val input = RuleInput(service.orEmpty(), pl.id, playlistDisplayName(pl.id, pl.name, service))
                val on = chosen.any { it.provider == input.provider && it.playlistId == input.playlistId }
                PrefRow(null, input.name, pl.trackCount.takeIf { it >= 0 }?.let { stringResource(R.string.tracks_count, it) }, chevron = false, trailing = { Checkbox(on, null) }) {
                    val others = chosen.filterNot { it.provider == input.provider && it.playlistId == input.playlistId }
                    choose(if (on) others else if (single) listOf(input) else others + input)
                }
            }
        }
    }
    if (chosen.isNotEmpty()) Text(stringResource(R.string.recipe_chosen, chosen.size) + " · " + chosen.joinToString(", ") { it.name }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (busy) ToolLoading(stringResource(R.string.loading))
    Button(enabled = !busy && chosen.size >= r.least, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recipe_show"), onClick = { scope.launch { fill() } }) { Text(stringResource(R.string.recipe_show)) }
}
