@file:Suppress("unused", "UNUSED_PARAMETER")
package android.app
open class Activity : android.content.Context() { var intent = android.content.Intent(); fun finish() {}; fun recreate() {}; fun runOnUiThread(f: () -> Unit) = f(); fun setResult(c: Int, i: android.content.Intent? = null) {}; open fun onCreate(b: android.os.Bundle?) {}; open fun onNewIntent(i: android.content.Intent) {}; companion object { const val RESULT_OK = -1; const val RESULT_CANCELED = 0 } }
