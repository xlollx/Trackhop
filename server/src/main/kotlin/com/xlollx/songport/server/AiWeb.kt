package com.xlollx.songport.server

import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.AiMatch
import com.xlollx.songport.ai.ArtistMix
import com.xlollx.songport.ai.ArtistMixSource
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LibraryTools

/**
 * Tools › AI playlist, as the app's: the user's own AI writes a playlist from a description, and
 * Trackhop searches it on a service and creates it there, or saves it into File. No AI of Trackhop's:
 * the key is the user's (free tiers: OpenRouter's ":free" models, Groq, Gemini), or a local model
 * (Ollama, LM Studio) through an OpenAI-compatible address, which needs no key at all.
 * Above it, the generator with no key at all ([ArtistMixSource]): seed artists, typed or taken from
 * a playlist, and the artists and songs MusicBrainz and ListenBrainz relate to them.
 */
internal fun Web.aiTool(r: Web.Req) {
    val config = AiClient.config(env)
    if (r.method == "POST") {
        when (r.form["action"]) {
            "settings" -> {
                val vendor = AiClient.Vendor.entries.firstOrNull { it.name == r.form["vendor"] } ?: AiClient.Vendor.OPENROUTER
                val typed = AiClient.Config(vendor, r.form["key"].orEmpty().trim(), r.form["model"].orEmpty().trim(), r.form["base"].orEmpty().trim())
                // An empty key field keeps the saved one (the page never shows it back), for the server it was given for.
                val moved = config != null && config.vendor == vendor && !sameServer(config.base, typed.base)
                val key = typed.apiKey.ifEmpty { config?.takeIf { it.vendor == vendor && !moved }?.apiKey.orEmpty() }
                val c = typed.copy(apiKey = key)
                AiClient.save(env, c)
                val problem = if (c.model.isBlank()) null else runCatching { runBlocking { AiClient.check(c) } }.getOrElse { it.message }
                // A key goes to its own service only: with another one chosen it is gone, and that is said.
                val gone = config?.takeIf { it.vendor != vendor && it.apiKey.isNotBlank() && key.isEmpty() }?.let { " ${tx("web_the_key_saved_for_was_not", it.vendor.label)}" }.orEmpty() +
                    if (moved && config?.apiKey?.isNotBlank() == true && key.isEmpty()) " ${tx("web_the_address_changed_so_the_saved_2")}" else ""
                return redirect(r.ex, "/tools/ai?" + if (problem != null) "err=${q(problem + gone)}" else "ok=${q("Saved.$gone")}")
            }
            "forget" -> { AiClient.clear(env); return redirect(r.ex, "/tools/ai?ok=${q(tx("web_forgotten"))}") }
            "mix" -> return mixGenerate(r)
            "extend" -> return aiExtendPost(r)
            "generate" -> {
                val c = config?.takeIf { it.complete } ?: return redirect(r.ex, "/tools/ai?err=${q(tx("web_set_up_your_ai_first"))}")
                val description = r.form["description"].orEmpty().trim().ifEmpty { return redirect(r.ex, "/tools/ai?err=${q(tx("web_describe_the_playlist"))}") }
                val count = r.form["count"]?.toIntOrNull()?.coerceIn(5, 200) ?: 30
                val name = r.form["name"].orEmpty().trim().ifEmpty { description.take(60) }
                val target = Providers.byId(r.form["target"].orEmpty())?.takeIf { it in aiTargets() }
                    ?: return redirect(r.ex, "/tools/ai?err=${q(tx("web_pick_where_to_create_it"))}")
                val prompt = AiClient.Prompt(description, count, emptyList(), "")
                val task = Tasks.start(tx("web_ai_playlist"), "/tools/ai", { env.log("ai", it) }, env.owner, env.marks) { t ->
                    t.progress = tx("web_asking_2", c.vendor.label, c.model)
                    val tracks = if (target is LocalFilesProvider) AiMatch.fresh(AiClient.generateAll(c, prompt), emptyList())
                    else AiMatch.available(env, c, target, prompt, emptyList()) { found, want -> t.progress = tx("web_found_on_of", target.label(env), found, want) }.found
                    if (tracks.isEmpty()) error("The AI gave nothing ${target.label(env)} has: try another description.")
                    t.progress = tx("web_creating", name)
                    val made = LibraryTools.createWith(env, target, name, description, tracks) { p -> t.progress = tx("web_adding_2", p.done, p.total) }
                    env.log("ai", "${target.label(env)}: ${made.playlist.name}, ${made.added} tracks")
                    buildString {
                        append("""<div class="card ok">${th("web_on_tracks", h(made.playlist.name), h(target.label(env)), made.added)}</div>""")
                        if (made.failed.isNotEmpty()) append("""<div class="card err">${th("live_add_failed", h(made.failed.take(20).joinToString(", ")))}</div>""")
                        append("<div class=\"card\"><ol>")
                        tracks.take(200).forEach { t ->
                append("<li>${h(t.artistLine)} — ${h(t.title)}")
                com.xlollx.songport.ai.Diversity.likedArtist(t.reason)?.let { append("""<br><small class="muted">${h(env.text("suggest_reason_like", it))}</small>""") }
                append("</li>")
            }
                        append("</ol></div>")
                        if (target is LocalFilesProvider) append("""<p><a href="/connectors/csv">${th("web_download_it_or_sync_it_to")}</a></p>""")
                    }
                }
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
        }
    }
    // The two ways to a playlist and the AI's own settings, each a row that opens; the app's chips do the same.
    val body = StringBuilder(notice(r)).append(ToolLook.STYLE).append("""<div class="wt">""")
    val mix = StringBuilder().also { mixForm(r, it) }
    body.append(ToolLook.fold("mix", "people", env.text("lb_mode_keyless"), "MusicBrainz · ListenBrainz", mix.toString(), open = config?.complete != true || r.query["mixfrom"] != null))
    if (config?.complete == true) {
        val targets = aiTargets().joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append(ToolLook.fold("own", "discover", env.text("lb_mode_ai"), "${config.vendor.label} · ${config.model}",
            """<form method="post" action="/tools/ai" class="card wt-form"><input type="hidden" name="action" value="generate">
<label>${th("web_describe_the_playlist_2")}</label><textarea name="description" rows="3" required placeholder="${th("web_rainy_sunday_morning_acoustic")}"></textarea>
<label>${th("web_how_many_tracks")}</label><input type="text" name="count" value="30" inputmode="numeric">
<label>${th("sched_name")}</label><input type="text" name="name">
<label>${th("web_create_it_on")}</label><select name="target">$targets</select>
<p class="wt-do"><button>${th("web_write_the_playlist")}</button></p><p class="muted">${th("web_only_your_description_goes_to_its", h(config.vendor.label), h(config.host))}</p></form>""",
            open = r.query["mixfrom"] == null && r.query["extend"] == null,
        ))
    }
    body.append(aiExtendCard(r, config))
    val vendors = AiClient.Vendor.entries.joinToString("") { v ->
        """<option value="${v.name}"${if (v == (config?.vendor ?: AiClient.Vendor.OPENROUTER)) " selected" else ""}>${h(v.label)}${if (v.freeTier) " ${th("web_free_tier")}" else ""}</option>"""
    }
    val forget = if (config == null) "" else Html.postButton("/tools/ai", tx("web_forget_my_ai_settings"), "danger", fields = mapOf("action" to "forget"))
    body.append(ToolLook.fold("setup", "settings", tx("ai_setup_title"), config?.vendor?.label ?: tx("ai_setup"),
        """<form method="post" action="/tools/ai" class="card wt-form"><input type="hidden" name="action" value="settings">
<p class="muted">${th("web_trackhop_has_no_ai_of_its", """<a href="https://openrouter.ai/keys">""", """<a href="https://console.groq.com/keys">""", """<a href="https://aistudio.google.com/apikey">""", """<a href="https://trackhop.org/guide/docker#ai-playlists">""")}</p>
<label>${th("editor_provider")}</label><select name="vendor">$vendors</select>
<label>${th("web_key")}${if (config?.apiKey?.isNotBlank() == true) " ${th("web_saved_leave_empty_to_keep_it_2")}" else ""}</label><input type="password" name="key" autocomplete="off">
<label>${th("ai_model")}</label><input type="text" name="model" value="${h(config?.model)}" placeholder="${th("web_for_example", "meta-llama/llama-3.3-70b-instruct:free, llama-3.3-70b-versatile, gemini-2.0-flash, llama3.2")}">
<label>${th("web_address_only_for_openai_compatible")}</label><input type="text" name="base" value="${h(config?.baseUrl)}" placeholder="http://ollama:11434/v1">
<p class="wt-do"><button class="secondary">${th("web_save_and_test")}</button></p></form>${if (forget.isEmpty()) "" else "<p>$forget</p>"}""",
        // What went wrong with the settings is put right here.
        open = config != null && !config.complete,
    ))
    send(r.ex, 200, page(tx("web_ai_playlist"), body.append(ToolLook.OPEN).append("</div>").toString()))
}

/** Playlists the keyless generator can start from: any service that lists playlists, File included. */
private fun Web.mixSources() = Providers.connectors()
    .filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }

/** "No key needed": seed artists (or a playlist of mine, its service chosen first), length, leaning, destination. */
private fun Web.mixForm(r: Web.Req, body: StringBuilder) {
    val sources = mixSources()
    val from = r.query["mixfrom"]?.let { id -> sources.firstOrNull { it.id == id } }
    val playlists = from?.let { s -> runCatching { runBlocking { s.playlists(env) } } }
    playlists?.exceptionOrNull()?.let { body.append("""<div class="card err">${h(from.label(env))}: ${h(it.message)}</div>""") }
    val targets = aiTargets().joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
    val lengths = ArtistMix.LENGTHS.joinToString("") { """<option value="$it"${if (it == 25) " selected" else ""}>$it</option>""" }
    val leanings = listOf(ArtistMix.Leaning.FAMILIAR to "lb_familiar", ArtistMix.Leaning.BALANCED to "lb_balanced", ArtistMix.Leaning.DISCOVERY to "lb_discovery")
        .joinToString("") { (l, k) -> """<option value="${l.name}"${if (l == ArtistMix.Leaning.BALANCED) " selected" else ""}>${h(env.text(k))}</option>""" }
    body.append("""<form method="post" action="/tools/ai" class="card wt-form"><input type="hidden" name="action" value="mix">""")
    if (from != null) {
        val opts = playlists?.getOrNull().orEmpty().joinToString("") { p -> """<option value="${h(p.id)}">${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
        body.append("""<input type="hidden" name="service" value="${h(from.id)}">
<label>${h(env.text("lb_seed_from_playlist"))}: ${h(from.label(env))}</label><select name="playlist" data-find required>$opts</select>
<p class="muted">${h(env.text("lb_playlist_hint"))} <a href="/tools/ai">${h(env.text("lb_seed_from_artists"))}</a></p>""")
    } else {
        body.append("""<label>${h(env.text("lb_seed_artists"))}</label><textarea name="artists" rows="2" required placeholder="${th("web_radiohead_bj_rk_massive_attack")}"></textarea>
<p class="muted">${h(env.text("lb_seed_artists_hint"))}</p>""")
    }
    body.append("""<label>${h(env.text("lb_length"))}</label><select name="count">$lengths</select>
<label>${h(env.text("lb_leaning"))}</label><select name="leaning">$leanings</select>
<p class="muted">${h(env.text("lb_leaning_hint"))}</p>
<label>${th("sched_name")}</label><input type="text" name="name">
<label>${th("web_create_it_on")}</label><select name="target">$targets</select>
<p class="wt-do"><button>${h(env.text("ai_generate"))}</button></p><p class="muted">${h(env.text("lb_desc"))}</p></form>""")
    if (from == null && sources.isNotEmpty()) {
        val opts = sources.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append("""<form method="get" action="/tools/ai" class="card wt-form"><label>${h(env.text("lb_seed_from_playlist"))}</label><select name="mixfrom">$opts</select>
<p class="wt-do"><button class="secondary">${h(env.text("lb_playlist_pick"))}</button></p></form>""")
    }
}

/** The keyless generator's run: the mix, searched on the destination, created there (or saved into File). */
private fun Web.mixGenerate(r: Web.Req): Unit {
    val count = r.form["count"]?.toIntOrNull()?.coerceIn(5, 200) ?: 25
    val leaning = ArtistMix.Leaning.of(r.form["leaning"])
    val source = r.form["service"]?.let { id -> mixSources().firstOrNull { it.id == id } }
    val playlistId = r.form["playlist"].orEmpty().takeIf { source != null }.orEmpty()
    val typed = ArtistMix.parseSeeds(r.form["artists"].orEmpty())
    if (playlistId.isEmpty() && typed.isEmpty()) return redirect(r.ex, "/tools/ai?err=${q(env.text("lb_seed_needed"))}")
    val target = Providers.byId(r.form["target"].orEmpty())?.takeIf { it in aiTargets() }
        ?: return redirect(r.ex, "/tools/ai?err=${q(tx("web_pick_where_to_create_it"))}")
    val typedName = r.form["name"].orEmpty().trim()
    val task = Tasks.start(env.text("ai_title"), "/tools/ai", { env.log("mix", it) }, env.owner, env.marks) { t ->
        // Only a playlist the service lists: an id is never taken as typed.
        val exclude = if (source != null && playlistId.isNotEmpty()) {
            val p = source.playlists(env).firstOrNull { it.id == playlistId } ?: error("No such playlist on ${source.label(env)}.")
            source.tracks(env, p.id)
        } else emptyList()
        val seeds = if (source != null && playlistId.isNotEmpty()) ArtistMix.topArtists(exclude) else typed
        if (seeds.isEmpty()) error(env.text("lb_playlist_empty"))
        val mix = ArtistMixSource.generate(env, ArtistMixSource.Request(seeds, count, leaning, exclude)) { step, done, total ->
            t.progress = when (step) {
                ArtistMixSource.Step.ARTISTS -> env.text("lb_step_artists", done, total)
                ArtistMixSource.Step.SIMILAR -> env.text("lb_step_similar", done, total)
                else -> env.text("lb_step_tracks", done, total)
            }
        }
        val label = mix.seeds.take(2).joinToString(", ") { it.name }
        val name = typedName.ifEmpty { env.text("lb_default_name", label) }
        val tracks = if (target is LocalFilesProvider) mix.tracks.take(count)
        else ArtistMixSource.onService(env, target, mix.tracks, count, exclude) { found, want -> t.progress = tx("web_found_on_of", target.label(env), found, want) }.found
        if (tracks.isEmpty()) error(env.text("lb_nothing"))
        t.progress = tx("web_creating", name)
        val made = LibraryTools.createWith(env, target, name, env.text("lb_default_name", mix.seeds.joinToString(", ") { it.name }), tracks) { p -> t.progress = tx("web_adding_2", p.done, p.total) }
        env.log("mix", "${target.label(env)}: ${made.playlist.name}, ${made.added} tracks")
        buildString {
            append("""<div class="card ok">${th("web_on_tracks", h(made.playlist.name), h(target.label(env)), made.added)}</div>""")
            if (mix.unknown.isNotEmpty()) append("""<div class="card">${h(env.text("lb_unknown_some", mix.unknown.joinToString(", ")))}</div>""")
            if (made.failed.isNotEmpty()) append("""<div class="card err">${th("live_add_failed", h(made.failed.take(20).joinToString(", ")))}</div>""")
            append("<div class=\"card\"><ol>")
            tracks.take(200).forEach { append("<li>${h(it.artistLine)} — ${h(it.title)}</li>") }
            append("</ol></div>")
            if (target is LocalFilesProvider) append("""<p><a href="/connectors/csv">${th("web_download_it_or_sync_it_to")}</a></p>""")
        }
    }
    redirect(r.ex, "/tools/task/${q(task.id)}")
}

/** Where an AI playlist can be created: services that make playlists, File first. */
private fun Web.aiTargets() = Providers.connectors()
    .filter { it.canWrite && it.canCreatePlaylists && (!it.requiresAuth || it.isConnected(env)) }
    .sortedBy { if (it is LocalFilesProvider) 0 else 1 }
