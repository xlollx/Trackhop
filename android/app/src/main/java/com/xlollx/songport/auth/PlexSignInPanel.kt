package com.xlollx.songport.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.ui.QuietButton
import com.xlollx.songport.ui.SheetDialog
import com.xlollx.songport.R
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.PlexSignIn
import com.xlollx.songport.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the sign-in page opens: the browser; the UI tests put another here (no browser is wanted there). */
internal object PlexSignInUi {
    @Volatile var open: (Context, String) -> Unit = { ctx, url ->
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/**
 * "Sign in with Plex" (2.3): the button, then while the person approves Trackhop in the browser, the code
 * and a wait, then the account's servers to pick from. The PIN is kept through a rotation or a remade
 * activity and asked again, so the token is never saved in the screen's state.
 */
@Composable
internal fun PlexSignInPanel(provider: PlexProvider, onUseToken: () -> Unit, onDone: (String) -> Unit, headers: String, onHeaders: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // The PIN under way: kept through a rotation. The token and the servers are asked for again from it.
    var pinId by rememberSaveable { mutableStateOf(0L) }
    var pinCode by rememberSaveable { mutableStateOf("") }
    var pinStart by rememberSaveable { mutableStateOf(0L) }
    var pinLife by rememberSaveable { mutableStateOf(0L) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    var servers by remember { mutableStateOf<List<PlexSignIn.Server>?>(null) }
    val waiting = pinId != 0L && servers == null
    // The server may be behind an authenticating proxy (#135): its extra headers, a tap away as few have any.
    var showHeaders by rememberSaveable { mutableStateOf(headers.isNotBlank()) }

    fun cancel() { pinId = 0L; pinCode = ""; token = null; servers = null; busy = false }

    suspend fun clientId() = withContext(Dispatchers.IO) { PlexSignIn.clientId(AndroidEnv.of(ctx)) }

    suspend fun finish(server: PlexSignIn.Server, t: String) {
        try {
            withContext(Dispatchers.IO) { provider.loginWithServer(AndroidEnv.of(ctx), server, t, headers) }
            onDone(ctx.getString(R.string.auth_done, provider.displayName))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            error = e.userMessage(ctx); cancel()
        }
    }

    LaunchedEffect(pinId) {
        if (pinId == 0L) return@LaunchedEffect
        try {
            val id = clientId()
            val t = PlexSignIn.waitForToken(PlexSignIn.Pin(pinId, pinCode, pinLife), id, pinStart)
            if (t == null) { error = ctx.getString(R.string.plex_signin_expired); cancel(); return@LaunchedEffect }
            token = t
            val list = PlexSignIn.api.servers(t, id)
            if (list.isEmpty()) { error = ctx.getString(R.string.plex_pick_none); cancel(); return@LaunchedEffect }
            // One server: nothing to choose.
            if (list.size == 1) finish(list[0], t) else servers = list
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            error = e.userMessage(ctx); cancel()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.plex_signin_hint), style = MaterialTheme.typography.bodyMedium)
        Button(
            enabled = !busy && !waiting, modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true; error = null
                scope.launch {
                    try {
                        // A line written wrong is said now, not after the approval.
                        provider.parseHeaders(AndroidEnv.of(ctx), headers)
                        val id = clientId()
                        val pin = PlexSignIn.api.createPin(id)
                        pinStart = System.currentTimeMillis(); pinLife = pin.expiresInMs; pinCode = pin.code; pinId = pin.id
                        PlexSignInUi.open(ctx, PlexSignIn.authUrl(id, pin.code))
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
                    busy = false
                }
            },
        ) {
            if (busy) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
            Text(stringResource(R.string.plex_signin_button))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (showHeaders) ExtraHeadersField(headers, { onHeaders(it); error = null }, enabled = !busy && !waiting)
        else TextButton(onClick = { showHeaders = true }, enabled = !busy && !waiting) { Text(stringResource(R.string.login_headers)) }
        TextButton(onClick = onUseToken, enabled = !busy && !waiting) { Text(stringResource(R.string.plex_token_instead)) }
    }

    if (waiting) SheetDialog(
        onDismissRequest = {}, closable = false,
        title = { Text(stringResource(R.string.plex_signin_button)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.plex_signin_body))
                TextButton(onClick = { scope.launch { PlexSignInUi.open(ctx, PlexSignIn.authUrl(clientId(), pinCode)) } }) { Text(stringResource(R.string.plex_signin_reopen)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.plex_signin_waiting), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {},
        dismissButton = { QuietButton(onClick = { cancel() }) { Text(stringResource(android.R.string.cancel)) } },
    )

    servers?.let { list ->
        SheetDialog(
            onDismissRequest = { cancel() },
            title = { Text(stringResource(R.string.plex_pick_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    list.forEach { s ->
                        val label = if (s.owned) s.name else stringResource(R.string.plex_pick_shared, s.name)
                        Text(
                            label, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                val t = token ?: return@clickable
                                busy = true
                                scope.launch { finish(s, t); busy = false }
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { QuietButton(onClick = { cancel() }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}
