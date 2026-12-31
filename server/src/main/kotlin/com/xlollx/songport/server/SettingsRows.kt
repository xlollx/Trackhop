package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlayHistory
import com.xlollx.songport.sync.Signature

/**
 * Settings as the app's (ui/SettingsScreen.kt): the same sections in the same order, a row for each setting with its
 * icon, its name and what it is now. A row opens the form of that setting in place, is a link, or is a switch that
 * is saved when touched ([SCRIPT]; without scripts it has its own Save). The forms and their fields are the ones
 * this page always had. What only the server has (the home page's column, the browser, the play counts) follows the app's own rows.
 */
internal object SettingsRows {
    /** Material's pictures, those the app has on these rows. */
    private val ICONS = mapOf(
        "bookmarks" to "M15 7v12.97l-4.21-1.81-.79-.34-.79.34L5 19.97V7h10m4-6H8.99C7.89 1 7 1.9 7 3h10c1.1 0 2 .9 2 2v13l2 1V3c0-1.1-.9-2-2-2zm-4 4H5c-1.1 0-2 .9-2 2v16l7-3 7 3V7c0-1.1-.9-2-2-2z",
        "texture" to "M19.51 3.08 3.08 19.51c.09.34.27.65.51.9.25.24.56.42.9.51L20.93 4.49c-.19-.69-.73-1.23-1.42-1.41zM11.88 3 3 11.88v2.83L14.71 3h-2.83zM5 3c-1.1 0-2 .9-2 2v2l4-4H5zm14 18c.55 0 1.05-.22 1.41-.59.37-.36.59-.86.59-1.41v-2l-4 4h2zm-9.71 0h2.83L21 12.12V9.29L9.29 21z",
        "format_color_fill" to "M16.56 8.94 7.62 0 6.21 1.41l2.38 2.38-5.15 5.15a1.49 1.49 0 0 0 0 2.12l5.5 5.5c.29.29.68.44 1.06.44s.77-.15 1.06-.44l5.5-5.5c.59-.58.59-1.53 0-2.12zM5.21 10 10 5.21 14.79 10H5.21zM19 11.5s-2 2.17-2 3.5c0 1.1.9 2 2 2s2-.9 2-2c0-1.33-2-3.5-2-3.5zM2 20h20v4H2v-4z",
        "style" to "m2.53 19.65 1.34.56v-9.03l-2.43 5.86c-.41 1.02.08 2.19 1.09 2.61zm19.5-3.7L17.07 3.98a2.013 2.013 0 0 0-1.81-1.23c-.26 0-.53.04-.79.15L7.1 5.95a1.999 1.999 0 0 0-1.08 2.6l4.96 11.97a1.998 1.998 0 0 0 2.6 1.08l7.36-3.05a1.994 1.994 0 0 0 1.09-2.6zM7.88 8.75c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1zm-2 11c0 1.1.9 2 2 2h1.45l-3.45-8.34v6.34z",
        "help_outline" to "M11 18h2v-2h-2v2zm1-16C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm0-14c-2.21 0-4 1.79-4 4h2c0-1.1.9-2 2-2s2 .9 2 2c0 2-3 1.75-3 5h2c0-2.25 3-2.5 3-5 0-2.21-1.79-4-4-4z",
        "language" to "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zm6.93 6h-2.95a15.65 15.65 0 0 0-1.38-3.56A8.03 8.03 0 0 1 18.92 8zM12 4.04c.83 1.2 1.48 2.53 1.91 3.96h-3.82c.43-1.43 1.08-2.76 1.91-3.96zM4.26 14C4.1 13.36 4 12.69 4 12s.1-1.36.26-2h3.38c-.08.66-.14 1.32-.14 2 0 .68.06 1.34.14 2H4.26zm.82 2h2.95c.32 1.25.78 2.45 1.38 3.56A7.987 7.987 0 0 1 5.08 16zm2.95-8H5.08a7.987 7.987 0 0 1 4.33-3.56A15.65 15.65 0 0 0 8.03 8zM12 19.96c-.83-1.2-1.48-2.53-1.91-3.96h3.82c-.43 1.43-1.08 2.76-1.91 3.96zM14.34 14H9.66c-.09-.66-.16-1.32-.16-2 0-.68.07-1.35.16-2h4.68c.09.65.16 1.32.16 2 0 .68-.07 1.34-.16 2zm.25 5.56c.6-1.11 1.06-2.31 1.38-3.56h2.95a8.03 8.03 0 0 1-4.33 3.56zM16.36 14c.08-.66.14-1.32.14-2 0-.68-.06-1.34-.14-2h3.38c.16.64.26 1.31.26 2s-.1 1.36-.26 2h-3.38z",
        "verified" to "m23 12-2.44-2.79.34-3.69-3.61-.82-1.89-3.2L12 2.96 8.6 1.5 6.71 4.69 3.1 5.5l.34 3.7L1 12l2.44 2.79-.34 3.7 3.61.82L8.6 22.5l3.4-1.47 3.4 1.46 1.89-3.19 3.61-.82-.34-3.69L23 12zm-12.91 4.72-3.8-3.81 1.48-1.48 2.32 2.33 5.85-5.87 1.48 1.48-7.33 7.35z",
        "description" to "M14 2H6c-1.1 0-1.99.9-1.99 2L4 20c0 1.1.89 2 1.99 2H18c1.1 0 2-.9 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z",
        "undo" to "M12.5 8c-2.65 0-5.05.99-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5l2.37-.78C21.08 11.03 17.15 8 12.5 8z",
        "campaign" to "M18 11v2h4v-2h-4zm-2 6.61c.96.71 2.21 1.65 3.2 2.39.4-.53.8-1.07 1.2-1.6-.99-.74-2.24-1.68-3.2-2.4-.4.54-.8 1.08-1.2 1.61zM20.4 5.6c-.4-.53-.8-1.07-1.2-1.6-.99.74-2.24 1.68-3.2 2.4.4.53.8 1.07 1.2 1.6.96-.72 2.21-1.65 3.2-2.4zM4 9c-1.1 0-2 .9-2 2v2c0 1.1.9 2 2 2h1v4h2v-4h1l5 3V6L8 9H4zm11.5 3c0-1.33-.58-2.53-1.5-3.35v6.69c.92-.81 1.5-2.01 1.5-3.34z",
        "backup" to "M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM14 13v4h-4v-4H7l5-5 5 5h-3z",
        "extension" to "M20.5 11H19V7c0-1.1-.9-2-2-2h-4V3.5a2.5 2.5 0 0 0-5 0V5H4c-1.1 0-1.99.9-1.99 2v3.8H3.5c1.49 0 2.7 1.21 2.7 2.7s-1.21 2.7-2.7 2.7H2V20c0 1.1.9 2 2 2h3.8v-1.5c0-1.49 1.21-2.7 2.7-2.7 1.49 0 2.7 1.21 2.7 2.7V22H17c1.1 0 2-.9 2-2v-4h1.5a2.5 2.5 0 0 0 0-5z",
        "auto_awesome" to "m19 9 1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z",
        "key" to "M21 10h-8.35A5.99 5.99 0 0 0 7 6c-3.31 0-6 2.69-6 6s2.69 6 6 6a5.99 5.99 0 0 0 5.65-4H13l2 2 2-2 2 2 4-4.04L21 10zM7 15c-1.65 0-3-1.35-3-3s1.35-3 3-3 3 1.35 3 3-1.35 3-3 3z",
        "new_releases" to "m23 12-2.44-2.78.34-3.68-3.61-.82-1.89-3.18L12 3 8.6 1.54 6.71 4.72l-3.61.81.34 3.68L1 12l2.44 2.78-.34 3.69 3.61.82 1.89 3.18L12 21l3.4 1.46 1.89-3.18 3.61-.82-.34-3.68L23 12zm-10 5h-2v-2h2v2zm0-4h-2V7h2v6z",
        "code" to "M9.4 16.6 4.8 12l4.6-4.6L8 6l-6 6 6 6 1.4-1.4zm5.2 0 4.6-4.6-4.6-4.6L16 6l6 6-6 6-1.4-1.4z",
        "policy" to "m21 5-9-4-9 4v6c0 5.55 3.84 10.74 9 12 2.3-.56 4.33-1.9 5.88-3.71l-3.12-3.12a4.994 4.994 0 0 1-6.29-.64 5.003 5.003 0 0 1 0-7.07 5.003 5.003 0 0 1 7.07 0 5.006 5.006 0 0 1 .64 6.29l2.9 2.9C20.29 15.69 21 13.38 21 11V5z",
        "menu_book" to "M21 5c-1.11-.35-2.33-.5-3.5-.5-1.95 0-4.05.4-5.5 1.5-1.45-1.1-3.55-1.5-5.5-1.5S2.45 4.9 1 6v14.65c0 .25.25.5.5.5.1 0 .15-.05.25-.05C3.1 20.45 5.05 20 6.5 20c1.95 0 4.05.4 5.5 1.5 1.35-.85 3.8-1.5 5.5-1.5 1.65 0 3.35.3 4.75 1.05.1.05.15.05.25.05.25 0 .5-.25.5-.5V6c-.6-.45-1.25-.75-2-1zm0 13.5c-1.1-.35-2.3-.5-3.5-.5-1.7 0-4.15.65-5.5 1.5V8c1.35-.85 3.8-1.5 5.5-1.5 1.2 0 2.4.15 3.5.5v11.5z M17.5 10.5c.88 0 1.73.09 2.5.26V9.24c-.79-.15-1.64-.24-2.5-.24-1.7 0-3.24.29-4.5.83v1.66c1.13-.64 2.7-.99 4.5-.99zM13 12.49v1.66c1.13-.64 2.7-.99 4.5-.99.88 0 1.73.09 2.5.26V11.9c-.79-.15-1.64-.24-2.5-.24-1.7 0-3.24.3-4.5.83zm4.5 1.84c-1.7 0-3.24.29-4.5.83v1.66c1.13-.64 2.7-.99 4.5-.99.88 0 1.73.09 2.5.26v-1.52c-.79-.16-1.64-.24-2.5-.24z",
        "lightbulb" to "M9 21c0 .5.4 1 1 1h4c.6 0 1-.5 1-1v-1H9v1zm3-19C8.1 2 5 5.1 5 9c0 2.4 1.2 4.5 3 5.7V17c0 .5.4 1 1 1h6c.6 0 1-.5 1-1v-2.3c1.8-1.3 3-3.4 3-5.7 0-3.9-3.1-7-7-7z",
        "open_in_new" to "M19 19H5V5h7V3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z",
        "delete_forever" to "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zm2.46-7.12 1.41-1.41L12 12.59l2.12-2.12 1.41 1.41L13.41 14l2.12 2.12-1.41 1.41L12 15.41l-2.12 2.12-1.41-1.41L10.59 14l-2.13-2.12zM15.5 4l-1-1h-5l-1 1H5v2h14V4z",
        "view_sidebar" to "M16 20H2V4h14v16zm2-12h4V4h-4v4zm0 12h4v-4h-4v4zm0-6h4v-4h-4v4z",
        "notifications_active" to "M7.58 4.08 6.15 2.65C3.75 4.48 2.17 7.3 2.03 10.5h2a8.445 8.445 0 0 1 3.55-6.42zm12.39 6.42h2c-.15-3.2-1.73-6.02-4.12-7.85l-1.42 1.43a8.495 8.495 0 0 1 3.54 6.42zM18 11c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2v-5zm-6 11c.14 0 .27-.01.4-.04.65-.14 1.18-.58 1.44-1.18.1-.24.15-.5.15-.78h-4c.01 1.1.9 2 2.01 2z",
        "play_circle" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 14.5v-9l6 4.5-6 4.5z",
        "sync_alt" to "M22 8l-4-4v3H3v2h15v3l4-4zM2 16l4 4v-3h15v-2H6v-3l-4 4z",
        "speaker" to "M17 2H7c-1.1 0-2 .9-2 2v16c0 1.1.9 1.99 2 1.99L17 22c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-5 2c1.1 0 2 .9 2 2s-.9 2-2 2c-1.11 0-2-.9-2-2s.89-2 2-2zm0 16c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z",
        "library_music" to "M20 2H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-2 5h-3v5.5c0 1.38-1.12 2.5-2.5 2.5S10 13.88 10 12.5s1.12-2.5 2.5-2.5c.57 0 1.08.19 1.5.51V5h4v2zM4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6z",
        "image" to "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z",
        "dns" to "M20 13H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1v-6c0-.55-.45-1-1-1zM7 19c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zM20 3H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1V4c0-.55-.45-1-1-1zM7 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z",
        "devices" to "M4 6h18V4H4c-1.1 0-2 .9-2 2v11H0v3h14v-3H4V6zm19 2h-6c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h6c.55 0 1-.45 1-1V9c0-.55-.45-1-1-1zm-1 9h-4v-7h4v7z",
        "chat" to "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z",
        "cloud" to "M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96z",
        "logout" to "m17 7-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z",
        "person" to "M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z",
        "bug_report" to "M20 8h-2.81c-.45-.78-1.07-1.45-1.82-1.96L17 4.41 15.59 3l-2.17 2.17C12.96 5.06 12.49 5 12 5c-.49 0-.96.06-1.41.17L8.41 3 7 4.41l1.62 1.63C7.88 6.55 7.26 7.22 6.81 8H4v2h2.09c-.05.33-.09.66-.09 1v1H4v2h2v1c0 .34.04.67.09 1H4v2h2.81c1.04 1.79 2.97 3 5.19 3s4.15-1.21 5.19-3H20v-2h-2.09c.05-.33.09-.66.09-1v-1h2v-2h-2v-1c0-.34-.04-.67-.09-1H20V8zm-6 8h-4v-2h4v2zm0-4h-4v-2h4v2z",
        "forum" to "M21 6h-2v9H6v2c0 .55.45 1 1 1h11l4 4V7c0-.55-.45-1-1-1zm-4 6V3c0-.55-.45-1-1-1H3c-.55 0-1 .45-1 1v14l4-4h10c.55 0 1-.45 1-1z",
        "album" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 14.5c-2.49 0-4.5-2.01-4.5-4.5S9.51 7.5 12 7.5s4.5 2.01 4.5 4.5-2.01 4.5-4.5 4.5zm0-5.5c-.55 0-1 .45-1 1s.45 1 1 1 1-.45 1-1-.45-1-1-1z",
        "movie" to "m18 4 2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4h-4z",
        "upgrade" to "M16 18v2H8v-2h8zM11 7.99V16h2V7.99h3L12 4 8 7.99h3z",
    )

    fun icon(name: String): String = ICONS[name]?.let { """<svg class="mi" aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path fill="currentColor" d="$it"/></svg>""" } ?: PhoneLook.icon(name)

    /** What a row shows: its picture (none where the app has none), its name and what it is now. */
    fun face(icon: String, title: String, about: String) =
        """${if (icon.isEmpty()) "" else icon(icon)}<span class="set-t"><b>${h(title)}</b>${if (about.isEmpty()) "" else "<small>${h(about)}</small>"}</span>"""

    /** A row that opens [body] under it: a setting's own form. */
    fun fold(id: String, icon: String, title: String, about: String, body: String, open: Boolean = false, wideOnly: Boolean = false): String =
        """<details class="set${if (wideOnly) " wd" else ""}" id="row-$id"${if (open) " open" else ""}><summary class="set-r">${face(icon, title, about)}</summary><div class="set-b">$body</div></details>"""

    /** A row that leads to a page; [out]: of another site. */
    fun link(href: String, icon: String, title: String, about: String, out: Boolean = false): String =
        """<a class="set set-r${if (out) " set-out" else ""}" href="${h(href)}"${if (out) " target=\"_blank\" rel=\"noopener noreferrer\"" else ""}>${face(icon, title, about)}</a>"""

    /** A row that does something at once: the [fields] it sends to [to]. */
    fun button(to: String, icon: String, title: String, about: String, fields: Map<String, String>): String =
        """<form method="post" action="${h(to)}" class="set">${fields.entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }}<button class="set-r">${face(icon, title, about)}</button></form>"""

    /** A row that is one switch: [field] of the form [action], with the [kept] values that form saves too. */
    fun switch(id: String, icon: String, title: String, about: String, action: String, field: String, on: Boolean, kept: Map<String, String> = emptyMap(), more: String = "", to: String = "/settings"): String =
        """<div class="set" id="${h(id)}"><form method="post" action="$to" data-now><input type="hidden" name="action" value="$action">${kept.entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }}""" +
            """<label class="check sw set-r">${face(icon, title, about)}<input type="checkbox" name="$field"${if (on) " checked" else ""}></label><noscript><p><button>${th("web_lidarr_save")}</button></p></noscript></form>$more</div>"""

    /** [rows] in one card under [title], in the app's colour of that section ([tone] 1-4, on phones), with what it is about ([about]) above it; nothing when it has none. */
    fun section(title: String, rows: List<String>, tone: Int = 0, about: String = ""): String =
        rows.filter { it.isNotEmpty() }.let { r -> if (r.isEmpty()) "" else """<h2 class="set-h${if (tone > 0) " set-$tone" else ""}">${h(title)}</h2>${if (about.isEmpty()) "" else """<p class="set-d">${h(about)}</p>"""}<div class="card set-c">${r.joinToString("")}</div>""" }

    /** A card this page had, as what a row opens: without the card's frame and its title, which the row has. */
    fun inside(card: String): String = card.replaceFirst(Regex("""class="card""""), """class="set-f"""").replaceFirst(Regex("<h3>.*?</h3>"), "")

    /** Saves a switch when it is touched, and opens the row that the address names (after a Save). */
    const val SCRIPT = """<script>(function(){[].forEach.call(document.querySelectorAll('form[data-now]'),function(f){f.addEventListener('change',function(){f.submit()})});
function at(){var e=location.hash.length>1&&document.getElementById(decodeURIComponent(location.hash.slice(1)));for(var p=e;p;p=p.parentElement)if(p.classList.contains('set')&&p.tagName==='DETAILS')p.open=true;if(e&&e.closest('.set'))e.closest('.set').scrollIntoView({block:'center'})}
at();window.addEventListener('hashchange',at)})()</script>"""
}

/** What the form of a choice needs: one [name], each value with its words, the one chosen now. */
private fun radios(name: String, all: List<Pair<String, String>>, now: String): String = all.joinToString("") { (key, label) ->
    """<label class="check"><input type="radio" name="$name" value="$key"${if (key == now) " checked" else ""}> ${h(label)}</label>"""
}

private fun form(action: String, id: String, fields: String): String =
    """<form method="post" action="/settings" class="set-f"${if (id.isEmpty()) "" else " id=\"$id\""}><input type="hidden" name="action" value="$action">$fields<p><button>${th("web_lidarr_save")}</button></p></form>"""

/** The sections of Settings, in the app's order. */
internal fun Web.settingsSections(): String {
    val s = env.store.data.settings
    val body = StringBuilder()
    fun kept() = if (account != null) th("web_kept_for_your_account_on_every") else if (edition == Html.Edition.DESKTOP) th("web_kept_for_this_computer_on_every") else th("web_kept_for_this_server_on_every")

    // ---- Appearance
    val theme = Theme.of(env)
    val style = Look.style(env)
    val texture = Look.texture(env); val fill = Look.fill(env)
    // The style's form saves the three together: each row sends the other two as they are.
    val worn = listOfNotNull(("texture" to "on").takeIf { texture }, ("fill" to "on").takeIf { fill }).toMap()
    val language = Language.chosen(env).orEmpty()
    val languages = listOf("" to tx("settings_language_system")) + Language.ALL.map { it to Language.name(it) }
    val place = HomeSide.place(env); val cards = HomeSide.cards(env)
    body.append(SettingsRows.section(tx("settings_section_appearance"), listOf(
        SettingsRows.fold("theme", "palette", tx("settings_theme"), Theme.ALL.first { it.first == theme }.second,
            form("theme", "theme", radios("theme", Theme.ALL, theme) + """<p class="muted">${kept()}</p>""")),
        SettingsRows.fold("style", "palette", tx("settings_theme_style"), Look.STYLES.first { it.first == style }.second,
            form("style", "style", """<p class="muted">${th("web_the_look_of_every_page_each")}</p>""" + radios("style", Look.STYLES, style) + worn.keys.joinToString("") { """<input type="hidden" name="$it" value="on">""" })),
        // Classic has no material to turn off.
        if (style == "classic") "" else SettingsRows.switch("texture", "texture", tx("settings_theme_texture"), tx("settings_theme_texture_summary"), "style", "texture", texture, mapOf("style" to style) + (worn - "texture")),
        SettingsRows.switch("fill", "format_color_fill", tx("settings_theme_fill"), tx("settings_theme_fill_summary"), "style", "fill", fill, mapOf("style" to style) + (worn - "fill")),
        SettingsRows.fold("cards", "style", tx("settings_card_style"), tx("settings_card_style_summary"), SettingsRows.inside(cardStyleCard())),
        SettingsRows.switch("favorites", "star", tx("settings_favorites_on_top"), tx("settings_favorites_on_top_summary"), "favorites", "favoritesOnTop", s.favoritesOnTop),
        // The "?" are on the pages at a phone's width only.
        SettingsRows.switch("help-buttons", "help_outline", tx("settings_help_buttons"), tx("settings_help_buttons_summary", tx("tab_settings"), tx("howto_title")), "help-buttons", "helpButtons", s.helpButtons),
        SettingsRows.fold("language", "language", tx("settings_language"), languages.first { it.first == language }.second, form("language", "language",
            """<select name="language" aria-label="${th("settings_language")}">${languages.joinToString("") { (tag, label) -> """<option value="$tag"${if (tag == language) " selected" else ""}>${h(label)}</option>""" }}</select>""" +
                """<p class="muted">${if (edition == Html.Edition.DESKTOP) th("web_language_desktop") else th("web_language_server")}</p>""")),
        // The pictures of the playlists (PlaylistShelf.kt), read from their services.
        SettingsRows.switch("images", "image", tx("settings_discover_images"), tx("web_images_summary"), "images", "images", s.discoverImages),
        SettingsRows.fold("home", "view_sidebar", tx("web_home_page"), HomeSide.PLACES.first { it.first == place }.second, form("home", "home",
            """<p class="muted">${th("web_a_column_next_to_the_syncs")}</p><label>${th("web_column")}</label>${radios("side", HomeSide.PLACES, place)}<label>${th("web_stats_show")}</label>""" +
                HomeSide.CARDS.joinToString("") { (key, label) -> """<label class="check"><input type="checkbox" name="card" value="$key"${if (key in cards) " checked" else ""}> ${h(label)}</label>""" }), wideOnly = true),
    ), 1))

    // ---- Syncing
    body.append(SettingsRows.section(tx("settings_section_syncing"), listOf(
        SettingsRows.switch("isrc", "verified", env.text("settings_isrc"), env.text("settings_isrc_summary"), "isrc", "isrc", s.isrcLookup),
        // Which edition of an album, and on YouTube the song or its video, for the syncs that say nothing themselves.
        SettingsRows.fold("edition", "album", tx("policy_edition"), preferredNow("edition"), form("edition", "edition", preferred("edition", s.edition, false))),
        SettingsRows.fold("media", "movie", tx("policy_media"), preferredNow("media"), form("media", "media", preferred("media", s.media, false))),
        SettingsRows.switch("signature", "description", env.text("settings_signature"), env.text("settings_signature_summary"), "signature", "signature", Signature.enabled(env)),
        SettingsRows.fold("signature-remove", "undo", env.text("settings_signature_remove"), env.text("settings_signature_remove_summary"),
            Html.postButton("/settings", env.text("settings_signature_remove"), "secondary", mapOf("action" to "signature-remove"), confirm = env.text("settings_signature_remove_confirm"))),
        openOnRow(),
        // Artists and songs never added anywhere (BlocklistWeb.kt).
        blocklist().size.let { n -> SettingsRows.link("/settings/blocklist", "block", env.text("blocklist_title"), if (n == 0) env.text("blocklist_summary_empty") else env.text("blocklist_summary", n)) },
        // Signing in to the web connectors with the browser (BrowserWeb.kt): there where there is one, turned off here.
        BrowserEngine.place?.takeIf { !it.phone }?.let { p -> SettingsRows.switch("browser", "account", env.text("browser_setting", p.name), env.text("browser_setting_desc"), "browser", "browser", !BrowserEngine.offFor(env)) }.orEmpty(),
        // The monthly copies of the servers' play counts (PlayHistoryWeb.kt).
        SettingsRows.switch("play-history", "history", env.text("play_history_title"), env.text("play_history_note"), "play-history", "playHistory", PlayHistory.on(env),
            more = if (PlayHistory.count(env) == 0) "" else """<div class="set-b">${Html.postButton("/settings", env.text("play_history_delete"), "secondary", mapOf("action" to "play-history-delete"), confirm = env.text("play_history_delete_confirm"))}</div>"""),
    ), 2))

    // ---- Notifications
    body.append(SettingsRows.section(tx("settings_section_notifications"), listOf(
        if (!env.may(Permissions.API)) "" else com.xlollx.songport.notify.Notify.channels(env).count { it.enabled }.let { n ->
            SettingsRows.link("/settings/notifications", "campaign", tx("notify_channels_title"), if (n == 0) tx("notify_channels_summary") else tp("web_channels_on", n, n))
        },
        SettingsRows.link("/tools/alerts", "notifications_active", tx("alerts_master"), tx("alerts_master_summary")),
    ), 3))

    // ---- Schedules, Backup & restore
    body.append(SettingsRows.section(tx("sched_title"), listOf(
        SettingsRows.link("/settings/schedules", "schedule", tx("sched_title"), s.savedSchedules.size.let { n -> if (n == 0) tx("sched_settings_desc") else tx("web_saved", n) }),
        SettingsRows.link("/settings/profiles", "bookmarks", tx("prof_title"), s.syncProfiles.size.let { n -> if (n == 0) tx("prof_settings_desc") else tx("web_saved", n) }),
    ), 2))
    body.append(SettingsRows.section(tx("backup_title"), listOf(SettingsRows.link("/tools/backup", "backup", tx("backup_title"), tx("backup_row_desc"))), 4))

    // ---- Privacy and security: how sign-ins are kept (the app lock and the screenshots are the phone's)
    body.append(SettingsRows.section(tx("settings_section_privacy"), listOf(
        SettingsRows.fold("sign-ins", "policy", tx("security_title"), if (Auth.appRedirect != null) tx("settings_security_summary") else "",
            (if (Auth.appRedirect != null) listOf("security_fact_1", "onboarding_security", "security_fact_4") else listOf("on_server_accounts_intro", "web_stored_only_in_this_servers_data")).joinToString("", """<ul class="facts">""", "</ul>") { "<li>${th(it)}</li>" }),
    ), 3))

    // ---- What the iPhone app asks of its own side (PhoneSettings.kt), where the app has its lock: only there
    if (Auth.appRedirect != null) body.append(SettingsRows.section(tx("ios_this"), listOf("""<div class="set-b set-own">${SettingsRows.inside(PhoneSettings.card(env))}</div>"""), 2))

    // ---- Web plugins: the plugin list (PluginsWeb.kt), a service of one's own (DiyWeb.kt); nothing where there are none
    body.append(SettingsRows.section(tx("plugins_title"), listOf(pluginsRow(), diySettingsRow()), 3))

    // ---- Advanced
    body.append(SettingsRows.section(tx("settings_section_advanced"), listOf(
        SettingsRows.link("/log", "history", tx("settings_log"), tx("web_what_trackhop_did_line_by_line")),
        SettingsRows.link("/tools/ai", "auto_awesome", tx("ai_setup_title"), tx("settings_ai_desc")),
        ServerLocksWeb.row(env),
        // The keys of Concerts, Setlists and Records and merch, which are 1.18's (Features).
        if (Features.v2) SettingsRows.fold("ticketmaster", "key", tx("concerts_key_title"), "", SettingsRows.inside(ticketmasterKeyCard())) else "",
        if (Features.v2) SettingsRows.fold("setlistfm", "key", tx("setlists_key_title"), "", SettingsRows.inside(setlistfmKeyCard())) else "",
        if (Features.v2) SettingsRows.fold("discogs", "key", tx("records_token_title"), "", SettingsRows.inside(discogsTokenCard())) else "",
        if (edition == Html.Edition.DESKTOP && mayReset()) SettingsRows.link("/settings/reset", "delete_forever", tx("reset_title"), tx("web_deletes_everything_trackhop_keeps")) else "",
    )))

    // ---- Help, About
    body.append(SettingsRows.section(tx("settings_section_help"), listOf(
        SettingsRows.link("/settings/howto", "menu_book", tx("howto_title"), tx("howto_summary")),
        SettingsRows.link("https://github.com/xlollx/Trackhop/issues/new?template=feature_request.yml", "lightbulb", tx("idea_row"), tx("idea_row_summary"), out = true),
    )))
    body.append(SettingsRows.section(tx("settings_about"), listOf(
        if (seesUpdates()) SettingsRows.fold("updates", "upgrade", tx("web_updates"), Updates.available()?.let { tx("web_is_out", it.version) } ?: "$productName ${Updates.version}", SettingsRows.inside(updatesCard()), open = Updates.available() != null) else "",
        ServerNotices.row(env),
        SettingsRows.link(WhatsNew.PATH, "new_releases", tx("whats_new_row"), tx("whats_new_row_summary", WhatsNew.newest)),
        SettingsRows.link("/?welcome=0", "undo", tx("settings_show_onboarding"), ""),
        SettingsRows.link("https://github.com/xlollx/Trackhop", "code", tx("settings_source_code"), "", out = true),
        SettingsRows.link("https://trackhop.org", "language", tx("settings_website"), "", out = true),
        SettingsRows.link("https://trackhop.org/privacy-policy", "policy", tx("settings_privacy_policy"), "", out = true),
    )))
    return body.append(SettingsRows.SCRIPT).toString()
}
