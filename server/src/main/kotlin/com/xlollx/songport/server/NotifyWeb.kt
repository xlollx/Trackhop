package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.server.Html.h

/**
 * Settings › Notifications: the channels (Notify.kt), added, changed, turned off, removed and tried
 * with "Send test", which answers on the page whether the message arrived.
 */
internal fun Web.notificationsPage(r: Web.Req) {
    if (!env.may(Permissions.API)) return send(r.ex, 403, page(tx("bell_title"), NOT_ALLOWED))
    val here = "/settings/notifications"
    if (r.method == "POST") {
        val id = r.form["id"].orEmpty()
        when (r.form["action"]) {
            "save" -> {
                val kind = Notify.Kind.of(r.form["kind"]) ?: return redirect(r.ex, "$here?err=${q(tx("web_choose_a_kind_of_channel"))}")
                val old = Notify.channel(env, id)
                val events = r.rawForm.filter { it.first == "event" }.mapNotNull { Notify.Event.of(it.second) }.toSet()
                val given = kind.fields.associate { f -> f.key to r.form["f_${f.key}"].orEmpty() }
                val built = Notify.build(old?.id ?: Notify.newId(), kind, r.form["name"].orEmpty(), r.form["enabled"] == "on", events, given, old)
                val c = built.getOrElse {
                    val back = if (old != null) "edit=${q(old.id)}" else "add=${q(kind.id)}"
                    return redirect(r.ex, "$here?$back&err=${q(it.message ?: tx("web_not_saved"))}")
                }
                internalAddressProblem(c)?.let { return redirect(r.ex, "$here?err=${q(it)}") }
                Notify.put(env, c)
                env.log("notify", "${if (old == null) "added" else "changed"} ${c.name} (${c.kind.label})")
                // A saved secret goes to its own address only (Notify.build): one not asked for again is named.
                val gone = kind.fields.filter { it.secret && old?.kind == kind && old.value(it.key).isNotEmpty() && c.value(it.key).isEmpty() }
                    .joinToString("") { " ${tx("web_the_address_changed_so_the_saved", it.said(kind))}" }
                return redirect(r.ex, "$here?ok=${q(tx("web_saved_send_a_test_to_see", c.name, gone))}")
            }
            "remove" -> {
                val c = Notify.channel(env, id)
                if (c != null && Notify.remove(env, id)) env.log("notify", "removed ${c.name} (${c.kind.label})")
                return redirect(r.ex, "$here?ok=${q(tx("web_removed_5"))}")
            }
            "toggle" -> {
                val c = Notify.channel(env, id) ?: return redirect(r.ex, here)
                Notify.put(env, c.copy(enabled = !c.enabled))
                return redirect(r.ex, here)
            }
            "test" -> {
                val c = Notify.channel(env, id) ?: return redirect(r.ex, here)
                // Here, not in the background: the person waits for the answer (10 seconds at most).
                val error = Notify.test(c)
                env.log("notify", "test to ${c.name} (${c.kind.label}): ${error ?: "sent"}")
                return redirect(r.ex, if (error == null) "$here?ok=${q(tx("web_sent_to_check_that_it_arrived", c.name))}" else "$here?err=${q("${c.name}: $error")}")
            }
        }
        return redirect(r.ex, here)
    }
    val body = StringBuilder(notice(r))
    val editing = r.query["edit"]?.let { Notify.channel(env, it) }
    val adding = Notify.Kind.of(r.query["add"])
    if (editing != null || adding != null) {
        body.append(channelForm(editing, editing?.kind ?: adding!!))
        return send(r.ex, 200, page(if (editing != null) tx("web_edit_2", editing.name) else tx("web_add", adding!!.label), body.toString()))
    }
    body.append(
        """<div class="card"><p class="muted">${th("web_a_short_message_when_a_sync", """<a href="/tools/api">""")}</p></div>""",
    )
    val list = Notify.channels(env)
    if (list.isEmpty()) body.append("""<p class="muted">${th("notify_channels_empty")}</p>""")
    for (c in list) body.append(channelCard(c, here))
    val options = Notify.Kind.entries.joinToString("") { """<option value="${it.id}">${h(it.label)}</option>""" }
    body.append(
        """<form method="get" action="$here" class="card"><h3>${th("notify_channel_add")}</h3><label>${th("web_send_to")}</label><select name="add">$options</select><p><button>${th("diy_next")}</button></p></form>""",
    )
    send(r.ex, 200, page(tx("bell_title"), body.toString()))
}

private fun Notify.Event.said() = said(label, "notify_event_$key")
private fun Notify.Field.said(kind: Notify.Kind) = said(label, "notify_field_${kind.id}_$key")

/** A channel as the list shows it: its settings (secrets masked), its events and its buttons. */
private fun channelCard(c: Notify.Channel, here: String): String = buildString {
    append("""<div class="card"><h3>${h(c.name)} <span class="muted">${h(c.kind.label)}${if (!c.enabled) " · ${th("web_word_off")}" else ""}</span></h3>""")
    val shown = c.kind.fields.filter { c.value(it.key).isNotEmpty() }.joinToString(" · ") { f ->
        "${h(f.said(c.kind))}: <code>${h(if (f.secret) Notify.mask(c.value(f.key)) else c.value(f.key))}</code>"
    }
    if (shown.isNotEmpty()) append("""<p class="muted">$shown</p>""")
    val events = Notify.Event.entries.filter { it in c.events }
    append("""<p>${if (events.isEmpty()) th("web_no_events_chosen_nothing_is_sent") else "${th("web_when")} " + h(events.joinToString("; ") { if (Language.tag == "en") it.label.lowercase() else it.said() })}</p>""")
    val missing = c.missing()
    if (missing.isNotEmpty()) append("""<p class="err">${th("web_enter_it_again_backups_never_hold", h(missing.joinToString(", ") { it.said(c.kind) }))}</p>""")
    val fields = mapOf("id" to c.id)
    append("""<div class="actions"><a class="button secondary" href="$here?edit=${h(c.id)}">${th("edit")}</a> """)
    if (missing.isEmpty()) append(Html.postButton(here, tx("notify_channel_test"), "secondary", fields + ("action" to "test")))
    append(Html.postButton(here, if (c.enabled) tx("charts_spotify_off") else tx("bell_turn_on"), "secondary", fields + ("action" to "toggle")))
    append(Html.postButton(here, tx("remove"), "danger", fields + ("action" to "remove"), confirm = tx("diy_remove_title", c.name)))
    append("</div></div>")
}

/** The form that adds a channel of [kind] or changes [c]: a secret is never written back into it. */
private fun channelForm(c: Notify.Channel?, kind: Notify.Kind): String = buildString {
    append("""<form method="post" action="/settings/notifications" class="card"><input type="hidden" name="action" value="save">""")
    append("""<input type="hidden" name="kind" value="${kind.id}"><input type="hidden" name="id" value="${h(c?.id.orEmpty())}">""")
    append("""<p class="muted">${h(said(kind.help, "notify_help_${kind.id}"))}</p>""")
    append("""<label>${th("editor_name")}</label><input type="text" name="name" value="${h(c?.name ?: kind.label)}">""")
    for (f in kind.fields) {
        val v = c?.value(f.key).orEmpty()
        if (f.secret) {
            val kept = if (v.isNotEmpty()) tx("web_kept_leave_empty_to_keep_it", Notify.mask(v)) else f.placeholder
            append("""<label>${h(f.said(kind))}</label><input type="password" name="f_${f.key}" autocomplete="off" placeholder="${h(kept)}">""")
        } else {
            append("""<label>${h(f.said(kind))}</label><input type="text"${if (f.number) " inputmode=\"numeric\"" else ""} name="f_${f.key}" value="${h(v.ifEmpty { if (c == null) f.default else "" })}" placeholder="${h(if (f.key == "chat") said(f.placeholder, "web_chat_placeholder") else f.placeholder)}">""")
        }
    }
    append("<label>${th("web_send_a_message_when")}</label>")
    for (e in Notify.Event.entries) {
        val on = c?.events?.contains(e) ?: true
        append("""<label class="check"><input type="checkbox" name="event" value="${e.key}"${if (on) " checked" else ""}> ${h(e.said())}</label>""")
    }
    append("""<label class="check"><input type="checkbox" name="enabled"${if (c?.enabled != false) " checked" else ""}> ${th("bulk_on")}</label>""")
    append("""<p class="pin"><button>${th("web_lidarr_save")}</button> <a class="button secondary" href="/settings/notifications">${th("cancel")}</a></p></form>""")
}
