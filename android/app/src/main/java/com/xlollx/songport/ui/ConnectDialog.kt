package com.xlollx.songport.ui

import com.xlollx.songport.providers.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.providers.MusicProvider

/**
 * The lines are [ConnectNotice]'s, what is true of each kind of connector.
 * Cosa succede quando premi "Collega", detto prima di premerlo. L'utente deve sapere dove sta
 * mettendo la password (sul sito del servizio, non qui), cosa riceviamo (un permesso revocabile),
 * dove finisce (cifrato nel telefono, nessun server) e come tornare indietro.
 */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun ConnectDialog(provider: MusicProvider, onDismiss: () -> Unit, onOwnKey: (() -> Unit)? = null, onContinue: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Spotify with the build's key: Spotify lets that key sign in only a few accounts, so a key of
    // one's own is said before the browser, as the main way, not after a refused sign-in.
    val sharedSpotify = onOwnKey != null && provider.serviceId == com.xlollx.songport.providers.SpotifyProvider.SERVICE &&
        provider.setupGuide != null && !provider.usesOwnCredentials(ctx)
    val isAmazon = provider.serviceId == AmazonBridgeProvider.SERVICE
    var site by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(AmazonSites.forDevice(ctx)) }
    val goOn = { if (isAmazon) AmazonSites.chosen = site; onContinue() }
    AppSheet(
        title = stringResource(R.string.connect_title, provider.displayName), onDismiss = onDismiss,
        mark = { ServiceLogo(provider, 40.dp) },
        actions = {
            val cancel = stringResource(R.string.cancel)
            if (sharedSpotify) SheetActions(
                cancel, onDismiss, main = stringResource(R.string.connect_use_own_key), onMain = { onOwnKey?.invoke() },
                other = stringResource(R.string.connect_try_anyway), onOther = goOn,
            ) else SheetActions(
                cancel, onDismiss, onMain = goOn,
                main = stringResource(if (ConnectNotice.opensBrowser(provider)) R.string.connect_continue_browser else R.string.connect_continue),
            )
        },
    ) {
        if (sharedSpotify) PageNote(stringResource(R.string.connect_spotify_shared_note), tone = Tone.Warning)
        if (isAmazon) AmazonStorePicker(site) { site = it }
        SheetPoints(ConnectNotice.lines(provider, site.removePrefix("music.").takeIf { isAmazon }).map { l ->
            l.icon to if (l.arg != null) stringResource(l.text, l.arg) else stringResource(l.text)
        })
        // A sign-in refused because of the key comes back here: the way to correct it, as in Accounts' menu.
        if (onOwnKey != null && provider.setupGuide != null && provider.slot.isEmpty() && provider.usesOwnCredentials(ctx)) TextButton(onClick = onOwnKey) { Text(stringResource(R.string.setup_cta)) }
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
