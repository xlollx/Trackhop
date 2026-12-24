package com.xlollx.songport.diy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The guide is in the GitHub and F-Droid builds alone, and says the same in every language. */
class DiyBuildsTest {
    private fun texts(language: String): Map<String, List<String>> =
        Regex("""<(string|plurals) name="(diy_\w+)"[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL).findAll(File("src/full/res/$language/strings.xml").readText())
            .associate { it.groupValues[2] to if (it.groupValues[1] == "string") listOf(it.groupValues[3]) else Regex("""<item[^>]*>(.*?)</item>""").findAll(it.groupValues[3]).map { m -> m.groupValues[1] }.toList() }

    @Test fun theStoreBuildsHaveNoneOfIt() {
        val stores = listOf("src/main", "src/storeCommon", "src/play", "src/appgallery")
        for (dir in stores) File(dir).walk().filter { it.isFile && it.extension in setOf("kt", "xml") }.forEach { f ->
            val t = f.readText()
            for (word in listOf("DiyGuideActivity", "DiyTransport", "diyServices =", "diy_cant_find", "diy_missing", "diy_send", "SiteReport", "DiySend")) assertFalse("${f.path}: $word", word in t)
        }
        // Its texts are in no folder a store build packs.
        for (name in texts("values").keys) for (dir in stores) File(dir, "res").walk().filter { it.name == "strings.xml" }.forEach { assertFalse("${it.path}: $name", "name=\"$name\"" in it.readText()) }
    }

    /** How each language calls a service like that, in the guide's texts and in the engine's. */
    private val named = mapOf(
        "values" to """do-it-yourself|your service\? add it yourself|added (this service|%\d\${'$'}s) yourself""",
        "values-it" to """fai[- ]da[- ]te|servizio\? aggiungilo tu|aggiunto tu (questo servizio|%\d\${'$'}s)""",
        "values-de" to """selbst eingerichteten dienst|dienst fehlt\?|(diesen dienst|%\d\${'$'}s) selbst hinzugefügt""",
        "values-es" to """servicio añadido por ti|servicio\? añádelo tú|añadido (este servicio|%\d\${'$'}s) por tu cuenta""",
        "values-fr" to """service ajouté par toi|service.?\? ajoute-le|ajouté (ce service|%\d\${'$'}s) toi-même""",
        "values-pl" to """usług\S+ (została )?dodan\S+ (samodzielnie|przez ciebie)|dodaj go samodzielnie""",
        "values-pt-rBR" to """serviço adicionado por você|serviço\? adicione você mesmo|adicionou (este serviço|%\d\${'$'}s) por conta própria""",
        "values-ru" to """сервиса, добавленного вами|сервис\? добавьте его сами|добавили (этот сервис|%\d\${'$'}s) сами""",
        "values-tr" to """kendi eklediğiniz bir hizmet|servisinizi bulamadınız|(bu hizmeti|hizmetini) [^<]*kendiniz ekle""",
        "values-ja" to """自分で追加したサービス|サービスが見つかりませんか""",
        "values-ko" to """직접 추가한 서비스|찾는 서비스가 없나요""",
        "values-zh" to """自行添加的服务|找不到你的服务""",
    )
    private fun names(language: String) = Regex(named.getValue(language), RegexOption.IGNORE_CASE)

    /** Neither a resource's name nor its text, in any language, in any folder the Google Play and AppGallery builds pack; nor their pages in the stores. */
    @Test fun nothingInTheStoreBuildsNamesIt() {
        val stores = listOf("main", "storeCommon", "play", "appgallery", "mlkit", "nomlkit").map { File("src/$it/res") }
        val files = stores.flatMap { it.walk().filter { f -> f.isFile } }
        val key = Regex("""(?:^|_)diy(?:_|$)""")
        assertEquals(emptyList<String>(), files.filter { key.containsMatchIn(it.nameWithoutExtension) }.map { it.path })
        val texts = files.filter { it.extension == "xml" }
        assertTrue(texts.count { it.name == "strings.xml" } >= 24)
        assertEquals(emptyList<String>(), texts.flatMap { f -> Regex("""\bname="([^"]+)"""").findAll(f.readText()).map { it.groupValues[1] }.filter(key::containsMatchIn).map { "${f.path}: $it" }.toList() })
        for (language in named.keys) {
            // The words are the ones in use: without this, a new wording would pass unseen.
            for (own in listOf("diy_too_long", "diy_cant_find", "diy_note_removals_wait")) assertTrue("$language $own", names(language).containsMatchIn(texts(language).getValue(own).single()))
            val said = texts.filter { it.parentFile.name == language }.flatMap { f -> f.readLines().filter(names(language)::containsMatchIn).map { "${f.path}: ${it.trim()}" } }
            assertEquals(emptyList<String>(), said)
        }
        val pages = listOf("listing", "whatsnew").flatMap { File("../../play/$it").walk().filter { f -> f.isFile }.toList() }
        assertTrue(pages.size > 20)
        assertEquals(emptyList<String>(), pages.filter { p -> named.keys.any { names(it).containsMatchIn(p.readText()) } }.map { it.path })
    }

    /** The engine is in every build and asks for its texts by name: each is in the folder of the builds that have the connector, or its name would be shown. */
    @Test fun theEnginesOwnTexts() {
        val asked = File("../core/src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { Regex(""""(diy_\w+)"""").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet() - "diy_state"
        assertTrue("$asked", asked.size >= 13 && "diy_note_left_out" in asked)
        assertEquals(emptySet<String>(), asked - texts("values").keys)
        val fdroid = Regex("""\n\s*fdroid \{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).findAll(File("build.gradle").readText()).map { it.groupValues[1] }
        assertTrue("F-Droid's build packs them too", fdroid.any { "res.srcDirs += ['src/full/res'" in it })
    }

    @Test fun everyLanguageHasEveryText() {
        val english = texts("values")
        assertTrue(english.size > 90)
        val place = Regex("""%(?:\d\$)?[ds]""")
        val languages = File("src/full/res").listFiles { f -> f.name.startsWith("values") }!!
        assertEquals(12, languages.size)
        for (l in languages) {
            val here = texts(l.name)
            assertEquals(l.name, english.keys, here.keys)
            for ((name, forms) in here) for (form in forms) assertEquals("${l.name} $name", place.findAll(english.getValue(name).last()).map { it.value }.toSet(), place.findAll(form).map { it.value }.toSet())
        }
    }
}
