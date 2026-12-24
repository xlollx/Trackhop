package com.xlollx.songport.ui

import com.xlollx.songport.providers.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.experimentalNoteRes
import com.xlollx.songport.providers.noteRes

/**
 * Cosa succede quando premi "Collega", detto prima di premerlo. L'utente deve sapere dove sta
 * mettendo la password (sul sito del servizio, non qui), cosa riceviamo (un permesso revocabile),
 * dove finisce (cifrato nel telefono, nessun server) e come tornare indietro.
 */
@Composable
fun ConnectDialog(provider: MusicProvider, onDismiss: () -> Unit, onOwnKey: (() -> Unit)? = null, onContinue: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Spotify with the build's key: Spotify lets that key sign in only a few accounts, so a key of
    // one's own is said before the browser, as the main way, not after a refused sign-in.
    val sharedSpotify = onOwnKey != null && provider.serviceId == com.xlollx.songport.providers.SpotifyProvider.SERVICE &&
        provider.setupGuide != null && !provider.usesOwnCredentials(ctx)
    val isServer = provider is CredentialsProvider
    val isApple = provider.serviceId == AppleMusicProvider.SERVICE
    // Web routes host the service's own sign-in page in the app, not in the browser: said as it is.
    val isWeb = provider.routeNoteRes == R.string.route_note_web || provider.routeNoteRes == R.string.route_note_web_only
    val isAmazon = provider.serviceId == AmazonBridgeProvider.SERVICE
    var site by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(AmazonSites.forDevice(ctx)) }
    FitDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(R.string.connect_title, provider.displayName)) },
        text = {
            Column {
                if (sharedSpotify) PageNote(stringResource(R.string.connect_spotify_shared_note), tone = Tone.Warning)
                // A token of the user's own, on a service that has no public API: no server of theirs, no limited
                // permission. Its own notes say what it is; the form after this one, where the token stays and goes.
                if (provider.unofficial) {
                    Fact(Icons.Filled.Public, stringResource(provider.noteRes))
                    Fact(Icons.Filled.Science, stringResource(provider.experimentalNoteRes))
                } else Fact(
                    Icons.Filled.Public,
                    when {
                        isServer -> stringResource(R.string.connect_where_server)
                        isApple -> stringResource(R.string.connect_where_apple)
                        isWeb && isAmazon -> stringResource(R.string.connect_where_web, site.removePrefix("music."))
                        isWeb -> stringResource(R.string.connect_where_web, provider.authDomain ?: provider.displayName)
                        else -> stringResource(R.string.connect_where_oauth, provider.authDomain ?: provider.displayName)
                    },
                )
                if (provider.slot.isNotEmpty()) Fact(Icons.Filled.SwitchAccount, stringResource(R.string.connect_switch_account, provider.displayName))
                if (isAmazon) AmazonStorePicker(site) { site = it }
                if (!provider.unofficial) Fact(Icons.Filled.Lock, stringResource(R.string.connect_token))
                Fact(Icons.Filled.PhoneAndroid, stringResource(R.string.connect_noserver, provider.displayName))
                if (!provider.unofficial) Fact(Icons.Filled.Undo, stringResource(R.string.connect_revoke, provider.displayName))
                // A sign-in refused because of the key comes back here: the way to correct it, as in Accounts' menu.
                if (onOwnKey != null && provider.setupGuide != null && provider.slot.isEmpty() && provider.usesOwnCredentials(ctx)) TextButton(onClick = onOwnKey) { Text(stringResource(R.string.setup_cta)) }
            }
        },
        confirmButton = {
            if (sharedSpotify) Row {
                TextButton(onClick = onContinue) { Text(stringResource(R.string.connect_try_anyway)) }
                Button(onClick = { onOwnKey?.invoke() }) { Text(stringResource(R.string.connect_use_own_key)) }
            } else TextButton(onClick = { if (isAmazon) AmazonSites.chosen = site; onContinue() }) {
                Text(stringResource(if (isServer || isApple) R.string.connect_continue else R.string.connect_continue_browser))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** For the UI tests: the Amazon store dropdown of the connect dialog. */
const val AMAZON_STORE_TAG = "amazon-store"

/** The required "Amazon store" dropdown, prefilled with the device country's site; the hint says why it matters. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun AmazonStorePicker(site: String, onPick: (String) -> Unit) {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.padding(bottom = 8.dp)) {
        androidx.compose.material3.ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
            androidx.compose.material3.OutlinedTextField(
                value = AmazonSites.label(site, locale), onValueChange = {}, readOnly = true, singleLine = true,
                label = { Text(stringResource(R.string.connect_amazon_store)) },
                trailingIcon = { androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(open) },
                modifier = Modifier.fillMaxWidth().testTag(AMAZON_STORE_TAG)
                    .menuAnchor(androidx.compose.material3.MenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (host in AmazonSites.SITES.keys) androidx.compose.material3.DropdownMenuItem(
                    text = { Text(AmazonSites.label(host, locale)) }, onClick = { open = false; onPick(host) },
                )
            }
        }
        Text(stringResource(R.string.connect_amazon_store_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
