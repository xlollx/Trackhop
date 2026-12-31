package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.CreditWords
import com.xlollx.songport.sync.MusicBrainz
import com.xlollx.songport.sync.SongCredits
import com.xlollx.songport.sync.SongFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What "Who made this song?" is open on: a song ([track], as the connector [provider] has it), a recording of MusicBrainz, or somebody. */
@Serializable
internal data class CreditsAt(val track: Track? = null, val provider: String? = null, val mbids: List<String> = emptyList(), val recording: String? = null, val person: String? = null, val name: String = "") {
    fun encode(): String = Json.encodeToString(serializer(), this)
    companion object { fun decode(s: String): CreditsAt? = runCatching { Json.decodeFromString(serializer(), s) }.getOrNull() }
}

internal object CreditsUi {
    /** Asked from a song's menu, wherever it is: MainActivity opens the page over what is on the screen. */
    val asked = MutableStateFlow<String?>(null)

    fun open(t: Track, provider: String?) { asked.value = CreditsAt(track = t, provider = provider, mbids = t.mbids, name = t.title).encode() }
    fun open(r: SongCredits.Recording) { asked.value = CreditsAt(recording = r.id, name = r.title).encode() }

    /** Asking MusicBrainz goes on when the screen turns or is left: the answer is kept, and there when the page opens again. */
    val song = KeptWork<SongCredits.Answer>()
    val person = KeptWork<PersonAnswer>()
    val checking = KeptWork<SongCredits.Checked>()
    val words = KeptWork<List<SongCredits.Recording>>()
}

/** [person]: null when MusicBrainz has nobody with that id. */
internal class PersonAnswer(val person: SongCredits.Person?)

/** Starts [work] for [key] unless its answer is there or on its way; what another page asked before is dropped. */
@Composable
private fun <T> Asks(run: KeptWork<T>, key: String, work: suspend () -> T) {
    LaunchedEffect(key) {
        if (run.key == key && run.result != null && !run.running) return@LaunchedEffect
        run.cancel(); run.clear()
        run.start(key) { withContext(Dispatchers.IO) { work() } }
    }
}

/** Discover › Who made this song?: a song of the user's playlists (those read so far) by its words, or any other on MusicBrainz. */
@Composable
internal fun CreditsSearchPage() {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf<SongFinder.Answer?>(null) }
    val focus = LocalFocusManager.current
    LaunchedEffect(query) {
        if (answer != null && query.isNotBlank()) delay(200)
        answer = withContext(Dispatchers.IO) { SongFinder.seed(ctx.env); SongFinder.search(ctx.env, query) }
    }
    ToolIntro(stringResource(R.string.credits_intro))
    OutlinedTextField(
        query, { query = it }, Modifier.fillMaxWidth().testTag("credits_query"), singleLine = true,
        label = { Text(stringResource(R.string.finder_hint)) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.syncs_find_clear)) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
    if (query.isBlank()) return ToolNote(stringResource(R.string.credits_intro))
    val a = answer ?: return ToolLoading(stringResource(R.string.loading))
    if (a.songs.isNotEmpty()) PrefSection(stringResource(R.string.credits_yours), accent = JobColor.TEAL) {
        a.songs.forEach { s ->
            val at = s.places.first { it.track == s.track }.list.provider
            PrefRow(null, s.track.title, listOf(s.track.artistLine, pluralStringResource(R.plurals.finder_in, a.lists, s.lists, a.lists)).filter { it.isNotBlank() }.joinToString(" · ")) { CreditsUi.open(s.track, at) }
        }
    } else if (a.lists > 0) ToolNote(stringResource(R.string.finder_none, a.lists))
    val words = query.trim()
    val run = CreditsUi.words
    when {
        run.running -> ToolLoading(stringResource(R.string.loading))
        run.key == words && run.result != null -> run.result.orEmpty().let { found ->
            if (found.isEmpty()) ToolNote(stringResource(R.string.credits_search_none))
            else PrefSection("MusicBrainz", accent = JobColor.BLUE) { found.forEach { r -> PrefRow(null, r.title, CreditWords.line(r)) { CreditsUi.open(r) } } }
        }
        else -> {
            run.error?.let { ToolNote(it) }
            val app = ctx.applicationContext
            OutlinedButton(
                onClick = { focus.clearFocus(); run.clear(); run.start(words) { withContext(Dispatchers.IO) { SongCredits.search(app.env, words) } } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("credits_search"),
            ) { Text(stringResource(R.string.credits_search)) }
        }
    }
}

/** The page of a song, and from it those of the people who made it: Back goes one step at a time, then closes. */
@Composable
internal fun CreditsScreen(start: String, onClose: () -> Unit) {
    var stack by rememberSaveable(start) { mutableStateOf(listOf(start)) }
    val here = stack.last()
    val at = remember(here) { CreditsAt.decode(here) }
    val back = { if (stack.size > 1) stack = stack.dropLast(1) else onClose() }
    ScreenBackHandler(back)
    ThemedScaffold(topBar = {
        ThemedTopAppBar(
            title = { Text(stringResource(R.string.credits_title)) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
        )
    }) { padding ->
        // Each page of the way has its own scroll.
        key(here) {
            Column(
                Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp).testTag("credits_page"),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    at == null -> LaunchedEffect(Unit) { onClose() }
                    at.person != null -> PersonPage(here, at.person, at.name)
                    else -> SongPage(here, at) { stack = stack + CreditsAt(person = it.id, name = it.name).encode() }
                }
            }
        }
    }
}

@Composable
private fun Named(name: String, line: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    WholeWords(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    if (line.isNotBlank()) WholeWords(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ColumnScope.SongPage(key: String, at: CreditsAt, onPerson: (CreditWords.Row) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val uri = LocalUriHandler.current
    val track = remember(key) { at.track?.copy(mbids = at.mbids) }
    val run = CreditsUi.song
    suspend fun ask(again: Boolean) = if (track != null) SongCredits.of(app.env, track, at.provider, again) else SongCredits.byId(app.env, at.recording.orEmpty(), again)
    Asks(run, key) { ask(false) }
    val a = run.result?.takeIf { run.key == key }
    val shown = a?.song
    Named(track?.title ?: shown?.title ?: at.name, if (shown != null && a.sure) CreditWords.line(shown) else track?.let { t -> listOf(t.artistLine, t.album).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty())
    if (run.running) return ToolLoading(stringResource(R.string.loading))
    fun again() { run.start(key) { withContext(Dispatchers.IO) { ask(true) } } }
    run.error?.let { return ToolError(it.ifEmpty { stringResource(R.string.error_generic) }) { again() } }
    if (a == null) return
    val env = ctx.env
    val people = remember(a) { CreditWords.rows(env, a) }
    if (people.isNotEmpty()) PrefSection(null, Modifier.testTag("credits_people")) { people.forEach { p -> PrefRow(Icons.Filled.Person, p.name, p.did) { onPerson(p) } } }
    CreditWords.nobody(env, a)?.let { why ->
        PrefSection(null) {
            PrefBlock(indent = false) { Text(why, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge) }
            if (shown != null) PrefRow(Icons.Filled.Add, stringResource(R.string.credits_add_names)) { runCatching { uri.openUri(SongCredits.link(shown)) } }
            else if (track != null) PrefRow(Icons.Filled.Add, stringResource(R.string.mb_add)) { runCatching { uri.openUri(MusicBrainz.addLink(track)) } }
        }
    }
    // Which recording these names are of: said plainly where it is only likely.
    if (shown != null) {
        if (a.sure) ToolNote(CreditWords.how(env, a))
        else PrefSection(null, Modifier.testTag("credits_unsure"), description = CreditWords.how(env, a)) { PrefRow(null, shown.title, CreditWords.line(shown)) }
    }
    if (a.others.isNotEmpty()) PrefSection(stringResource(R.string.credits_others), accent = JobColor.TEAL) {
        a.others.forEach { o ->
            PrefRow(null, o.title, CreditWords.line(o), chevron = false, trailing = {
                TextButton(onClick = { run.start(key) { withContext(Dispatchers.IO) { if (track != null) SongCredits.pick(app.env, track, o.id, at.provider) else SongCredits.byId(app.env, o.id) } } }) { Text(stringResource(R.string.credits_this)) }
            })
        }
    }
    PrefSection(null) {
        if (shown != null && people.isNotEmpty()) PrefRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.credits_open), chevron = false) { runCatching { uri.openUri(SongCredits.link(shown)) } }
        PrefRow(Icons.Filled.Refresh, stringResource(R.string.twins_look_again), chevron = false) { again() }
    }
}

@Composable
private fun ColumnScope.PersonPage(key: String, id: String, name: String) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val uri = LocalUriHandler.current
    val run = CreditsUi.person
    Asks(run, key) { PersonAnswer(SongCredits.person(app.env, id)) }
    val p = run.result?.takeIf { run.key == key }?.person
    Named(name, p?.note.orEmpty())
    if (run.running) return ToolLoading(stringResource(R.string.loading))
    run.error?.let { return ToolError(it.ifEmpty { stringResource(R.string.error_generic) }) { run.start(key) { withContext(Dispatchers.IO) { PersonAnswer(SongCredits.person(app.env, id)) } } } }
    if (run.result == null || run.key != key) return
    if (p == null) return ToolNote(stringResource(R.string.credits_search_none))
    val check = CreditsUi.checking
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(check.at, check.running) { changes++ }
    val found by produceState<SongCredits.Found?>(null, p, changes) { value = withContext(Dispatchers.IO) { SongCredits.mine(ctx.env, p) } }
    val f = found ?: return ToolLoading(stringResource(R.string.loading))
    if (f.songs.isEmpty()) ToolNote(stringResource(R.string.credits_yours_none, p.name))
    else PrefSection(stringResource(R.string.credits_yours), Modifier.testTag("credits_yours"), accent = JobColor.TEAL) { f.songs.forEach { m -> PrefRow(null, m.track.title, CreditWords.mine(ctx.env, m, f.lists)) } }
    val step = check.progress
    if (step != null) ToolLoading(stringResource(R.string.credits_checking, step.first, step.second), progress = if (step.second > 0) step.first.toFloat() / step.second else null)
    else CreditWords.left(ctx.env, f)?.let { left ->
        check.result?.takeIf { check.key == id }?.why?.let { ToolNote(it) }
        Text(left, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(
            onClick = { check.start(id) { onStep -> withContext(Dispatchers.IO) { SongCredits.check(app.env, f) { done, of -> onStep(done, of) } } } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("credits_check"),
        ) { Text(CreditWords.check(ctx.env, f)) }
    }
    PrefSection(null, footer = CreditWords.looked(ctx.env, f)) { PrefRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.credits_open), chevron = false) { runCatching { uri.openUri(SongCredits.link(p)) } } }
}
