// Which files of the engine compile for iPhone. The versions of the libraries are android/core's;
// Kotlin is newer than Android's 2.1.21 because only from 2.2.20 the iOS libraries are built from
// Linux without an experimental switch, and because 2.4 is the one for the Xcode of the macos-26
// runners (STATO.md, "Documentazione").
plugins {
    kotlin("multiplatform") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
}

val engine = file("../android/core/src/main/kotlin/com/xlollx/songport")

/** The engine's files named in elenchi/[name].txt, one path a line, `#` for a comment. */
fun listed(name: String): List<String> =
    file("elenchi/$name.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

kotlin {
    iosArm64()
    iosSimulatorArm64 {
        // Only to measure: the engine's 237 files as they are. It is expected to fail, and its errors are the measure.
        compilations.create("tutto") {
            defaultSourceSet.kotlin.srcDir(engine)
            defaultSourceSet.dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            }
        }
    }

    sourceSets {
        commonMain {
            // The files taken as they are, by name: a new file of the engine never enters by itself.
            kotlin.srcDir(engine)
            val names = listed("cosi-come-sono").toSet()
            kotlin.exclude { e -> !e.isDirectory && e.file.startsWith(engine) && e.file.relativeTo(engine).invariantSeparatorsPath !in names }
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            }
        }
    }
}
