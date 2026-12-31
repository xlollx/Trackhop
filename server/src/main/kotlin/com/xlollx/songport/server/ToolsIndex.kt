package com.xlollx.songport.server

import com.xlollx.songport.providers.LyricsSupport
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DiscoverOrder

/**
 * One tool on the Tools page: its address, its name, one short line (the tile's) and the longer
 * description (the tile's tooltip; the tool's own page says it in full), and its icon ([ToolIcons]).
 */
internal class Tool(
    val href: String, val name: String, val line: String, val about: String, val icon: String,
    /** Why it does not work now (no service, or not on the one chosen): the row is greyed and says it. */
    val cannot: String? = null,
    val beta: Boolean = false,
    /** It opens from another tool's page, or waits for a service: here only the box finds it. */
    val findOnly: Boolean = false,
)

/**
 * The icons, drawn here so the page needs no image: line icons on a 24 grid for Discover, one stroke width, in
 * currentColor, and the app's own (Material's) for its tools.
 */
internal object ToolIcons {
    private val FILLED = mapOf(
        "edit" to "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a.996.996 0 0 0 0-1.41l-2.34-2.34a.996.996 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z",
        "download" to "M5 20h14v-2H5v2zM19 9h-4V3H9v6H5l7 7 7-7z",
        "playlist_add" to "M14 10H3v2h11v-2zm0-4H3v2h11V6zm4 8v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM3 16h7v-2H3v2z",
        "swap_horiz" to "M6.99 11 3 15l3.99 4v-3H14v-2H6.99v-3zM21 9l-3.99-4v3H10v2h7.01v3L21 9z",
        "folder" to "M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z",
        "auto_awesome" to "m19 9 1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z",
        "backup" to "M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM14 13v4h-4v-4H7l5-5 5 5h-3z",
        "cleaning_services" to "M16 11h-1V3c0-1.1-.9-2-2-2h-2c-1.1 0-2 .9-2 2v8H8c-2.76 0-5 2.24-5 5v7h18v-7c0-2.76-2.24-5-5-5zm3 10h-2v-3c0-.55-.45-1-1-1s-1 .45-1 1v3h-2v-3c0-.55-.45-1-1-1s-1 .45-1 1v3H9v-3c0-.55-.45-1-1-1s-1 .45-1 1v3H5v-5c0-1.65 1.35-3 3-3h8c1.65 0 3 1.35 3 3v5z",
        "history" to "M13 3a9 9 0 0 0-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42A8.954 8.954 0 0 0 13 21a9 9 0 0 0 0-18zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z",
        "notifications_none" to "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.9 2 2 2zm6-6v-5c0-3.07-1.63-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.64 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2zm-2 1H8v-6c0-2.48 1.51-4.5 4-4.5s4 2.02 4 4.5v6z",
        "extension" to "M20.5 11H19V7c0-1.1-.9-2-2-2h-4V3.5a2.5 2.5 0 0 0-5 0V5H4c-1.1 0-1.99.9-1.99 2v3.8H3.5c1.49 0 2.7 1.21 2.7 2.7s-1.21 2.7-2.7 2.7H2V20c0 1.1.9 2 2 2h3.8v-1.5c0-1.49 1.21-2.7 2.7-2.7 1.49 0 2.7 1.21 2.7 2.7V22H17c1.1 0 2-.9 2-2v-4h1.5a2.5 2.5 0 0 0 0-5z",
        "filter_list" to "M10 18h4v-2h-4v2zM3 6v2h18V6H3zm3 7h12v-2H6v2z",
        "chat" to "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z",
        "content_copy" to "M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z",
        "search" to "M15.5 14h-.79l-.28-.27A6.471 6.471 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
        "insights" to "M21 8c-1.45 0-2.26 1.44-1.93 2.51l-3.55 3.56c-.3-.09-.74-.09-1.04 0l-2.55-2.55C12.27 10.45 11.46 9 10 9c-1.45 0-2.27 1.44-1.93 2.52l-4.56 4.55C2.44 15.74 1 16.55 1 18c0 1.1.9 2 2 2 1.45 0 2.26-1.44 1.93-2.51l4.55-4.56c.3.09.74.09 1.04 0l2.55 2.55C12.73 16.55 13.54 18 15 18c1.45 0 2.27-1.44 1.93-2.52l3.56-3.55c1.07.33 2.51-.48 2.51-1.93 0-1.1-.9-2-2-2zm15 9 .94-2.07L18 6l-2.06-.93L15 3l-.92 2.07L12 6l2.08.93zM3.5 11 4 9l2-.5L4 8l-.5-2L3 8l-2 .5L3 9z",
        "music_off" to "M4.27 3 3 4.27l9 9v.28c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4v-1.73L19.73 21 21 19.73 4.27 3zM14 7h4V3h-6v5.18l2 2z",
        "queue_music" to "M15 6H3v2h12V6zm0 4H3v2h12v-2zM3 16h8v-2H3v2zM17 6v8.18c-.31-.11-.65-.18-1-.18-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3V8h3V6h-5z",
        "travel_explore" to "M19.3 16.9c.4-.7.7-1.5.7-2.4 0-2.5-2-4.5-4.5-4.5S11 12 11 14.5s2 4.5 4.5 4.5c.9 0 1.7-.3 2.4-.7l3.2 3.2 1.4-1.4-3.2-3.2zm-3.8.1c-1.4 0-2.5-1.1-2.5-2.5s1.1-2.5 2.5-2.5 2.5 1.1 2.5 2.5-1.1 2.5-2.5 2.5zM12 20v2C6.48 22 2 17.52 2 12S6.48 2 12 2c4.84 0 8.87 3.44 9.8 8h-2.07c-.64-2.46-2.4-4.47-4.73-5.41V5c0 1.1-.9 2-2 2h-2v2c0 .55-.45 1-1 1H8v2h2v3H9l-4.79-4.79C4.08 10.79 4 11.38 4 12c0 4.41 3.59 8 8 8z",
        "drive_file_move" to "M20 6h-8l-2-2H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2zm-6 12v-3h-4v-4h4V8l5 5-5 5z",
        "smart_toy" to "M20 9V7c0-1.1-.9-2-2-2h-3c0-1.66-1.34-3-3-3S9 3.34 9 5H6c-1.1 0-2 .9-2 2v2c-1.66 0-3 1.34-3 3s1.34 3 3 3v4c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2v-4c1.66 0 3-1.34 3-3s-1.34-3-3-3zM7.5 11.5c0-.83.67-1.5 1.5-1.5s1.5.67 1.5 1.5S9.83 13 9 13s-1.5-.67-1.5-1.5zM16 17H8v-2h8v2zm-1-4c-.83 0-1.5-.67-1.5-1.5S14.17 10 15 10s1.5.67 1.5 1.5S15.83 13 15 13z",
        "sell" to "m21.41 11.41-8.83-8.83c-.37-.37-.88-.58-1.41-.58H4c-1.1 0-2 .9-2 2v7.17c0 .53.21 1.04.59 1.41l8.83 8.83c.78.78 2.05.78 2.83 0l7.17-7.17c.78-.78.78-2.04-.01-2.83zM6.5 8C5.67 8 5 7.33 5 6.5S5.67 5 6.5 5 8 5.67 8 6.5 7.33 8 6.5 8z",
        "lyrics" to "M14 9c0-2.04 1.24-3.79 3-4.57V4c0-1.1-.9-2-2-2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h9c1.1 0 2-.9 2-2v-2.42c-1.76-.78-3-2.53-3-4.58zm-4 5H6v-2h4v2zm3-3H6V9h7v2zm0-3H6V6h7v2zM20 6.18c-.31-.11-.65-.18-1-.18-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3V3h2V1h-4v5.18z",
        "checklist" to "M22 7h-9v2h9V7zm0 8h-9v2h9v-2zM5.54 11 2 7.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 11zm0 8L2 15.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 19z",
        "groups" to "M12 12.75c1.63 0 3.07.39 4.24.9 1.08.48 1.76 1.56 1.76 2.73V18H6v-1.61c0-1.18.68-2.26 1.76-2.73 1.17-.52 2.61-.91 4.24-.91zM4 13c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm1.13 1.1c-.37-.06-.74-.1-1.13-.1-.99 0-1.93.21-2.78.58A2.01 2.01 0 0 0 0 16.43V18h4.5v-1.61c0-.83.23-1.61.63-2.29zM20 13c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm4 3.43c0-.81-.48-1.53-1.22-1.85A6.95 6.95 0 0 0 20 14c-.39 0-.76.04-1.13.1.4.68.63 1.46.63 2.29V18H24v-1.57zM12 6c1.66 0 3 1.34 3 3s-1.34 3-3 3-3-1.34-3-3 1.34-3 3-3z",
        "link" to "M3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1s-1.39 3.1-3.1 3.1h-4V17h4c2.76 0 5-2.24 5-5s-2.24-5-5-5z",
        "filter_none" to "M3 5H1v16c0 1.1.9 2 2 2h16v-2H3V5zm18-4H7c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V3c0-1.1-.9-2-2-2zm0 16H7V3h14v14z",
        "headphones" to "M12 3a9 9 0 0 0-9 9v7c0 1.1.9 2 2 2h4v-8H5v-1c0-3.87 3.13-7 7-7s7 3.13 7 7v1h-4v8h4c1.1 0 2-.9 2-2v-7a9 9 0 0 0-9-9z",
        "manage_search" to "M7 9H2V7h5v2zm0 3H2v2h5v-2zm13.59 7-3.83-3.83c-.8.52-1.74.83-2.76.83-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5c0 1.02-.31 1.96-.83 2.75L22 17.59 20.59 19zM17 11c0-1.65-1.35-3-3-3s-3 1.35-3 3 1.35 3 3 3 3-1.35 3-3zM2 19h10v-2H2v2z",
        "archive" to "m20.54 5.23-1.39-1.68C18.88 3.21 18.47 3 18 3H6c-.47 0-.88.21-1.16.55L3.46 5.23C3.17 5.57 3 6.02 3 6.5V19c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V6.5c0-.48-.17-.93-.46-1.27zM12 17.5 6.5 12H10v-2h4v2h3.5L12 17.5zM5.12 5l.81-1h12l.94 1H5.12z",
        "bar_chart" to "M4 9h4v11H4zm12 4h4v7h-4zm-6-9h4v16h-4z",
        "add_link" to "M8 11h8v2H8zm12.1 1H22c0-2.76-2.24-5-5-5h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1zM3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM19 12h-2v3h-3v2h3v3h2v-3h3v-2h-3z",
        "mic" to "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z",
        "code" to "M9.4 16.6 4.8 12l4.6-4.6L8 6l-6 6 6 6 1.4-1.4zm5.2 0 4.6-4.6-4.6-4.6L16 6l6 6-6 6-1.4-1.4z",
        "phone_android" to "M16 1H8C6.34 1 5 2.34 5 4v16c0 1.66 1.34 3 3 3h8c1.66 0 3-1.34 3-3V4c0-1.66-1.34-3-3-3zm-2 20h-4v-1h4v1zm3.25-3H6.75V4h10.5v14z",
    )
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

    fun svg(name: String, cls: String = "ti"): String = FILLED[name]?.let { """<svg class="$cls" aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path fill="currentColor" d="$it"/></svg>""" } ?:
        """<svg class="$cls" aria-hidden="true" focusable="false" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round">${PATHS[name] ?: PATHS.getValue("sparkle")}</svg>"""
}

/**
 * One group of the Tools page: its title, a line about it, the app's colour of it ([tone], on phones) and its tools.
 * [mark]: the id of the service all of them work on, whose logo stands by the title and on none of the rows.
 */
internal class ToolGroup(val id: String, val title: String, val about: String, val tone: Int, val tools: List<Tool>, val mark: String? = null)

/** The services the tools can work on: those signed in to, in the app's order, then the ones that need no account. */
private fun Web.toolServices(): List<MusicProvider> =
    multiConnectors().filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }.sortedBy { if (it.requiresAuth) 0 else 1 }

/** Where the service chosen for the tools is kept, in the pages' own preferences. */
private const val CHOSEN = "toolsService"

/** Of [services], the one chosen last over the tools, or the first. */
internal fun Web.lastChosen(services: List<MusicProvider>): MusicProvider? =
    env.keyValues("ui")[CHOSEN]?.let { id -> services.firstOrNull { it.id == id } } ?: services.firstOrNull()

/**
 * GET /tools, as the app's Tools (ui/ToolsScreen.kt): the service chosen, under its name the tools that work on it, then
 * the others in the app's groups, with its names, in its order; what only a server has follows the app's own in each. The box finds a tool by any word
 * of it. On a wide window, where Discover is no place of its own, its tools come after. Without scripts the box is not there, and every tool but those only it finds shows.
 */
internal fun Web.toolsIndex(r: Web.Req) {
    val services = toolServices()
    val asked = r.query["service"]?.let { id -> services.firstOrNull { it.id == id } }
    if (asked != null) env.keyValues("ui")[CHOSEN] = asked.id
    val service = asked ?: lastChosen(services)

    val body = StringBuilder(notice(r))
    body.append(interruptedCards())
    env.startNote?.let { body.append("""<div class="card" role="status"><p>${h(it)}</p></div>""") }
    body.append(halfMadeCards())
    val onIt = onService(service)
    body.append(toolsPage(servicePick(services, service, onIt), listOf(onIt) + toolGroups(service), ToolGroup("discover", tx("tab_discover"), "", 0, discoverTools())))
    send(r.ex, 200, page(tx("tab_tools"), body.toString(), wide = true))
}

/** The service the tools work on, chosen once: a link each, the chosen one marked. None: said here, once, with the names of the tools that wait for it ([waiting]). */
private fun Web.servicePick(services: List<MusicProvider>, chosen: MusicProvider?, waiting: ToolGroup): String {
    val head = """<section class="tsvc" id="service" aria-labelledby="tsvc-t"><h2 id="tsvc-t">${th("tools_service_title")}</h2>"""
    if (chosen == null) return head + """<div class="card"><b>${th("empty_tools_title")}</b><p class="muted">${th("empty_tools_body")}</p><p>${waiting.tools.joinToString(" · ") { h(it.name) }}</p><p><a class="button" href="/connectors">${th("tools_go_accounts")}</a></p></div></section>"""
    return head + """<p class="tg-about">${th("tools_service_hint")}</p><div class="card">${serviceMarks(services, chosen, "/tools")}</div></section>"""
}

/** The [services] as the app shows them over a tool: a mark each, that opens [page] on it; the [chosen] one ticked. */
internal fun Web.serviceMarks(services: List<MusicProvider>, chosen: MusicProvider, page: String): String {
    val all = services.joinToString("") { p ->
        val on = p.id == chosen.id
        """<li><a href="$page?service=${q(p.id)}"${if (on) " class=\"on\" aria-current=\"true\"" else ""}><span class="tl">${logo(p.id, 48)}${if (on) PhoneLook.icon("done") else ""}</span><span>${h(p.label(env))}</span></a></li>"""
    }
    return """<ul class="ts">$all</ul>"""
}

/** The tools that work on the [service] chosen, in the app's order, under its name. With none connected ([servicePick] says it) only the box finds them. */
private fun Web.onService(service: MusicProvider?): ToolGroup {
    /** Opened on the service; where it [can] not, greyed, saying so, and opened to choose another. */
    fun on(href: String, name: String, line: String, about: String, icon: String, extra: String = "", can: (MusicProvider) -> Boolean = { true }): Tool {
        val why = if (service == null) tx("tools_none") else if (!can(service)) tx("tools_unavailable_on", service.label(env)) else null
        val at = if (why != null) href else if (href == "/playlists") "$href/${q(service!!.id)}$extra" else "$href?service=${q(service!!.id)}"
        return Tool(at, tx(name), tx(line), about, icon, cannot = why, findOnly = service == null)
    }
    return ToolGroup("service", service?.label(env) ?: tx("tools_service_title"), "", 0, listOfNotNull(
        on("/playlists", "tools_manage_title", "tools_row_manage", tx("web_see_a_services_playlists_and_their"), "edit"),
        on("/tools/scan", "tools_scan_title", "tools_row_scan", tx("web_the_songs_that_are_in_more"), "content_copy"),
        on("/tools/export", "tools_export_title", "tools_row_export", if (Features.v2) tx("web_any_playlist_of_a_connected_service") else tx("web_any_playlist_of_a_connected_service_2"), "download"),
        on("/playlists", "tools_make_title", "tools_row_make", tx("tools_row_make"), "playlist_add", "?for=make") { it.canWrite && it.canCreatePlaylists },
        on("/tools/dedupe", "tools_dedupe_title", "tools_row_dedupe", tx("web_the_tracks_a_playlist_has_more"), "cleaning_services") { it.canWrite && it.canRemoveTracks },
        on("/tools/twins", "twins_title", "tools_row_twins", tx("web_the_copies_of_one_playlist_on"), "filter_none"),
        on("/tools/unplayable", "tools_unplayable_title", "tools_row_unplayable", tx("web_the_tracks_a_service_still_lists_2"), "music_off") { it.detectsUnplayable },
        on("/tools/aisongs", "ai_songs_title", "ai_songs_row", tx("ai_songs_note"), "smart_toy"),
        on(CoverageServer.PATH, "cover_title", "cover_row", tx("cover_row"), "travel_explore"),
        on(MovedFilesServer.PATH, "moved_title", "moved_row", tx("moved_row"), "drive_file_move") { com.xlollx.songport.sync.MovedFiles.offered(it) },
        on("/tools/mbtags", "tools_mbtags_title", "tools_row_mbtags", tx("web_the_songs_on_your_navidrome"), "sell") { it.matchesByMbid },
        if (Features.v2) on("/tools/nolyrics", "tools_lyrics_title", "tools_row_lyrics", tx("web_the_songs_on_your_navidrome_2"), "lyrics") { it.lyricsSupport != LyricsSupport.NONE } else null,
    ), mark = service?.id)
}

/** The tools of every service, in the app's groups; [service] is the one Transfer starts from. */
private fun Web.toolGroups(service: MusicProvider?): List<ToolGroup> {
    return listOfNotNull(
        ToolGroup("music", tx("tools_section_music"), tx("tools_section_music_desc"), 2, listOfNotNull(
            Tool(SongFinderServer.PATH, tx("finder_label"), tx("finder_line"), tx("finder_about"), "search"),
            Tool(PLAYING_PATH, tx("play_title"), tx("play_row"), tx("play_how"), "queue_music"),
            Tool("/tools/stats", tx("stats_title"), tx("stats_row_desc"), tx("web_what_your_syncs_did_tracks_moved"), "insights"),
            Tool("/tools/wanted", tx("tools_wanted_title"), tx("tools_row_wanted"), tx("web_the_tracks_of_your_playlists_that"), "checklist"),
            Tool("/tools/notfound", tx("not_found_title"), tx("tools_row_not_found"), tx("web_the_songs_your_syncs_could_not"), "download"),
            Tool("/tools/listened", tx("listened_title"), tx("tools_row_listened"), tx("web_an_album_a_playlist_or_a"), "headphones"),
            Tool("/tools/statistics", tx("web_stats_title"), tx("web_stats_tool_line"), tx("web_stats_tool_about"), "bar_chart"),
            if (edition == Html.Edition.SERVER && env.may(Permissions.ADMIN)) Tool("/tools/lyrics", tx("web_task_lyrics"), tx("web_lyrics_saved_next_to_your_servers"), tx("web_lyrics_for_the_music_files_of"), "mic") else null,
        )),
        pluginsGroup(),
        ToolGroup("move", tx("tools_section_move"), tx("tools_section_move_desc"), 4, listOfNotNull(
            // It picks its two services itself; its page starts from the one chosen.
            Tool("/playlists" + (service?.let { "/${q(it.id)}?for=copy" } ?: ""), tx("tools_transfer_title"), tx("tools_row_transfer"), tx("web_see_a_services_playlists_and_their"), "swap_horiz", cannot = tx("tools_none").takeIf { service == null }),
            Tool("/tools/rules", tx("rules_label"), tx("rules_line"), tx("rules_about"), "filter_list"),
            Tool("/tools/telegram", tx("chat_label"), tx("chat_line"), tx("chat_about"), "chat").takeIf { env.may(Permissions.API) },
            Tool("/connectors/csv", tx("files_title"), tx("tools_row_files"), tx("web_upload_a_playlist_file_to_sync"), "folder"),
            Tool("/tools/songs", tx("songs_text_title"), tx("songs_text_row"), tx("songs_text_intro"), "manage_search"),
            if (NewPipeWeb.here) Tool(NewPipeWeb.PAGE, tx("newpipe_title"), tx("newpipe_row"), tx("newpipe_intro"), "archive", findOnly = true) else null,
            Tool("/tools/transfers", tx("recent_transfers_title"), tx("recent_transfers_row"), tx("web_the_playlists_sent_once_to_a"), "history").takeIf { env.store.data.jobs.any { it.oneOff } },
            if (Features.v2) Tool("/tools/matches", tx("saved_matches_title"), tx("tools_row_saved_matches"), tx("web_everything_trackhop_remembers"), "link") else null,
            Tool("/tools/addlink", tx("web_add_a_song_from_a_link"), tx("web_paste_any_music_link_into_one"), tx("web_a_songs_link_from_any_music"), "add_link"),
        )),
        ToolGroup("create", tx("tools_section_share"), tx("tools_section_share_desc"), 5, listOf(
            Tool("/tools/ai", tx("ai_title"), tx("lb_row_desc"), tx("web_from_artists_you_like_with_no"), "auto_awesome"),
            Tool("/tools/shared", tx("shared_title"), tx("shared_row_desc"), tx("web_join_a_playlist_shared_with_friends_2"), "groups", beta = true),
        )),
        // The app's line of this one says "on this phone", which is so only inside the iPhone app.
        ToolGroup("safety", tx("tools_section_safety"), if (Auth.appRedirect == null) "" else tx("tools_section_safety_desc"), 6, listOf(
            Tool("/tools/backup", tx("backup_title"), tx("backup_row_desc"), tx("web_your_set_up_syncs_settings_chosen"), "backup"),
            Tool("/tools/timemachine", tx("time_machine_title"), tx("time_machine_line"), tx("time_machine_about"), "history"),
            Tool(PlaylistNews.PATH, tx("notices_title"), tx("notices_row"), tx("notices_none"), "notifications_none"),
        )),
        // On an iPhone nobody outside the app can call it, or send it anything.
        ToolGroup("automation", tx("tips_automation_title"), "", 1, if (Auth.appRedirect != null) emptyList() else listOf(
            Tool("/tools/api", tx("web_api_and_webhook"), tx("web_start_syncs_from_scripts_hear_when"), tx("web_let_home_assistant_n8n_or_a"), "code"),
            Tool("/tools/devicelogs", tx("web_device_logs"), tx("web_logs_your_trackhop_app_sent_to"), tx("web_the_logs_your_trackhop_app_sent"), "phone_android"),
        )),
    )
}

/** The app's Discover, in the person's order or its own ([PhoneLook.DISCOVER]). */
private fun Web.discoverTools(): List<Tool> {
    val all = v2DiscoverTools() + listOfNotNull(plexTool()) + listOfNotNull(
        Tool("/playlists?for=link", tx("discover_link_title"), tx("discover_link_desc"), tx("send_desc"), "link"),
        if (Features.v2) Tool("/tools/releases", tx("discover_releases_title"), tx("discover_releases_desc"),
            tx("web_the_new_albums_eps_and_singles"), "sparkle") else null,
        Tool("/tools/roast", tx("discover_roast_title"), tx("discover_roast_desc"),
            tx("web_your_own_ai_teases_one_of_2"), "flame"),
        if (Features.v2) Tool("/tools/records", tx("discover_records_title"), tx("discover_records_desc"),
            tx("web_the_cds_vinyl_and_cassettes_of"), "disc") else null,
        Tool("/tools/myrecords", tx("discover_myrecords_title"), tx("discover_myrecords_desc"),
            tx("web_your_discogs_collection_with_what"), "crate"),
        if (Features.v2) Tool("/tools/concerts", tx("discover_concerts_title"), tx("discover_concerts_desc"),
            tx("web_the_upcoming_concerts_of_a"), "ticket") else null,
        Tool("/tools/venues", tx("venues_tab"), tx("web_follow_your_clubs_and_halls_see"),
            tx("web_follow_the_clubs_and_halls_you"), "pin"),
        Tool("/tools/diary", tx("web_concert_diary"), tx("web_the_concerts_you_went_to_as"),
            tx("web_the_concerts_you_went_to_from"), "book"),
        if (Features.v2) Tool("/tools/setlists", tx("discover_setlists_title"), tx("discover_setlists_desc"),
            tx("web_the_latest_setlists_of_a_playlists"), "setlist") else null,
        Tool("/tools/lifetime", tx("discover_lifetime_title"), tx("web_your_whole_listening_history_added"),
            tx("web_your_services_export_of_your"), "calendar"),
        Tool("/tools/compat", tx("tools_compat_title"), tx("discover_compat_desc"),
            tx("web_your_playlist_and_a_friends_side_2"), "heart"),
        Tool("/tools/overlap", tx("discover_subs_title"), tx("discover_subs_desc"),
            tx("web_how_much_of_your_music_on"), "overlap"),
        Tool("/tools/vanished", tx("discover_vanished_title"), tx("discover_vanished_desc"),
            tx("web_the_songs_that_left_your_playlists"), "vanished"),
    )
    val byId = PhoneLook.DISCOVER.mapNotNull { (href, id) -> all.firstOrNull { it.href == href }?.let { id to it } }.toMap(LinkedHashMap())
    return listOfNotNull(byId.remove("wrapped")) + DiscoverOrder.merge(env.store.data.settings.discoverOrder, byId.keys.toList()).map(byId::getValue)
}

/**
 * GET /discover: the app's Discover tab, a place of its own on a phone's bar ([PhoneLook]). The same tools the
 * Tools page has, those the app keeps there and in its order; nothing is only here. POST moves a card, or puts the usual order back.
 */
internal fun Web.discoverPage(r: Web.Req) {
    if (r.method == "POST") {
        val known = PhoneLook.DISCOVER.values - "wrapped"
        val id = r.form["move"]?.takeIf { it in known }
        if (r.form["reset"] == "1") env.store.updateSettings { it.copy(discoverOrder = emptyList()) }
        // The cards dragged into another order: those shown now, each once; the ones not shown (Plex's, without a Plex) keep their places.
        else if (r.form["order"] != null) {
            val shown = discoverTools().mapNotNull { PhoneLook.DISCOVER[it.href] } - "wrapped"
            val asked = r.form["order"].orEmpty().split(',').filter { it in shown }.distinct()
            if (asked.size == shown.size) env.store.updateSettings { s ->
                val next = asked.iterator()
                s.copy(discoverOrder = DiscoverOrder.toSave(DiscoverOrder.merge(s.discoverOrder, known).map { if (it in shown) next.next() else it }, known))
            }
        } else if (id != null) {
            // Past the cards that are not shown now (Plex's, without a Plex): one touch moves it one place on the page.
            val shown = discoverTools().mapNotNull { PhoneLook.DISCOVER[it.href] } - "wrapped"
            val next = shown.getOrNull(shown.indexOf(id) + if (r.form["by"] == "-1") -1 else 1)
            env.store.updateSettings { s ->
                val now = DiscoverOrder.merge(s.discoverOrder, known)
                val by = if (id !in shown || next == null) 0 else now.indexOf(next) - now.indexOf(id)
                s.copy(discoverOrder = DiscoverOrder.toSave(DiscoverOrder.move(now, id, by), known))
            }
        }
        return redirect(r.ex, if (id != null) "/discover?order=1#d-$id" else "/discover")
    }
    val tiles = PhoneLook.discover(discoverTools(), { env.text(it) }, moving = r.query["order"] == "1", own = env.store.data.settings.discoverOrder.isNotEmpty())
    send(r.ex, 200, page(tx("tab_discover"), notice(r) + """<p class="muted">${th("web_play_with_your_music_and_share")}</p>""" + tiles, wide = true))
}

private fun Web.tile(t: Tool) =
    """<li${if (t.findOnly) " data-find hidden" else ""}><a class="card tool${if (t.cannot != null) " off" else ""}" href="${h(t.href)}" title="${h(t.about)}">${ToolIcons.svg(t.icon)}<span class="tn">${h(t.name)}${if (t.beta) """ <span class="badge">${th("beta")}</span>""" else ""}</span><span class="td">${h(t.cannot ?: t.line)}</span></a></li>"""

private fun Web.toolsPage(service: String, groups: List<ToolGroup>, discover: ToolGroup): String = buildString {
    append("""<div class="tools-find" hidden>${ToolIcons.svg("search", "ti-q")}<label for="tool-q" class="sr">${th("web_find_a_tool")}</label>""")
    append("""<input type="search" id="tool-q" placeholder="${th("web_find_a_tool")}" autocomplete="off" aria-controls="tool-list"></div>""")
    append(service)
    append("""<div id="tool-list">""")
    for (g in (groups + discover).filter { it.tools.isNotEmpty() }) {
        // A heading with a button in it (not a summary): the button says whether its group is open
        // (aria-expanded). Without scripts every group stays open and the buttons do nothing. On a phone, as in the app, none folds.
        if (g.id == "music") append("""<h2 class="tpart">${th("saved_matches_all_services")}</h2>""")
        val shown = g.tools.count { !it.findOnly }
        append("""<section class="tgroup${if (g === discover) " tg-disc" else ""}${if (g.mark != null) " tg-svc" else ""}"${if (shown == 0) " hidden" else ""} data-g="${g.id}" aria-labelledby="tg-${g.id}"><h2 class="${if (g.tone > 0) "set-${g.tone}" else "tg-h"}" id="tg-${g.id}"><button type="button" class="tg-btn" aria-expanded="true" aria-controls="tgl-${g.id}">""")
        append("""${g.mark?.let { """<span aria-hidden="true">${logo(it, 28)}</span>""" } ?: ""}${h(g.title)} <span class="count">$shown<span class="sr"> ${th("web_tools")}</span></span></button></h2>${if (g.about.isEmpty()) "" else """<p class="tg-about">${h(g.about)}</p>"""}<div class="tg-list" id="tgl-${g.id}">${g.tools.joinToString("", """<ul class="tools">""", "</ul>") { tile(it) }}</div></section>""")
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
q.addEventListener('input',function(){var t=q.value.trim().toLowerCase(),n=0;document.body.classList[t?'add':'remove']('finding');
if(t&&!was){was=gs.map(isOpen);gs.forEach(function(g){setOpen(g,true)})}
[].forEach.call(L.querySelectorAll('li'),function(li){var a=li.firstChild,hit=!t||(a.textContent+' '+a.title).toLowerCase().indexOf(t)>=0;li.hidden=!hit||!t&&li.hasAttribute('data-find');if(hit)n++});
[].forEach.call(L.querySelectorAll('.tgroup'),function(s){var v=s.querySelectorAll('li:not([hidden])').length,c=s.querySelector('.count');s.hidden=!v;if(c)c.firstChild.nodeValue=v});
if(!t&&was){var w=was;was=null;gs.forEach(function(g,i){setOpen(g,w[i])});save()}
document.getElementById('tool-none').hidden=n>0})})()</script>"""
