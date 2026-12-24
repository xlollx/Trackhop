package com.xlollx.songport.server

import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/**
 * The virtual display of the browser container, seen and used from here: the small part of the RFB
 * protocol (VNC, RFC 6143) that its display server speaks. The picture is kept in memory only, one
 * frame, and what the user types goes straight through: neither is ever logged or written anywhere.
 * The clipboard is not part of it, in either direction: a paste arrives as typed text.
 */
internal class Rfb(input: InputStream, private val output: OutputStream, private val onClose: () -> Unit = {}) : AutoCloseable {
    private val from = DataInputStream(input.buffered(1 shl 16))
    private val lock = Object()
    private val sending = Any()

    @Volatile var width = 0; private set
    @Volatile var height = 0; private set
    @Volatile var closed = false; private set
    private var picture = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
    /** Goes up at every change of the picture; what changed at each of the last ones. */
    private var version = 0L
    private val changes = ArrayDeque<Pair<Long, Rectangle>>()

    /** The greeting, then the picture's updates on a thread of their own. */
    fun open() {
        from.readFully(ByteArray(12))
        send("RFB 003.008\n".toByteArray())
        val kinds = ByteArray(from.readUnsignedByte()).also { from.readFully(it) }
        // "None": the display server listens on a socket file only its own user can open; who comes here was checked before.
        if (kinds.none { it.toInt() == 1 }) throw IOException("the display refused")
        send(byteArrayOf(1))
        if (from.readInt() != 0) throw IOException("the display refused")
        send(byteArrayOf(0)) // not shared: one viewer
        val w = from.readUnsignedShort(); val h = from.readUnsignedShort()
        from.readFully(ByteArray(16)); skip(from.readInt())
        resize(w, h)
        // 32 bits a pixel, blue first: an int of the picture as it is.
        send(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
        send(ByteBuffer.allocate(4 + 4 * ENCODINGS.size).put(2).put(0).putShort(ENCODINGS.size.toShort()).also { b -> ENCODINGS.forEach { b.putInt(it) } }.array())
        ask(false)
        Thread({
            try { while (!closed) message() } catch (_: Exception) {} finally { close() }
        }, "browser-display").apply { isDaemon = true }.start()
    }

    private fun skip(n: Int) { if (n < 0 || n > 1 shl 20) throw IOException("bad length"); from.readFully(ByteArray(n)) }

    private fun resize(w: Int, h: Int) {
        if (w !in 1..MAX_SIDE || h !in 1..MAX_SIDE) throw IOException("bad size")
        synchronized(lock) { width = w; height = h; picture = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); changes.clear() }
    }

    private fun ask(incremental: Boolean) =
        send(ByteBuffer.allocate(10).put(3).put(if (incremental) 1 else 0).putInt(0).putShort(width.toShort()).putShort(height.toShort()).array())

    private fun message() {
        when (from.readUnsignedByte()) {
            0 -> {
                from.readUnsignedByte()
                var changed: Rectangle? = null
                repeat(from.readUnsignedShort()) {
                    val r = Rectangle(from.readUnsignedShort(), from.readUnsignedShort(), from.readUnsignedShort(), from.readUnsignedShort())
                    when (from.readInt()) {
                        RAW -> { raw(r); changed = changed?.union(r) ?: r }
                        COPY -> { copy(r, from.readUnsignedShort(), from.readUnsignedShort()); changed = changed?.union(r) ?: r }
                        SIZE -> resize(r.width, r.height)
                        else -> throw IOException("unknown encoding")
                    }
                }
                changed?.let { c -> if (!c.isEmpty) synchronized(lock) { changes.addLast(++version to c); if (changes.size > KEPT) changes.removeFirst(); lock.notifyAll() } }
                ask(true)
            }
            1 -> { from.readUnsignedByte(); from.readUnsignedShort(); from.readFully(ByteArray(6 * from.readUnsignedShort())) }
            2 -> Unit
            // The page's clipboard: never sent (the display is started without it), and dropped if it were.
            3 -> { from.readFully(ByteArray(3)); skip(from.readInt()) }
            else -> throw IOException("unknown message")
        }
    }

    private fun raw(r: Rectangle) {
        if (r.x + r.width > width || r.y + r.height > height) throw IOException("outside the picture")
        val line = ByteArray(r.width * 4)
        val ints = ByteBuffer.wrap(line).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        for (y in 0 until r.height) {
            from.readFully(line)
            synchronized(lock) { ints.rewind(); ints.get((picture.raster.dataBuffer as DataBufferInt).data, (r.y + y) * width + r.x, r.width) }
        }
    }

    private fun copy(r: Rectangle, sx: Int, sy: Int) {
        if (r.x + r.width > width || r.y + r.height > height || sx + r.width > width || sy + r.height > height) throw IOException("outside the picture")
        synchronized(lock) {
            val g = picture.createGraphics()
            g.copyArea(sx, sy, r.width, r.height, r.x - sx, r.y - sy)
            g.dispose()
        }
    }

    /** A piece of the picture as JPEG, and where it goes. */
    class Frame(val version: Long, val x: Int, val y: Int, val width: Int, val height: Int, val jpeg: ByteArray)

    /**
     * What changed after [seen] (0: the whole picture), waiting up to [waitMs] for something to; null
     * when nothing did. Changes that come together are sent together.
     */
    fun next(seen: Long, waitMs: Long): Frame? {
        val piece: BufferedImage
        val at: Rectangle
        val now: Long
        val deadline = System.currentTimeMillis() + waitMs
        synchronized(lock) {
            while (version <= seen && !closed) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return null
                lock.wait(left)
            }
            if (!closed) lock.wait(GATHER_MS)
            if (version <= seen) return null
            now = version
            val all = Rectangle(0, 0, width, height)
            val since = changes.filter { it.first > seen }
            at = if (seen <= 0 || since.size.toLong() < now - seen) all else since.map { it.second }.reduce { a, b -> a.union(b) }.intersection(all)
            if (at.isEmpty) return null
            piece = BufferedImage(at.width, at.height, BufferedImage.TYPE_INT_RGB)
            piece.createGraphics().apply { drawImage(picture, 0, 0, at.width, at.height, at.x, at.y, at.x + at.width, at.y + at.height, null); dispose() }
        }
        return Frame(now, at.x, at.y, at.width, at.height, jpeg(piece))
    }

    private fun jpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream()
        try {
            // In memory: ImageIO's own cache would write the pages to a file.
            MemoryCacheImageOutputStream(out).use { ios ->
                writer.output = ios
                writer.write(null, IIOImage(image, null, null), writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.8f })
            }
        } finally { writer.dispose() }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ the user's hands

    /** The pointer at [x], [y] with [buttons] held (1 left, 8 wheel up, 16 wheel down). */
    fun pointer(x: Int, y: Int, buttons: Int) =
        send(ByteBuffer.allocate(6).put(5).put(buttons.toByte()).putShort(x.coerceIn(0, maxOf(0, width - 1)).toShort()).putShort(y.coerceIn(0, maxOf(0, height - 1)).toShort()).array())

    fun key(symbol: Int, down: Boolean) = send(ByteBuffer.allocate(8).put(4).put(if (down) 1 else 0).putShort(0).putInt(symbol).array())

    fun tap(symbol: Int) { key(symbol, true); key(symbol, false) }

    /**
     * [text] as typed, in any alphabet; a line's end is Enter, other control characters are left out. A
     * letter the display's keyboard has not gets a key at its first press, and the browser looks at the keys
     * anew only a moment later: that press would be lost. So the new letters are first pressed with Control,
     * which writes nothing, and then the text is typed.
     */
    fun type(text: String) {
        val letters = text.replace("\r\n", "\n").codePoints().toArray().filter { it >= 0x20 && it !in 0x7f..0x9f || it == '\n'.code || it == '\t'.code }
        val new = synchronized(taught) { letters.filter { it >= 0x7f && taught.add(it) } }
        if (new.isNotEmpty()) {
            key(CONTROL, true); new.forEach { tap(symbol(it)) }; key(CONTROL, false)
            Thread.sleep(60)
        }
        letters.forEach { tap(symbol(it)) }
    }
    private val taught = HashSet<Int>()
    private fun symbol(c: Int): Int = when { c == '\n'.code -> ENTER; c == '\t'.code -> TAB; c < 0x100 -> c; else -> 0x01000000 + c }

    private fun send(bytes: ByteArray) {
        try { synchronized(sending) { output.write(bytes); output.flush() } } catch (e: IOException) { close(); throw e }
    }

    override fun close() {
        synchronized(lock) { if (closed) return; closed = true; lock.notifyAll() }
        onClose()
    }

    companion object {
        private const val RAW = 0
        private const val COPY = 1
        private const val SIZE = -223
        private val ENCODINGS = intArrayOf(COPY, RAW, SIZE)
        private const val MAX_SIDE = 4096
        private const val KEPT = 64
        private const val GATHER_MS = 40L
        const val ENTER = 0xff0d
        private const val CONTROL = 0xffe3
        const val TAB = 0xff09
    }
}
