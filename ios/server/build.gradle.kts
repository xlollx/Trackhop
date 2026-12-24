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
        for (name in listOf("com.xlollx.songport.server", "com.xlollx.songport.ytmbridge"))
            out.get().file("$name.kt").asFile.writeText(template.readText().replace("@PACCHETTO@", name))
    }
}

val pages = file("../../server/src/main/kotlin/com/xlollx/songport/server")
val bridge = file("../../android/bridge/src/main/java")

kotlin {
    iosArm64()
    iosSimulatorArm64()
    linuxX64()
    sourceSets {
        for (set in listOf(iosMain.get(), linuxX64Main.get())) {
            set.kotlin.srcDir(pages)
            set.kotlin.exclude { e -> !e.isDirectory && e.file.startsWith(pages) && e.file.name in listed("server-fuori") }
            set.kotlin.srcDir("../../android/ytm/src/main/kotlin")
            // The web players' clients that import nothing of Android: the same list as server/build.gradle.
            set.kotlin.srcDir(bridge)
            set.kotlin.exclude { e -> !e.isDirectory && e.file.startsWith(bridge) && e.file.name !in listed("client-web") }
            set.kotlin.srcDir(prelude)
            set.dependencies {
                implementation(project(":"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            }
        }
    }
}
