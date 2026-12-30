package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * One tool on the Tools page: its address, its name, one short line (the tile's) and the longer
 * description (the tile's tooltip; the tool's own page says it in full), and its icon ([ToolIcons]).
 * [findOnly]: it opens from another tool's page, and here only the box finds it.
 */
internal class Tool(val href: String, val name: String, val line: String, val about: String, val icon: String, val findOnly: Boolean = false)

/**
 * The Tools page's icons: line icons on a 24 grid, one stroke width, in currentColor (no emoji, no
 * fills), drawn here so the page needs no image.
 */
internal object ToolIcons {
    private val PATHS = mapOf(
        "playlists" to """<path d="M4 6h10M4 11h10M4 16h6"/><circle cx="16.5" cy="17.5" r="2.5"/><path d="M19 17.5V5l2 1.5"/>""",
        "export" to """<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>""",
        "link" to """<path d="M10 14a4 4 0 0 0 5.66 0l3-3a4 4 0 0 0-5.66-5.66l-1 1"/><path d="M14 10a4 4 0 0 0-5.66 0l-3 3a4 4 0 0 0 5.66 5.66l1-1"/>""",
        "file" to """<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5M9 13h6M9 17h4"/>""",
        "notfound" to """<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4M9 9l4 4M13 9l-4 4"/>""",
        "server" to """<rect x="3" y="4" width="18" height="7" rx="2"/><rect x="3" y="13" width="18" height="7" rx="2"/><path d="M7 7.5h.01M7 16.5h.01M13 16.5h4"/>""",
        "phone" to """<rect x="7" y="2.5" width="10" height="19" rx="2"/><path d="M11 18h2"/>""",
        "disc" to """<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="2.5"/><path d="M7.5 8.5a6 6 0 0 1 3-2.2"/>""",
        "crate" to """<rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="12" cy="12" r="4"/><path d="M12 12h.01"/>""",
        "ticket" to """<path d="M3 7h18v3a2 2 0 0 0 0 4v3H3v-3a2 2 0 0 0 0-4z"/><path d="M14 8v1.5M14 11.25v1.5M14 14.5V16"/>""",
        "pin" to """<path d="M12 21s-6-5.33-6-10a6 6 0 0 1 12 0c0 4.67-6 10-6 10z"/><circle cx="12" cy="11" r="2"/>""",
        "book" to """<path d="M5 4.5A1.5 1.5 0 0 1 6.5 3H19v15H6.5A1.5 1.5 0 0 0 5 19.5z"/><path d="M5 19.5A1.5 1.5 0 0 0 6.5 21H19M9 7h6"/>""",
        "setlist" to """<path d="M9 6h11M9 12h11M9 18h11M4 6h.01M4 12h.01M4 18h.01"/>""",
        "transfer" to """<path d="M4 8h14M14 4l4 4-4 4M20 16H6M10 12l-4 4 4 4"/>""",
        "vanished" to """<path d="M3 3l18 18"/><path d="M10.6 5.1A9.8 9.8 0 0 1 12 5c5 0 9 5 9 7a9.6 9.6 0 0 1-2.2 3.1M6.6 6.6C4.3 8 3 10.5 3 12c0 2 4 7 9 7a9.3 9.3 0 0 0 5.4-1.6"/><path d="M9.9 9.9a3 3 0 0 0 4.2 4.2"/>""",
        "timemachine" to """<path d="M4 5v4h4"/><path d="M4.6 9a8 8 0 1 1-.4 5"/><path d="M12 8v4.5l3 2"/>""",
        "chat" to """<path d="M4 5h16v11H10l-4 4v-4H4z"/><path d="M12 13V8l3 1"/><circle cx="10.7" cy="13" r="1.3"/>""",
        "rules" to """<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>""",
        "overlap" to """<circle cx="9" cy="12" r="6"/><circle cx="15" cy="12" r="6"/>""",
        "heart" to """<path d="M12 20s-7-4.35-7-10a4 4 0 0 1 7-2.65A4 4 0 0 1 19 10c0 5.65-7 10-7 10z"/>""",
        "headphones" to """<path d="M4 15v-3a8 8 0 0 1 16 0v3"/><rect x="3" y="14" width="4" height="6" rx="1.5"/><rect x="17" y="14" width="4" height="6" rx="1.5"/>""",
        "calendar" to """<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M3 10h18M8 3v4M16 3v4"/>""",
        "chart" to """<path d="M4 20h16M7 16v-5M12 16V6M17 16V9"/>""",
        "bookmark" to """<path d="M6 3h12v18l-6-4-6 4z"/>""",
        "gift" to """<rect x="3" y="8" width="18" height="4" rx="1"/><path d="M5 12v8h14v-8M12 8v12M12 8S10.5 4 8 4a2 2 0 0 0 0 4M12 8s1.5-4 4-4a2 2 0 0 1 0 4"/>""",
        "poster" to """<rect x="4" y="3" width="16" height="18" rx="2"/><circle cx="10" cy="9" r="2"/><path d="M4 17l5-4 4 3 3-2 4 3"/>""",
        "bell" to """<path d="M6 16v-5a6 6 0 0 1 12 0v5l1.5 2h-15z"/><path d="M10 21h4"/>""",
        "wave" to """<path d="M4 10v4M8 6v12M12 3v18M16 8v8M20 11v2"/>""",
        "sparkle" to """<path d="M11 3c.6 4.2 2.8 6.4 7 7-4.2.6-6.4 2.8-7 7-.6-4.2-2.8-6.4-7-7 4.2-.6 6.4-2.8 7-7z"/><path d="M19 15v5M16.5 17.5h5"/>""",
        "flame" to """<path d="M12 21c-3.9 0-7-2.8-7-6.5 0-3.5 3-5.5 3.5-9 2 1.2 3 3 3 4.5 1-.8 1.6-2 1.6-3.5 2.6 1.8 4.9 5 4.9 8 0 3.7-2.6 6.5-6 6.5z"/>""",
        "wand" to """<path d="M4 20L16 8M14 6l4 4M19 3v3M17.5 4.5h3M11 3v2M10 4h2M20 11v2M19 12h2"/>""",
        "scan" to """<path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2M7 12h10"/>""",
        "copy" to """<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2"/>""",
        "dedupe" to """<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2M11 14h6"/>""",
        "robot" to """<rect x="4" y="8" width="16" height="11" rx="2"/><path d="M12 8V4M9 15.5h6M2 12v3M22 12v3"/><circle cx="12" cy="3.5" r="1"/><path d="M9 12v.01M15 12v.01"/>""",
        "mute" to """<path d="M4 9v6h4l5 4V5L8 9z"/><path d="M17 9l4 6M21 9l-4 6"/>""",
        "tag" to """<path d="M3 12V4a1 1 0 0 1 1-1h8l9 9-9 9z"/><circle cx="7.5" cy="7.5" r="1.5"/>""",
        "synced" to """<path d="M4 6h16M4 11h9M4 16h6"/><circle cx="17" cy="16" r="4"/><path d="M17 14v2l1.2 1.2"/>""",
        "mic" to """<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>""",
        "users" to """<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20a6.5 6.5 0 0 1 13 0M16 4.5a3.5 3.5 0 0 1 0 7M18 14.2a6.5 6.5 0 0 1 3.5 5.8"/>""",
        "code" to """<path d="M8 7l-5 5 5 5M16 7l5 5-5 5M14 4l-4 16"/>""",
        "shield" to """<path d="M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z"/><path d="M9 12l2 2 4-4"/>""",
        "search" to """<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>""",
        "person" to """<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>""",
        "cut" to """<circle cx="6" cy="6" r="3"/><circle cx="6" cy="18" r="3"/><path d="M8.1 8.1L20 20M8.1 15.9L20 4"/>""",
    )

    fun svg(name: String, cls: String = "ti"): String =
        """<svg class="$cls" aria-hidden="true" focusable="false" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round">${PATHS[name] ?: PATHS.getValue("sparkle")}</svg>"""
}

/** The tools pinned at the top, in this order, when they are there. */
private val MOST_USED = listOf("/playlists", "/tools/export", "/tools/notfound", "/tools/wanted", "/tools/hopback")

/**
 * GET /tools: a filter box, the most used tools, then each group as a grid of small tiles (an icon,
 * the name, one line) folding away with its heading (remembered per browser). Without scripts every
 * tool shows and the box is not there.
 */
internal fun Web.toolsIndex(r: Web.Req) {
    val body = StringBuilder(notice(r))
    body.append(interruptedCards())
    env.startNote?.let { body.append("""<div class="card" role="status"><p>${h(it)}</p></div>""") }
    body.append(halfMadeCards())

    val groups = toolGroups()
    // The most used go to the top, once.
    val all = groups.values.flatten()
    val pinned = MOST_USED.mapNotNull { href -> all.firstOrNull { it.href == href } }
    groups.values.forEach { it.removeAll(pinned) }

    body.append(toolsPage(pinned, groups.filterValues { it.isNotEmpty() }))
    send(r.ex, 200, page(tx("tab_tools"), body.toString(), wide = true))
}

/** Every tool of these pages, by its group. */
private fun Web.toolGroups(): LinkedHashMap<String, MutableList<Tool>> {
    val groups = linkedMapOf<String, MutableList<Tool>>()
    fun group(name: String) = groups.getOrPut(name) { mutableListOf() }

    group(tx("web_move")).apply {
        add(Tool("/playlists", tx("web_playlists_and_transfer"), tx("web_browse_edit_and_copy_between"),
            tx("web_see_a_services_playlists_and_their"), "playlists"))
        add(Tool("/tools/export", tx("tools_export_title"), tx("web_csv_m3u_xspf_jspf_and_more"),
            (if (Features.v2) tx("web_any_playlist_of_a_connected_service") else tx("web_any_playlist_of_a_connected_service_2")), "export"))
        if (env.may(Permissions.API)) add(Tool("/tools/telegram", env.text("chat_label"), env.text("chat_line"), env.text("chat_about"), "chat"))
        add(Tool("/tools/rules", env.text("rules_label"), env.text("rules_line"), env.text("rules_about"), "rules"))
        add(Tool(SongFinderServer.PATH, env.text("finder_label"), env.text("finder_line"), env.text("finder_about"), "search"))
        add(Tool("/tools/addlink", tx("web_add_a_song_from_a_link"), tx("web_paste_any_music_link_into_one"),
            tx("web_a_songs_link_from_any_music"), "link"))
        add(Tool("/connectors/csv", tx("files_title"), tx("web_upload_a_playlist_file_or_download"),
            tx("web_upload_a_playlist_file_to_sync"), "file"))
        add(Tool("/tools/songs", env.text("songs_text_title"), env.text("songs_text_row"), env.text("songs_text_intro"), "search"))
        if (NewPipeWeb.here) add(Tool(NewPipeWeb.PAGE, env.text("newpipe_title"), env.text("newpipe_row"), env.text("newpipe_intro"), "export", findOnly = true))
        add(Tool("/tools/notfound", tx("web_songs_not_found"), tx("web_what_syncs_could_not_find_to"),
            tx("web_the_songs_your_syncs_could_not"), "notfound"))
        add(Tool("/tools/wanted", tx("web_lidarr_page_title"), tx("web_playlist_tracks_your_own_server"),
            tx("web_the_tracks_of_your_playlists_that"), "server"))
        if (env.store.data.jobs.any { it.oneOff }) add(Tool("/tools/transfers", tx("recent_transfers_title"), tx("web_playlists_sent_once_and_the_songs"),
            tx("web_the_playlists_sent_once_to_a"), "transfer"))
        add(Tool("/tools/shared", tx("shared_title"), tx("web_join_a_playlist_shared_with_friends"),
            tx("web_join_a_playlist_shared_with_friends_2"), "users"))
    }
    group(tx("tab_discover")).apply {
        addAll(v2DiscoverTools())
        plexTool()?.let(::add)
        if (Features.v2) add(Tool("/tools/releases", tx("releases_label"), tx("web_new_albums_and_singles_of_a"),
            tx("web_the_new_albums_eps_and_singles"), "sparkle"))
        add(Tool("/tools/roast", tx("web_roast_my_playlist"), tx("web_your_own_ai_teases_one_of"),
            tx("web_your_own_ai_teases_one_of_2"), "flame"))
        add(Tool("/tools/ai", tx("ai_title"), tx("web_a_playlist_from_artists_you_like"),
            tx("web_from_artists_you_like_with_no"), "wand"))
    }
    group(tx("web_records_concerts")).apply {
        if (Features.v2) add(Tool("/tools/records", tx("web_records_and_merch"), tx("discover_records_desc"),
            tx("web_the_cds_vinyl_and_cassettes_of"), "disc"))
        add(Tool("/tools/myrecords", tx("discover_myrecords_title"), tx("web_your_discogs_collection_and"),
            tx("web_your_discogs_collection_with_what"), "crate"))
        if (Features.v2) add(Tool("/tools/concerts", tx("alerts_chip_concerts"), tx("web_upcoming_concerts_of_a_playlists"),
            tx("web_the_upcoming_concerts_of_a"), "ticket"))
        add(Tool("/tools/venues", tx("venues_tab"), tx("web_follow_your_clubs_and_halls_see"),
            tx("web_follow_the_clubs_and_halls_you"), "pin"))
        add(Tool("/tools/diary", tx("web_concert_diary"), tx("web_the_concerts_you_went_to_as"),
            tx("web_the_concerts_you_went_to_from"), "book"))
        if (Features.v2) add(Tool("/tools/setlists", tx("discover_setlists_title"), tx("web_latest_setlists_of_a_playlists"),
            tx("web_the_latest_setlists_of_a_playlists"), "setlist"))
    }
    group(tx("web_stats")).apply {
        add(Tool("/tools/lifetime", tx("web_all_time_stats"), tx("web_your_whole_listening_history_added"),
            tx("web_your_services_export_of_your"), "calendar"))
        add(Tool("/tools/stats", tx("stats_hero_link"), tx("web_tracks_your_syncs_moved_time_saved"),
            tx("web_what_your_syncs_did_tracks_moved"), "chart"))
        add(Tool("/tools/statistics", env.text("web_stats_title"), env.text("web_stats_tool_line"), env.text("web_stats_tool_about"), "chart"))
        add(Tool("/tools/compat", tx("web_compatibility"), tx("web_your_playlist_and_a_friends_side"),
            tx("web_your_playlist_and_a_friends_side_2"), "heart"))
        add(Tool("/tools/overlap", tx("web_two_subscriptions"), tx("web_overlap_and_cost_of_two_services"),
            tx("web_how_much_of_your_music_on"), "overlap"))
        add(Tool("/tools/listened", tx("listened_title"), tx("web_scrobble_what_you_played_offline"),
            tx("web_an_album_a_playlist_or_a"), "headphones"))
    }
    group(tx("tools_section_clean")).apply {
        add(Tool("/tools/scan", tx("web_library_scan"), tx("web_songs_in_several_playlists_liked"),
            tx("web_the_songs_that_are_in_more"), "scan"))
        add(Tool("/tools/twins", tx("web_playlist_twins"), tx("web_merge_the_copies_of_one_playlist"),
            tx("web_the_copies_of_one_playlist_on"), "copy"))
        add(Tool("/tools/dedupe", tx("web_duplicates"), tx("web_remove_the_tracks_a_playlist_has"),
            tx("web_the_tracks_a_playlist_has_more"), "dedupe"))
        add(Tool("/tools/unplayable", tx("tools_unplayable_title"), tx("web_replace_the_tracks_a_service_no"),
            tx("web_the_tracks_a_service_still_lists_2"), "mute"))
        add(Tool("/tools/aisongs", tx("ai_songs_title"), tx("ai_songs_row"), tx("ai_songs_note"), "robot"))
        add(Tool("/tools/mbtags", tx("tools_mbtags_title"), tx("web_your_servers_songs_without"),
            tx("web_the_songs_on_your_navidrome"), "tag"))
        add(Tool("/tools/vanished", tx("discover_vanished_title"), tx("web_songs_that_left_your_playlists_and"),
            tx("web_the_songs_that_left_your_playlists"), "vanished"))
        addAll(v2MatchesTools())
        addAll(v2CleanUpTools())
        if (edition == Html.Edition.SERVER && env.may(Permissions.ADMIN)) add(Tool("/tools/lyrics", tx("web_task_lyrics"), tx("web_lyrics_saved_next_to_your_servers"),
            tx("web_lyrics_for_the_music_files_of"), "mic"))
    }
    group(tx("web_backup_automation")).apply {
        add(Tool("/tools/backup", tx("backup_title"), tx("web_set_up_and_playlists_in_a"),
            tx("web_your_set_up_syncs_settings_chosen"), "shield"))
        add(Tool("/tools/timemachine", env.text("time_machine_title"), env.text("time_machine_line"), env.text("time_machine_about"), "timemachine"))
        add(Tool(PlaylistNews.PATH, env.text("notices_title"), env.text("notices_row"), env.text("notices_none"), "bell"))
        // On an iPhone nobody outside the app can call it, or send it anything.
        if (Auth.appRedirect == null) add(Tool("/tools/api", tx("web_api_and_webhook"), tx("web_start_syncs_from_scripts_hear_when"),
            tx("web_let_home_assistant_n8n_or_a"), "code"))
        if (Auth.appRedirect == null) add(Tool("/tools/devicelogs", tx("web_device_logs"), tx("web_logs_your_trackhop_app_sent_to"),
            tx("web_the_logs_your_trackhop_app_sent"), "phone"))
    }
    return groups
}

/**
 * GET /discover: the app's Discover tab, a place of its own on a phone's bar ([PhoneLook]). The same tools the
 * Tools page has, those the app keeps there and in its order; nothing is only here.
 */
internal fun Web.discoverPage(r: Web.Req) {
    val all = toolGroups().values.flatten()
    val here = PhoneLook.DISCOVER.mapNotNull { href -> all.firstOrNull { it.href == href } }
    send(r.ex, 200, page(tx("tab_discover"), notice(r) + """<p class="muted">${th("web_play_with_your_music_and_share")}</p>""" + PhoneLook.discover(here) { env.text(it) }, wide = true))
}

private fun tile(t: Tool) =
    """<li${if (t.findOnly) " data-find hidden" else ""}><a class="card tool" href="${h(t.href)}" title="${h(t.about)}">${ToolIcons.svg(t.icon)}<span class="tn">${h(t.name)}</span><span class="td">${h(t.line)}</span></a></li>"""

private fun tiles(list: List<Tool>) = list.joinToString("", """<ul class="tools">""", "</ul>") { tile(it) }

private fun slug(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

internal fun toolsPage(pinned: List<Tool>, groups: Map<String, List<Tool>>): String = buildString {
    append("""<div class="tools-find" hidden>${ToolIcons.svg("search", "ti-q")}<label for="tool-q" class="sr">${th("web_find_a_tool")}</label>""")
    append("""<input type="search" id="tool-q" placeholder="${th("web_find_a_tool")}" autocomplete="off" aria-controls="tool-list"></div>""")
    append("""<div id="tool-list">""")
    if (pinned.isNotEmpty()) append("""<section class="tools-pin" aria-labelledby="tg-pinned"><h2 id="tg-pinned">${th("web_most_used")}</h2>${tiles(pinned)}</section>""")
    for ((name, list) in groups) {
        val id = slug(name)
        // A heading with a button in it (not a summary): the button says whether its group is open
        // (aria-expanded). Without scripts every group stays open and the buttons do nothing.
        append("""<section class="tgroup" data-g="$id" aria-labelledby="tg-$id"><h2 id="tg-$id"><button type="button" class="tg-btn" aria-expanded="true" aria-controls="tgl-$id">""")
        append("""${h(name)} <span class="count">${list.count { !it.findOnly }}<span class="sr"> ${th("web_tools")}</span></span></button></h2><div class="tg-list" id="tgl-$id">${tiles(list)}</div></section>""")
    }
    append("""<p class="muted" id="tool-none" role="status" hidden>${th("web_no_tool_matches")}</p></div>""")
    append(TOOLS_SCRIPT)
}

/**
 * The filter as you type, and each group's folding remembered in this browser (nothing if storage is
 * off). While a filter is typed every group with a match shows open; clearing it puts back how they were.
 */
private const val TOOLS_SCRIPT = """<script>(function(){var q=document.getElementById('tool-q'),L=document.getElementById('tool-list');if(!q||!L)return;q.parentNode.hidden=false;L.className+=' js';
var K='trackhop.tools.closed',closed=[],gs=[].slice.call(L.querySelectorAll('.tgroup')),was=null;
function b(g){return g.querySelector('.tg-btn')}
function isOpen(g){return b(g).getAttribute('aria-expanded')==='true'}
function setOpen(g,o){b(g).setAttribute('aria-expanded',o?'true':'false');document.getElementById(b(g).getAttribute('aria-controls')).hidden=!o}
function save(){var c=gs.filter(function(x){return !isOpen(x)}).map(function(x){return x.getAttribute('data-g')});try{localStorage.setItem(K,JSON.stringify(c))}catch(e){}}
try{closed=JSON.parse(localStorage.getItem(K)||'[]');if(!Array.isArray(closed))closed=[]}catch(e){closed=[]}
gs.forEach(function(g){if(closed.indexOf(g.getAttribute('data-g'))>=0)setOpen(g,false);
b(g).addEventListener('click',function(){setOpen(g,!isOpen(g));if(was){var i=gs.indexOf(g);was[i]=isOpen(g)}else save()})});
q.addEventListener('input',function(){var t=q.value.trim().toLowerCase(),n=0;
if(t&&!was){was=gs.map(isOpen);gs.forEach(function(g){setOpen(g,true)})}
[].forEach.call(L.querySelectorAll('li'),function(li){var a=li.firstChild,hit=!t||(a.textContent+' '+a.title).toLowerCase().indexOf(t)>=0;li.hidden=!hit||!t&&li.hasAttribute('data-find');if(hit)n++});
[].forEach.call(L.querySelectorAll('.tgroup,.tools-pin'),function(s){var v=s.querySelectorAll('li:not([hidden])').length,c=s.querySelector('.count');s.hidden=!v;if(c)c.firstChild.nodeValue=v});
if(!t&&was){var w=was;was=null;gs.forEach(function(g,i){setOpen(g,w[i])});save()}
document.getElementById('tool-none').hidden=n>0})})()</script>"""
