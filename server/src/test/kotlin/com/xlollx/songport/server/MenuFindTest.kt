package com.xlollx.songport.server

import com.xlollx.songport.sync.SearchText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** The search over the menus of playlists: which menus have it, what it does (in node, where there is one), and that it folds a name as the app does. */
class MenuFindTest {
    private val pages = File("src/main/kotlin/com/xlollx/songport/server")

    /** Every menu whose choices are a playlist each: `value` its id, and its name. A new page's is found here. */
    @Test fun everyMenuOfPlaylistsHasTheSearch() {
        val choice = Regex("""<option value="\$\{h\((p|pl|it)\.id\)\}"[^>]*>\$\{h\(\1\.name\)\}""")
        val others = setOf("NotifyWeb.kt", "UsersWeb.kt")
        val without = pages.listFiles { f -> f.extension == "kt" && f.name !in others }!!.filter { f -> choice.containsMatchIn(f.readText()) && " data-find" !in f.readText() }.map { it.name }
        assertEquals(emptyList<String>(), without)
        val named = pages.listFiles { f -> f.extension == "kt" }!!.flatMap { f -> Regex("""<select[^>]*name="(?:srcPlaylist|dstPlaylist|playlist|pl\.[^"]*)"[^>]*>""").findAll(f.readText()).map { f.name to it.value } }
        assertTrue(named.size > 15)
        assertEquals(emptyList<Any>(), named.filter { " data-find" !in it.second })
    }

    @Test fun theScriptIsOnlyWhereThereIsSuchAMenu() {
        assertTrue("<script>" in Html.page("New sync", """<select name="playlist" data-find></select>""", "1").substringAfter("</main>").substringAfter("setTimeout(watch,30000)"))
        assertFalse("data-find" in Html.page("Log", "<p>nothing</p>", "1"))
    }

    private fun node(script: String): String {
        val p = runCatching { ProcessBuilder("node", "-").redirectErrorStream(true).start() }.getOrNull()
        assumeTrue("no node on this computer", p != null)
        p!!.outputStream.use { it.write(script.toByteArray()) }
        val out = p.inputStream.readBytes().decodeToString()
        assertTrue(p.waitFor(60, TimeUnit.SECONDS))
        return out.trim()
    }

    /** The two are written twice: here and in the browser. Letter by letter, and on names. */
    @Test fun theBrowserFoldsAsTheAppDoes() {
        val letters = ((0x20..0x24FF) + (0x3000..0x30FF) + (0xAC00..0xD7A3 step 97) + (0xFF00..0xFFEE)).filter { Character.isDefined(it) }.map { "a" + it.toChar() + "b" }
        val names = letters + listOf("Amélie (2001) (20)", "Die Straße", "IŞIK İstanbul", "ｶﾞﾝﾀﾞﾑ", "Ёлка й Й ї", "Don’t  Stop\u00a0—“now”", "ΟΔΟΣ οδός", "กี่ครั้ง", "हिन्दी", "\u1112\u1161\u11ab", "🎧 mix")
        val out = Json.parseToJsonElement(node("${MenuFind.FOLD}\nconsole.log(JSON.stringify(${JsonArray(names.map(::JsonPrimitive))}.map(fold)))")).jsonArray.map { it.jsonPrimitive.content }
        assertEquals(emptyList<String>(), names.zip(out).filter { (name, js) -> SearchText.fold(name) != js }.map { (name, js) -> name.map { "%04x".format(Locale.ROOT, it.code) }.joinToString(" ") + ": app '${SearchText.fold(name)}', browser '$js'" })
    }

    /** As much of a page as the script asks for. */
    private val dom = """
        function Node(t){this.tag=t;this.kids=[];this.on={};this.style={};this.attr={};this.value0='';this.hidden=false}
        Node.prototype={appendChild:function(n){this.kids.push(n);n.parentNode=this;return n},removeChild:function(n){this.kids.splice(this.kids.indexOf(n),1);if(this.tag==='select'&&!this.multiple&&n.selected){n.selected=false;if(this.kids[0])this.kids[0].selected=true}},
          insertBefore:function(n,b){var i=this.kids.indexOf(b);this.kids.splice(i<0?0:i,0,n);n.parentNode=this},addEventListener:function(e,f){this.on[e]=f},setAttribute:function(k,v){this.attr[k]=v},getAttribute:function(k){return this.attr[k]||null},focus:function(){document.at=this},
          setCustomValidity:function(s){this.invalid=s},get firstChild(){return this.kids[0]||null},get options(){return this.kids},
          get value(){if(this.tag!=='select')return this.value0;var s=this.kids.filter(function(o){return o.selected})[0];return s?s.value:''},set value(v){if(this.tag!=='select'){this.value0=v;return}var done=false;this.kids.forEach(function(o){o.selected=!done&&o.value===v;done=done||o.selected})},
          querySelectorAll:function(){return this.rows||[]},querySelector:function(q){return q==='b'?this.name:this.tick&&this.tick.checked?this.tick:null}};
        var document={at:null,createElement:function(t){return new Node(t)},querySelectorAll:function(q){return q==='select[data-find]'?selects:lists}},selects=[],lists=[];
        function option(v,t){var o=new Node('option');o.value0=v;o.text=t;o.selected=false;return o}
        function menu(names,empty,many){var form=new Node('form'),s=new Node('select');form.appendChild(s);s.multiple=!!many;if(empty)s.appendChild(option('',empty));names.forEach(function(n,i){s.appendChild(option('id'+i,n))});if(!many)s.kids[0].selected=true;selects.push(s);return s}
        function run(){(0,eval)(SCRIPT)}
        function type(s,t){var f=s.parentNode.kids[0];f.value0=t;f.on.input();return {shown:s.kids.map(function(o){return o.text}),value:s.value,note:s.parentNode.kids[1].hidden?null:s.parentNode.kids[1].textContent,invalid:s.invalid||''}}
        function pick(s,v){s.value=v;s.on.change()}
        var films=['Amélie (20)','Star Wars (16)','Star Trek (15)','Die Straße (9)'];for(var i=0;i<30;i++)films.push('Film '+i);
    """

    private fun asserted(script: String, expected: String) {
        val out = node("var SCRIPT=${JsonPrimitive(MenuFind.SCRIPT.removePrefix("<script>").removeSuffix("</script>"))};\n$dom\n$script")
        assertEquals(out, Json.parseToJsonElement(expected.trimIndent()), runCatching { Json.parseToJsonElement(out) }.getOrElse { throw AssertionError(out) })
    }

    @Test fun aSourceIsFoundByAWordOfItsName() = asserted(
        """var s=menu(films);run();var out=[s.size,s.parentNode.kids[0].attr['aria-label'],s.value,type(s,'amelie'),type(s,'star'),type(s,'strasse').value];
           pick(s,'id3');out.push(type(s,'').value,type(s,'stra').value,type(s,'zzz'),type(s,'').shown.length,s.value);console.log(JSON.stringify(out))""",
        """[8, "Find among 34 playlists", "id0", {"shown": ["Amélie (20)"], "value": "id0", "note": "1 of 34", "invalid": ""},
            {"shown": ["Star Wars (16)", "Star Trek (15)"], "value": "id1", "note": "2 of 34", "invalid": ""}, "id3",
            "id3", "id3", {"shown": [], "value": "", "note": "No playlist has these words.", "invalid": "No playlist has these words."}, 34, "id3"]""",
    )

    /** "A new playlist" stays in sight, and comes back when the search is emptied: nobody chose another one. */
    @Test fun aDestinationKeepsItsNewPlaylist() = asserted(
        """var s=menu(films,'A new playlist');run();var out=[s.value,type(s,'trek'),type(s,'zzz'),type(s,'').value];console.log(JSON.stringify(out))""",
        """["", {"shown": ["A new playlist", "Star Trek (15)"], "value": "id2", "note": "1 of 34", "invalid": ""},
            {"shown": ["A new playlist"], "value": "", "note": "No playlist has these words.", "invalid": ""}, ""]""",
    )

    /** Where several may be chosen, the chosen ones stay chosen and in sight. */
    @Test fun whatIsChosenAmongSeveralStays() = asserted(
        """var s=menu(films,null,true);run();s.kids[1].selected=s.kids[3].selected=true;var a=type(s,'amelie').shown;type(s,'');console.log(JSON.stringify([a,s.kids.filter(function(o){return o.selected}).map(function(o){return o.text}),s.kids.length]))""",
        """[["Amélie (20)", "Star Wars (16)", "Die Straße (9)"], ["Star Wars (16)", "Die Straße (9)"], 34]""",
    )

    @Test fun aShortMenuStaysAsItIs() = asserted(
        """var s=menu(films.slice(0,19));run();console.log(JSON.stringify([s.parentNode.kids.length,s.size===undefined]))""", "[1, true]",
    )

    /** A page's list: the rows go, but not a ticked one, which will be copied. Enter in the field sends nothing. */
    @Test fun theRowsOfAPageAreFoundToo() = asserted(
        """var d=new Node('div');d.rows=films.map(function(n){var r=new Node('div');r.name={textContent:n};r.tick={checked:false};return r});d.rows[1].tick.checked=true;d.appendChild(d.rows[0]);lists.push(d);run();
           var f=d.kids[0],stopped=false;f.value0='AMÉLIE';f.on.input();f.on.keydown({key:'Enter',preventDefault:function(){stopped=true}});
           console.log(JSON.stringify([d.rows.filter(function(r){return r.style.display!=='none'}).map(function(r){return r.name.textContent}),d.kids[1].textContent,stopped]))""",
        """[["Amélie (20)", "Star Wars (16)"], "1 of 34", true]""",
    )
}
