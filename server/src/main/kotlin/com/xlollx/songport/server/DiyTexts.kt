package com.xlollx.songport.server

import java.util.IllegalFormatException

/**
 * The words of the do-it-yourself connector's pages (DiyWeb.kt): the app's (names diy_*, in every language it has). Those only a computer
 * needs are here, in English like the rest of these pages, beside the English of what a set of texts lacks.
 */
private val DIY_TEXTS = mapOf(
    "diy_cant_find" to "Can't find your service? Add it yourself",
    "diy_cant_find_desc" to "From the website where you listen to it. Experimental.",
    "diy_missing_title" to "A service that's missing",
    "diy_missing_desc" to "Show Trackhop the website where you listen to your music, and read your playlists from it.",
    "diy_address_note" to "Experimental. It works with many sites, not with all of them. Trackhop uses your sign-in on this site only and sends nothing to anybody.",
    "diy_address_terms" to "Many services do not allow automatic use: you do it with your own account, at your own risk.",
    "diy_known" to "Trackhop already has %1\$s: connect it from here.",
    "diy_known_connect" to "Connect %1\$s",
    "diy_too_many" to "You already have %1\$d services of your own. Remove one first.",
    "diy_unreadable" to "This site signs every request, or sends its data in a form Trackhop cannot read yet. It is not your fault.",
    "diy_choose_playlists" to "I found two lists. Which one has your playlists?",
    "diy_choose_songs" to "I found two lists. Which one is your playlist?",
    "diy_confirm_playlists" to "Are these your playlists?",
    "diy_confirm_songs" to "Is this the playlist you opened?",
    "diy_choose_this" to "This one",
    "diy_neither" to "Neither of them",
    "diy_reading" to "Reading the playlist again from the start…",
    "diy_err_empty" to "This playlist has no songs. Open one that has some.",
    "diy_err_connection" to "The site did not answer. Check the connection, then try again.",
    "diy_err_not_again" to "I found your songs, but the site did not give them to me a second time. A later sync could not read them either.",
    "diy_err_too_long" to "This playlist is longer than Trackhop reads from such a service. Open a shorter one.",
    "diy_err_paused" to "Enough requests to this site for now. Wait a while, then try again.",
    "diy_try_again" to "Try again",
    "diy_songs_title" to "Are these your songs?",
    "diy_site_counts" to "The site says there are %1\$d.",
    "diy_site_counts_nothing" to "The site does not say how many there are: check that none is missing.",
    "diy_col_title" to "Title",
    "diy_col_artist" to "Artist",
    "diy_col_album" to "Album",
    "diy_col_length" to "Length",
    "diy_columns_hint" to "A column with the wrong name? Tap the name to change it.",
    "diy_column_is" to "This is:",
    "diy_songs_yes" to "Yes, these are mine",
    "diy_songs_no" to "No, show another list",
    "diy_count_wrong" to "I read %1\$d songs, the site says there are %2\$d. Until the two match, no song is removed anywhere else without asking you.",
    "diy_count_fine" to "It's fine like this",
    "diy_name_title" to "Give it a name",
    "diy_name_field" to "Name",
    "diy_name_wrong" to "Only letters, numbers and single spaces.",
    "diy_name_note" to "For now Trackhop reads your playlists from %1\$s: you can use it as a source. It writes nothing on %1\$s.",
    "diy_add" to "Add to my services",
    "diy_own_services" to "Made by you",
    "diy_made_by_you" to "made by you · experimental",
    "diy_state_ready" to "ready",
    "diy_state_received" to "waiting for your OK",
    "diy_state_sign_in" to "needs you to sign in",
    "diy_state_check" to "its site asks for you",
    "diy_state_changed" to "its site has changed",
    "diy_state_failing" to "its site is not answering well",
    "diy_state_newer" to "needs a newer Trackhop",
    "diy_state_damaged" to "cannot be read",
    "diy_text_sign_in" to "%1\$s needs you to sign in again. Its syncs are stopped, nothing was removed.",
    "diy_text_changed" to "%1\$s has changed its site: I can no longer read it. Its syncs are stopped, nothing was removed.",
    "diy_text_damaged" to "What Trackhop knew about %1\$s cannot be read any more. Remove it and add it again.",
    "diy_paused" to "%1\$s is not answering properly right now. Nothing was changed. Try again in an hour.",
    "diy_newer" to "Update Trackhop to use %1\$s: a newer version made it.",
    "diy_note" to "You added this service yourself, from what its site showed Trackhop. It is only read, and may stop working when the site changes.",
    "diy_teach" to "Teach it again (2 minutes)",
    "diy_remove_title" to "Remove %1\$s?",
    "diy_allow" to "Allow",
    "diy_received_text" to "%1\$s came with a file. Nothing is sent until you allow it. Check first where it goes and what it asks.",
    "diy_received_hosts" to "It goes to these sites only:",
    "diy_received_calls" to "It asks them for:",
    "diy_received_sign_in" to "It uses your sign-in on these sites, and only reads.",
    "diy_ask_playlists" to "the list of your playlists",
    "diy_ask_songs" to "the songs of a playlist",
    "diy_ask_liked" to "the songs you like",
    "diy_ask_details" to "the titles and artists of those songs",
    // A computer's own.
    "diy_server_intro" to "On a computer it takes one more step. With an Android phone it is easier.",
    "diy_server_privacy" to "It is read on this computer and is not kept. It holds your sign-in to the site: send it to nobody.",
    "diy_server_privacy_docker" to "It is read by this Trackhop server and is not kept. It holds your sign-in to the site: send it to nobody.",
    "diy_server_step_1" to "Open the site where you listen to your music, and sign in.",
    "diy_server_step_2" to "Press F12 and choose the Network tab. Then reload the page.",
    "diy_server_step_3" to "Open the page with your playlists. Then open one playlist of yours and scroll to its end.",
    "diy_server_step_4" to "In the Network tab, save everything as a HAR file.",
    "diy_server_firefox" to "Firefox: right-click any line of the list, then “Save All As HAR”.",
    "diy_server_chrome" to "Chrome and Edge leave your sign-in out of the file unless you ask for it: in the settings of the developer tools (F1), under Network, turn on “Allow to generate HAR with sensitive data”. Then hold down the download button of the Network tab and choose “Export HAR (with sensitive data)”.",
    "diy_server_delete" to "Delete the file from your computer when you are done.",
    "diy_server_file" to "The HAR file (up to 50 MB)",
    "diy_server_read" to "Read the file",
    "diy_server_not_har" to "This is not a HAR file, or it was cut short. Save it again from the Network tab.",
    "diy_server_too_large" to "This file is larger than 50 MB. Clear the list of the Network tab, reload the page of your playlists, open one playlist, and save again.",
    "diy_server_cut" to "The upload stopped before the end. Try again.",
    "diy_server_no_file" to "Choose the HAR file first.",
    "diy_server_no_service" to "This service is no longer here.",
    "diy_server_no_cookies" to "No cookies of this site in what you pasted.",
    "diy_server_allow_first" to "This service came with a file: allow it first.",
    "diy_server_no_sign_in" to "This file does not hold your sign-in: the browser left it out. Save it with sensitive data, or paste the site's cookies.",
    "diy_server_no_playlists" to "I did not recognise a list of playlists in this file. Start recording before you open the page with your playlists, scroll it, then open one playlist.",
    "diy_server_no_songs" to "I did not recognise the songs of a playlist in this file. While the browser records, open one of your playlists and scroll to its end.",
    "diy_server_no_other" to "There is no other list in this file. Open one of your playlists, scroll to its end, and save the file again.",
    "diy_server_not_yours" to "The playlist in this file is not among your playlists on this site. Open one of yours, and save the file again.",
    "diy_server_err_sign_in" to "The site did not accept this sign-in. Sign in again in your browser, then save a new file or paste the site's cookies.",
    "diy_server_err_check" to "The site wants to check that you are a person. Answer on its page in your browser, then save the file again.",
    "diy_server_check" to "%1\$s wants to check that you are a person. Open its site in your browser and answer there. Then try again here, or give Trackhop a new file.",
    "diy_server_new_file" to "Upload a new file",
    "diy_server_paste" to "Paste the cookies",
    "diy_server_paste_hint" to "The Cookie line of a request to the site, a cookies.txt file, or the JSON of a cookie extension.",
    "diy_server_paste_headers" to "This site also uses a sign-in that is not a cookie: if the cookies are not enough, upload a new file.",
    "diy_server_use" to "Use these cookies",
    "diy_server_remove_text" to "Its sign-in here is deleted. The syncs that read from it stay and stop, and your playlists are not touched.",
    "diy_server_sign_out" to "Sign out",
    "diy_server_sync" to "New sync from it",
    "diy_server_start_over" to "Start over",
    "diy_server_asks" to "Where it goes and what it asks",
    "diy_server_sent" to "Exactly what is sent",
)

/** The plurals of the same: one, more. */
private val DIY_PLURALS = mapOf(
    "diy_n_playlists" to ("%d playlist" to "%d playlists"),
    "diy_n_songs" to ("%d song" to "%d songs"),
    "diy_songs_in" to ("%1\$d song in “%2\$s”." to "%1\$d songs in “%2\$s”."),
    "diy_not_readable" to (
        "%d song came without a title or a code and was left out. No song is removed anywhere else without asking you." to
            "%d songs came without a title or a code and were left out. No song is removed anywhere else without asking you."
        ),
)

private fun filled(format: String, args: Array<out Any>) =
    if (args.isEmpty()) format else try { String.format(format, *args) } catch (_: IllegalFormatException) { format }

internal fun Web.diyText(name: String, vararg args: Any): String =
    if (env.hasText(name)) env.text(name, *args) else filled(DIY_TEXTS[name] ?: env.text(name), args)

internal fun Web.diyCount(name: String, n: Int, vararg args: Any): String =
    env.plural(name, n, *args).takeIf { it != name } ?: DIY_PLURALS.getValue(name).let { (one, more) -> filled(if (n == 1) one else more, args) }
