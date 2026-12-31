// The whole Trackhop for iPhone: the server's engine and pages (:server) started inside the app and shown in its window.
// A small library of its own, so that the framework's header has these few names and not the server's thousands.
plugins { kotlin("multiplatform") }

/** What the pages read by name, as the server's build packs it (server/build.gradle): texts in every language, icons, Hopback, versions. */
val pageFiles = tasks.register<Sync>("pageFiles") {
    into(layout.buildDirectory.dir("risorse"))
    from("../../android/app/src/main/res") { include("values*/strings.xml"); exclude("values-night/**"); into("res") }
    // Of the app's GitHub and F-Droid build, as the server's build takes them.
    from("../../android/app/src/full/res") { include("values*/newpipe.xml"); into("res") }
    from("../../android/app/src/full/res") { include("values*/strings.xml"); into("full/res") }
    from("../../server/src/main/resources") { exclude("desktop/**") }
    from("../../android/core/src/main/resources")
    // The page Apple's MusicKit runs in: Android's own.
    from("../../android/app/src/main/assets/applemusic") { into("applemusic") }
    // On the JVM a file of the same name in another jar; here in a folder of its own, where getResources looks too.
    from("../../android/yandex/src/texts") { into("more/connector-texts") }
    // What only this app says, in the 12 languages.
    from("../../server/src/phone") { into("phone") }
    val version = file("../../server/VERSION").readText().trim()
    val engine = Regex("versionName\\s+\"([^\"]+)\"").find(file("../../android/app/build.gradle").readText())!!.groupValues[1]
    // For the log people send. Only where GitHub builds it.
    val commit = providers.environmentVariable("GITHUB_SHA").getOrElse("").take(9)
    inputs.property("versions", "$version $engine $commit")
    doLast {
        destinationDir.resolve("songport-version.txt").writeText(version)
        destinationDir.resolve("engine-version.txt").writeText(engine)
        destinationDir.resolve("commit.txt").writeText(commit)
    }
}

kotlin {
    for (phone in listOf(iosArm64(), iosSimulatorArm64())) phone.binaries.framework {
        baseName = "TrackhopPages"
        // Inside the app's own program: nothing to pack and sign apart, one thing less for who signs it again (SideStore).
        isStatic = true
        binaryOption("bundleId", "com.xlollx.trackhop.pages")
    }
    // Not a product: the same pages, by the same compiler, on this machine.
    linuxX64 { binaries.executable { entryPoint = "com.xlollx.songport.phone.main" } }
    sourceSets {
        for (set in listOf(iosMain.get(), linuxX64Main.get())) {
            set.kotlin.srcDir("src/common")
            set.dependencies {
                implementation(project(":")); implementation(project(":server"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            }
        }
        iosMain { kotlin.srcDir("src/ios") }
        linuxX64Main { kotlin.srcDir("src/linux") }
    }
}

/** Every page opened, on Linux, by the same code the phone runs (prove/pagine.py). */
tasks.register<Exec>("provaPagine") {
    dependsOn(pageFiles, "linkDebugExecutableLinuxX64")
    val built = layout.buildDirectory
    commandLine("python3", file("../prove/pagine.py").path, built.file("bin/linuxX64/debugExecutable/pagine.kexe").get().asFile.path, built.dir("risorse").get().asFile.path, built.dir("prova").get().asFile.path)
}

/** Every sign-in made on a service's own page, on Linux: made-up sites, and a Chrome in the place of the app's web views (prove/accessi.py). */
tasks.register<Exec>("provaAccessi") {
    dependsOn(pageFiles, "linkDebugExecutableLinuxX64")
    val built = layout.buildDirectory
    commandLine("python3", file("../prove/accessi.py").path, built.file("bin/linuxX64/debugExecutable/pagine.kexe").get().asFile.path, built.dir("risorse").get().asFile.path, built.dir("prova").get().asFile.path)
}
