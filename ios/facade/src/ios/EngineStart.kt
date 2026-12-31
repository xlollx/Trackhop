@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios.app

import com.xlollx.songport.ios.Keychain
import java.io.File
import kotlinx.coroutines.Dispatchers
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/** The app's one [Engine], with its folder, its Keychain entries and the texts packed with it. */
object EngineStart {
    fun open(): Engine {
        val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        val texts = NSBundle.mainBundle.pathForResource("engine-texts", "json")?.let { File(it).readText() }.orEmpty()
        return Engine(File("$support/Trackhop"), Keychain("com.xlollx.trackhop.servers"), readTexts(texts), Dispatchers.Main)
    }
}
