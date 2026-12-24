@file:Suppress("UNUSED_PARAMETER", "unused")
package android.net
class Uri { val scheme: String? get() = null; val host: String? get() = null; val path: String? get() = null; val query: String? get() = null; val fragment: String? get() = null; val lastPathSegment: String? get() = null; val authority: String? get() = null; val pathSegments: List<String> get() = emptyList(); val encodedPath: String? get() = null
    fun getQueryParameter(k: String): String? = null; fun buildUpon(): Builder = TODO()
    class Builder { fun appendQueryParameter(k: String, v: String?): Builder = this; fun appendPath(p: String): Builder = this; fun build(): Uri = TODO() }
    companion object { val EMPTY = Uri(); fun parse(s: String): Uri = Uri(); fun encode(s: String?): String = ""; fun decode(s: String?): String = ""; fun fromFile(f: java.io.File): Uri = Uri(); fun fromParts(a: String, b: String, c: String?): Uri = Uri() } }
