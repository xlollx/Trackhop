package com.xlollx.songport.ytmbridge

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Android's own dialog dressed as Trackhop's sheets are: from the bottom, rounded on top, the main button filled and the
 * other one outlined, side by side or one over the other where their words need it. This module draws without
 * Compose, so the sheets' handle, their swipe and their cards are not here. The colours are the app's where it gives them
 * ([colors]: the GitHub and F-Droid build), else the first style's.
 */
object SheetLook {
    class Colors(val sheet: Int, val ink: Int, val quietInk: Int, val edge: Int, val main: Int, val onMain: Int)

    @Volatile var colors: (Context) -> Colors = { ctx ->
        if (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            Colors(0xFF101012.toInt(), 0xFFEEEBE5.toInt(), 0xFFB9B5AD.toInt(), 0xFF6E6B66.toInt(), 0xFFE9C27A.toInt(), 0xFF1A1408.toInt())
        else Colors(0xFFF9F7F2.toInt(), 0xFF141416.toInt(), 0xFF55524C.toInt(), 0xFF85827B.toInt(), 0xFF141416.toInt(), Color.WHITE)
    }

    /** [builder]'s dialog, shown and dressed. */
    fun show(builder: AlertDialog.Builder): AlertDialog = builder.show().also(::dress)

    private fun dress(d: AlertDialog) {
        val ctx = d.context
        val dm = ctx.resources.displayMetrics
        fun dp(v: Int) = (v * dm.density).toInt()
        val c = colors(ctx)
        val width = minOf(dm.widthPixels, dp(640))
        d.window?.run {
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(c.sheet)
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            })
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            // Down to the screen's edge, behind the navigation bar, as the app's sheets.
            if (Build.VERSION.SDK_INT >= 30) attributes = attributes.apply { fitInsetsTypes = 0 }
        }
        d.findViewById<TextView>(ctx.resources.getIdentifier("alertTitle", "id", "android"))?.setTextColor(c.ink)
        d.findViewById<TextView>(android.R.id.message)?.setTextColor(c.quietInk)
        val buttons = listOfNotNull(
            d.getButton(AlertDialog.BUTTON_NEGATIVE)?.takeIf { it.text.isNotEmpty() }?.also { pill(it, null, c.edge, c.main, ::dp) },
            d.getButton(AlertDialog.BUTTON_POSITIVE)?.takeIf { it.text.isNotEmpty() }?.also { pill(it, c.main, c.main, c.onMain, ::dp) },
        )
        val bar = buttons.firstOrNull()?.parent as? ViewGroup ?: return
        val half = (width - dp(48)) / 2
        val fit = buttons.all { it.paint.measureText(it.text.toString()) + it.paddingLeft + it.paddingRight <= half }
        val under = if (Build.VERSION.SDK_INT < 30) 0 else ctx.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets
            .getInsets(WindowInsets.Type.navigationBars()).bottom
        // A row of their own: the bar Android puts them in turns itself upright when it likes.
        val row = LinearLayout(ctx).apply {
            orientation = if (fit) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12) + under)
        }
        bar.removeAllViews()
        bar.setPadding(0, 0, 0, 0)
        (if (fit) buttons else buttons.reversed()).forEach { b ->
            row.addView(b, LinearLayout.LayoutParams(if (fit) 0 else ViewGroup.LayoutParams.MATCH_PARENT, if (fit) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, if (fit) 1f else 0f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        bar.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun pill(b: Button, fill: Int?, edge: Int, ink: Int, dp: (Int) -> Int) {
        val shape = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(fill ?: Color.TRANSPARENT); setStroke(dp(1), edge) }
        val mask = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(Color.WHITE) }
        b.background = RippleDrawable(ColorStateList.valueOf(ink and 0x00FFFFFF or 0x33000000), shape, mask)
        b.setTextColor(ink)
        b.isAllCaps = false
        b.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        b.gravity = Gravity.CENTER
        b.stateListAnimator = null
        b.minimumHeight = dp(52); b.minHeight = dp(52)
        b.setPadding(dp(16), dp(8), dp(16), dp(8))
    }
}
