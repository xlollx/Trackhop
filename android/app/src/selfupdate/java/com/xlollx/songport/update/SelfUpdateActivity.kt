package com.xlollx.songport.update

import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.BrandMark
import com.xlollx.songport.ui.SectionCard
import com.xlollx.songport.ui.StatusPill
import com.xlollx.songport.ui.ThemeMode
import com.xlollx.songport.ui.Tone
import com.xlollx.songport.ui.openUrl
import com.xlollx.songport.ui.themeAction
import com.xlollx.songport.ui.themedButtonColors

/**
 * "Trackhop X is out": the notes, then one button whose words and progress change in place: Update →
 * Downloading… → Checking… → Android's install dialog. Opened by the person's Update it goes on by
 * itself; when Android must first allow Trackhop to install apps, it goes on once they come back with
 * it allowed. On mobile data the size is said first, and Update on this screen is the one tap.
 */
class SelfUpdateActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) { super.attachBaseContext(com.xlollx.songport.ui.AppLocale.wrap(newBase)) }

    /** Bumped on every return to the screen: the "Install unknown apps" switch may have changed meanwhile. */
    private val resumed = mutableIntStateOf(0)
    /** The person asked for the update and it has not started yet: it starts as soon as it may. */
    private val asked = mutableStateOf(false)
    /** They tapped a button on this screen, where the size on mobile data is said. */
    private val meteredOk = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val release = SelfUpdate.newer(this) ?: return finish()
        // Made anew (rotation, or Android restarting Trackhop after the switch): what was asked carries on.
        asked.value = savedInstanceState?.getBoolean(KEY_ASKED) ?: intent.getBooleanExtra(SelfUpdate.EXTRA_START, false)
        meteredOk.value = savedInstanceState?.getBoolean(KEY_METERED_OK) ?: false
        val s = Store.get(this).data.settings
        setContent {
            AppTheme(ThemeMode.of(s.themeMode), style = s.themeStyle, wallpaperAccents = s.wallpaperAccents, texture = s.themeTexture, fillCards = s.themeFillCards) {
                Surface(Modifier.fillMaxSize()) { UpdateScreen(release, resumed.intValue, asked, meteredOk) }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(SelfUpdate.EXTRA_START, false)) asked.value = true
    }

    override fun onResume() {
        super.onResume()
        resumed.intValue++
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ASKED, asked.value)
        outState.putBoolean(KEY_METERED_OK, meteredOk.value)
    }

    private companion object {
        const val KEY_ASKED = "asked"
        const val KEY_METERED_OK = "metered_ok"
    }
}

@Composable
private fun UpdateScreen(r: SelfUpdateRules.Release, resumed: Int, asked: MutableState<Boolean>, meteredOk: MutableState<Boolean>) {
    val ctx = LocalContext.current
    val step by SelfUpdate.step.collectAsState()
    val verified by SelfUpdate.verified.collectAsState()
    val canInstall = remember(resumed) { SelfUpdate.canInstall(ctx) }
    val metered = remember(resumed) { SelfUpdate.metered(ctx) }
    val busy = step is SelfUpdate.Step.Working || step is SelfUpdate.Step.Handed
    val downloaded = remember(resumed, busy) { SelfUpdate.downloaded(ctx, r) }

    // Android's question left unanswered: looked at on every return here, and while this screen waits.
    LaunchedEffect(resumed, step is SelfUpdate.Step.Handed) {
        while (SelfUpdate.step.value is SelfUpdate.Step.Handed) {
            withContext(Dispatchers.IO) { SelfUpdate.release(ctx) }
            delay(5_000)
        }
    }

    // One tap: asked for (the bell's Update, or Allow before the switch) and allowed, it starts by itself, once.
    LaunchedEffect(asked.value, canInstall, metered, meteredOk.value, downloaded, busy) {
        if (SelfUpdateRules.goOn(asked.value, canInstall, busy, metered, meteredOk.value, downloaded)) {
            asked.value = false
            SelfUpdate.start(ctx)
        }
    }

    // The release's own notes in the app's language, else GitHub's body made readable.
    val language = LocalConfiguration.current.locales[0]?.language.orEmpty()
    val cleaned = remember(r) { SelfUpdateRules.cleanNotes(r.notes) }
    val local by produceState<String?>(null, r, language) { value = SelfUpdate.localNotes(ctx, r, language) }

    UpdateLayout(
        versionName = r.versionName, notes = local ?: cleaned, step = step, canInstall = canInstall,
        meteredMb = if (metered && !downloaded && r.size > 0) ((r.size + 999_999) / 1_000_000).toInt() else null,
        checked = verified == r.versionName,
        onUpdate = {
            meteredOk.value = true
            if (canInstall) SelfUpdate.start(ctx) else {
                // The first time: Android's switch, explained here; back with it on, the update goes on.
                asked.value = true
                SelfUpdate.openInstallSetting(ctx)
            }
        },
        onPage = { openUrl(ctx, r.pageUrl ?: "https://github.com/xlollx/Trackhop/releases/latest") },
    )
}

/** The screen itself, without Android's state: also what the screenshots draw. */
@Composable
internal fun UpdateLayout(
    versionName: String, notes: String, step: SelfUpdate.Step, canInstall: Boolean, meteredMb: Int?, checked: Boolean,
    onUpdate: () -> Unit, onPage: () -> Unit,
) {
    // Handed to Android: still "Installing…", not the Update button again, until Android ends the process.
    val handed = step is SelfUpdate.Step.Handed
    val working = step as? SelfUpdate.Step.Working ?: if (handed) SelfUpdate.Step.Working(SelfUpdate.Phase.INSTALLING) else null
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Header(versionName)
            if (notes.isNotBlank()) {
                SectionCard(title = stringResource(R.string.whats_new_row), modifier = Modifier.animateContentSize()) { Notes(notes) }
            }
            TextButton(onClick = onPage) {
                Text(stringResource(R.string.self_update_page))
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
            }
        }
        // Sticky at the bottom, however long the notes: what to do, and how far it is.
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            (step as? SelfUpdate.Step.Failed)?.let { Line(Icons.Filled.ErrorOutline, stringResource(it.text), MaterialTheme.colorScheme.error) }
            if (working == null && !canInstall) {
                Line(Icons.Filled.InstallMobile, stringResource(R.string.self_update_permission), MaterialTheme.colorScheme.primary)
            }
            if (working == null && meteredMb != null) {
                Text(stringResource(R.string.self_update_metered, meteredMb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (checked) Line(Icons.Filled.VerifiedUser, stringResource(R.string.self_update_checked), MaterialTheme.colorScheme.primary)
            if (handed) Line(Icons.Filled.InstallMobile, stringResource(R.string.self_update_handed), MaterialTheme.colorScheme.primary)
            if (working != null) ProgressButton(working, handed) else {
                // The style's main action (Vinyl's black and gold, Satin's label), Material's primary in Default.
                Button(
                    onClick = onUpdate, modifier = Modifier.fillMaxWidth().height(56.dp).themeAction(ButtonDefaults.shape),
                    colors = themedButtonColors(),
                ) {
                    Text(
                        stringResource(
                            when {
                                !canInstall -> R.string.self_update_allow
                                step is SelfUpdate.Step.Failed -> R.string.self_update_try_again
                                else -> R.string.bell_update_update
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(versionName: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // The app's mark on a tile in the theme's colours (the launcher icon's tile, corners at 0.24 of the side).
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { BrandMark(44.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.notif_update_title, versionName), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            StatusPill(stringResource(R.string.bell_update_have, BuildConfig.VERSION_NAME), Tone.Neutral)
        }
    }
}

/** The notes, a bullet's lines hanging under its first. */
@Composable
private fun Notes(notes: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in notes.lines()) {
            when {
                line.isBlank() -> Spacer(Modifier.height(2.dp))
                line.startsWith("• ") -> Row {
                    Text("•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(16.dp))
                    Text(line.removePrefix("• "), style = MaterialTheme.typography.bodyMedium)
                }
                else -> Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Line(icon: ImageVector, text: String, tint: Color) {
    val error = MaterialTheme.colorScheme.error
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = if (tint == error) error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The button while it works: its words say the step, its fill how far the download is (a spinner when that is unknown). */
@Composable
private fun ProgressButton(w: SelfUpdate.Step.Working, handed: Boolean = false) {
    val label = if (handed) stringResource(R.string.self_update_installing_now) else when (w.phase) {
        SelfUpdate.Phase.DOWNLOADING -> w.progress?.let { stringResource(R.string.self_update_downloading_pct, (it * 100).toInt()) }
            ?: stringResource(R.string.self_update_downloading)
        SelfUpdate.Phase.CHECKING -> stringResource(R.string.self_update_checking)
        SelfUpdate.Phase.INSTALLING -> stringResource(R.string.self_update_installing)
    }
    val fraction by animateFloatAsState(w.progress ?: 0f, label = "download")
    Box(
        Modifier.fillMaxWidth().height(56.dp).clip(ButtonDefaults.shape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (w.progress != null) {
            Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(fraction).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (w.progress == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}
