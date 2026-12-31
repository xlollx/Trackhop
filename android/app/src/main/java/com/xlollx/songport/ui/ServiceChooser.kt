package com.xlollx.songport.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.providers.*
import com.xlollx.songport.providers.ServiceCatalog.Category
import com.xlollx.songport.providers.ServiceCatalog.Role
import androidx.compose.ui.semantics.Role as SemanticsRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The tag of the chooser's search field (either step's), for the UI tests. */
const val CHOOSER_SEARCH_TAG = "chooser-search"

/** A category's name, as on its card and over its list. */
internal fun categoryName(c: Category): Int = when (c) {
    Category.STREAMING -> R.string.services_group_streaming
    Category.SERVER -> R.string.services_group_servers
    Category.GAMES -> R.string.chooser_cat_games
    Category.RADIO -> R.string.chooser_cat_radio
    Category.PODCASTS -> R.string.chooser_cat_podcasts
    Category.LISTENING -> R.string.chooser_cat_listening
    Category.REGIONAL -> R.string.chooser_cat_regional
    Category.FILES -> R.string.chooser_cat_files
}

/** A category's mark on its card; null is "All, A to Z". */
private fun categoryIcon(c: Category?): ImageVector = when (c) {
    null -> Icons.Outlined.GridView
    Category.STREAMING -> Icons.Outlined.Headphones
    Category.SERVER -> Icons.Outlined.Dns
    Category.GAMES -> Icons.Outlined.SportsEsports
    Category.RADIO -> Icons.Outlined.Radio
    Category.PODCASTS -> Icons.Outlined.Podcasts
    Category.LISTENING -> Icons.Outlined.GraphicEq
    Category.REGIONAL -> Icons.Outlined.Public
    Category.FILES -> Icons.Outlined.Folder
}

private fun areaName(a: ServiceCatalog.Area): Int = when (a) {
    ServiceCatalog.Area.EAST_ASIA -> R.string.chooser_area_east_asia
    ServiceCatalog.Area.SOUTH_ASIA_MIDDLE_EAST -> R.string.chooser_area_india_middle_east
    ServiceCatalog.Area.AFRICA -> R.string.chooser_area_africa
    ServiceCatalog.Area.EUROPE -> R.string.chooser_area_europe
    ServiceCatalog.Area.AMERICAS -> R.string.chooser_area_americas
}

/** The phone's country (the network's, else the language setting's) and language: where regional services are suggested. */
internal fun phoneCountry(ctx: android.content.Context): String? =
    runCatching { ctx.getSystemService(android.telephony.TelephonyManager::class.java)?.networkCountryIso }.getOrNull()?.takeIf { it.isNotBlank() }?.uppercase()
        ?: ctx.resources.configuration.locales[0]?.country?.takeIf { it.isNotBlank() }

internal fun phoneLanguage(ctx: android.content.Context): String? = ctx.resources.configuration.locales[0]?.language

/** The step whose list is every service, A to Z (the other steps are a category's key). */
private const val STEP_ALL = "all"

/** The side margin of the whole chooser. */
private val Gutter = 16.dp

/**
 * What the chooser's rows need to know of the services and the [accounts] at hand, read once and off the main
 * thread ([read]): on a store build each question to a web connector is a call to the plugin, another app that may
 * have to be started first. The rows ask this, never the connectors.
 */
internal class ChooserModel private constructor(
    val families: List<ServiceCatalog.Family>,
    val accounts: List<MusicProvider>,
    private val single: Set<String>,
    private val reasons: Map<String, String>,
    private val words: Map<String, String>,
) {
    /** [m] is among [connectors] and takes no other account. */
    fun taken(m: MusicProvider, connectors: List<String>) = m.id in single && connectors.any { Providers.byId(it)?.serviceId == m.serviceId }
    /** Why a web connector takes no other account here ([WebAccounts.reason]); null when it does, or never could. */
    fun reason(m: MusicProvider): String? = reasons[m.id]
    /** Which account of its service [p] is, in a word ([accountWord]). */
    fun word(p: MusicProvider): String? = words[p.id]

    companion object {
        fun read(ctx: android.content.Context, accounts: List<MusicProvider>) =
            read(addableServices(ctx), accounts, { WebAccounts.reason(ctx, it) }, { accountWord(ctx, it) })

        fun read(services: List<MusicProvider>, accounts: List<MusicProvider>, reason: (MusicProvider) -> String?, word: (MusicProvider) -> String?) = ChooserModel(
            ServiceCatalog.families(services), accounts,
            single = services.filterNot { it.supportsMultipleAccounts }.mapTo(HashSet()) { it.id },
            reasons = services.mapNotNull { s -> reason(s)?.let { s.id to it } }.toMap(),
            words = accounts.mapNotNull { a -> word(a)?.let { a.id to it } }.toMap(),
        )
    }
}

/**
 * "Which service?": the same chooser in Accounts › Add connector ([Role.ADD]) and in the sync editor
 * ([Role.SOURCE], [Role.TARGET]), a page over the screen in two steps.
 *
 * First the kind of service: a search over every service (typing shows the results at once), the
 * accounts connected ("Recent", the ones last used in a sync first), then a card per category with
 * its count (a category with nothing in it has no card) and "All, A to Z". Then that kind's whole
 * list: the services with an account first, then the others, with a search of their own. A service
 * reachable two ways opens its routes. A service that cannot play the role asked stays visible,
 * greyed, with the reason. Only the services this build may offer are listed ([addableServices]).
 *
 * It opens at once, with its title, and fills in when the services have answered ([ChooserModel]).
 *
 * [accounts]: the "Recent" strip (null while they are being read); tapping one hands it to [onAccount] (the editor selects it), or,
 * without one, picks its service like its row. [onPick] gets the way in (the route) to add. With
 * [onAccount], a connected service's row in a list uses its account too (or lists them, with two or
 * more); adding another is the row's own second action. "Connected" means at hand, as on the strip.
 * NewPipe or Grayjay, typed in a search, has a row too ([NewPipeTool.ChooserRow]): no service, its page opens here, over the choice.
 * Back goes up a step; on the first step, and with ✕, the chooser closes. [startKind] opens it on
 * that kind's list, the kinds one Back away.
 */
@Composable
internal fun ServiceChooserDialog(
    role: Role,
    connectors: List<String>,
    accounts: List<MusicProvider>?,
    onDismiss: () -> Unit,
    onPick: (MusicProvider) -> Unit,
    onAccount: ((MusicProvider) -> Unit)? = null,
    startKind: Category? = null,
) {
    val ctx = LocalContext.current
    val model by produceState<ChooserModel?>(null, accounts) {
        if (accounts != null) value = withContext(Dispatchers.IO) { ChooserModel.read(ctx, accounts) }
    }
    val families = model?.families.orEmpty()
    val atHand = model?.accounts.orEmpty()
    val country = remember { phoneCountry(ctx) }
    val language = remember { phoneLanguage(ctx) }
    val order = remember { ServiceCatalog.nameOrder() }
    // Kept across a rotation: what is typed (on each step), the step, the service whose routes are open.
    var query by rememberSaveable { mutableStateOf("") }
    var step by rememberSaveable { mutableStateOf(startKind?.key) }
    var stepQuery by rememberSaveable { mutableStateOf("") }
    var familyName by rememberSaveable { mutableStateOf<String?>(null) }
    // The service whose accounts are open (the sync editor, a service with two accounts or more).
    var accountsFor by rememberSaveable { mutableStateOf<String?>(null) }
    // The truck games' radio file is no service: a row in Games (when adding) that opens its export.
    var truckRadio by rememberSaveable { mutableStateOf(false) }
    // Playlists for NewPipe (n:) or Grayjay (g:), from its row in a search: a page of the chooser, so what the sync editor under it holds stays as it is.
    var newPipe by rememberSaveable { mutableStateOf<String?>(null) }
    // The accounts at hand (signed in, or needing no sign-in), as on the strip: what "Connected" means in a kind's list.
    val connectedIds = remember(atHand) { atHand.mapTo(HashSet()) { it.serviceId } }
    // The strip's order: the ones last used in a sync first.
    val recent = remember(atHand) { ServiceCatalog.recent(atHand, ServiceCatalog.lastUsed(Store.get(ctx).data.jobs)) { it.id } }

    fun taken(m: MusicProvider) = model?.taken(m, connectors) == true
    // A web connector that would take another account but cannot here opens its route, where the line under it says why.
    fun explained(f: ServiceCatalog.Family) = f.members.all(::taken) && f.members.any { model?.reason(it) != null }
    val word: (MusicProvider) -> String? = { model?.word(it) }
    fun usable(f: ServiceCatalog.Family) = f.members.filter { ServiceCatalog.reason(it, role) == null }
    // Deezer without its official route opens its routes too, where the line says why.
    fun opensRoutes(f: ServiceCatalog.Family) =
        !(f.members.size == 1 && usable(f).size == 1 && !explained(f) && !(f.name == "Deezer" && deezerOfficialWithheld(ctx)))
    fun open(f: ServiceCatalog.Family) {
        if (opensRoutes(f)) familyName = f.name else onPick(usable(f)[0])
    }
    fun familyOf(p: MusicProvider) = families.firstOrNull { f -> f.members.any { it.serviceId == p.serviceId } }
    fun accountsOf(f: ServiceCatalog.Family) = atHand.filter { p -> f.members.any { it.serviceId == p.serviceId } }
    // The sync editor: a connected service's row uses its account (one), or lists them (several); adding one more is the row's second action.
    fun usableAccounts(f: ServiceCatalog.Family) = if (onAccount == null) emptyList() else accountsOf(f).filter { ServiceCatalog.reason(it, role) == null }
    fun canAdd(f: ServiceCatalog.Family) = usable(f).isNotEmpty() && (!f.members.all(::taken) || explained(f))
    fun useConnected(f: ServiceCatalog.Family) {
        val mine = usableAccounts(f)
        when {
            mine.size == 1 -> onAccount?.invoke(mine[0])
            mine.size > 1 -> accountsFor = f.name
            else -> open(f)
        }
    }
    fun back() {
        when {
            newPipe != null -> newPipe = null
            familyName != null -> familyName = null
            accountsFor != null -> accountsFor = null
            step != null -> { step = null; stepQuery = "" }
            else -> onDismiss()
        }
    }
    val row: @Composable (ServiceCatalog.Family, Boolean) -> Unit = { f, showCategory ->
        val mine = usableAccounts(f)
        if (mine.isNotEmpty()) FamilyRow(
            f, role, ::taken, explained(f), showCategory, accountsOf(f), word, opensRoutes = mine.size > 1, usesAccount = true,
            onAddAnother = if (canAdd(f)) ({ open(f) }) else null,
        ) { useConnected(f) }
        else FamilyRow(f, role, ::taken, explained(f), showCategory, accountsOf(f), word, opensRoutes(f)) { open(f) }
    }

    if (truckRadio) SheetDialog(
        onDismissRequest = { truckRadio = false },
        title = { Text(stringResource(R.string.chooser_truck_radio)) },
        text = { TruckRadioSection() },
        confirmButton = { MainButton(onClick = { truckRadio = false }) { Text(stringResource(R.string.ok)) } },
    )
    // A page over the screen. Back goes up a step at once; a dismissal from outside only once it is sure it was not the Home gesture.
    Dialog(onDismissRequest = rememberStayingDismiss(onDismiss), properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler { back() }
        // The keyboard shrinks the page, so the end of the list stays above it.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
        // Before Android 14 a window as tall as its content is measured from the screen's size in dp first, a pixel
        // narrower than it is (1079 of 1080), then at its own: the page was laid out again at every frame while it was
        // open. The page fills the window anyway, so the window is said to be whole.
        if (android.os.Build.VERSION.SDK_INT < 34) DisposableEffect(window) {
            window?.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT)
            onDispose { }
        }
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold { padding ->
                Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
                    val screen = newPipe ?: familyName?.let { "f:$it" } ?: accountsFor?.let { "a:$it" } ?: step?.let { "c:$it" } ?: ""
                    AnimatedContent(
                        targetState = screen,
                        // A tablet or a landscape phone: a readable column in the middle.
                        modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
                        transitionSpec = {
                            val forward = depth(targetState) >= depth(initialState)
                            (slideInHorizontally(tween(240)) { w -> if (forward) w / 8 else -w / 8 } + fadeIn(tween(240)))
                                .togetherWith(slideOutHorizontally(tween(180)) { w -> if (forward) -w / 8 else w / 8 } + fadeOut(tween(180)))
                        },
                        label = "chooser-step",
                    ) { key ->
                        val chosen = key.takeIf { it.startsWith("f:") }?.removePrefix("f:")?.let { n -> families.firstOrNull { it.name == n } }
                        val owner = key.takeIf { it.startsWith("a:") }?.removePrefix("a:")?.let { n -> families.firstOrNull { it.name == n } }
                        when {
                            model == null -> ChooserOpening(role, onDismiss)
                            chosen != null -> RoutesStep(chosen, role, ::taken, { model?.reason(it) }, onBack = { familyName = null }, onClose = onDismiss, onPick = onPick)
                            key == "n:" || key == "g:" -> NewPipeStep(key == "g:", atHand.filter { it.requiresAuth }, onBack = { newPipe = null }, onClose = onDismiss)
                            owner != null -> AccountsStep(
                                owner, usableAccounts(owner), word, onBack = { accountsFor = null }, onClose = onDismiss,
                                onAccount = { p -> onAccount?.invoke(p) }, onAddAnother = if (canAdd(owner)) ({ open(owner) }) else null,
                            )
                            key.startsWith("c:") -> {
                                val cat = Category.of(key.removePrefix("c:"))
                                CategoryStep(
                                    category = cat, families = families, connectedIds = connectedIds, country = country, language = language, order = order,
                                    query = stepQuery, onQuery = { stepQuery = it }, onBack = { step = null; stepQuery = "" }, onClose = onDismiss, row = row, onNewPipe = { grayjay -> newPipe = if (grayjay) "g:" else "n:" },
                                    truckRadio = if (role == Role.ADD && cat == Category.GAMES) ({ truckRadio = true }) else null,
                                    // No Deezer at all (Play build without the connectors): why, in a line, where it would be.
                                    deezerWhy = (cat == null || cat == Category.STREAMING) && families.none { it.name == "Deezer" } && deezerOfficialWithheld(ctx),
                                )
                            }
                            else -> KindsStep(
                                role = role, families = families, query = query, onQuery = { query = it }, onClose = onDismiss, row = row, onNewPipe = { grayjay -> newPipe = if (grayjay) "g:" else "n:" },
                                accounts = recent, word = word,
                                accountEnabled = { p ->
                                    val family = familyOf(p)
                                    ServiceCatalog.reason(p, role) == null && (onAccount != null || (family != null && (!family.members.all(::taken) || explained(family))))
                                },
                                onAccountTap = { p -> if (onAccount != null) onAccount(p) else familyOf(p)?.let(::open) },
                                onCategory = { step = it?.key ?: STEP_ALL; stepQuery = "" },
                                // The user's own services are only read: never offered where a target is chosen.
                                missing = if (role == Role.TARGET || !DiyEntries.shown) null else ({
                                    DiyEntries.ChooserRow(
                                        onAdded = { id -> Providers.byId(id)?.takeIf { onAccount != null }?.let { onAccount?.invoke(it) } ?: onDismiss() },
                                        onKnown = { id -> Providers.byId(id)?.let(onPick) },
                                    )
                                }),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** How deep a step is: the kinds, a kind's list, a service's routes. */
private fun depth(screen: String) = when {
    screen.startsWith("f:") || screen.startsWith("n:") || screen.startsWith("g:") -> 3
    screen.startsWith("a:") -> 2
    screen.startsWith("c:") -> 1
    else -> 0
}

/** The chooser's title and what the choice is for. */
@Composable
private fun ChooserTitle(role: Role) {
    Column(Modifier.padding(horizontal = Gutter + 4.dp)) {
        Text(
            stringResource(R.string.connector_pick_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(when (role) { Role.ADD -> R.string.chooser_for_add; Role.SOURCE -> R.string.chooser_for_source; Role.TARGET -> R.string.chooser_for_target }),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Step one before the services have answered: its title where it will stay, and that something is coming. */
@Composable
private fun ChooserOpening(role: Role, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
        }
        ChooserTitle(role)
        Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
    }
}

/** Step one: the title, the search over everything, the accounts at hand, the kinds of service. */
@Composable
private fun KindsStep(
    role: Role,
    families: List<ServiceCatalog.Family>,
    query: String,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
    row: @Composable (ServiceCatalog.Family, Boolean) -> Unit,
    onNewPipe: (Boolean) -> Unit,
    accounts: List<MusicProvider>,
    word: (MusicProvider) -> String?,
    accountEnabled: (MusicProvider) -> Boolean,
    onAccountTap: (MusicProvider) -> Unit,
    onCategory: (Category?) -> Unit,
    /** The last row of all, whatever is typed: the way to a service that is not in the list. */
    missing: (@Composable () -> Unit)? = null,
) {
    val counts = remember(families) { ServiceCatalog.counts(families) }
    val large = ServiceCatalog.LARGE.filter { it in counts }
    // The small cards: the other kinds, then every service A to Z (null).
    val small: List<Category?> = counts.keys.filter { it !in large } + listOf(null)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "title") { ChooserTitle(role) }
            item(key = "search") {
                ChooserSearch(query, onQuery, pluralStringResource(R.plurals.chooser_search, families.size, families.size), Modifier.padding(horizontal = Gutter, vertical = 16.dp))
            }
            if (query.isNotBlank()) {
                // Typing: results from every category at once, each saying where it belongs.
                val hits = ServiceCatalog.search(families, query)
                val newPipe = NewPipeTool.named(query)
                if (hits.isEmpty() && !newPipe) item(key = "none") { NoResults(query) }
                items(hits, key = { "hit:" + it.name }) { row(it, true) }
                if (newPipe) item(key = "newpipe") { NewPipeTool.ChooserRow(query, onNewPipe) }
            } else {
                if (accounts.isNotEmpty()) {
                    item(key = "recent-head") {
                        SectionHeader(stringResource(R.string.chooser_recent), side = pluralStringResource(R.plurals.chooser_accounts, accounts.size, accounts.size))
                    }
                    item(key = "recent") { RecentStrip(accounts, word, accountEnabled, onAccountTap) }
                }
                item(key = "add-head") {
                    SectionHeader(stringResource(R.string.chooser_add_new), side = pluralStringResource(R.plurals.sched_services, families.size, families.size))
                }
                if (large.isNotEmpty()) item(key = "large") {
                    // Measured here, outside the row that makes both cards as tall as each other.
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val cardWidth = (maxWidth - Gutter * 2 - 12.dp) / 2
                        CardRow {
                            large.forEach { c ->
                                val members = families.filter { it.category == c }
                                LargeCard(c, members.size, members.map { it.lead }, cardWidth, Modifier.weight(1f)) { onCategory(c) }
                            }
                            if (large.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                small.chunked(2).forEachIndexed { i, pair ->
                    item(key = "small-$i") {
                        CardRow {
                            pair.forEach { c -> SmallCard(c, c?.let { counts[it] } ?: families.size, Modifier.weight(1f)) { onCategory(c) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (missing != null) item(key = "missing") { missing() }
        }
    }
}

/** Step two: one kind's whole list (or every service A to Z), the ones with an account first, with a search of its own. */
@Composable
private fun CategoryStep(
    category: Category?,
    families: List<ServiceCatalog.Family>,
    connectedIds: Set<String>,
    country: String?,
    language: String?,
    order: Comparator<String>,
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    row: @Composable (ServiceCatalog.Family, Boolean) -> Unit,
    onNewPipe: (Boolean) -> Unit,
    truckRadio: (() -> Unit)?,
    deezerWhy: Boolean,
) {
    val rows = remember(families, category) { ServiceCatalog.rows(families, category, order) }
    val (connected, rest) = remember(rows, connectedIds) { ServiceCatalog.splitConnected(rows, connectedIds) }
    // All, A to Z: each row says its kind, as search results do.
    val showCategory = category == null
    val title = stringResource(category?.let { categoryName(it) } ?: R.string.chooser_all_az)
    val counted = pluralStringResource(R.plurals.sched_services, rows.size, rows.size)
    val subtitle = if (connected.isEmpty()) counted else counted + " · " + pluralStringResource(R.plurals.chooser_connected_count, connected.size, connected.size)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
        }
        ChooserSearch(query, onQuery, pluralStringResource(R.plurals.chooser_search, rows.size, rows.size), Modifier.padding(horizontal = Gutter, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (query.isNotBlank()) {
                val hits = ServiceCatalog.searchIn(families, category, query, order)
                val newPipe = NewPipeTool.named(query)
                if (hits.isEmpty() && !newPipe) item(key = "none") { NoResults(query) }
                items(hits, key = { "hit:" + it.name }) { row(it, showCategory) }
                if (newPipe) item(key = "newpipe") { NewPipeTool.ChooserRow(query, onNewPipe) }
            } else {
                if (connected.isNotEmpty()) {
                    item(key = "connected-head") { SectionHeader(stringResource(R.string.connected), count = connected.size) }
                    items(connected, key = { "on:" + it.name }) { row(it, showCategory) }
                }
                if (category == Category.REGIONAL) {
                    // The ones at home here first, then by area.
                    ServiceCatalog.sections(rest, Category.REGIONAL, country, language).forEachIndexed { i, s ->
                        item(key = "area-$i") {
                            SectionHeader(
                                when {
                                    s.suggested -> stringResource(R.string.chooser_suggested_here)
                                    s.area != null -> stringResource(areaName(s.area!!))
                                    else -> stringResource(if (connected.isEmpty()) R.string.chooser_cat_regional else R.string.chooser_not_connected)
                                },
                                side = if (s.suggested) country?.let { java.util.Locale("", it).displayCountry }.orEmpty() else "",
                                count = s.families.size,
                            )
                        }
                        items(s.families, key = { "off:" + it.name }) { row(it, false) }
                    }
                } else if (rest.isNotEmpty()) {
                    if (connected.isNotEmpty()) item(key = "rest-head") { SectionHeader(stringResource(R.string.chooser_not_connected), count = rest.size) }
                    items(rest, key = { "off:" + it.name }) { row(it, showCategory) }
                }
                if (truckRadio != null) item(key = "truck") { TruckRadioRow(truckRadio) }
                if (deezerWhy) item(key = "deezer-why") { Box(Modifier.padding(horizontal = Gutter)) { DeezerWhyRow(official = false) } }
            }
        }
    }
}

/** The sync editor: a service with several accounts here, each to use as it is, and one more to add. */
@Composable
private fun AccountsStep(
    owner: ServiceCatalog.Family, accounts: List<MusicProvider>, word: (MusicProvider) -> String?, onBack: () -> Unit, onClose: () -> Unit,
    onAccount: (MusicProvider) -> Unit, onAddAnother: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) }
            Box(Modifier.padding(start = 4.dp).clearAndSetSemantics {}) { ServiceLogo(owner.lead, 40.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(owner.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                Text(pluralStringResource(R.plurals.chooser_accounts, accounts.size, accounts.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = Gutter, end = Gutter, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(accounts, key = { it.id }) { p -> RecentTile(p, word(p), true, Modifier.fillMaxWidth()) { onAccount(p) } }
            if (onAddAnother != null) item(key = "add") {
                TextButton(onClick = onAddAnother, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.account_add))
                }
            }
        }
    }
}

/** A service reachable two ways: each way on its own large card, saying what it asks and what it is; the easiest first. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RoutesStep(chosen: ServiceCatalog.Family, role: Role, taken: (MusicProvider) -> Boolean, why: (MusicProvider) -> String?, onBack: () -> Unit, onClose: () -> Unit, onPick: (MusicProvider) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) }
            Box(Modifier.padding(start = 4.dp).clearAndSetSemantics {}) { ServiceLogo(chosen.lead, 40.dp) }
            Spacer(Modifier.width(12.dp))
            WholeWords(chosen.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() })
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Gutter).padding(bottom = 24.dp)) {
            if (chosen.members.size > 1) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.connector_pick_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                HelpButton(Helps.routes)
            }
            chosen.members.sortedBy { if (it.route == MusicProvider.Route.EASY) 0 else 1 }.forEach { s ->
                val isTaken = taken(s)
                val reason = ServiceCatalog.reason(s, role)
                val enabled = !isTaken && reason == null
                Row(
                    Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 72.dp).clip(ToolCardShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(enabled = enabled, role = SemanticsRole.Button) { onPick(s) }.alpha(if (enabled) 1f else 0.6f)
                        .padding(start = 18.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            s.route?.let { r ->
                                // Both routes wear the lock: the quick one signs in on the service's own page too.
                                StatusPill(stringResource(if (r == MusicProvider.Route.EASY) R.string.route_easy else R.string.route_official), if (r == MusicProvider.Route.EASY) Tone.Ok else Tone.Accent, Icons.Filled.Lock)
                            } ?: WholeWords(s.displayName, style = MaterialTheme.typography.titleMedium)
                            if (!s.canWrite) Text(stringResource(R.string.read_only), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (s.experimental || s.alpha || s.beta) Text(stringResource(if (s.experimental) R.string.experimental else if (s.alpha) R.string.alpha else R.string.beta), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (isTaken) Text(stringResource(R.string.connected), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        s.routeNoteRes?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
                        if (reason != null) Text(stringResource(R.string.chooser_cannot_target), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                        // A web connector that would take another account, but cannot here: why, in a line.
                        if (isTaken) why(s)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary) }
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Deezer with its web route only: why the official one is missing, where its card was.
            if (chosen.name == "Deezer" && chosen.members.none { it is com.xlollx.songport.providers.DeezerProvider } && deezerOfficialWithheld(ctx)) DeezerWhyRow(official = true)
        }
    }
}

/** Playlists for NewPipe or Grayjay ([NewPipeTool]), as from the File playlists. */
@Composable
private fun NewPipeStep(grayjay: Boolean, connected: List<MusicProvider>, onBack: () -> Unit, onClose: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) }
                Text(stringResource(if (grayjay) NewPipeTool.grayjayTitle else NewPipeTool.title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Gutter).padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { NewPipeTool.Page(connected, snackbar, grayjay) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/** The search field of a step: rounded, filled, the count of what it searches in its hint. */
@Composable
private fun ChooserSearch(value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    OutlinedTextField(
        value = value, onValueChange = onValue, singleLine = true,
        modifier = modifier.fillMaxWidth().testTag(CHOOSER_SEARCH_TAG),
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = RoundedCornerShape(28.dp),
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (value.isNotEmpty()) ({
            IconButton(onClick = { onValue("") }) { Icon(Icons.Filled.Close, stringResource(R.string.chooser_clear_search)) }
        }) else null,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = fill, unfocusedContainerColor = fill, unfocusedBorderColor = Color.Transparent),
    )
}

@Composable
private fun NoResults(query: String) {
    Text(
        stringResource(R.string.chooser_no_results, query.trim()),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Gutter + 4.dp, vertical = 12.dp),
    )
}

/** A block's title, in the accent, with its count in a badge and, at the end, a word on it. */
@Composable
private fun SectionHeader(title: String, side: String = "", count: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter + 4.dp, end = Gutter + 4.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        WholeWords(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f, fill = side.isNotEmpty()).semantics { heading() })
        if (count != null) Text(
            count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (side.isNotEmpty()) Text(side, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Two cards side by side, as tall as each other. */
@Composable
private fun CardRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = Gutter, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/**
 * Streaming or Your server: a large card with its count and a few of its logos stacked, over a record
 * in the colour of its first service (grooves and all on Vinyl, a soft disc elsewhere).
 */
@Composable
private fun LargeCard(c: Category, count: Int, logos: List<MusicProvider>, width: Dp, modifier: Modifier, onClick: () -> Unit) {
    val card = MaterialTheme.colorScheme.surfaceContainerHigh
    val tint = logos.firstNotNullOfOrNull { it.brandColor }?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    val grooves = LocalThemeLook.current.material == Material.VINYL
    val line = MaterialTheme.colorScheme.onSurface
    Surface(onClick = onClick, modifier = modifier.fillMaxHeight().semantics { role = SemanticsRole.Button }, shape = RoundedCornerShape(24.dp), color = card) {
        Box(Modifier.drawBehind { record(tint, line, grooves) }) {
            Column(Modifier.padding(16.dp)) {
                Icon(categoryIcon(c), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Spacer(Modifier.height(14.dp))
                WholeWords(stringResource(categoryName(c)), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                WholeWords(pluralStringResource(R.plurals.sched_services, count, count), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                LogoStack(logos, card, width - 32.dp)
            }
        }
    }
}

/** A record in the card's top corner, partly off it: the label in [tint], with grooves when [grooves]. */
private fun DrawScope.record(tint: Color, line: Color, grooves: Boolean) {
    val r = 44.dp.toPx()
    val inset = 22.dp.toPx()
    val c = Offset(if (layoutDirection == LayoutDirection.Rtl) inset else size.width - inset, inset)
    if (grooves) {
        val stroke = Stroke(1.dp.toPx())
        var gr = r
        while (gr > r * 0.45f) { drawCircle(line.copy(alpha = 0.06f), gr, c, style = stroke); gr -= 4.dp.toPx() }
        drawCircle(tint.copy(alpha = 0.35f), r * 0.42f, c)
        drawCircle(line.copy(alpha = 0.10f), 2.dp.toPx(), c)
    } else {
        drawCircle(tint.copy(alpha = 0.14f), r * 0.7f, c)
    }
}

/** Up to four logos overlapping, each with a ring of the card's colour, then "+N" for the rest. Decoration: the card says its count. */
@Composable
private fun LogoStack(logos: List<MusicProvider>, card: Color, width: Dp) {
    // As many as fit beside "+N" on a narrow card (a 360dp phone, large type): never pushed off it.
    val fit = (((width - 32.dp - 44.dp) / 18.dp).toInt() + 1).coerceIn(1, 4)
    val shown = logos.take(fit)
    Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
        Box {
            shown.forEachIndexed { i, p ->
                Box(Modifier.padding(start = (18 * i).dp).size(32.dp).clip(CircleShape).background(card), contentAlignment = Alignment.Center) { ServiceLogo(p, 28.dp) }
            }
        }
        if (logos.size > shown.size) Text(
            "+" + (logos.size - shown.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** One of the other kinds, or "All, A to Z" (null): its mark, its name and its count. */
@Composable
private fun SmallCard(c: Category?, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier.fillMaxHeight().semantics { role = SemanticsRole.Button },
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(categoryIcon(c), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                WholeWords(stringResource(c?.let { categoryName(it) } ?: R.string.chooser_all_az), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                WholeWords(pluralStringResource(R.plurals.sched_services, count, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * The accounts at hand, in a row that scrolls sideways: sized so the next one always shows in part
 * under a fade at the edge, with dots below saying how far along the row is.
 */
@Composable
private fun RecentStrip(accounts: List<MusicProvider>, word: (MusicProvider) -> String?, enabled: (MusicProvider) -> Boolean, onClick: (MusicProvider) -> Unit) {
    val state = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // About two and a third tiles across: the third peeks out, so the row reads as one that goes on.
        val tile = ((maxWidth - Gutter * 2) / 2.35f).coerceIn(140.dp, 220.dp)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = Gutter),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().edgeFade(state),
        ) {
            items(accounts, key = { it.id }) { p -> RecentTile(p, word(p), enabled(p), Modifier.width(tile)) { onClick(p) } }
        }
    }
    PageDots(state, accounts.size)
}

/** The row's ends fade out where there is more to scroll to (read while drawing: scrolling only redraws). */
private fun Modifier.edgeFade(state: LazyListState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val w = 36.dp.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        val right = if (rtl) state.canScrollBackward else state.canScrollForward
        val left = if (rtl) state.canScrollForward else state.canScrollBackward
        if (right) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width), blendMode = BlendMode.DstIn)
        if (left) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w), blendMode = BlendMode.DstIn)
    }

/** How far along the row is, as dots (at most eight); none when it all fits. Decoration: TalkBack reads the tiles themselves. */
@Composable
private fun PageDots(state: LazyListState, total: Int) {
    val pages by remember(state, total) {
        derivedStateOf {
            val info = state.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            // Every tile is as wide as the others: the row's length and the viewport give the pages, and how far it
            // has scrolled (a continuous count of pixels) which one is on show. Nothing here depends on which tiles
            // happen to be wholly in view, which changes at every step of a swipe.
            if (first == null) 1 to 0
            else recentDots(
                total = total, tile = first.size.toFloat(), gap = info.mainAxisItemSpacing.toFloat(),
                viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat(),
                padding = (info.beforeContentPadding + info.afterContentPadding).toFloat(),
                scrolled = state.firstVisibleItemIndex * (first.size + info.mainAxisItemSpacing).toFloat() + state.firstVisibleItemScrollOffset,
            )
        }
    }
    val (n, at) = pages
    if (n > 1) Row(Modifier.fillMaxWidth().padding(top = 10.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.Center) {
        repeat(n) { i ->
            Box(
                Modifier.padding(horizontal = 3.dp).size(width = if (i == at) 20.dp else 12.dp, height = 3.dp).clip(RoundedCornerShape(50))
                    .background(if (i == at) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

/**
 * The dots under a row of [total] tiles [tile] wide, [gap] apart, seen through a [viewport] (with [padding] at its two
 * ends together), scrolled by [scrolled] pixels: how many (a page is the whole tiles that fit; at most [max]) and which
 * one is lit (the share of the scroll done, rounded: the first at the start, the last at the end). Steady while a
 * swipe goes: it only moves forward as the row does.
 */
internal fun recentDots(total: Int, tile: Float, gap: Float, viewport: Float, padding: Float, scrolled: Float, max: Int = 8): Pair<Int, Int> {
    if (total <= 0 || tile <= 0f) return 1 to 0
    val perPage = ((viewport - padding + gap) / (tile + gap)).toInt().coerceAtLeast(1)
    val n = ((total + perPage - 1) / perPage).coerceIn(1, max)
    val length = total * tile + (total - 1) * gap + padding
    val range = (length - viewport).coerceAtLeast(0f)
    if (n == 1 || range <= 0f) return 1 to 0
    val f = (scrolled / range).coerceIn(0f, 1f)
    return n to kotlin.math.round(f * (n - 1)).toInt()
}

/** An account at hand: its logo with the colour the user gave it, the service, and which account. */
@Composable
private fun RecentTile(p: MusicProvider, which: String?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.alpha(if (enabled) 1f else 0.45f).semantics { role = SemanticsRole.Button },
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 9.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clearAndSetSemantics {}) { ServiceLogo(p, 40.dp, ring = accountRing(p.id)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                WholeWords(p.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = if (LocalDensity.current.fontScale < LARGE_NAMES) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (which != null) Text(which, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Which account of its service [p] is, in a word: the name the user gave it, else the account's own; null when nothing tells it apart. */
private fun accountWord(ctx: android.content.Context, p: MusicProvider): String? {
    val label = p.label(ctx)
    val own = when {
        label.startsWith(p.displayName + " · ") -> label.removePrefix(p.displayName + " · ")
        label != p.displayName -> label
        else -> runCatching { p.accountName(ctx) }.getOrNull()
    }
    return own?.takeIf { it.isNotBlank() && it != p.displayName }
}

/** ETS2 / ATS radio: the live_streams.sii export, offered among the games. */
@Composable
private fun TruckRadioRow(onClick: () -> Unit) = NotServiceRow(stringResource(R.string.chooser_truck_radio), stringResource(R.string.truck_radio_title), onClick = onClick)

/** What is no service and has its place here all the same: its name, what it is, the way to it. */
@Composable
internal fun NotServiceRow(name: String, line: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = SemanticsRole.Button, onClick = onClick).padding(horizontal = Gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (icon == null) 1 else 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A service's logo, with a check on it when it has an account here. */
@Composable
private fun ChooserLogo(p: MusicProvider, connected: Boolean) {
    Box(Modifier.size(40.dp).clearAndSetSemantics {}) {
        ServiceLogo(p, 40.dp)
        if (connected) Box(
            Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface)
                .padding(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp)) }
    }
}

/**
 * One service: logo, name, a line under it, and at its end where it is at home, its stage and an
 * arrow when it opens its routes. With an account here: a check on the logo and "Connected · which",
 * and "add another" where one more can be added.
 */
@Composable
private fun FamilyRow(
    f: ServiceCatalog.Family, role: Role, taken: (MusicProvider) -> Boolean, explained: Boolean, showCategory: Boolean,
    accounts: List<MusicProvider>, word: (MusicProvider) -> String?, opensRoutes: Boolean, usesAccount: Boolean = false, onAddAnother: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val reason = f.members.mapNotNull { ServiceCatalog.reason(it, role) }.takeIf { it.size == f.members.size }?.first()
    val allTaken = f.members.all(taken)
    // The sync editor's connected service: its account is used, so it is open even where no other could be added.
    val enabled = usesAccount || (reason == null && (!allTaken || explained))
    val connected = accounts.isNotEmpty()
    val which = accounts.mapNotNull(word).distinct()
    val route: (MusicProvider.Route) -> Int = { if (it == MusicProvider.Route.EASY) R.string.route_easy else R.string.route_official }
    val plain = when {
        reason != null -> stringResource(R.string.chooser_cannot_target)
        showCategory -> listOfNotNull(stringResource(categoryName(f.category)), f.area?.let { stringResource(areaName(it)) }).joinToString(" · ")
        f.aliases.isNotEmpty() && f.category == Category.SERVER -> f.aliases.take(3).joinToString(", ") + if (f.aliases.size > 3) "…" else ""
        f.members.size > 1 -> f.members.sortedBy { if (it.route == MusicProvider.Route.EASY) 0 else 1 }.mapNotNull { it.route }.map { stringResource(route(it)) }.joinToString(" · ")
        else -> listOfNotNull(f.lead.route?.let { stringResource(route(it)) }, stringResource(R.string.read_only).takeIf { !f.lead.canWrite }).joinToString(" · ")
    }
    // A stage is the service's own when it has one way in; with two, each route says its own.
    val stage = if (f.members.size != 1) null else when {
        f.lead.experimental -> R.string.experimental
        f.lead.alpha -> R.string.alpha
        f.lead.beta -> R.string.beta
        else -> null
    }
    val accent = MaterialTheme.colorScheme.primary
    val connectedWord = stringResource(R.string.connected)
    val another = stringResource(R.string.chooser_add_another)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, role = SemanticsRole.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f).padding(horizontal = Gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChooserLogo(f.lead, connected)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            WholeWords(f.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = if (LocalDensity.current.fontScale < LARGE_NAMES) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (connected && reason == null) Text(
                buildAnnotatedString {
                    pushStyle(SpanStyle(color = accent))
                    append((listOf(connectedWord) + which).joinToString(" · "))
                    pop()
                    if (!usesAccount && enabled && !allTaken) append(" · $another")
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            ) else if (plain.isNotEmpty()) Text(plain, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        f.tag?.let { OutlinePill(it) }
        stage?.let { OutlinePill(stringResource(it)) }
        if (onAddAnother != null) IconButton(onClick = onAddAnother) { Icon(Icons.Filled.Add, stringResource(R.string.account_add), tint = MaterialTheme.colorScheme.primary) }
        else if (opensRoutes && enabled) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
    }
}

/** A word at a row's end (a stage, a region): outlined, quiet. */
@Composable
private fun OutlinePill(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        modifier = Modifier.padding(start = 8.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}
