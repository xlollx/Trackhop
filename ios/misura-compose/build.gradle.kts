// Only a measure, never part of the app: the Android app's own Compose screens given to Compose Multiplatform for iPhone.
// In the build only with -Pcompose. "main": the files as they are; -Pstrato adds what is in src/ and the names of R.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    kotlin("plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

val app = file("../../android/app/src/main/java")

/** The app's R: one number for each name in res/, as aapt makes it. */
val r = tasks.register("nomiR") {
    val res = file("../../android/app/src/main/res"); val out = layout.buildDirectory.dir("nomiR")
    inputs.dir(res); outputs.dir(out)
    doLast {
        val kinds = sortedMapOf<String, java.util.SortedSet<String>>()
        fun put(kind: String, name: String) { kinds.getOrPut(kind) { sortedSetOf() }.add(name.replace('.', '_')) }
        res.walkTopDown().filter { it.isFile }.forEach { f ->
            val dir = f.parentFile.name.substringBefore('-')
            if (dir != "values") put(dir, f.name.substringBefore('.'))
            else if (f.parentFile.name == "values") Regex("<(string|plurals|string-array|color|style|dimen|integer|bool)\\s[^>]*name=\"([^\"]+)\"").findAll(f.readText()).forEach { put(if (it.groupValues[1] == "string-array") "array" else it.groupValues[1], it.groupValues[2]) }
        }
        var n = 0
        out.get().file("R.kt").asFile.writeText("package com.xlollx.songport\n\nobject R {\n" + kinds.entries.joinToString("\n") { (k, names) -> "    object $k {\n" + names.joinToString("\n") { "        const val `$it` = ${++n}" } + "\n    }" } + "\n}\n")
    }
}
val prelude = tasks.register("preludio") {
    val template = file("../src/preludio/preludio.kt.txt"); val out = layout.buildDirectory.dir("preludio")
    val packages = app.walkTopDown().filter { it.isDirectory && it.listFiles()!!.any { f -> f.extension == "kt" } }.map { it.relativeTo(app).invariantSeparatorsPath.replace('/', '.') }.toList()
    inputs.file(template); outputs.dir(out)
    doLast { for (p in packages) out.get().file("$p.kt").asFile.writeText(template.readText().replace("@PACCHETTO@", p)) }
}

kotlin {
    iosArm64()
    sourceSets {
        iosMain {
            kotlin.srcDir(app)
            if (providers.gradleProperty("strato").isPresent) { kotlin.srcDir(r); kotlin.srcDir("src") }
            kotlin.srcDir(prelude)
            dependencies {
                implementation(project(":")); implementation(project(":server"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
                implementation("org.jetbrains.compose.ui:ui:1.13.0")
                implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
                implementation("org.jetbrains.compose.material3:material3:1.13.0")
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("sh.calvin.reorderable:reorderable:3.0.0")
                implementation("dev.chrisbanes.haze:haze:1.6.10")
                implementation("dev.chrisbanes.haze:haze-materials:1.6.10")
            }
        }
    }
}
