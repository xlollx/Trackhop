// What the phone puts in the place of the server's files it does not take (elenchi/server-fuori.txt).
package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import java.io.File

/** The command line asks where Desktop's data is; on a phone nobody types it. */
internal object DesktopApp {
    const val PORT = 8642
    fun dataDir(env: Map<String, String>): File = File(".")
}

/** The song in a TikTok "original sound": its MP3 is not read here yet, so the page says what it knows without listening. */
internal object ServerAudio { val recognizer: (suspend (String) -> Track?)? = null }
