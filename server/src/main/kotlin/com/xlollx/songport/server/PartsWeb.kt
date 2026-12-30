package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.SongParts

/**
 * A song that is several tracks on the target ([SongParts]): in a search, each result has a box, and the ticked ones, in
 * the order they were ticked, are used as one song, as in the app's search (MatchSearch.kt). What is ticked stays while
 * another title is searched for: each part is often found by its own.
 */
internal object PartsWeb {
    /** The ticked tracks a form brings, in their order. */
    fun chosen(form: List<Pair<String, String>>): List<Track> =
        form.filter { it.first == "part" }.mapNotNull { (_, v) -> runCatching { json.decodeFromString(Track.serializer(), v) }.getOrNull()?.takeIf { it.id.isNotBlank() } }.distinctBy { it.id }

    /** The box of the result [t]. */
    fun tick(t: Track): String =
        """<label class="check" style="margin:0 10px 0 0"><input type="checkbox" data-part="${h(json.encodeToString(Track.serializer(), t))}" data-id="${h(t.id)}" data-name="${h(t.title)}" data-ms="${t.durationMs}" aria-label="${h(tx("review_parts_tick", t.title))}" disabled></label>"""

    /** The ticked ones and their button, over the results: a form to [action] with [fields]. [key] tells one song's ticks from another's; [songMs]: the song's own length, 0 when not known. */
    fun bar(action: String, fields: Map<String, String>, key: String, songMs: Long): String =
        """<form method="post" action="${h(action)}" class="card" id="parts" data-key="parts:${h(key)}" data-max="${SongParts.MAX}" data-use="${h(tx("review_parts_use", "#"))}" data-total="${h(if (songMs > 0) tx("parts_offer_sum", "#", Durations.format(songMs)) else tx("review_parts_total", "#"))}">${fields.entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }}<span class="muted">${h(tx("review_parts_hint"))}</span><b hidden>${h(tx("review_parts_head"))}</b><ol hidden></ol><p class="muted" hidden>${h(tx("review_parts_next"))}</p><div class="actions"><span class="muted"></span> <button hidden></button></div></form>"""

    /** After the results. Without scripts the boxes stay off and each result keeps its own button. */
    const val SCRIPT = """<script>(function(){var f=document.getElementById('parts');if(!f)return;var K=f.dataset.key,L=[],M=+f.dataset.max,B=[].slice.call(document.querySelectorAll('input[data-part]')),o=f.querySelector('ol'),b=f.querySelector('button'),s=f.querySelector('.actions span'),t=f.querySelector('b'),x=f.querySelector('p'),n=f.querySelector('span');
try{L=JSON.parse(sessionStorage.getItem(K)||'[]')}catch(e){}if(!Array.isArray(L))L=[];
function len(ms){var t=Math.floor(ms/1000);return Math.floor(t/60)+':'+('0'+t%60).slice(-2)}
function show(){try{sessionStorage.setItem(K,JSON.stringify(L))}catch(e){}
f.querySelectorAll('input[name=part]').forEach(function(i){i.remove()});o.textContent='';
L.forEach(function(p){var i=document.createElement('input');i.type='hidden';i.name='part';i.value=p.v;f.appendChild(i);var l=document.createElement('li');l.textContent=p.n+(p.ms>0?' \u00b7 '+len(p.ms):'');o.appendChild(l)});
o.hidden=!L.length;n.hidden=!!L.length;t.hidden=!L.length;x.hidden=L.length!==1;b.hidden=L.length<2;b.textContent=f.dataset.use.replace('#',L.length);
s.textContent=L.length&&L.every(function(p){return p.ms>0})?f.dataset.total.replace('#',len(L.reduce(function(a,p){return a+p.ms},0))):'';
B.forEach(function(c){c.checked=L.some(function(p){return p.id===c.dataset.id});c.disabled=!c.checked&&L.length>=M})}
B.forEach(function(c){c.addEventListener('change',function(){L=L.filter(function(p){return p.id!==c.dataset.id});if(c.checked)L.push({v:c.dataset.part,id:c.dataset.id,n:c.dataset.name,ms:+c.dataset.ms});show()})});
f.addEventListener('submit',function(){try{sessionStorage.removeItem(K)}catch(e){}});show()})()</script>"""
}
