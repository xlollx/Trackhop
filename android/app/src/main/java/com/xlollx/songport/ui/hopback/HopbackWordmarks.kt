package com.xlollx.songport.ui.hopback

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.xlollx.songport.R

/** The "hopback" letters as paths in the wordmark's viewport ([HopbackLetters]): h, o, p apart (they hop), then "back". */
internal class HopPaths(val h: Path, val o: Path, val p: Path, val back: Path) {
    companion object {
        private fun path(d: String) = PathParser().parsePathString(d).toPath().apply { fillType = PathFillType.EvenOdd }

        fun of(l: HopbackLetters.Letters): HopPaths {
            val b = path(l.b).apply { transform(Matrix().apply { translate(HopbackLetters.B_SHIFT, HopbackLetters.B_FLIP); scale(1f, -1f) }) }
            val ack = path(l.ack).apply { translate(Offset(HopbackLetters.ACK_SHIFT, 0f)) }
            val back = Path().apply { addPath(b); addPath(ack); fillType = PathFillType.EvenOdd }
            return HopPaths(path(l.h), path(l.o), path(l.p), back)
        }

        val onDark by lazy { of(HopbackLetters.ON_DARK) }
        val onLight by lazy { of(HopbackLetters.ON_LIGHT) }
    }
}

/** A key-framed value: [frames] (time 0..1 → value), eased between them as the mockup's hop. */
internal fun keyframes(x: Float, vararg frames: Pair<Float, Float>): Float {
    if (x <= frames.first().first) return frames.first().second
    for (i in 1 until frames.size) {
        val (t1, v1) = frames[i]
        val (t0, v0) = frames[i - 1]
        if (x <= t1) return v0 + (v1 - v0) * EaseHop.transform(((x - t0) / (t1 - t0)).coerceIn(0f, 1f))
    }
    return frames.last().second
}

/**
 * The "hopback" wordmark, [height] tall, in [color]: the light cut on a dark ground ([onDark]). With a
 * [clock], h, o and p hop in turn every 3.2 s (the o highest, landing with a squash), as on the cover card.
 */
@Composable
internal fun HopWordmark(height: Dp, color: Color, modifier: Modifier = Modifier, onDark: Boolean = true, clock: CardClock? = null) {
    val paths = if (onDark) HopPaths.onDark else HopPaths.onLight
    val name = androidx.compose.ui.res.stringResource(R.string.hopback_name)
    val ratio = HopbackLetters.WIDTH / HopbackLetters.HEIGHT
    Canvas(modifier.height(height).width(height * ratio).semantics { contentDescription = name }) {
        val t = clock?.takeIf { it.motion }?.now ?: -1L
        drawHop(paths, color, t)
    }
}

/** The wordmark drawn to fill this scope's height; [t]: the card's time (ms) for the hop, negative for none. */
internal fun DrawScope.drawHop(paths: HopPaths, color: Color, t: Long) {
    val k = size.height / HopbackLetters.HEIGHT
    fun phase(delay: Long): Float = if (t < delay) -1f else ((t - delay) % 3200L) / 3200f
    scale(k, k, pivot = Offset.Zero) {
        translate(-HopbackLetters.LEFT, -HopbackLetters.TOP) {
            letter(paths.h, color, phase(1000)) { x, b ->
                val v = keyframes(x, 0f to 0f, 0.10f to 1f, 0.24f to 0f)
                Triple(-0.10f * b.height * v, -4f * v, 1f to 1f)
            }
            letter(paths.o, color, phase(1120)) { x, b ->
                val y = keyframes(x, 0f to 0f, 0.12f to -0.26f, 0.22f to 0.02f, 0.30f to 0f)
                val sq = keyframes(x, 0f to 0f, 0.12f to 0f, 0.22f to 1f, 0.30f to 0f)
                Triple(y * b.height, 0f, (1f + 0.05f * sq) to (1f - 0.05f * sq))
            }
            letter(paths.p, color, phase(1240)) { x, b ->
                Triple(-0.08f * b.height * keyframes(x, 0f to 0f, 0.10f to 1f, 0.24f to 0f), 0f, 1f to 1f)
            }
            drawPath(paths.back, color)
        }
    }
}

/** One hopping letter: [motion] gives, for the phase (0..1, negative: still) and the letter's bounds, its lift, tilt and scale, about its foot. */
private inline fun DrawScope.letter(
    path: Path, color: Color, phase: Float,
    motion: (Float, androidx.compose.ui.geometry.Rect) -> Triple<Float, Float, Pair<Float, Float>>,
) {
    if (phase < 0f) { drawPath(path, color); return }
    val b = path.getBounds()
    val (dy, angle, sc) = motion(phase, b)
    val foot = Offset(b.center.x, b.bottom)
    translate(0f, dy) {
        rotate(angle, foot) { scale(sc.first, sc.second, foot) { drawPath(path, color) } }
    }
}
