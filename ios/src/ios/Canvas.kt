@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Paint
import java.awt.RadialGradientPaint
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.pin
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGContextAddCurveToPoint
import platform.CoreGraphics.CGContextAddLineToPoint
import platform.CoreGraphics.CGContextAddQuadCurveToPoint
import platform.CoreGraphics.CGContextClip
import platform.CoreGraphics.CGContextClosePath
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextDrawLinearGradient
import platform.CoreGraphics.CGContextDrawRadialGradient
import platform.CoreGraphics.CGContextEOFillPath
import platform.CoreGraphics.CGContextFillEllipseInRect
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextMoveToPoint
import platform.CoreGraphics.CGContextAddEllipseInRect
import platform.CoreGraphics.CGContextAddRect
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetLineWidth
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextSetRGBStrokeColor
import platform.CoreGraphics.CGContextStrokePath
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGGradientCreateWithColorComponents
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGGradientDrawsAfterEndLocation
import platform.CoreGraphics.kCGGradientDrawsBeforeStartLocation
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.drawAtPoint
import platform.UIKit.sizeWithAttributes

/** A picture drawn with Core Graphics, y growing downwards. */
internal class PhoneCanvas(private val w: Int, private val h: Int, opaque: Boolean) : java.awt.Canvas {
    private val bytes = ByteArray(w * h * 4)
    private val pinned = bytes.pin()
    private val space = CGColorSpaceCreateDeviceRGB()
    private val c = CGBitmapContextCreate(pinned.addressOf(0), w.convert(), h.convert(), 8u, (w * 4).convert(), space, (if (opaque) CGImageAlphaInfo.kCGImageAlphaNoneSkipLast else CGImageAlphaInfo.kCGImageAlphaPremultipliedLast).value)!!
    init { CGContextTranslateCTM(c, 0.0, h.toDouble()); CGContextScaleCTM(c, 1.0, -1.0) }
    private fun Int.part() = this / 255.0
    private fun box(x: Float, y: Float, w: Float, h: Float): CValue<CGRect> = CGRectMake(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble())
    /** Fills what [shape] traces: with a colour, or through it with a gradient. */
    private fun fill(paint: Paint, evenOdd: Boolean = false, shape: () -> Unit) {
        if (paint is Color) { CGContextSetRGBFillColor(c, paint.red.part(), paint.green.part(), paint.blue.part(), paint.alpha.part()); shape(); CGContextEOFillPath(c); return }
        CGContextSaveGState(c); shape(); CGContextClip(c)
        val colors = when (paint) { is GradientPaint -> listOf(paint.from, paint.to); is RadialGradientPaint -> paint.colors.toList(); else -> emptyList() }
        val stops = when (paint) { is RadialGradientPaint -> paint.stops.map { it.toDouble() }; else -> listOf(0.0, 1.0) }.toDoubleArray()
        val parts = colors.flatMap { listOf(it.red.part(), it.green.part(), it.blue.part(), it.alpha.part()) }.toDoubleArray()
        val g = parts.usePinned { p -> stops.usePinned { s -> CGGradientCreateWithColorComponents(space, p.addressOf(0), s.addressOf(0), colors.size.convert()) } }
        val both = kCGGradientDrawsBeforeStartLocation or kCGGradientDrawsAfterEndLocation
        if (paint is GradientPaint) CGContextDrawLinearGradient(c, g, CGPointMake(paint.x1.toDouble(), paint.y1.toDouble()), CGPointMake(paint.x2.toDouble(), paint.y2.toDouble()), both)
        else if (paint is RadialGradientPaint) { val at = CGPointMake(paint.center.x.toDouble(), paint.center.y.toDouble()); CGContextDrawRadialGradient(c, g, at, 0.0, at, paint.radius.toDouble(), both) }
        CFRelease(g); CGContextRestoreGState(c)
    }
    override fun rect(x: Float, y: Float, w: Float, h: Float, paint: Paint) = fill(paint) { CGContextAddRect(c, box(x, y, w, h)) }
    override fun oval(x: Float, y: Float, w: Float, h: Float, paint: Paint) = fill(paint) { CGContextAddEllipseInRect(c, box(x, y, w, h)) }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, paint: Paint) {
        val k = paint as? Color ?: return
        CGContextSetRGBStrokeColor(c, k.red.part(), k.green.part(), k.blue.part(), k.alpha.part()); CGContextSetLineWidth(c, width.toDouble())
        CGContextMoveToPoint(c, x1.toDouble(), y1.toDouble()); CGContextAddLineToPoint(c, x2.toDouble(), y2.toDouble()); CGContextStrokePath(c)
    }
    override fun path(steps: List<FloatArray>, paint: Paint) = fill(paint) {
        for (s in steps) { fun n(i: Int) = s[i].toDouble()
            when (s[0].toInt()) { 0 -> CGContextClosePath(c); 1 -> CGContextMoveToPoint(c, n(1), n(2)); 2 -> CGContextAddLineToPoint(c, n(1), n(2)); 3 -> CGContextAddQuadCurveToPoint(c, n(1), n(2), n(3), n(4)); else -> CGContextAddCurveToPoint(c, n(1), n(2), n(3), n(4), n(5), n(6)) } }
    }
    override fun text(s: String, x: Float, y: Float, font: Font, paint: Paint) {
        val k = paint as? Color ?: return; val f = font.system()
        UIGraphicsPushContext(c)
        (s as Any as platform.Foundation.NSString).drawAtPoint(CGPointMake(x.toDouble(), y.toDouble() - f.ascender), mapOf<Any?, Any?>(NSFontAttributeName to f, NSForegroundColorAttributeName to UIColor(red = k.red.part(), green = k.green.part(), blue = k.blue.part(), alpha = k.alpha.part())))
        UIGraphicsPopContext()
    }
    override fun picture(picture: java.awt.Canvas, from: FloatArray, to: FloatArray) {
        val whole = CGBitmapContextCreateImage((picture as PhoneCanvas).c) ?: return
        val part = CGImageCreateWithImageInRect(whole, box(from[0], from[1], from[2], from[3]))
        // An image is drawn from its bottom: turned over once more, only here.
        CGContextSaveGState(c); CGContextTranslateCTM(c, to[0].toDouble(), (to[1] + to[3]).toDouble()); CGContextScaleCTM(c, 1.0, -1.0)
        CGContextDrawImage(c, box(0f, 0f, to[2], to[3]), part)
        CGContextRestoreGState(c); CGImageRelease(part); CGImageRelease(whole)
    }
    fun draw(i: UIImage) { UIGraphicsPushContext(c); i.drawInRect(box(0f, 0f, w.toFloat(), h.toFloat())); UIGraphicsPopContext() }
    override fun pixels(x: Int, y: Int, w: Int, h: Int) = IntArray(w * h) { i -> 
        val at = ((y + i / w) * this.w + x + i % w) * 4
        fun b(n: Int): Int = bytes[at + n].toInt() and 0xFF
        (b(3) shl 24) or (b(0) shl 16) or (b(1) shl 8) or b(2)
    }
    override fun written(format: String, quality: Float): ByteArray? {
        val whole = CGBitmapContextCreateImage(c) ?: return null; val i = UIImage.imageWithCGImage(whole)
        return (if (format == "png") UIImagePNGRepresentation(i) else UIImageJPEGRepresentation(i, quality.toDouble()))?.toBytes().also { CGImageRelease(whole) }
    }
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class) @Suppress("unused") private val freed = kotlin.native.ref.createCleaner(Triple(c, space, pinned)) { (c, s, p) -> CFRelease(c); CFRelease(s); p.unpin() }
}
private fun Font.system(): UIFont = if (isBold) UIFont.boldSystemFontOfSize(size2D.toDouble()) else UIFont.systemFontOfSize(size2D.toDouble())
internal fun canvas(w: Int, h: Int, opaque: Boolean): java.awt.Canvas = PhoneCanvas(w, h, opaque)
internal fun decoded(b: ByteArray): java.awt.image.BufferedImage? {
    val i = UIImage.imageWithData(b.toData()) ?: return null
    val (w, h) = i.size.useContents { (width * i.scale).toInt() to (height * i.scale).toInt() }
    return if (w < 1 || h < 1) null else java.awt.image.BufferedImage(w, h, PhoneCanvas(w, h, false).also { it.draw(i) })
}
/** From the picture's first bytes: nothing is decoded. */
internal fun pictureSize(b: ByteArray): Pair<Int, Int>? = UIImage.imageWithData(b.toData())?.CGImage?.let { CGImageGetWidth(it).toInt() to CGImageGetHeight(it).toInt() }
internal fun fontSizes(f: Font): FloatArray = f.system().let { floatArrayOf(it.ascender.toFloat(), -it.descender.toFloat(), it.leading.toFloat()) }
internal fun textWidth(s: String, f: Font): Float = (s as Any as platform.Foundation.NSString).sizeWithAttributes(mapOf<Any?, Any?>(NSFontAttributeName to f.system())).useContents { width.toFloat() }
