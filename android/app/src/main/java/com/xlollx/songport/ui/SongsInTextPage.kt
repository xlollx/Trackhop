package com.xlollx.songport.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.NanoAi
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.ChatExport
import com.xlollx.songport.sync.SetlistImport
import com.xlollx.songport.sync.LinkUpdates
import com.xlollx.songport.sync.SongsInText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the page works on, kept for the process: a discussion can be too long for the state Android
 * saves with a screen, and the search goes on when the page is left.
 */
internal object SongsInTextKept {
    /** Asked from a share: the Tools tab opens the page. */
    val request = MutableStateFlow(false)
    var text by mutableStateOf("")
    var askAi by mutableStateOf(false)
    var name by mutableStateOf("")
    var found by mutableStateOf<SongsInText.Outcome?>(null)
    /** The rows ticked, by their place in the list. */
    var ticked by mutableStateOf<Set<Int>>(emptySet())
    /** The search ended and found nothing in this text; or the text is only a page's address. */
    var nothing by mutableStateOf(false)
    val progress = MutableStateFlow<Pair<Int, Int>?>(null)
    var unread by mutableStateOf(0)
    /** How many characters of a longer text are read; null when all are. */
    var shortened by mutableStateOf<Int?>(null)
    /** A text shared while the songs of another were gone through: read only when the person says so. */
    var waiting by mutableStateOf<SongsInText.Tidy?>(null)
    /** What an exported chat ([ChatExport]) ended with, when with no list: no chat in the file, or no song in the chat. */
    var chatSays by mutableStateOf<Int?>(null)
    /** Messages of a chat read so far; null when none is being read. */
    val messages = MutableStateFlow<Int?>(null)
    /** The search, with the text it was for: a share that came meanwhile has another. */
    val run = AppRun<Pair<String, SongsInText.Outcome>>()

    /**
     * Whether a shared [text] is for this page: a discussion's own address (which says how to go on),
     * the links of several songs, or names among other words. A plain list, one song's link and a
     * [playlist]'s (a service's own, or one a web plugin opens) keep the way they always had. Reads the
     * text: never on the main thread.
     */
    fun takes(shared: String, playlist: Boolean): Boolean {
        val text = SongsInText.tidy(shared, SongsInText.MAX_SHARED).text
        if (playlist || SongsInText.isList(text) || SetlistImport.linkIn(text) != null || SOUNDCLOUD.containsMatchIn(text)) return false
        val several = text.lines().count { it.isNotBlank() } >= 2
        if (SongsInText.onlyPage(text)) return several || REDDIT.containsMatchIn(text)
        val links = SongsInText.links(text).size
        if (links == 1) return false
        return links >= 2 || SongsInText.read(text).any { it.sure }
    }

    fun open(shared: String) {
        val t = SongsInText.tidy(shared, SongsInText.MAX_SHARED)
        if (found != null) waiting = t else begin(t)
        request.value = true
    }

    /** The page with [t] in its box, nothing asked yet. */
    fun begin(t: SongsInText.Tidy) { clear(); text = t.text; shortened = if (t.whole) null else t.text.length }

    /** Nothing of the text before stays, nor its yes to the AI, which was for that text alone. */
    fun clear() { text = ""; name = ""; found = null; ticked = emptySet(); nothing = false; askAi = false; shortened = null; waiting = null; chatSays = null }

    /**
     * Whether a shared [text] may be the link of one playlist with its title, for a web plugin to say
     * ([com.xlollx.songport.sync.LinkResolver.byPlugin]) before anything else reads it: one address, in no more than two lines.
     */
    fun oneLink(text: String): Boolean = text.length <= 4_000 && text.lines().count { it.isNotBlank() } <= 2 && LINK.findAll(text).take(2).count() == 1

    private val LINK = Regex("""https?://\S+""")

    /** A SoundCloud set, or a short link that may be one: followed as before. */
    private val SOUNDCLOUD = Regex("""\b(?:soundcloud\.com|snd\.sc)/""", RegexOption.IGNORE_CASE)
    private val REDDIT = Regex("""\b(?:reddit\.com|redd\.it)/""", RegexOption.IGNORE_CASE)
}

/** How many songs the list shows before "Show all", and how many more each time when there are thousands (a chat of years). */
private const val FIRST_ROWS = 200
private const val MORE_ROWS = 1_000

/**
 * Tools › Songs from a text ([SongsInText]): a discussion, a chat or an article is pasted (or shared
 * to Trackhop) or an exported chat is opened ([ChatExport]), the songs it names are listed to go
 * through, and the ones kept become a File playlist, which goes to any service like any other. No
 * page is opened for its text, and a chat's file never goes to an AI.
 */
@Composable
internal fun SongsInTextPage(snackbar: SnackbarHostState, onSendTo: (id: String, name: String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val k = SongsInTextKept
    val busy by k.run.running.collectAsState()
    val done by k.run.finished.collectAsState()
    val progress by k.progress.collectAsState()
    val messages by k.messages.collectAsState()
    val ai = remember { AiClient.config(ctx.env)?.takeIf { it.complete } ?: AiClient.onDevice(NanoAi.NAME).takeIf { NanoAi.state == AiClient.LocalState.READY } }
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        k.run.finished.value = null
        r.onSuccess { (text, o) ->
            if (text != k.text) return@onSuccess
            k.unread = o.unread; k.askAi = false
            o.read?.let { n -> k.shortened = n }
            o.aiError?.let { e -> scope.launch { snackbar.showSnackbar(ctx.getString(R.string.songs_text_ai_failed, e)) } }
            if (o.songs.isEmpty()) { if (o.chat != null) k.chatSays = R.string.songs_chat_none else k.nothing = true }
            else { k.found = o; k.ticked = o.songs.indices.filter { o.songs[it].sure }.toSet() }
        }.onFailure { e -> if (e is ChatExport.NotAChat) k.chatSays = R.string.songs_chat_not else scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) } }
    }

    val openChat = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val app = ctx.applicationContext; val text = k.text
        k.nothing = false; k.chatSays = null; k.unread = 0; k.progress.value = null; k.messages.value = 0
        k.run.start {
            try {
                text to ChatExport.find(app.env, { app.contentResolver.openInputStream(uri) ?: error(app.getString(R.string.library_cannot_open)) }, { k.messages.value = it }) { n, all -> k.progress.value = n to all }
            } finally { k.messages.value = null }
        }
    }

    // The link of a playlist that is sent again when it changes: a copy of it, or its update; "only the songs" goes on as with any text.
    var got by remember { mutableStateOf<LinkUpdates.Got?>(null) }
    fun find(text: String) {
        val env = ctx.applicationContext.env; val with = ai.takeIf { k.askAi }
        k.nothing = false; k.chatSays = null; k.progress.value = null
        k.run.start { text to SongsInText.find(env, text, with) { n, all -> k.progress.value = n to all } }
    }
    got?.let { g -> GotListSheet(g, onLook = { got = null; find(k.text) }, onMessage = { scope.launch { snackbar.showSnackbar(it) } }, onClose = { got = null }) }

    val found = k.found
    if (found == null) {
        Text(stringResource(R.string.songs_text_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            k.text, { t ->
                if (t.length <= SongsInText.MAX_CHARS) { k.text = t; k.shortened = null } else SongsInText.tidy(t).let { k.text = it.text; k.shortened = it.text.length.takeIf { _ -> !it.whole } }
                k.nothing = false; k.chatSays = null
            }, minLines = 6, maxLines = 14, enabled = !busy,
            label = { Text(stringResource(R.string.songs_text_label)) }, modifier = Modifier.fillMaxWidth(),
        )
        k.shortened?.let { Text(stringResource(R.string.songs_text_cut, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val onlyPage = remember(k.text) { SongsInText.onlyPage(k.text) }
        if (onlyPage) Text(stringResource(R.string.songs_text_page_only), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        else if (k.nothing) {
            Text(stringResource(R.string.songs_text_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (k.unread > 0) Text(stringResource(R.string.songs_text_unread, k.unread), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (ai != null) {
            Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { k.askAi = !k.askAi }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = k.askAi, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(stringResource(R.string.songs_text_ai), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (ai.local) ai.label else stringResource(R.string.songs_text_ai_note, ai.label),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!ai.local) Text(
                        stringResource(R.string.songs_text_ai_size, AiClient.textPart(ai), AiClient.TEXT_PARTS),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp))
                val says = progress?.let { (n, all) -> stringResource(R.string.songs_text_links, n, all) } ?: messages?.let { stringResource(R.string.songs_chat_reading, it) }
                says?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)) }
            }
            Button(enabled = !busy && k.text.isNotBlank() && !onlyPage, onClick = {
                val text = k.text
                if (!LinkUpdates.isOne(text)) find(text)
                else scope.launch { withContext(Dispatchers.IO) { LinkUpdates.read(ctx.applicationContext.env, text) }?.let { got = it } ?: find(text) }
            }) { Text(stringResource(R.string.songs_text_find)) }
        }
        k.chatSays?.let { id ->
            Text(stringResource(id), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (k.unread > 0) Text(stringResource(R.string.songs_text_unread, k.unread), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        PageCard {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { openChat.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.songs_chat_open)) }
                Text(stringResource(R.string.songs_chat_how), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.songs_chat_private), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }

    BackHandler { k.found = null }
    Text(stringResource(R.string.songs_text_review), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    k.waiting?.let { t ->
        PageCard {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.songs_text_waiting), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { k.begin(t) }) { Text(stringResource(R.string.songs_text_waiting_read)) }
            }
        }
    }
    for ((id, n) in listOf(R.string.songs_text_cut to found.read, R.string.songs_text_ai_part to found.aiRead)) if (n != null) Text(stringResource(id, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    found.chat?.let { c ->
        Text(stringResource(R.string.songs_chat_found, c.messages, c.audio, c.links, c.names), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (c.chats > 1) Text(stringResource(R.string.songs_chat_chats, c.chats), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (!c.whole) Text(stringResource(R.string.songs_chat_cut, ChatExport.MAX_SONGS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    if (found.tooManyLinks) Text(stringResource(R.string.songs_text_many_links, com.xlollx.songport.sync.UniversalLink.MAX_LINKS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    if (found.unread > 0) Text(stringResource(R.string.songs_text_unread, found.unread), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { k.ticked = found.songs.indices.toSet() }) { Text(stringResource(R.string.library_select_all)) }
        TextButton(onClick = { k.ticked = emptySet() }) { Text(stringResource(R.string.library_select_none)) }
    }
    // A long text names more songs than the page draws at once: the first ones, and the rest when asked.
    var rows by remember(found) { mutableStateOf(FIRST_ROWS) }
    PageCard {
        Column(Modifier.padding(vertical = 4.dp)) {
            found.songs.take(rows).forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                val on = i in k.ticked
                val whole = rememberWholeText(i)
                Row(
                    Modifier.fillMaxWidth().wholeText(whole) { k.ticked = if (on) k.ticked - i else k.ticked + i }.padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        CutText(s.track.title, whole, style = MaterialTheme.typography.bodyMedium, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, lines = 2)
                        CutText(
                            listOfNotNull(s.track.artistLine.ifBlank { null }, s.track.album.ifBlank { null }).joinToString(" · "), whole,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (s.times > 1) Text("×${s.times}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    if (rows < found.songs.size) TextButton(onClick = { rows += MORE_ROWS }) {
        Text(if (found.songs.size - rows <= MORE_ROWS) stringResource(R.string.tools_make_show_all, found.songs.size) else stringResource(R.string.saved_matches_more))
    }
    OutlinedTextField(k.name, { k.name = it }, singleLine = true, label = { Text(stringResource(R.string.paste_list_name)) }, modifier = Modifier.fillMaxWidth())
    Text(stringResource(R.string.songs_text_after), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { k.found = null }) { Text(stringResource(R.string.nav_back)) }
        var saving by remember { mutableStateOf(false) }
        Button(enabled = !saving && k.ticked.isNotEmpty(), onClick = {
            saving = true
            val tracks = found.songs.filterIndexed { i, _ -> i in k.ticked }.map { it.track }
            val name = k.name.trim().ifEmpty { ctx.getString(R.string.share_file_name) + " " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.ROOT).format(java.util.Date()) }
            scope.launch {
                try {
                    val id = withContext(Dispatchers.IO) { LocalFilesProvider.importTracks(ctx.env, name, tracks) }
                    onMain {
                        k.clear()
                        // Like any imported file, it can go straight to a service.
                        scope.launch {
                            val said = snackbar.showSnackbar(ctx.getString(R.string.csv_imported, tracks.size), actionLabel = ctx.getString(R.string.files_send_to), duration = SnackbarDuration.Long)
                            if (said == SnackbarResult.ActionPerformed) onSendTo(id, id)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    onMain { saving = false; snackbar.showSnackbar(e.userMessage(ctx)) }
                }
            }
        }) { Text(stringResource(R.string.songs_text_save, k.ticked.size)) }
    }
}
