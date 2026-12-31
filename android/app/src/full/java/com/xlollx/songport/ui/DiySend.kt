package com.xlollx.songport.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.diy.SiteReport
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The app's look, for a page of the do-it-yourself connector that is an activity of its own. */
internal fun ComponentActivity.diyContent(content: @Composable () -> Unit) = setContent {
    val data by Store.get(this).state.collectAsState()
    val s = data.settings
    val mode = ThemeMode.of(s.themeMode)
    val dark = when (mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; else -> isSystemInDarkTheme() }
    LaunchedEffect(dark) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !dark; bars.isAppearanceLightNavigationBars = !dark
    }
    AppTheme(mode = mode, style = s.themeStyle, wallpaperAccents = s.wallpaperAccents, texture = s.themeTexture, fillCards = s.themeFillCards, content = content)
}

/** "See what would be sent", for a service that works: from its card. Nothing leaves from here by itself. */
class DiySendActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) { super.attachBaseContext(AppLocale.wrap(newBase)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val number = intent.getIntExtra(NUMBER, 0)
        val services = Providers.diy()
        val recipe = services?.takeIf { it.madeHere(number) }?.get(number)?.recipe ?: run { finish(); return }
        val report = runCatching { SiteReport.of(recipe, BuildConfig.VERSION_NAME) }.getOrNull()
        diyContent {
            Surface(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().safeDrawingPadding()) { DiySendPage(report, onClose = ::finish) { services.answered(number); DiyChanges.changed() } } }
        }
    }

    companion object {
        private const val NUMBER = "number"
        fun intent(ctx: Context, number: Int): Intent = Intent(ctx, DiySendActivity::class.java).putExtra(NUMBER, number)
    }
}

internal const val DIY_SEND_TEXT_TAG = "diy-send-text"

/**
 * The whole text, as it is and cannot be changed, before anything leaves: then a file, or GitHub's own page with the text in it, which the user posts or
 * not. [report]: null when none could be made. [onUsed]: the user did one of the two.
 */
@Composable
internal fun DiySendPage(report: SiteReport?, onClose: () -> Unit, onUsed: () -> Unit = {}) = Column(Modifier.fillMaxSize()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null && report != null) scope.launch {
            saved = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(report.text.toByteArray()) } }.isSuccess }
            if (saved == true) onUsed()
        }
    }
    Row(Modifier.fillMaxWidth().padding(4.dp)) { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.diy_send_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            if (report == null) { Text(stringResource(R.string.diy_send_none)); return@Column }
            Text(stringResource(R.string.diy_send_intro, report.site))
            Text(stringResource(R.string.diy_send_own_site), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.diy_send_never))
            Text(stringResource(R.string.diy_send_left_out, report.values, report.names))
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                SelectionContainer { Text(report.text, Modifier.padding(12.dp).testTag(DIY_SEND_TEXT_TAG), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
            val url = report.issueUrl
            Text(stringResource(R.string.diy_send_public))
            if (url == null) Text(stringResource(R.string.diy_send_long))
            Button(onClick = { save.launch(report.fileName) }) { Text(stringResource(R.string.diy_send_save)) }
            saved?.let { Text(stringResource(if (it) R.string.diy_send_saved else R.string.diy_send_not_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (it) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { openUrl(ctx, url ?: report.emptyIssueUrl); onUsed() }) { Text(stringResource(if (url != null) R.string.diy_send_issue else R.string.diy_send_issue_long)) }
            TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
        }
    }
}
