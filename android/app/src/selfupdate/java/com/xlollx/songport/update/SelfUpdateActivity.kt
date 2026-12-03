package com.xlollx.songport.update

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.ThemeMode
import com.xlollx.songport.ui.openUrl
import kotlinx.coroutines.launch

/** "Trackhop X is out": the release notes, then Install (after allowing installs once), or the release page. */
class SelfUpdateActivity : ComponentActivity() {
    /** Bumped on every return to the screen: the "Install unknown apps" switch may have changed meanwhile. */
    private val resumed = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val release = SelfUpdate.newer(this) ?: return finish()
        val s = Store.get(this).data.settings
        setContent {
            AppTheme(ThemeMode.of(s.themeMode), dynamicColor = s.dynamicColor) {
                Surface(Modifier.fillMaxSize()) { UpdateScreen(release, resumed.intValue) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed.intValue++
    }
}

@Composable
private fun UpdateScreen(r: SelfUpdateRules.Release, resumed: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val step by SelfUpdate.step.collectAsState()
    val allowed = remember(resumed) { SelfUpdate.canInstall(ctx) }
    Column(
        Modifier.safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.notif_update_title, r.versionName), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.bell_update_have, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
        if (r.notes.isNotBlank()) {
            Text(stringResource(R.string.whats_new_row), style = MaterialTheme.typography.titleMedium)
            Text(r.notes, style = MaterialTheme.typography.bodySmall)
        }
        when {
            step == SelfUpdate.Step.Working -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.self_update_working), style = MaterialTheme.typography.bodyMedium)
            }
            // The first time: Android's "Install unknown apps" switch for Trackhop, explained before it is opened.
            !allowed -> {
                Text(stringResource(R.string.self_update_permission), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
                    }
                }) { Text(stringResource(R.string.self_update_allow)) }
            }
            else -> {
                // Manual install on mobile data: say how big it is before the tap.
                if (remember(resumed) { SelfUpdate.metered(ctx) } && r.size > 0) {
                    Text(stringResource(R.string.self_update_metered, ((r.size + 999_999) / 1_000_000).toInt()), style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { scope.launch { SelfUpdate.run(ctx.applicationContext, quiet = false) } }) {
                    Text(stringResource(R.string.self_update_install))
                }
            }
        }
        (step as? SelfUpdate.Step.Failed)?.let {
            Text(stringResource(it.text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        TextButton(onClick = { openUrl(ctx, r.pageUrl ?: "https://github.com/xlollx/Trackhop/releases/latest") }) {
            Text(stringResource(R.string.self_update_page))
        }
    }
}
