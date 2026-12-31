package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.ServerCode
import com.xlollx.songport.sync.ServerLocks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** A server's code ([ServerCode]) read from a link, a shared text or the field in Settings: asked about over whatever is on screen. */
object ServerCodeUi {
    /** The code waiting for the person's answer. In memory only: it is a key. */
    val ask = MutableStateFlow<ServerCode?>(null)

    /** Goes up each time a code connected the app: Settings reads the server again. */
    val connected = MutableStateFlow(0)

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Tells the server at [old] that this app needs its access no more, after the dialog is gone too; nothing for a token typed by hand. */
    fun giveBack(old: ServerLocks.Config?) { if (old != null) background.launch { ServerCode.giveBack(old) } }
}

/** The question for [ServerCodeUi.ask], over every screen. */
@Composable
fun ServerCodeHost(onMessage: (String) -> Unit) {
    val code by ServerCodeUi.ask.collectAsState()
    code?.let { c -> androidx.compose.runtime.key(c) { ServerCodeDialog(c, onClose = { ServerCodeUi.ask.value = null }, onMessage) } }
}

/**
 * "Connect to this server?": its address first, as it is, because anyone can make such a code. Nothing is sent
 * before the yes; then the code goes to that address and nowhere else, and the access it gives is kept as the
 * token of "Coordinate with my server".
 */
@Composable
private fun ServerCodeDialog(code: ServerCode, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val old = remember { ServerLocks.config(ctx.env) }
    var busy by remember { mutableStateOf(false) }
    /** Why it did not connect, and whether the same code may be tried again. */
    var failed by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    SheetDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.server_code_ask)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(code.address, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.server_code_what), style = MaterialTheme.typography.bodyMedium)
                if (code.inClear) Text(stringResource(R.string.server_code_clear), style = MaterialTheme.typography.bodyMedium)
                if (old != null && code.address != old.address && code.address != old.away)
                    Text(stringResource(R.string.server_code_replaces, old.address), style = MaterialTheme.typography.bodyMedium)
                failed?.let { Text(it.first, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                if (busy) CircularProgressIndicator(Modifier.size(20.dp))
            }
        },
        confirmButton = {
            if (failed?.second != false) MainButton(enabled = !busy, onClick = {
                busy = true; failed = null
                scope.launch {
                    val a = ServerCode.redeem(code, android.os.Build.MODEL.orEmpty())
                    busy = false
                    if (a is ServerCode.Answer.Linked) {
                        ServerLocks.save(ctx.env, ServerCode.config(code, a.token, old))
                        ctx.env.log("server", "connected to ${code.address} with a code")
                        ServerCodeUi.giveBack(old)
                        ServerCodeUi.connected.value++
                        onMessage(ctx.getString(R.string.server_locks_ok))
                        onClose()
                    } else {
                        failed = when (a) {
                            ServerCode.Answer.Expired -> ctx.getString(R.string.server_code_expired) to false
                            ServerCode.Answer.Wait -> ctx.getString(R.string.server_code_wait) to true
                            ServerCode.Answer.Old -> ctx.getString(R.string.server_code_old) to false
                            is ServerCode.Answer.Refused -> ctx.getString(R.string.server_locks_refused, a.why) to false
                            else -> ctx.getString(R.string.server_locks_unreachable) to true
                        }
                        ctx.env.log("server", "the code did not connect: ${a.javaClass.simpleName}" + if (a is ServerCode.Answer.Unreachable) " (${a.why})" else "")
                    }
                }
            }) { Text(stringResource(R.string.connect)) }
        },
        dismissButton = { QuietButton(enabled = !busy, onClick = onClose) { Text(stringResource(if (failed?.second == false) R.string.ai_done_close else R.string.cancel)) } },
    )
}
