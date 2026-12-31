package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.chat.ChatToGroup
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.sync.MusicChatWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * From a group's page: the Telegram chat whose songs go to the group ([ChatToGroup]). The chats already
 * used for music are one tap away; a new one is set up here with the Telegram chat page's own two steps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupChatScreen(group: SharedGroup, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val env = ctx.env
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val data by Store.get(ctx).state.collectAsState()
    val inner = remember { mutableStateOf<ToolInner?>(null) }
    var making by rememberSaveable { mutableStateOf(false) }
    // The chat picked, waiting for a yes: whoever writes in it will add for the whole group.
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val on = remember(data) { ChatToGroup.chats(env, group).mapTo(HashSet()) { it.channel } }
    fun stopMaking() { making = false; TokenDraft.text = "" }
    val back = { inner.value?.back?.invoke() ?: onClose() }

    fun use(channel: String) {
        busy = true
        scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { ChatToGroup.link(env, channel, group); MusicChats.name(env, MusicChats.get(env, channel)!!) } }
            busy = false
            done.onSuccess {
                // Read at once: what waits in the chat goes to the group now.
                MusicChatWorker.apply(ctx.applicationContext); MusicChatWorker.now(ctx.applicationContext)
                snackbar.showSnackbar(ctx.getString(R.string.chat_group_done, it, group.name))
            }.onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }

    ScreenBackHandler { back() }
    asked?.let { channel ->
        FitDialog(
            onDismissRequest = { asked = null },
            title = { Text(stringResource(R.string.chat_group_use)) },
            text = { Text(stringResource(R.string.chat_group_warn, group.name)) },
            confirmButton = { MainButton(onClick = { asked = null; use(channel) }) { Text(stringResource(R.string.chat_group_use)) } },
            dismissButton = { QuietButton(onClick = { asked = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { Text(inner.value?.title ?: stringResource(R.string.chat_group_row)) },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (making) CompositionLocalProvider(LocalToolInner provides inner) {
                NewChat(snackbar, onClose = ::stopMaking) { made -> stopMaking(); asked = made }
            } else {
                Text(stringResource(R.string.chat_group_about, group.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val chats = data.settings.musicChats
                if (chats.isNotEmpty()) PrefSection(stringResource(R.string.chat_step_chat), accent = JobColor.BLUE) {
                    chats.forEach { c ->
                        val used = c.channel in on
                        PrefRow(
                            Icons.AutoMirrored.Filled.Chat, MusicChats.name(env, c), if (used) stringResource(R.string.chat_group_on) else null, enabled = !busy, chevron = !used,
                            trailing = if (used) { { Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) } } else null,
                            onClick = if (used) null else { { asked = c.channel } },
                        )
                    }
                }
                Button(onClick = { making = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_new)) }
                ToolNote(stringResource(R.string.chat_phone_note))
            }
        }
    }
}
