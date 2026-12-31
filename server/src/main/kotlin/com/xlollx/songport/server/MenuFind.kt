package com.xlollx.songport.server

import com.xlollx.songport.sync.SearchText

/**
 * A search field over a menu of playlists (`<select data-find>`) and over a page's list of them (`data-find-rows`), as the app's picker
 * has: a service or a plugin may have hundreds, and a browser's menu finds one only by its first letters. It is made in the browser, so
 * without scripts the menu stays as it was; short ones stay as they are. The field has no name: nothing more is sent.
 */
internal object MenuFind {
    /** From this many on, a menu has its search. */
    const val FROM = 20

    /** The page's script, on the pages that have such a menu. */
    fun of(body: String): String = if (" data-find" in body) SCRIPT else ""

    /** [SearchText.fold], with its own tables. */
    internal val FOLD: String = run { // and who(): "owner:me" taken out of what is typed, as PlaylistSearch does; a menu does not know whose a playlist is.
        fun js(s: String) = s.map { "\\u%04x".format(it.code) }.joinToString("")
        val letters = SearchText.LETTERS.entries.joinToString(",") { (c, to) -> "'${js(c.toString())}':'${js(to)}'" }
        val marks = SearchText.MARKS.joinToString(",") { "${it.first},${it.last}" }
        """var L={$letters},R=[$marks];
function fold(s){var a=s.normalize('NFKD'),o='',b='',i,j,c,n,m,k;
for(i=0;i<a.length;i++){c=a.charAt(i);n=a.charCodeAt(i);m=-1;for(j=0;j<R.length;j+=2)if(n>=R[j]&&n<=R[j+1]){m=j;break}
if(m<0){b=c;o+=c}else if(m===0&&b>='\u0400'&&b<='\u052f'&&!(c==='\u0308'&&(b==='\u0435'||b==='\u0415')))o+=c}
o=o.toUpperCase().toLowerCase();a='';for(i=0;i<o.length;i++){c=o.charAt(i);a+=L.hasOwnProperty(c)?L[c]:c}
a=a.normalize('NFC');o='';for(i=0;i<a.length;i++){k=a.charCodeAt(i);o+=k>=0x30a1&&k<=0x30f6||k===0x30fd||k===0x30fe?String.fromCharCode(k-${SearchText.KANA}):a.charAt(i)}
return o.replace(/\s+/g,' ').trim()}
function who(v){var m=/(^|\s)owner:\s*(me|others)(?=\s|$)/i.exec(v);return m?[v.replace(m[0],' '),m[2].toLowerCase()==='me']:[v,null]}"""
    }

    internal val SCRIPT: String get() = """<script>(function(){if(!''.normalize)return;
$FOLD
function field(total,id,draw){var i=document.createElement('input'),n=document.createElement('p');i.type='search';i.className='find-in';i.autocomplete='off';
i.placeholder='${Html.js(tx("web_find_among", "%t"))}'.replace('%t',total);i.setAttribute('aria-label',i.placeholder);i.setAttribute('aria-controls',id);
n.className='muted find-n';n.setAttribute('role','status');n.hidden=true;
i.addEventListener('input',function(){var a=who(i.value),q=fold(a[0]),hit=draw(q,a[1]);q=q||a[1]!==null;n.hidden=!q;n.textContent=hit?'${Html.js(tx("web_hits_of", "%h", "%t"))}'.replace('%h',hit).replace('%t',total):'${Html.js(tx("web_no_playlist_has_these_words"))}'});
return [i,n]}
[].forEach.call(document.querySelectorAll('select[data-find]'),function(s,k){
var all=[].slice.call(s.options),total=all.filter(function(o){return o.value!==''}).length;if(total<$FROM)return;
var names=all.map(function(o){return fold(o.text)}),many=s.multiple,picked=s.value;if(!s.id)s.id='find-'+k;
s.addEventListener('change',function(){picked=s.value});
var f=field(total,s.id,function(q,mine){var hit=0,first=null,there=false,on=all.map(function(o){return many&&o.selected});
while(s.firstChild)s.removeChild(s.firstChild);
all.forEach(function(o,j){var found=o.value!==''&&names[j].indexOf(q)>=0&&mine===null;
if(found){hit++;if(first===null)first=o.value}
if(found||o.value===''||on[j]){s.appendChild(o);if(many)o.selected=on[j]}
if(o.value===picked&&(found||!q))there=true});
if(!many){s.value=there?picked:first===null?'':first;s.setCustomValidity(s.options.length?'':'${Html.js(tx("web_no_playlist_has_these_words"))}')}
return hit});
s.parentNode.insertBefore(f[0],s);s.parentNode.insertBefore(f[1],s);s.size=8;s.style.width='100%';if(!many)s.value=picked;
f[0].addEventListener('keydown',function(e){if(e.key==='Enter'||e.key==='ArrowDown'){e.preventDefault();s.focus()}})});
[].forEach.call(document.querySelectorAll('[data-find-rows]'),function(d,k){
var rows=[].slice.call(d.querySelectorAll('.row'));if(rows.length<$FROM)return;
var names=rows.map(function(r){return fold(r.querySelector('b').textContent+' '+(r.getAttribute('data-in')||''))});if(!d.id)d.id='find-rows-'+k;
var f=field(rows.length,d.id,function(q,mine){var hit=0;rows.forEach(function(r,j){var found=names[j].indexOf(q)>=0&&(mine===null||mine!==r.hasAttribute('data-others')),t=r.querySelector('input:checked');if(found)hit++;r.style.display=found||t?'':'none'});return hit});
d.insertBefore(f[1],d.firstChild);d.insertBefore(f[0],f[1]);
f[0].addEventListener('keydown',function(e){if(e.key==='Enter')e.preventDefault()})})})()</script>"""
}
