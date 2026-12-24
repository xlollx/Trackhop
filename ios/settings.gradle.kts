// Trackhop for iPhone: a build of its own, that nobody else's build knows about. It reads chosen
// files of ../android/core and never writes there (see STATO.md).
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    // No repositoriesMode: the Kotlin/Native toolchain adds its own repository.
    repositories {
        mavenCentral()
    }
}
rootProject.name = "trackhop-ios"
include(":facade", ":server")
