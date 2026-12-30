package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.Store
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.notify.SiteNotices
import com.xlollx.songport.update.AppUpdates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The notices from us ([SiteNotices]) in the app: read only while Trackhop is open, once a day at most, beside the update
 * check. Until the person chooses they are on where that check is; off in the F-Droid build and where F-Droid,
 * Obtainium and the like installed Trackhop (F-Droid counts a look at the developer's site nobody asked for as tracking).
 */
internal object AppSiteNotices {
    fun on(ctx: Context, s: Settings): Boolean = SiteNotices.ready && (s.siteNotices ?: byDefault(AppUpdates.enabled(ctx), AppUpdates.updateElsewhere(ctx)))

    fun byDefault(updateCheck: Boolean, updatedBy: String?): Boolean = updateCheck && updatedBy == null

    suspend fun look(ctx: Context) = withContext(Dispatchers.IO) {
        val on = on(ctx, Store.get(ctx).data.settings)
        runCatching { SiteNotices.look(on, File(ctx.filesDir, "site-notices"), BuildConfig.VERSION_NAME, if (BuildConfig.STORE_BUILD) SiteNotices.Place.STORE else SiteNotices.Place.APP) }
        val language = ctx.resources.configuration.locales[0].toLanguageTag()
        SiteNotices.post(NotifyHistory.of(ctx.filesDir), ctx.getString(R.string.site_notice_title), language)
    }
}

/** The notices to show now, looked up again each time the app comes to the front. */
@Composable
internal fun siteNotices(): List<SiteNotices.Notice> {
    if (!SiteNotices.ready) return emptyList()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now by SiteNotices.current.collectAsState()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        scope.launch { AppSiteNotices.look(ctx) }
        onPauseOrDispose { }
    }
    return now
}

/** A notice on the card of the service it is about. */
@Composable
internal fun SiteNoticeLine(n: SiteNotices.Notice) {
    val ctx = LocalContext.current
    val words = n.words(ctx.resources.configuration.locales[0].toLanguageTag())
    Spacer(Modifier.height(8.dp))
    PageNote(words, icon = Icons.Filled.Campaign, trailing = n.link?.let { link -> { TextButton(onClick = { openUrl(ctx, link) }) { Text(stringResource(R.string.site_notice_more)) } } })
}

/** Settings › About: the switch. Not there in a build that has no key to check the notices with. */
@Composable
internal fun SiteNoticesSwitch(store: Store, settings: Settings) {
    if (!SiteNotices.ready) return
    val ctx = LocalContext.current
    LaunchedEffect(settings.siteNotices) { if (settings.siteNotices != null) AppSiteNotices.look(ctx) }
    PrefSwitch(Icons.Filled.Campaign, stringResource(R.string.settings_site_notices), stringResource(R.string.settings_site_notices_summary), AppSiteNotices.on(ctx, settings)) { v ->
        store.updateSettings { it.copy(siteNotices = v) }
    }
}
