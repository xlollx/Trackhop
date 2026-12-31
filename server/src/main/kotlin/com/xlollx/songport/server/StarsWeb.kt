package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RatingWriter
import com.xlollx.songport.server.Html.h

/**
 * "Copy star ratings" towards a service where the user rates songs too ([RatingWriter.keepsStars], Plex): five stars
 * are a like there, and the stars they gave stay unless they say otherwise. One choice for each account, for every sync to it.
 */

/** The line and the box under "Copy star ratings", for each of [targets] that keeps its stars; nothing for the others. [sent]: a form shown again, as it was. Ticked here, it says which syncs besides [mine] it reaches (a browser without :has() says it always). */
internal fun Web.starsKept(targets: List<MusicProvider>, mine: Set<String>, sent: Map<String, String> = emptyMap()): String = targets.distinctBy { it.id }.filter { RatingWriter.of(it)?.keepsStars == true }.joinToString("") { p ->
    val name = p.label(env)
    """<input type="hidden" name="starsOf-${h(p.id)}" value="1"><p class="muted">${th("stars_loved_note", name)}</p>
<label class="check"><input type="checkbox" name="stars-${h(p.id)}"${if (if ("starsOf-${p.id}" in sent) sent["stars-${p.id}"] == "on" else RatingWriter.replaces(env.store.data, p)) " checked" else ""}> ${words("${th("stars_replace", name)} <span class=\"muted\">${th("stars_replace_desc", name)}</span>", tx("stars_replace", name), tx("stars_replace_desc", name))}</label>""" + RatingWriter.others(env.store.data, p, mine).takeIf { it.isNotEmpty() && !RatingWriter.replaces(env.store.data, p) }?.let {
        """<style>@supports selector(:has(*)){form:has(input[name="stars-${h(p.id)}"]:not(:checked)) .st-o[data-of="${h(p.id)}"]{display:none}}</style><p class="st-o" data-of="${h(p.id)}" style="color:var(--err)" role="status">${h(tp("stars_replace_others", it.size, it.size, name, syncNames(it)))}</p>"""
    }.orEmpty()
}

/** What [starsKept] says in [form], saved: only for the accounts it showed, and only where the stars are copied ([copied]). */
internal fun Web.saveStarsKept(form: Map<String, String>, copied: Boolean = true) {
    if (!copied) return
    val said = form.keys.filter { it.startsWith("starsOf-") }.mapNotNull { Providers.byId(it.removePrefix("starsOf-")) }
    if (said.isNotEmpty()) env.store.update { d -> said.fold(d) { n, p -> RatingWriter.replaces(n, p, form["stars-${p.id}"] == "on") } }
}

/** Only the line, where a profile turns the copying on. */
internal fun Web.starsLoved(targets: List<MusicProvider>): String =
    targets.distinctBy { it.id }.filter { RatingWriter.of(it)?.keepsStars == true }.joinToString("") { """<p class="muted">${th("stars_loved_note", it.label(env))}</p>""" }

internal fun Web.starsTargets(jobs: List<SyncJob>): List<MusicProvider> = jobs.mapNotNull { Providers.byId(it.target.provider) }

/** "replaceStars" of the settings on the API: the accounts named, by service id; throws for one that has no such choice. */
internal fun replaceStars(d: StoreData, ids: List<String>): StoreData {
    val all = Providers.connectors().filter { RatingWriter.of(it)?.keepsStars == true }
    ids.firstOrNull { id -> all.none { it.id == id } }?.let { throw IllegalArgumentException("\"$it\" does not keep the stars given there: replaceStars takes ${all.joinToString(", ") { p -> p.id }.ifEmpty { "a Plex account, once it is connected" }}.") }
    return all.fold(d) { n, p -> RatingWriter.replaces(n, p, p.id in ids) }
}
