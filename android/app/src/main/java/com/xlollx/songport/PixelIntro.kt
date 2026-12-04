package com.xlollx.songport

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.drawable.AnimationDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat

/**
 * The pixel-art opening (splash v2): after the system splash, on a cold start from the launcher,
 * the turntable of the icon plays once (15 frames, 1 s, scaled without smoothing) over the app on
 * the splash's colour, then fades. A tap skips it. Not on warm starts (the process was alive), on a
 * recreated activity, on deep links, shares, widgets and shortcuts (their intent is not the
 * launcher's), with the system animations off (Remove animations), nor under tests.
 */
object PixelIntro {
    private var startedThisProcess = false

    fun maybePlay(activity: Activity, savedInstanceState: Bundle?) {
        val first = !startedThisProcess
        startedThisProcess = true
        val i = activity.intent
        if (!first || savedInstanceState != null) return
        if (i?.action != Intent.ACTION_MAIN || i.hasCategory(Intent.CATEGORY_LAUNCHER).not() || i.data != null) return
        if (!ValueAnimator.areAnimatorsEnabled() || underTest()) return
        // After onCreate, so the overlay goes over the content setContent puts in.
        activity.window.decorView.post { show(activity) }
    }

    private fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val side = (288 * activity.resources.displayMetrics.density).toInt()
        val frames = ContextCompat.getDrawable(activity, R.drawable.ic_splash_pixel) as? AnimationDrawable ?: return
        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.splash_background))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isClickable = true
            addView(ImageView(activity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(frames)
            }, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
            // The "trackhop" wordmark centred above the turntable (whose drawing fills the central 192 dp).
            val dp = activity.resources.displayMetrics.density
            val w = (176 * dp).toInt()
            val h = (w * 213.74f / 862.85f).toInt()
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_wordmark_reversed)
                translationY = -(96 * dp + 20 * dp + h / 2f)
            }, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
        }
        var gone = false
        fun dismiss(fade: Boolean) {
            if (gone) return
            gone = true
            if (fade) overlay.animate().alpha(0f).setDuration(150).withEndAction { root.removeView(overlay) }.start()
            else root.removeView(overlay)
        }
        overlay.setOnClickListener { frames.stop(); dismiss(fade = false) }
        root.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frames.start()
        // 1000 ms of frames, the last one held a moment, then a 150 ms fade: about 1.3 s in all.
        overlay.postDelayed({ dismiss(fade = true) }, 1150)
    }

    /** Instrumentation (the test APK's classes are on the app's class path) or Robolectric. */
    private fun underTest(): Boolean = Build.FINGERPRINT == "robolectric" || runCatching {
        Class.forName("androidx.test.platform.app.InstrumentationRegistry")
    }.isSuccess
}
