package com.xlollx.songport.server

import com.xlollx.songport.providers.AwaProvider
import com.xlollx.songport.providers.MiguProvider
import com.xlollx.songport.providers.LineMusicProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The link sources that only the app's full build and the server have say their words here too, in every language (src/full/res/values/links.xml). */
class LinkSourcesTextsTest {
    private val languages = listOf(null, "it", "de", "es", "fr", "ja", "ko", "pl", "pt-BR", "ru", "tr", "zh-CN")

    @Test fun theirTextsAreHereInEveryLanguage() {
        for (p in listOf(LineMusicProvider, AwaProvider, MiguProvider)) for (name in listOf("${p.serviceId}_label", "${p.serviceId}_not_public", "${p.serviceId}_changed", p.noteName!!)) {
            val said = languages.map { Strings.load(it).text(name) }
            assertTrue("$name: $said", said.none { it == name || it.isBlank() })
            assertEquals("$name is translated", languages.size, said.toSet().size)
        }
    }
}
