package com.xlollx.songport.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyService.State
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.providers.Providers

/**
 * Where the do-it-yourself connector shows in the app's own pages (GitHub and F-Droid builds): the last row of "Which service?", a row in Settings, the
 * services made, under Accounts. Nothing at all while its switch is off. The store builds' twin, in src/storeCommon, is empty.
 */
internal object DiyEntries {
    val shown: Boolean get() = Providers.diy() != null

    fun any(): Boolean = Providers.diy()?.all().orEmpty().isNotEmpty()

    /** What a restore says of a service that has to be signed in to again ([missingLines]). */
    val missingText: Int? get() = R.string.diy_restore_missing

    /** The guide, then what came of it: the id of the service made, or of the one Trackhop has for that site. */
    @Composable
    private fun guide(onAdded: (String) -> Unit, onKnown: (String) -> Unit): () -> Unit {
        val ctx = LocalContext.current
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK) r.data?.let { d ->
                d.getStringExtra(DiyGuideActivity.EXTRA_ID)?.let(onAdded)
                d.getStringExtra(DiyGuideActivity.EXTRA_KNOWN)?.let(onKnown)
            }
        }
        return { launcher.launch(DiyGuideActivity.intent(ctx)) }
    }

    @Composable
    fun ChooserRow(onAdded: (String) -> Unit, onKnown: (String) -> Unit) {
        val open = guide(onAdded, onKnown)
        PrefRow(Icons.Filled.AddLink, stringResource(R.string.diy_cant_find), stringResource(R.string.diy_cant_find_desc), onClick = open)
    }

    @Composable
    fun SettingsRow() {
        if (!shown) return
        val ctx = LocalContext.current
        val accounts = { ctx.startActivity(Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_ACCOUNTS)) }
        val open = guide(onAdded = { accounts() }, onKnown = { accounts() })
        PrefRow(Icons.Filled.AddLink, stringResource(R.string.diy_missing_title), stringResource(R.string.diy_missing_desc), onClick = open)
    }

    fun accounts(list: LazyListScope, query: String) = list.item(key = "own-services") { Services(query) }

    /** The site of the service [id], to sign in or to answer what it asks. */
    fun signIn(ctx: Context, id: String): Intent? = DiyServices.numberOf(id)?.takeIf { n -> Providers.diy()?.get(n)?.let { it.recipe != null && it.state != State.RECEIVED } == true }
        ?.let { DiyGuideActivity.intent(ctx, DiyGuideModel.Mode.VISIT, it) }

    @Composable
    private fun Services(query: String) {
        val version by DiyChanges.version.collectAsState()
        val services = remember(version, query) { Providers.diy()?.all().orEmpty().filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) } }
        var open by rememberSaveable { mutableIntStateOf(0) }
        if (services.isNotEmpty()) PrefSection(stringResource(R.string.diy_own_services), accent = JobColor.PINK) {
            services.forEach { s ->
                val state = stringResource(stateName(s.state))
                PrefRow(
                    null, s.name, stringResource(R.string.diy_made_by_you) + " · " + state, Modifier.testTag("diy-service-${s.number}"),
                    leading = { ServiceLogo(Providers.byId(s.id), 32.dp) },
                ) { open = s.number }
            }
        }
        services.firstOrNull { it.number == open }?.let { ServiceDialog(it) { open = 0 } }
    }

    private fun stateName(s: State) = when (s) {
        State.READY -> R.string.diy_state_ready
        State.RECEIVED -> R.string.diy_state_received
        State.SIGN_IN -> R.string.diy_state_sign_in
        State.CHECK -> R.string.diy_state_check
        State.CHANGED -> R.string.diy_state_changed
        State.FAILING -> R.string.diy_state_failing
        State.NEWER -> R.string.diy_state_newer
        State.DAMAGED -> R.string.diy_state_damaged
    }

    /** One service: how it is doing, and what the user can do about it. */
    @Composable
    private fun ServiceDialog(s: DiyService, onClose: () -> Unit) {
        val ctx = LocalContext.current
        val services = Providers.diy() ?: return
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { DiyChanges.changed() }
        var removing by rememberSaveable { mutableStateOf(false) }
        // After its first sync that worked, once: whatever the user answers, it is not asked again.
        var ask by remember(s) { mutableStateOf(s.state == State.READY && services.askable(s.number, Store.get(ctx).data)) }
        val visit = { launcher.launch(DiyGuideActivity.intent(ctx, DiyGuideModel.Mode.VISIT, s.number)) }
        val teach = { launcher.launch(DiyGuideActivity.intent(ctx, DiyGuideModel.Mode.TEACH, s.number)) }
        if (removing) {
            FitDialog(
                onDismissRequest = { removing = false },
                title = { Text(stringResource(R.string.diy_remove_title, s.name)) },
                text = { Text(stringResource(R.string.diy_remove_text)) },
                confirmButton = { TextButton(onClick = { removing = false; onClose(); services.remove(s.number); DiyChanges.changed() }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
            )
            return
        }
        FitDialog(
            onDismissRequest = onClose,
            title = { Text(s.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (s.state) {
                        State.READY -> { Text(stringResource(R.string.diy_note)); OutlinedButton(onClick = teach) { Text(stringResource(R.string.diy_teach)) } }
                        State.RECEIVED -> Received(s)
                        State.SIGN_IN -> { Text(stringResource(R.string.diy_text_sign_in, s.name)); Button(onClick = visit) { Text(stringResource(R.string.diy_sign_in_now)) } }
                        State.CHECK -> { Text(stringResource(R.string.diy_check, s.name)); Button(onClick = visit) { Text(stringResource(R.string.diy_open_site)) } }
                        State.CHANGED -> { Text(stringResource(R.string.diy_text_changed, s.name)); Button(onClick = teach) { Text(stringResource(R.string.diy_teach)) } }
                        State.FAILING -> { Text(stringResource(R.string.diy_paused, s.name)); OutlinedButton(onClick = teach) { Text(stringResource(R.string.diy_teach)) } }
                        State.NEWER -> Text(stringResource(R.string.diy_newer, s.name))
                        State.DAMAGED -> Text(stringResource(R.string.diy_text_damaged, s.name))
                    }
                    if (ask) Column {
                        HorizontalDivider(Modifier.padding(bottom = 12.dp))
                        Text(stringResource(R.string.diy_send_question, s.name))
                        TextButton(onClick = { ctx.startActivity(DiySendActivity.intent(ctx, s.number)) }) { Text(stringResource(R.string.diy_send_see)) }
                        TextButton(onClick = { services.answered(s.number); ask = false }) { Text(stringResource(R.string.diy_send_no)) }
                    }
                }
            },
            confirmButton = {
                // Allowed, it still needs its sign-in: the same window says so next.
                if (s.state == State.RECEIVED) TextButton(onClick = { services.allow(s.number); DiyChanges.changed() }) { Text(stringResource(R.string.diy_allow)) }
                else TextButton(onClick = onClose) { Text(stringResource(R.string.ai_done_close)) }
            },
            dismissButton = { TextButton(onClick = { removing = true }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) } },
        )
    }

    /** A recipe that came with a file: where it goes and what it asks, before anything is sent. */
    @Composable
    private fun Received(s: DiyService) {
        val r = s.recipe ?: return
        Text(stringResource(R.string.diy_received_text, s.name))
        Text(stringResource(R.string.diy_received_hosts), style = MaterialTheme.typography.titleSmall)
        r.site.hosts.forEach { Text("• $it") }
        Text(stringResource(R.string.diy_received_calls), style = MaterialTheme.typography.titleSmall)
        DiyGuide.asks(r).forEach { a ->
            Column {
                Text("• " + stringResource(when (a.what) { DiyGuide.Asks.What.PLAYLISTS -> R.string.diy_ask_playlists; DiyGuide.Asks.What.SONGS -> R.string.diy_ask_songs; DiyGuide.Asks.What.LIKED -> R.string.diy_ask_liked; DiyGuide.Asks.What.DETAILS -> R.string.diy_ask_details }))
                Text(a.host + a.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(stringResource(R.string.diy_received_sign_in))
    }
}
