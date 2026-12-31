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
        // Only for the measure of Compose (-Pcompose): the parts of it that Google publishes.
        if (providers.gradleProperty("compose").isPresent) google()
    }
}
rootProject.name = "trackhop-ios"
include(":facade", ":server", ":pagine")
if (providers.gradleProperty("compose").isPresent) include(":misura-compose")
