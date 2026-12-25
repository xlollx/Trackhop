package com.xlollx.songport.flows

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.util.Collections

/**
 * A music site that does not exist, answered inside the browser ([com.xlollx.songport.diy.DiyBrowser.site]): a sign-in, a page with the user's playlists, a page
 * for each of them that asks for its songs fifty at a time, as if the user scrolled. Its API wants the header its own pages send.
 */
class MusicaBlu {
    class Playlist(val id: String, val name: String, val songs: Int, /** How many the site says there are. */ val says: Int = songs)

    val playlists = mutableListOf(Playlist("pl-1001", "Summer 2026", 120), Playlist("pl-1002", "Rainy days", 7), Playlist("pl-1003", "Running", 34), Playlist("pl-1004", "Dinner", 12))
    /** False: the site no longer takes the sign-in. */
    @Volatile var takesSignIn = true
    /** Two lists of names on the playlists' page, and nothing that says which is the user's. */
    @Volatile var twoLists = false
    /** The user's playlists are asked for beside the songs of the one opened, as in a side bar. */
    @Volatile var sideBar = false
    /** The playlists' page also asks a device at home, then tries to go there. */
    @Volatile var triesHome = false
    /** Paths asked, in order, pages and API alike. */
    val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    /** Requests to any other site: there must be none. */
    val elsewhere: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val apiCalls get() = asked.toList().filter { it.startsWith("/api/") }

    fun answer(r: WebResourceRequest): WebResourceResponse {
        val u = r.url
        if (u.host != HOST) { elsewhere += u.host.orEmpty(); return text("text/plain", "", 404) }
        val path = u.path.orEmpty()
        asked += path
        if (path.startsWith("/api/")) {
            val signed = r.requestHeaders.entries.any { it.key.equals("Authorization", true) && it.value == TOKEN }
            if (!takesSignIn || !signed) return json("""{"error":"Unauthorized"}""", 401)
            val from = u.getQueryParameter("offset")?.toInt() ?: 0
            if (path == "/api/me/playlists") return json("""{"items":[${playlists.joinToString(",") { """{"id":"${it.id}","title":"${it.name}","trackCount":${it.says}}""" }}],"total":${playlists.size}}""")
            if (path == "/api/shelves") return json("""{"left":[${shelf("la", listOf("Blue Monday mix", "Old friends", "Sunday"))}],"right":[${shelf("rb", listOf("Top of the week", "New voices", "Best of jazz"))}]}""")
            val p = playlists.firstOrNull { path == "/api/playlists/${it.id}/tracks" } ?: return json("""{"error":"not found"}""", 404)
            return json("""{"tracks":[${(from until minOf(from + 50, p.songs)).joinToString(",") { song(p, it) }}],"total":${p.says}}""")
        }
        if (path == "/favicon.ico") return text("text/plain", "", 404)
        return page(
            when {
                path == "/login" -> "<form><input type=email placeholder='Email'><br><input type=password placeholder='Password'></form>"
                path == "/library" -> "<div id=l></div><script>${if (triesHome) "fetch('https://192.168.1.1/setup').catch(function(){}); setTimeout(function(){ location.href = 'https://127.0.0.1/admin'; }, 300);" else ""} ask('${if (twoLists) "/api/shelves" else "/api/me/playlists?limit=50&offset=0"}', function(d){ (d.items || d.left.concat(d.right)).forEach(function(p){ line(p.title); }); });</script>"
                path.startsWith("/playlist/") -> "<div id=l></div><script>${if (sideBar) "ask('/api/me/playlists?limit=50&offset=0', function(){});" else ""} var from = 0; (function next(){ ask('/api/playlists/${path.substringAfterLast('/')}/tracks?limit=50&offset=' + from, function(d){ d.tracks.forEach(function(s){ line(s.title + ' – ' + s.artist); }); from += 50; if (d.tracks.length === 50) setTimeout(next, 150); }); })();</script>"
                else -> "<p>Welcome</p>"
            },
        )
    }

    private fun shelf(code: String, names: List<String>) = names.mapIndexed { i, n -> """{"id":"$code-90$i","title":"$n","trackCount":${20 + i}}""" }.joinToString(",")
    private fun song(p: Playlist, i: Int) = """{"id":"${p.id.takeLast(1)}${70_000 + i}","title":"${WORDS[i % WORDS.size]} ${i + 1}","artist":"${BANDS[i % BANDS.size]}","album":"${BANDS[i % BANDS.size]} live","duration":${170_000 + i * 731}}"""

    private fun json(s: String, code: Int = 200) = text("application/json", s, code)
    private fun text(type: String, s: String, code: Int = 200) =
        WebResourceResponse(type, "utf-8", code, if (code == 200) "OK" else "No", mapOf("Cache-Control" to "no-store"), s.byteInputStream())

    private fun page(body: String) = text("text/html", """
        <!doctype html><html><head><meta name=viewport content="width=device-width"><title>Musica Blu</title>
        <style>body{font-family:sans-serif;margin:0;color:#123}header{background:#1b4b8f;color:#fff;padding:16px;font-size:20px}#l div{padding:12px 16px;border-bottom:1px solid #dde}form,p{padding:16px}input{padding:10px;margin:6px 0}</style></head>
        <body><header>Musica Blu</header><script>
        function line(t){ var d = document.createElement('div'); d.textContent = t; document.getElementById('l').appendChild(d); }
        function ask(u, then){ fetch(u, {headers: {Authorization: '$TOKEN'}}).then(function(r){ return r.json(); }).then(then).catch(function(){}); }
        </script>$body</body></html>""".trimIndent())

    companion object {
        const val HOST = "www.musicablu.example"
        const val URL = "https://$HOST"
        private const val TOKEN = "Bearer blu-1"
        private val WORDS = listOf("Harbour", "Paper boats", "Late train", "Lemon tree", "Quiet street", "Second sun", "Glass", "North wind")
        private val BANDS = listOf("The Tides", "Anna Ferri", "Low Lamps", "Kite Club", "Marea")

        /** The recipe the guide makes of this site, for the tests that begin after it. */
        val RECIPE = """
            {"format":1,"name":"Musica Blu","site":{"start":"$URL/library","hosts":["$HOST"]},"session":{"cookies":true,"headers":["authorization"]},
             "read":{"playlists":{"request":{"method":"GET","url":"$URL/api/me/playlists?limit=50&offset={offset}"},"list":"${'$'}.items","fields":{"id":"id","name":"title","count":"trackCount"},"paging":{"kind":"offset","size":50,"total":"${'$'}.total"}},
                     "tracks":{"request":{"method":"GET","url":"$URL/api/playlists/{playlist.id}/tracks?limit=50&offset={offset}"},"list":"${'$'}.tracks","fields":{"id":"id","title":"title","artists":"artist","album":"album","durationMs":"duration"},"paging":{"kind":"offset","size":50,"total":"${'$'}.total"}}}}""".trimIndent()
    }
}
