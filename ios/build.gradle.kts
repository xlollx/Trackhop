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

/** The names a JVM file has without importing them, once in each package of the engine (src/preludio). */
val prelude = tasks.register("preludio") {
    val template = file("src/preludio/preludio.kt.txt")
    val packages = engine.walkTopDown().filter { it.isDirectory }.map { it.relativeTo(engine).invariantSeparatorsPath }.toList()
    val out = layout.buildDirectory.dir("preludio")
    inputs.file(template)
    inputs.property("packages", packages)
    outputs.dir(out)
    doLast {
        for (p in packages) {
            val name = ("com.xlollx.songport" + if (p.isEmpty()) "" else "." + p.replace('/', '.'))
            out.get().file("$name.kt").asFile.writeText(template.readText().replace("@PACCHETTO@", name))
        }
    }
}

kotlin {
    iosArm64()
    iosSimulatorArm64 {
        // Only to measure, never part of the app: "tutto" is the whole engine as it is (it is expected to
        // fail: its errors are the measure), "strato" the whole engine on the layer of src/iosMain.
        for (name in listOf("tutto", "strato")) compilations.create(name) {
            defaultSourceSet.kotlin.srcDir(engine)
            if (name == "strato") {
                defaultSourceSet.kotlin.srcDir("src/iosMain/kotlin")
                defaultSourceSet.kotlin.srcDir(prelude)
            }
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

tasks.matching { it.name == "compileTuttoKotlinIosSimulatorArm64" }.configureEach { finalizedBy("compileStratoKotlinIosSimulatorArm64") }
