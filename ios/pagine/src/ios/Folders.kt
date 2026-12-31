@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.xlollx.songport.phone

import com.xlollx.songport.server.PhoneFolders
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.darwin.NSObject

internal fun folders(): PhoneFolders? = Folders

/** Folders chosen in Files, each with iOS's own "bookmark": what opens it again at the next start, also after it was moved. */
private object Folders : PhoneFolders {
    private const val KEPT = "chosen-folders"
    private val saved get() = NSUserDefaults.standardUserDefaults
    /** iOS keeps the window's delegate only weakly. */
    private var asking: NSObject? = null

    private fun kept(): Map<String, NSData> = saved.dictionaryForKey(KEPT).orEmpty().entries.mapNotNull { (k, v) -> (v as? NSData)?.let { k.toString() to it } }.toMap()
    private fun keep(all: Map<String, NSData>) { @Suppress("UNCHECKED_CAST") saved.setObject(all as Map<Any?, *>, forKey = KEPT) }
    private fun bookmark(url: NSURL): NSData? = url.bookmarkDataWithOptions(0u, null, null, null)

    override fun choose(done: (String?) -> Unit) = later {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder))
        // Trackhop's own folder in Files first: the one place where a person can put things without another app.
        picker.directoryURL = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull() as? NSURL
        val answers = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                asking = null
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
                val path = url?.path
                if (path != null) {
                    url.startAccessingSecurityScopedResource() // Open for as long as the app runs.
                    bookmark(url)?.let { keep(kept() + (path to it)) } ?: PhoneServer.note("this folder will have to be chosen again at the next start")
                }
                done(path)
            }
            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) { asking = null; done(null) }
        }
        asking = answers
        picker.delegate = answers
        val top = front() ?: return@later done(null)
        top.presentViewController(picker, true, null)
    }

    override fun reopen(paths: Set<String>): Map<String, String> {
        val before = kept()
        val now = HashMap<String, NSData>(); val moved = HashMap<String, String>()
        for ((path, data) in before) {
            if (path !in paths) continue // No longer in the settings.
            val url = NSURL.URLByResolvingBookmarkData(data, 0u, null, null, null)
            val at = url?.path
            if (url == null || at == null) { now[path] = data; PhoneServer.note("a chosen folder cannot be found now"); continue }
            url.startAccessingSecurityScopedResource()
            now[at] = bookmark(url) ?: data
            if (at != path) moved[path] = at
        }
        if (before.isNotEmpty()) keep(now)
        return moved
    }
}
