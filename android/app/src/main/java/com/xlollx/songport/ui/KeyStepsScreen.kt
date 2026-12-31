package com.xlollx.songport.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xlollx.songport.R
import com.xlollx.songport.auth.AuthFlow
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.GoogleClientFile
import com.xlollx.songport.providers.GoogleSignIn
import com.xlollx.songport.providers.KeyId
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.SetupGuide
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.providers.longStepsArrayRes
import com.xlollx.songport.providers.stepsArrayRes
import com.xlollx.songport.providers.fieldLabelRes
import com.xlollx.songport.providers.secretLabelRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The page's place is kept by its short name ([KeyPlace.key]). */
private val PlaceSaver = Saver<KeyPlace, String>(save = { it.key }, restore = { KeyPlace.of(it) })

/** From this font size on, two buttons side by side break their words: they go one over the other. */
private const val LARGE_TEXT = 1.3f

/**
 * Making a key of one's own, one screen at a time ([KeySteps]): for Spotify first whether the
 * account has Premium, then five steps, each with its own button to the service's page. What is
 * done and typed is kept at once ([KeyProgressStore]), so the browser, Android closing the app or a
 * restart all come back to the same step, and leaving needs no question.
 *
 * [onUseRoute]: the way in without a key, where this install has one. [onOther]: another place to
 * start from, the first sheet. [onLeave]: gone without saving, by going back from the first screen or
 * by closing the page on any step; [onClose]: the key saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KeyStepsScreen(provider: MusicProvider, guide: SetupGuide, onUseRoute: (MusicProvider) -> Unit, onOther: () -> Unit, onLeave: (back: Boolean) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val service = provider.serviceId
    val kept = remember { KeyProgressStore.of(ctx) }
    val route = remember(service) { KeylessRoute.of(ctx, provider) }
    val before = remember { kept[service] }

    var place by rememberSaveable(stateSaver = PlaceSaver) { mutableStateOf(KeyPlace.of(before?.place) ?: KeySteps.first(service)) }
    // Read back from what is kept, never put in the saved instance state: one of them is a secret.
    var clientId by remember { mutableStateOf(before?.clientId.orEmpty()) }
    var secret by remember { mutableStateOf(before?.secret.orEmpty()) }
    // Whether the way was really taken: a page opened and closed again leaves nothing to continue.
    var begun by rememberSaveable { mutableStateOf(before != null && KeySteps.begun(before)) }
    // The screen the person left the app from, or had left the page on: it says that this is where they were.
    var hereAt by rememberSaveable { mutableStateOf(before?.takeIf { KeySteps.begun(it) }?.place) }
    var error by remember { mutableStateOf<String?>(null) }
    // Said right under the Client ID: what is there cannot be one.
    var idError by remember { mutableStateOf<String?>(null) }
    val openPage = rememberPageOpener()

    fun keep() {
        val asked = place.stage == KeyStage.QUESTION || place.stage == KeyStage.NO_PREMIUM
        if (asked) begun = false
        if (begun || clientId.isNotBlank() || secret.isNotBlank()) kept.save(
            KeyProgress(service, (if (asked) KeySteps.first(service) else place).key, clientId, secret, System.currentTimeMillis()),
        ) else kept.clear(service)
    }
    fun go(to: KeyPlace, start: Boolean = true) {
        place = to; error = null; idError = null; hereAt = null
        if (start) begun = true
        keep()
    }
    fun back() { KeySteps.back(service, place)?.let { go(it, start = false) } ?: onLeave(true) }
    fun open(url: String) {
        if (place.stage == KeyStage.STEP) { begun = true; keep() }
        openPage(GoogleSignIn.chooseAccount(url))
    }
    fun saveAndConnect() {
        error = null; idError = null
        val sec = secret.trim()
        val read = KeyId.read(service, guide, clientId)
        read.refusal?.let { idError = ctx.env.text(it); return }
        val id = read.id
        if (id == null || (guide.needsSecret && sec.isEmpty())) { error = ctx.getString(R.string.setup_field_required); return }
        Store.get(ctx).updateSettings { s ->
            s.copy(clientIds = s.clientIds + (service to id), clientSecrets = if (guide.needsSecret) s.clientSecrets + (service to sec) else s.clientSecrets)
        }
        kept.clear(service)
        AuthFlow.start(ctx, provider)
        onClose()
    }
    ScreenBackHandler { back() }

    // Off to the browser (or anywhere): on the way back this screen says that it is where they were.
    val leaving by rememberUpdatedState { if ((ctx as? android.app.Activity)?.isChangingConfigurations != true && place.stage == KeyStage.STEP) hereAt = place.key }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val seen = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) leaving() }
        owner.lifecycle.addObserver(seen)
        onDispose { owner.lifecycle.removeObserver(seen) }
    }

    val large = LocalDensity.current.fontScale >= LARGE_TEXT
    // The two buttons stay at the bottom, but not where they would leave the text no room.
    val barInPage = large || LocalWindowLayout.current.short
    val onStep = place.stage == KeyStage.STEP
    val buttons: (@Composable () -> Unit)? = if (!onStep && place.stage != KeyStage.SHARED) null else {
        {
            val last = !onStep || place.step == KeySteps.COUNT
            StepButtons(
                stacked = large, showBack = KeySteps.back(service, place) != null, onBack = ::back,
                label = stringResource(if (last) R.string.setup_save_connect else R.string.key_next),
                onNext = { if (last) saveAndConnect() else go(KeySteps.next(place)) },
            )
        }
    }
    val idField: @Composable () -> Unit = {
        KeyField(clientId, stringResource(guide.fieldLabelRes), large, wrong = idError != null) { clientId = it; error = null; idError = null; begun = true; keep() }
        idError?.let { PageNote(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, tone = Tone.Error) }
    }
    val stepOf = stringResource(R.string.key_step_of, place.step, KeySteps.COUNT)
    val pageTitle = stringResource(R.string.setup_title, provider.familyName)

    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { Text(pageTitle) },
                navigationIcon = {
                    // With "Back" at the bottom for the step before, the bar's own button leaves the page.
                    if (buttons != null && KeySteps.back(service, place) != null) IconButton(onClick = { onLeave(false) }) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
                    else IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) }
                },
                actions = {
                    if (service == SpotifyProvider.SERVICE) HelpButton(Helps.fields, Helps.shareKey, Helps.clearKey, label = stringResource(R.string.help_keys_title))
                    else HelpButton(Helps.fields, Helps.clearKey, label = stringResource(R.string.help_keys_title))
                },
            )
        },
        bottomBar = {
            if (buttons != null && !barInPage) Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) { buttons() }
        },
    ) { padding ->
        // Each screen starts at its top.
        key(place.key) {
            Column(
                Modifier.fillMaxSize().padding(padding).semantics { paneTitle = if (onStep) stepOf else pageTitle }
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (place.stage) {
                    KeyStage.QUESTION -> {
                        StepTitle(stringResource(R.string.key_premium_title))
                        StepBody(stringResource(R.string.key_premium_body))
                        PrimaryButton(stringResource(R.string.key_premium_yes), Modifier.fillMaxWidth()) { go(KeyPlace(KeyStage.STEP, 1)) }
                        OutlinedButton(onClick = { go(KeyPlace(KeyStage.NO_PREMIUM)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.no)) }
                        OtherVersions(provider, route)
                    }
                    KeyStage.NO_PREMIUM -> {
                        StepTitle(stringResource(R.string.key_no_title))
                        if (route != null) {
                            StepBody(stringResource(R.string.setup_spotify_no_key_route, route.displayName))
                            PrimaryButton(stringResource(R.string.setup_use_route, route.displayName), Modifier.fillMaxWidth()) { kept.clear(service); onUseRoute(route) }
                        } else StepBody(stringResource(R.string.key_no_body))
                        WayOn(Icons.Filled.AccountCircle, stringResource(R.string.key_no_shared), stringResource(R.string.key_no_shared_note)) { go(KeyPlace(KeyStage.SHARED)) }
                        // Where YouTube Music needs no key either, its name is enough.
                        WayOn(Icons.Filled.Add, stringResource(R.string.key_no_other), if (route != null) "YouTube Music, TIDAL" else stringResource(R.string.key_no_other_note), onOther)
                        WayOn(Icons.Filled.Folder, stringResource(R.string.key_no_local), stringResource(R.string.key_no_local_note), onOther)
                    }
                    KeyStage.SHARED -> {
                        StepTitle(stringResource(R.string.key_no_shared))
                        stringArrayResource(R.array.key_shared_steps).forEachIndexed { i, step -> Numbered(i + 1, step) }
                        guide.redirectUri?.let { RedirectAddress(it) }
                        idField()
                    }
                    KeyStage.STEP -> {
                        StepCount(stepOf, place.step)
                        StepTitle(stringArrayResource(titles(service))[place.step - 1])
                        StepBody(stringArrayResource(bodies(service, guide))[place.step - 1])
                        stepLink(service, guide, place.step)?.let { url ->
                            OutlinedButton(onClick = { open(url) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (place.step == KeySteps.COUNT) stringResource(R.string.key_open_app, provider.familyName)
                                    else stringResource(R.string.key_open_site, Uri.parse(url).host.orEmpty()),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        if (place.step == REDIRECT_STEP) guide.redirectUri?.let { RedirectAddress(it) }
                        if (place.step == KeySteps.COUNT) {
                            if (service == YouTubeProvider.SERVICE) ImportClientFile { id, sec ->
                                clientId = id
                                if (sec.isNotEmpty()) secret = sec
                                error = null; idError = null; begun = true; keep()
                            }
                            idField()
                            if (guide.needsSecret) KeyField(secret, stringResource(guide.secretLabelRes), large) { secret = it; error = null; begun = true; keep() }
                        } else if (hereAt == place.key) PageNote(stringResource(R.string.key_here_again))
                        else if (place.step == 1) PageNote(stringResource(R.string.key_come_back))
                        if (place.step == 1) {
                            if (guide.longStepsArrayRes != 0) LongWay(guide, ::open)
                            TextButton(onClick = { go(KeyPlace(KeyStage.STEP, KeySteps.COUNT)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.key_have_id)) }
                        }
                        if (place == KeySteps.first(service)) OtherVersions(provider, route)
                    }
                }
                error?.let { PageNote(it, tone = Tone.Error) }
                if (buttons != null && barInPage) buttons()
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** Spotify and TIDAL ask for the app's address on the third step. */
private const val REDIRECT_STEP = 3

private fun titles(service: String): Int = when (service) {
    SpotifyProvider.SERVICE -> R.array.key_titles_spotify
    YouTubeProvider.SERVICE -> R.array.key_titles_youtube
    else -> R.array.key_titles_tidal
}

/** TIDAL's instructions have always been five: the same texts as its page with the fields. */
private fun bodies(service: String, guide: SetupGuide): Int = when (service) {
    SpotifyProvider.SERVICE -> R.array.key_bodies_spotify
    YouTubeProvider.SERVICE -> R.array.key_bodies_youtube
    else -> guide.stepsArrayRes
}

/** The page of the service a step happens on; none where the person is still on the one before. */
private fun stepLink(service: String, guide: SetupGuide, step: Int): String? =
    if (service == YouTubeProvider.SERVICE) when (step) { 1 -> guide.stepUrls.getOrNull(0); 3 -> guide.stepUrls.getOrNull(1); else -> null }
    else guide.stepUrls.getOrNull(step - 1)

/** Store builds without a plugin: other versions reach this service without a key; said once, on the first screen, with the site's page. */
@Composable
private fun OtherVersions(provider: MusicProvider, route: MusicProvider?) {
    if (route == null && OfficialOnly.keylessElsewhere(provider.serviceId)) OfficialOnlyNotice(stringResource(R.string.official_only_key, provider.familyName))
}

/** "Step 2 of 5" and five marks, the ones reached filled: a picture of the words over them. */
@Composable
private fun StepCount(words: String, step: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(words, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 1..KeySteps.COUNT) Box(
                Modifier.weight(1f).height(4.dp).clip(CircleShape)
                    .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
}

@Composable
private fun StepBody(text: String) { Text(text, style = MaterialTheme.typography.bodyLarge) }

@Composable
private fun PrimaryButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 48.dp).themeAction(ButtonDefaults.shape), colors = themedButtonColors()) {
        Text(label, textAlign = TextAlign.Center)
    }
}

/** "Back" and the way on: side by side, or with large text one over the other, the way on first. */
@Composable
private fun StepButtons(stacked: Boolean, showBack: Boolean, onBack: () -> Unit, label: String, onNext: () -> Unit) {
    val back: @Composable (Modifier) -> Unit = { m ->
        OutlinedButton(onClick = onBack, modifier = m.heightIn(min = 48.dp)) { Text(stringResource(R.string.nav_back), textAlign = TextAlign.Center) }
    }
    if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(label, Modifier.fillMaxWidth(), onNext)
        if (showBack) back(Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showBack) back(Modifier.weight(1f))
        PrimaryButton(label, Modifier.weight(1f), onNext)
    }
}

/** One of the ways on without Premium: a card to tap. */
@Composable
private fun WayOn(icon: ImageVector, title: String, note: String, onClick: () -> Unit) {
    PageCard {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Numbered(n: Int, text: String, link: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text("$n.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(24.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (link != null) TextButton(onClick = link) { Text(stringResource(R.string.setup_open_step)) }
    }
}

/** An address to copy: the one the service sends the sign-in back to, or a page no browser opened. */
@Composable
private fun RedirectAddress(uri: String) {
    val clipboard = LocalClipboardManager.current
    var copied by rememberSaveable { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) { Text(uri, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) }
            TextButton(onClick = { clipboard.setText(AnnotatedString(uri)); copied = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (copied) R.string.setup_copied else R.string.setup_copy))
            }
        }
    }
}

/** Opens a page in the browser; on a phone with none, a dialog with its address to copy. */
@Composable
internal fun rememberPageOpener(): (String) -> Unit {
    val ctx = LocalContext.current
    var unopened by rememberSaveable { mutableStateOf<String?>(null) }
    unopened?.let { url ->
        FitDialog(
            onDismissRequest = { unopened = null },
            confirmButton = { QuietButton(onClick = { unopened = null }) { Text(stringResource(R.string.ai_done_close)) } },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.key_no_browser))
                    RedirectAddress(url)
                }
            },
        )
    }
    return { url -> if (!BridgePlugin.launch { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) unopened = url }
}

/** A part of the key, typed or pasted with a tap: beside the field, or under it with large text. */
@Composable
private fun KeyField(value: String, label: String, stacked: Boolean, wrong: Boolean = false, onChange: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val field: @Composable (Modifier) -> Unit = { m -> OutlinedTextField(value, onChange, m, label = { Text(label) }, isError = wrong, singleLine = true) }
    val paste: @Composable () -> Unit = {
        TextButton(onClick = { clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let(onChange) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Filled.ContentPaste, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.lastfm_key_paste))
        }
    }
    if (stacked) Column { field(Modifier.fillMaxWidth()); paste() }
    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { field(Modifier.weight(1f)); paste() }
}

/** Google: the client file from "Download JSON" fills both fields, nothing to copy by hand. */
@Composable
private fun ImportClientFile(onRead: (id: String, secret: String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Null until a file is picked, then whether it was read.
    var read by remember { mutableStateOf<Boolean?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val client = try {
                withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } }?.let { GoogleClientFile.parse(it) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (client != null) onRead(client.id, client.secret)
            read = client != null
        }
    }
    OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Filled.FileOpen, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.setup_import_google_file), textAlign = TextAlign.Center)
    }
    read?.let { ok -> PageNote(stringResource(if (ok) R.string.setup_import_google_ok else R.string.setup_import_google_bad), tone = if (ok) Tone.Ok else Tone.Error) }
}

/** The way that worked before Google's quick page (one key for several accounts, or when that page fails): closed until asked for. */
@Composable
private fun LongWay(guide: SetupGuide, open: (String) -> Unit) {
    var shown by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { shown = !shown }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(if (shown) R.string.setup_long_way_hide else R.string.setup_long_way_show))
    }
    if (shown) stringArrayResource(guide.longStepsArrayRes).forEachIndexed { i, step ->
        Numbered(i + 1, step, guide.longStepUrls.getOrNull(i)?.let { url -> { open(url) } })
    }
}

/** Where a key was left: "Spotify: you are at step 3 of 5." */
@Composable
internal fun keyProgressLine(p: KeyProgress): String {
    val name = com.xlollx.songport.providers.Providers.byId(p.service)?.familyName ?: p.service
    val place = KeyPlace.of(p.place)
    return if (place?.stage == KeyStage.STEP) stringResource(R.string.key_left_at, name, place.step, KeySteps.COUNT) else stringResource(R.string.key_left_shared, name)
}

/** The same beside other things on the Syncs tab: the line, "Continue", and an X that puts the card away. */
@Composable
internal fun KeyProgressCard(p: KeyProgress, onContinue: () -> Unit, onDismiss: () -> Unit) {
    PageCard {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(keyProgressLine(p), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onContinue, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 0.dp)) { Text(stringResource(R.string.connect_continue)) }
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
