package com.xlollx.songport.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.providers.ChartsProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.ServiceCatalog
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.providers.isConfigured
import com.xlollx.songport.providers.usesOwnCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where a first sync can start from, in the two groups of [FirstSyncSheet]: the streaming services
 * that ask this install for a key of the person's own, and what works at once. Which service is in
 * which group follows from what this build and this phone can do, never from the build's name.
 */
internal object FirstServices {
    /** The streaming services on the sheet, by family, in this order; the rest are in "See all services". */
    val FAMILIES = listOf("Spotify", "YouTube Music", "TIDAL")

    data class Groups(
        /** Need a free key of the person's own first. */
        val withKey: List<MusicProvider>,
        /** Sign in at once, without a key. */
        val ready: List<MusicProvider>,
        val server: Boolean,
        val files: MusicProvider?,
        val charts: MusicProvider?,
    ) {
        /** Where a streaming service is ready at once, that group is the first thing to read. */
        val readyFirst: Boolean get() = ready.isNotEmpty()
    }

    /** [addable]: what this install can add ([addableServices]); [needsKey]: whether a service asks the person for a key of their own. */
    fun of(addable: List<MusicProvider>, needsKey: (MusicProvider) -> Boolean): Groups {
        val byFamily = addable.groupBy { it.familyName }
        // One row per service; where it has two routes, the easier one.
        val streaming = FAMILIES.mapNotNull { name -> byFamily[name]?.let { m -> m.firstOrNull { it.route == MusicProvider.Route.EASY } ?: m.first() } }
        val (withKey, ready) = streaming.partition(needsKey)
        return Groups(
            withKey, ready,
            server = addable.any { it.category == ServiceCatalog.Category.SERVER },
            files = addable.firstOrNull { it.serviceId == LocalFilesProvider.serviceId },
            charts = addable.firstOrNull { it.serviceId == ChartsProvider.SERVICE },
        )
    }

    /** A service with a setup guide and no key in this build (a key saved by the person is still theirs). */
    fun needsKey(guide: Boolean, configured: Boolean, own: Boolean): Boolean = guide && (!configured || own)

    /**
     * "New sync" opens this sheet instead of the editor only while there is nothing to start from:
     * no service signed in, nothing added that needs no sign-in (a file, the charts, a radio), no
     * playlist from a file or a pasted list, no sync.
     */
    fun nothingYet(signedIn: Boolean, keylessAdded: Boolean, filePlaylists: Boolean, syncs: Boolean): Boolean =
        !signedIn && !keylessAdded && !filePlaylists && !syncs

    /**
     * "New sync" asks which kind (classic, several targets, Alexa) only of who has a sync already, and only where there
     * is another kind to choose: the first sync is a classic one, whose editor leads to several targets too.
     */
    fun asksKind(button: Boolean, touring: Boolean, syncs: Boolean, otherKinds: () -> Boolean): Boolean =
        button && !touring && syncs && otherKinds()
}

/**
 * "New sync" with nothing to start from, and the end of the welcome: where the music is. Two groups
 * of rows, what needs a free key of one's own and what works at once ([FirstServices]). A streaming
 * service goes to [onPick], which starts the same connect flow as Accounts → add; the server, the
 * file and the charts go straight to where they begin; "See all services" goes to Accounts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstSyncSheet(
    onDismiss: () -> Unit,
    onPick: (MusicProvider) -> Unit,
    onServer: () -> Unit,
    onFile: () -> Unit,
    onCharts: () -> Unit,
    onSeeAll: () -> Unit,
) {
    val ctx = LocalContext.current
    // Open in full: at half height the second group, ready without a key, would be out of sight.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // Asked off the main thread: a web connector on a store build is another app. Kept in the sheet's
        // own composition, where it is read: a state read first in a window made after it can miss its change.
        val g by produceState<FirstServices.Groups?>(null) {
            value = withContext(Dispatchers.IO) {
                FirstServices.of(addableServices(ctx)) { FirstServices.needsKey(it.setupGuide != null, it.isConfigured(ctx), it.usesOwnCredentials(ctx)) }
            }
        }
        SheetBody(g, onPick, onServer, onFile, onCharts, onSeeAll)
    }
}

@Composable
private fun SheetBody(
    g: FirstServices.Groups?, onPick: (MusicProvider) -> Unit, onServer: () -> Unit, onFile: () -> Unit, onCharts: () -> Unit, onSeeAll: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.first_sync_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() },
        )
        Text(
            stringResource(R.string.first_sync_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        if (g != null) {
            val key: @Composable () -> Unit = {
                if (g.withKey.isNotEmpty()) {
                    GroupTitle(stringResource(R.string.first_group_key), stringResource(R.string.first_group_key_note))
                    g.withKey.forEach { p -> ServiceRow(p, withKey = true) { onPick(p) } }
                }
            }
            val ready: @Composable () -> Unit = {
                GroupTitle(stringResource(R.string.first_group_ready), null)
                g.ready.forEach { p -> ServiceRow(p, withKey = false) { onPick(p) } }
                if (g.server) StartRow(
                    { StatusMark(Icons.Filled.Dns, Tone.Accent) },
                    stringResource(R.string.services_group_servers), stringResource(R.string.first_server_note), onServer,
                )
                g.files?.let { StartRow({ ServiceLogo(it, 40.dp) }, stringResource(R.string.first_file), stringResource(R.string.first_file_note), onFile) }
                g.charts?.let { StartRow({ ServiceLogo(it, 40.dp) }, stringResource(R.string.charts_label), stringResource(R.string.first_charts_note), onCharts) }
            }
            if (g.readyFirst) { ready(); key() } else { key(); ready() }
        }
        TextButton(onClick = onSeeAll, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
            Text(stringResource(R.string.first_sync_see_all))
        }
    }
}

@Composable
private fun GroupTitle(title: String, note: String?) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A streaming service: what its key asks for, or that its own account is enough. */
@Composable
private fun ServiceRow(p: MusicProvider, withKey: Boolean, onClick: () -> Unit) = StartRow(
    { ServiceLogo(p, 40.dp) }, p.familyName,
    when {
        withKey && p.serviceId == SpotifyProvider.SERVICE -> stringResource(R.string.first_note_premium)
        withKey && p.serviceId == YouTubeProvider.SERVICE -> stringResource(R.string.first_note_daily, com.xlollx.songport.sync.QuotaMeter.YOUTUBE_SEARCH_DAILY.toInt())
        else -> stringResource(R.string.first_note_account, p.familyName)
    },
    onClick,
)

@Composable
private fun StartRow(mark: @Composable () -> Unit, title: String, note: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            mark()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
