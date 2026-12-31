package com.xlollx.songport.server

/**
 * What a token or an assistant may do, in a few plain parts ("scopes"): reading is always allowed,
 * the rest is given part by part. An API token (Tools › API) and each assistant signed in with OAuth
 * have their own set; every set holds [READ]. A set with every part, and the command line's own
 * key, may do everything, as before scopes existed.
 *
 * Checked where everything passes: the API ([refusal], for the token and for an assistant's own key
 * alike), and the MCP tools ([allowsTool]) only to list and refuse early. Every MCP tool and every
 * API call is in one of the two maps below; a call in neither is refused to any set short of
 * everything, and [FULL] marks those that need everything on purpose (sign-ins, configuration,
 * updates, reset, the assistants' own access).
 */
internal object Scopes {
    const val READ = "read"
    const val SYNCS_RUN = "syncs.run"
    const val SYNCS_MANAGE = "syncs.manage"
    const val PLAYLISTS = "playlists.write"
    const val SETTINGS = "settings"
    /** Not a scope: the calls only a set with every scope may make. */
    const val FULL = "*"

    /** Every scope, in order, with what it allows in plain words. */
    val ALL: List<Pair<String, String>> get() = listOf(
        READ to tx("web_see_your_syncs_runs_services"),
        SYNCS_RUN to tx("web_run_stop_pause_and_resume_syncs"),
        SYNCS_MANAGE to tx("web_make_change_move_turn_on_or"),
        PLAYLISTS to tx("web_make_playlists_add_and_remove"),
        SETTINGS to tx("web_change_settings_and_notifications"),
    )
    val NAMES: List<String> = ALL.map { it.first }
    val EVERYTHING: Set<String> = NAMES.toSet()

    /** The consent page's and the token form's ready choices. */
    val PRESETS: List<Triple<String, String, Set<String>>> get() = listOf(
        Triple("read", tx("web_read_only"), setOf(READ)),
        Triple("run", tx("web_run_syncs"), setOf(READ, SYNCS_RUN)),
        Triple("all", tx("diag_range_all"), EVERYTHING),
    )

    fun describe(scope: String): String = ALL.firstOrNull { it.first == scope }?.second ?: scope

    /** The known scopes in [text] (split by spaces or commas; "all" or "*" is every one), always with [READ]; unknown words are left out. */
    fun parse(text: String?): Set<String> {
        val words = text.orEmpty().split(' ', ',', '+').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (words.any { it == "all" || it == FULL || it == "everything" }) return EVERYTHING
        return NAMES.filter { it in words }.toSet() + READ
    }

    /** [scopes] as the API and the token endpoint write them: in order, split by spaces. */
    fun format(scopes: Set<String>): String = NAMES.filter { it in scopes }.joinToString(" ")

    /** Null (no set: the command line's key) or every scope: no limit at all. */
    fun full(granted: Set<String>?): Boolean = granted == null || granted.containsAll(EVERYTHING)

    // ------------------------------------------------------------------ the MCP tools

    /** Every MCP tool and the scope it needs. */
    val TOOLS: Map<String, String> = mapOf(
        // Reading, and looking things up (some of these are POST calls that change nothing).
        "status" to READ, "list_syncs" to READ, "get_sync" to READ, "preview_sync" to READ, "list_runs" to READ, "get_run" to READ, "get_review" to READ,
        "list_services" to READ, "list_playlists" to READ, "get_playlist_tracks" to READ, "search_tracks" to READ, "convert_tracks" to READ,
        "find_duplicates" to READ, "find_untagged_songs" to READ, "find_new_releases" to READ, "list_missing_on_server" to READ,
        "find_concerts" to READ, "find_setlists" to READ, "find_records" to READ, "export_playlist" to READ, "list_files" to READ,
        "get_file_patterns" to READ, "try_file_patterns" to READ, "get_stats" to READ, "get_sync_statistics" to READ, "get_settings" to READ,
        "list_notification_channels" to READ, "get_crowded_syncs" to READ, "get_diagnostics" to READ, "list_tasks" to READ, "get_task" to READ,
        "get_hopback" to READ, "list_left_out_of_hopback" to READ, "get_playlist_poster" to READ, "list_followed_artists" to READ, "find_songs_without_lyrics" to READ,
        "list_to_fix" to READ, "export_saved_matches" to READ, "list_schedules" to READ, "list_sync_profiles" to READ, "test_service" to READ, "scan_library" to READ, "find_ai_made_songs" to READ, "find_songs_lost_with_files" to READ, "how_much_of_my_music_is_there" to READ, "what_is_playing" to READ,
        "vanished_songs" to READ, "list_playlist_versions" to READ, "list_playlist_news" to READ, "compare_playlist_version" to READ, "list_playlist_rules" to READ, "list_music_chats" to READ, "preview_playlist_rules" to READ, "list_own_services" to READ, "playlist_link" to READ, "open_link_on" to READ, "wishlist_link" to READ, "list_playlist_recipes" to READ, "where_is_song" to READ, "list_watched_playlists" to READ, "list_kept_folders" to READ, "show_profile" to READ,
        // Running syncs and what their runs leave to decide.
        "run_sync" to SYNCS_RUN, "stop_multi_sync" to SYNCS_RUN, "run_syncs_by_tag" to SYNCS_RUN, "run_all_syncs" to SYNCS_RUN, "stop_sync" to SYNCS_RUN, "stop_all_syncs" to SYNCS_RUN, "pause_sync" to SYNCS_RUN,
        "pause_multi_sync" to SYNCS_RUN, "resume_multi_sync" to SYNCS_RUN, "pause_all_syncs" to SYNCS_RUN, "resume_all_syncs" to SYNCS_RUN,
        "resume_sync" to SYNCS_RUN, "review_tracks" to SYNCS_RUN, "fix_songs" to SYNCS_RUN,
        // The syncs themselves, and the File playlists they read.
        "save_playlist_rules" to SYNCS_MANAGE, "make_playlist_from_recipe" to SYNCS_MANAGE, "open_playlist_link" to SYNCS_MANAGE, "merge_playlists" to SYNCS_MANAGE, "create_sync" to SYNCS_MANAGE, "save_sync_profile" to SYNCS_MANAGE, "delete_sync_profile" to SYNCS_MANAGE, "apply_sync_profile" to SYNCS_MANAGE, "edit_sync" to SYNCS_MANAGE, "delete_sync" to SYNCS_MANAGE, "delete_multi_sync" to SYNCS_MANAGE, "move_sync" to SYNCS_MANAGE,
        "keep_folder_in_sync" to SYNCS_MANAGE, "follow_profile" to SYNCS_MANAGE, "answer_folder_playlists" to SYNCS_MANAGE, "stop_keeping_folder" to SYNCS_MANAGE,
        "set_sync_enabled" to SYNCS_MANAGE, "set_sync_continues" to SYNCS_MANAGE, "spread_syncs" to SYNCS_MANAGE, "delete_files" to SYNCS_MANAGE, "set_file_patterns" to SYNCS_MANAGE,
        // Playlists on the services.
        "restore_playlist_version" to PLAYLISTS, "answer_playlist_news" to PLAYLISTS, "playlist_updates" to PLAYLISTS, "create_playlist" to PLAYLISTS, "add_tracks" to PLAYLISTS, "remove_tracks" to PLAYLISTS, "remove_duplicates" to PLAYLISTS, "remove_song_from_playlist" to PLAYLISTS, "add_song_where_missing" to PLAYLISTS, "watch_playlist" to PLAYLISTS, "stop_watching_playlist" to PLAYLISTS,
        "backup_playlists" to PLAYLISTS, "add_song_from_link" to PLAYLISTS, "put_back_songs_lost_with_files" to PLAYLISTS, "add_playing_song" to PLAYLISTS,
        // Settings and the rest.
        "change_setting" to SETTINGS, "set_music_chat" to SETTINGS, "test_notification" to SETTINGS, "follow_artist" to SETTINGS, "unfollow_artist" to SETTINGS,
        "check_followed_artists" to SETTINGS, "send_missing_to_lidarr" to SETTINGS, "rescan_my_server" to SYNCS_RUN, "prepare_issue" to SETTINGS, "make_hopback" to SETTINGS, "leave_out_of_hopback" to SETTINGS, "put_back_in_hopback" to SETTINGS, "save_hopback_playlist" to PLAYLISTS,
    )

    /** True when [granted] (null: everything) may call [tool]. */
    fun allowsTool(granted: Set<String>?, tool: String): Boolean {
        if (full(granted)) return true
        val needed = TOOLS[tool] ?: return false
        return needed in granted!!
    }

    // ------------------------------------------------------------------ the API

    /**
     * Every API call that is not a GET (a GET is [READ]) and the scope it needs. "{}" stands for any
     * one part of the path. A call missing here needs every scope.
     */
    val ROUTES: Map<String, String> = mapOf(
        // Look-ups sent as POST: they change nothing.
        "POST /convert" to READ, "POST /files/try" to READ, "POST /services/{}/test" to READ, "POST /tools/compatibility" to READ,
        "POST /rules/preview" to READ, "POST /tools/overlap" to READ, "POST /tracks/open" to READ, "POST /tools/roast" to READ, "POST /tools/songs" to READ, "POST /tools/chat" to READ, "POST /tools/nolyrics/lookup" to READ, "POST /syncs/spread" to READ, "POST /where/refresh" to READ,
        "POST /services/{}/ai-songs" to READ, "POST /services/{}/ai-songs/stop" to READ, "POST /services/{}/coverage" to READ, "POST /services/{}/coverage/stop" to READ, "POST /services/{}/moved" to READ, "POST /services/{}/moved/stop" to READ,
        // syncs.run
        "POST /syncs/run" to SYNCS_RUN, "POST /syncs/run-all" to SYNCS_RUN, "POST /syncs/stop-all" to SYNCS_RUN, "POST /syncs/pause-all" to SYNCS_RUN, "POST /syncs/resume-all" to SYNCS_RUN, "POST /syncs/{}/run" to SYNCS_RUN, "POST /syncs/{}/stop" to SYNCS_RUN,
        "POST /syncs/{}/pause" to SYNCS_RUN, "POST /syncs/{}/resume" to SYNCS_RUN, "POST /syncs/{}/decisions" to SYNCS_RUN, "POST /runs/{}/review" to SYNCS_RUN,
        "POST /multi/{}/run" to SYNCS_RUN, "POST /multi/{}/stop" to SYNCS_RUN, "POST /multi/{}/pause" to SYNCS_RUN, "POST /multi/{}/resume" to SYNCS_RUN, "POST /tofix" to SYNCS_RUN,
        // syncs.manage
        "POST /rules/merge" to SYNCS_MANAGE, "POST /rules/likes" to SYNCS_MANAGE, "POST /rules" to SYNCS_MANAGE, "PATCH /rules/{}" to SYNCS_MANAGE, "DELETE /rules/{}" to SYNCS_MANAGE,
        "POST /syncs" to SYNCS_MANAGE, "PATCH /syncs/{}" to SYNCS_MANAGE, "DELETE /syncs/{}" to SYNCS_MANAGE, "POST /syncs/bulk" to SYNCS_MANAGE,
        "POST /syncs/{}/enable" to SYNCS_MANAGE, "POST /syncs/{}/disable" to SYNCS_MANAGE, "POST /syncs/{}/move" to SYNCS_MANAGE,
        "POST /labels" to SYNCS_MANAGE, "PATCH /labels/{}" to SYNCS_MANAGE, "DELETE /labels/{}" to SYNCS_MANAGE,
        "POST /profiles" to SYNCS_MANAGE, "PATCH /profiles/{}" to SYNCS_MANAGE, "DELETE /profiles/{}" to SYNCS_MANAGE, "POST /profiles/{}/apply" to SYNCS_MANAGE,
        "POST /schedules" to SYNCS_MANAGE, "PATCH /schedules/{}" to SYNCS_MANAGE, "DELETE /schedules/{}" to SYNCS_MANAGE,
        "POST /multi" to SYNCS_MANAGE, "DELETE /multi/{}" to SYNCS_MANAGE, "POST /multi/{}/targets" to SYNCS_MANAGE,
        "PATCH /multi/{}/targets/{}" to SYNCS_MANAGE, "DELETE /multi/{}/targets/{}" to SYNCS_MANAGE,
        "POST /services/radio" to SYNCS_MANAGE, "POST /services/shazam" to SYNCS_MANAGE,
        "POST /files/{}" to SYNCS_MANAGE, "PUT /files/{}" to SYNCS_MANAGE, "DELETE /files/{}" to SYNCS_MANAGE, "POST /files/{}/undo" to SYNCS_MANAGE, "PUT /files/settings" to SYNCS_MANAGE,
        "POST /links" to SYNCS_MANAGE, "POST /files/text" to SYNCS_MANAGE, "POST /files/songs" to SYNCS_MANAGE, "POST /files/chat" to SYNCS_MANAGE, "POST /tools/newpipe" to SYNCS_MANAGE, "POST /files/zip" to SYNCS_MANAGE, "POST /wanted/file-playlist" to SYNCS_MANAGE,
        // playlists.write
        "POST /services/{}/playlists" to PLAYLISTS, "PATCH /services/{}/playlists/{}" to PLAYLISTS, "DELETE /services/{}/playlists/{}" to PLAYLISTS,
        "POST /services/{}/playlists/{}/tracks" to PLAYLISTS, "DELETE /services/{}/playlists/{}/tracks" to PLAYLISTS,
        "POST /services/{}/playlists/{}/tracks/remove" to PLAYLISTS, "POST /services/{}/playlists/{}/duplicates/remove" to PLAYLISTS,
        "POST /services/{}/playlists/{}/new" to PLAYLISTS, "PUT /services/{}/playlists/{}/cover" to PLAYLISTS, "POST /services/{}/twins" to PLAYLISTS,
        "POST /services/{}/playlists/{}/updates" to PLAYLISTS, "DELETE /services/{}/playlists/{}/updates" to PLAYLISTS,
        "POST /services/{}/ai-songs/remove" to PLAYLISTS, "POST /services/{}/ai-songs/undo" to PLAYLISTS, "POST /services/{}/moved/copy" to PLAYLISTS, "POST /services/{}/moved/apply" to PLAYLISTS,
        "POST /backup" to PLAYLISTS, "POST /tracks/link" to PLAYLISTS, "POST /playing/add" to PLAYLISTS, "POST /transfers" to PLAYLISTS, "DELETE /transfers/{}" to PLAYLISTS, "POST /hopback/{}/playlist" to PLAYLISTS,
        "POST /copies/{}/restore" to PLAYLISTS, "PATCH /copies" to PLAYLISTS, "DELETE /copies/{}" to PLAYLISTS,
        "POST /where/remove" to PLAYLISTS, "POST /where/add" to PLAYLISTS, "POST /watched" to PLAYLISTS, "POST /watched/look" to PLAYLISTS, "DELETE /watched/{}/{}" to PLAYLISTS,
        "POST /folders" to SYNCS_MANAGE, "POST /folders/look" to SYNCS_MANAGE, "POST /folders/{}/answer" to SYNCS_MANAGE, "DELETE /folders/{}" to SYNCS_MANAGE,
        "PATCH /timemachine" to PLAYLISTS, "DELETE /timemachine/{}/{}" to PLAYLISTS, "POST /timemachine/{}/{}/{}/restore" to PLAYLISTS,
        "POST /plex/{}/playlists/{}/copy" to PLAYLISTS, "POST /tools/ai/extend" to PLAYLISTS, "POST /listens" to PLAYLISTS,
        "POST /tools/unplayable/weekly/run" to PLAYLISTS, "POST /playlist-notices/seen" to PLAYLISTS, "POST /playlist-notices/{}/answer" to PLAYLISTS, "DELETE /playlist-notices/{}" to PLAYLISTS,
        // settings
        "POST /chats" to SETTINGS, "POST /chats/find" to SETTINGS, "PATCH /chats/{}" to SETTINGS, "DELETE /chats/{}" to SETTINGS, "DELETE /chats/{}/songs/{}" to SETTINGS,
        "PATCH /settings" to SETTINGS, "POST /settings/descriptionSignature/remove" to SETTINGS, "DELETE /settings/playHistory/copies" to SETTINGS, "POST /blocklist" to SETTINGS, "DELETE /blocklist/{}" to SETTINGS, "POST /ai-songs/not-ai" to SETTINGS,
        "POST /notifications" to SETTINGS, "PATCH /notifications/{}" to SETTINGS, "DELETE /notifications/{}" to SETTINGS, "POST /notifications/{}/test" to SETTINGS,
        "POST /notifications/history/read" to SETTINGS, "DELETE /notifications/history" to SETTINGS, "PUT /webhook" to SETTINGS, "DELETE /webhook" to SETTINGS,
        "POST /followed" to SETTINGS, "PATCH /followed" to SETTINGS, "PATCH /followed/{}" to SETTINGS, "DELETE /followed/{}" to SETTINGS, "POST /followed/check" to SETTINGS,
        "POST /venues" to SETTINGS, "POST /diary" to SETTINGS, "DELETE /diary" to SETTINGS, "DELETE /venues/{}" to SETTINGS, "POST /wanted/lidarr/send" to SETTINGS, "POST /wanted/lidarr/test" to SETTINGS,
        "POST /wanted/got" to SETTINGS, "POST /wanted/rescan" to SYNCS_RUN, "POST /wanted/import" to SETTINGS, "POST /report" to SETTINGS, "POST /hopback" to SETTINGS, "POST /hopback/left-out" to SETTINGS, "DELETE /hopback/left-out/{}" to SETTINGS,
        "PUT /tools/lifetime" to SETTINGS, "DELETE /tools/lifetime" to SETTINGS, "POST /lyrics" to SETTINGS, "POST /tools/nolyrics/save" to SETTINGS,
        "PATCH /tools/unplayable/weekly" to SETTINGS, "POST /records/mine" to SETTINGS, "POST /records/mine/bought" to SETTINGS, "POST /records/mine/remove" to SETTINGS,
        "POST /device-logs" to SETTINGS, "DELETE /device-logs/{}" to SETTINGS,
        // Only with every scope: sign-ins and services, configuration, reset, updates, shared playlists' mailboxes, locks, the assistants' own access.
        "DELETE /services/{}" to FULL, "POST /services/{}/reconnect" to FULL, "POST /services/{}/signin" to FULL, "POST /services/{}/channels" to FULL, "PUT /services/{}/address" to FULL,
        "PUT /services/{}/headers" to FULL, "POST /plex/{}/signin" to FULL, "POST /plex/{}/signin/{}" to FULL, "PUT /services/{}/profile" to FULL, "DELETE /matches" to FULL,
        "PUT /diy/draft" to FULL, "POST /diy/draft" to FULL, "DELETE /diy/draft" to FULL, "POST /diy/{}/allow" to FULL, "PUT /diy/{}/sign-in" to FULL,
        "DELETE /diy/{}/sign-in" to FULL, "DELETE /diy/{}" to FULL,
        "POST /config" to FULL, "POST /config/encrypted" to FULL, "POST /reset" to FULL,
        "POST /updates/check" to FULL, "POST /updates/now" to FULL, "PUT /updates/updater" to FULL, "DELETE /updates/updater" to FULL,
        "POST /groups" to FULL, "DELETE /groups/{}" to FULL, "POST /groups/{}/key" to FULL, "POST /groups/{}/items" to FULL,
        "POST /services/{}/playlists/{}/follow" to FULL, "DELETE /services/{}/playlists/{}/follow" to FULL,
        "POST /shared" to FULL, "GET /shared/{}" to FULL, "PUT /shared/{}/chat" to FULL, "DELETE /shared/{}" to FULL, "POST /locks" to FULL, "PUT /locks/{}" to FULL, "DELETE /locks/{}" to FULL,
        "POST /plugins/find" to FULL, "POST /plugins/address" to FULL, "POST /plugins/install" to FULL, "POST /plugins/refresh" to FULL, "POST /plugins/{}" to FULL, "DELETE /plugins/{}" to FULL,
        "POST /community/draft" to FULL, "POST /community/send" to FULL, "DELETE /community/{}" to FULL,
        "PATCH /token" to FULL, "PATCH /oauth/grants/{}" to FULL, "DELETE /oauth/grants/{}" to FULL, "DELETE /oauth/grants" to FULL,
    )

    private val patterns: List<Triple<String, List<String>, String>> = ROUTES.map { (k, v) ->
        Triple(k.substringBefore(' '), k.substringAfter(' ').trim('/').split('/'), v)
    }

    /** The scope the API call [method] [rest] (the path after /api/v1) needs: [READ] for a GET (but two), [FULL] for one not in [ROUTES]. */
    fun forRoute(method: String, rest: List<String>, query: Map<String, String> = emptyMap()): String {
        val m = method.uppercase()
        // A report's answer is asked of the database, with the report's key. Where there are no reports it is an address like any other.
        if ((m == "GET" || m == "HEAD") && rest.size == 2 && rest[0] == "community" && com.xlollx.songport.community.Community.offered) return FULL
        // The link that lets people follow a playlist holds its key: it reads what comes later too, long after the token is gone.
        if ((m == "GET" || m == "HEAD") && rest.size == 5 && rest[4] == "link" && query["follow"] != null) return FULL
        if (m == "GET" || m == "HEAD") return READ
        // Crowded syncs: looked at freely, new times saved only with syncs.manage.
        if (m == "POST" && rest == listOf("syncs", "spread") && query["apply"] == "true") return SYNCS_MANAGE
        return patterns.firstOrNull { (pm, parts, _) ->
            pm == m && parts.size == rest.size && parts.indices.all { parts[it] == "{}" || parts[it] == rest[it] }
        }?.third ?: FULL
    }

    /** Null when [granted] may make the call; otherwise why not, for the 403. */
    fun refusal(granted: Set<String>?, method: String, rest: List<String>, query: Map<String, String> = emptyMap()): String? {
        if (full(granted)) return null
        val needed = forRoute(method, rest, query)
        if (needed in granted!!) return null
        return if (needed == FULL) "Not allowed with this token or assistant: this needs full access (every permission). Change what it may do on Trackhop's page, Tools › API."
        else "Not allowed with this token or assistant: this needs the \"$needed\" permission (${describe(needed).lowercase().removeSuffix(".")}). Change what it may do on Trackhop's page, Tools › API."
    }

    /** Why [tool] is refused to [granted], for the MCP answer. */
    fun toolRefusal(tool: String): String {
        val needed = TOOLS[tool]
        return if (needed == null) "Not allowed: $tool needs full access. Change what this assistant may do on Trackhop's page, Tools › API."
        else "Not allowed: $tool needs the \"$needed\" permission, which this assistant was not given. Change what it may do on Trackhop's page, Tools › API (Connected assistants)."
    }
}
