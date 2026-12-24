package com.xlollx.songport.providers

import com.xlollx.songport.net.ServiceHosts

/**
 * A connector kept in a Gradle module of its own, so that a build made without that module has
 * nothing of it, not even its name. The Android builds that carry it name it in their own sources
 * (src/full); the server and Desktop look for it on the class path with a [java.util.ServiceLoader],
 * so their code never names it and the Microsoft Store's package can leave its jar out.
 */
interface ConnectorModule {
    /** The connectors the module adds, in display order. */
    val factories: List<Providers.Factory>
    /** The service's own domains ([ServiceHosts]): a technical report keeps them readable. */
    val hosts: Set<String>
    /** The sites its connectors read ([com.xlollx.songport.diy.DiyGuide.reads]): nobody needs to add one of them by hand. */
    val sites: List<Pair<Regex, List<String>>> get() = emptyList()
}

/** The connectors of these modules, for [Providers.install], their hosts made known. */
fun List<ConnectorModule>.connectors(): List<Providers.Factory> {
    ServiceHosts.added = flatMapTo(HashSet()) { it.hosts }
    return flatMap { it.factories }
}
