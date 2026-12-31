package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.FinderWords
import com.xlollx.songport.sync.SongFinder
import com.xlollx.songport.sync.TrackLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the page started and the app carries on by itself: leaving the page stops none of it. */
internal object FinderRun {
    val reading = AppRun<SongFinder.Refreshed>()
    val step = MutableStateFlow(0 to 0)
    /** A song taken out or added: what to say when it is done. */
    val change = AppRun<String>()
}

/** The question open on the page: [track] out of a playlist, or into it ([add]; [from] is the service [track] is written as). */
@Serializable
private data class FinderAsk(val provider: String, val playlistId: String, val name: String, val track: Track, val position: Int = 0, val add: Boolean = false, val from: String = "")

/**
 * Tools › Where is this song? (sync/SongFinder): the user's playlists that have it, on every service,
 * with the other versions told apart; from there it is taken out, or added where it is missing.
 * [asked]: a song shared to the app, looked for at once.
 */
@Composable
internal fun SongFinderPage(snackbar: SnackbarHostState, asked: Track?, onAsked: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    // The very song that was shared, while its words are left as they came.
    var shared by rememberSaveable { mutableStateOf<String?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var question by rememberSaveable { mutableStateOf<String?>(null) }
    var elsewhere by rememberSaveable { mutableStateOf<String?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf<SongFinder.Answer?>(null) }
    LaunchedEffect(asked) {
        val t = asked ?: return@LaunchedEffect
        query = listOf(t.artistLine, t.title).filter { it.isNotBlank() }.joinToString(" ")
        shared = Json.encodeToString(Track.serializer(), t); opened = null
        onAsked()
    }
    LaunchedEffect(query, shared, changes) {
        // A word is typed letter by letter: the search starts when the fingers rest.
        if (answer != null && query.isNotBlank()) delay(200)
        val t = shared?.let { runCatching { Json.decodeFromString(Track.serializer(), it) }.getOrNull() }
        answer = withContext(Dispatchers.IO) { SongFinder.seed(ctx.env); if (t != null) SongFinder.where(ctx.env, t) else SongFinder.search(ctx.env, query) }
    }

    fun say(text: String, long: Boolean = false) { scope.launch { snackbar.showSnackbar(text, duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short) } }
    val reading by FinderRun.reading.running.collectAsState()
    val read by FinderRun.reading.finished.collectAsState()
    val changing by FinderRun.change.running.collectAsState()
    val changed by FinderRun.change.finished.collectAsState()
    LaunchedEffect(read) {
        val r = read ?: return@LaunchedEffect
        FinderRun.reading.finished.value = null; changes++
        r.onSuccess { say(FinderWords.refreshed(ctx.env, it), long = it.failed.isNotEmpty() || it.later > 0) }.onFailure { say(it.userMessage(ctx)) }
    }
    LaunchedEffect(changed) {
        val r = changed ?: return@LaunchedEffect
        FinderRun.change.finished.value = null; changes++
        r.onSuccess { say(it) }.onFailure { say(it.userMessage(ctx), long = true) }
    }

    question?.let { q -> FinderQuestion(remember(q) { Json.decodeFromString(FinderAsk.serializer(), q) }) { question = null; changes++ } }
    fun ask(a: FinderAsk) { question = Json.encodeToString(FinderAsk.serializer(), a) }
    elsewhere?.let { e -> AddSomewhere(remember(e) { Json.decodeFromString(FinderAsk.serializer(), e) }.let { it.provider to it.track }, onClose = { elsewhere = null; changes++ }) { say(it) } }

    val focus = LocalFocusManager.current
    OutlinedTextField(
        query, { query = it; shared = null; opened = null }, Modifier.fillMaxWidth().testTag("finder_query"), singleLine = true,
        label = { Text(stringResource(R.string.finder_hint)) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = ""; shared = null; opened = null }) { Icon(Icons.Filled.Close, stringResource(R.string.syncs_find_clear)) } },
        // The answer is there already: the key only makes room for it.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
    val a = answer ?: return ToolLoading(stringResource(R.string.loading))
    if (changing) ToolLoading(stringResource(R.string.loading))
    val env = ctx.env
    when {
        a.lists == 0 -> ToolEmpty(stringResource(R.string.finder_label), body = stringResource(R.string.finder_empty), icon = Icons.Filled.Search)
        query.isBlank() -> ToolNote(stringResource(R.string.finder_about) + " " + stringResource(R.string.finder_share_tip))
        a.songs.isEmpty() -> ToolNote(stringResource(R.string.finder_none, a.lists))
    }
    // The likeliest one open, the others a tap away, all in their order.
    val open = opened ?: a.songs.firstOrNull()?.key
    val at = a.songs.indexOfFirst { it.key == open }.coerceAtLeast(0)
    if (a.lists > 0 && a.songs.isNotEmpty()) {
        OtherSongs(a.songs.take(at), a.lists) { opened = it.key }
        val s = a.songs[at]
        val one = s.places.first { it.track == s.track }
        PrefSection(s.track.title, Modifier.testTag("finder_song"), description = listOf(s.track.artistLine, pluralStringResource(R.plurals.finder_in, a.lists, s.lists, a.lists)).filter { it.isNotBlank() }.joinToString("\n"), accent = JobColor.BLUE) {
            s.places.forEach { p ->
                PrefRow(null, listName(p.list), FinderWords.place(env, p), leading = { ProviderBadge(Providers.byId(p.list.provider)) }, chevron = false, trailing = {
                    TextButton(enabled = !changing, onClick = { ask(FinderAsk(p.list.provider, p.list.playlistId, p.list.name, p.track, p.position)) }) { Text(stringResource(R.string.remove)) }
                })
            }
            if (s.missing.isNotEmpty()) PrefBlock(indent = false) { Text(stringResource(R.string.finder_missing), style = MaterialTheme.typography.labelLarge) }
            s.missing.forEach { k ->
                PrefRow(null, listName(k), FinderWords.missing(env, k), leading = { ProviderBadge(Providers.byId(k.provider)) }, chevron = false, trailing = {
                    TextButton(enabled = !changing, onClick = { ask(FinderAsk(k.provider, k.playlistId, k.name, one.track, add = true, from = one.list.provider)) }) { Text(stringResource(R.string.watch_add_song)) }
                })
            }
            PrefRow(Icons.Filled.Groups, stringResource(R.string.credits_title)) { CreditsUi.open(one.track, one.list.provider) }
            PrefRow(Icons.Filled.Add, stringResource(R.string.finder_another)) { elsewhere = Json.encodeToString(FinderAsk.serializer(), FinderAsk(one.list.provider, "", "", one.track)) }
        }
        OtherSongs(a.songs.drop(at + 1), a.lists) { opened = it.key }
    }
    FinderWords.notes(env, a).forEach { ToolNote(it) }
    ReadAgain(a, reading) {
        val app = ctx.applicationContext
        FinderRun.step.value = 0 to 0
        FinderRun.reading.start { SongFinder.refresh(app.env) { done, of -> FinderRun.step.value = done to of } }
    }
}

/** The other songs with the same words, by name: a tap opens one. */
@Composable
private fun OtherSongs(songs: List<SongFinder.Song>, of: Int, onOpen: (SongFinder.Song) -> Unit) {
    if (songs.isNotEmpty()) PrefSection(stringResource(R.string.finder_songs), accent = JobColor.TEAL) {
        songs.forEach { s -> PrefRow(null, s.track.title, listOf(s.track.artistLine, pluralStringResource(R.plurals.finder_in, of, s.lists, of)).filter { it.isNotBlank() }.joinToString(" · ")) { onOpen(s) } }
    }
}

@Composable
private fun listName(k: SongFinder.Known): String = playlistDisplayName(k.playlistId, k.name, k.provider)

/** The button that reads the playlists, with what it takes of YouTube's day, and how far it is. */
@Composable
private fun ReadAgain(a: SongFinder.Answer, reading: Boolean, onRead: () -> Unit) {
    val ctx = LocalContext.current
    val step by FinderRun.step.collectAsState()
    if (reading) return ToolLoading(stringResource(R.string.finder_reading, step.first, step.second), progress = if (step.second > 0) step.first.toFloat() / step.second else null)
    val cost by androidx.compose.runtime.produceState(0L, a) { value = withContext(Dispatchers.IO) { SongFinder.youtubeCost(ctx.env) } }
    OutlinedButton(onClick = onRead, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("finder_reread")) { Text(stringResource(R.string.finder_reread)) }
    if (cost > 0) Text(stringResource(R.string.finder_youtube, cost.toInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The playlist read as it is now, then the question about it, or why there is none. A yes goes on in the app's own scope. */
@Composable
private fun FinderQuestion(q: FinderAsk, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    var removal by remember(q) { mutableStateOf<SongFinder.Removal?>(null) }
    var adding by remember(q) { mutableStateOf<SongFinder.Adding?>(null) }
    var error by remember(q) { mutableStateOf<String?>(null) }
    LaunchedEffect(q) {
        try {
            withContext(Dispatchers.IO) {
                if (q.add) adding = SongFinder.adding(app.env, q.provider, q.playlistId, q.track, q.from)
                else removal = SongFinder.removal(app.env, q.provider, q.playlistId, q.track, q.position)
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    val r = removal; val a = adding
    val why = error ?: r?.let { FinderWords.refusal(app.env, it) } ?: a?.let { FinderWords.refusal(app.env, it) }
    val ready = why == null && (r != null || a != null)
    FitDialog(
        onDismissRequest = onClose, modifier = Modifier.testTag("finder_question"),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    why != null -> Text(why)
                    r != null -> FinderWords.ask(app.env, r).forEachIndexed { i, t -> Text(t, style = if (i == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium) }
                    a != null -> Text(stringResource(R.string.finder_add_ask, a.track.toString(), a.list.name), style = MaterialTheme.typography.bodyLarge)
                    else -> ToolLoading(stringResource(R.string.finder_checking))
                }
            }
        },
        confirmButton = {
            if (!ready) MainButton(onClick = onClose) { Text(stringResource(if (why == null) R.string.cancel else R.string.ok)) }
            else MainButton(onClick = {
                FinderRun.change.start {
                    if (r != null) app.getString(if (SongFinder.remove(app.env, q.provider, q.playlistId, r.entry!!, r.position)) R.string.finder_removed else R.string.finder_not_there, r.list.name)
                    else app.getString(if (SongFinder.add(app.env, q.provider, q.playlistId, a!!.track!!)) R.string.share_track_added else R.string.finder_already, a.list.name)
                }
                onClose()
            }) { Text(stringResource(if (r != null) R.string.remove else R.string.watch_add_song), color = if (r != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        },
        dismissButton = if (!ready) null else ({ QuietButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } }),
    )
}

/** One song ([of]: its connector and the song as that has it) for a playlist of the user's on any service: found there first, then the playlist is chosen. */
@Composable
internal fun AddSomewhere(of: Pair<String, Track>, onClose: () -> Unit, onMessage: (String) -> Unit) {
    var found by remember(of) { mutableStateOf<Pair<MusicProvider, Track>?>(null) }
    val f = found
    if (f != null) return AddTrackDialog(f.first, f.second, onClose, onMessage)
    val service = Providers.byId(of.first)?.serviceId ?: of.first
    val public = listOf("spotify", "apple", "youtube", "deezer", "tidal", "amazon").firstOrNull { TrackLinks.matches(it, service) }
    ShareTrackSheet(
        text = TrackLinks.url(service, of.second.id) ?: of.second.toString(),
        // The ids of a server of one's own mean nothing on another one: there the song is looked for by its name.
        ref = TrackLinks.Ref(public ?: (OWN + service), of.second.id),
        onClose = onClose, onAdd = { p, t -> found = p to t }, onMessage = onMessage, known = of,
    )
}
