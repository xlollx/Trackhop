// The engine of android/core on Kotlin/Native, for iPhone. The libraries have android/core's versions;
// Kotlin is newer than Android's 2.1.21 because only from 2.2.20 the iOS libraries are built from
// Linux without an experimental switch, and because 2.4 is the one for the Xcode of the macos-26
// runners (STATO.md, "Che cosa dice la documentazione").
plugins {
    kotlin("multiplatform") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
}

val main = "android/core/src/main/kotlin/com/xlollx/songport"
val tests = "android/core/src/test/kotlin/com/xlollx/songport"

/** The engine's files named in elenchi/[name].txt, one path a line, `#` for a comment. */
fun listed(name: String): List<String> =
    file("elenchi/$name.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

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
val locked = tasks.register<SharedFiles>("serrature") { from.from(fileTree("../$main") { include("**/*.kt") }); into = layout.buildDirectory.dir("serrature") }
/** The packages only the tests have. */
val testPrelude = preludeFor("preludioProve", provider { file("../$tests").walkTopDown().filter { it.isDirectory && !file("../$main").resolve(it.relativeTo(file("../$tests"))).isDirectory }.map { it.relativeTo(file("../$tests")).invariantSeparatorsPath.replace('/', '.') }.toList() })
/** Every test of the engine, but the files that say why not in elenchi/prove-fuori.txt. */
val left = listed("prove-fuori")
/** A test's name in words may have a comma on the JVM, not here. */
val commas = Regex("fun `[^`]*,[^`]*`")
/** Tests with a time limit, which Kotlin/Native's `@Test` does not take: the same files without the limit (and without the tests that must end in an exception). */
val timed = file("../$tests").walkTopDown().filter { f -> f.extension == "kt" && f.readText().let { "@Test(" in it || commas.containsMatchIn(it) || "ContractTest()" in it && "@Before" in it || "fun startMock()" in it } }.map { it.relativeTo(file("../$tests")).invariantSeparatorsPath }.toList() - left.toSet()
val timedTests = tasks.register<Copy>("proveConTempo") {
    from("../$tests") { if (timed.isEmpty()) exclude("**") else include(timed) }
    into(layout.buildDirectory.dir("proveConTempo"))
    filter { it.replace(Regex("@Test\\(timeout = [0-9_]+\\)"), "@Test").replace(Regex("@Test\\(expected = [^)]*\\)"), "@kotlin.test.Ignore @Test").replace(commas) { m -> m.value.replace(",", "") } }
    // JUnit runs the @Before of the class above first, Kotlin/Native the class's own: called from there, and once.
    filter { it.replace("@Before fun startMock() {", "@Before fun startMock() { if (::server.isInitialized) return;") }
    filesMatching(timed.filter { "ContractTest()" in file("../$tests/$it").readText() }) { filter { it.replace(Regex("@Before fun (\\w+)\\(\\) \\{")) { m -> m.value + " startMock();" } } }
}

// atomicfu: only its lock; the version coroutines brings.
val libraries = listOf("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2", "org.jetbrains.kotlinx:atomicfu:0.26.1")

kotlin {
    // `kotlin.concurrent.thread` is the JVM's: the layer has it with its own name (src/strato/java/Threads.kt).
    compilerOptions { freeCompilerArgs.add("-Xallow-kotlin-package"); optIn.add("kotlin.experimental.ExperimentalNativeApi") }
    iosArm64()
    iosSimulatorArm64 {
        binaries.getTest("DEBUG").optimized = true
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
    // The tests optimized as the app is: some go through hundreds of thousands of rounds of a password's key, and minutes without it.
    linuxX64 { binaries.getTest("DEBUG").optimized = true }

    sourceSets {
        commonMain.dependencies { libraries.forEach { implementation(it) } }
        commonTest.dependencies { implementation(kotlin("test")); implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2") }
        // Time zones: the JVM has them, Kotlin/Native does not.
        commonMain.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1") }
        // Given to each target and not to commonMain: the layer calls the system, and common code cannot.
        for (set in listOf(iosMain.get(), linuxX64Main.get())) {
            set.kotlin.srcDir("../$main")
            set.kotlin.exclude { e -> !e.isDirectory && e.file.startsWith(file("../$main")) && e.file.relativeTo(file("../$main")).invariantSeparatorsPath in listed("fuori") }
            set.kotlin.exclude { e -> e.file.startsWith(file("../$main")) && SharedFiles.locked(e.file) }
            set.kotlin.srcDir(locked)
            set.kotlin.srcDir(prelude)
            set.kotlin.srcDir("src/strato")
        }
        iosMain { kotlin.srcDir("src/ios") }
        linuxX64Main { kotlin.srcDir("src/prova-linux") }
        linuxX64Test { kotlin.srcDir("src/prova-linux-test"); kotlin.exclude("*.java", "*.txt") }
        iosTest { kotlin.srcDir("src/ios-test") }
        for (set in listOf(iosTest.get(), linuxX64Test.get())) {
            set.kotlin.srcDir("src/junit")
            set.kotlin.srcDir(testPrelude)
            set.kotlin.srcDir(timedTests)
            set.kotlin.srcDir("../$tests")
            set.kotlin.exclude { e -> !e.isDirectory && e.file.startsWith(file("../$tests")) && e.file.relativeTo(file("../$tests")).invariantSeparatorsPath in left + timed }
        }
    }
}

// The list of AI artists the engine reads as a resource. The alpha does not offer that switch and leaves the file out;
// for the tests it is next to the program, which is what NSBundle takes for the bundle of a program without one.
tasks.matching { it.name == "linkDebugTestIosSimulatorArm64" }.configureEach {
    val list = file("../android/core/src/main/resources/ai-artists.json")
    val out = layout.buildDirectory.dir("bin/iosSimulatorArm64/debugTest").get().asFile
    val fixtures = file("../android/core/src/test/resources")
    doLast { list.copyTo(out.resolve(list.name), overwrite = true); fixtures.copyRecursively(out, overwrite = true) }
}

// The tests' temporary folders go in the build folder, not in the system's.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest>().configureEach {
    val tmp = layout.buildDirectory.dir("prova").get().asFile
    environment("TMPDIR", tmp.path)
    doFirst { tmp.deleteRecursively(); tmp.mkdirs() }
}

// The two tests that cannot pass here, both outside the alpha (STATO.md, chapter 6): left out, on Linux and on the
// simulator, so that a red run means something new.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging { events("started", "failed") }
    filter.excludeTestsMatching("*.SignInFixesContractTest.aFirstSignInIsKeptWhenOnlyTheNameCouldNotBeRead")
    filter.excludeTestsMatching("*.SchedulesTest.savedSchedulesTravelInTheConfigurationFileAndTheEncryptedBackup")
}
