package com.xlollx.songport.ui

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.OpenOn
import com.xlollx.songport.sync.ShazamShare
import com.xlollx.songport.sync.TikTokShare
import com.xlollx.songport.sync.TrackLinks
import com.xlollx.songport.sync.TrackLookup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Opens a music service's page in its app or the browser, never in Trackhop: who lets Android open that service's
 * links here ([MusicLinks]) would get the same page back for ever. False when nothing on the phone opens it.
 */
internal fun openOutside(ctx: Context, url: String): Boolean {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    val pm = ctx.packageManager
    if (MusicLinks.enabled(ctx) && pm.queryIntentActivities(view, 0).any { it.activityInfo.packageName == ctx.packageName }) {
        val other = pm.queryIntentActivities(view, 0).firstOrNull { it.activityInfo.packageName != ctx.packageName }?.activityInfo
        if (other != null) view.setClassName(other.packageName, other.name)
        // Android names only Trackhop for the links it was given: whatever opens any web page, then.
        else view.selector = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).addCategory(Intent.CATEGORY_BROWSABLE)
    }
    return runCatching { ctx.startActivity(view) }.isSuccess
}

/** The song a shared text names, for the links only Trackhop's own readers know. */
private suspend fun sharedSong(ctx: Context, ref: TrackLinks.Ref, text: String) = when (ref.service) {
    ShazamShare.SERVICE -> ShazamShare.track(text)
    TikTokShare.SERVICE -> (Regex("""https?://\S+""").find(text)?.value?.let { TikTokShare.sound(it) } as? TikTokShare.Sound.Song)?.track
    else -> TrackLookup.ofLink(ctx.env, ref, text)
}

/** What became of the link. */
private sealed interface Went {
    data object Looking : Went
    data class Opened(val place: OpenOn.Place) : Went
    data object Nowhere : Went
}

/**
 * A music link that arrived, for who picked a service to open them on: it opens there by itself, and this sheet, which
 * waits in Trackhop, says what opened and leads to the rest (another service, a playlist: [onOther], as without a choice).
 */
@Composable
fun OpenOnSheet(text: String, onClose: () -> Unit, onOther: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    var service by rememberSaveable { mutableStateOf(store.data.settings.openOn) }
    val name = OpenOn.choice(service)?.name.orEmpty()
    var went by remember { mutableStateOf<Went>(Went.Looking) }
    // Opened once per link and service: not again when the screen is made anew (another language, the process back).
    var done by rememberSaveable(text) { mutableStateOf("") }
    var picking by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(text, service) {
        went = Went.Looking
        val place = try {
            withContext(Dispatchers.IO) { OpenOn.find(ctx.env, text, service) { ref, whole -> sharedSong(ctx, ref, whole) } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        onMain {
            went = if (place != null && (done == service || openOutside(ctx, place.url))) { done = service; Went.Opened(place) } else Went.Nowhere
        }
    }
    AppSheet(
        title = { Text(stringResource(if (went is Went.Opened) R.string.open_on_opened else if (went == Went.Nowhere) R.string.open_on_button else R.string.open_on_opening, name)) },
        onDismiss = onClose, modifier = Modifier.testTag("open_on_sheet"),
        actions = {
            val opened = (went as? Went.Opened)?.place
            SheetActions(
                stringResource(R.string.ai_done_close), onClose,
                main = if (went == Went.Looking) null else stringResource(if (opened != null) R.string.open_on_button else R.string.open_on_other, name),
                onMain = { if (opened != null) openOutside(ctx, opened.url) else onOther() },
                other = if (went == Went.Nowhere) null else stringResource(R.string.open_on_other), onOther = onOther,
            )
        },
    ) {
        when (val w = went) {
            Went.Looking -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.loading))
            }
            Went.Nowhere -> SheetIntro(stringResource(R.string.open_on_not_there, name))
            is Went.Opened -> {
                w.place.song?.let { TrackLine(it, emphasis = true) }
                if (w.place.how == OpenOn.How.SEARCH) SheetIntro(stringResource(R.string.open_on_search))
            }
        }
        SheetCard { OpenOnRow(service) { picking = true } }
    }
    if (picking) OpenOnChoice(service, onDismiss = { picking = false }) { id ->
        picking = false
        store.updateSettings { it.copy(openOn = id) }
        if (id.isEmpty()) onOther() else service = id
    }
}

@Composable
private fun OpenOnRow(service: String, onClick: () -> Unit) {
    val name = OpenOn.choice(service)?.name
    PrefRow(
        Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.open_on_title),
        if (name == null) stringResource(R.string.open_on_off) else stringResource(R.string.open_on_summary, name), Modifier.testTag("open_on"),
        onClick = onClick,
    )
}

/** The services, "nothing by itself" first. */
@Composable
private fun OpenOnChoice(selected: String, onDismiss: () -> Unit, onSelect: (String) -> Unit) = ChoiceDialog(
    title = stringResource(R.string.open_on_title),
    options = listOf("" to stringResource(R.string.open_on_none_choice)) + OpenOn.CHOICES.map { it.id to it.name },
    selected = selected, onDismiss = onDismiss, note = stringResource(R.string.open_on_about),
    leading = { id ->
        // The row says the name: the mark is only to be seen.
        Box(Modifier.size(32.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            if (id.isEmpty()) Icon(Icons.Filled.Block, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            else ServiceLogo(id, OpenOn.color(id), OpenOn.choice(id)?.name.orEmpty(), 32.dp)
        }
    },
    onSelect = onSelect,
)

/** Settings: the service music links open on, and under it, while Trackhop is offered for tapped links, Android's own page for them. */
@Composable
internal fun OpenOnSettings(store: Store, openOn: String, tapped: Boolean) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OpenOnRow(openOn) { picking = true }
    if (picking) OpenOnChoice(openOn, onDismiss = { picking = false }) { id -> picking = false; store.updateSettings { it.copy(openOn = id) } }
    if (tapped && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) AndroidLinksRow()
}

/** Since Android 12 a tapped link reaches an app only for the sites the person allows on Android's page: how many are, and the way there. */
@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun AndroidLinksRow() {
    val ctx = LocalContext.current
    var hosts by remember { mutableStateOf(allowedHosts(ctx)) }
    LifecycleResumeEffect(Unit) { hosts = allowedHosts(ctx); onPauseOrDispose { } }
    PrefRow(
        Icons.Filled.Link, stringResource(R.string.open_on_android),
        if (hosts.isEmpty()) stringResource(R.string.open_on_android_none) else stringResource(R.string.open_on_android_some, hosts.joinToString(", ")),
        Modifier.testTag("open_on_android"),
    ) {
        runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun allowedHosts(ctx: Context): List<String> = runCatching {
    val state = ctx.getSystemService(DomainVerificationManager::class.java)?.getDomainVerificationUserState(ctx.packageName)
    state?.hostToStateMap.orEmpty().filter { (host, s) -> !host.endsWith("trackhop.org") && s != DomainVerificationUserState.DOMAIN_STATE_NONE }.keys.sorted()
}.getOrDefault(emptyList())
