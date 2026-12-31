package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Signature

/**
 * "Add 'Synced with Trackhop' to playlist descriptions": the card on Settings (the switch, and "Remove
 * the sentence from my playlists") and the removal as a task. The texts are the app's own (strings.xml).
 * The removal reads and changes one playlist after another, on services that can be slow, so it runs as
 * a background task ([Tasks]), started the same way by the page and by
 * `POST /api/v1/settings/descriptionSignature/remove`.
 */
internal object SignatureServer {
    /** Starts the removal for this person; null while theirs still runs. */
    fun startRemoval(env: ServerEnv): Tasks.Task? =
        Tasks.startOnce(env.text("settings_signature_remove"), "/settings#signature", { env.log("signature", it) }, env.owner, env.marks) { t ->
            val r = Signature.removeAll(env) { done, total -> t.progress = env.text("settings_signature_removing", done, total) }
            """<div class="card ok">${removedLines(env, r).joinToString("") { "<p>${h(it)}</p>" }}</div>"""
        }

    /** What the removal came to, as the app says it: from how many playlists the line was taken (or that none had it), and how many could not be changed. */
    fun removedLines(env: ServerEnv, r: Signature.Removal): List<String> = buildList {
        if (r.removed > 0) add(env.plural("settings_signature_removed", r.removed, r.removed))
        else if (r.failed == 0) add(env.text("settings_signature_removed_none"))
        if (r.failed > 0) add(env.plural("settings_signature_failed", r.failed, r.failed))
    }
}
