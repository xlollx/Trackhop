package com.xlollx.songport.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The home-screen widgets made with Glance, in the phone's own colours (Material You); a sync with
 * a colour shows in its card's colours and style ([CardLook]):
 * - [SyncListWidget]: every sync, a tap on ▶ runs it, a failed one shows in red;
 * - [OneSyncWidget]: one sync chosen when the widget is placed, with its last result and ▶;
 * - [SyncAllWidget]: one tile, "Sync all".
 * The first widget ([SyncWidget], plain RemoteViews) stays as it was for those who have it.
 */
object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Redraws every widget: after a sync starts or ends, or the syncs change. */
    fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        SyncWidget.refresh(app)
        scope.launch {
            runCatching { SyncListWidget().updateAll(app) }
            runCatching { OneSyncWidget().updateAll(app) }
            runCatching { SyncAllWidget().updateAll(app) }
        }
        if (SyncState.running.value.isNotEmpty()) tick(app)
    }

    /** A sync as the widgets show it. */
    class Row(val id: String, val name: String,
        /** The sync's card colours and style; null for a sync with no colour. */
        val look: CardLook?, val status: String, val failed: Boolean, val running: Boolean, val toCheck: Int,
        /** The services, "Spotify → TIDAL": syncs of one playlist to several services share a name. */
        val route: String, val target: String,
        /** The connectors' ids, for their marks. */
        val sourceId: String, val targetId: String,
        /** The id of the multi sync this row stands for (its card is on [id], the sync of its source); null for a classic sync. */
        val group: String? = null,
        /** How far a running sync is, 0-100; null when it is not running or the step has no total yet (a bar with no end). */
        val progress: Int? = null)

    /** A widget this short (dp) drops its second line: a compact size must still read at a glance. */
    fun compact(heightDp: Float): Boolean = heightDp < 110f

    /** Where a multi sync stands: [place] of [total] services, the one running counting as not yet done; null before it starts. */
    fun groupPercent(place: Int, total: Int): Int? =
        if (place <= 0 || total <= 0) null else ((place - 1) * 100 / total).coerceIn(0, 99)

    private var ticker: kotlinx.coroutines.Job? = null

    /** While a sync runs, redraws the widgets every few seconds so their bars move; stops by itself when nothing runs. */
    private fun tick(app: Context) {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (SyncState.running.value.isNotEmpty()) {
                kotlinx.coroutines.delay(4_000)
                runCatching { SyncListWidget().updateAll(app) }
                runCatching { OneSyncWidget().updateAll(app) }
            }
            runCatching { SyncListWidget().updateAll(app) }
            runCatching { OneSyncWidget().updateAll(app) }
            runCatching { SyncAllWidget().updateAll(app) }
        }
    }

    /** The syncs the widgets list: the classic ones and one per multi sync (the sync of its source), as the Syncs tab does. */
    fun listed(data: com.xlollx.songport.data.StoreData): List<SyncJob> =
        com.xlollx.songport.ui.NwayUi.listedSyncs(data).filter { !it.twin }

    fun rows(ctx: Context): List<Row> {
        val data = Store.get(ctx).data
        val running = SyncState.running.value.keys
        return listed(data).map { row(ctx, it, running) }
    }

    fun row(ctx: Context, job: SyncJob, running: Set<String> = SyncState.running.value.keys): Row {
        val data = Store.get(ctx).data
        val last = data.reports.firstOrNull { it.jobId == job.id && !it.partial && !it.stopped }
        val status = when {
            job.id in running -> SyncState.running.value[job.id]?.percent?.let { ctx.getString(R.string.widget_running_percent, it) } ?: ctx.getString(R.string.widget_running)
            last == null -> ctx.getString(R.string.last_run_never)
            !job.enabled -> ctx.getString(R.string.disabled)
            !last.ok -> ctx.getString(R.string.result_error, last.error)
            else -> ctx.getString(R.string.widget_last, android.text.format.DateUtils.getRelativeTimeSpanString(last.startedEpoch, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS, android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE), ctx.getString(R.string.result_added_removed, last.added, last.removed))
        }
        // A sync turned off asks for nothing.
        val asks = last?.takeIf { job.enabled }
        val failed = asks != null && !asks.ok
        val toFix = asks?.let { it.reviewTracks.size + it.unmatched.size + it.refusedTracks.size } ?: 0
        fun service(id: String) = com.xlollx.songport.providers.Providers.byId(id)?.familyName ?: id
        val from = job.radio?.station ?: service(job.source.provider)
        val to = service(job.target.provider)
        val group = com.xlollx.songport.shared.Nway.anchored(data, job)
        if (group != null) {
            // A multi sync: it runs as a whole, and shows where the run stands ("TIDAL · 2 of 6").
            val members = com.xlollx.songport.shared.Nway.members(data.jobs, group.id).let { all ->
                com.xlollx.songport.shared.NwayRun.sourceFirst(all, com.xlollx.songport.shared.Nway.source(group, all)?.down?.id)
            }
            val run = com.xlollx.songport.shared.NwayRun.of(members, SyncState.running.value, SyncState.batchOf(group.id))
            val text = run?.let {
                val name = it.now?.let { n -> com.xlollx.songport.shared.NwayRun.named(it, com.xlollx.songport.ui.nwayMemberLabel(ctx, n.member.playlist.provider, n.member.playlist.playlistId)) }
                when {
                    name != null && it.place > 0 -> ctx.getString(R.string.nway_run_place, name, it.place, it.total)
                    name != null -> name
                    it.place > 0 -> ctx.getString(R.string.nway_run_services, it.place, it.total)
                    else -> ctx.getString(R.string.widget_running)
                }
            }
            return Row(job.id, group.name.ifBlank { job.name }, CardLook.of(job, data.settings.cardAccent, widgetStyleKey(data.settings)), text ?: status, text == null && failed, run != null,
                toFix, members.joinToString(" → ") { service(it.playlist.provider) }, to,
                members.firstOrNull()?.playlist?.provider ?: job.target.provider, members.getOrNull(1)?.playlist?.provider ?: job.target.provider, group.id,
                run?.let { groupPercent(it.place, it.total) })
        }
        return Row(job.id, job.name, CardLook.of(job, data.settings.cardAccent, widgetStyleKey(data.settings)), status, failed && job.id !in running, job.id in running,
            toFix, "$from → $to", to,
            job.source.provider, job.target.provider, null,
            if (job.id in running) SyncState.running.value[job.id]?.percent else null)
    }

    internal val JOB = ActionParameters.Key<String>("job")
    internal val CHOSEN = stringPreferencesKey("job")
}

/** ▶ on a widget: runs that sync (or all of them), as the app's own button does. */
class RunSyncAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val job = parameters[Widgets.JOB]
        // A multi sync's ▶ runs the whole group, as Sync now on its card does.
        val group = job?.let { id -> Store.get(context).job(id)?.let { com.xlollx.songport.shared.Nway.anchored(Store.get(context).data, it) } }
        if (group != null) com.xlollx.songport.ui.NwayUi.run(context, group) else Scheduler.runNow(context, job ?: SyncWorker.ALL)
        Widgets.refresh(context)
    }
}

private val red = ColorProvider(Color(0xFFE5484D))

/** A colour for the phone's light and dark mode. */
private fun dayNight(light: Color, dark: Color): ColorProvider = androidx.glance.color.ColorProvider(day = light, night = dark)

/** ▶ (or "sync all" without [job]); on a coloured sync's card, in the card's colour as its controls are in the app. */
@Composable
private fun RunButton(job: String?, size: Int = 40, look: CardLook? = null) {
    Box(
        GlanceModifier.size(size.dp).cornerRadius((size / 2).dp)
            .background(look?.let { dayNight(it.light.copy(alpha = 0.30f), it.dark.copy(alpha = 0.40f)) } ?: GlanceTheme.colors.primaryContainer)
            .clickable(actionRunCallback<RunSyncAction>(if (job != null) actionParametersOf(Widgets.JOB to job) else actionParametersOf())),
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageProvider(if (job == null) R.drawable.ic_widget_sync else R.drawable.ic_widget_play), LocalContext.current.getString(if (job == null) R.string.sync_all else R.string.widget_run),
            GlanceModifier.size((size / 2).dp), colorFilter = ColorFilter.tint(look?.let { dayNight(it.inkLight, it.inkDark) } ?: GlanceTheme.colors.onPrimaryContainer))
    }
}

/**
 * A sync's surface on a widget: [base] as it always was for a sync with no colour; for a coloured
 * one, the card's tint over it and the card's style: a band or a pill along the leading edge, or
 * the colour all round (outline); the wash keeps the tint alone. [fill]: as tall as the widget.
 */
@Composable
private fun CardSurface(look: CardLook?, base: ColorProvider, corner: Int, modifier: GlanceModifier, fill: Boolean = false, content: @Composable () -> Unit) {
    val whole = if (fill) GlanceModifier.fillMaxSize() else GlanceModifier.fillMaxWidth()
    if (look == null) {
        Box(modifier.cornerRadius(corner.dp).background(base)) { content() }
        return
    }
    val accent = dayNight(look.light, look.dark)
    val border = if (look.outlined) 2 else 0
    Box(modifier.cornerRadius(corner.dp).background(if (look.outlined) accent else base).padding(border.dp)) {
        Box(whole.cornerRadius((corner - border).dp).background(base)) {
            Row(whole.background(dayNight(look.tintLight, look.tintDark)), verticalAlignment = Alignment.CenterVertically) {
                look.mark?.let { m ->
                    if (m.insetDp > 0f) Spacer(GlanceModifier.width(m.insetDp.dp))
                    if (m.short) Box(GlanceModifier.width(m.widthDp.dp).height(22.dp).cornerRadius((m.widthDp / 2).dp).background(accent)) {}
                    else Box(GlanceModifier.width(m.widthDp.dp).fillMaxHeight().background(accent)) {}
                }
                Box(if (fill) GlanceModifier.defaultWeight().fillMaxHeight() else GlanceModifier.defaultWeight()) { content() }
            }
        }
    }
}

/** The bar of a running sync: its fraction, or a bar with no end while the step has no total. */
@Composable
private fun RunBar(r: Widgets.Row, look: CardLook?) {
    if (!r.running) return
    val color = look?.let { dayNight(it.light, it.dark) } ?: GlanceTheme.colors.primary
    val track = GlanceTheme.colors.onSurfaceVariant
    Spacer(GlanceModifier.height(4.dp))
    if (r.progress != null) androidx.glance.appwidget.LinearProgressIndicator(r.progress / 100f, GlanceModifier.fillMaxWidth(), color = color, backgroundColor = track)
    else androidx.glance.appwidget.LinearProgressIndicator(GlanceModifier.fillMaxWidth(), color = color, backgroundColor = track)
}

private fun openApp(ctx: Context) = actionStartActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** What a tap on a widget's sync row sends to MainActivity: by id only, never by name (syncs of different kinds share names). */
object WidgetTap {
    /** [uri] makes each row's pending intent distinct; [jobId] is the id of the card to scroll to and light up. */
    data class Target(val uri: String, val jobId: String)

    /** A classic sync by its own id; a multi sync by its group id (its card is on the anchor sync [jobId]). */
    fun of(jobId: String, groupId: String?): Target =
        if (groupId != null) Target("trackhop://group/" + java.net.URLEncoder.encode(groupId, "UTF-8"), jobId)
        else Target("trackhop://sync/" + java.net.URLEncoder.encode(jobId, "UTF-8"), jobId)
}

/** Opens the app on the Syncs tab, scrolled to the row's card, which lights up for a moment. */
private fun openSync(ctx: Context, r: Widgets.Row) = WidgetTap.of(r.id, r.group).let { t ->
    actionStartActivity(
        Intent(ctx, MainActivity::class.java)
            .setData(android.net.Uri.parse(t.uri))
            .putExtra(MainActivity.EXTRA_FOCUS_JOB, t.jobId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )
}

/** The pair of service marks, source then target, as on the sync cards. */
@Composable
private fun Marks(r: Widgets.Row, height: Int) {
    val px = (height * LocalContext.current.resources.displayMetrics.density).toInt()
    Image(ImageProvider(LogoBitmaps.pair(r.sourceId, r.targetId, px)), r.route, GlanceModifier.width((height * 1.62f).toInt().dp).height(height.dp))
}

// ---------------------------------------------------------------- every sync

class SyncListWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val rows = Widgets.rows(context)
        provideContent { GlanceTheme(colors = widgetColors(context)) { SyncList(rows) } }
    }

    @Composable
    private fun SyncList(rows: List<Widgets.Row>) {
        val ctx = LocalContext.current
        val short = Widgets.compact(LocalSize.current.height.value)
        Column(GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(GlanceTheme.colors.widgetBackground).padding(12.dp)) {
            Row(GlanceModifier.fillMaxWidth().clickable(openApp(ctx)), verticalAlignment = Alignment.CenterVertically) {
                Text(ctx.getString(R.string.app_name), GlanceModifier.defaultWeight(),
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                RunButton(null, 36)
            }
            Spacer(GlanceModifier.height(8.dp))
            if (rows.isEmpty()) {
                Text(ctx.getString(R.string.widget_no_syncs), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp))
            } else LazyColumn {
                items(rows, itemId = { it.id.hashCode().toLong() }) { r ->
                    Column(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        CardSurface(r.look, GlanceTheme.colors.secondaryContainer, 16, GlanceModifier.fillMaxWidth().clickable(openSync(ctx, r))) {
                          Row(GlanceModifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Marks(r, 26)
                            Spacer(GlanceModifier.width(10.dp))
                            Column(GlanceModifier.defaultWeight()) {
                                Text(r.name, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                                if (!short) Text(r.status, maxLines = 1, style = TextStyle(color = if (r.failed) red else GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                                RunBar(r, r.look)
                            }
                            Spacer(GlanceModifier.width(8.dp))
                            RunButton(r.id, 34, r.look)
                          }
                        }
                    }
                }
            }
        }
    }
}

class SyncListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SyncListWidget()
}

// ---------------------------------------------------------------- one sync

class OneSyncWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val chosen = currentState<Preferences>()[Widgets.CHOSEN]
            val job = chosen?.let { Store.get(context).job(it) }
            GlanceTheme(colors = widgetColors(context)) { One(job?.let { Widgets.row(context, it) }, job) }
        }
    }

    @Composable
    private fun One(r: Widgets.Row?, job: SyncJob?) {
        val ctx = LocalContext.current
        val wide = LocalSize.current.width >= 200.dp
        val short = Widgets.compact(LocalSize.current.height.value)
        CardSurface(r?.look, GlanceTheme.colors.widgetBackground, 24, GlanceModifier.fillMaxSize().clickable(if (r != null) openSync(ctx, r) else openApp(ctx)), fill = true) {
          Column(GlanceModifier.fillMaxSize().padding(14.dp)) {
            if (r == null || job == null) {
                Text(ctx.getString(R.string.widget_sync_gone), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp))
                return@Column
            }
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Marks(r, 28)
                Spacer(GlanceModifier.width(10.dp))
                Text(r.name, GlanceModifier.defaultWeight(), maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                RunButton(r.id, 40, r.look)
            }
            Spacer(GlanceModifier.height(6.dp))
            if (wide && !short) Text(r.route, maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
            Text(r.status, maxLines = 2, style = TextStyle(color = if (r.failed) red else GlanceTheme.colors.onSurface, fontSize = 13.sp))
            RunBar(r, r.look)
            if (r.toCheck > 0 && !short) Text(ctx.resources.getQuantityString(R.plurals.widget_to_check, r.toCheck, r.toCheck), maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.tertiary, fontSize = 12.sp, fontWeight = FontWeight.Medium))
          }
        }
    }
}

class OneSyncWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OneSyncWidget()
}

/** Keeps the sync chosen for a newly placed [OneSyncWidget] and draws it. */
suspend fun chooseSyncForWidget(context: Context, appWidgetId: Int, jobId: String) {
    val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
    updateAppWidgetState(context, glanceId) { it[Widgets.CHOSEN] = jobId }
    OneSyncWidget().update(context, glanceId)
}

// ---------------------------------------------------------------- sync all, one tile

class SyncAllWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(48.dp, 48.dp), DpSize(110.dp, 48.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme(colors = widgetColors(context)) { Tile() } }
    }

    @Composable
    private fun Tile() {
        val ctx = LocalContext.current
        val running = SyncState.running.value.isNotEmpty()
        val wide = LocalSize.current.width >= 110.dp
        Row(
            GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(GlanceTheme.colors.primaryContainer)
                .clickable(actionRunCallback<RunSyncAction>()).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(ImageProvider(R.drawable.ic_widget_sync), ctx.getString(R.string.sync_all), GlanceModifier.size(24.dp),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer))
            if (wide) {
                Spacer(GlanceModifier.width(8.dp))
                Text(ctx.getString(if (running) R.string.widget_running else R.string.widget_sync_all_short), maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onPrimaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium))
            }
        }
    }
}

class SyncAllWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SyncAllWidget()
}

/**
 * The widgets' colours in the style chosen for them (Settings: the app's style, or the one "Apply to: Widgets"
 * gave them; Vinyl's while [WIDGETS_FOLLOW_STYLE] is off), light and dark, with the wallpaper's accents
 * where Settings has them on ([com.xlollx.songport.ui.WallpaperAccents]).
 */
internal fun widgetColors(ctx: Context): androidx.glance.color.ColorProviders {
    val settings = com.xlollx.songport.data.Store.get(ctx).data.settings
    val spec = widgetSpec(settings)
    if (!settings.wallpaperAccents || !com.xlollx.songport.ui.dynamicColorAvailable) return androidx.glance.material3.ColorProviders(light = spec.light, dark = spec.dark)
    fun accented(dark: Boolean) = com.xlollx.songport.ui.WallpaperAccents.apply(
        spec.scheme(dark), spec.tokens(dark),
        if (dark) androidx.compose.material3.dynamicDarkColorScheme(ctx) else androidx.compose.material3.dynamicLightColorScheme(ctx), dark,
    ).scheme
    return androidx.glance.material3.ColorProviders(light = accented(false), dark = accented(true))
}

/**
 * Off for 2.3: the widgets don't wear the styles well yet, so they keep Vinyl's colours and the
 * "Use <style>?" dialog offers no Widgets choice. TODO(next window): finish the styled widgets and
 * turn this on (the dialog's chips, widgetSpec and widgetStyleKey follow it).
 */
const val WIDGETS_FOLLOW_STYLE = false

/** The style key the widgets wear: the one applied to them, else the app's (Vinyl, the default, while [WIDGETS_FOLLOW_STYLE] is off). */
internal fun widgetStyleKey(settings: com.xlollx.songport.data.Settings): String =
    if (WIDGETS_FOLLOW_STYLE) com.xlollx.songport.data.Looks.key(settings.widgetStyle ?: settings.themeStyle) else com.xlollx.songport.data.Looks.VINYL

/** The style the widgets wear ([widgetStyleKey]). */
internal fun widgetSpec(settings: com.xlollx.songport.data.Settings): com.xlollx.songport.ui.ThemeSpec =
    com.xlollx.songport.ui.ThemeStyle.of(widgetStyleKey(settings))
