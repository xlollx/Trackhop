package com.xlollx.songport.ui.hopback

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt

/** The mockup's easings. */
internal val EaseOutQuick = CubicBezierEasing(0.2f, 0f, 0f, 1f)
internal val EaseArm = CubicBezierEasing(0.3f, 0.1f, 0.2f, 1f)
internal val EaseSpinStop = CubicBezierEasing(0.15f, 0.4f, 0.25f, 1f)
internal val EaseHop = CubicBezierEasing(0.3f, 0f, 0.3f, 1f)
internal val EaseRoll = CubicBezierEasing(0.25f, 0.05f, 0.15f, 1f)

/** A cover in two inks: its dark parts in [dark], its light ones in [light] (the record labels' print). */
internal fun duotone(dark: Color, light: Color): ColorFilter {
    // Luminance (Rec. 601 weights) mapped linearly from dark to light, per channel.
    val l = floatArrayOf(0.299f, 0.587f, 0.114f)
    fun row(d: Float, li: Float) = floatArrayOf(l[0] * (li - d), l[1] * (li - d), l[2] * (li - d), 0f, d * 255f)
    val r = row(dark.red, light.red); val g = row(dark.green, light.green); val b = row(dark.blue, light.blue)
    return ColorFilter.colorMatrix(ColorMatrix(r + g + b + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
}

/**
 * A record seen from above, [radius] around [center]: the grooves (black, or white vinyl with [white]),
 * the light's two sheens (they stay put while the record turns), then the label turned by [rotation]:
 * [labelImage] cropped round (in two inks with [labelFilter]), else [label] plain; [labelFraction] of the
 * radius. [labelContent] draws on the label, turned with it (its centre is the record's).
 */
internal fun DrawScope.record(
    center: Offset, radius: Float, rotation: Float = 0f, label: Color = Vinyl.crimson,
    labelImage: ImageBitmap? = null, labelFilter: ColorFilter? = null, labelFraction: Float = 0.36f,
    white: Boolean = false, hole: Boolean = true, labelContent: (DrawScope.(Float) -> Unit)? = null,
) {
    val base = if (white) Color(0xFFF3F3F1) else Vinyl.groove
    val line = if (white) Color(0xFFE3E2DD) else Vinyl.grooveLight
    drawCircle(base, radius, center)
    // The grooves: a fine ring every 2.5 units of a 140-unit record, finer on small ones.
    val step = (radius / 56f).coerceAtLeast(1.2f)
    var r = radius - step
    val labelR = radius * labelFraction
    while (r > labelR + step) {
        drawCircle(line, r, center, style = Stroke(step * 0.52f))
        r -= step
    }
    drawCircle(if (white) Color(0x14141416) else Color(0x12FFFFFF), radius * 0.965f, center, style = Stroke(1f))
    drawCircle(if (white) Color(0x14141416) else Color(0x12FFFFFF), radius, center, style = Stroke(1f))
    // The sheen: two soft wedges of light, from the top right and the bottom left.
    val shine = if (white) 0.85f else 0.13f
    val sheen = Brush.sweepGradient(
        0f to Color.White.copy(alpha = 0f), 0.07f to Color.White.copy(alpha = 0f), 0.147f to Color.White.copy(alpha = shine),
        0.24f to Color.White.copy(alpha = 0f), 0.57f to Color.White.copy(alpha = 0f), 0.647f to Color.White.copy(alpha = shine * 0.7f),
        0.74f to Color.White.copy(alpha = 0f), 1f to Color.White.copy(alpha = 0f), center = center,
    )
    drawCircle(sheen, radius, center)
    rotate(rotation, center) {
        val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, labelR)) }
        if (labelImage != null) clipPath(clip) {
            val side = (labelR * 2).roundToInt()
            val src = min(labelImage.width, labelImage.height)
            drawImage(
                labelImage, srcOffset = IntOffset((labelImage.width - src) / 2, (labelImage.height - src) / 2), srcSize = IntSize(src, src),
                dstOffset = IntOffset((center.x - labelR).roundToInt(), (center.y - labelR).roundToInt()), dstSize = IntSize(side, side),
                colorFilter = labelFilter,
            )
        } else drawCircle(label, labelR, center)
        drawCircle(Color.Black.copy(alpha = 0.35f), labelR, center, style = Stroke(1f))
        labelContent?.let { translate(center.x, center.y) { it(labelR) } }
    }
    if (hole) {
        drawCircle(Color(0xFF0A0A0B), radius * 0.025f + 2 * density, center)
        drawCircle(Color.White.copy(alpha = 0.35f), radius * 0.025f + 2 * density, center, style = Stroke(1.5f * density))
    }
}

/**
 * Where a tone arm is, drawn from [pivot] so that its stylus (the end of its headshell) rests on [stylus] when
 * [lift] is 0; [lift] degrees turn it about the pivot (negative: anticlockwise as seen, off a record on its left).
 * The arm is a straight tube down from the pivot, bent at [bend] towards the stylus: the same shape at any size,
 * its length the distance from the pivot to the stylus.
 */
internal class ArmPose(val pivot: Offset, val bend: Offset, val stylus: Offset) {
    companion object {
        // The arm with a reach of 1, pivot at the origin: down to the bend, then in to the stylus.
        private const val BEND_Y = 0.76f
        private const val TIP_X = -0.24f
        private const val TIP_Y = 0.97f

        fun of(pivot: Offset, stylus: Offset, lift: Float = 0f): ArmPose {
            val reach = (stylus - pivot).getDistance()
            val tipLen = kotlin.math.sqrt(TIP_X * TIP_X + TIP_Y * TIP_Y)
            // The turn that takes the arm's own tip direction onto the stylus, then the lift.
            val a = kotlin.math.atan2((stylus - pivot).y, (stylus - pivot).x) - kotlin.math.atan2(TIP_Y, TIP_X) + lift * PI_F / 180f
            val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
            fun at(x: Float, y: Float): Offset { val k = reach / tipLen; return pivot + Offset((x * c - y * s) * k, (x * s + y * c) * k) }
            return ArmPose(pivot, at(0f, BEND_Y), at(TIP_X, TIP_Y))
        }

        private const val PI_F = kotlin.math.PI.toFloat()
    }
}

/**
 * A tone arm at [pose] ([ArmPose.of]): its round base at the pivot, the tube, and the headshell ending on the
 * stylus, so the stylus is where the record is played and nothing reaches past it.
 */
internal fun DrawScope.tonearm(pose: ArmPose, color: Color = Color(0xFFEDE7DD), base: Color = Color(0xFFB9B3AA)) {
    val u = density
    val p = pose.pivot
    drawRoundRect(base, Offset(p.x - 12 * u, p.y - 24 * u), Size(24 * u, 18 * u), androidx.compose.ui.geometry.CornerRadius(3 * u))
    drawLine(color, p, pose.bend, strokeWidth = 5 * u, cap = StrokeCap.Round)
    drawLine(color, pose.bend, pose.stylus, strokeWidth = 5 * u, cap = StrokeCap.Round)
    // The headshell: a short block along the last stretch of the arm, ending on the stylus.
    val d = pose.stylus - pose.bend
    val len = d.getDistance().coerceAtLeast(1f)
    val head = (24 * u).coerceAtMost(len)
    val deg = kotlin.math.atan2(d.y, d.x) * 180f / kotlin.math.PI.toFloat()
    rotate(deg, pose.stylus) {
        drawRoundRect(color, Offset(pose.stylus.x - head, pose.stylus.y - 7 * u), Size(head, 14 * u), androidx.compose.ui.geometry.CornerRadius(3 * u))
        drawCircle(Color(0xFF2B2B30), 2.2f * u, Offset(pose.stylus.x - 3 * u, pose.stylus.y))
    }
    drawCircle(color, 15 * u, p, style = Stroke(4 * u))
    drawCircle(color, 6 * u, p)
}

/** A small record, [size] wide, its label a cover (in two inks with [filter]) or a colour. */
@Composable
internal fun MiniRecord(size: Dp, label: Color, image: ImageBitmap?, rotation: Float = 0f, filter: ColorFilter? = null, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        Canvas(Modifier.size(size)) {
            record(this.center, this.size.minDimension / 2, rotation, label, image, filter, labelFraction = 0.42f)
        }
    }
}
