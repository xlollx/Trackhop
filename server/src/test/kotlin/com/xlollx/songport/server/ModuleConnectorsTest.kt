package com.xlollx.songport.server

import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.ServiceCatalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A connector of a module of its own (Yandex Music, android/yandex) is found on the class path, texts
 * included; the Microsoft Store's build, which has official connectors only, never offers it, and the
 * server's own code and texts do not name it, so taking its jar out leaves nothing of it.
 */
class ModuleConnectorsTest {
    private val name = Regex("yandex|яндекс", RegexOption.IGNORE_CASE)

    @After fun restore() = installServerConnectors()

    @Test fun theModuleIsFoundWithItsTexts() {
        installServerConnectors()
        val p = Providers.services().single { it.serviceId == "yandex_music" } as CredentialsProvider
        assertTrue(p.experimental)
        assertFalse(p.canWrite)
        assertEquals(ServiceCatalog.Category.REGIONAL, p.category)
        val names = listOf(p.noteName, p.experimentalNoteName, p.loginForm.secretLabelName, p.loginForm.hintName, "yandex_country")
        val english = Strings.load(null)
        for (lang in listOf("it", "de", "es", "fr", "pt-BR", "pl", "ru", "tr", "ja", "ko", "zh-CN")) {
            val t = Strings.load(lang)
            for (n in names) assertTrue("$lang $n", t.has(n) && t.text(n) != english.text(n))
        }
        assertEquals("Токен Яндекс Музыки", Strings.load("ru").text("login_yandex_token"))
        // A language without a translation reads the English.
        assertEquals("Yandex Music token", Strings.load("nl").text("login_yandex_token"))
    }

    /** Never listed as official: in the API's and the MCP server's catalog, and under the Services page's chips. */
    @Test fun itIsSaidToBeUnofficialAndReadOnly() {
        installServerConnectors()
        val p = Providers.services().single { it.serviceId == "yandex_music" }
        assertTrue(ServicesFilter.web(p))
        val dir = java.nio.file.Files.createTempDirectory("module").toFile()
        try {
            val route = catalogJson(ServerEnv(dir, Strings.load(null), "http://127.0.0.1"), "yandex", null).toString()
            assertTrue(route, "\"unofficial\":true" in route && "\"canWrite\":false" in route)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun theMicrosoftStoreBuildDoesNotOfferIt() {
        installServerConnectors(officialOnly = true)
        assertEquals(emptyList<String>(), Providers.services().filter { p -> (listOf(p.serviceId, p.displayName) + p.aliases).any { name.containsMatchIn(it) } }.map { it.serviceId })
    }

    @Test fun theServerItselfDoesNotNameIt() {
        val found = listOf(File("src/main"), File("../android/ytm/src/main"), File("../android/app/src/main/res"), File("../packaging/msix/AppxManifest.xml"))
            .flatMap { it.walkTopDown().filter { f -> f.isFile && f.extension in setOf("kt", "xml", "html", "js", "css", "json", "txt", "properties") } }
            .filter { name.containsMatchIn(it.readText()) }.map { it.path }
        assertEquals(emptyList<String>(), found)
    }
}
