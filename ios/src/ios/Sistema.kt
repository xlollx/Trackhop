@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSLocale
import platform.Foundation.countryCode
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.languageCode
import platform.Foundation.timeIntervalSince1970

/** "iOS", its version ("26.5"), the kind of processor. */
internal fun device(): Triple<String, String, String> =
    Triple("iOS", platform.Foundation.NSProcessInfo.processInfo.operatingSystemVersionString.removePrefix("Version ").substringBefore(' '), "arm64")
internal fun phoneLocale(): java.util.Locale = NSLocale.currentLocale.let { java.util.Locale(it.languageCode, it.countryCode.orEmpty(), it.objectForKey(platform.Foundation.NSLocaleScriptCode) as? String ?: "") }

/** When a file changed last, in ms; 0 when there is none. */
internal fun changedAt(path: String): Long =
    ((NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate)?.timeIntervalSince1970?.times(1000))?.let { kotlin.math.round(it).toLong() } ?: 0

/** A file packed with the app. */
fun resource(name: String): java.io.File? = NSBundle.mainBundle.resourcePath?.let { java.io.File("$it/$name") }

internal fun shortDate(ms: Long): String = NSDateFormatter().run {
    dateStyle = NSDateFormatterShortStyle
    timeStyle = NSDateFormatterShortStyle
    stringFromDate(NSDate.dateWithTimeIntervalSince1970(ms / 1000.0))
}

/** Apple's `fsync` leaves the bytes in the disk's own memory; this one waits until they are written. */
internal fun toDisk(fd: Int) { if (platform.posix.fcntl(fd, platform.posix.F_FULLFSYNC) != 0) platform.posix.fsync(fd) }
