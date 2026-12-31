package com.xlollx.songport.diy

import android.content.Context
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.Providers

/** The do-it-yourself services of this app: one set, one transport. Made when something first asks, and nothing asks while [DiySwitch] is off. */
object AppDiy {
    @Volatile private var services: DiyServices? = null
    @Volatile private var web: DiyTransport? = null

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        DiyGuide.added = listOf(DiyGuide.reads("music.yandex", listOf("ru", "com", "by", "kz", "uz"), com.xlollx.songport.yandex.YandexMusicProvider.SERVICE))
        Providers.diyServices = { services(app) }
    }

    fun transport(ctx: Context): DiyTransport = web ?: synchronized(this) { web ?: DiyTransport(ctx.applicationContext).also { web = it } }

    fun services(ctx: Context): DiyServices = services ?: synchronized(this) { services ?: DiyServices.of(AndroidEnv.of(ctx.applicationContext), transport(ctx)).also { services = it } }
}
