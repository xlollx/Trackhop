@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content.res
class Resources { val configuration: Configuration get() = TODO(); fun getString(id: Int, vararg a: Any?): String = ""; fun getStringArray(id: Int): Array<String> = emptyArray(); fun getQuantityString(id: Int, n: Int, vararg a: Any?): String = ""; fun getIdentifier(a: String, b: String, c: String): Int = 0; fun openRawResource(id: Int): java.io.InputStream = TODO(); fun getResourceEntryName(id: Int): String = "" }
class Configuration { val uiMode = 0; val screenWidthDp = 0; val screenHeightDp = 0; val fontScale = 1f; val orientation = 0; val smallestScreenWidthDp = 0; companion object { const val UI_MODE_NIGHT_MASK = 1; const val UI_MODE_NIGHT_YES = 1; const val ORIENTATION_LANDSCAPE = 2 } }
