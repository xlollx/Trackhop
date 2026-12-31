@file:Suppress("unused", "UNUSED_PARAMETER")
package android.text.format
object DateUtils { const val MINUTE_IN_MILLIS = 60_000L; const val HOUR_IN_MILLIS = 3_600_000L; const val DAY_IN_MILLIS = 86_400_000L; const val WEEK_IN_MILLIS = 604_800_000L; const val FORMAT_ABBREV_RELATIVE = 1; const val FORMAT_SHOW_DATE = 2; const val FORMAT_SHOW_TIME = 4; const val FORMAT_ABBREV_MONTH = 8; const val FORMAT_SHOW_WEEKDAY = 16; const val FORMAT_ABBREV_ALL = 32; const val FORMAT_NO_YEAR = 64; const val FORMAT_SHOW_YEAR = 128
    fun getRelativeTimeSpanString(a: Long): CharSequence = ""; fun getRelativeTimeSpanString(a: Long, b: Long, c: Long, d: Int = 0): CharSequence = ""; fun formatDateTime(c: android.content.Context, t: Long, f: Int): String = "" }
