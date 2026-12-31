// Only for the measure: the names of Android the screens use most, without anything behind them.
@file:Suppress("UNUSED_PARAMETER", "unused")
package android.content

open class Context {
    val filesDir: java.io.File get() = TODO(); val cacheDir: java.io.File get() = TODO(); val packageName: String get() = TODO()
    val applicationContext: Context get() = this; val resources: android.content.res.Resources get() = TODO(); val contentResolver: ContentResolver get() = TODO()
    val packageManager: android.content.pm.PackageManager get() = TODO()
    fun getString(id: Int, vararg args: Any?): String = TODO()
    open fun startActivity(i: Intent) {}
    open fun startActivity(i: Intent, b: android.os.Bundle?) {}
    fun sendBroadcast(i: Intent) {}
    fun getSystemService(name: String): Any? = null
    fun <T> getSystemService(kind: kotlin.reflect.KClass<*>): T = TODO()
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = TODO()
    fun getColor(id: Int): Int = 0
    fun getDrawable(id: Int): android.graphics.drawable.Drawable? = null
    fun getExternalFilesDir(k: String?): java.io.File? = null
    companion object { const val MODE_PRIVATE = 0; const val CLIPBOARD_SERVICE = "clipboard"; const val NOTIFICATION_SERVICE = "notification"; const val POWER_SERVICE = "power"; const val CONNECTIVITY_SERVICE = "connectivity"; const val ACTIVITY_SERVICE = "activity" }
}
open class ContextWrapper(val baseContext: Context) : Context()
class ContentResolver { fun openInputStream(u: android.net.Uri): java.io.InputStream? = null; fun openOutputStream(u: android.net.Uri, mode: String = "w"): java.io.OutputStream? = null; fun takePersistableUriPermission(u: android.net.Uri, f: Int) {}; fun releasePersistableUriPermission(u: android.net.Uri, f: Int) {}; fun getType(u: android.net.Uri): String? = null }
class ActivityNotFoundException : RuntimeException()
class ComponentName(a: Any?, b: Any?)
class ClipData { companion object { fun newPlainText(a: CharSequence?, b: CharSequence?) = ClipData(); fun newUri(r: ContentResolver, a: CharSequence?, u: android.net.Uri) = ClipData() } }
class ClipboardManager { fun setPrimaryClip(c: ClipData) {}; val primaryClip: ClipData? get() = null }
interface SharedPreferences { fun getString(k: String, d: String?): String?; fun getBoolean(k: String, d: Boolean): Boolean; fun getInt(k: String, d: Int): Int; fun getLong(k: String, d: Long): Long; fun contains(k: String): Boolean; fun edit(): Editor; val all: Map<String, *>
    interface Editor { fun putString(k: String, v: String?): Editor; fun putBoolean(k: String, v: Boolean): Editor; fun putInt(k: String, v: Int): Editor; fun putLong(k: String, v: Long): Editor; fun remove(k: String): Editor; fun clear(): Editor; fun apply(); fun commit(): Boolean } }
class Intent(val action: String? = null, var data: android.net.Uri? = null) {
    constructor(c: Context, k: kotlin.reflect.KClass<*>) : this()
    constructor(o: Intent) : this()
    var type: String? = null; var flags: Int = 0; var clipData: ClipData? = null
    fun putExtra(k: String, v: Any?): Intent = this; fun addFlags(f: Int): Intent = this; fun setType(t: String?): Intent = this; fun setData(u: android.net.Uri?): Intent = this; fun setDataAndType(u: android.net.Uri?, t: String?): Intent = this
    fun setPackage(p: String?): Intent = this; fun setAction(a: String?): Intent = this; fun addCategory(c: String): Intent = this; fun setClassName(p: String, c: String): Intent = this
    fun getStringExtra(k: String): String? = null; fun getBooleanExtra(k: String, d: Boolean): Boolean = d; fun getIntExtra(k: String, d: Int): Int = d; fun hasExtra(k: String): Boolean = false; fun removeExtra(k: String) {}
    fun setComponent(c: ComponentName?): Intent = this; fun putExtras(b: android.os.Bundle): Intent = this; fun resolveActivity(p: android.content.pm.PackageManager): ComponentName? = null
    companion object { const val ACTION_VIEW = "v"; const val ACTION_SEND = "s"; const val ACTION_SENDTO = "st"; const val ACTION_SEND_MULTIPLE = "sm"; const val ACTION_MAIN = "m"; const val EXTRA_TEXT = "t"; const val EXTRA_STREAM = "x"; const val EXTRA_SUBJECT = "j"; const val EXTRA_TITLE = "i"; const val EXTRA_EMAIL = "e"
        const val FLAG_ACTIVITY_NEW_TASK = 1; const val FLAG_GRANT_READ_URI_PERMISSION = 2; const val FLAG_GRANT_WRITE_URI_PERMISSION = 4; const val FLAG_ACTIVITY_CLEAR_TOP = 8; const val FLAG_ACTIVITY_CLEAR_TASK = 16; const val FLAG_ACTIVITY_SINGLE_TOP = 32; const val CATEGORY_LAUNCHER = "l"; const val CATEGORY_BROWSABLE = "b"
        fun createChooser(i: Intent, t: CharSequence?): Intent = i }
}
