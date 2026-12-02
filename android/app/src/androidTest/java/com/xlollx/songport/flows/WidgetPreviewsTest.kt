package com.xlollx.songport.flows

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.runComposition
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.widget.OneSyncWidget
import com.xlollx.songport.widget.SyncAllWidget
import com.xlollx.songport.widget.SyncListWidget
import com.xlollx.songport.widget.Widgets
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The three Glance widgets drawn at their usual sizes, in light and dark, with an idle, a failed and
 * a running sync: PNGs kept with the reports (ui-out/failures/widgets) for review.
 */
@OptIn(androidx.glance.ExperimentalGlanceApi::class)
@RunWith(AndroidJUnit4::class)
class WidgetPreviewsTest : FlowTest() {

    private fun job(id: String, name: String, from: String, to: String, color: String?, report: SyncReport?) =
        SyncJob(id, name, PlaylistRef(from, "p-$id", name), PlaylistRef(to, "t-$id", name), color = color,
            lastRunEpoch = report?.startedEpoch ?: 0L, lastReportId = report?.id)

    private fun report(id: String, job: String, name: String, agoMin: Long, error: String? = null, added: Int = 0) =
        SyncReport(id = id, jobId = job, jobName = name, startedEpoch = System.currentTimeMillis() - agoMin * 60_000, durationMs = 9_000,
            sourceCount = 30, targetCount = 30, added = added, removed = 1, error = error)

    private fun seed() {
        val r1 = report("r1", "j1", "Road Trip", 12, added = 5)
        val r2 = report("r2", "j2", "Workout", 190, error = "Deezer: not signed in")
        val r3 = report("r3", "j3", "Chill", 1500, added = 2)
        store.update { d ->
            d.copy(
                jobs = listOf(
                    job("j1", "Road Trip", "spotify", "deezer", "blue", r1),
                    job("j2", "Workout", "spotify", "tidal", "red", r2),
                    job("j3", "Chill", "deezer", "spotify", null, r3),
                ),
                reports = listOf(r1, r2, r3),
            )
        }
        store.flush()
        SyncState.start("j1")
        SyncState.progress("j1", Progress(Progress.Step.MATCHING, 42, 100))
    }

    private fun night(on: Boolean): Context {
        val c = Configuration(app.resources.configuration)
        c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (on) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return app.createConfigurationContext(c)
    }

    private fun draw(dir: File, name: String, widget: GlanceAppWidget, ctx: Context, size: DpSize, state: Any? = null) {
        val density = ctx.resources.displayMetrics.density
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, size.width.value.toInt()); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, size.width.value.toInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, size.height.value.toInt()); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, size.height.value.toInt())
        }
        val views = runBlocking { widget.runComposition(ctx, AppWidgetId(1), options, listOf(size), state).first() }
        val w = (size.width.value * density).toInt(); val h = (size.height.value * density).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        instr.runOnMainSync {
            // The home screen's wallpaper stand-in, so the widget's own surface shows against something.
            val host = FrameLayout(ctx)
            val v = views.apply(ctx, host)
            host.addView(v)
            host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, w, h)
            Canvas(bmp).apply { drawColor(if (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) Color.rgb(20, 24, 30) else Color.rgb(210, 220, 235)); host.draw(this) }
        }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
        assertTrue("$name is blank", px.toSet().size > 3)
    }

    @Test
    fun widgetsAreDrawnAtEverySizeInLightAndDark() {
        seed()
        val dir = File(app.getExternalFilesDir(null), "widgets").apply { deleteRecursively(); mkdirs() }
        for (dark in listOf(false, true)) {
            val m = if (dark) "dark" else "light"
            val ctx = night(dark)
            draw(dir, "list_250x250_$m", SyncListWidget(), ctx, DpSize(250.dp, 250.dp))
            draw(dir, "list_250x100_compact_$m", SyncListWidget(), ctx, DpSize(250.dp, 100.dp))
            val one = mutablePreferencesOf(Widgets.CHOSEN to "j1")
            val failed = mutablePreferencesOf(Widgets.CHOSEN to "j2")
            val idle = mutablePreferencesOf(Widgets.CHOSEN to "j3")
            draw(dir, "one_running_250x110_$m", OneSyncWidget(), ctx, DpSize(250.dp, 110.dp), one)
            draw(dir, "one_running_110x110_$m", OneSyncWidget(), ctx, DpSize(110.dp, 110.dp), one)
            draw(dir, "one_failed_250x160_$m", OneSyncWidget(), ctx, DpSize(250.dp, 160.dp), failed)
            draw(dir, "one_idle_110x160_$m", OneSyncWidget(), ctx, DpSize(110.dp, 160.dp), idle)
            draw(dir, "all_running_130x56_$m", SyncAllWidget(), ctx, DpSize(130.dp, 56.dp))
            draw(dir, "all_56x56_$m", SyncAllWidget(), ctx, DpSize(56.dp, 56.dp))
        }
        SyncState.finish("j1")
        runCatching {
            shell("mkdir -p /sdcard/ui-test-failures/widgets")
            shell("cp -r ${dir.absolutePath}/. /sdcard/ui-test-failures/widgets/")
        }
    }
}
