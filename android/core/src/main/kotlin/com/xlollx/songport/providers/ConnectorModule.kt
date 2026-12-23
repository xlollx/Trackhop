package com.xlollx.songport.providers

/**
 * A connector kept in a Gradle module of its own, so that a build made without that module has
 * nothing of it, not even its name. The Android builds that carry it name it in their own sources
 * (src/full); the server and Desktop look for it on the class path with a [java.util.ServiceLoader],
 * so their code never names it and the Microsoft Store's package can leave its jar out.
 */
interface ConnectorModule {
    /** The connectors the module adds, in display order. */
    val factories: List<Providers.Factory>
}
