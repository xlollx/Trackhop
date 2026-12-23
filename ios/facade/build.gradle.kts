// What the iPhone app sees of the engine: a small library of its own, so that the framework's header has these few
// names and not the engine's thousands. src/common also runs on this machine, against a real server (src/linuxTest).
plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

/** The Android app's texts the engine asks for by name (any of its files may), in English, as a file packed with the app. */
val engineTexts = tasks.register("engineTexts") {
    val strings = file("../../android/app/src/main/res/values/strings.xml")
    val sources = file("../../android/core/src/main/kotlin/com/xlollx/songport")
    val listed = file("../elenchi/percorso.txt")
    val out = layout.buildDirectory.file("engine-texts.json")
    inputs.files(strings, listed); inputs.dir(sources); outputs.file(out)
    doLast {
        val asked = listed.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
            .flatMap { Regex("\"([a-z][a-z0-9_]+)\"").findAll(sources.resolve(it).readText()).map { m -> m.groupValues[1] } }.toSet()
        val all = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(strings).getElementsByTagName("string")
        val escapes = Regex("\\\\(u[0-9a-fA-F]{4}|.)")
        val texts = (0 until all.length).map { all.item(it) as org.w3c.dom.Element }.filter { it.getAttribute("name") in asked }.associate { e ->
            e.getAttribute("name") to escapes.replace(e.textContent.trim().replace(Regex("\\s+"), " ")) { m ->
                val c = m.groupValues[1]
                if (c.length == 5) c.drop(1).toInt(16).toChar().toString() else if (c == "n") "\n" else c
            }
        }
        out.get().asFile.writeText(groovy.json.JsonOutput.toJson(texts.toSortedMap()))
    }
}

kotlin {
    for (phone in listOf(iosArm64(), iosSimulatorArm64())) phone.binaries.framework {
        baseName = "TrackhopEngine"
        // Inside the app's own program: nothing to pack and sign apart, one thing less for who signs it again (SideStore).
        isStatic = true
        binaryOption("bundleId", "com.xlollx.trackhop.engine")
    }
    linuxX64()
    sourceSets {
        for (set in listOf(iosMain.get(), linuxX64Main.get())) {
            set.kotlin.srcDir("src/common")
            set.dependencies {
                implementation(project(":"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            }
        }
        iosMain { kotlin.srcDir("src/ios") }
        linuxX64Test { kotlin.srcDir("src/linuxTest"); dependencies { implementation(kotlin("test")) } }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest>().configureEach {
    dependsOn(engineTexts)
    val tmp = layout.buildDirectory.dir("prova").get().asFile
    environment("TMPDIR", tmp.path)
    environment("ENGINE_TEXTS", engineTexts.get().outputs.files.singleFile.path)
    environment("SERVERS_AT", providers.environmentVariable("SERVERS_AT").getOrElse(""))
    environment("SONGS_CSV", file("../prove/songs.csv").path)
    doFirst { tmp.deleteRecursively(); tmp.mkdirs() }
}
