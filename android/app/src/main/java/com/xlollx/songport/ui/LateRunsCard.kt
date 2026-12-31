package com.xlollx.songport.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.xlollx.songport.R
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.sync.LateRuns
import com.xlollx.songport.sync.LateWatch

internal const val LATE_CARD_TAG = "late-runs"

/** The late line as of this opening of the page (sync/LateWatch): looked at again each time the app comes to the front. */
@Composable
internal fun rememberLate(): LateRuns.Late? {
    val ctx = LocalContext.current
    var late by remember { mutableStateOf<LateRuns.Late?>(null) }
    LifecycleResumeEffect(Unit) {
        late = LateWatch.line(ctx)
        onPauseOrDispose { }
    }
    return late
}

/** Phones named by [R.string.settings_battery_desc], and their sister brands: they stop background apps by a setting of their own. */
private val OWN_BATTERY_PAGE = setOf("xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme", "oneplus", "vivo", "samsung")

/** Android held a sync back: planned and real start, why, and the way to the phone's battery page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LateRunsCard(late: LateRuns.Late, data: StoreData, onNotNow: () -> Unit) {
    val ctx = LocalContext.current
    val name = data.jobs.firstOrNull { it.id == late.jobId }?.let { it.name.ifBlank { it.source.playlistName } } ?: return
    fun time(at: Long) = DateUtils.formatDateTime(ctx, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
    val exempt = remember(late) { LateWatch.exempt(ctx) }
    val own = Build.MANUFACTURER.lowercase() in OWN_BATTERY_PAGE
    Card(Modifier.fillMaxWidth().testTag(LATE_CARD_TAG), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.late_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                if (late.started > 0) stringResource(R.string.late_started, name, time(late.due), time(late.started)) else stringResource(R.string.late_waiting, name, time(late.due)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.late_why) + when { exempt -> "\n" + stringResource(R.string.late_exempt); own -> "\n" + stringResource(R.string.settings_battery_desc); else -> "" },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                TextButton(onClick = { LateWatch.notNow(ctx); onNotNow() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sched_not_now)) }
                TextButton(
                    onClick = {
                        // Out of the list already: the app's own page has the phone maker's battery setting.
                        val page = if (exempt) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                            else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        runCatching { ctx.startActivity(page) }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.settings_battery_button)) }
            }
        }
    }
}
