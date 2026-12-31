// The server's own pages (server/: what Desktop and Docker show) on Kotlin/Native: the same files, read from where they
// live, answered inside the app. What the phone does not take is named in elenchi/server-fuori.txt, one file a line.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

fun listed(name: String): List<String> =
    file("../elenchi/$name.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

val prelude = tasks.register("preludio") {
    val template = file("../src/preludio/preludio.kt.txt")
    val out = layout.buildDirectory.dir("preludio")
    inputs.file(template); outputs.dir(out)
    doLast {
        for (name in listOf("com.xlollx.songport.server", "com.xlollx.songport.ytmbridge", "com.xlollx.songport.yandex"))
            out.get().file("$name.kt").asFile.writeText(template.readText().replace("@PACCHETTO@", name))
    }
}

val pages = file("../../server/src/main/kotlin/com/xlollx/songport/server")
val bridge = file("../../android/bridge/src/main/java")

/** The web players' clients that import nothing of Android: the very list Desktop and Docker are built with, so a new one is in by itself. */
val clients = Regex("'([^']+\\.kt)'").findAll(Regex("bridgeClients = \\[(.*?)]", RegexOption.DOT_MATCHES_ALL).find(file("../../server/build.gradle").readText())!!.groupValues[1]).map { it.groupValues[1] }.toSet()
val shared = listOf(pages, file("../../android/ytm/src/main/kotlin"), file("../../android/yandex/src/main/kotlin"), bridge)
fun taken(f: File): Boolean = when { f.startsWith(pages) -> f.name !in listed("server-fuori"); f.startsWith(bridge) -> f.name in clients; else -> true }
val locked = tasks.register<SharedFiles>("serrature") { for (d in shared) from.from(fileTree(d) { include("**/*.kt") }.filter { taken(it) }); into = layout.buildDirectory.dir("serrature") }

kotlin {
    iosArm64()
    iosSimulatorArm64()
    linuxX64()
    sourceSets {
        for (set in listOf(iosMain.get(), linuxX64Main.get())) {
            for (d in shared) set.kotlin.srcDir(d)
            set.kotlin.exclude { e -> !e.isDirectory && shared.any { e.file.startsWith(it) } && (!taken(e.file) || SharedFiles.locked(e.file)) }
            set.kotlin.srcDir(locked)
            set.kotlin.srcDir(prelude)
            set.kotlin.srcDir("src/common")
            set.dependencies {
                implementation(project(":"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            }
        }
    }
}
