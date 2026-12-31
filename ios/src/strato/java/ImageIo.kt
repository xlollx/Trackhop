package javax.imageio

import java.awt.image.BufferedImage

object ImageIO {
    fun read(input: java.io.InputStream): BufferedImage? = com.xlollx.songport.ios.decoded(input.readBytes())
    fun write(i: BufferedImage, format: String, out: java.io.OutputStream): Boolean { out.write(i.canvas.written(format, 0.9f) ?: return false); return true }
    fun createImageInputStream(input: java.io.InputStream): Source = Source(input.readBytes())
    fun createImageOutputStream(out: java.io.OutputStream): Sink = Sink(out)
    fun getImageReaders(s: Source): Iterator<Reader> = (if (com.xlollx.songport.ios.pictureSize(s.bytes) == null) emptyList() else listOf(Reader())).iterator()
    fun getImageWritersByFormatName(format: String): Iterator<Writer> = listOf(Writer(format)).iterator()
    class Source internal constructor(internal val bytes: ByteArray) : AutoCloseable { override fun close() {} }
    class Sink internal constructor(internal val out: java.io.OutputStream) : AutoCloseable { override fun close() {} }
    /** The picture's sizes from its first bytes, before it is opened. */
    class Reader internal constructor() {
        var input: Any? = null
        private val size by lazy { com.xlollx.songport.ios.pictureSize((input as Source).bytes)!! }
        fun getWidth(n: Int): Int = size.first
        fun getHeight(n: Int): Int = size.second
        fun dispose() = Unit
    }
    class Writer internal constructor(private val format: String) {
        var output: Any? = null
        val defaultWriteParam: ImageWriteParam get() = ImageWriteParam()
        fun write(about: Any?, i: IIOImage, how: ImageWriteParam) { (output as Sink).out.write(i.picture.canvas.written(format, how.compressionQuality) ?: throw java.io.IOException("the picture could not be written")) }
        fun dispose() = Unit
    }
}
class IIOImage(internal val picture: BufferedImage, small: Any?, about: Any?)
class ImageWriteParam { var compressionMode = 0; var compressionQuality = 0.9f; companion object { const val MODE_EXPLICIT = 2 } }
