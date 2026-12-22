// The engine of android/core on Kotlin/Native, for iPhone. The libraries have android/core's versions;
// Kotlin is newer than Android's 2.1.21 because only from 2.2.20 the iOS libraries are built from
// Linux without an experimental switch, and because 2.4 is the one for the Xcode of the macos-26
// runners (STATO.md, "Che cosa dice la documentazione").
plugins {
    kotlin("multiplatform") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
}

val repo = file("..")
val main = "android/core/src/main/kotlin/com/xlollx/songport"
val tests = "android/core/src/test/kotlin/com/xlollx/songport"

/** The engine's files named in elenchi/[name].txt, one path a line, `#` for a comment. */
fun listed(name: String): List<String> =
    file("elenchi/$name.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

/**
 * The engine's files of percorso.txt, copied into the build folder with modifiche-comuni.patch on: the
 * few lines that would change in android/core itself. The day they are there, the patch and this copy go.
 */
val engine = tasks.register<Sync>("motore") {
    from(repo) { include(listed("percorso").map { "$main/$it" }) }
    into(layout.buildDirectory.dir("motore"))
    val patch = file("modifiche-comuni.patch")
    val out = layout.buildDirectory.dir("motore").get().asFile
    inputs.file(patch)
    doLast {
        val p = ProcessBuilder("patch", "-p1", "--no-backup-if-mismatch", "-i", patch.path).directory(out).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "modifiche-comuni.patch no longer fits:\n$said" }
    }
}

/** The names a JVM file has without importing them, once in each package of the engine (src/preludio). */
fun preludeFor(task: String, packages: Provider<List<String>>) = tasks.register(task) {
    val template = file("src/preludio/preludio.kt.txt")
    val out = layout.buildDirectory.dir(task)
    inputs.file(template)
    inputs.property("packages", packages)
    outputs.dir(out)
    doLast {
        for (p in packages.get()) {
            val name = if (p == "songport") "com.xlollx.songport" else "com.xlollx.songport.$p"
            out.get().file("$name.kt").asFile.writeText(template.readText().replace("@PACCHETTO@", name))
        }
    }
}
val prelude = preludeFor("preludio", provider { file("../$main").walkTopDown().filter { it.isDirectory }.map { it.name }.toList() })
/** The packages only the tests have. */
val testPrelude = preludeFor("preludioProve", provider { listOf("contract", "it") })

val libraries = listOf("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")

kotlin {
    iosArm64()
    iosSimulatorArm64 {
        // Only to measure, never part of the app. "tutto": the whole engine as it is, which fails, and its
        // errors are the measure. "soli": the files of the path that need nothing at all.
        for (name in listOf("tutto", "soli")) compilations.create(name) {
            defaultSourceSet {
                kotlin.srcDir("../$main")
                if (name == "soli") kotlin.include(listed("cosi-come-sono"))
                dependencies { libraries.forEach { implementation(it) } }
            }
        }
    }
    // Not a product: the same compiler and the same standard library as the iPhone's, with a program this
    // machine can run. It says whether the engine works on Kotlin/Native, not only whether it compiles.
    linuxX64()

    sourceSets {
        commonMain.dependencies { libraries.forEach { implementation(it) } }
        commonTest.dependencies { implementation(kotlin("test")) }
        // Time zones: the JVM has them, Kotlin/Native does not.
        commonMain.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1") }
        // Given to each target and not to commonMain: the layer calls the system, and common code cannot.
        for (set in listOf(iosMain.get(), linuxX64Main.get())) {
            set.kotlin.srcDir(engine)
            set.kotlin.srcDir(prelude)
            set.kotlin.srcDir("src/strato")
        }
        iosMain { kotlin.srcDir("src/ios") }
        linuxX64Main { kotlin.srcDir("src/prova-linux") }
        linuxX64Test { kotlin.srcDir("src/prova-linux-test"); kotlin.exclude("*.java", "*.txt") }
        for (set in listOf(iosTest.get(), linuxX64Test.get())) {
            set.kotlin.srcDir("src/junit")
            set.kotlin.srcDir(testPrelude)
            for ((dir, list) in listOf(tests to "test", main to "solo-prove")) {
                set.kotlin.srcDir("../$dir")
                set.kotlin.exclude { e -> !e.isDirectory && e.file.startsWith(file("../$dir")) && e.file.relativeTo(file("../$dir")).invariantSeparatorsPath !in listed(list) }
            }
        }
    }
}

// The list of AI artists the engine reads as a resource: in the app it is in the bundle, for the tests
// next to the program, which is what NSBundle takes for the bundle of a program without one.
tasks.matching { it.name == "linkDebugTestIosSimulatorArm64" }.configureEach {
    val list = file("../android/core/src/main/resources/ai-artists.json")
    val out = layout.buildDirectory.dir("bin/iosSimulatorArm64/debugTest").get().asFile
    doLast { list.copyTo(out.resolve(list.name), overwrite = true) }
}

// The tests' temporary folders go in the build folder, not in the system's.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest>().configureEach {
    val tmp = layout.buildDirectory.dir("prova").get().asFile
    environment("TMPDIR", tmp.path)
    doFirst { tmp.deleteRecursively(); tmp.mkdirs() }
}
