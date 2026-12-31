package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * The folders of the settings on a phone, where nobody knows a folder's path: iOS shows its own window to choose one, and
 * the forms get what was chosen there. On Desktop and Docker [chooser] is null and the forms ask for the path, as always.
 */
object FolderPick {
    /** Opens the window; what it is given is called once, with the folder's path, or null when the window was closed. */
    @Volatile var chooser: ((done: (String?) -> Unit) -> Unit)? = null
    /** What the page asks for while the window is open: "waiting", then "none" or "at <path>". */
    @Volatile private var state = "none"

    fun open() {
        val c = chooser ?: return
        state = "waiting"
        runCatching { c { state = if (it == null) "none" else "at $it" } }.onFailure { state = "none"; Log.add("folders", "no window to choose a folder: ${it.message}") }
    }
    fun state(): String = state

    /** A folder as people know it: on a phone its name alone, as in Android's settings; elsewhere the path they typed. */
    fun label(folder: String): String = if (chooser == null) folder else folder.trimEnd('/').substringAfterLast('/')

    /** The form's own field, or on a phone the chosen folder's name and the button that opens the window; choosing sends the form. */
    fun field(label: String, value: String, placeholder: String, env: ServerEnv): String =
        if (chooser == null) """<label>$label</label><input type="text" name="folder" value="${h(value)}" placeholder="$placeholder">"""
        else """<input type="hidden" name="folder" value="${h(value)}"><p><b>${h(if (value.isBlank()) env.text("wanted_folder_none") else label(value))}</b></p>""" +
            """<p class="actions"><button type="button" class="secondary" data-folder="choose">${h(env.text("wanted_folder_pick"))}</button>""" +
            (if (value.isBlank()) "" else """ <button type="button" class="secondary" data-folder="stop">${h(env.text("games_folder_stop"))}</button>""") + "</p>" + SCRIPT

    /** A whole form with nothing but a folder: on a phone choosing is all there is to do, and [hint] says where such a folder is. */
    fun form(action: String, title: String, about: String, value: String, placeholder: String, hint: String, label: String, save: String, env: ServerEnv): String =
        """<form method="post" action="$action" class="card"><h3>$title</h3><p class="muted">$about</p>""" + field(label, value, placeholder, env) +
            (if (chooser == null) "<p><button>$save</button></p>" else """<p class="muted">${h(env.text(hint))}</p>""") + "</form>"

    private const val SCRIPT = """<script>(function(){document.querySelectorAll('[data-folder]').forEach(function(b){if(b.dataset.on)return;b.dataset.on=1;b.addEventListener('click',function(){
var f=b.form,i=f.querySelector('input[name=folder]');function send(v){i.value=v;f.submit()}
if(b.dataset.folder==='stop')return send('');b.disabled=true;
function ask(){fetch('/folder',{credentials:'same-origin'}).then(function(r){return r.text()}).then(function(t){if(t==='waiting')return setTimeout(ask,700);b.disabled=false;if(t.indexOf('at ')===0)send(t.slice(3))}).catch(function(){setTimeout(ask,1500)})}
fetch('/folder',{method:'POST',credentials:'same-origin'}).then(ask,function(){b.disabled=false})})})})()</script>"""
}

/** "/folder": POST opens the window, GET says what came of it. Only on a phone, and only for who may use folders. */
internal fun Web.folderPick(r: Web.Req) {
    if (FolderPick.chooser == null || !env.may(Permissions.FOLDERS)) return send(r.ex, 404, "", "text/plain; charset=utf-8")
    if (r.method == "POST") FolderPick.open()
    send(r.ex, 200, FolderPick.state(), "text/plain; charset=utf-8")
}
