@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content.pm
class PackageManager { fun getLaunchIntentForPackage(p: String): android.content.Intent? = null; fun getPackageInfo(p: String, f: Int): PackageInfo = TODO(); companion object { const val PERMISSION_GRANTED = 0; const val PERMISSION_DENIED = -1; const val GET_SIGNING_CERTIFICATES = 1; const val MATCH_DEFAULT_ONLY = 2 }; class NameNotFoundException : Exception() }
class PackageInfo { val versionName: String? get() = null }
