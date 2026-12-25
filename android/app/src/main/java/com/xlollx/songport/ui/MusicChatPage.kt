package com.xlollx.songport.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xlollx.songport.R
import com.xlollx.songport.chat.ChatDiary
import com.xlollx.songport.chat.MusicChat
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.ChatProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.MusicChatWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The bot's token while a chat is being set up: in this process only, never in Android's saved state. */
private object TokenDraft { @Volatile var text = "" }

/**
 * Tools › Telegram chat ([MusicChats]): the chats used for music, a new one set up in two steps (the user's
 * own bot, then the chat it is in), and the page of one: where its songs go, the playlists whose new songs
 * the bot writes there, and what is wrong with it, if something is. While a page is open its bot is read
 * all the time, so what is written in the chat shows here at once.
 */
@Composable
internal fun MusicChatPage(snackbar: SnackbarHostState, onNewSync: (SyncJob.() -> SyncJob) -> Unit, onSyncs: () -> Unit) {
    val ctx = LocalContext.current
    val data = remember { Store.get(ctx) }.state.collectAsState().value
    val chats = data.settings.musicChats
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var making by rememberSaveable { mutableStateOf(false) }
    // Counts the readings: what they found is read again from the disk.
    var read by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, chats.isNotEmpty()) {
        if (chats.isEmpty()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val began = System.currentTimeMillis()
                val fine = MusicChatWorker.turn(ctx.applicationContext, waitS = 20)
                read++
                delay(if (!fine) 15_000 else if (System.currentTimeMillis() - began < 1_000) 1_000 else 50)
            }
        }
    }
    val chat = chats.firstOrNull { it.channel == open }
    if (chat != null) return OneChat(chat, read, data.syncs, snackbar, onNewSync, onSyncs) { open = null }
    if (making) return NewChat(snackbar, onClose = { making = false; TokenDraft.text = "" }) { made -> making = false; TokenDraft.text = ""; open = made }

    Text(stringResource(R.string.chat_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (chats.isNotEmpty()) PrefSection(stringResource(R.string.chat_label), accent = JobColor.BLUE) {
        chats.forEach { c ->
            val problem = remember(c, read) { MusicChats.state(ctx.env, c).problem }
            val songs = remember(c, read) { MusicChats.songs(ctx.env, c.channel).size }
            PrefRow(Icons.AutoMirrored.Filled.Chat, MusicChats.name(ctx.env, c), problem?.let { MusicChats.words(ctx.env, it) } ?: stringResource(R.string.time_machine_songs, songs)) { open = c.channel }
        }
    }
    Button(onClick = { making = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_new)) }
}

@Composable
private fun NewChat(snackbar: SnackbarHostState, onClose: () -> Unit, onMade: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    ToolInside(stringResource(R.string.chat_new), onClose)
    // The bots the user has already, by one of their notification channels.
    val bots = remember { Notify.channels(ctx.env).filter { it.kind == Notify.Kind.TELEGRAM && it.value("token").isNotBlank() }.distinctBy { it.value("token").trim() } }
    var bot by rememberSaveable { mutableStateOf(bots.firstOrNull()?.id) }
    var typed by remember { mutableStateOf(TokenDraft.text) }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Notify.TelegramChat>?>(null) }
    var why by remember { mutableStateOf<String?>(null) }
    val token = typed.trim().ifEmpty { bots.firstOrNull { it.id == bot }?.value("token")?.trim().orEmpty() }

    PrefSection("1. " + stringResource(R.string.chat_step_bot), accent = JobColor.BLUE) {
        PrefBlock(indent = false) {
            Text(stringResource(R.string.chat_step_bot_text), style = MaterialTheme.typography.bodyMedium)
            bots.forEach { b ->
                val name = stringResource(R.string.chat_use_bot, b.name)
                androidx.compose.material3.FilterChip(selected = typed.isBlank() && bot == b.id, onClick = { bot = b.id; typed = ""; TokenDraft.text = ""; found = null }, label = { Text(name) })
            }
            OutlinedTextField(
                typed, { typed = it; TokenDraft.text = it; found = null; why = null }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.notify_field_telegram_token)) },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        }
    }
    PrefSection("2. " + stringResource(R.string.chat_step_chat), accent = JobColor.TEAL) {
        PrefBlock(indent = false) {
            Text(stringResource(R.string.chat_step_chat_text), style = MaterialTheme.typography.bodyMedium)
            Button(enabled = token.isNotEmpty() && !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                busy = true; why = null; found = null
                scope.launch {
                    withContext(Dispatchers.IO) { MusicChats.find(ctx.env, token) }
                        .onSuccess { found = it; if (it.isEmpty()) why = ctx.getString(R.string.notify_tg_find_none) }
                        .onFailure { why = ctx.getString(R.string.notify_tg_find_failed, it.message.orEmpty()) }
                    busy = false
                }
            }) { Text(stringResource(R.string.chat_find)) }
            why?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
        found.orEmpty().forEach { f ->
            PrefRow(Icons.AutoMirrored.Filled.Chat, f.name, enabled = !busy) {
                busy = true
                scope.launch {
                    try {
                        val (made, _) = withContext(Dispatchers.IO) { MusicChats.use(ctx.env, token, f) }
                        MusicChatWorker.apply(ctx.applicationContext)
                        onMade(made.channel)
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(e.userMessage(ctx)) } finally { busy = false }
                }
            }
        }
    }
    if (busy) ToolLoading(stringResource(R.string.loading))
}

@Composable
private fun OneChat(c: MusicChat, read: Int, syncs: List<SyncJob>, snackbar: SnackbarHostState, onNewSync: (SyncJob.() -> SyncJob) -> Unit, onSyncs: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = MusicChats.name(ctx.env, c)
    ToolInside(name, onClose)
    // Counts what is changed here in the chat's own list, which is not in the settings.
    var changed by remember { mutableIntStateOf(0) }
    val state = remember(c, read, changed) { MusicChats.state(ctx.env, c) }
    val songs = remember(c, read, changed) { MusicChats.songs(ctx.env, c.channel).asReversed() }
    var allSongs by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var stopping by rememberSaveable { mutableStateOf(false) }
    fun save(new: MusicChat) {
        runCatching { MusicChats.save(ctx.env, new) }
            .onSuccess { MusicChatWorker.apply(ctx.applicationContext); MusicChatWorker.now(ctx.applicationContext) }
            .onFailure { e -> scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) } }
    }
    if (adding) ListPicker("", onDismiss = { adding = false }) { i -> adding = false; save(c.copy(diary = c.diary + PlaylistRef(i.provider, i.playlistId, i.name))) }
    if (stopping) FitDialog(
        onDismissRequest = { stopping = false },
        text = { Text(stringResource(R.string.chat_stop_ask)) },
        confirmButton = { TextButton(onClick = {
            stopping = false
            runCatching { MusicChats.remove(ctx.env, c.channel) }.onSuccess { MusicChatWorker.apply(ctx.applicationContext); onClose() }.onFailure { e -> scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) } }
        }) { Text(stringResource(R.string.chat_stop), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { stopping = false }) { Text(stringResource(R.string.cancel)) } },
    )

    state.problem?.let { p ->
        NoticeBox(title = null, text = MusicChats.words(ctx.env, p), error = true) {
            TextButton(onClick = { scope.launch { MusicChats.channel(ctx.env, c)?.let { ch -> withContext(Dispatchers.IO) { MusicChats.look(ctx.env, ch) } }; changed++ } }) { Text(stringResource(R.string.net_try_again)) }
        }
    }
    val mine = syncs.filter { it.source.provider == ChatProvider.SERVICE && it.source.playlistId == c.channel }
    PrefSection(stringResource(R.string.chat_from), accent = JobColor.BLUE) {
        PrefSwitch(Icons.Filled.MusicNote, stringResource(R.string.chat_listen), null, c.listen) { save(c.copy(listen = it)) }
        if (mine.isEmpty()) PrefBlock(indent = false) { Text(stringResource(R.string.chat_no_sync), style = MaterialTheme.typography.bodyMedium) }
        mine.forEach { j -> PrefRow(Icons.Filled.Sync, j.target.playlistName.ifBlank { j.name }, Providers.byId(j.target.provider)?.label(ctx.env) ?: j.target.provider, onClick = onSyncs) }
        PrefRow(Icons.Filled.Add, stringResource(R.string.chat_add_sync), chevron = false) {
            // Started by the songs themselves as they come: no time to choose, and nothing is ever removed.
            onNewSync { copy(name = name, source = PlaylistRef(ChatProvider.SERVICE, c.channel, name), schedule = Schedule.MANUAL, mirrorRemovals = false) }
        }
        if (songs.isNotEmpty()) PrefRow(null, stringResource(R.string.time_machine_songs, songs.size)) { allSongs = !allSongs }
        if (allSongs) songs.take(100).forEach { s ->
            PrefRow(null, s.track.title.ifBlank { LibraryTools.songName(s.track) }, s.track.artistLine, trailing = {
                IconButton(onClick = { MusicChats.drop(ctx.env, c.channel, s.key); changed++ }) { Icon(Icons.Filled.Close, stringResource(R.string.delete) + ": " + s.track.title) }
            })
        }
    }
    PrefSection(stringResource(R.string.chat_diary), accent = JobColor.PURPLE) {
        PrefBlock(indent = false) { Text(stringResource(R.string.chat_diary_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        c.diary.forEach { d ->
            val p = Providers.byId(d.provider)
            val error = remember(c, read, changed) { ChatDiary.error(ctx.env, c, d) }
            PrefRow(null, d.playlistName, error ?: p?.label(ctx.env) ?: d.provider, leading = { ProviderBadge(p, 32.dp) }, trailing = {
                IconButton(onClick = { save(c.copy(diary = c.diary - d)) }) { Icon(Icons.Filled.Close, stringResource(R.string.delete) + ": " + d.playlistName) }
            })
        }
        PrefRow(Icons.Filled.Add, stringResource(R.string.tools_make_add_playlist), chevron = false) { adding = true }
    }
    PrefSection(stringResource(R.string.chat_commands), accent = JobColor.TEAL) {
        PrefSwitch(Icons.Filled.Terminal, stringResource(R.string.chat_commands), stringResource(R.string.chat_commands_desc), c.commands) { save(c.copy(commands = it)) }
    }
    if (state.problem == null && c.listen) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Text(
            if (state.readAt > 0) stringResource(R.string.chat_read_at, DateUtils.getRelativeTimeSpanString(state.readAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()) else stringResource(R.string.chat_read_never),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    ToolNote(stringResource(R.string.chat_phone_note))
    ToolNote(stringResource(R.string.chat_history_note, stringResource(R.string.songs_text_title)))
    TextButton(onClick = { stopping = true }) { Text(stringResource(R.string.chat_stop), color = MaterialTheme.colorScheme.error) }
}
