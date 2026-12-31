@file:Suppress("unused", "UNUSED_PARAMETER")
package android.graphics
class Bitmap { val width = 0; val height = 0; fun compress(f: CompressFormat, q: Int, o: java.io.OutputStream): Boolean = true; fun recycle() {}; fun setPixels(p: IntArray, a: Int, b: Int, c: Int, d: Int, e: Int, f: Int) {}; fun getPixels(p: IntArray, a: Int, b: Int, c: Int, d: Int, e: Int, f: Int) {}
    enum class CompressFormat { PNG, JPEG, WEBP }; enum class Config { ARGB_8888, RGB_565 }
    companion object { fun createBitmap(w: Int, h: Int, c: Config): Bitmap = TODO(); fun createScaledBitmap(b: Bitmap, w: Int, h: Int, f: Boolean): Bitmap = b } }
object BitmapFactory { class Options { var inSampleSize = 1; var inJustDecodeBounds = false; var outWidth = 0; var outHeight = 0 }; fun decodeFile(p: String, o: Options? = null): Bitmap? = null; fun decodeByteArray(b: ByteArray, a: Int, n: Int, o: Options? = null): Bitmap? = null; fun decodeStream(i: java.io.InputStream?, x: Any? = null, o: Options? = null): Bitmap? = null }
