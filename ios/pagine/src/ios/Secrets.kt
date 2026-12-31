package com.xlollx.songport.phone

import com.xlollx.songport.ios.Keychain
import com.xlollx.songport.ios.Secrets
import java.io.File

internal fun secrets(dir: File): Secrets = Keychain("com.xlollx.trackhop.sign-ins")
internal fun webViews(): com.xlollx.songport.server.PhoneViews? = WebViews
/** iOS reads the sounds the engine listens to (TikTok's "original sound"). */
internal fun hears() = com.xlollx.songport.server.phoneHears({ mp3, seconds -> com.xlollx.songport.ios.middleOf(mp3, seconds) })
