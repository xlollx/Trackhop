package com.xlollx.songport.server

/**
 * What a person may do on a server shared by several people (MultiUser.kt), set by the admin on the
 * Users page. The admin, and everyone on a server for one person, may do everything.
 */
object Permissions {
    /** Manages the users, as the admin does. */
    const val ADMIN = "admin"
    /** The unofficial connectors (cookies pasted from a browser, public links read as the sites do). */
    const val UNOFFICIAL = "unofficial"
    /** Radio syncs: the server listens to a station for hours, with its bandwidth. */
    const val RADIO = "radio"
    /** Folders on the server: backups copied to one. */
    const val FOLDERS = "folders"
    /** The API, its webhook, the notifications (they call other servers) and the command line. */
    const val API = "api"

    /** In the order the Users page lists them: the key, its name and what it allows. */
    val ALL get() = listOf(
        Triple(ADMIN, "Co-admin", tx("web_adds_and_removes_people_sets_their")),
        Triple(UNOFFICIAL, tx("web_unofficial_connectors"), tx("web_youtube_music_spotify_deezer_and")),
        Triple(RADIO, tx("web_radio_syncs"), tx("web_the_server_listens_to_a_station")),
        Triple(FOLDERS, tx("web_folders_on_the_server"), tx("web_backups_copied_to_a_folder_of")),
        Triple(API, tx("web_api_and_command_line"), tx("web_a_token_for_scripts_and_home")),
    )

    /** What a person added without choosing gets: everything but managing the others. */
    val DEFAULT: Set<String> = setOf(UNOFFICIAL, RADIO, FOLDERS, API)

    fun parse(s: String?): Set<String> = s.orEmpty().split(',').map { it.trim() }.filter { k -> ALL.any { it.first == k } }.toSet()
    fun format(p: Set<String>): String = ALL.map { it.first }.filter { it in p }.joinToString(",")
}
