package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * The pages on a phone wear the app's look and move about as it does: the title large at the top left with the
 * round buttons beside it (or the way back and the title in a bar, on the inner pages), the app's five places in
 * a floating bar at the bottom, "New sync" floating over the list, a form's buttons pinned at the foot. On a phone on its side the places stand on a
 * rail at the left, as the app's. Everything here is plain links and a style sheet: the two small scripts at the
 * end only take the bar away while someone types and make "New sync" round while the page scrolls.
 *
 * A wider window (Desktop, a computer's browser) sees none of it: what is only for phones has the class "ph" and
 * is not displayed, what a phone does without has "wd", and every rule is inside [PHONE]. Measures and colours
 * are the app's (ui/ThemeChrome.kt, ui/Common.kt, ui/ThemeStyles.kt).
 */
internal object PhoneLook {
    /** A phone upright (the app's compact width: under 600). */
    private const val UPRIGHT = "(max-width:599px)"
    /** A phone on its side: low, touched, and no wider than the largest iPhone. */
    private const val SIDE = "(min-width:600px) and (max-width:960px) and (max-height:480px) and (pointer:coarse)"
    internal const val PHONE = "$UPRIGHT,$SIDE"

    /** Material's icons, the ones the app shows in these places. */
    private val ICONS = mapOf(
        "sync" to "M12 4V1L8 5l4 4V6c3.31 0 6 2.69 6 6 0 1.01-.25 1.97-.7 2.8l1.46 1.46C19.54 15.03 20 13.57 20 12c0-4.42-3.58-8-8-8zm0 14c-3.31 0-6-2.69-6-6 0-1.01.25-1.97.7-2.8L5.24 7.74C4.46 8.97 4 10.43 4 12c0 4.42 3.58 8 8 8v3l4-4-4-4v3z",
        "account" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 3c1.66 0 3 1.34 3 3s-1.34 3-3 3-3-1.34-3-3 1.34-3 3-3zm0 14.2c-2.5 0-4.71-1.28-6-3.22.03-1.99 4-3.08 6-3.08 1.99 0 5.97 1.09 6 3.08-1.29 1.94-3.5 3.22-6 3.22z",
        "discover" to "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z",
        "tools" to "M22.7 19l-9.1-9.1c.9-2.3.4-5-1.5-6.9-2-2-5-2.4-7.4-1.3L9 6 6 9 1.6 4.7C.4 7.1.9 10.1 2.9 12.1c1.9 1.9 4.6 2.4 6.9 1.5l9.1 9.1c.4.4 1 .4 1.4 0l2.3-2.3c.5-.4.5-1.1.1-1.4z",
        "settings" to "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z",
        "bell" to "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z",
        "cup" to "M20 3H4v10c0 2.21 1.79 4 4 4h6c2.21 0 4-1.79 4-4v-3h2c1.11 0 2-.9 2-2V5c0-1.11-.89-2-2-2zm0 5h-2V5h2v3zM2 21h18v-2H2v2z",
        "history" to "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z",
        "list" to "M15 6H3v2h12V6zm0 4H3v2h12v-2zM3 16h8v-2H3v2zM17 6v8.18c-.31-.11-.65-.18-1-.18-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3V8h3V6h-5z",
        "search" to "M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
        "select" to "M22 7h-9v2h9V7zm0 8h-9v2h9v-2zM5.54 11L2 7.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 11zm0 8L2 15.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 19z",
        "lock" to "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z",
        "hub" to "M12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM12 1.5a2.5 2.5 0 0 0-.75 4.88V8.6h1.5V6.38A2.5 2.5 0 0 0 12 1.5zM4 7.5a2.5 2.5 0 1 0 2.02 3.97l2.2.8.5-1.42-2.2-.8A2.5 2.5 0 0 0 4 7.5zm16 0a2.5 2.5 0 0 0-2.52 2.55l-2.2.8.5 1.42 2.2-.8A2.5 2.5 0 1 0 20 7.5zM9.3 14.2l-1.5 2.03a2.5 2.5 0 1 0 1.2.9l1.5-2.04-1.2-.89zm5.4 0-1.2.89 1.5 2.03a2.5 2.5 0 1 0 1.2-.89l-1.5-2.03z",
        "radio" to "M3.24 6.15C2.51 6.43 2 7.17 2 8v12c0 1.1.89 2 2 2h16c1.11 0 2-.9 2-2V8c0-1.11-.89-2-2-2H8.3l8.26-3.34L15.88 1 3.24 6.15zM7 20c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3zm13-8h-2v-2h-2v2H4V8h16v4z",
        "help" to "M11 18h2v-2h-2v2zm1-16C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm0-14c-2.21 0-4 1.79-4 4h2c0-1.1.9-2 2-2s2 .9 2 2c0 2-3 1.75-3 5h2c0-2.25 3-2.5 3-5 0-2.21-1.79-4-4-4z",
        "list-add" to "M14 10H3v2h11v-2zm0-4H3v2h11V6zm4 8v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM3 16h7v-2H3v2z",
        "listadd" to "M14 10H3v2h11v-2zm0-4H3v2h11V6zm4 8v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM3 16h7v-2H3v2z",
        "add" to "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z",
        "link" to "M3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1s-1.39 3.1-3.1 3.1h-4V17h4c2.76 0 5-2.24 5-5s-2.24-5-5-5z",
        "check" to "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z",
        "done" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z",
        "warning" to "M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z",
        "schedule" to "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z",
        "block" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM4 12c0-4.42 3.58-8 8-8 1.85 0 3.55.63 4.9 1.69L5.69 16.9C4.63 15.55 4 13.85 4 12zm8 8c-1.85 0-3.55-.63-4.9-1.69L18.31 7.1C19.37 8.45 20 10.15 20 12c0 4.42-3.58 8-8 8z",
        "eye" to "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z",
        "edit" to "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04c.39-.39.39-1.02 0-1.41l-2.34-2.34c-.39-.39-1.02-.39-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z",
        "more" to "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z",
        "play" to "M8 5v14l11-7z", "stop" to "M6 6h12v12H6z", "pause" to "M6 19h4V5H6v14zm8-14v14h4V5h-4z",
        "info" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-6h2v6zm0-8h-2V7h2v2z",
        "offline" to "M19.35 10.04C18.67 6.59 15.64 4 12 4c-1.48 0-2.85.43-4.01 1.17l1.46 1.46C10.21 6.23 11.08 6 12 6c3.04 0 5.5 2.46 5.5 5.5v.5H19c1.66 0 3 1.34 3 3 0 1.13-.64 2.11-1.56 2.62l1.45 1.45C23.16 18.16 24 16.68 24 15c0-2.64-2.05-4.78-4.65-4.96zM3 5.27l2.75 2.74C2.56 8.15 0 10.77 0 14c0 3.31 2.69 6 6 6h11.73l2 2L21 20.73 4.27 4 3 5.27zM7.73 10l8 8H6c-2.21 0-4-1.79-4-4s1.79-4 4-4h1.73z",
        "swap" to "M6.99 11L3 15l3.99 4v-3H14v-2H6.99v-3zM21 9l-3.99-4v3H10v2h7.01v3L21 9z",
        "star" to "M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z",
        "palette" to "M12 3a9 9 0 0 0 0 18c.83 0 1.5-.67 1.5-1.5 0-.39-.15-.74-.39-1.01-.23-.26-.38-.61-.38-.99 0-.83.67-1.5 1.5-1.5H16a5 5 0 0 0 5-5c0-4.42-4.03-8-9-8zm-5.5 9a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3-4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3 4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3z",
        "numbers" to "M20.5 10l.5-2h-4l1-4h-2l-1 4h-4l1-4h-2L9 8H5l-.5 2h4l-1 4h-4L3 16h4l-1 4h2l1-4h4l-1 4h2l1-4h4l.5-2h-4l1-4h4zm-7 4h-4l1-4h4l-1 4z",
        "folder" to "M20 6h-8l-2-2H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2zm0 12H4V8h16v10z",
        "bin" to "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z",
        "grid" to "M3 3v8h8V3H3zm6 6H5V5h4v4zm-6 4v8h8v-8H3zm6 6H5v-4h4v4zm4-16v8h8V3h-8zm6 6h-4V5h4v4zm-6 4v8h8v-8h-8zm6 6h-4v-4h4v4z",
        "rows" to "M19 13H5c-1.1 0-2 .9-2 2v4c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2v-4c0-1.1-.9-2-2-2zm0 6H5v-4h14v4zm0-16H5c-1.1 0-2 .9-2 2v4c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 6H5V5h14v4z",
        "bars" to "M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zM9 17H7v-7h2v7zm4 0h-2V7h2v10zm4 0h-2v-4h2v4z",
        "people" to "M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5c-1.66 0-3 1.34-3 3s1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5C6.34 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z",
    )

    fun icon(name: String): String = """<svg class="mi" aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path fill="currentColor" d="${ICONS.getValue(name)}"/></svg>"""

    private class Place(val href: String, val name: String, val icon: String)

    /** The app's five places, in its order; what the app calls Accounts is Services on these pages. */
    private val PLACES get() = listOf(
        Place("/", tx("tab_syncs"), "sync"), Place("/connectors", tx("discover_wrapped_services"), "account"), Place("/discover", tx("tab_discover"), "discover"),
        Place("/tools", tx("tab_tools"), "tools"), Place("/settings", tx("tab_settings"), "settings"),
    )

    /**
     * The tools the app keeps in Discover, in its order there (sync/DiscoverOrder), each with the id of its card in the saved
     * order; on a wide window they are among the Tools. Venues and the diary, which the app has inside Concerts, follow it.
     */
    val DISCOVER = linkedMapOf(
        "/tools/hopback" to "wrapped", "/tools/releases" to "releases", "/playlists?for=link" to "link", "/tools/concerts" to "concerts", "/tools/venues" to "venues", "/tools/diary" to "diary",
        "/tools/records" to "records", "/tools/setlists" to "setlists", "/tools/overlap" to "subs", "/tools/compat" to "compat", "/tools/roast" to "roast", "/tools/vanished" to "vanished",
        "/tools/poster" to "poster", "/tools/alerts" to "followed", "/tools/myrecords" to "myrecords", "/tools/lifetime" to "lifetime", "/tools/plex" to "sonic",
    )

    /** The place [path] (no leading slash) belongs to, or null (a page that does not exist). */
    internal fun placeOf(path: String): String? = when (path.substringBefore('/')) {
        "", "syncs", "multi", "notifications" -> "/"
        "tofix" -> "/tools"
        "playlists" -> if (path == "playlists/news") "/tools" else "/connectors"
        "connectors", "files" -> "/connectors"
        "discover" -> "/discover"
        "tools" -> if (("/" + path.split('/').take(2).joinToString("/")) in DISCOVER) "/discover" else "/tools"
        "settings", "log", "users", "account" -> if (com.xlollx.songport.plugins.PluginsSwitch.shown && path.startsWith("settings/plugins")) "/tools" else "/settings"
        else -> null
    }

    /** Where Back leads on a phone when it is not where [Html.backTo] says: the pages that are places of their own on a wide window. */
    internal fun backTo(path: String): String? {
        val place = placeOf(path)
        val wide = Html.backTo(path)
        return when {
            PLACES.any { it.href == "/$path" } -> null
            wide == "/tools" && place == "/discover" || path == "playlists/news" -> place
            wide != null -> null
            else -> place ?: "/"
        }
    }

    /** The tools the app opens over the whole screen, without its bar. */
    private val WHOLE = setOf("backup", "copies", "stats", "scan", "unplayable", "shared", "transfers", "plugins")

    /** As in the app, the bar is on the five places and stays on the pages opened inside Tools and Discover; everything else has the screen for itself. */
    internal fun hasBar(path: String): Boolean = PLACES.any { it.href == "/$path" } ||
        placeOf(path) in setOf("/tools", "/discover") && path.split('/').getOrNull(1) !in WHOLE

    /** What the <body> says of the page: one of the five places ("tab"), a page behind one ("in"), or one with nowhere to go yet ("bare"). */
    fun bodyClass(path: String, showNav: Boolean): String = when {
        !showNav -> if (path == "welcome") "bare welcome" else if (path in DoorCss.PATHS) "bare door" else "bare"
        PLACES.any { it.href == "/$path" } -> "tab" + if (path == "settings") " about" else if (path.isEmpty() || path == "connectors") " adds" else ""
        else -> if (hasBar(path)) "in bar" else "in"
    }

    private val SWITCH = Regex("""<label class="check"(><input type="checkbox"(?![^>]* (?:form=|value="(?!on")))[^>]*>)""")

    /**
     * What is on or off by itself (a box without a value of its own) has the class "sw": a switch at the end of its line
     * on a phone, as the app's. A box that picks something out of a list stays a box, as there.
     */
    fun switches(body: String): String = if ("class=\"check\"" in body) SWITCH.replace(body) { """<label class="check sw"${it.groupValues[1]}""" } else body

    /** The bar at the bottom ([hasBar]). The current place a pill with its name, the others their icon, named for a screen reader on the link itself: a name
     * written and hidden has a place of its own, beside the icon, and that is where VoiceOver put its frame. */
    fun tabs(path: String): String {
        if (!hasBar(path)) return ""
        val here = placeOf(path)
        return PLACES.joinToString("", """<nav class="tabs ph" aria-label="Trackhop">""", "</nav>") { p ->
            val on = p.href == here
            """<a href="${p.href}"${if (on) """ class="on" aria-current="${if (p.href == "/$path") "page" else "true"}"""" else ""} aria-label="${h(p.name)}">${icon(p.icon)}<span${if (p.name.length > 10) " class=\"long\"" else ""}>${h(p.name)}</span></a>"""
        }
    }

    /** The round buttons beside "Syncs", as the app's: Sync all (with [syncAll]), the bell with the number of notices not read, the cup ([support]). */
    fun homeButtons(syncAll: Boolean, running: Boolean, unread: Int, support: String): String =
        (if (syncAll) """<form method="post" action="/syncs/all"><button class="rb go${if (running) " busy" else ""}" aria-label="${if (running) th("running") else th("sync_all")}">${icon("sync")}</button></form>""" else "") +
            """<a class="rb bell" href="/notifications" aria-label="${th("bell_title")}${if (unread > 0) ", ${th("web_not_read", unread)}" else ""}">${icon("bell")}${com.xlollx.songport.notify.NotifyHistory.badge(unread, false)?.let { """<b aria-hidden="true">$it</b>""" } ?: ""}</a>""" + support

    /** On the line of the count, as the app: the magnifier that opens the search, and the way to pick several syncs ([select], its address). */
    fun homeLinks(find: Boolean, menu: String): String =
        (if (find) """<a class="ib ph" href="#find" aria-label="${th("syncs_find_hint")}">${icon("search")}</a>""" else "") +
            (if (menu.isEmpty()) "" else """<details class="mo ph lm"><summary aria-label="${th("syncs_menu")}">${icon("more")}</summary><div class="menu"><b class="t">${th("syncs_menu")}</b>$menu</div></details>""")

    /** The two tabs of the app's Saved matches, on a phone: the songs [toFix] waiting for a choice, and those saved ([saved]: the second is open). */
    fun matchTabs(toFix: Int, saved: Boolean): String {
        val first = th("to_fix_tab") + if (toFix > 0) """ <span class="n">${"%,d".format(Language.locale, toFix)}</span>""" else ""
        fun one(words: String, on: Boolean, href: String) = if (on) """<b class="on" aria-current="page">$words</b>""" else """<a href="$href">$words</a>"""
        return """<div class="ph"><nav class="nway-choice kind" aria-label="${th("saved_matches_title")}">${one(first, !saved, "/tofix")}${one(th("to_fix_tab_saved"), saved, "/tools/matches")}</nav></div>"""
    }

    /** Cancel beside a form's button, on a phone, where the wide page has none (there, Back and the menu are in sight). */
    fun cancel(href: String): String = """ <a class="button secondary ph" href="$href">${th("cancel")}</a>"""

    /** The pages the app keeps behind another one: Playlists behind the services; the log, the server's people and one's own account in Settings. */
    fun rows(path: String, account: Html.Account?): String {
        fun row(href: String, name: String, about: String, icon: String) =
            """<a href="$href">${icon(icon)}<span><b>${h(name)}</b><small>${h(about)}</small></span></a>"""
        val rows = when (path) {
            "connectors" -> listOf(row("/playlists", tx("test_playlists"), tx("web_browse_edit_and_copy_between"), "list"))
            "settings" -> listOfNotNull(
                row("/users", tx("web_users"), tx("web_who_has_an_account_on_this"), "people").takeIf { account?.admin == true },
                account?.let { row("/account", it.name, tx("web_your_account_on_this_server"), "account") },
            )
            else -> return ""
        }
        return if (rows.isEmpty()) "" else """<div class="card rows ph">${rows.joinToString("")}</div>"""
    }

    /** The Syncs page with nothing on it yet: what the app shows there. */
    fun empty(connect: Boolean, text: (String) -> String): String =
        """<div class="empty ph"><span class="ei">${icon("sync")}</span><b>${h(text("empty_syncs_title"))}</b><p>${h(text(if (connect) "empty_syncs_body" else "empty_syncs_body_connected"))}</p>${if (connect) """<a class="button" href="/connectors/add">${h(text("empty_syncs_cta_accounts"))}</a>""" else ""}</div>"""

    /** What the app says at the top of its accounts. */
    fun note(text: String): String = """<div class="note ph">${icon("lock")}<span>${h(text)}</span></div>"""

    /**
     * "New sync" on a phone: the app's button, which asks which kind in a sheet from the bottom. The sheet is this page's own
     * (":target", no script): a tap beside it, or Back, closes it. [text] gives the app's words; [radio]: whether this person may have one.
     */
    fun newSync(radio: Boolean, text: (String) -> String): String {
        fun row(href: String, name: String, about: String, icon: String) = """<a href="$href">${icon(icon)}<span><b>${h(name)}</b>${if (about.isEmpty()) "" else "<small>${h(about)}</small>"}</span></a>"""
        return """<a class="button fab ph" href="#new-sync">${th("new_sync")}</a><div class="sheet ph" id="new-sync"><a class="shade" href="#closed" aria-label="${th("alexa_close")}"></a><div class="over rows" role="dialog" aria-labelledby="new-sync-t"><h2 id="new-sync-t" class="t">${th("new_sync")}</h2>""" +
            row("/syncs/new", text("new_sync_classic"), text("new_sync_classic_desc"), "list") + row("/multi/new", text("new_sync_multi"), text("new_sync_multi_desc"), "hub") +
            (if (radio) row("/syncs/radio", tx("radio_badge_desc"), tx("web_what_a_radio_plays_as_a"), "radio") else "") + row("/syncs/shazam", tx("shazam_badge_desc"), tx("web_every_song_you_shazam_on_any"), "search") + "</div></div>"
    }

    /** The colours of the app's Discover tiles (ui/DiscoverScreen.kt). */
    private val TINTS = mapOf(
        "/tools/releases" to "#8E24AA", "/playlists?for=link" to "#1976D2", "/tools/compat" to "#C2185B", "/tools/roast" to "#D84315", "/tools/vanished" to "#607D8B", "/tools/overlap" to "#2E7D32", "/tools/poster" to "#F9A825",
        "/tools/concerts" to "#AD1457", "/tools/venues" to "#AD1457", "/tools/diary" to "#AD1457", "/tools/setlists" to "#3949AB", "/tools/records" to "#4E342E", "/tools/alerts" to "#00695C",
        "/tools/myrecords" to "#37474F", "/tools/lifetime" to "#1565C0", "/tools/plex" to "#E5A00D",
    )

    /**
     * The Discover page: Hopback's card, then the tiles two by two, as the app's tab. The app moves a tile by holding it;
     * here [moving] gives each one two buttons, and [own] says the order is the person's own, with the way back to the usual one.
     */
    fun discover(tools: List<Tool>, text: (String) -> String, moving: Boolean = false, own: Boolean = false): String {
        val hopback = tools.firstOrNull { it.href == "/tools/hopback" }
        val rest = tools.filter { it !== hopback }
        fun step(id: String, by: Int, off: Boolean) =
            """<button class="secondary" name="by" value="$by" aria-label="${h(text(if (by < 0) "discover_move_earlier" else "discover_move_later"))}"${if (off) " disabled" else ""}>${if (by < 0) "↑" else "↓"}</button>"""
        val tiles = rest.withIndex().joinToString("", """<ul class="disc">""", "</ul>") { (i, t) ->
            val id = DISCOVER[t.href].orEmpty()
            val face = """<span class="di" style="--t:${TINTS[t.href] ?: "#6B4BD8"}">${ToolIcons.svg(t.icon)}</span><b>${h(t.name)}</b>"""
            if (moving) """<li id="d-$id"><div class="card" data-id="$id">$face<form method="post" action="/discover" class="actions"><input type="hidden" name="move" value="$id">${step(id, -1, i == 0)} ${step(id, 1, i == rest.size - 1)}</form></div></li>"""
            else """<li><a class="card" href="${h(t.href)}" data-id="$id">$face<small>${h(t.line)}</small></a></li>"""
        }
        val reset = if (own) " " + Html.postButton("/discover", text("discover_order_reset"), "secondary", mapOf("reset" to "1")) else ""
        val end = """<div class="actions disc-o"><a class="button secondary" href="/discover${if (moving) "" else "?order=1"}">${h(text(if (moving) "tour_done" else "rules_order"))}</a>$reset</div>"""
        return (if (hopback == null || moving) "" else """<div class="hop"><h2 class="t">${HopbackMark.svg()}</h2><p><b>${h(text("hopback_subtitle"))}</b></p><p>${h(text("discover_wrapped_desc"))}</p><a class="button" href="${hopback.href}">${h(text("discover_wrapped_button"))}</a></div>""") + tiles + end + DRAG
    }

    /**
     * A card of Discover held and dragged to another place, as in the app: a finger holds it for a moment first, so the page still
     * scrolls; a mouse just drags. The cards move as it passes over them, and the order is saved when it is let go. The arrows do the same.
     */
    private const val DRAG = """<script>(function(){var L=document.querySelector('.disc');if(!L||!window.fetch)return;var it=null,on=false,t=0,x=0,y=0,py=0,mouse=false,done=0;
function ids(){return [].map.call(L.querySelectorAll('[data-id]'),function(c){return c.getAttribute('data-id')}).join(',')}var was=ids();
[].forEach.call(L.querySelectorAll('a'),function(a){a.draggable=false});
function lift(){on=true;it.classList.add('held');edge()}
function edge(){if(!on)return;var d=py<90?-9:py>innerHeight-130?9:0;if(d){scrollBy(0,d);over()}requestAnimationFrame(edge)}
function over(){var e=document.elementFromPoint(x,py),li=e&&e.closest&&e.closest('.disc>li');if(!li||li===it)return;var a=[].slice.call(L.children);L.insertBefore(it,a.indexOf(li)>a.indexOf(it)?li.nextSibling:li)}
function start(e,cx,cy,m){if(on||e.target.closest('button'))return;it=e.target.closest('.disc>li');if(!it)return;mouse=m;x=cx;y=py=cy;clearTimeout(t);if(!m)t=setTimeout(lift,350)}
function move(e,cx,cy){if(!it)return;if(!on){if(Math.abs(cx-x)+Math.abs(cy-y)<8)return;if(!mouse){clearTimeout(t);it=null;return}lift()}if(e.cancelable)e.preventDefault();x=cx;py=cy;over()}
function end(back){clearTimeout(t);var was_on=on,li=it;on=false;it=null;if(!was_on)return;done=Date.now();li.classList.remove('held');var now=ids();if(back){location.reload();return}if(now===was)return;
fetch(location.pathname,{method:'POST',credentials:'same-origin',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'order='+encodeURIComponent(now)}).then(function(){location.reload()},function(){location.reload()})}
L.addEventListener('touchstart',function(e){if(e.touches.length===1)start(e,e.touches[0].clientX,e.touches[0].clientY,false);else end(true)},{passive:true});
L.addEventListener('touchmove',function(e){move(e,e.touches[0].clientX,e.touches[0].clientY)},{passive:false});
L.addEventListener('touchend',function(e){if(on)e.preventDefault();end()});L.addEventListener('touchcancel',function(){end(true)});
L.addEventListener('mousedown',function(e){if(e.button===0)start(e,e.clientX,e.clientY,true)});
document.addEventListener('mousemove',function(e){if(mouse)move(e,e.clientX,e.clientY)});document.addEventListener('mouseup',function(){if(mouse)end()});
L.addEventListener('contextmenu',function(e){if(on||it&&!mouse)e.preventDefault()});
L.addEventListener('click',function(e){if(Date.now()-done<400){e.preventDefault();e.stopPropagation()}},true)})()</script>"""

    /**
     * While someone types, the bar goes (it would sit on the keyboard, over the field); it comes back a moment after,
     * so a tap on a button under it lands on the button. An iPhone moves the page up under its keyboard, bar and title
     * with it: the title goes down by as much, and stays in sight. And "New sync" is round while the list scrolls, as in the app.
     */
    const val SCRIPT = """<script>(function(){var d=document.documentElement.classList,t,touch=window.matchMedia&&matchMedia('(pointer:coarse)');
function typed(n){return n&&(n.tagName==='TEXTAREA'||n.tagName==='INPUT'&&!/^(checkbox|radio|file|button|submit|color|range|hidden|reset)$/.test(n.type))}
document.addEventListener('focusin',function(e){if(touch&&touch.matches&&typed(e.target)){clearTimeout(t);d.add('typing')}});
document.addEventListener('focusout',function(){clearTimeout(t);t=setTimeout(function(){d.remove('typing')},250)});
if(document.body.classList.contains('adds'))window.addEventListener('scroll',function(){d[window.pageYOffset>24?'add':'remove']('down')},{passive:true});
var v=window.visualViewport,b=document.querySelector('body.in .head');function stay(){b.style.top=d.contains('typing')&&v.scale<1.01&&v.offsetTop>0?v.offsetTop+'px':''}
if(v&&b){v.addEventListener('scroll',stay);v.addEventListener('resize',stay);document.addEventListener('focusout',function(){setTimeout(stay,300)})}})()</script>"""

    /** The colours the app has and the pages did not: the bell's disc, the cup's, a switch, the names of a page's parts. */
    private fun tokens(): String {
        val secs = arrayOf("sec" to "#0A6ABF|#63B3FF", "sec2" to "#0E7668|#3DD6C3", "sec3" to "#7A3FA8|#C9A0F5", "sec4" to "#B04A0C|#FF9A5C", "sec5" to "#B02A80|#F57CC6", "sec6" to "#1E7A48|#5BD18F", "good" to "#DDF5E3|#1F4D2E", "good-ink" to "#0F5132|#B9EDC6")
        val cup = arrayOf("cup" to "#FFE2A8|#4A3410", "cup-ink" to "#4A2C00|#FFDF9E")
        fun t(style: String, vararg t: Pair<String, String>) = LookCss.themed(style, "", linkedMapOf(*secs, *cup, *t))
        return t("vinyl", "disc" to "#EDE6D6|#3D2F12", "disc-ink" to "#2A1D05|#F6E2B8", "sw" to "#141416|#E9C27A", "sw-dot" to "#FFFFFF|#0A0A0B", "idle" to "#55524C|#A6A39D", "err-ink" to "#FFFFFF|#690005", "ring" to "#7E7A73|#807D78") +
            t("classic", "disc" to "#DCEBFF|#0B3A75", "disc-ink" to "#001D3D|#D6E8FF", "sw" to "#248A3D|#30D158", "sw-dot" to "#FFFFFF|#FFFFFF", "idle" to "#636366|#AEAEB2", "err-ink" to "#FFFFFF|#000000", "ring" to "#8E8E93|#8E8E93") +
            t("satin", "disc" to "#D7E3F6|#23477F", "disc-ink" to "#0B2350|#D7E3F6", "sw" to "#1F2125|#A9C5F5", "sw-dot" to "#E6E8EB|#1A1C20", "idle" to "#454A52|#AEB3BA", "err-ink" to "#FFFFFF|#601410", "ring" to "#6E747D|#8A9099") +
            t("walnut", "disc" to "#F7DCCB|#6B3410", "disc-ink" to "#3A1203|#FFDCC4", "sw" to "#A4461A|#F2A866", "sw-dot" to "#F3ECE0|#2A190C", "idle" to "#E0CDB6|#CDB9A2", "err-ink" to "#FFFFFF|#690005", "ring" to "#83756A|#8E7F70")
    }

    private const val ARROW = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z'/%3E%3C/svg%3E")"""
    private const val PLUS = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z'/%3E%3C/svg%3E")"""
    private const val CHEVRON = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z'/%3E%3C/svg%3E")"""

    private const val DOWN = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath fill='%238a867f' d='M7 10l5 5 5-5z'/%3E%3C/svg%3E")"""

    /** Upright and on its side. "§§" is the <html> of any style, as in [LookCss]. */
    private const val BOTH = """
§§ .ph{display:revert}§§ .wd{display:none}
§§{scroll-padding:76px 0 110px}
§§ body{padding-bottom:calc(104px + env(safe-area-inset-bottom))}
§§ body.adds{padding-bottom:calc(168px + env(safe-area-inset-bottom))}
§§ body.bare{padding-bottom:env(safe-area-inset-bottom)}§§ body.in{padding-bottom:calc(16px + env(safe-area-inset-bottom))}§§ body.in.bar{padding-bottom:calc(104px + env(safe-area-inset-bottom))}
§§ body:not(.bare)>.top{display:none}
§§ body.in>footer,§§ body.tab:not(.about)>footer{display:none}
§§ main{padding:0 16px 8px}
§§ .head{display:flex;align-items:center}
§§ .head h1{flex:1;min-width:0;margin:0}
§§ body.tab .head{flex-wrap:wrap;min-height:64px;padding:calc(8px + env(safe-area-inset-top)) 0 8px;margin:0 0 4px}
§§ body.tab .head h1{flex:1 0 auto;max-width:100%;font-size:var(--ttl-size);line-height:1.18}
§§ body.bare .head{padding:20px 0 12px}
§§ body.in .head{gap:4px;min-height:64px;margin:0 -16px 16px;padding:calc(8px + env(safe-area-inset-top)) 16px 8px 4px;background:var(--top-tex);color:var(--top-ink)}
§§ body.in .head h1{font-size:22px;line-height:1.27;font-weight:700;letter-spacing:-.25px}
§§ .back.ph~.back:not(.ph){display:none}
§§ .back{flex:none;display:block;position:relative;width:48px;height:48px;margin:0;padding:0;overflow:hidden;white-space:nowrap;line-height:48px;text-align:center;font-size:14px;-webkit-text-fill-color:transparent;background:none;box-shadow:none;border-radius:50%;color:inherit}
§§ .back:hover{background:none;color:inherit}
§§ .back::before{content:"";position:absolute;left:12px;top:12px;width:24px;height:24px;background:currentColor;-webkit-mask:$ARROW center/24px no-repeat;mask:$ARROW center/24px no-repeat}
§§ .back::after{display:none}
§§ .mi{flex:none;width:24px;height:24px;display:block}§§ .fold .fi .mi{display:inline-block;width:20px;height:20px}
§§ .acts{display:flex;align-items:center;flex:none;gap:8px;margin-inline-start:8px}
§§ .acts form{margin:0;display:block}
§§ .rb,§§ .acts .support>summary{position:relative;display:flex;align-items:center;justify-content:center;width:40px;height:40px;padding:0;border-radius:50%;background:var(--disc);color:var(--disc-ink);box-shadow:none}
§§ .rb::after,§§ .acts .support>summary::after{content:"";position:absolute;inset:-4px}
§§ .rb .mi,§§ .acts .mi{width:22px;height:22px}
§§ .rb.go{background:var(--btn-tex);color:var(--accent-ink)}
§§ .rb b{position:absolute;top:-4px;right:-4px;min-width:18px;height:18px;padding:0 4px;border-radius:9px;background:var(--err);color:var(--err-ink);font-size:11px;line-height:18px;text-align:center;box-shadow:0 0 0 2px var(--bg);-webkit-text-size-adjust:100%;text-size-adjust:100%}
§§ .acts .support>summary{background:var(--cup);color:var(--cup-ink)}
§§ .tabs{position:fixed;z-index:30;display:flex;background:var(--top-tex);color:var(--idle);-webkit-text-size-adjust:100%;text-size-adjust:100%}
§§ .tabs a{display:flex;align-items:center;justify-content:center;min-width:0;color:inherit;text-decoration:none;-webkit-tap-highlight-color:transparent}
§§ .tabs a.on{background:var(--nav-on);color:var(--nav-on-ink);box-shadow:var(--nav-on-sh)}
§§ .tabs a:focus-visible,§§ .rb:focus-visible,§§ .back:focus-visible,§§ summary:focus-visible,§§ .rows a:focus-visible,§§ .ib:focus-visible{outline:3px solid var(--link);outline-offset:2px}
§§.typing .tabs,§§.typing .fab{visibility:hidden}
§§ .fab{position:fixed;z-index:29;display:flex;align-items:center;gap:12px;height:56px;padding:0 20px 0 16px;border-radius:28px;font-size:14px;box-shadow:0 6px 16px rgba(0,0,0,.28)}
§§ .fab[href="/connectors/add"]{background:var(--disc);color:var(--disc-ink)}
§§ .fab::before{content:"";flex:none;width:24px;height:24px;background:currentColor;-webkit-mask:$PLUS center/24px no-repeat;mask:$PLUS center/24px no-repeat}
§§ .pin{position:sticky;z-index:20;bottom:0;display:flex;flex-wrap:nowrap;gap:8px;margin:16px -16px 0;padding:10px 16px calc(10px + env(safe-area-inset-bottom));background:var(--bg)}
§§ .card .pin,§§ .card.pin{margin-bottom:-16px;border-radius:0 0 var(--card-r) var(--card-r);background:var(--surface)}
§walnut .card .pin{margin-left:-14px;margin-right:-14px}
§§ .pin>*{flex:1 1 0;min-width:0;min-height:48px;margin:0;display:flex;align-items:center;justify-content:center;text-align:center}
§§ .pin>.secondary:not(.save){order:-1;background:none;color:var(--ink);box-shadow:inset 0 0 0 1px var(--ring)}
§§ .pin>.save{background:var(--btn-tex);color:var(--accent-ink);box-shadow:var(--btn-sh)}
§§.typing .pin{position:static}
@supports selector(:has(*)){§§ .ticking:has(li input:checked)>.actions{position:sticky;z-index:20;bottom:0;margin:0 -16px;padding:10px 16px calc(92px + env(safe-area-inset-bottom));background:var(--bg)}}
§§ .bar .pin{position:static;padding-bottom:10px}
§§ .link-note{bottom:calc(92px + env(safe-area-inset-bottom));width:max-content}
§§ .dash{grid-template-columns:minmax(0,1fr)}
§§ .sel{display:none}§§ #find:not(:target):not(.on){display:none}
§§ .new-syncs{margin:0}§§ .new-syncs>.button:not(.ph){display:none}
§§ .hero{display:flex;flex-wrap:wrap;align-items:center;gap:0 12px;margin:0 0 12px;padding:0;background:none;box-shadow:none;border-radius:0;overflow:visible}
§§ .hero h2,§§ .hero form[action$="/syncs/all"]{display:none}
§§ .hero .more{display:none}
§§ .hero .muted{flex:1 1 auto;margin:8px 0;font-size:14px;font-weight:600;color:var(--ink)}
§§ .hero .actions{display:contents}
§§ .stand{flex:1 1 auto;display:flex;align-items:center;gap:8px;min-width:0;min-height:44px;margin:0;font-size:14px;color:var(--ink-3);text-decoration:none}§§ .stand b{font-weight:600;color:var(--ink)}
§§ .stand .mi{width:18px;height:18px}§§ .stand.bad .mi{color:var(--err)}§§ .stand.fix .mi{color:var(--warn,var(--link))}§§ .stand.good .mi{color:var(--good-ink)}
§§ .shown{display:flex;align-items:center;justify-content:space-between;margin:0 0 4px;font-size:14px}§§ .shown a{padding:10px 0}
§§ .ib{display:flex;align-items:center;justify-content:center;order:5;width:44px;height:44px;margin:0 -8px;color:var(--ink-2)}
§§ .stand>i{font-style:normal;margin-left:-4px}§§ .nway-choice .n{min-width:22px;padding:0 6px;box-sizing:border-box;border-radius:11px;background:var(--cup);color:var(--cup-ink);font-size:12px;line-height:22px}
§§ .hero-link{margin:0;padding:12px 0;color:var(--link)}
§§ .card.rows{padding:4px 0;margin-bottom:12px}
§§ .rows a{display:flex;align-items:center;gap:16px;min-height:56px;padding:8px 16px;color:var(--ink);text-decoration:none}
§§ .rows a>.mi{width:40px;height:40px;padding:10px;border-radius:50%;background:var(--sel-flat);color:var(--sel-ink)}
§§ .rows a>span{flex:1;min-width:0}§§ .rows b{display:block;font-weight:500;font-size:16px}§§ .rows small{display:block;font-size:13px;color:var(--ink-3)}
§§ .rows a::after{content:"";flex:none;width:24px;height:24px;background:var(--ink-3);-webkit-mask:$CHEVRON center/24px no-repeat;mask:$CHEVRON center/24px no-repeat}
§§ .chips.ph{display:flex}
§§ .card:not(.tool):not(.rows){padding:16px;margin-bottom:12px}
§§ .adds .card[id^="sync-"]::after,§§ .adds .card[id^="multi-"]::after,§§ .card.sy[id^="sync-"]::after,§§ .card.sy[id^="multi-"]::after{display:none}
§vinyl .card[id^="sync-"] .who,§vinyl .card[id^="multi-"] .who{padding-inline-end:60px}§walnut .card[id^="sync-"] .who,§walnut .card[id^="multi-"] .who{padding-inline-end:24px}
§walnut .card:not(.tool):not(.rows){padding:16px 24px}§satin .card[style*="--ja"]:not(.tool){padding-left:28px}
§§ .card[id^="sync-"] .who a,§§ .card[id^="multi-"] .who a{color:var(--ink);font-size:16px;font-weight:600}
§§ .card .who a>b{color:var(--ink)}
§§ .row>label.inline+*{flex:1 1 60%}
§§ .card[id]>div>.row>.actions:last-child{margin-inline-start:auto;justify-content:flex-end}
§§ h2{font-size:16px;line-height:1.4;margin:24px 0 10px;color:var(--sec);font-weight:600}
§§ main>h2:nth-of-type(4n+2){color:var(--sec2)}§§ main>h2:nth-of-type(4n+3){color:var(--sec3)}§§ main>h2:nth-of-type(4n){color:var(--sec4)}
§§ main>h2:not([class])::before,§§ .dash-main>h2:not([class])::before{content:"";display:inline-block;width:4px;height:16px;margin-inline-end:10px;border-radius:2px;background:currentColor;vertical-align:-2px}
§§ .finder{margin:4px 0 8px}§§ .finder input[type=search]{min-width:min(12em,100%)}
§§ .card:not(.tool)>p:first-child,§§ .card>form:first-child>p:first-child{margin-top:0}§§ .card>p:last-child{margin-bottom:0}
§§ .card>.row>div[style="flex:1"]{flex:1 1 60%!important}
§§ input:not([type]),§§ input[type=text],§§ input[type=password],§§ input[type=url],§§ input[type=search],§§ input[type=number],§§ input[type=email],§§ input[type=date],§§ input[type=month],§§ input[type=time],§§ input[type=datetime-local],§§ select{min-height:48px;max-width:100%;padding:10px 14px;border:1px solid var(--ring);border-radius:min(var(--field-r),8px);background-color:var(--surface);color:var(--ink);font:inherit;font-size:16px}
§§ .tools-find input[type=search]{padding-inline-start:42px}
§§ .tgroup{margin:0 0 24px}§§ .tgroup>h2,§§ .tsvc>h2{display:flex;align-items:center;margin:0 16px 4px;font-size:16px;color:var(--link)}§§ .tsvc>h2{margin-top:20px;color:var(--ink)}§§ .tg-about{margin:0 16px 8px;font-size:13px}
§§ .tpart{margin:32px 16px 14px;font-size:20px!important;color:var(--ink)!important}§§ .tg-svc .tg-btn{font-size:20px!important;color:var(--ink)!important}§§ .tg-svc>h2{margin-bottom:8px}
§§ .tgroup>h2.set-1{color:var(--sec3)}§§ .tgroup>h2.set-2{color:var(--sec)}§§ .tgroup>h2.set-3{color:var(--sec4)}§§ .tgroup>h2.set-4{color:var(--sec2)}§§ .tgroup>h2.set-5{color:var(--sec5)}§§ .tgroup>h2.set-6{color:var(--sec6)}
§§ .tgroup>.set-5::before,§§ .tgroup>.set-6::before{content:"";width:4px;height:18px;margin-inline-end:8px;border-radius:2px;background:currentColor}
§§ #tool-list .tg-btn{min-height:0;padding:0;border-radius:0;color:inherit;pointer-events:none}§§ #tool-list .tg-btn::before,§§ .tg-btn .count{display:none}§§ .tg-list[hidden]{display:block}
§§ body:not(.finding) .tg-disc{display:none}§§ body.finding .tsvc{display:none}
§§ .tsvc>.card{padding:14px 12px 10px;margin-bottom:24px}§§ .tsvc>.card>b,§§ .tsvc>.card>p{margin-left:4px;margin-right:4px}
§§ .tools{display:block;margin:0;padding:8px 0;background:var(--card-tex);border-radius:var(--card-r);box-shadow:var(--card-sh)}
§§ .tools .card.tool{grid-template-columns:40px minmax(0,1fr) auto 24px;column-gap:16px;min-height:56px;margin:0;padding:12px 12px 12px 16px;background:none!important;border:0;border-radius:0;box-shadow:none;transform:none}
§§ .tools .card.tool .ti{width:40px;height:40px;padding:10px;border-radius:50%;background:var(--sel-flat);color:var(--sel-ink)}
§§ .tools .card.tool .tn{grid-column:2;font-weight:500;font-size:16px}§§ .tools .card.tool .td{grid-column:2;display:block;white-space:normal;font-size:14px}
§§ .tools .card.tool::after{content:"";grid-column:4;grid-row:1/3;align-self:center;width:24px;height:24px;background:var(--ink-3);-webkit-mask:$CHEVRON center/24px no-repeat;mask:$CHEVRON center/24px no-repeat}
§§ input[type=number]{width:7em}§§ input[type=time]{min-width:8em;white-space:nowrap}
§§ textarea,§§ input[type=file]{border:1px solid var(--ring);border-radius:min(var(--field-r),8px);padding:12px 14px}
§§ select{-webkit-appearance:none;appearance:none;padding-inline-end:40px;text-overflow:ellipsis;background-image:$DOWN;background-repeat:no-repeat;background-position:right 10px center;background-size:24px}
§§ input::file-selector-button{margin-inline-end:12px;padding:8px 14px;border:0;border-radius:18px;background:var(--accent-2);color:var(--accent-2-ink);font:inherit;font-weight:600}
§§ .card>table.lines,§§ .lines tbody,§§ .lines td{display:block}§§ .lines thead{display:none}
§§ .lines tr{display:flex;flex-wrap:wrap;align-items:center;gap:2px 12px;padding:12px 0;border-top:1px solid var(--line)}§§ .lines tr:first-child{border-top:0}
§§ .lines td{padding:0;min-width:0}§§ .lines td.main{flex:1 0 100%;order:-1}§§ .lines td.main.to::before{content:"→ ";color:var(--ink-3)}§§ .lines td:empty{display:none}
§§ label>input[type=text],§§ label>input:not([type]){width:100%}
§§ .card[style*="overflow-x"]>table{min-width:640px}
§§ .card>h2:first-child{margin-top:0}§§ .nway-of>form>button{width:100%}
§§ .nway-choice{border-color:var(--ring);margin-top:12px}§§ .nway-choice>*+*{border-color:var(--ring)}
§§ .nway-choice .on{background:var(--seg,var(--sel-tex));color:var(--seg-ink,var(--sel-ink))}§§ .nway-choice.kind .on{background:var(--accent-2);color:var(--accent-2-ink)}§§ .nway-choice.kind .on::before{content:"✓"}
§§ .about .card>h3{margin-bottom:8px;color:var(--sec)}§§ .about .card>h3::before{content:"";display:inline-block;width:4px;height:16px;margin-inline-end:10px;border-radius:2px;background:currentColor;vertical-align:-2px}
§§ .hop h2{color:#fff;margin:0 0 6px}§§ .hop .button{background:#fff;color:#2a1d6b;box-shadow:none}§§ .disc .card{margin:0!important;padding:14px!important}
§§ .card>ul{list-style:none;margin:0;padding:0}§§ .card>ul>li{padding:6px 0;margin:0}
§§ a.nway-pick::after{content:"";flex:none;width:24px;height:24px;margin-inline-start:auto;background:var(--ink-3);-webkit-mask:$CHEVRON center/24px no-repeat;mask:$CHEVRON center/24px no-repeat}
§§ .chips{gap:8px}§§ .chip{min-height:36px;padding:6px 14px;font-size:14px;font-weight:500;border-radius:18px}
§§ .chips.slide{flex-wrap:nowrap;overflow-x:auto;scrollbar-width:none;margin:0 -16px 12px;padding:3px 16px}§§ .slide>.chip{flex:none;white-space:nowrap}§§ .slide>.on{order:-1}§§ .slide>:first-child{order:-2}§§ .slide .ph{display:flex;margin-inline-start:-4px}§§ .slide .mi{width:18px;height:18px}
§§ .chip:not(.on){background:none;border-color:var(--ring);box-shadow:none}
§§ .day{position:relative;margin:0 6px 8px 0!important;padding:0!important;min-height:0!important;display:inline-flex!important}
§§ .day>input[type=checkbox]{position:absolute;top:0;right:0;bottom:0;left:0;width:100%;height:100%;-webkit-appearance:none;appearance:none;margin:0;border:1px solid var(--ring);border-radius:18px;cursor:pointer}
§§ .day>input[type=checkbox]:checked{background:var(--accent-2);border-color:transparent;box-shadow:0 0 0 1px var(--ink)}
§§ .day>input[type=checkbox]:focus-visible{outline:3px solid var(--link);outline-offset:2px}
§§ .day>span{position:relative;pointer-events:none;padding:7px 14px;font-size:14px;font-weight:500;line-height:20px}
§§ .adds .card .who .ok{display:inline-block;margin-top:4px;padding:2px 10px;border-radius:12px;background:var(--good);color:var(--good-ink);font-size:13px;font-weight:600}
§§ .empty{padding:12vh 16px 24px;text-align:center}§§ .empty b{display:block;margin:16px 0 4px;font-size:20px}§§ .empty p{margin:0 0 20px;color:var(--ink-3)}
§§ .ei{display:inline-flex;align-items:center;justify-content:center;width:88px;height:88px;border-radius:50%;background:var(--disc);color:var(--disc-ink)}§§ .ei .mi{width:40px;height:40px}
§§ .note{display:flex;gap:14px;align-items:center;margin:0 0 12px;padding:14px 16px;border-radius:20px;background:var(--disc);color:var(--disc-ink);font-size:14px;line-height:1.45}
§§ main>.nway-block.out{margin-top:52px}§§ main>.nway-block.out>h3{position:absolute;top:-34px;left:0;right:0;font-size:16px;font-weight:600;color:var(--sec)}
§§ main>.nway-block.out>h3::before{content:"";display:inline-block;width:4px;height:16px;margin-inline-end:10px;border-radius:2px;background:currentColor;vertical-align:-2px}§§ main>.nway-needs>h3{color:var(--sec4)}
§§ .nway-block.edge{box-shadow:var(--card-sh)}§§ form .nway-block.edge{box-shadow:inset 4px 0 0 var(--accent),var(--card-sh)}
§§ main>.nway-block.out>.nway-row{position:relative;padding:10px 40px 10px 0;border-top:0}§§ .nway-row>.nway-more{margin:0}§§ .nway-row>.nway-more[open]{margin:8px -40px 0 0;padding-bottom:8px;border-bottom:1px solid var(--line)}
§§ .nway-row>.nway-more>summary{position:absolute;top:6px;right:-10px;width:44px;height:44px;padding:0;overflow:hidden;font-size:0;list-style:none;color:var(--ink-2)}§§ .nway-row>.nway-more>summary::-webkit-details-marker{display:none}
§§ .nway-row>.nway-more>summary::before{content:"⋮";display:block;font-size:24px;line-height:44px;text-align:center}
§§ .nway-block>.actions>.button[href$="/add"]{width:100%;padding:12px 4px;background:none;color:var(--ink);box-shadow:none;font-size:16px;font-weight:500}
§§ .card[id^="multi-"]>.actions:last-child>form{flex:1}§§ .in .card[id^="multi-"]>.actions:last-child>form>button:not(.secondary){width:100%}
§§ .sheet{display:none}§§ .sheet:target{display:block;position:fixed;z-index:59;top:0;left:0}§§ .shade{position:fixed;z-index:59;top:0;right:0;bottom:0;left:0;background:rgba(0,0,0,.5)}
§§ .over{position:fixed;z-index:60;right:0;bottom:0;left:0;max-width:640px;max-height:85vh;margin:0 auto;overflow:auto;padding:40px 0 calc(24px + env(safe-area-inset-bottom));border-radius:28px 28px 0 0;background:var(--surface)}
§§ .over::before{content:"";position:absolute;top:16px;left:50%;width:32px;height:4px;margin-left:-16px;border-radius:2px;background:var(--ink-3)}
§§ .over .t{margin:0;padding:0 16px 8px;font-size:22px;font-weight:600;color:var(--ink)}
§§ input,§§ select,§§ textarea{accent-color:var(--accent)}
§§ input[type=checkbox],§§ input[type=radio]{flex:none;width:20px;height:20px}
§§ label.sw>input[type=checkbox]{-webkit-appearance:none;appearance:none;flex:none;width:52px;height:32px;margin:0;border:2px solid var(--ring);border-radius:16px;cursor:pointer;background:radial-gradient(circle at 14px 50%,var(--ring) 0 7.5px,transparent 8.5px) var(--surface-2);background-origin:border-box;background-clip:border-box}
§§ label.sw>input[type=checkbox]:checked{border-color:transparent;background:radial-gradient(circle at 36px 50%,var(--sw-dot) 0 11.5px,transparent 12.5px) var(--sw);background-origin:border-box;background-clip:border-box}
§§ label.sw>input[type=checkbox]:disabled{opacity:.45}
§§ label.sw>input[type=checkbox]:focus-visible{outline:3px solid var(--link);outline-offset:2px}
§§ label.check{display:block;position:relative;min-height:44px;margin-top:0;margin-bottom:0;padding:10px 0 10px 32px;font-size:15px}
§§ label.check.inline{display:inline-block}
§§ li>label.check{display:inline-block!important;vertical-align:top}§§ ol>li{padding-top:2px}§§ label.check>.logo{vertical-align:middle;margin-inline-end:10px}
§§ label.check>input{position:absolute;top:12px;left:0;margin:0}
§§ label.sw{padding:11px 64px 11px 0}
§§ label.sw>input[type=checkbox]{position:absolute;top:50%;right:0;left:auto;margin-top:-16px}
§§ .support[open]>summary::before{content:"";position:fixed;z-index:59;top:0;right:0;bottom:0;left:0;background:rgba(0,0,0,.5);cursor:default}
§§ .top .support .pop,§§ .acts .support .pop,§§ footer .support .pop{position:fixed;z-index:60;top:auto;right:0;bottom:0;left:0;width:auto;max-width:640px;max-height:80vh;margin:0 auto;overflow:auto;border:0;border-radius:28px 28px 0 0;padding:36px 16px calc(24px + env(safe-area-inset-bottom))}
§§ .support .pop::before{content:"";position:absolute;top:16px;left:50%;width:32px;height:4px;margin-left:-16px;border-radius:2px;background:var(--ink-3)}
@media (prefers-reduced-motion:no-preference){§§ .busy .mi{animation:mi-turn 1.4s linear infinite}@keyframes mi-turn{to{transform:rotate(360deg)}}}
"""

    private const val UP = """
§§ .tabs{left:calc(16px + env(safe-area-inset-left));right:calc(16px + env(safe-area-inset-right));bottom:max(10px,env(safe-area-inset-bottom));height:64px;gap:2px;padding:6px;border-radius:32px;box-shadow:0 0 0 1px var(--line),0 8px 24px rgba(0,0,0,.22)}
§§ .tabs a{flex:1 1 0;height:52px;padding:0 6px;border-radius:26px}
§§ .tabs a.on{flex-grow:2.3;gap:4px;min-width:max-content}§§ .tabs a:not(.on){min-width:36px}
§§ .tabs a.on>span{max-width:calc(100vw - 236px)}@media (max-width:359px){§§ .tabs a>.long{font-size:10px}}
§§ .tabs a>span{font-size:14px;font-weight:500;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
§§ .tabs a:not(.on)>span{display:none}
§classic .tabs{background:var(--surface)}§classic .tabs a{flex:1 1 0;flex-direction:column;gap:0;padding:0 2px;border-radius:16px}§classic .tabs a.on{flex:1 1 0;gap:0;min-width:0;background:none;color:var(--accent)}
§classic .tabs a>span,§classic .tabs a:not(.on)>span{display:block;position:static;width:auto;height:auto;max-width:100%;clip:auto;font-size:11px;line-height:16px}§classic .tabs a>.long{font-size:8px}
§§ .fab{right:calc(16px + env(safe-area-inset-right));bottom:calc(max(10px,env(safe-area-inset-bottom)) + 80px)}
§§.down .fab{gap:0;width:56px;padding:0 16px;font-size:0}
@media (min-height:500px){§§ body.in .head{position:sticky;top:0;z-index:22}}
"""

    private const val ON_SIDE = """
§classic .tabs{background:var(--surface)}
§§ body{padding:0 env(safe-area-inset-right) calc(24px + env(safe-area-inset-bottom)) calc(80px + env(safe-area-inset-left))}
§§ body.adds{padding-bottom:calc(24px + env(safe-area-inset-bottom))}§§ body.bare,§§ body.in:not(.bar){padding-left:env(safe-area-inset-left)}§§ body.in{padding-bottom:calc(16px + env(safe-area-inset-bottom))}
§§ .tabs{top:0;bottom:0;left:0;width:calc(80px + env(safe-area-inset-left));padding:4px 0 4px env(safe-area-inset-left);flex-direction:column;justify-content:center;overflow-y:auto;border-right:1px solid var(--line)}
§§ body.adds .tabs{justify-content:flex-start;padding-top:72px}
§§ .tabs a{flex:0 0 auto;flex-direction:column;height:48px;margin:0 6px;border-radius:16px}
§§ .tabs a.on{min-width:0}§§ .tabs a>span,§§ .tabs a.on>span{max-width:100%;font-size:11px;line-height:14px}§§ .tabs a>span.long{font-size:8px}
§§ .fab{left:calc(12px + env(safe-area-inset-left));top:8px;z-index:31;gap:0;width:56px;padding:0 16px;font-size:0;border-radius:16px}
§§ .ticking>.actions{padding-bottom:10px!important}
§§ body.in.bar{padding-bottom:calc(24px + env(safe-area-inset-bottom))}
§§ .link-note{bottom:16px}
§§.typing .tabs{visibility:visible}
"""

    /** The Discover page is a phone's place, but opens at any width: its own look, in no media query. */
    internal const val DISCOVER_CSS = """.hop{margin:0 0 12px;padding:20px;border-radius:26px;color:#fff;background:linear-gradient(115deg,#5b3fd9,#c2185b 52%,#e0562f)}
.hop h2,.hop p{margin:0 0 6px;color:#fff}.hop p+p{margin-bottom:16px}.hop .button.button{background:#fff;color:#2a1d6b;box-shadow:none}
.disc{list-style:none;margin:0;padding:0;display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:12px}
.disc li{margin:0;display:flex;min-width:0}.disc .card{flex:1;margin:0;padding:14px;color:var(--ink);text-decoration:none;display:flex;flex-direction:column;gap:4px}
.disc .di{position:relative;width:40px;height:40px;margin-bottom:6px;border-radius:12px;overflow:hidden;display:flex;align-items:center;justify-content:center}.disc .di::before{content:"";position:absolute;top:0;right:0;bottom:0;left:0;background:var(--t);opacity:.2}
.disc .ti{position:relative;width:22px;height:22px;color:var(--ink-2)}.disc b{font-size:15px;line-height:1.3}.disc .card>form{margin-top:auto;padding-top:8px;flex-wrap:nowrap}.disc-o{justify-content:center;margin-top:16px}.disc small{font-size:13px;line-height:1.4;color:var(--ink-3)}
.disc .card{-webkit-touch-callout:none;-webkit-user-select:none;user-select:none}.disc .held{opacity:.75;transform:scale(1.04);cursor:grabbing}.disc .held .card{outline:3px solid var(--link)}
"""

    val CSS: String by lazy {
        val css = "\n/* phones */\n.ph{display:none}\n$DISCOVER_CSS${EditorCss.EVERYWHERE}${Welcome.CSS}${HowTo.CSS}${WhatsNew.CSS}\n" + "@media $PHONE{" + tokens() + BOTH + SyncCardsCss.PHONE + EditorCss.PHONE + "}\n@media $UPRIGHT{$UP}\n@media $SIDE{$ON_SIDE${SyncCardsCss.side}}\n"
        LookCss.names(css).lines().filter { it.isNotBlank() }.joinToString("\n") + "\n"
    }
}
