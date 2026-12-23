package com.xlollx.songport.yandex

import com.xlollx.songport.providers.ConnectorModule
import com.xlollx.songport.providers.Providers

/** What this module adds to a build that carries it. */
class YandexModule : ConnectorModule {
    override val factories = listOf(Providers.Factory(YandexMusicProvider.SERVICE) { YandexMusicProvider(it) })
    override val hosts = setOf("yandex.net", "yandex.ru")
}
